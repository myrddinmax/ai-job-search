"""Ingesta, cadena de custodia, control de calidad, VAD y embeddings."""
from __future__ import annotations

import datetime as dt
import hashlib
import json
import os
import shutil
import subprocess
import sys
import threading
from dataclasses import asdict, dataclass, field
from pathlib import Path
from typing import Any, Dict, List, Optional

import numpy as np

APP_VERSION = "1.0.0"
SR = 16000


# ----------------------------------------------------------------- rutas
def resource_dir() -> Path:
    """Carpeta de recursos (modelos) tanto en desarrollo como en el ejecutable PyInstaller."""
    base = getattr(sys, "_MEIPASS", None)
    if base:
        return Path(base)
    return Path(__file__).resolve().parent.parent


def data_dir() -> Path:
    env = os.environ.get("VOZFORENSE_DATA")
    if env:
        d = Path(env)
    elif os.name == "nt":
        d = Path(os.environ.get("LOCALAPPDATA", str(Path.home()))) / "VozForense"
    else:
        d = Path.home() / ".vozforense"
    d.mkdir(parents=True, exist_ok=True)
    return d


def utcnow() -> str:
    return dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds")


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def sha256_json(obj: Any) -> str:
    return hashlib.sha256(json.dumps(obj, sort_keys=True, ensure_ascii=False).encode()).hexdigest()


# ----------------------------------------------------------------- log de auditoría
class AuditLog:
    """Log append-only encadenado por hash: cada línea incluye el hash de la anterior,
    por lo que cualquier alteración posterior es detectable (verify())."""

    _lock = threading.Lock()

    def __init__(self, path: Path):
        self.path = path
        path.parent.mkdir(parents=True, exist_ok=True)

    def _last_hash(self) -> str:
        if not self.path.exists():
            return "0" * 64
        last = ""
        with open(self.path, "r", encoding="utf-8") as f:
            for line in f:
                if line.strip():
                    last = line
        return json.loads(last)["hash"] if last else "0" * 64

    def write(self, operation: str, **details: Any) -> Dict[str, Any]:
        with self._lock:
            entry = {
                "ts_utc": utcnow(),
                "app_version": APP_VERSION,
                "operation": operation,
                "details": details,
                "prev": self._last_hash(),
            }
            entry["hash"] = sha256_json(entry)
            with open(self.path, "a", encoding="utf-8") as f:
                f.write(json.dumps(entry, ensure_ascii=False) + "\n")
            return entry

    def entries(self) -> List[Dict[str, Any]]:
        if not self.path.exists():
            return []
        with open(self.path, "r", encoding="utf-8") as f:
            return [json.loads(x) for x in f if x.strip()]

    def verify(self) -> bool:
        prev = "0" * 64
        for e in self.entries():
            h = e.pop("hash")
            if e["prev"] != prev or sha256_json(e) != h:
                return False
            prev = h
        return True


# ----------------------------------------------------------------- decodificación
def ffmpeg_exe() -> str:
    bundled = resource_dir() / "bin" / ("ffmpeg.exe" if os.name == "nt" else "ffmpeg")
    if bundled.exists():
        return str(bundled)
    try:
        import imageio_ffmpeg

        return str(imageio_ffmpeg.get_ffmpeg_exe())
    except Exception:  # pragma: no cover
        found = shutil.which("ffmpeg")
        if not found:
            raise RuntimeError("ffmpeg no disponible")
        return found


def probe(path: Path) -> Dict[str, Any]:
    """Metadatos de origen leídos del contenedor (vía salida de ffmpeg -i)."""
    r = subprocess.run(
        [ffmpeg_exe(), "-hide_banner", "-i", str(path)],
        capture_output=True,
        text=True,
        errors="replace",
        creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
    )
    lines = [ln.strip() for ln in r.stderr.splitlines() if "Stream" in ln or "Duration" in ln]
    info: Dict[str, Any] = {"ffmpeg_info": lines}
    for ln in lines:
        if "Audio:" in ln:
            parts = ln.split("Audio:")[1].split(",")
            info["codec"] = parts[0].strip()
            for p in parts:
                if "Hz" in p:
                    info["sample_rate_original"] = int(p.strip().split()[0])
            info["channels_desc"] = parts[2].strip() if len(parts) > 2 else ""
            break
    return info


def decode(path: Path, channel: Optional[int] = None) -> np.ndarray:
    """Decodifica cualquier formato soportado por ffmpeg a PCM float32 mono 16 kHz.
    El original no se modifica (lectura)."""
    af = []
    if channel is not None:
        af = ["-af", f"pan=mono|c0=c{channel}"]
    cmd = [ffmpeg_exe(), "-nostdin", "-v", "error", "-i", str(path), "-vn", *af, "-ac", "1", "-ar", str(SR),
           "-f", "f32le", "-acodec", "pcm_f32le", "-"]
    r = subprocess.run(cmd, capture_output=True, creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
    if r.returncode != 0:
        raise ValueError(f"No se pudo decodificar: {r.stderr.decode(errors='replace')[:400]}")
    x = np.frombuffer(r.stdout, dtype=np.float32).copy()
    if x.size < SR // 2:
        raise ValueError("Audio demasiado corto o vacío")
    return x


# ----------------------------------------------------------------- modelos
def models_dir() -> Path:
    return resource_dir() / "models"


def load_manifest() -> Dict[str, Any]:
    p = models_dir() / "manifest.json"
    if not p.exists():
        raise RuntimeError("Falta models/manifest.json: ejecute scripts/fetch_models.py")
    return dict(json.loads(p.read_text()))


def verify_models() -> Dict[str, Any]:
    man = load_manifest()
    for name, meta in man["models"].items():
        h = sha256_file(models_dir() / meta["file"])
        if h != meta["sha256"]:
            raise RuntimeError(f"Integridad del modelo {name} comprometida (hash distinto)")
    return man


_VAD_LOCK = threading.Lock()
_EMB_LOCK = threading.Lock()
_extractor: Any = None


@dataclass
class Segment:
    start: float
    end: float


def vad_segments(x: np.ndarray) -> List[Segment]:
    """VAD con Silero VAD (ONNX) a través de sherpa-onnx."""
    import sherpa_onnx

    man = load_manifest()
    cfg = sherpa_onnx.VadModelConfig()
    cfg.silero_vad.model = str(models_dir() / man["models"]["vad"]["file"])
    cfg.silero_vad.threshold = 0.5
    cfg.silero_vad.min_silence_duration = 0.25
    cfg.silero_vad.min_speech_duration = 0.25
    cfg.silero_vad.max_speech_duration = 30.0
    cfg.sample_rate = SR
    cfg.num_threads = 1
    with _VAD_LOCK:
        vad = sherpa_onnx.VoiceActivityDetector(cfg, buffer_size_in_seconds=max(60, len(x) / SR + 10))
        win = cfg.silero_vad.window_size
        segs: List[Segment] = []
        for i in range(0, len(x) - win + 1, win):
            vad.accept_waveform(x[i : i + win])
            while not vad.empty():
                s = vad.front
                segs.append(Segment(s.start / SR, (s.start + len(s.samples)) / SR))
                vad.pop()
        vad.flush()
        while not vad.empty():
            s = vad.front
            segs.append(Segment(s.start / SR, (s.start + len(s.samples)) / SR))
            vad.pop()
    return segs


def speech_only(x: np.ndarray, segs: List[Segment]) -> np.ndarray:
    if not segs:
        return np.zeros(0, dtype=np.float32)
    return np.concatenate([x[int(s.start * SR) : int(s.end * SR)] for s in segs]).astype(np.float32)


def embedding(speech: np.ndarray) -> np.ndarray:
    """Embedding de hablante (WeSpeaker ResNet34-LM, VoxCeleb) normalizado L2."""
    global _extractor
    import sherpa_onnx

    with _EMB_LOCK:
        if _extractor is None:
            man = load_manifest()
            cfg = sherpa_onnx.SpeakerEmbeddingExtractorConfig(
                model=str(models_dir() / man["models"]["speaker"]["file"]), num_threads=2
            )
            _extractor = sherpa_onnx.SpeakerEmbeddingExtractor(cfg)
        st = _extractor.create_stream()
        st.accept_waveform(SR, speech.astype(np.float32))
        st.input_finished()
        e = np.asarray(_extractor.compute(st), dtype=np.float64)
    n = np.linalg.norm(e)
    if n == 0:
        raise ValueError("Embedding nulo")
    return e / n


# ----------------------------------------------------------------- control de calidad
@dataclass
class Quality:
    duration_s: float
    net_speech_s: float
    snr_db: Optional[float]
    clipping_ratio: float
    effective_bandwidth_hz: float
    peak_dbfs: float
    rms_dbfs: float
    crest_factor_db: float
    n_segments: int
    warnings: List[str] = field(default_factory=list)
    blocking: List[str] = field(default_factory=list)

    def to_dict(self) -> Dict[str, Any]:
        return asdict(self)


DEFAULT_GATE = {
    # Valores por defecto documentados en docs/MANUAL_TECNICO.md (sección compuerta).
    "min_net_speech_block_s": 3.0,
    "min_net_speech_warn_s": 15.0,
    "min_snr_block_db": 5.0,
    "min_snr_warn_db": 15.0,
    "max_clipping_warn": 0.001,
    "narrowband_hz": 4200.0,
}


def effective_bandwidth(x: np.ndarray) -> float:
    """Frecuencia bajo la cual está el 99.5 % de la energía (detecta audio telefónico upsampleado)."""
    n = 1024
    if len(x) < n:
        return 0.0
    frames = np.lib.stride_tricks.sliding_window_view(x, n)[:: n // 2]
    spec = np.mean(np.abs(np.fft.rfft(frames * np.hanning(n), axis=1)) ** 2, axis=0)
    c = np.cumsum(spec) / max(spec.sum(), 1e-20)
    return float(np.searchsorted(c, 0.995) * SR / n)


def quality(x: np.ndarray, segs: List[Segment], gate: Dict[str, float]) -> Quality:
    dur = len(x) / SR
    net = float(sum(s.end - s.start for s in segs))
    mask = np.zeros(len(x), dtype=bool)
    for s in segs:
        mask[int(s.start * SR) : int(s.end * SR)] = True
    snr: Optional[float] = None
    if mask.any() and (~mask).sum() > SR // 4:
        ps = float(np.mean(x[mask] ** 2))
        pn = float(np.mean(x[~mask] ** 2))
        if pn > 0:
            snr = 10 * np.log10(max(ps - pn, 1e-12) / pn)
    peak = float(np.max(np.abs(x)))
    clip = float(np.mean(np.abs(x) >= 0.999))
    rms = float(np.sqrt(np.mean(x**2)))
    q = Quality(
        duration_s=round(dur, 2),
        net_speech_s=round(net, 2),
        snr_db=None if snr is None else round(float(snr), 1),
        clipping_ratio=clip,
        effective_bandwidth_hz=round(effective_bandwidth(x), 0),
        peak_dbfs=round(20 * np.log10(max(peak, 1e-9)), 1),
        rms_dbfs=round(20 * np.log10(max(rms, 1e-9)), 1),
        crest_factor_db=round(20 * np.log10(max(peak, 1e-9) / max(rms, 1e-9)), 1),
        n_segments=len(segs),
    )
    if net < gate["min_net_speech_block_s"]:
        q.blocking.append(f"Habla neta {net:.1f} s < mínimo {gate['min_net_speech_block_s']} s")
    elif net < gate["min_net_speech_warn_s"]:
        q.warnings.append(f"Habla neta reducida ({net:.1f} s): mayor incertidumbre")
    if snr is None:
        q.warnings.append("SNR no estimable (no hay tramos sin voz suficientes)")
    elif snr < gate["min_snr_block_db"]:
        q.blocking.append(f"SNR estimada {snr:.1f} dB < mínimo {gate['min_snr_block_db']} dB")
    elif snr < gate["min_snr_warn_db"]:
        q.warnings.append(f"SNR moderada ({snr:.1f} dB)")
    if clip > gate["max_clipping_warn"]:
        q.warnings.append(f"Clipping detectado ({clip*100:.2f} % de muestras)")
    if q.effective_bandwidth_hz < gate["narrowband_hz"]:
        q.warnings.append(
            f"Ancho de banda efectivo ~{q.effective_bandwidth_hz:.0f} Hz: canal de banda angosta (telefónico/códec)"
        )
    if q.crest_factor_db < 10:
        q.warnings.append("Factor de cresta bajo: posible compresión dinámica previa")
    return q


def channel_mismatch(qa: Dict[str, Any], qb: Dict[str, Any], ca: str, cb: str) -> List[str]:
    out = []
    ba, bb = qa["effective_bandwidth_hz"], qb["effective_bandwidth_hz"]
    if abs(ba - bb) > 1500:
        out.append(f"Discordancia de ancho de banda: {ba:.0f} Hz vs {bb:.0f} Hz")
    if ca and cb and ca.split()[0] != cb.split()[0]:
        out.append(f"Códecs de origen distintos: {ca} vs {cb}")
    sa, sb = qa.get("snr_db"), qb.get("snr_db")
    if sa is not None and sb is not None and abs(sa - sb) > 10:
        out.append(f"Discordancia de SNR: {sa} dB vs {sb} dB")
    return out
