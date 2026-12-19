"""Rama fonético-acústica (soporte interpretable, NO fuente del LR).

Implementada con parselmouth (Praat). Cada valor es computado sobre el audio real (solo habla tras VAD)."""
from __future__ import annotations

from typing import Any, Dict, List, Optional

import numpy as np

from .core import SR, Segment


def _snd(x: np.ndarray) -> Any:
    import parselmouth

    return parselmouth.Sound(x.astype(np.float64), sampling_frequency=SR)


def analyze(speech: np.ndarray, segs: List[Segment], f0_min: float = 60.0, f0_max: float = 450.0) -> Dict[str, Any]:
    """Parámetros fonético-acústicos. speech = solo habla concatenada."""
    import parselmouth
    from parselmouth.praat import call

    snd = _snd(speech)
    out: Dict[str, Any] = {"function": "phonetic.analyze", "f0_min": f0_min, "f0_max": f0_max}

    pitch = snd.to_pitch_ac(time_step=0.01, pitch_floor=f0_min, pitch_ceiling=f0_max)
    f0 = pitch.selected_array["frequency"]
    f0 = f0[f0 > 0]
    out["f0_values"] = f0[:: max(1, len(f0) // 2000)].round(1).tolist()
    if len(f0) > 20:
        st = 12 * np.log2(f0 / 100.0)
        out.update(
            f0_median_hz=round(float(np.median(f0)), 1),
            f0_mean_hz=round(float(np.mean(f0)), 1),
            f0_sd_st=round(float(np.std(st)), 2),
            f0_p5_hz=round(float(np.percentile(f0, 5)), 1),
            f0_p95_hz=round(float(np.percentile(f0, 95)), 1),
            voiced_frames=int(len(f0)),
        )
    else:
        out["f0_error"] = "Insuficientes tramos sonoros"

    # Formantes (Burg) en tramos sonoros
    try:
        ceiling = 5000.0 if out.get("f0_median_hz", 120) < 165 else 5500.0
        fm = snd.to_formant_burg(time_step=0.01, max_number_of_formants=5, maximum_formant=ceiling)
        times = pitch.xs()
        voiced = pitch.selected_array["frequency"] > 0
        F = {k: [] for k in (1, 2, 3, 4)}
        for t, v in zip(times, voiced):
            if not v:
                continue
            vals = [fm.get_value_at_time(k, t) for k in (1, 2, 3, 4)]
            if all(np.isfinite(vals)):
                for k, val in zip((1, 2, 3, 4), vals):
                    F[k].append(val)
        for k in (1, 2, 3, 4):
            arr = np.array(F[k])
            if len(arr) > 10:
                out[f"F{k}_median_hz"] = round(float(np.median(arr)), 0)
        n = len(F[1])
        idx = slice(None, None, max(1, n // 1500))
        out["f1f2_points"] = [[round(a, 0), round(b, 0)] for a, b in zip(F[1][idx], F[2][idx])]
        out["formant_ceiling_hz"] = ceiling
    except Exception as e:  # pragma: no cover
        out["formant_error"] = str(e)

    # Calidad vocal
    try:
        pp = call(snd, "To PointProcess (periodic, cc)", f0_min, f0_max)
        out["jitter_local_pct"] = round(100 * call(pp, "Get jitter (local)", 0, 0, 0.0001, 0.02, 1.3), 3)
        out["shimmer_local_pct"] = round(
            100 * call([snd, pp], "Get shimmer (local)", 0, 0, 0.0001, 0.02, 1.3, 1.6), 3
        )
        harm = snd.to_harmonicity_cc(time_step=0.01, minimum_pitch=f0_min)
        out["hnr_db"] = round(float(call(harm, "Get mean", 0, 0)), 2)
        pcg = call(snd, "To PowerCepstrogram", f0_min, 0.002, 5000, 50)
        out["cpps_db"] = round(
            float(call(pcg, "Get CPPS", "yes", 0.02, 0.0005, f0_min, 330, 0.05, "Parabolic", 0.001, 0.05,
                       "Straight", "Robust")), 2)
    except Exception as e:  # pragma: no cover
        out["voice_quality_error"] = str(e)

    # Prosodia temporal (basada en segmentación VAD)
    if segs:
        net = sum(s.end - s.start for s in segs)
        total = segs[-1].end - segs[0].start
        pauses = [b.start - a.end for a, b in zip(segs[:-1], segs[1:])]
        out.update(
            phonation_ratio=round(net / total, 3) if total > 0 else None,
            pauses_per_min=round(60 * len(pauses) / total, 1) if total > 0 else None,
            mean_pause_s=round(float(np.mean(pauses)), 2) if pauses else None,
            mean_run_s=round(net / len(segs), 2),
        )
        # Tasa de núcleos silábicos (picos de intensidad sonoros, de Jong & Wempe 2009 simplificado)
        inten = snd.to_intensity(minimum_pitch=f0_min, time_step=0.01)
        iv = inten.values[0]
        it = inten.xs()
        thr = np.median(iv)
        peaks = [
            i for i in range(1, len(iv) - 1)
            if iv[i] > iv[i - 1] and iv[i] >= iv[i + 1] and iv[i] > thr
            and pitch.get_value_at_time(it[i]) == pitch.get_value_at_time(it[i])
        ]
        dips_ok = []
        last = -1
        for p in peaks:
            if last < 0 or (iv[last:p + 1].min() < min(iv[last], iv[p]) - 2.0):
                dips_ok.append(p)
                last = p
        out["articulation_rate_syl_s"] = round(len(dips_ok) / net, 2) if net > 0 else None
    return out


COMPARE_KEYS = [
    ("f0_median_hz", "F0 mediana (Hz)"),
    ("f0_sd_st", "Desvío F0 (semitonos)"),
    ("f0_p5_hz", "F0 p5 (Hz)"),
    ("f0_p95_hz", "F0 p95 (Hz)"),
    ("F1_median_hz", "F1 mediana (Hz)"),
    ("F2_median_hz", "F2 mediana (Hz)"),
    ("F3_median_hz", "F3 mediana (Hz)"),
    ("F4_median_hz", "F4 mediana (Hz)"),
    ("jitter_local_pct", "Jitter local (%)"),
    ("shimmer_local_pct", "Shimmer local (%)"),
    ("hnr_db", "HNR (dB)"),
    ("cpps_db", "CPPS (dB)"),
    ("articulation_rate_syl_s", "Velocidad articulación (síl/s)"),
    ("phonation_ratio", "Proporción de fonación"),
    ("pauses_per_min", "Pausas por minuto"),
    ("mean_pause_s", "Pausa media (s)"),
]


def compare(a: Dict[str, Any], b: Dict[str, Any], ref: Optional[Dict[str, Dict[str, float]]] = None) -> Dict[str, Any]:
    """Tabla comparativa. Si hay estadística poblacional (media/desvío por parámetro de la
    población de referencia), expresa la diferencia en desvíos poblacionales y calcula la
    distancia de Mahalanobis diagonal; si no, la deja como no disponible (no se inventa)."""
    rows = []
    d2 = 0.0
    k = 0
    for key, label in COMPARE_KEYS:
        va, vb = a.get(key), b.get(key)
        row: Dict[str, Any] = {"key": key, "label": label, "dubitada": va, "indubitada": vb, "z_pob": None}
        if va is not None and vb is not None and ref and key in ref and ref[key]["sd"] > 0:
            z = (va - vb) / ref[key]["sd"]
            row["z_pob"] = round(float(z), 2)
            d2 += z * z / 2.0  # diferencia de dos observaciones: var = 2 sd^2
            k += 1
        rows.append(row)
    return {
        "rows": rows,
        "mahalanobis_diag": round(float(np.sqrt(d2)), 2) if k else None,
        "mahalanobis_dims": k,
        "note": "Distancia de Mahalanobis con covarianza diagonal estimada en la población de referencia"
        if k else "Sin estadística poblacional de parámetros fonéticos: no se calcula distancia",
    }
