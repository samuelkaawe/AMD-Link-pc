"""Captura de tela (mss) + codificação JPEG para streaming de baixa latência na LAN.

Cada quadro enviado é uma mensagem binária: cabeçalho de 8 bytes (">IHH": sequência,
tempo de captura+codificação em ms, flags) seguido pelo JPEG.
"""
from __future__ import annotations

import ctypes
import io
import logging
import os
import struct
import threading
import time
from typing import Callable

from PIL import Image, ImageDraw

log = logging.getLogger("amdlink.stream")

DEFAULTS = {"fps": 30, "scale": 0.5, "quality": 60, "bitrate_kbps": 0, "monitor": 1}
_ARROW = [(0, 0), (0, 17), (4, 13), (7, 20), (10, 19), (7, 12), (12, 12)]


def _clamp(v, lo, hi):
    return max(lo, min(hi, v))


class _POINT(ctypes.Structure):
    _fields_ = [("x", ctypes.c_long), ("y", ctypes.c_long)]


def _cursor_pos():
    if os.name != "nt":
        return None
    try:
        pt = _POINT()
        if ctypes.windll.user32.GetCursorPos(ctypes.byref(pt)):  # type: ignore[attr-defined]
            return pt.x, pt.y
    except Exception:  # noqa: BLE001
        pass
    return None


def _draw_cursor(img: Image.Image, cx: float, cy: float, s: float) -> None:
    pts = [(cx + x * s, cy + y * s) for x, y in _ARROW]
    ImageDraw.Draw(img).polygon(pts, fill=(255, 255, 255), outline=(0, 0, 0))


class ScreenStreamer(threading.Thread):
    """Thread dedicada (o mss no Windows exige criar e usar o capturador na mesma thread)."""

    def __init__(self, on_frame: Callable[[bytes], None], on_text: Callable[[dict], None]) -> None:
        super().__init__(daemon=True, name="screen-streamer")
        self.on_frame = on_frame
        self.on_text = on_text
        self._cfg = dict(DEFAULTS)
        self._lock = threading.Lock()
        self._stop_evt = threading.Event()
        self._seq = 0
        self._last_key: tuple | None = None

    def configure(self, msg: dict) -> None:
        with self._lock:
            try:
                if "fps" in msg:
                    self._cfg["fps"] = int(_clamp(int(msg["fps"]), 5, 60))
                if "scale" in msg:
                    self._cfg["scale"] = float(_clamp(float(msg["scale"]), 0.2, 1.0))
                if "quality" in msg:
                    self._cfg["quality"] = int(_clamp(int(msg["quality"]), 20, 95))
                if "bitrate_kbps" in msg:
                    self._cfg["bitrate_kbps"] = int(_clamp(int(msg["bitrate_kbps"]), 0, 200_000))
                if "monitor" in msg:
                    self._cfg["monitor"] = int(_clamp(int(msg["monitor"]), 0, 16))
            except (TypeError, ValueError):
                log.info("stream_config inválido: %s", msg)

    def stop(self) -> None:
        self._stop_evt.set()

    def _snapshot(self) -> dict:
        with self._lock:
            return dict(self._cfg)

    def run(self) -> None:
        try:
            import mss
        except ImportError:
            self.on_text({"t": "stream_error", "msg": "Biblioteca 'mss' não instalada no servidor."})
            return
        try:
            with mss.mss() as sct:
                self._loop(sct)
        except Exception as exc:  # noqa: BLE001
            log.exception("Streaming falhou")
            self.on_text({"t": "stream_error", "msg": f"Falha na captura: {exc}"})

    def _loop(self, sct) -> None:
        monitors = sct.monitors  # [0] = todos, [1..] = telas individuais
        infos = [{"index": i, "w": m["width"], "h": m["height"]} for i, m in enumerate(monitors) if i > 0]
        next_t = time.perf_counter()
        window: list[tuple[float, int]] = []
        cur_q: float | None = None
        grab_errors = 0

        while not self._stop_evt.is_set():
            c = self._snapshot()
            t0 = time.perf_counter()
            idx = c["monitor"] if 0 <= c["monitor"] < len(monitors) else 1
            mon = monitors[idx]
            try:
                shot = sct.grab(mon)
                grab_errors = 0
            except Exception as exc:  # noqa: BLE001  (ex.: tela segura/UAC)
                grab_errors += 1
                if grab_errors in (1, 20):
                    log.info("Captura falhou: %s", exc)
                self._stop_evt.wait(0.25)
                continue

            w, h = shot.size
            img = Image.frombytes("RGB", (w, h), shot.bgra, "raw", "BGRX")
            sc = c["scale"]
            if sc < 0.999:
                nw, nh = max(2, int(w * sc) // 2 * 2), max(2, int(h * sc) // 2 * 2)
                img = img.resize((nw, nh), Image.BILINEAR)
            else:
                nw, nh = w, h

            pos = _cursor_pos()
            if pos:
                cx = (pos[0] - mon["left"]) * nw / w
                cy = (pos[1] - mon["top"]) * nh / h
                if 0 <= cx < nw and 0 <= cy < nh:
                    _draw_cursor(img, cx, cy, max(0.7, sc))

            # qualidade adaptativa para respeitar o limite de bitrate (0 = qualidade fixa)
            now = time.perf_counter()
            window = [(t, b) for t, b in window if now - t <= 1.0]
            target = c["bitrate_kbps"]
            if cur_q is None or target == 0:
                cur_q = float(c["quality"])
            else:
                kbps = sum(b for _, b in window) * 8 / 1000
                if kbps > target * 1.05:
                    cur_q = max(25.0, cur_q - 4)
                elif kbps < target * 0.7:
                    cur_q = min(float(c["quality"]), cur_q + 2)
                cur_q = min(cur_q, float(c["quality"]))

            buf = io.BytesIO()
            img.save(buf, "JPEG", quality=int(cur_q))
            body = buf.getvalue()
            enc_ms = int((time.perf_counter() - t0) * 1000)

            key = (idx, nw, nh)
            if key != self._last_key:
                self._last_key = key
                self.on_text({"t": "stream_info", "monitors": infos, "monitor": idx,
                              "frame_w": nw, "frame_h": nh, "screen_w": w, "screen_h": h})

            self._seq = (self._seq + 1) & 0xFFFFFFFF
            self.on_frame(struct.pack(">IHH", self._seq, min(enc_ms, 65535), 0) + body)
            window.append((now, len(body)))

            next_t += 1.0 / c["fps"]
            delay = next_t - time.perf_counter()
            if delay > 0:
                self._stop_evt.wait(delay)
            else:
                next_t = time.perf_counter()
