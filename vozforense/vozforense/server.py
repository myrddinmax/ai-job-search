"""API local (FastAPI) — solo escucha en 127.0.0.1. Ningún dato sale del equipo."""
from __future__ import annotations

import shutil
import tempfile
import threading
import traceback
import uuid
from pathlib import Path
from typing import Any, Dict, List, Optional

import numpy as np
from fastapi import FastAPI, File, Form, HTTPException, UploadFile
from fastapi.responses import FileResponse, HTMLResponse, Response
from pydantic import BaseModel

from . import cases, core, refpop, report

app = FastAPI(title="VozForense", docs_url=None, redoc_url=None)
STORE: Optional[cases.Store] = None
JOBS: Dict[str, Dict[str, Any]] = {}
STATIC = Path(__file__).resolve().parent / "static"


def store() -> cases.Store:
    global STORE
    if STORE is None:
        STORE = cases.Store()
    return STORE


def _err(e: Exception) -> HTTPException:
    return HTTPException(400, f"{type(e).__name__}: {e}")


@app.get("/", response_class=HTMLResponse)
def index() -> str:
    return (STATIC / "index.html").read_text(encoding="utf-8")


@app.get("/api/status")
def status() -> Dict[str, Any]:
    try:
        man = core.verify_models()
        ok, msg = True, "Modelos verificados por hash"
    except Exception as e:
        man, ok, msg = {}, False, str(e)
    return {"version": core.APP_VERSION, "models_ok": ok, "models_msg": msg, "models": man.get("models", {}),
            "data_dir": str(core.data_dir()), "audit_ok": store().log.verify()}


class CaseIn(BaseModel):
    number: str
    title: str
    court: str = ""
    expert: str
    expert_license: str = ""
    notes: str = ""


@app.post("/api/cases")
def create_case(c: CaseIn) -> Dict[str, str]:
    return {"id": store().create_case(c.number, c.title, c.court, c.expert, c.expert_license, c.notes)}


@app.get("/api/cases")
def list_cases() -> List[Dict[str, Any]]:
    return store().list_cases()


@app.get("/api/cases/{cid}")
def get_case(cid: str) -> Dict[str, Any]:
    s = store()
    try:
        return {"case": s.get_case(cid), "samples": s.samples(cid), "settings": s.settings(cid),
                "defaults": cases.DEFAULT_SETTINGS, "deviations": s.setting_deviations(cid),
                "analyses": [{"id": a["id"], "created_utc": a["created_utc"], "lr": a["lr"],
                              "dub": [d["label"] for d in a["dubitadas"]],
                              "indub": [d["label"] for d in a["indubitadas"]], "blocking": a["blocking"]}
                             for a in s.analyses(cid)]}
    except Exception as e:
        raise _err(e)


@app.post("/api/cases/{cid}/samples")
async def upload(cid: str, role: str = Form(...), label: str = Form(...), provenance: str = Form(...),
                 file: UploadFile = File(...)) -> Dict[str, Any]:
    if not provenance.strip():
        raise HTTPException(400, "Debe documentar la procedencia / acreditación del origen")
    tmp = Path(tempfile.mkdtemp())
    try:
        p = tmp / Path(file.filename or "audio").name
        with open(p, "wb") as f:
            shutil.copyfileobj(file.file, f)
        sid = store().add_sample(cid, role, p, file.filename or "audio", label, provenance)
        proc = store().process_sample(sid)
        return {"id": sid, "processed": proc}
    except Exception as e:
        raise _err(e)
    finally:
        shutil.rmtree(tmp, ignore_errors=True)


class Regions(BaseModel):
    regions: List[List[float]]
    channel: Optional[int] = None


@app.post("/api/samples/{sid}/regions")
def regions(sid: str, r: Regions) -> Dict[str, Any]:
    try:
        store().set_regions(sid, r.regions, r.channel)
        return store().process_sample(sid)
    except Exception as e:
        raise _err(e)


@app.get("/api/samples/{sid}/audio")
def audio(sid: str) -> FileResponse:
    s = store().sample(sid)
    store().verify_sample(s)
    return FileResponse(s["stored_path"], filename=s["original_name"])


@app.get("/api/samples/{sid}/spectrogram")
def spectrogram(sid: str, narrow: int = 0, t0: float = 0.0, t1: float = 0.0) -> Response:
    s = store().sample(sid)
    store().verify_sample(s)
    x = core.decode(Path(s["stored_path"]), s.get("channel"))
    a = int(t0 * core.SR)
    b = int(t1 * core.SR) if t1 > t0 else len(x)
    seg = x[a:b]
    regs = [[r0 - t0, r1 - t0] for r0, r1 in (s.get("regions") or [])]
    return Response(report.spectrogram_png(seg, bool(narrow), regs), media_type="image/png")


class Setting(BaseModel):
    key: str
    value: Any
    reason: str


@app.post("/api/cases/{cid}/settings")
def change_setting(cid: str, s: Setting) -> Dict[str, Any]:
    try:
        store().change_setting(cid, s.key, s.value, s.reason)
        return store().settings(cid)
    except Exception as e:
        raise _err(e)


class CompareIn(BaseModel):
    dubitadas: List[str]
    indubitadas: List[str]
    reference_id: Optional[str] = None
    integrity_review_ack: bool = False


@app.post("/api/cases/{cid}/compare")
def compare(cid: str, c: CompareIn) -> Dict[str, Any]:
    try:
        return store().compare(cid, c.dubitadas, c.indubitadas, c.reference_id, c.integrity_review_ack)
    except Exception as e:
        traceback.print_exc()
        raise _err(e)


@app.get("/api/analyses/{aid}")
def get_analysis(aid: str) -> Dict[str, Any]:
    return store().analysis(aid)


@app.get("/api/analyses/{aid}/plot/{kind}")
def plot(aid: str, kind: str) -> Response:
    r = store().analysis(aid)
    raw = r["phonetic_raw"]
    if kind == "f0":
        png = report.f0_png(raw["dubitada"].get("f0_values", []), raw["indubitada"].get("f0_values", []))
    elif kind == "f1f2":
        png = report.f1f2_png(raw["dubitada"].get("f1f2_points", []), raw["indubitada"].get("f1f2_points", []))
    elif kind == "lr" and r["lr"]:
        png = report.lr_scale_png(r["lr"]["log10lr"], tuple(r["lr"]["ci95_log10"]), tuple(r["asv"]["bounds_log10"]))
    elif kind == "tippett" and r.get("reference"):
        _, arr = refpop.load_reference(r["reference"]["id"])
        png = report.tippett_png(arr["cv_tar"], arr["cv_non"], r["lr"]["log10lr"] if r["lr"] else None)
    else:
        raise HTTPException(404, "Gráfico no disponible")
    return Response(png, media_type="image/png")


@app.get("/api/analyses/{aid}/report.{fmt}")
def get_report(aid: str, fmt: str) -> FileResponse:
    r = store().analysis(aid)
    if r.get("reference") and r["lr"]:
        _, arr = refpop.load_reference(r["reference"]["id"])
        r["reference_tippett_png"] = report.tippett_png(arr["cv_tar"], arr["cv_non"], r["lr"]["log10lr"])
    out = store().case_dir(r["case"]["id"]) / f"informe_{aid}.{fmt}"
    if fmt == "docx":
        report.build_docx(r, out)
    elif fmt == "pdf":
        report.build_pdf(r, out)
    else:
        raise HTTPException(400, "Formato no soportado")
    store().log.write("report.generate", analysis_id=aid, format=fmt, sha256=core.sha256_file(out))
    return FileResponse(out, filename=out.name)


# ---------------------------------------------------------------- poblaciones de referencia
@app.get("/api/references")
def references() -> List[Dict[str, Any]]:
    return refpop.list_references()


class RefIn(BaseModel):
    folder: str
    name: str
    condition: str
    sex: str
    language: str
    crop_s: Optional[float] = None


@app.post("/api/references")
def build_ref(r: RefIn) -> Dict[str, str]:
    jid = uuid.uuid4().hex[:8]
    JOBS[jid] = {"msg": "Iniciando", "p": 0.0, "done": False, "error": None, "result": None}

    def prog(m: str, p: float) -> None:
        JOBS[jid].update(msg=m, p=p)

    def run() -> None:
        try:
            JOBS[jid]["result"] = refpop.build_reference(r.folder, r.name, r.condition, r.sex, r.language,
                                                         r.crop_s, store().log, prog)
        except Exception as e:
            traceback.print_exc()
            JOBS[jid]["error"] = str(e)
        JOBS[jid]["done"] = True

    threading.Thread(target=run, daemon=True).start()
    return {"job": jid}


@app.get("/api/jobs/{jid}")
def job(jid: str) -> Dict[str, Any]:
    return JOBS[jid]


@app.get("/api/references/{rid}/{name}")
def ref_file(rid: str, name: str) -> FileResponse:
    if name not in ("tippett.png", "det.png", "dossier_validacion.pdf"):
        raise HTTPException(404)
    return FileResponse(refpop.ref_path(rid) / name)


@app.get("/api/audit")
def audit(case_id: Optional[str] = None) -> Dict[str, Any]:
    e = store().log.entries()
    if case_id:
        e = [x for x in e if x["details"].get("case_id") == case_id]
    return {"verified": store().log.verify(), "entries": e[-500:]}


def _unused() -> None:  # evita advertencia de import no usado en mypy
    _ = np
