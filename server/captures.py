"""Capturas de tela (PNG) e clipes de vídeo (MP4) gravados no PC e servidos pelo app."""
from __future__ import annotations

import logging
import threading
import time
from datetime import datetime
from pathlib import Path

from PIL import Image

log = logging.getLogger("amdlink.captures")


def _stamp() -> str:
    return datetime.now().strftime("%Y%m%d_%H%M%S")


def _unique(folder: Path, name: str) -> Path:
    p = folder / name
    n = 1
    while p.exists():
        p = folder / f"{p.stem.rsplit('_dup', 1)[0]}_dup{n}{p.suffix}"
        n += 1
    return p


def take_screenshot(out_dir: Path, monitor: int = 1) -> dict:
    """Roda em thread própria (o mss no Windows exige criar e usar na mesma thread)."""
    import mss

    out_dir.mkdir(parents=True, exist_ok=True)
    with mss.mss() as sct:
        mons = sct.monitors
        mon = mons[monitor] if 0 <= monitor < len(mons) else mons[1]
        shot = sct.grab(mon)
        img = Image.frombytes("RGB", shot.size, shot.bgra, "raw", "BGRX")
    path = _unique(out_dir, f"captura_{_stamp()}.png")
    img.save(path, "PNG")
    return {"name": path.name, "root": "captures", "path": path.name}


class ClipRecorder:
    def __init__(self, out_dir: Path) -> None:
        self.out_dir = out_dir
        self._lock = threading.Lock()
        self._thread: threading.Thread | None = None
        self._stop = threading.Event()
        self._name: str | None = None
        self._t0 = 0.0
        self._error: str | None = None

    @property
    def recording(self) -> bool:
        t = self._thread
        return t is not None and t.is_alive()

    def start(self, fps: int = 20, scale: float = 0.75, monitor: int = 1, max_seconds: int = 120) -> dict:
        with self._lock:
            if self.recording:
                raise RuntimeError("Já existe uma gravação em andamento.")
            try:
                import cv2  # noqa: F401
                import numpy  # noqa: F401
            except ImportError:
                raise RuntimeError("Gravar clipes exige 'opencv-python-headless' e 'numpy' instalados no servidor.")
            fps = max(5, min(30, int(fps)))
            scale = max(0.25, min(1.0, float(scale)))
            self.out_dir.mkdir(parents=True, exist_ok=True)
            path = _unique(self.out_dir, f"clipe_{_stamp()}.mp4")
            self._error = None
            self._stop.clear()
            self._name = path.name
            self._t0 = time.time()
            self._thread = threading.Thread(
                target=self._run, args=(path, fps, scale, monitor, max_seconds), daemon=True, name="clip-recorder")
            self._thread.start()
            return {"name": path.name, "root": "captures", "path": path.name}

    def _run(self, path: Path, fps: int, scale: float, monitor: int, max_seconds: int) -> None:
        import cv2
        import mss
        import numpy as np

        writer = None
        try:
            with mss.mss() as sct:
                mons = sct.monitors
                mon = mons[monitor] if 0 <= monitor < len(mons) else mons[1]
                fourcc = cv2.VideoWriter_fourcc(*"mp4v")
                next_t = time.perf_counter()
                end = next_t + max_seconds
                while not self._stop.is_set() and time.perf_counter() < end:
                    shot = sct.grab(mon)
                    frame = np.frombuffer(shot.bgra, dtype=np.uint8).reshape(shot.height, shot.width, 4)[:, :, :3]
                    if scale < 0.999:
                        nw = max(2, int(shot.width * scale) // 2 * 2)
                        nh = max(2, int(shot.height * scale) // 2 * 2)
                        frame = cv2.resize(frame, (nw, nh), interpolation=cv2.INTER_AREA)
                    else:
                        frame = frame[: shot.height // 2 * 2, : shot.width // 2 * 2]
                    frame = np.ascontiguousarray(frame)
                    if writer is None:
                        h, w = frame.shape[:2]
                        writer = cv2.VideoWriter(str(path), fourcc, fps, (w, h))
                        if not writer.isOpened():
                            raise RuntimeError("Não foi possível iniciar o codificador de vídeo.")
                    writer.write(frame)
                    next_t += 1.0 / fps
                    delay = next_t - time.perf_counter()
                    if delay > 0:
                        self._stop.wait(delay)
                    else:
                        next_t = time.perf_counter()
        except Exception as exc:  # noqa: BLE001
            self._error = str(exc)
            log.exception("Gravação de clipe falhou")
        finally:
            if writer is not None:
                writer.release()

    def stop(self) -> dict | None:
        t = self._thread
        if t is None:
            return None
        self._stop.set()
        t.join(timeout=8)
        name = self._name
        return {"name": name, "root": "captures", "path": name} if name else None

    def status(self) -> dict:
        rec = self.recording
        return {"recording": rec, "seconds": round(time.time() - self._t0, 1) if rec else 0.0,
                "name": self._name, "error": self._error}
