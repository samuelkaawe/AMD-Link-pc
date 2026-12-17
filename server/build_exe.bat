@echo off
setlocal
cd /d "%~dp0"

where python >nul 2>nul
if errorlevel 1 (
  echo Python 3.11+ nao encontrado. Instale em python.org marcando "Add Python to PATH".
  pause
  exit /b 1
)

echo [1/3] Criando ambiente virtual...
python -m venv .venv || goto :erro
call .venv\Scripts\activate.bat

echo [2/3] Instalando dependencias...
python -m pip install --upgrade pip || goto :erro
pip install -r requirements.txt pyinstaller || goto :erro

echo [3/3] Gerando AMDLinkServer.exe...
pyinstaller --noconfirm --onefile --noconsole --name AMDLinkServer ^
  --hidden-import pystray._win32 ^
  --hidden-import pynput.keyboard._win32 ^
  --hidden-import pynput.mouse._win32 ^
  --collect-submodules uvicorn ^
  --collect-submodules websockets ^
  --collect-all vgamepad ^
  --hidden-import mss.windows ^
  --hidden-import cv2 ^
  main.py || goto :erro

echo.
echo Pronto: %~dp0dist\AMDLinkServer.exe
pause
exit /b 0

:erro
echo.
echo Falhou. Copie as ultimas linhas acima e envie para analise.
pause
exit /b 1
