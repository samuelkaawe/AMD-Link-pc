"""Descoberta automática na LAN: responde a broadcasts UDP 'AMDLINK_DISCOVER'."""
from __future__ import annotations

import json
import logging
import socket
import threading

from settings import DISCOVERY_PORT, VERSION, Config

log = logging.getLogger("amdlink.discovery")


class DiscoveryResponder(threading.Thread):
    def __init__(self, cfg: Config) -> None:
        super().__init__(daemon=True, name="discovery")
        self.cfg = cfg
        self._stop_evt = threading.Event()
        self._sock: socket.socket | None = None

    def run(self) -> None:
        try:
            sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            sock.bind(("", DISCOVERY_PORT))
            sock.settimeout(1.0)
            self._sock = sock
        except OSError as exc:
            log.error("Descoberta UDP indisponível (porta %s): %s", DISCOVERY_PORT, exc)
            return
        while not self._stop_evt.is_set():
            try:
                data, addr = sock.recvfrom(256)
            except socket.timeout:
                continue
            except OSError:
                break
            if data.strip() != b"AMDLINK_DISCOVER":
                continue
            reply = json.dumps({"app": "amdlink", "name": self.cfg.server_name,
                                "port": self.cfg.port, "version": VERSION}).encode()
            try:
                sock.sendto(reply, addr)
            except OSError as exc:
                log.info("Falha ao responder descoberta: %s", exc)

    def stop(self) -> None:
        self._stop_evt.set()
        if self._sock:
            try:
                self._sock.close()
            except OSError:
                pass
