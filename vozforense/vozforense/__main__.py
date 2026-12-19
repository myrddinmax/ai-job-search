"""Lanzador: inicia el servidor local (127.0.0.1) y abre el navegador."""
from __future__ import annotations

import argparse
import socket
import sys
import threading
import time
import webbrowser


def free_port(preferred: int = 8765) -> int:
    for p in (preferred, 0):
        s = socket.socket()
        try:
            s.bind(("127.0.0.1", p))
            port = s.getsockname()[1]
            s.close()
            return int(port)
        except OSError:
            s.close()
    raise RuntimeError("Sin puertos libres")


def selftest() -> int:
    """Verifica modelos, ffmpeg y el pipeline sobre una señal (no emite conclusiones)."""
    import numpy as np

    from . import core

    man = core.verify_models()
    print("Modelos OK:", {k: v["sha256"][:12] for k, v in man["models"].items()})
    print("ffmpeg:", core.ffmpeg_exe())
    rng = np.random.default_rng(0)
    x = (0.1 * rng.standard_normal(core.SR * 3)).astype(np.float32)
    print("VAD sobre ruido blanco (esperado ~0 s de habla):", sum(s.end - s.start for s in core.vad_segments(x)))
    e = core.embedding(x)
    print("Embedding dim:", e.shape)
    import parselmouth  # noqa: F401
    print("AUTOTEST OK")
    return 0


def main() -> None:
    ap = argparse.ArgumentParser(prog="VozForense")
    ap.add_argument("--selftest", action="store_true")
    ap.add_argument("--no-browser", action="store_true")
    ap.add_argument("--port", type=int, default=8765)
    a = ap.parse_args()
    if a.selftest:
        sys.exit(selftest())
    import uvicorn

    from .server import app

    port = free_port(a.port)
    url = f"http://127.0.0.1:{port}/"
    print("=" * 60)
    print(" VozForense — comparación forense de hablantes")
    print(f" Abra {url} en su navegador. Cierre esta ventana para salir.")
    print(" Todo el procesamiento es local; ningún dato sale del equipo.")
    print("=" * 60)
    if not a.no_browser:
        threading.Thread(target=lambda: (time.sleep(1.5), webbrowser.open(url)), daemon=True).start()
    uvicorn.run(app, host="127.0.0.1", port=port, log_level="warning")


if __name__ == "__main__":
    main()
