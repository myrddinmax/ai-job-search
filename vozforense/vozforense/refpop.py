"""Población de referencia, calibración score->LR y dossier de validación.

Estructura esperada del corpus: <carpeta>/<id_hablante>/<archivos de audio>
(al menos 2 grabaciones por hablante; se recomiendan >= 30 hablantes del mismo
sexo, idioma/variedad y condición de canal que el caso)."""
from __future__ import annotations

import itertools
import json
import uuid
from pathlib import Path
from typing import Any, Callable, Dict, List, Optional, Tuple

import numpy as np

from . import core, phonetic, stats

AUDIO_EXT = {".wav", ".flac", ".mp3", ".ogg", ".opus", ".m4a", ".aac", ".amr", ".gsm", ".wma", ".mp4", ".3gp", ".webm"}
MIN_SPEAKERS = 10
RECOMMENDED_SPEAKERS = 30
MAX_NON_TRIALS = 40000
MAX_TAR_PER_SPK = 60


def refs_dir() -> Path:
    d = core.data_dir() / "references"
    d.mkdir(parents=True, exist_ok=True)
    return d


def bundled_refs_dir() -> Path:
    """Poblaciones de referencia incluidas con la instalación (solo lectura)."""
    return core.resource_dir() / "references"


def ref_path(ref_id: str) -> Path:
    if not ref_id.replace("-", "").replace("_", "").isalnum():
        raise ValueError("Identificador inválido")
    for base in (refs_dir(), bundled_refs_dir()):
        if (base / ref_id / "meta.json").exists():
            return base / ref_id
    raise KeyError(f"Población de referencia {ref_id} inexistente")


def list_references() -> List[Dict[str, Any]]:
    out = []
    for base, origin in ((bundled_refs_dir(), "incluida"), (refs_dir(), "local")):
        if base.exists():
            for p in sorted(base.glob("*/meta.json")):
                m = json.loads(p.read_text(encoding="utf-8"))
                m["origin"] = origin
                m.pop("skipped", None)
                out.append(m)
    return out


def load_reference(ref_id: str) -> Tuple[Dict[str, Any], Dict[str, np.ndarray]]:
    d = ref_path(ref_id)
    meta = json.loads((d / "meta.json").read_text(encoding="utf-8"))
    if core.sha256_file(d / "data.npz") != meta["data_sha256"]:
        raise RuntimeError("La calibración fue alterada: hash de datos no coincide")
    arr = dict(np.load(d / "data.npz"))
    return meta, arr


def crop_speech(speech: np.ndarray, seconds: Optional[float]) -> np.ndarray:
    if not seconds:
        return speech
    n = int(seconds * core.SR)
    if len(speech) <= n:
        return speech
    start = (len(speech) - n) // 2  # tramo central, determinista
    return speech[start : start + n]


def cohort_scores_excluding(score_mat: np.ndarray, excl: List[int], top_k: int) -> Tuple[float, float]:
    row = np.delete(score_mat, excl)
    k = min(top_k, len(row))
    top = np.sort(row)[-k:]
    return float(top.mean()), max(float(top.std()), 1e-6)


def build_reference(
    folder: str,
    name: str,
    condition: str,
    sex: str,
    language: str,
    crop_s: Optional[float],
    log: core.AuditLog,
    progress: Callable[[str, float], None],
    with_phonetic: bool = True,
    top_k: int = 200,
    out_dir: Optional[Path] = None,
    ref_id_override: Optional[str] = None,
    max_files_per_speaker: Optional[int] = None,
) -> Dict[str, Any]:
    root = Path(folder)
    if not root.is_dir():
        raise ValueError(f"No existe la carpeta {folder}")
    spk_dirs = sorted([d for d in root.iterdir() if d.is_dir()])
    files: List[Tuple[str, Path]] = []
    for d in spk_dirs:
        fl = sorted(f for f in d.rglob("*") if f.suffix.lower() in AUDIO_EXT)
        if max_files_per_speaker:
            fl = fl[:max_files_per_speaker]
        if len(fl) >= 2:
            files += [(d.name, f) for f in fl]
    speakers = sorted({s for s, _ in files})
    if len(speakers) < MIN_SPEAKERS:
        raise ValueError(
            f"Se requieren al menos {MIN_SPEAKERS} hablantes con >= 2 grabaciones; hay {len(speakers)}"
        )
    man = core.verify_models()
    embs, spk_idx, hashes, nets, phon = [], [], [], [], []
    skipped = []
    for i, (spk, f) in enumerate(files):
        progress(f"Procesando {spk}/{f.name}", 0.8 * i / len(files))
        try:
            x = core.decode(f)
            segs = core.vad_segments(x)
            sp = core.speech_only(x, segs)
            if len(sp) < core.SR * 1.0:
                skipped.append(f"{f} (habla neta < 1 s)")
                continue
            sp = crop_speech(sp, crop_s)
            embs.append(core.embedding(sp))
            spk_idx.append(speakers.index(spk))
            hashes.append(core.sha256_file(f))
            nets.append(len(sp) / core.SR)
            if with_phonetic:
                try:
                    phon.append(phonetic.analyze(sp, segs))
                except Exception:
                    phon.append({})
        except Exception as e:
            skipped.append(f"{f} ({e})")
    E = np.array(embs)
    S = np.array(spk_idx)
    n_spk_eff = len(set(S.tolist()))
    if n_spk_eff < MIN_SPEAKERS:
        raise ValueError(f"Tras el control solo quedan {n_spk_eff} hablantes válidos")
    progress("Generando comparaciones", 0.82)
    rng = np.random.default_rng(20240501)
    cohort = np.array([E[S == k].mean(0) for k in range(len(speakers)) if (S == k).any()])
    cohort_spk = np.array([k for k in range(len(speakers)) if (S == k).any()])
    cohort /= np.linalg.norm(cohort, axis=1, keepdims=True)
    CS = E @ cohort.T  # (files, cohort)

    tar_pairs: List[Tuple[int, int]] = []
    for k in set(S.tolist()):
        idx = np.where(S == k)[0]
        pairs = list(itertools.combinations(idx.tolist(), 2))
        if len(pairs) > MAX_TAR_PER_SPK:
            pairs = [pairs[j] for j in rng.choice(len(pairs), MAX_TAR_PER_SPK, replace=False)]
        tar_pairs += pairs
    n = len(E)
    all_non = n * (n - 1) // 2 - len(tar_pairs)
    non_pairs: List[Tuple[int, int]] = []
    seen = set()
    target_n = min(MAX_NON_TRIALS, all_non)
    while len(non_pairs) < target_n:
        i, j = rng.integers(0, n, 2)
        if S[i] == S[j] or (min(i, j), max(i, j)) in seen:
            continue
        seen.add((min(i, j), max(i, j)))
        non_pairs.append((int(min(i, j)), int(max(i, j))))

    def score(i: int, j: int) -> float:
        raw = float(E[i] @ E[j])
        excl = [int(np.where(cohort_spk == S[i])[0][0]), int(np.where(cohort_spk == S[j])[0][0])]
        me, se = cohort_scores_excluding(CS[i], excl, top_k)
        mt, st = cohort_scores_excluding(CS[j], excl, top_k)
        return 0.5 * ((raw - me) / se + (raw - mt) / st)

    tar_s = np.array([score(i, j) for i, j in tar_pairs])
    non_s = np.array([score(i, j) for i, j in non_pairs])
    tar_raw = np.array([float(E[i] @ E[j]) for i, j in tar_pairs])
    non_raw = np.array([float(E[i] @ E[j]) for i, j in non_pairs])

    # ---- validación cruzada por hablante (5 particiones) para estimar el desempeño real
    progress("Validación cruzada", 0.9)
    folds = 5
    perm = rng.permutation(len(speakers))
    fold_of = np.empty(len(speakers), dtype=int)
    fold_of[perm] = np.arange(len(speakers)) % folds
    tp = np.array(tar_pairs)
    npairs = np.array(non_pairs)
    ft_i, ft_j = fold_of[S[tp[:, 0]]], fold_of[S[tp[:, 1]]]
    fn_i, fn_j = fold_of[S[npairs[:, 0]]], fold_of[S[npairs[:, 1]]]
    cv_tar = np.full(len(tar_s), np.nan)
    cv_non = np.full(len(non_s), np.nan)
    # Cada comparación se calibra con un modelo ajustado SIN ninguno de sus dos hablantes.
    for f in range(folds):
        for g in range(f, folds):
            excl = {f, g}
            train_t = ~np.isin(ft_i, list(excl)) & ~np.isin(ft_j, list(excl))
            train_n = ~np.isin(fn_i, list(excl)) & ~np.isin(fn_j, list(excl))
            if train_t.sum() < 5 or train_n.sum() < 5:
                continue
            a_, b_ = stats.fit_logistic_calibration(tar_s[train_t], non_s[train_n])
            if f == g:
                test_t = (ft_i == f)
                cv_tar[test_t] = a_ * tar_s[test_t] + b_
            test_n = ((fn_i == f) & (fn_j == g)) | ((fn_i == g) & (fn_j == f))
            cv_non[test_n] = a_ * non_s[test_n] + b_
    cvt = cv_tar[np.isfinite(cv_tar)]
    cvn = cv_non[np.isfinite(cv_non)]
    a, b = stats.fit_logistic_calibration(tar_s, non_s)
    lo, hi = stats.empirical_bounds(len(tar_s), len(non_s))
    eer = stats.eer(tar_s, non_s)
    eer_ci = stats.bootstrap_eer_ci(tar_s, non_s)
    frr, far = stats.rates_at_threshold(cvt, cvn, 0.0)

    # sanidad: en promedio LR>1 para mismo hablante y LR<1 para distinto
    sanity_ok = bool(np.median(cvt) > 0 and np.median(cvn) < 0)

    phon_stats: Dict[str, Dict[str, float]] = {}
    if with_phonetic and phon:
        for key, _ in phonetic.COMPARE_KEYS:
            per_spk = []
            for k in set(S.tolist()):
                vals = [phon[i][key] for i in np.where(S == k)[0] if phon[i].get(key) is not None]
                if vals:
                    per_spk.append(float(np.mean(vals)))
            if len(per_spk) >= 5:
                phon_stats[key] = {"mean": float(np.mean(per_spk)), "sd": float(np.std(per_spk, ddof=1))}

    ref_id = ref_id_override or uuid.uuid4().hex[:12]
    d = (out_dir or refs_dir()) / ref_id
    d.mkdir(parents=True)
    np.savez(
        d / "data.npz", tar_s=tar_s, non_s=non_s, cv_tar=cvt, cv_non=cvn, cohort=cohort,
        tar_raw=tar_raw, non_raw=non_raw,
    )
    meta = {
        "id": ref_id,
        "name": name,
        "condition": condition,
        "sex": sex,
        "language": language,
        "folder": str(root),
        "created_utc": core.utcnow(),
        "app_version": core.APP_VERSION,
        "speaker_model_sha256": man["models"]["speaker"]["sha256"],
        "corpus_hash": core.sha256_json(sorted(hashes)),
        "n_speakers": n_spk_eff,
        "n_files": len(E),
        "skipped": skipped,
        "crop_s": crop_s,
        "median_net_speech_s": round(float(np.median(nets)), 1),
        "top_k": min(top_k, len(cohort)),
        "scoring": "coseno + AS-Norm1 (cohorte = medias por hablante, excluyendo hablantes del trial)",
        "calibration": {"a": a, "b": b, "method": "regresión logística ponderada (prior 0.5)"},
        "n_tar": int(len(tar_s)),
        "n_non": int(len(non_s)),
        "bounds_log10": [lo, hi],
        "metrics": {
            "eer": eer,
            "eer_ci95": eer_ci,
            "eer_raw_cosine": stats.eer(tar_raw, non_raw),
            "cllr_cv": stats.cllr(cvt, cvn) if len(cvt) and len(cvn) else None,
            "cllr_min": stats.cllr_min(tar_s, non_s),
            "far_at_lr1_cv": far,
            "frr_at_lr1_cv": frr,
            "n_cv_tar": int(len(cvt)),
            "n_cv_non": int(len(cvn)),
        },
        "sanity_ok": sanity_ok,
        "phonetic_population": phon_stats,
        "warnings": [],
    }
    if n_spk_eff < RECOMMENDED_SPEAKERS:
        meta["warnings"].append(
            f"Población reducida ({n_spk_eff} hablantes < {RECOMMENDED_SPEAKERS} recomendados): "
            "los LR deben interpretarse con cautela"
        )
    if not sanity_ok:
        meta["warnings"].append("FALLA la prueba de sanidad: la calibración no puede usarse")
    meta["data_sha256"] = core.sha256_file(d / "data.npz")
    (d / "meta.json").write_text(json.dumps(meta, indent=2, ensure_ascii=False), encoding="utf-8")
    progress("Generando dossier", 0.95)
    from .report import validation_dossier

    validation_dossier(meta, d)
    log.write("reference.build", id=ref_id, name=name, folder=str(root), corpus_hash=meta["corpus_hash"],
              n_speakers=n_spk_eff, metrics=meta["metrics"], sanity_ok=sanity_ok, crop_s=crop_s)
    progress("Listo", 1.0)
    return meta
