"""Injeção de mouse/teclado no Windows via pynput."""
from __future__ import annotations

import logging
import threading

from pynput.keyboard import Controller as KeyboardController
from pynput.keyboard import Key
from pynput.mouse import Button
from pynput.mouse import Controller as MouseController

log = logging.getLogger("amdlink.input")


def _k(name: str):
    return getattr(Key, name, None)


_SPECIAL = {
    "ctrl": _k("ctrl"), "alt": _k("alt"), "shift": _k("shift"),
    "win": _k("cmd"), "cmd": _k("cmd"), "meta": _k("cmd"),
    "tab": _k("tab"), "esc": _k("esc"), "enter": _k("enter"),
    "backspace": _k("backspace"), "delete": _k("delete"), "space": _k("space"),
    "up": _k("up"), "down": _k("down"), "left": _k("left"), "right": _k("right"),
    "home": _k("home"), "end": _k("end"), "pageup": _k("page_up"), "pagedown": _k("page_down"),
    "insert": _k("insert"), "print_screen": _k("print_screen"),
    "volume_up": _k("media_volume_up"), "volume_down": _k("media_volume_down"),
    "volume_mute": _k("media_volume_mute"), "play_pause": _k("media_play_pause"),
    "next": _k("media_next"), "prev": _k("media_previous"),
}

_BUTTONS = {"left": Button.left, "right": Button.right, "middle": Button.middle}


def _resolve(name: str):
    n = str(name).lower()
    if n in _SPECIAL:
        return _SPECIAL[n]
    if len(n) == 1:
        return n
    if n.startswith("f") and n[1:].isdigit():
        return _k(n)
    return None


def _clamp(v, lo, hi):
    return max(lo, min(hi, v))


class InputController:
    def __init__(self) -> None:
        self.mouse = MouseController()
        self.keyboard = KeyboardController()
        self._lock = threading.Lock()

    def key_combo(self, names) -> None:
        keys = [_resolve(n) for n in names]
        if not keys or any(k is None for k in keys):
            log.info("Combinação ignorada: %s", names)
            return
        pressed = []
        try:
            for k in keys:
                self.keyboard.press(k)
                pressed.append(k)
        finally:
            for k in reversed(pressed):
                self.keyboard.release(k)

    def handle(self, msg: dict) -> None:
        kind = msg.get("t")
        try:
            with self._lock:
                if kind == "mouse_move":
                    dx = _clamp(int(msg.get("dx", 0)), -3000, 3000)
                    dy = _clamp(int(msg.get("dy", 0)), -3000, 3000)
                    if dx or dy:
                        self.mouse.move(dx, dy)
                elif kind == "click":
                    btn = _BUTTONS.get(str(msg.get("button", "left")), Button.left)
                    self.mouse.click(btn, _clamp(int(msg.get("count", 1)), 1, 3))
                elif kind == "mouse_down":
                    self.mouse.press(_BUTTONS.get(str(msg.get("button", "left")), Button.left))
                elif kind == "mouse_up":
                    self.mouse.release(_BUTTONS.get(str(msg.get("button", "left")), Button.left))
                elif kind == "scroll":
                    self.mouse.scroll(_clamp(int(msg.get("dx", 0)), -50, 50), _clamp(int(msg.get("dy", 0)), -50, 50))
                elif kind == "key":
                    keys = msg.get("keys", [])
                    if isinstance(keys, list):
                        self.key_combo(keys)
                elif kind == "text":
                    self.keyboard.type(str(msg.get("text", ""))[:2000])
        except Exception as exc:  # noqa: BLE001
            log.warning("Falha ao executar '%s': %s", kind, exc)
