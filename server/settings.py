"""Configuração persistente do servidor (porta, PIN, tokens pareados, pastas)."""
from __future__ import annotations

import hmac
import json
import logging
import os
import secrets
import socket
import threading
from pathlib import Path

APP_NAME = "AMDLinkLAN"
VERSION = "0.1.0"
DEFAULT_PORT = 47800
DISCOVERY_PORT = 47801

log = logging.getLogger("amdlink.settings")


def data_dir() -> Path:
    base = os.environ.get("APPDATA") or str(Path.home())
    p = Path(base) / APP_NAME
    p.mkdir(parents=True, exist_ok=True)
    return p


def local_ip() -> str:
    """IP local usado na LAN (não envia pacotes de verdade)."""
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("10.255.255.255", 1))
        return s.getsockname()[0]
    except OSError:
        return "127.0.0.1"
    finally:
        s.close()


def _new_pin() -> str:
    return f"{secrets.randbelow(1_000_000):06d}"


class Config:
    def __init__(self) -> None:
        self._lock = threading.RLock()
        self.path = data_dir() / "config.json"
        self.server_name = socket.gethostname()
        self.port = DEFAULT_PORT
        self.pin = _new_pin()  # novo a cada inicialização; tokens pareados persistem
        self.tokens: dict[str, str] = {}
        self.upload_dir = str(Path.home() / "AMDLinkUploads")
        self.captures_dir = str(Path.home() / "AMDLinkCaptures")
        self.roots: list[dict] = []
        self._load()
        self._ensure_defaults()
        self.save()

    # ---------- persistência ----------
    def _load(self) -> None:
        try:
            raw = json.loads(self.path.read_text(encoding="utf-8"))
        except FileNotFoundError:
            return
        except (OSError, ValueError) as exc:
            log.warning("config.json inválido, usando padrões: %s", exc)
            return
        self.server_name = str(raw.get("server_name") or self.server_name)
        self.port = int(raw.get("port") or self.port)
        self.upload_dir = str(raw.get("upload_dir") or self.upload_dir)
        self.captures_dir = str(raw.get("captures_dir") or self.captures_dir)
        tokens = raw.get("tokens")
        if isinstance(tokens, dict):
            self.tokens = {str(k): str(v) for k, v in tokens.items()}
        roots = raw.get("roots")
        if isinstance(roots, list):
            self.roots = [r for r in roots if isinstance(r, dict) and r.get("id") and r.get("path")]

    def _ensure_defaults(self) -> None:
        if not self.roots:
            home = Path.home()
            for rid, name, folder in (
                ("videos", "Vídeos", "Videos"),
                ("pictures", "Imagens", "Pictures"),
                ("downloads", "Downloads", "Downloads"),
                ("documents", "Documentos", "Documents"),
            ):
                p = home / folder
                if p.is_dir():
                    self.roots.append({"id": rid, "name": name, "path": str(p)})
        Path(self.upload_dir).mkdir(parents=True, exist_ok=True)
        Path(self.captures_dir).mkdir(parents=True, exist_ok=True)

    def save(self) -> None:
        with self._lock:
            data = {
                "server_name": self.server_name,
                "port": self.port,
                "upload_dir": self.upload_dir,
                "captures_dir": self.captures_dir,
                "tokens": self.tokens,
                "roots": self.roots,
            }
            try:
                tmp = self.path.with_suffix(".tmp")
                tmp.write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding="utf-8")
                tmp.replace(self.path)
            except OSError as exc:
                log.error("Falha ao salvar config: %s", exc)

    # ---------- autenticação ----------
    def regenerate_pin(self) -> str:
        with self._lock:
            self.pin = _new_pin()
            return self.pin

    def check_pin(self, pin: str) -> bool:
        return hmac.compare_digest(str(pin).strip(), self.pin)

    def add_token(self, device: str) -> str:
        with self._lock:
            token = secrets.token_urlsafe(32)
            self.tokens[token] = device[:60] or "Android"
            self.save()
            return token

    def check_token(self, token: str) -> bool:
        if not token:
            return False
        with self._lock:
            return any(hmac.compare_digest(token, k) for k in self.tokens)

    def revoke_all(self) -> None:
        with self._lock:
            self.tokens.clear()
            self.save()

    def revoke_except(self, keep: str) -> int:
        with self._lock:
            before = len(self.tokens)
            self.tokens = {k: v for k, v in self.tokens.items() if k == keep}
            self.save()
            return before - len(self.tokens)

    # ---------- pastas compartilhadas ----------
    def all_roots(self) -> list[dict]:
        roots = [r for r in self.roots if Path(r["path"]).is_dir()]
        if not any(r["id"] == "uploads" for r in roots):
            roots.append({"id": "uploads", "name": "Enviados do celular", "path": self.upload_dir})
        if not any(r["id"] == "captures" for r in roots):
            roots.append({"id": "captures", "name": "Capturas", "path": self.captures_dir})
        return roots

    def get_root(self, root_id: str) -> dict | None:
        for r in self.all_roots():
            if r["id"] == root_id:
                return r
        return None
