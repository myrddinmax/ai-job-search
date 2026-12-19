"""Núcleo estadístico: calibración score->LR, Cllr, Cllr_min, EER, DET, Tippett, escala verbal.

Convenciones:
- Los LLR internos están en logaritmo natural (como en BOSARIS / Brümmer).
- Para reportar se convierten a log10.
Referencias:
- Brümmer & du Preez (2006), "Application-independent evaluation of speaker detection", CSL 20.
- Morrison (2013), "Tutorial on logistic-regression calibration and fusion", Aust. J. Forensic Sci.
- ENFSI Guideline for Evaluative Reporting in Forensic Science (2015).
"""
from __future__ import annotations

import math
from typing import Tuple

import numpy as np
from numpy.typing import NDArray

Arr = NDArray[np.float64]
LN10 = math.log(10.0)


def _softplus(x: Arr) -> Arr:
    return np.logaddexp(0.0, x)


def cllr(tar_llr: Arr, non_llr: Arr) -> float:
    """Costo log-likelihood-ratio (bits). tar_llr/non_llr en log natural."""
    tar = np.asarray(tar_llr, dtype=float)
    non = np.asarray(non_llr, dtype=float)
    c_t = float(np.mean(_softplus(-tar))) / math.log(2)
    c_n = float(np.mean(_softplus(non))) / math.log(2)
    return 0.5 * (c_t + c_n)


def _pav(y: Arr) -> Arr:
    """Pool-adjacent-violators: regresión isotónica no decreciente de y (pesos unitarios)."""
    n = len(y)
    vals = np.zeros(n)
    wts = np.zeros(n)
    ends = np.zeros(n, dtype=int)
    k = -1
    for i in range(n):
        k += 1
        vals[k] = y[i]
        wts[k] = 1.0
        ends[k] = i
        while k > 0 and vals[k - 1] > vals[k]:
            tot = wts[k - 1] + wts[k]
            vals[k - 1] = (wts[k - 1] * vals[k - 1] + wts[k] * vals[k]) / tot
            wts[k - 1] = tot
            ends[k - 1] = ends[k]
            k -= 1
    out = np.empty(n)
    start = 0
    for j in range(k + 1):
        out[start : ends[j] + 1] = vals[j]
        start = ends[j] + 1
    return out


def pav_llr(tar: Arr, non: Arr) -> Tuple[Arr, Arr]:
    """LLR óptimos (oráculo) por PAV. Devuelve (tar_llr, non_llr) en log natural."""
    tar = np.asarray(tar, dtype=float)
    non = np.asarray(non, dtype=float)
    scores = np.concatenate([tar, non])
    labels = np.concatenate([np.ones(len(tar)), np.zeros(len(non))])
    # orden: a igual score, no-targets primero (convención conservadora)
    order = np.lexsort((labels, scores))
    p = _pav(labels[order])
    eps = 1e-300
    with np.errstate(divide="ignore"):
        post_logit = np.log(p + eps) - np.log(1 - p + eps)
    llr_sorted = post_logit - math.log(len(tar) / len(non))
    llr = np.empty_like(llr_sorted)
    llr[order] = llr_sorted
    return llr[: len(tar)], llr[len(tar) :]


def cllr_min(tar_scores: Arr, non_scores: Arr) -> float:
    """Cllr mínimo (pérdida de discriminación), vía PAV."""
    t, n = pav_llr(np.asarray(tar_scores, float), np.asarray(non_scores, float))
    return cllr(t, n)


def det_points(tar: Arr, non: Arr) -> Tuple[Arr, Arr]:
    """Curva DET (Pmiss, Pfa) por barrido de umbral."""
    tar = np.sort(np.asarray(tar, float))
    non = np.sort(np.asarray(non, float))
    thr = np.unique(np.concatenate([tar, non, [np.inf, -np.inf]]))
    pmiss = np.searchsorted(tar, thr, side="left") / len(tar)
    pfa = 1.0 - np.searchsorted(non, thr, side="left") / len(non)
    return pmiss.astype(float), pfa.astype(float)


def eer(tar: Arr, non: Arr) -> float:
    """Equal Error Rate (interpolación lineal en el cruce Pmiss=Pfa)."""
    pmiss, pfa = det_points(tar, non)
    d = pmiss - pfa  # crece con el umbral
    idx = int(np.searchsorted(d, 0.0))
    if idx == 0:
        return float(pmiss[0])
    if idx >= len(d):
        return float(pfa[-1])
    d0, d1 = d[idx - 1], d[idx]
    w = 0.0 if d1 == d0 else -d0 / (d1 - d0)
    e_miss = pmiss[idx - 1] + w * (pmiss[idx] - pmiss[idx - 1])
    e_fa = pfa[idx - 1] + w * (pfa[idx] - pfa[idx - 1])
    return float(0.5 * (e_miss + e_fa))


def rates_at_threshold(tar: Arr, non: Arr, thr: float) -> Tuple[float, float]:
    """(FRR, FAR) en un umbral sobre el score/LLR."""
    tar = np.asarray(tar, float)
    non = np.asarray(non, float)
    return float(np.mean(tar < thr)), float(np.mean(non >= thr))


def fit_logistic_calibration(
    tar: Arr, non: Arr, prior: float = 0.5, l2: float = 1e-6, iters: int = 100
) -> Tuple[float, float]:
    """Regresión logística ponderada (estilo BOSARIS): llr = a*s + b (log natural).

    Las clases se ponderan para que el resultado no dependa de las proporciones de la
    muestra de desarrollo, y se usa el offset logit(prior)."""
    tar = np.asarray(tar, float)
    non = np.asarray(non, float)
    x = np.concatenate([tar, non])
    y = np.concatenate([np.ones(len(tar)), np.zeros(len(non))])
    w = np.concatenate([np.full(len(tar), prior / len(tar)), np.full(len(non), (1 - prior) / len(non))])
    offset = math.log(prior / (1 - prior))
    X = np.stack([x, np.ones_like(x)], axis=1)
    theta = np.zeros(2)
    for _ in range(iters):
        z = X @ theta + offset
        p = 1.0 / (1.0 + np.exp(-z))
        g = X.T @ (w * (p - y)) + l2 * theta
        H = (X * (w * p * (1 - p))[:, None]).T @ X + l2 * np.eye(2)
        step = np.linalg.solve(H, g)
        theta -= step
        if np.max(np.abs(step)) < 1e-10:
            break
    return float(theta[0]), float(theta[1])


def empirical_bounds(n_tar: int, n_non: int) -> Tuple[float, float]:
    """Topes conservadores del log10 LR que la validación puede sostener.

    Con N comparaciones de hablantes distintos no puede sostenerse un LR mayor que N
    (ni menor que 1/N_target). Es una cota simple y conservadora; ver docs/MANUAL_TECNICO."""
    return -math.log10(max(n_tar, 1)), math.log10(max(n_non, 1))


def cap(log10lr: float, lo: float, hi: float) -> float:
    return float(min(max(log10lr, lo), hi))


def tippett(tar_llr: Arr, non_llr: Arr) -> Tuple[Arr, Arr, Arr]:
    """Curvas Tippett: proporción de LLR >= x para targets y no-targets."""
    tar = np.sort(np.asarray(tar_llr, float))
    non = np.sort(np.asarray(non_llr, float))
    lo = min(tar.min(), non.min())
    hi = max(tar.max(), non.max())
    x = np.linspace(lo - 0.5, hi + 0.5, 400)
    pt = 1.0 - np.searchsorted(tar, x, side="left") / len(tar)
    pn = 1.0 - np.searchsorted(non, x, side="left") / len(non)
    return x, pt, pn


_SCALE = [
    (1.0, "débil"),
    (2.0, "moderado"),
    (3.0, "moderadamente fuerte"),
    (4.0, "fuerte"),
    (6.0, "muy fuerte"),
    (math.inf, "extremadamente fuerte"),
]


def verbal_scale(log10lr: float) -> str:
    """Escala verbal (ENFSI 2015 / Nordgaard et al. 2012)."""
    mag = abs(log10lr)
    if mag < 1e-9:
        return "Los resultados no aportan apoyo a ninguna de las hipótesis (LR = 1)"
    label = next(lbl for limit, lbl in _SCALE if mag < limit)
    hyp = "Hp (mismo hablante)" if log10lr > 0 else "Hd (otro hablante)"
    return f"Apoyo {label} a {hyp} frente a la alternativa"


def as_norm(score: float, enr: Arr, tst: Arr, cohort: Arr, top_k: int = 200) -> float:
    """Normalización adaptativa simétrica (AS-Norm1). Embeddings normalizados L2."""
    k = min(top_k, cohort.shape[0])
    se = np.sort(cohort @ enr)[-k:]
    st = np.sort(cohort @ tst)[-k:]
    sd_e = max(float(se.std()), 1e-6)
    sd_t = max(float(st.std()), 1e-6)
    return 0.5 * ((score - float(se.mean())) / sd_e + (score - float(st.mean())) / sd_t)


def bootstrap_log10lr(
    score: float, tar: Arr, non: Arr, n_boot: int = 300, seed: int = 12345
) -> Tuple[float, float]:
    """Intervalo 95 % del log10 LR por bootstrap de los trials de calibración."""
    rng = np.random.default_rng(seed)
    tar = np.asarray(tar, float)
    non = np.asarray(non, float)
    vals = []
    for _ in range(n_boot):
        t = tar[rng.integers(0, len(tar), len(tar))]
        n = non[rng.integers(0, len(non), len(non))]
        a, b = fit_logistic_calibration(t, n)
        vals.append((a * score + b) / LN10)
    lo, hi = np.percentile(vals, [2.5, 97.5])
    return float(lo), float(hi)


def bootstrap_eer_ci(tar: Arr, non: Arr, n_boot: int = 200, seed: int = 7) -> Tuple[float, float]:
    rng = np.random.default_rng(seed)
    vals = [
        eer(tar[rng.integers(0, len(tar), len(tar))], non[rng.integers(0, len(non), len(non))])
        for _ in range(n_boot)
    ]
    lo, hi = np.percentile(vals, [2.5, 97.5])
    return float(lo), float(hi)
