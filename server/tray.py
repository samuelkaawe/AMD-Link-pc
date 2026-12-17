"""Ícone na bandeja do sistema com IP, PIN e ações rápidas."""
from __future__ import annotations

import logging
import os
from typing import Callable

import pystray
from PIL import Image, ImageDraw

from settings import Config, local_ip

log = logging.getLogger("amdlink.tray")


def _make_icon() -> Image.Image:
    img = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.rounded_rectangle((2, 2, 62, 62), radius=12, fill=(20, 24, 31, 255), outline=(237, 28, 36, 255), width=3)
    d.polygon([(32, 12), (52, 52), (43, 52), (32, 30), (21, 52), (12, 52)], fill=(237, 28, 36, 255))
    d.polygon([(25, 42), (39, 42), (43, 52), (21, 52)], fill=(255, 90, 31, 255))
    return img


class Tray:
    def __init__(self, cfg: Config, on_quit: Callable[[], None]) -> None:
        self.cfg = cfg
        self.on_quit = on_quit
        self.icon: pystray.Icon | None = None

    def _address(self, _item=None) -> str:
        return f"Endereço: {local_ip()}:{self.cfg.port}"

    def _pin(self, _item=None) -> str:
        return f"PIN de pareamento: {self.cfg.pin}"

    def _paired(self, _item=None) -> str:
        return f"Dispositivos pareados: {len(self.cfg.tokens)}"

    def show_info(self, *_a) -> None:
        if self.icon:
            self.icon.notify(f"IP {local_ip()}:{self.cfg.port}\nPIN {self.cfg.pin}", "AMD Link LAN")

    def new_pin(self, *_a) -> None:
        self.cfg.regenerate_pin()
        if self.icon:
            self.icon.update_menu()
        self.show_info()

    def revoke(self, *_a) -> None:
        self.cfg.revoke_all()
        if self.icon:
            self.icon.update_menu()
            self.icon.notify("Todos os dispositivos foram desparelhados.", "AMD Link LAN")

    def open_uploads(self, *_a) -> None:
        try:
            os.startfile(self.cfg.upload_dir)  # type: ignore[attr-defined]
        except Exception as exc:  # noqa: BLE001
            log.warning("Não foi possível abrir a pasta: %s", exc)

    def quit(self, *_a) -> None:
        self.on_quit()
        if self.icon:
            self.icon.stop()

    def run(self) -> None:
        menu = pystray.Menu(
            pystray.MenuItem(self._address, None, enabled=False),
            pystray.MenuItem(self._pin, None, enabled=False),
            pystray.MenuItem(self._paired, None, enabled=False),
            pystray.Menu.SEPARATOR,
            pystray.MenuItem("Mostrar IP e PIN", self.show_info, default=True),
            pystray.MenuItem("Gerar novo PIN", self.new_pin),
            pystray.MenuItem("Desparear todos os dispositivos", self.revoke),
            pystray.MenuItem("Abrir pasta de envios", self.open_uploads),
            pystray.Menu.SEPARATOR,
            pystray.MenuItem("Sair", self.quit),
        )
        self.icon = pystray.Icon("amdlink_lan", _make_icon(), "AMD Link LAN", menu)

        def ready(icon: pystray.Icon) -> None:
            icon.visible = True
            self.show_info()

        self.icon.run(setup=ready)
