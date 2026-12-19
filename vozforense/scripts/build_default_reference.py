"""Construye las poblaciones de referencia incluidas por defecto a partir del corpus público
OpenSLR SLR61 (Crowdsourced high-quality Argentinian Spanish, Guevara-Rukoz et al., LREC 2020,
licencia CC BY-SA 4.0). Variedad rioplatense, habla leída, alta calidad.

Para cada sexo se generan tres condiciones:
  - limpio: audio original
  - whatsapp: recodificación Opus 16 kbps (simulación de nota de voz)
  - telefono: AMR-NB 12.2 kbps 8 kHz (simulación de canal móvil)
Uso: python scripts/build_default_reference.py <carpeta_trabajo> <carpeta_salida_references>"""
import os
import subprocess
import sys
import urllib.request
import zipfile
from collections import defaultdict
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
from vozforense import core, refpop  # noqa: E402

URL = "https://www.openslr.org/resources/61/es_ar_{sex}.zip"
CONDS = {
    "limpio": None,
    "whatsapp": ["-c:a", "libopus", "-b:a", "16k", "-ar", "16000", "-ac", "1"],
    "telefono": ["-c:a", "libopencore_amrnb", "-b:a", "12.2k", "-ar", "8000", "-ac", "1"],
}
EXT = {"limpio": ".wav", "whatsapp": ".ogg", "telefono": ".amr"}
FILES_PER_SPK = int(os.environ.get("VF_FILES_PER_SPK", "8"))


def main() -> None:
    work = Path(sys.argv[1])
    out = Path(sys.argv[2])
    out.mkdir(parents=True, exist_ok=True)
    os.environ["VOZFORENSE_DATA"] = str(work / "appdata")
    log = core.AuditLog(work / "build_log.jsonl")
    ff = core.ffmpeg_exe()
    for sex, sex_es in (("female", "femenino"), ("male", "masculino")):
        z = work / f"es_ar_{sex}.zip"
        if not z.exists():
            print("Descargando", URL.format(sex=sex), flush=True)
            urllib.request.urlretrieve(URL.format(sex=sex), z)
        raw = work / f"raw_{sex}"
        if not raw.exists():
            with zipfile.ZipFile(z) as zf:
                zf.extractall(raw)
        by_spk = defaultdict(list)
        for w in sorted(raw.rglob("*.wav")):
            parts = w.stem.split("_")  # p.ej. arf_00295_00143602447
            by_spk[parts[0] + "_" + parts[1]].append(w)
        print(sex, "hablantes:", len(by_spk), flush=True)
        for cond, args in CONDS.items():
            cdir = work / f"{sex}_{cond}"
            if args is not None and cond == "telefono":
                # comprobar que el ffmpeg disponible tiene AMR; si no, usar GSM vía 8 kHz
                test = subprocess.run([ff, "-hide_banner", "-encoders"], capture_output=True, text=True).stdout
                if "amrnb" not in test:
                    args = ["-c:a", "libgsm", "-ar", "8000", "-ac", "1"] if "libgsm" in test else \
                           ["-c:a", "pcm_mulaw", "-ar", "8000", "-ac", "1"]
                    EXT["telefono"] = ".wav" if "pcm_mulaw" in args else ".gsm"
            for spk, fl in by_spk.items():
                d = cdir / spk
                d.mkdir(parents=True, exist_ok=True)
                for w in fl[:FILES_PER_SPK]:
                    dst = d / (w.stem + EXT[cond])
                    if dst.exists():
                        continue
                    if args is None:
                        dst.write_bytes(w.read_bytes())
                    else:
                        subprocess.run([ff, "-nostdin", "-v", "error", "-y", "-i", str(w), *args, str(dst)], check=True)
            meta = refpop.build_reference(
                str(cdir), f"SLR61 rioplatense {sex_es} — {cond}",
                {"limpio": "Habla leída, micrófono de alta calidad (ambas muestras)",
                 "whatsapp": "Ambas muestras recodificadas Opus 16 kbps (simulación nota de voz)",
                 "telefono": "Ambas muestras por códec telefónico de banda angosta 8 kHz (simulación)"}[cond],
                sex_es, "español rioplatense (Argentina) — NO paraguayo", None, log,
                lambda m, p: print(f"  [{cond}] {p*100:5.1f}% {m}", flush=True) if int(p * 1000) % 50 == 0 else None,
                out_dir=out, ref_id_override=f"slr61_{sex}_{cond}",
            )
            print(sex, cond, meta["metrics"], "sanidad", meta["sanity_ok"], flush=True)


if __name__ == "__main__":
    main()
