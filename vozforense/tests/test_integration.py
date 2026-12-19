"""Pruebas de integración y de SANIDAD sobre voces reales etiquetadas.

Requiere los modelos (scripts/fetch_models.py) y un corpus etiquetado en VF_TEST_CORPUS
(<carpeta>/<hablante>/*.wav). Si no está disponible la prueba se OMITE (no se simula)."""
import itertools
import os
from pathlib import Path

import numpy as np
import pytest

CORPUS = os.environ.get("VF_TEST_CORPUS")
pytestmark = pytest.mark.skipif(not CORPUS or not Path(CORPUS).is_dir(), reason="VF_TEST_CORPUS no disponible")


@pytest.fixture(scope="module")
def env(tmp_path_factory):
    d = tmp_path_factory.mktemp("data")
    os.environ["VOZFORENSE_DATA"] = str(d)
    from vozforense import refpop
    refpop.MIN_SPEAKERS = 3
    return d


def test_sanity_same_vs_different_speaker(env):
    """Prueba de sanidad permanente: con calibración, pares mismo-hablante -> LR>1 en mediana,
    distinto-hablante -> LR<1 en mediana (validación cruzada por hablante)."""
    from vozforense import cases, refpop
    st = cases.Store()
    meta = refpop.build_reference(CORPUS, "t", "c", "mixto", "x", None, st.log, lambda m, p: None, with_phonetic=False)
    assert meta["sanity_ok"], meta["metrics"]
    assert meta["metrics"]["eer"] < 0.3


def test_embedding_discrimination(env):
    from vozforense import core
    E = {}
    for f in sorted(Path(CORPUS).rglob("*.wav")):
        x = core.decode(f)
        E[f] = (f.parent.name, core.embedding(core.speech_only(x, core.vad_segments(x))))
    tar, non = [], []
    for (a, (sa, ea)), (b, (sb, eb)) in itertools.combinations(E.items(), 2):
        (tar if sa == sb else non).append(float(ea @ eb))
    assert np.mean(tar) > np.mean(non) + 0.2


def test_full_flow_api(env):
    from fastapi.testclient import TestClient
    from vozforense.server import app
    from vozforense import refpop, cases
    c = TestClient(app)
    assert c.get("/api/status").json()["models_ok"]
    st = cases.Store()
    meta = refpop.build_reference(CORPUS, "t2", "c", "mixto", "x", None, st.log, lambda m, p: None)
    cid = c.post("/api/cases", json={"number": "1/26", "title": "t", "expert": "P"}).json()["id"]
    spk = sorted(p for p in Path(CORPUS).iterdir() if p.is_dir())
    longest = lambda d: max(d.glob("*.wav"), key=lambda f: f.stat().st_size)
    files = sorted(spk[0].glob("*.wav"), key=lambda f: -f.stat().st_size)
    ids = {}
    for role, f in (("dubitada", files[0]), ("indubitada", files[1]), ("indubitada", longest(spk[1]))):
        r = c.post(f"/api/cases/{cid}/samples", data={"role": role, "label": f.stem, "provenance": "test"},
                   files={"file": (f.name, f.read_bytes())})
        assert r.status_code == 200, r.text
        ids.setdefault(role, []).append(r.json()["id"])
    # sin calibración no hay LR
    r = c.post(f"/api/cases/{cid}/compare", json={"dubitadas": ids["dubitada"], "indubitadas": ids["indubitada"][:1]}).json()
    assert r["lr"] is None and r["blocking"]
    r = c.post(f"/api/cases/{cid}/compare", json={"dubitadas": ids["dubitada"], "indubitadas": ids["indubitada"][:1],
                                                 "reference_id": meta["id"], "integrity_review_ack": True}).json()
    assert "asv" in r
    for fmt in ("pdf", "docx"):
        assert c.get(f"/api/analyses/{r['id']}/report.{fmt}").status_code == 200
    a = c.get("/api/audit").json()
    assert a["verified"]
