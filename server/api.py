"""API local: pareamento por PIN, WebSocket (telemetria + controle) e arquivos."""
from __future__ import annotations

import asyncio
import io
import json
import logging
import mimetypes
import os
import shutil
import time
from pathlib import Path
from urllib.parse import quote

from fastapi import Depends, FastAPI, File, Form, HTTPException, Request, UploadFile, WebSocket, WebSocketDisconnect
from fastapi.concurrency import run_in_threadpool
from fastapi.responses import Response, StreamingResponse
from PIL import Image
from pydantic import BaseModel

from captures import ClipRecorder, take_screenshot
from gamepad import GamepadController
from inputctl import InputController
from settings import VERSION, Config
from streamer import ScreenStreamer
from telemetry import Telemetry

log = logging.getLogger("amdlink.api")

MAX_FAILS = 5
LOCK_SECONDS = 60
_HIDDEN_NAMES = {"desktop.ini", "thumbs.db"}


class PairBody(BaseModel):
    pin: str
    device: str = "Android"


class ClipBody(BaseModel):
    fps: int = 20
    scale: float = 0.75
    monitor: int = 1


class SettingsBody(BaseModel):
    server_name: str | None = None
    revoke_others: bool = False


_IMAGE_EXT = {".jpg", ".jpeg", ".png", ".gif", ".bmp", ".webp"}
_VIDEO_EXT = {".mp4", ".mkv", ".avi", ".mov", ".webm", ".m4v", ".wmv"}


def _video_frame(path: Path):
    try:
        import cv2
    except ImportError:
        return None
    cap = cv2.VideoCapture(str(path))
    try:
        n = cap.get(cv2.CAP_PROP_FRAME_COUNT) or 0
        if n > 30:
            cap.set(cv2.CAP_PROP_POS_FRAMES, int(n * 0.1))
        ok, frame = cap.read()
    finally:
        cap.release()
    return Image.fromarray(frame[:, :, ::-1]) if ok else None


def _thumb_bytes(path: Path, size: int) -> bytes | None:
    ext = path.suffix.lower()
    try:
        if ext in _IMAGE_EXT:
            img = Image.open(path)
        elif ext in _VIDEO_EXT:
            img = _video_frame(path)
            if img is None:
                return None
        else:
            return None
        img.thumbnail((size, size))
        buf = io.BytesIO()
        img.convert("RGB").save(buf, "JPEG", quality=72)
        return buf.getvalue()
    except Exception as exc:  # noqa: BLE001
        log.info("Miniatura falhou para %s: %s", path.name, exc)
        return None


def _unique_path(folder: Path, name: str) -> Path:
    target = folder / name
    if not target.exists():
        return target
    stem, suffix = target.stem, target.suffix
    for i in range(1, 10_000):
        candidate = folder / f"{stem} ({i}){suffix}"
        if not candidate.exists():
            return candidate
    raise HTTPException(status_code=409, detail="Nome de arquivo indisponível")


def _ranged_response(request: Request, path: Path, inline: bool) -> Response:
    size = path.stat().st_size
    mime = mimetypes.guess_type(path.name)[0] or "application/octet-stream"
    start, end, status = 0, size - 1, 200
    rng = request.headers.get("range")
    if rng and rng.startswith("bytes=") and size > 0:
        try:
            a, b = rng[6:].split(",")[0].strip().split("-")
            if a == "":
                start = max(size - int(b), 0)
            else:
                start = int(a)
                end = int(b) if b else size - 1
            end = min(end, size - 1)
            if start > end or start >= size:
                raise ValueError
            status = 206
        except ValueError:
            return Response(status_code=416, headers={"Content-Range": f"bytes */{size}"})
    length = max(end - start + 1, 0)

    def iterator():
        with open(path, "rb") as fh:
            fh.seek(start)
            remaining = length
            while remaining > 0:
                chunk = fh.read(min(256 * 1024, remaining))
                if not chunk:
                    break
                remaining -= len(chunk)
                yield chunk

    disp = "inline" if inline else "attachment"
    headers = {
        "Accept-Ranges": "bytes",
        "Content-Length": str(length),
        "Content-Disposition": f"{disp}; filename*=UTF-8''{quote(path.name)}",
    }
    if status == 206:
        headers["Content-Range"] = f"bytes {start}-{end}/{size}"
    return StreamingResponse(iterator(), status_code=status, media_type=mime, headers=headers)


def create_app(cfg: Config, tele: Telemetry, inputs: InputController, gamepad: GamepadController) -> FastAPI:
    app = FastAPI(title="AMD Link LAN", version=VERSION, docs_url=None, redoc_url=None, openapi_url=None)
    fails: dict[str, tuple[int, float]] = {}

    def require_auth(request: Request) -> None:
        auth = request.headers.get("authorization", "")
        token = auth[7:].strip() if auth.lower().startswith("bearer ") else request.query_params.get("token", "")
        if not cfg.check_token(token):
            raise HTTPException(status_code=401, detail="Não autorizado")

    def resolve(root_id: str, rel: str) -> tuple[Path, Path]:
        root = cfg.get_root(root_id)
        if not root:
            raise HTTPException(status_code=404, detail="Pasta raiz inexistente")
        base = Path(root["path"]).resolve()
        target = (base / rel.strip("/\\")).resolve()
        if target != base and base not in target.parents:
            raise HTTPException(status_code=403, detail="Caminho fora da pasta compartilhada")
        return base, target

    # ---------- público ----------
    @app.get("/api/info")
    def info():
        return {"app": "amdlink", "name": cfg.server_name, "version": VERSION}

    @app.post("/api/pair")
    def pair(body: PairBody, request: Request):
        ip = request.client.host if request.client else "?"
        count, until = fails.get(ip, (0, 0.0))
        if until > time.time():
            raise HTTPException(status_code=429, detail="Muitas tentativas")
        if not cfg.check_pin(body.pin):
            count += 1
            fails[ip] = (count, time.time() + LOCK_SECONDS if count >= MAX_FAILS else 0.0)
            if count >= MAX_FAILS:
                fails[ip] = (0, time.time() + LOCK_SECONDS)
            log.warning("PIN incorreto de %s", ip)
            raise HTTPException(status_code=403, detail="PIN incorreto")
        fails.pop(ip, None)
        token = cfg.add_token(body.device)
        log.info("Dispositivo pareado: %s (%s)", body.device, ip)
        return {"token": token, "name": cfg.server_name}

    # ---------- WebSocket ----------
    @app.websocket("/ws")
    async def ws_endpoint(ws: WebSocket):
        if not cfg.check_token(ws.query_params.get("token", "")):
            await ws.close(code=4401)
            return
        await ws.accept()
        state = {"interval": 1.0}
        used_gp = False

        async def sender():
            try:
                while True:
                    await ws.send_text(json.dumps(tele.snapshot()))
                    await asyncio.sleep(state["interval"])
            except Exception:  # noqa: BLE001
                return

        task = asyncio.create_task(sender())
        try:
            while True:
                raw = await ws.receive_text()
                try:
                    msg = json.loads(raw)
                except ValueError:
                    continue
                if not isinstance(msg, dict):
                    continue
                kind = msg.get("t")
                if kind == "ping":
                    await ws.send_text(json.dumps({"t": "pong", "ts": msg.get("ts")}))
                elif kind == "set_interval":
                    try:
                        state["interval"] = min(max(float(msg.get("ms", 1000)) / 1000.0, 0.25), 10.0)
                    except (TypeError, ValueError):
                        pass
                elif kind == "gp_probe":
                    await ws.send_text(json.dumps(gamepad.status(retry=True)))
                elif kind == "gp_state":
                    used_gp = True
                    if not gamepad.apply(msg) and not state.get("gp_warned"):
                        state["gp_warned"] = True
                        await ws.send_text(json.dumps(gamepad.status()))
                elif kind == "gp_reset":
                    gamepad.reset()
                else:
                    inputs.handle(msg)
        except (WebSocketDisconnect, RuntimeError):
            pass
        except Exception as exc:  # noqa: BLE001
            log.warning("WebSocket encerrado com erro: %s", exc)
        finally:
            task.cancel()
            if used_gp:
                gamepad.reset()  # evita botões "presos" se o celular desconectar

    # ---------- streaming de tela ----------
    @app.websocket("/stream")
    async def stream_endpoint(ws: WebSocket):
        if not cfg.check_token(ws.query_params.get("token", "")):
            await ws.close(code=4401)
            return
        await ws.accept()
        loop = asyncio.get_running_loop()
        slot: dict = {"data": None}
        texts: asyncio.Queue = asyncio.Queue()
        evt = asyncio.Event()

        def _frame(data: bytes) -> None:
            slot["data"] = data  # só o quadro mais recente importa (baixa latência)
            evt.set()

        def _text(obj: dict) -> None:
            texts.put_nowait(json.dumps(obj))
            evt.set()

        def _safe(fn, arg) -> None:
            try:
                loop.call_soon_threadsafe(fn, arg)
            except RuntimeError:
                pass

        streamer = ScreenStreamer(lambda d: _safe(_frame, d), lambda o: _safe(_text, o))

        async def sender():
            try:
                while True:
                    await evt.wait()
                    evt.clear()
                    while not texts.empty():
                        await ws.send_text(texts.get_nowait())
                    data = slot["data"]
                    slot["data"] = None
                    if data is not None:
                        await ws.send_bytes(data)
            except Exception:  # noqa: BLE001
                return

        task = asyncio.create_task(sender())
        streamer.start()
        try:
            while True:
                raw = await ws.receive_text()
                try:
                    msg = json.loads(raw)
                except ValueError:
                    continue
                if not isinstance(msg, dict):
                    continue
                kind = msg.get("t")
                if kind == "ping":
                    await ws.send_text(json.dumps({"t": "pong", "ts": msg.get("ts")}))
                elif kind == "stream_config":
                    streamer.configure(msg)
        except (WebSocketDisconnect, RuntimeError):
            pass
        except Exception as exc:  # noqa: BLE001
            log.warning("Stream encerrado com erro: %s", exc)
        finally:
            streamer.stop()
            task.cancel()

    # ---------- arquivos ----------
    @app.get("/api/ping", dependencies=[Depends(require_auth)])
    def ping():
        return {"ok": True}

    @app.get("/api/files/roots", dependencies=[Depends(require_auth)])
    def roots():
        return {"roots": [{"id": r["id"], "name": r["name"]} for r in cfg.all_roots()]}

    @app.get("/api/files/list", dependencies=[Depends(require_auth)])
    def list_dir(root: str, path: str = ""):
        base, target = resolve(root, path)
        if not target.is_dir():
            raise HTTPException(status_code=404, detail="Pasta não encontrada")
        entries = []
        try:
            with os.scandir(target) as it:
                for e in it:
                    if e.name.startswith(".") or e.name.lower() in _HIDDEN_NAMES:
                        continue
                    try:
                        st = e.stat()
                        is_dir = e.is_dir()
                    except OSError:
                        continue
                    entries.append({
                        "name": e.name,
                        "dir": is_dir,
                        "size": 0 if is_dir else st.st_size,
                        "mtime": int(st.st_mtime),
                        "mime": "" if is_dir else (mimetypes.guess_type(e.name)[0] or ""),
                    })
        except PermissionError:
            raise HTTPException(status_code=403, detail="Sem permissão para ler a pasta")
        entries.sort(key=lambda x: (not x["dir"], x["name"].lower()))
        rel = "" if target == base else target.relative_to(base).as_posix()
        parent = None if target == base else ("" if target.parent == base else target.parent.relative_to(base).as_posix())
        return {"root": root, "path": rel, "parent": parent, "entries": entries}

    @app.get("/api/files/download", dependencies=[Depends(require_auth)])
    def download(request: Request, root: str, path: str, inline: int = 0):
        _, target = resolve(root, path)
        if not target.is_file():
            raise HTTPException(status_code=404, detail="Arquivo não encontrado")
        return _ranged_response(request, target, bool(inline))

    @app.post("/api/files/upload", dependencies=[Depends(require_auth)])
    async def upload(file: UploadFile = File(...), subdir: str = Form("")):
        base = Path(cfg.upload_dir).resolve()
        folder = (base / subdir.strip("/\\")).resolve()
        if folder != base and base not in folder.parents:
            raise HTTPException(status_code=403, detail="Destino inválido")
        name = os.path.basename((file.filename or "arquivo").replace("\\", "/")) or "arquivo"

        def save() -> tuple[str, int]:
            folder.mkdir(parents=True, exist_ok=True)
            dest = _unique_path(folder, name)
            try:
                with open(dest, "wb") as out:
                    shutil.copyfileobj(file.file, out, 1024 * 1024)
            except OSError as exc:
                dest.unlink(missing_ok=True)
                raise HTTPException(status_code=507, detail=f"Falha ao gravar: {exc}")
            return dest.name, dest.stat().st_size

        saved_name, size = await run_in_threadpool(save)
        log.info("Arquivo recebido: %s (%d bytes)", saved_name, size)
        return {"ok": True, "name": saved_name, "size": size}

    # ---------- miniaturas ----------
    @app.get("/api/files/thumb", dependencies=[Depends(require_auth)])
    def thumb(root: str, path: str, size: int = 256):
        _, target = resolve(root, path)
        if not target.is_file():
            raise HTTPException(status_code=404, detail="Arquivo não encontrado")
        data = _thumb_bytes(target, max(64, min(640, size)))
        if data is None:
            raise HTTPException(status_code=415, detail="Sem miniatura para este arquivo")
        return Response(content=data, media_type="image/jpeg", headers={"Cache-Control": "max-age=3600"})

    # ---------- capturas ----------
    clips = ClipRecorder(Path(cfg.captures_dir))
    app.state.clips = clips

    @app.post("/api/capture/screenshot", dependencies=[Depends(require_auth)])
    async def capture_screenshot(monitor: int = 1):
        try:
            return await asyncio.to_thread(take_screenshot, Path(cfg.captures_dir), monitor)
        except Exception as exc:  # noqa: BLE001
            log.warning("Captura de tela falhou: %s", exc)
            raise HTTPException(status_code=500, detail=f"Falha na captura: {exc}")

    @app.post("/api/capture/clip/start", dependencies=[Depends(require_auth)])
    def clip_start(body: ClipBody):
        try:
            return clips.start(body.fps, body.scale, body.monitor)
        except RuntimeError as exc:
            raise HTTPException(status_code=409, detail=str(exc))

    @app.post("/api/capture/clip/stop", dependencies=[Depends(require_auth)])
    def clip_stop():
        res = clips.stop()
        if res is None:
            raise HTTPException(status_code=409, detail="Nenhuma gravação em andamento.")
        return res

    @app.get("/api/capture/status", dependencies=[Depends(require_auth)])
    def capture_status():
        return clips.status()

    # ---------- ajustes do servidor ----------
    def _token_of(request: Request) -> str:
        auth = request.headers.get("authorization", "")
        return auth[7:].strip() if auth.lower().startswith("bearer ") else request.query_params.get("token", "")

    @app.get("/api/settings", dependencies=[Depends(require_auth)])
    def get_settings():
        try:
            import cv2  # noqa: F401
            video = True
        except ImportError:
            video = False
        return {
            "server_name": cfg.server_name, "version": VERSION, "upload_dir": cfg.upload_dir,
            "captures_dir": cfg.captures_dir, "devices": list(cfg.tokens.values()), "video": video,
        }

    @app.post("/api/settings", dependencies=[Depends(require_auth)])
    def post_settings(body: SettingsBody, request: Request):
        revoked = 0
        if body.server_name is not None:
            name = body.server_name.strip()[:40]
            if name:
                cfg.server_name = name
                cfg.save()
        if body.revoke_others:
            revoked = cfg.revoke_except(_token_of(request))
        return {"ok": True, "server_name": cfg.server_name, "revoked": revoked}

    return app
