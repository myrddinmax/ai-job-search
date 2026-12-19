"""Descarga los modelos fijados y genera models/manifest.json con sus SHA-256.

Se ejecuta UNA VEZ en la instalación/compilación. En tiempo de ejecución la app es 100 % offline
y verifica los hashes del manifiesto antes de usar cada modelo."""
import hashlib
import json
import sys
import urllib.request
from pathlib import Path

BASE = "https://github.com/k2-fsa/sherpa-onnx/releases/download"
MODELS = {
    "speaker": {
        "file": "wespeaker_en_voxceleb_resnet34_LM.onnx",
        "url": f"{BASE}/speaker-recongition-models/wespeaker_en_voxceleb_resnet34_LM.onnx",
        "sha256_expected": "ce2c5db3fb2c438f1d58de35577c951bc27ea0d41ef74968de4a480a1a59e39b",
        "description": "WeSpeaker ResNet34-LM entrenado en VoxCeleb2 (embeddings 256-d). "
        "EER publicado VoxCeleb1-O ~0.72 % (Wang et al., ICASSP 2023).",
    },
    "vad": {
        "file": "silero_vad.onnx",
        "url": f"{BASE}/asr-models/silero_vad.onnx",
        "sha256_expected": "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6",
        "description": "Silero VAD (ONNX).",
    },
}

def sha(p: Path) -> str:
    h = hashlib.sha256()
    h.update(p.read_bytes())
    return h.hexdigest()

def main() -> None:
    out = Path(sys.argv[1] if len(sys.argv) > 1 else Path(__file__).resolve().parent.parent / "models")
    out.mkdir(parents=True, exist_ok=True)
    man = {"models": {}}
    for k, m in MODELS.items():
        dst = out / m["file"]
        if not dst.exists():
            print("Descargando", m["url"])
            urllib.request.urlretrieve(m["url"], dst)
        h = sha(dst)
        if h != m["sha256_expected"]:
            raise SystemExit(f"Hash inesperado para {k}: {h}")
        man["models"][k] = {**m, "sha256": h}
        print(k, man["models"][k]["sha256"])
    (out / "manifest.json").write_text(json.dumps(man, indent=2, ensure_ascii=False))

if __name__ == "__main__":
    main()
