"""Casos, muestras (dubitada/indubitada), procesamiento con linaje y comparación con LR."""
from __future__ import annotations

import json
import os
import shutil
import sqlite3
import stat
import uuid
from pathlib import Path
from typing import Any, Dict, List, Optional

import numpy as np

from . import core, phonetic, refpop, stats

SCHEMA_VERSION = 1
MIGRATIONS = {
    1: """
    CREATE TABLE cases(id TEXT PRIMARY KEY, number TEXT, title TEXT, court TEXT, expert TEXT,
        expert_license TEXT, created_utc TEXT, notes TEXT);
    CREATE TABLE samples(id TEXT PRIMARY KEY, case_id TEXT, role TEXT CHECK(role IN ('dubitada','indubitada')),
        label TEXT, original_name TEXT, stored_path TEXT, sha256 TEXT, ingested_utc TEXT,
        provenance TEXT, probe TEXT, regions TEXT, channel INTEGER, processed TEXT);
    CREATE TABLE analyses(id TEXT PRIMARY KEY, case_id TEXT, created_utc TEXT, result TEXT);
    CREATE TABLE settings_changes(id INTEGER PRIMARY KEY AUTOINCREMENT, case_id TEXT, ts_utc TEXT,
        key TEXT, old TEXT, new TEXT, reason TEXT);
    """
}

DEFAULT_SETTINGS: Dict[str, Any] = {**core.DEFAULT_GATE, "f0_min": 60.0, "f0_max": 450.0, "bootstrap_n": 300}


class Store:
    def __init__(self, root: Optional[Path] = None):
        self.root = root or core.data_dir()
        self.db_path = self.root / "vozforense.sqlite"
        self.log = core.AuditLog(self.root / "audit_log.jsonl")
        self._migrate()

    def db(self) -> sqlite3.Connection:
        c = sqlite3.connect(self.db_path)
        c.row_factory = sqlite3.Row
        return c

    def _migrate(self) -> None:
        with self.db() as c:
            v = c.execute("PRAGMA user_version").fetchone()[0]
            for ver in range(v + 1, SCHEMA_VERSION + 1):
                c.executescript(MIGRATIONS[ver])
                c.execute(f"PRAGMA user_version={ver}")

    # ------------------------------------------------------------------ casos
    def create_case(self, number: str, title: str, court: str, expert: str, license_: str, notes: str) -> str:
        cid = uuid.uuid4().hex[:12]
        with self.db() as c:
            c.execute("INSERT INTO cases VALUES(?,?,?,?,?,?,?,?)",
                      (cid, number, title, court, expert, license_, core.utcnow(), notes))
        (self.case_dir(cid) / "originals").mkdir(parents=True, exist_ok=True)
        self.log.write("case.create", case_id=cid, number=number, expert=expert)
        return cid

    def case_dir(self, cid: str) -> Path:
        return self.root / "cases" / cid

    def list_cases(self) -> List[Dict[str, Any]]:
        with self.db() as c:
            return [dict(r) for r in c.execute("SELECT * FROM cases ORDER BY created_utc DESC")]

    def get_case(self, cid: str) -> Dict[str, Any]:
        with self.db() as c:
            r = c.execute("SELECT * FROM cases WHERE id=?", (cid,)).fetchone()
        if not r:
            raise KeyError("Caso inexistente")
        return dict(r)

    # ------------------------------------------------------------------ configuración con registro
    def settings(self, cid: str) -> Dict[str, Any]:
        s = dict(DEFAULT_SETTINGS)
        with self.db() as c:
            for r in c.execute("SELECT key,new FROM settings_changes WHERE case_id=? ORDER BY id", (cid,)):
                s[r["key"]] = json.loads(r["new"])
        return s

    def change_setting(self, cid: str, key: str, value: Any, reason: str) -> None:
        if key not in DEFAULT_SETTINGS:
            raise KeyError(key)
        if not reason.strip():
            raise ValueError("Debe justificar el cambio de parámetro")
        old = self.settings(cid)[key]
        value = type(DEFAULT_SETTINGS[key])(value)
        with self.db() as c:
            c.execute("INSERT INTO settings_changes(case_id,ts_utc,key,old,new,reason) VALUES(?,?,?,?,?,?)",
                      (cid, core.utcnow(), key, json.dumps(old), json.dumps(value), reason))
        self.log.write("settings.change", case_id=cid, key=key, old=old, new=value, reason=reason)

    def setting_deviations(self, cid: str) -> List[Dict[str, Any]]:
        with self.db() as c:
            return [dict(r) for r in c.execute("SELECT * FROM settings_changes WHERE case_id=? ORDER BY id", (cid,))]

    # ------------------------------------------------------------------ muestras
    def add_sample(self, cid: str, role: str, src: Path, original_name: str, label: str, provenance: str) -> str:
        if role not in ("dubitada", "indubitada"):
            raise ValueError("Rol inválido")
        self.get_case(cid)
        sid = uuid.uuid4().hex[:12]
        h = core.sha256_file(src)
        dst = self.case_dir(cid) / "originals" / f"{sid}_{Path(original_name).name}"
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(src, dst)
        if core.sha256_file(dst) != h:
            raise RuntimeError("Copia del original no coincide con el hash")
        os.chmod(dst, stat.S_IREAD)  # original inmutable (solo lectura)
        info = core.probe(dst)
        with self.db() as c:
            c.execute("INSERT INTO samples VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)",
                      (sid, cid, role, label, original_name, str(dst), h, core.utcnow(), provenance,
                       json.dumps(info), "[]", None, None))
        self.log.write("sample.ingest", case_id=cid, sample_id=sid, role=role, file=original_name, sha256=h,
                       provenance=provenance)
        return sid

    def samples(self, cid: str) -> List[Dict[str, Any]]:
        with self.db() as c:
            rows = [dict(r) for r in c.execute("SELECT * FROM samples WHERE case_id=? ORDER BY role, ingested_utc", (cid,))]
        for r in rows:
            for k in ("probe", "regions", "processed"):
                r[k] = json.loads(r[k]) if r[k] else None
        return rows

    def sample(self, sid: str) -> Dict[str, Any]:
        with self.db() as c:
            r = c.execute("SELECT * FROM samples WHERE id=?", (sid,)).fetchone()
        if not r:
            raise KeyError("Muestra inexistente")
        d = dict(r)
        for k in ("probe", "regions", "processed"):
            d[k] = json.loads(d[k]) if d[k] else None
        return d

    def verify_sample(self, s: Dict[str, Any]) -> None:
        h = core.sha256_file(Path(s["stored_path"]))
        if h != s["sha256"]:
            self.log.write("custody.violation", sample_id=s["id"], expected=s["sha256"], got=h)
            raise RuntimeError(f"CADENA DE CUSTODIA: el archivo {s['original_name']} fue alterado")

    def set_regions(self, sid: str, regions: List[List[float]], channel: Optional[int]) -> None:
        clean = sorted([[float(a), float(b)] for a, b in regions if b > a])
        with self.db() as c:
            c.execute("UPDATE samples SET regions=?, channel=?, processed=NULL WHERE id=?",
                      (json.dumps(clean), channel, sid))
        self.log.write("sample.regions", sample_id=sid, regions=clean, channel=channel)

    def load_audio(self, s: Dict[str, Any]) -> np.ndarray:
        self.verify_sample(s)
        x = core.decode(Path(s["stored_path"]), s.get("channel"))
        if s.get("regions"):
            parts = [x[int(a * core.SR) : int(b * core.SR)] for a, b in s["regions"]]
            x = np.concatenate([p for p in parts if len(p)]).astype(np.float32)
        return x

    def process_sample(self, sid: str) -> Dict[str, Any]:
        s = self.sample(sid)
        st = self.settings(s["case_id"])
        x = self.load_audio(s)
        segs = core.vad_segments(x)
        sp = core.speech_only(x, segs)
        q = core.quality(x, segs, st)
        integ = integrity_checks(x)
        res: Dict[str, Any] = {
            "lineage": {
                "original_sha256": s["sha256"],
                "derivation": "ffmpeg -> PCM float32 mono 16 kHz"
                + (f", canal {s['channel']}" if s.get("channel") is not None else "")
                + (f", regiones {s['regions']}" if s.get("regions") else ""),
                "vad": "Silero VAD thr=0.5 min_sil=0.25 s min_speech=0.25 s",
            },
            "segments": [[round(g.start, 2), round(g.end, 2)] for g in segs],
            "quality": q.to_dict(),
            "integrity": integ,
            "derived_sha256": core.sha256_json(np.round(x, 6).tolist()[:: max(1, len(x) // 100000)]),
        }
        if len(sp) >= core.SR:
            res["phonetic"] = phonetic.analyze(sp, segs, st["f0_min"], st["f0_max"])
            emb = core.embedding(sp)
            np.save(self.case_dir(s["case_id"]) / f"emb_{sid}.npy", emb)
        with self.db() as c:
            c.execute("UPDATE samples SET processed=? WHERE id=?", (json.dumps(res), sid))
        self.log.write("sample.process", sample_id=sid, quality=res["quality"], integrity=integ["flags"])
        return res

    # ------------------------------------------------------------------ comparación
    def compare(self, cid: str, dub_ids: List[str], indub_ids: List[str], ref_id: Optional[str],
                integrity_review_ack: bool = False) -> Dict[str, Any]:
        case = self.get_case(cid)
        st = self.settings(cid)
        dubs = [self.sample(i) for i in dub_ids]
        inds = [self.sample(i) for i in indub_ids]
        if not dubs or not inds:
            raise ValueError("Seleccione al menos una dubitada y una indubitada")
        for s in dubs:
            if s["role"] != "dubitada":
                raise ValueError(f"{s['label']} no es dubitada")
        for s in inds:
            if s["role"] != "indubitada":
                raise ValueError(f"{s['label']} no es indubitada")
        for s in dubs + inds:
            self.verify_sample(s)
            if not s["processed"]:
                s["processed"] = self.process_sample(s["id"])
        result: Dict[str, Any] = {
            "case": case,
            "created_utc": core.utcnow(),
            "app_version": core.APP_VERSION,
            "settings": st,
            "deviations": self.setting_deviations(cid),
            "dubitadas": [_summ(s) for s in dubs],
            "indubitadas": [_summ(s) for s in inds],
            "blocking": [],
            "alerts": [],
            "lr": None,
        }
        for s in dubs + inds:
            q = s["processed"]["quality"]
            result["blocking"] += [f"[{s['role']} {s['label']}] {b}" for b in q["blocking"]]
            result["alerts"] += [f"[{s['role']} {s['label']}] {w}" for w in q["warnings"]]
            for fl in s["processed"]["integrity"]["flags"]:
                msg = f"[{s['role']} {s['label']}] Integridad: {fl}"
                if integrity_review_ack:
                    result["alerts"].append(msg + " (revisado por el perito)")
                else:
                    result["blocking"].append(msg + " — requiere revisión humana explícita")
        for d in dubs:
            for i in inds:
                result["alerts"] += [
                    f"[{d['label']} vs {i['label']}] {m}"
                    for m in core.channel_mismatch(d["processed"]["quality"], i["processed"]["quality"],
                                                   (d["probe"] or {}).get("codec", ""),
                                                   (i["probe"] or {}).get("codec", ""))
                ]
        man = core.verify_models()
        result["models"] = {k: {"file": v["file"], "sha256": v["sha256"], "description": v["description"]}
                            for k, v in man["models"].items()}

        # fonético (siempre como apoyo)
        ref_meta = None
        if ref_id:
            ref_meta, ref_arr = refpop.load_reference(ref_id)
            result["reference"] = {k: v for k, v in ref_meta.items() if k not in ("skipped",)}
        pa = _merge_phon([s["processed"].get("phonetic", {}) for s in dubs])
        pb = _merge_phon([s["processed"].get("phonetic", {}) for s in inds])
        result["phonetic"] = phonetic.compare(pa, pb, ref_meta["phonetic_population"] if ref_meta else None)
        result["phonetic_raw"] = {"dubitada": pa, "indubitada": pb}

        # rama ASV
        if not ref_meta:
            result["blocking"].append("No hay población de referencia/calibración seleccionada: no se emite LR")
        elif not ref_meta.get("sanity_ok"):
            result["blocking"].append("La calibración seleccionada no superó la prueba de sanidad")
        elif ref_meta["speaker_model_sha256"] != man["models"]["speaker"]["sha256"]:
            result["blocking"].append("La calibración fue generada con otro modelo de embeddings")
        ed = _mean_emb([self.case_dir(cid) / f"emb_{s['id']}.npy" for s in dubs])
        ei = _mean_emb([self.case_dir(cid) / f"emb_{s['id']}.npy" for s in inds])
        if ed is None or ei is None:
            result["blocking"].append("Habla neta insuficiente para extraer embedding")
        else:
            raw = float(ed @ ei)
            result["asv"] = {"cosine": round(raw, 4)}
            if ref_meta:
                cohort = ref_arr["cohort"]
                norm = stats.as_norm(raw, ed, ei, cohort, ref_meta["top_k"])
                cal = ref_meta["calibration"]
                llr = cal["a"] * norm + cal["b"]
                l10 = llr / stats.LN10
                lo_b, hi_b = ref_meta["bounds_log10"]
                ci = stats.bootstrap_log10lr(norm, ref_arr["tar_s"], ref_arr["non_s"], int(st["bootstrap_n"]))
                reported = stats.cap(l10, lo_b, hi_b)
                result["asv"].update(
                    as_norm_score=round(norm, 4),
                    log10lr_uncapped=round(l10, 3),
                    log10lr=round(reported, 3),
                    capped=reported != l10,
                    bounds_log10=[round(lo_b, 2), round(hi_b, 2)],
                    ci95_log10=[round(stats.cap(ci[0], lo_b, hi_b), 3), round(stats.cap(ci[1], lo_b, hi_b), 3)],
                )
                dnet = min(s["processed"]["quality"]["net_speech_s"] for s in dubs)
                if ref_meta.get("crop_s") and abs(dnet - ref_meta["crop_s"]) > max(5.0, 0.5 * ref_meta["crop_s"]):
                    result["alerts"].append(
                        f"La duración de habla neta de la dubitada ({dnet:.0f} s) difiere de la usada en la "
                        f"calibración ({ref_meta['crop_s']} s): la calibración puede no ser representativa"
                    )
                if not result["blocking"]:
                    lr = 10 ** reported
                    result["lr"] = {
                        "log10lr": round(reported, 3),
                        "lr": lr,
                        "ci95_log10": result["asv"]["ci95_log10"],
                        "verbal": stats.verbal_scale(reported),
                        "statement": _statement(reported),
                    }
                    md = result["phonetic"]["mahalanobis_diag"]
                    if md is not None:
                        if reported >= 2 and md > 3.0:
                            result["alerts"].append(
                                "DIVERGENCIA: el LR automático apoya Hp pero los parámetros fonéticos difieren "
                                f"marcadamente (Mahalanobis {md}). Revisión del perito requerida.")
                        if reported <= -2 and md < 1.0:
                            result["alerts"].append(
                                "DIVERGENCIA: el LR automático apoya Hd pero los parámetros fonéticos son muy "
                                f"similares (Mahalanobis {md}). Revisión del perito requerida.")
        result["limitations"] = limitations(result, ref_meta)
        aid = uuid.uuid4().hex[:12]
        result["id"] = aid
        result["config_hash"] = core.sha256_json(st)
        with self.db() as c:
            c.execute("INSERT INTO analyses VALUES(?,?,?,?)", (aid, cid, result["created_utc"],
                                                               json.dumps(result, default=str)))
        self.log.write("analysis.run", case_id=cid, analysis_id=aid, dub=dub_ids, indub=indub_ids, ref=ref_id,
                       lr=result["lr"], blocking=result["blocking"], config_hash=result["config_hash"],
                       function="cases.Store.compare")
        return result

    def analyses(self, cid: str) -> List[Dict[str, Any]]:
        with self.db() as c:
            return [json.loads(r["result"]) for r in
                    c.execute("SELECT result FROM analyses WHERE case_id=? ORDER BY created_utc DESC", (cid,))]

    def analysis(self, aid: str) -> Dict[str, Any]:
        with self.db() as c:
            r = c.execute("SELECT result FROM analyses WHERE id=?", (aid,)).fetchone()
        if not r:
            raise KeyError("Análisis inexistente")
        return dict(json.loads(r["result"]))


def _summ(s: Dict[str, Any]) -> Dict[str, Any]:
    return {k: s[k] for k in ("id", "label", "role", "original_name", "sha256", "ingested_utc", "provenance",
                              "probe", "regions", "channel")} | {
        "quality": s["processed"]["quality"], "integrity": s["processed"]["integrity"],
        "lineage": s["processed"]["lineage"]}


def _mean_emb(paths: List[Path]) -> Optional[np.ndarray]:
    es = [np.load(p) for p in paths if p.exists()]
    if len(es) != len(paths) or not es:
        return None
    m = np.mean(es, axis=0)
    return np.asarray(m / np.linalg.norm(m))


def _merge_phon(ps: List[Dict[str, Any]]) -> Dict[str, Any]:
    out: Dict[str, Any] = {}
    for key, _ in phonetic.COMPARE_KEYS:
        vals = [p[key] for p in ps if p.get(key) is not None]
        if vals:
            out[key] = round(float(np.mean(vals)), 3)
    out["f0_values"] = sum((p.get("f0_values", []) for p in ps), [])
    out["f1f2_points"] = sum((p.get("f1f2_points", []) for p in ps), [])
    return out


def _statement(l10: float) -> str:
    lr = 10 ** abs(l10)
    n = f"{lr:,.0f}".replace(",", ".") if lr >= 10 else f"{lr:.1f}".replace(".", ",")
    if l10 >= 0:
        return (f"Los resultados obtenidos son aproximadamente {n} veces más probables si la voz de la muestra "
                "dubitada pertenece al hablante de la muestra indubitada (Hp) que si pertenece a otro hablante "
                "de la población de referencia pertinente (Hd).")
    return (f"Los resultados obtenidos son aproximadamente {n} veces más probables si la voz de la muestra "
            "dubitada pertenece a otro hablante de la población de referencia pertinente (Hd) que si pertenece "
            "al hablante de la muestra indubitada (Hp).")


def integrity_checks(x: np.ndarray) -> Dict[str, Any]:
    """Controles básicos de integridad computados sobre la señal.
    NO incluye detección de voz sintética/convertida (anti-spoofing): ver limitaciones."""
    flags: List[str] = []
    zero = (x == 0.0)
    runs = []
    if zero.any():
        d = np.diff(np.concatenate([[0], zero.astype(int), [0]]))
        starts, ends = np.where(d == 1)[0], np.where(d == -1)[0]
        for a, b in zip(starts, ends):
            if (b - a) > core.SR * 0.02 and a > core.SR * 0.1 and b < len(x) - core.SR * 0.1:
                runs.append([round(a / core.SR, 2), round(b / core.SR, 2)])
    if runs:
        flags.append(f"{len(runs)} tramo(s) de silencio digital absoluto interno (posible edición/inserción)")
    dx = np.abs(np.diff(x))
    thr = max(float(np.percentile(dx, 99.99)) * 3, 0.5)
    jumps = np.where(dx > thr)[0]
    if len(jumps):
        flags.append(f"{len(jumps)} discontinuidad(es) abrupta(s) de muestra (posible empalme)")
    return {
        "function": "cases.integrity_checks",
        "digital_silence_runs": runs[:50],
        "discontinuities_s": [round(j / core.SR, 3) for j in jumps[:50]],
        "flags": flags,
        "spoofing_detection": "NO IMPLEMENTADO",
    }


def limitations(r: Dict[str, Any], ref: Optional[Dict[str, Any]]) -> List[str]:
    L: List[str] = []
    for s in r["dubitadas"] + r["indubitadas"]:
        q = s["quality"]
        L.append(f"{s['role'].capitalize()} '{s['label']}': habla neta {q['net_speech_s']} s de {q['duration_s']} s; "
                 f"SNR estimada {q['snr_db']} dB; ancho de banda efectivo ~{q['effective_bandwidth_hz']:.0f} Hz; "
                 f"códec de origen {(s.get('probe') or {}).get('codec', 'desconocido')}.")
    L.append("Discordancia de canal/códec: " + ("; ".join(a for a in r["alerts"] if "Discordancia" in a or "Códecs" in a)
                                               or "no se detectó discordancia marcada con los indicadores automáticos."))
    L.append("Idioma y variedad dialectal: el modelo de embeddings (WeSpeaker ResNet34-LM) fue entrenado con "
             "VoxCeleb2 (predominantemente inglés, multilingüe). " + (
                 f"La población de referencia declarada es '{ref['language']}', condición '{ref['condition']}', "
                 f"{ref['n_speakers']} hablantes." if ref else "No se seleccionó población de referencia."))
    L.append("Si no se dispone de un corpus de referencia representativo del español hablado en Paraguay "
             "(incluyendo contacto con guaraní/jopara), esa brecha constituye una limitación material de este "
             "informe y debe ser considerada por el juzgador.")
    L.append("Estado emocional, patológico, esfuerzo vocal o disimulo (disguise): no evaluados automáticamente; "
             "corresponde a la escucha y juicio del perito.")
    L.append("Anti-spoofing: este sistema NO implementa detección automática de voz sintética o convertida "
             "(deepfake). Los controles de integridad se limitan a silencios digitales y discontinuidades. "
             "Se requiere examen de autenticidad independiente si la autenticidad está en discusión.")
    L.append("Diarización automática no implementada: la aislación del hablante de interés se realiza por "
             "selección manual de regiones por el perito, registrada en el linaje de la muestra.")
    if ref:
        m = ref["metrics"]
        L.append(f"Desempeño validado de la calibración utilizada: EER {m['eer']*100:.2f} % "
                 f"(IC95 {m['eer_ci95'][0]*100:.2f}–{m['eer_ci95'][1]*100:.2f} %), Cllr (validación cruzada) "
                 f"{m['cllr_cv']:.3f}, Cllr_min {m['cllr_min']:.3f}. El LR informado se trunca a "
                 f"[{ref['bounds_log10'][0]:.2f}, {ref['bounds_log10'][1]:.2f}] en log10 según el tamaño de la validación.")
        L += ref.get("warnings", [])
    if r["deviations"]:
        L.append(f"Se modificaron {len(r['deviations'])} parámetro(s) respecto de la configuración por defecto (ver anexo).")
    return L
