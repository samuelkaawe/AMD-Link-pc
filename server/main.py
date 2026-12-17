"""AMD Link LAN - servidor Windows. Executa em segundo plano com ícone na bandeja."""
from __future__ import annotations

import ctypes
import logging
import os
import socket
import sys
import threading
from logging.handlers import RotatingFileHandler

# .exe sem console (PyInstaller --noconsole): stdout/stderr são None
if sys.stdout is None:
    sys.stdout = open(os.devnull, "w")
if sys.stderr is None:
    sys.stderr = open(os.devnull, "w")

import uvicorn  # noqa: E402

from api import create_app  # noqa: E402
from discovery import DiscoveryResponder  # noqa: E402
from gamepad import GamepadController  # noqa: E402
from inputctl import InputController  # noqa: E402
from settings import Config, data_dir, local_ip  # noqa: E402
from telemetry import Telemetry  # noqa: E402
from tray import Tray  # noqa: E402


def setup_logging() -> None:
    handler = RotatingFileHandler(data_dir() / "server.log", maxBytes=512_000, backupCount=2, encoding="utf-8")
    handler.setFormatter(logging.Formatter("%(asctime)s %(levelname)s %(name)s: %(message)s"))
    root = logging.getLogger()
    root.setLevel(logging.INFO)
    root.addHandler(handler)
    if sys.stdout and not getattr(sys.stdout, "name", "") == os.devnull:
        root.addHandler(logging.StreamHandler(sys.stdout))


def message_box(text: str, title: str = "AMD Link LAN") -> None:
    try:
        ctypes.windll.user32.MessageBoxW(0, text, title, 0x10)  # type: ignore[attr-defined]
    except Exception:  # noqa: BLE001
        print(f"{title}: {text}")


def port_free(port: int) -> bool:
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as s:
        try:
            s.bind(("0.0.0.0", port))
            return True
        except OSError:
            return False


def main() -> None:
    try:
        ctypes.windll.shcore.SetProcessDpiAwareness(2)  # type: ignore[attr-defined]
    except Exception:  # noqa: BLE001
        pass

    setup_logging()
    log = logging.getLogger("amdlink.main")
    cfg = Config()

    if not port_free(cfg.port):
        message_box(f"A porta {cfg.port} já está em uso. O AMD Link LAN já está aberto?")
        return

    tele = Telemetry()
    inputs = InputController()
    gamepad = GamepadController()
    app = create_app(cfg, tele, inputs, gamepad)

    server = uvicorn.Server(uvicorn.Config(app, host="0.0.0.0", port=cfg.port, log_config=None, log_level="warning"))
    threading.Thread(target=server.run, daemon=True, name="uvicorn").start()

    discovery = DiscoveryResponder(cfg)
    discovery.start()

    log.info("Servidor em %s:%s | PIN %s", local_ip(), cfg.port, cfg.pin)
    if sys.stdout and getattr(sys.stdout, "name", "") != os.devnull:
        print(f"\n  AMD Link LAN  ->  {local_ip()}:{cfg.port}   PIN: {cfg.pin}\n")

    def shutdown() -> None:
        try:
            app.state.clips.stop()
        except Exception:  # noqa: BLE001
            pass
        server.should_exit = True
        discovery.stop()
        tele.close()
        gamepad.reset()
        gamepad.close()

    Tray(cfg, shutdown).run()  # bloqueia até "Sair"
    shutdown()


if __name__ == "__main__":
    main()
