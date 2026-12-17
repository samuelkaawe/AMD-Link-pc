"""Telemetria do PC: CPU, GPU, RAM, disco, rede. Tolerante à ausência de sensores."""
from __future__ import annotations

import logging
import os
import shutil
import subprocess
import threading
import time

import psutil

log = logging.getLogger("amdlink.telemetry")
_NO_WINDOW = getattr(subprocess, "CREATE_NO_WINDOW", 0)

# Script PowerShell persistente. Usa classes WMI (nomes em inglês em qualquer idioma do Windows).
# Saída: "<gpu_3d_percent>;<cpu_temp_c>" a cada 2 s (-1 = indisponível).
_PS_SCRIPT = r"""
$ErrorActionPreference='SilentlyContinue'
while($true){
 $g=(Get-CimInstance Win32_PerfFormattedData_GPUPerformanceCounters_GPUEngine | Where-Object { $_.Name -like '*engtype_3D*' } | Measure-Object -Property UtilizationPercentage -Sum).Sum
 if($null -eq $g){$g=-1}
 $t=$null
 $s=Get-CimInstance -Namespace root/LibreHardwareMonitor -ClassName Sensor | Where-Object { $_.SensorType -eq 'Temperature' -and $_.Name -like 'CPU Package*' } | Select-Object -First 1
 if($s){$t=$s.Value}
 if($null -eq $t){ $z=Get-CimInstance -Namespace root/wmi -ClassName MSAcpi_ThermalZoneTemperature | Select-Object -First 1; if($z){$t=($z.CurrentTemperature/10)-273.15} }
 if($null -eq $t){$t=-1}
 [Console]::Out.WriteLine(([double]$g).ToString([cultureinfo]::InvariantCulture)+';'+([double]$t).ToString([cultureinfo]::InvariantCulture))
 [Console]::Out.Flush()
 Start-Sleep -Seconds 2
}
"""


def _num(value: str) -> float | None:
    try:
        v = float(value.strip().replace(",", "."))
    except ValueError:
        return None
    return None if v < 0 else v


class Telemetry:
    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._gpu: dict = {"name": None, "load": None, "temp": None, "vram_used_mb": None, "vram_total_mb": None}
        self._cpu_temp: float | None = None
        self._ps: subprocess.Popen | None = None
        self._stop = threading.Event()

        psutil.cpu_percent(None)
        self._last_t = time.monotonic()
        self._last_net = psutil.net_io_counters()
        try:
            self._last_disk = psutil.disk_io_counters()
        except Exception:  # noqa: BLE001
            self._last_disk = None
        self._net_rate = (0.0, 0.0)
        self._disk_rate = (0.0, 0.0)
        self._root = os.path.abspath(os.sep)

        self._nvidia = shutil.which("nvidia-smi")
        if self._nvidia:
            threading.Thread(target=self._nvidia_loop, daemon=True, name="tele-nvidia").start()
        if os.name == "nt":
            threading.Thread(target=self._ps_loop, daemon=True, name="tele-ps").start()
            threading.Thread(target=self._gpu_name_once, daemon=True, name="tele-gpuname").start()

    # ---------- coletores em segundo plano ----------
    def _gpu_name_once(self) -> None:
        try:
            out = subprocess.run(
                ["powershell", "-NoProfile", "-NonInteractive", "-Command",
                 "(Get-CimInstance Win32_VideoController | Select-Object -First 1).Name"],
                capture_output=True, text=True, timeout=15, creationflags=_NO_WINDOW,
            ).stdout.strip()
            if out:
                with self._lock:
                    if not self._gpu.get("name"):
                        self._gpu["name"] = out
        except Exception as exc:  # noqa: BLE001
            log.info("Nome da GPU indisponível: %s", exc)

    def _ps_loop(self) -> None:
        try:
            self._ps = subprocess.Popen(
                ["powershell", "-NoProfile", "-NonInteractive", "-Command", _PS_SCRIPT],
                stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, stdin=subprocess.DEVNULL,
                text=True, creationflags=_NO_WINDOW,
            )
        except Exception as exc:  # noqa: BLE001
            log.info("PowerShell indisponível, GPU/temperatura desativadas: %s", exc)
            return
        assert self._ps.stdout is not None
        for line in self._ps.stdout:
            if self._stop.is_set():
                break
            parts = line.strip().split(";")
            if len(parts) != 2:
                continue
            gpu, temp = _num(parts[0]), _num(parts[1])
            with self._lock:
                if not self._nvidia and gpu is not None:
                    self._gpu["load"] = min(gpu, 100.0)
                self._cpu_temp = temp

    def _nvidia_loop(self) -> None:
        query = "name,utilization.gpu,temperature.gpu,memory.used,memory.total"
        while not self._stop.is_set():
            try:
                out = subprocess.run(
                    [self._nvidia, f"--query-gpu={query}", "--format=csv,noheader,nounits"],
                    capture_output=True, text=True, timeout=5, creationflags=_NO_WINDOW,
                ).stdout.strip().splitlines()
                if out:
                    name, load, temp, used, total = [p.strip() for p in out[0].split(",")]
                    with self._lock:
                        self._gpu.update(name=name, load=_num(load), temp=_num(temp),
                                         vram_used_mb=_num(used), vram_total_mb=_num(total))
            except Exception as exc:  # noqa: BLE001
                log.info("nvidia-smi falhou: %s", exc)
            self._stop.wait(2.0)

    def close(self) -> None:
        self._stop.set()
        if self._ps and self._ps.poll() is None:
            try:
                self._ps.kill()
            except Exception:  # noqa: BLE001
                pass

    # ---------- snapshot ----------
    def _cpu_temp_psutil(self) -> float | None:
        fn = getattr(psutil, "sensors_temperatures", None)
        if not fn:
            return None
        try:
            for entries in fn().values():
                for e in entries:
                    if e.current:
                        return float(e.current)
        except Exception:  # noqa: BLE001
            return None
        return None

    def snapshot(self) -> dict:
        now = time.monotonic()
        dt = max(now - self._last_t, 1e-3)
        if dt >= 0.5:
            net = psutil.net_io_counters()
            self._net_rate = ((net.bytes_recv - self._last_net.bytes_recv) / dt,
                              (net.bytes_sent - self._last_net.bytes_sent) / dt)
            self._last_net = net
            try:
                disk = psutil.disk_io_counters()
                if disk and self._last_disk:
                    self._disk_rate = ((disk.read_bytes - self._last_disk.read_bytes) / dt,
                                       (disk.write_bytes - self._last_disk.write_bytes) / dt)
                self._last_disk = disk
            except Exception:  # noqa: BLE001
                pass
            self._last_t = now

        vm = psutil.virtual_memory()
        try:
            disk_pct = psutil.disk_usage(self._root).percent
        except Exception:  # noqa: BLE001
            disk_pct = 0.0
        try:
            freq = psutil.cpu_freq()
            freq_mhz = float(freq.current) if freq else None
        except Exception:  # noqa: BLE001
            freq_mhz = None

        with self._lock:
            gpu = dict(self._gpu)
            temp = self._cpu_temp
        if temp is None:
            temp = self._cpu_temp_psutil()

        gb = 1024 ** 3
        return {
            "t": "telemetry",
            "ts": int(time.time() * 1000),
            "host": os.environ.get("COMPUTERNAME", ""),
            "cpu": {"load": psutil.cpu_percent(None), "freq_mhz": freq_mhz, "temp": temp,
                    "cores": psutil.cpu_count(logical=True) or 0},
            "gpu": gpu,
            "ram": {"used_gb": round(vm.used / gb, 2), "total_gb": round(vm.total / gb, 2), "percent": vm.percent},
            "disk": {"percent": disk_pct, "read_bps": self._disk_rate[0], "write_bps": self._disk_rate[1]},
            "net": {"down_bps": self._net_rate[0], "up_bps": self._net_rate[1]},
        }
