"""Gamepad virtual Xbox 360 via vgamepad (requer o driver ViGEmBus)."""
from __future__ import annotations

import logging
import threading

log = logging.getLogger("amdlink.gamepad")


def _f(msg: dict, key: str, lo: float, hi: float) -> float:
    try:
        return max(lo, min(hi, float(msg.get(key, 0.0))))
    except (TypeError, ValueError):
        return 0.0


class GamepadController:
    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._pad = None
        self._map: dict = {}
        self._buttons: set[str] = set()
        self.error: str | None = None

    def _ensure(self) -> bool:
        if self._pad is not None:
            return True
        if self.error:
            return False
        try:
            import vgamepad as vg
        except ImportError:
            self.error = "Biblioteca 'vgamepad' não instalada no servidor."
            return False
        try:
            pad = vg.VX360Gamepad()
            xb = vg.XUSB_BUTTON
            self._map = {
                "a": xb.XUSB_GAMEPAD_A, "b": xb.XUSB_GAMEPAD_B,
                "x": xb.XUSB_GAMEPAD_X, "y": xb.XUSB_GAMEPAD_Y,
                "lb": xb.XUSB_GAMEPAD_LEFT_SHOULDER, "rb": xb.XUSB_GAMEPAD_RIGHT_SHOULDER,
                "back": xb.XUSB_GAMEPAD_BACK, "start": xb.XUSB_GAMEPAD_START,
                "ls": xb.XUSB_GAMEPAD_LEFT_THUMB, "rs": xb.XUSB_GAMEPAD_RIGHT_THUMB,
                "guide": xb.XUSB_GAMEPAD_GUIDE,
                "up": xb.XUSB_GAMEPAD_DPAD_UP, "down": xb.XUSB_GAMEPAD_DPAD_DOWN,
                "left": xb.XUSB_GAMEPAD_DPAD_LEFT, "right": xb.XUSB_GAMEPAD_DPAD_RIGHT,
            }
            pad.update()
            self._pad = pad
            return True
        except Exception as exc:  # noqa: BLE001
            if "BUS_NOT_FOUND" in str(exc).upper() or "BUS_NOT_FOUND" in repr(exc).upper():
                self.error = ("Driver ViGEmBus não encontrado. Instale o ViGEmBus no Windows "
                              "(github.com/nefarius/ViGEmBus/releases) e reinicie o servidor.")
            else:
                self.error = f"Gamepad virtual indisponível: {exc}"
            log.warning(self.error)
            return False

    def status(self, retry: bool = False) -> dict:
        with self._lock:
            if retry and self._pad is None:
                self.error = None
            ok = self._ensure()
            return {"t": "gp_status", "ok": ok, "msg": "" if ok else (self.error or "")}

    def apply(self, msg: dict) -> bool:
        with self._lock:
            if not self._ensure():
                return False
            pad = self._pad
            try:
                pad.left_joystick_float(x_value_float=_f(msg, "lx", -1, 1), y_value_float=_f(msg, "ly", -1, 1))
                pad.right_joystick_float(x_value_float=_f(msg, "rx", -1, 1), y_value_float=_f(msg, "ry", -1, 1))
                pad.left_trigger_float(value_float=_f(msg, "lt", 0, 1))
                pad.right_trigger_float(value_float=_f(msg, "rt", 0, 1))
                raw = msg.get("buttons", [])
                new = {b for b in raw if isinstance(b, str) and b in self._map} if isinstance(raw, list) else set()
                for b in new - self._buttons:
                    pad.press_button(button=self._map[b])
                for b in self._buttons - new:
                    pad.release_button(button=self._map[b])
                self._buttons = new
                pad.update()
                return True
            except Exception as exc:  # noqa: BLE001
                log.warning("Falha ao aplicar estado do gamepad: %s", exc)
                return False

    def reset(self) -> None:
        with self._lock:
            if self._pad is None:
                return
            try:
                self._pad.reset()
                self._pad.update()
                self._buttons.clear()
            except Exception as exc:  # noqa: BLE001
                log.warning("Falha ao resetar gamepad: %s", exc)

    def close(self) -> None:
        with self._lock:
            self._pad = None
