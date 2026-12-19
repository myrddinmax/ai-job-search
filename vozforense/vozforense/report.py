"""Gráficos, dossier de validación e informe pericial (DOCX y PDF)."""
from __future__ import annotations

import io
from pathlib import Path
from typing import Any, Dict, List, Tuple

import numpy as np

import matplotlib

matplotlib.use("Agg")
import matplotlib.pyplot as plt  # noqa: E402
from scipy.stats import norm as _norm  # noqa: E402

from . import core, stats  # noqa: E402

REFERENCES = [
    "ENFSI (2015). ENFSI Guideline for Evaluative Reporting in Forensic Science.",
    "ENFSI-FSAAWG (2022). Best Practice Manual for Methodological Guidelines for Semiautomatic and "
    "Automatic Speaker Recognition (Drygajlo et al., 2015, rev.).",
    "Brümmer, N. & du Preez, J. (2006). Application-independent evaluation of speaker detection. "
    "Computer Speech & Language 20(2-3), 230-275.",
    "Morrison, G. S. (2013). Tutorial on logistic-regression calibration and fusion. Australian Journal "
    "of Forensic Sciences 45(2), 173-197.",
    "Morrison, G. S. et al. (2021). Consensus on validation of forensic voice comparison. Science & Justice 61, 299-309.",
    "Wang, H. et al. (2023). WeSpeaker: A research and production oriented speaker embedding learning toolkit. ICASSP.",
    "Matějka, P. et al. (2017). Analysis of score normalization in multilingual speaker recognition. Interspeech.",
    "Boersma, P. & Weenink, D. Praat: doing phonetics by computer; Jadoul, Y. et al. (2018). Introducing Parselmouth.",
    "de Jong, N. & Wempe, T. (2009). Praat script to detect syllable nuclei. Behavior Research Methods 41, 385-390.",
    "Nordgaard, A., Ansell, R., Drotz, W. & Jaeger, L. (2012). Scale of conclusions for the value of evidence. Law, Probability and Risk 11, 1-24.",
]


def _png(fig: Any) -> bytes:
    b = io.BytesIO()
    fig.savefig(b, format="png", dpi=200, bbox_inches="tight")
    plt.close(fig)
    return b.getvalue()


def tippett_png(tar_llr: np.ndarray, non_llr: np.ndarray, case_l10: float | None = None, title: str = "") -> bytes:
    x, pt, pn = stats.tippett(tar_llr / stats.LN10, non_llr / stats.LN10)
    fig, ax = plt.subplots(figsize=(6, 4))
    ax.plot(x, pt, label="Mismo hablante (Hp verdadera)", color="#1f5fa8")
    ax.plot(x, pn, label="Distinto hablante (Hd verdadera)", color="#c0392b")
    ax.axvline(0, color="gray", lw=0.8)
    if case_l10 is not None:
        ax.axvline(case_l10, color="black", ls="--", label=f"Caso: log10 LR = {case_l10:.2f}")
    ax.set_xlabel("log10 LR  (≥ x)")
    ax.set_ylabel("Proporción acumulada")
    ax.set_title(title or "Gráfico de Tippett (validación cruzada)")
    ax.legend(fontsize=8)
    ax.grid(alpha=0.3)
    return _png(fig)


def det_png(tar: np.ndarray, non: np.ndarray, tar_raw: np.ndarray | None = None, non_raw: np.ndarray | None = None) -> bytes:
    fig, ax = plt.subplots(figsize=(5, 5))

    def plot(t: np.ndarray, n: np.ndarray, lbl: str) -> None:
        pm, pf = stats.det_points(t, n)
        eps = 1e-4
        ax.plot(_norm.ppf(np.clip(pf, eps, 1 - eps)), _norm.ppf(np.clip(pm, eps, 1 - eps)), label=lbl)

    plot(tar, non, "AS-Norm")
    if tar_raw is not None and non_raw is not None:
        plot(tar_raw, non_raw, "Coseno sin normalizar")
    ticks = [0.001, 0.01, 0.05, 0.2, 0.5]
    ax.set_xticks(_norm.ppf(ticks), [f"{t*100:g}" for t in ticks])
    ax.set_yticks(_norm.ppf(ticks), [f"{t*100:g}" for t in ticks])
    ax.set_xlim(_norm.ppf(0.0005), _norm.ppf(0.6))
    ax.set_ylim(_norm.ppf(0.0005), _norm.ppf(0.6))
    ax.set_xlabel("Falsa aceptación (%)")
    ax.set_ylabel("Falso rechazo (%)")
    ax.set_title("Curva DET")
    ax.grid(alpha=0.3)
    ax.legend(fontsize=8)
    return _png(fig)


def f0_png(a: List[float], b: List[float]) -> bytes:
    fig, ax = plt.subplots(figsize=(6, 3.5))
    bins = np.linspace(50, 450, 60)
    if a:
        ax.hist(a, bins=bins, alpha=0.55, density=True, label="Dubitada", color="#c0392b")
    if b:
        ax.hist(b, bins=bins, alpha=0.55, density=True, label="Indubitada", color="#1f5fa8")
    ax.set_xlabel("F0 (Hz)")
    ax.set_ylabel("Densidad")
    ax.set_title("Distribución de F0")
    ax.legend()
    return _png(fig)


def f1f2_png(a: List[List[float]], b: List[List[float]]) -> bytes:
    fig, ax = plt.subplots(figsize=(5, 4.5))
    for pts, lbl, c in ((a, "Dubitada", "#c0392b"), (b, "Indubitada", "#1f5fa8")):
        if pts:
            p = np.array(pts)
            ax.scatter(p[:, 1], p[:, 0], s=3, alpha=0.25, label=lbl, color=c)
    ax.invert_xaxis()
    ax.invert_yaxis()
    ax.set_xlabel("F2 (Hz)")
    ax.set_ylabel("F1 (Hz)")
    ax.set_title("Espacio F1/F2 (tramos sonoros)")
    ax.legend(markerscale=4)
    return _png(fig)


def spectrogram_png(x: np.ndarray, narrow: bool = False, regions: List[List[float]] | None = None) -> bytes:
    nfft = 1024 if narrow else 128
    fig, ax = plt.subplots(figsize=(12, 3.2))
    ax.specgram(x, NFFT=nfft, Fs=core.SR, noverlap=nfft * 3 // 4, cmap="magma", scale="dB")
    ax.set_ylim(0, 8000)
    ax.set_xlabel("Tiempo (s)")
    ax.set_ylabel("Hz")
    for a, b in regions or []:
        ax.axvspan(a, b, color="cyan", alpha=0.15)
    return _png(fig)


def lr_scale_png(l10: float, ci: Tuple[float, float], bounds: Tuple[float, float]) -> bytes:
    fig, ax = plt.subplots(figsize=(8, 1.8))
    edges = [-7, -6, -4, -3, -2, -1, 0, 1, 2, 3, 4, 6, 7]
    cols = ["#7b241c", "#a93226", "#cd6155", "#e6b0aa", "#f2d7d5", "#fbeee6",
            "#eaf2f8", "#d4e6f1", "#a9cce3", "#5499c7", "#2471a3", "#1a5276"]
    for i in range(len(edges) - 1):
        ax.axvspan(edges[i], edges[i + 1], color=cols[i], alpha=0.8)
    ax.axvspan(-7, bounds[0], color="gray", alpha=0.5)
    ax.axvspan(bounds[1], 7, color="gray", alpha=0.5)
    ax.errorbar([l10], [0.5], xerr=[[l10 - ci[0]], [ci[1] - l10]], fmt="o", color="black", capsize=6)
    ax.set_xlim(-7, 7)
    ax.set_yticks([])
    ax.set_xlabel("log10 LR   (← apoyo a Hd | apoyo a Hp →; gris = fuera de lo validado)")
    return _png(fig)


# ------------------------------------------------------------------ dossier de validación
def validation_dossier(meta: Dict[str, Any], d: Path) -> Path:
    arr = dict(np.load(d / "data.npz"))
    (d / "tippett.png").write_bytes(tippett_png(arr["cv_tar"], arr["cv_non"]))
    (d / "det.png").write_bytes(det_png(arr["tar_s"], arr["non_s"], arr["tar_raw"], arr["non_raw"]))
    from reportlab.lib.pagesizes import A4
    from reportlab.lib.styles import getSampleStyleSheet
    from reportlab.lib.units import cm
    from reportlab.platypus import Image, Paragraph, SimpleDocTemplate, Spacer, Table

    st = getSampleStyleSheet()
    m = meta["metrics"]
    out = d / "dossier_validacion.pdf"
    doc = SimpleDocTemplate(str(out), pagesize=A4, title="Dossier de validación")
    rows = [
        ["Población", meta["name"]], ["Condición", meta["condition"]], ["Sexo", meta["sex"]],
        ["Idioma/variedad", meta["language"]], ["Hablantes / archivos", f"{meta['n_speakers']} / {meta['n_files']}"],
        ["Comparaciones mismo/distinto", f"{meta['n_tar']} / {meta['n_non']}"],
        ["Recorte de habla neta (s)", str(meta["crop_s"] or "sin recorte")],
        ["EER (AS-Norm)", f"{m['eer']*100:.2f} % (IC95 {m['eer_ci95'][0]*100:.2f}–{m['eer_ci95'][1]*100:.2f} %)"],
        ["EER (coseno crudo)", f"{m['eer_raw_cosine']*100:.2f} %"],
        ["Cllr (validación cruzada)", f"{m['cllr_cv']:.4f}" if m["cllr_cv"] is not None else "n/d"],
        ["Cllr_min", f"{m['cllr_min']:.4f}"],
        ["FAR / FRR con LR=1 (VC)", f"{m['far_at_lr1_cv']*100:.2f} % / {m['frr_at_lr1_cv']*100:.2f} %"],
        ["Topes log10 LR", f"[{meta['bounds_log10'][0]:.2f}, {meta['bounds_log10'][1]:.2f}]"],
        ["Prueba de sanidad", "SUPERADA" if meta["sanity_ok"] else "FALLIDA"],
        ["Hash corpus", meta["corpus_hash"][:32] + "…"], ["Hash modelo", meta["speaker_model_sha256"][:32] + "…"],
        ["Creado (UTC)", meta["created_utc"]], ["Versión software", meta["app_version"]],
    ]
    els = [Paragraph("Dossier de validación del sistema", st["Title"]),
           Table(rows, colWidths=[6 * cm, 10 * cm]), Spacer(1, 12)]
    for w in meta["warnings"]:
        els.append(Paragraph(f"<b>Advertencia:</b> {w}", st["Normal"]))
    els += [Image(str(d / "tippett.png"), width=15 * cm, height=10 * cm),
            Image(str(d / "det.png"), width=11 * cm, height=11 * cm),
            Paragraph("Métodos: coseno entre embeddings WeSpeaker ResNet34-LM, AS-Norm1 con cohorte de la propia "
                      "población excluyendo los hablantes de cada comparación, calibración por regresión logística "
                      "ponderada. Cllr y gráfico de Tippett con validación cruzada de 5 particiones por hablante "
                      "(los hablantes de prueba nunca participan del ajuste).", st["Normal"])]
    doc.build(els)
    return out


# ------------------------------------------------------------------ informe pericial
def _sections(r: Dict[str, Any]) -> List[Tuple[str, List[Any]]]:
    """Contenido común a DOCX y PDF: lista de (título, [str | ('table', rows) | ('img', bytes, ancho_cm)])."""
    c = r["case"]
    S: List[Tuple[str, List[Any]]] = []
    S.append(("1. Identificación del caso y del perito", [
        ("table", [["Expediente", c["number"]], ["Carátula", c["title"]], ["Juzgado/Fiscalía", c["court"]],
                   ["Perito", c["expert"]], ["Matrícula", c["expert_license"]], ["Fecha del análisis (UTC)", r["created_utc"]],
                   ["Id. de análisis", r["id"]], ["Hash de configuración", r["config_hash"]]])]))
    mat: List[Any] = []
    for s in r["dubitadas"] + r["indubitadas"]:
        mat.append(("table", [["Rol", s["role"].upper()], ["Etiqueta", s["label"]], ["Archivo", s["original_name"]],
                              ["SHA-256", s["sha256"]], ["Ingreso (UTC)", s["ingested_utc"]],
                              ["Procedencia / acreditación", s["provenance"]],
                              ["Códec de origen", (s.get("probe") or {}).get("codec", "n/d")],
                              ["Linaje", s["lineage"]["derivation"]]]))
    S.append(("2. Material recibido y cadena de custodia", mat + [
        "Los archivos originales se conservan inalterados (solo lectura); su SHA-256 se verificó antes de cada "
        "operación. Todas las operaciones constan en el registro de auditoría encadenado por hash."]))
    models = r.get("models", {})
    meth = [
        "Hipótesis: Hp — la voz de la muestra dubitada pertenece al hablante de la muestra indubitada. "
        "Hd — la voz de la muestra dubitada pertenece a otro hablante de la población de referencia pertinente.",
        "Rama automática (motor del LR): detección de actividad vocal (Silero VAD), embeddings de hablante "
        "(WeSpeaker ResNet34-LM), puntuación coseno con normalización AS-Norm y calibración a razón de "
        "verosimilitud mediante regresión logística sobre la población de referencia.",
        "Rama fonético-acústica (apoyo y control, no fusionada): F0, formantes F1–F4, jitter, shimmer, HNR, CPPS, "
        "velocidad de articulación y pausas, calculados con Praat/Parselmouth.",
        ("table", [["Software", f"VozForense {r['app_version']}"]] +
         [[f"Modelo {k}", f"{v['file']} sha256 {v['sha256'][:24]}…"] for k, v in models.items()]),
    ]
    S.append(("3. Metodología", meth))
    qrows = [["Muestra", "Duración (s)", "Habla neta (s)", "SNR (dB)", "Ancho banda (Hz)", "Clipping (%)"]]
    for s in r["dubitadas"] + r["indubitadas"]:
        q = s["quality"]
        qrows.append([f"{s['role'][:3].upper()} {s['label']}", q["duration_s"], q["net_speech_s"], q["snr_db"],
                      q["effective_bandwidth_hz"], round(q["clipping_ratio"] * 100, 3)])
    S.append(("4. Evaluación de calidad de las muestras", [("table", qrows)] +
              [f"Alerta: {a}" for a in r["alerts"]] + [f"BLOQUEO: {b}" for b in r["blocking"]]))
    ph = r["phonetic"]
    prow = [["Parámetro", "Dubitada", "Indubitada", "Dif. (desv. pobl.)"]] + [
        [x["label"], x["dubitada"], x["indubitada"], x["z_pob"]] for x in ph["rows"]]
    raw = r["phonetic_raw"]
    S.append(("5. Resultados por parámetro (análisis de apoyo)", [
        ("table", prow), ph["note"] + (f": {ph['mahalanobis_diag']} ({ph['mahalanobis_dims']} dimensiones)."
                                       if ph["mahalanobis_diag"] is not None else "."),
        ("img", f0_png(raw["dubitada"].get("f0_values", []), raw["indubitada"].get("f0_values", [])), 14),
        ("img", f1f2_png(raw["dubitada"].get("f1f2_points", []), raw["indubitada"].get("f1f2_points", [])), 11),
    ]))
    lr_items: List[Any] = []
    if r.get("asv"):
        a = r["asv"]
        lr_items.append(("table", [[k, str(v)] for k, v in a.items()]))
    if r["lr"]:
        L = r["lr"]
        lr_items += [
            f"log10 LR = {L['log10lr']:.2f} (intervalo 95 % por remuestreo: {L['ci95_log10'][0]:.2f} a {L['ci95_log10'][1]:.2f}).",
            ("img", lr_scale_png(L["log10lr"], tuple(L["ci95_log10"]), tuple(r["asv"]["bounds_log10"])), 16),
        ]
        if r.get("reference_tippett_png"):
            lr_items.append(("img", r["reference_tippett_png"], 14))
    else:
        lr_items.append("NO SE EMITE RAZÓN DE VEROSIMILITUD: " + "; ".join(r["blocking"]))
    S.append(("6. Razón de verosimilitud (rama automática)", lr_items))
    if r["lr"]:
        concl = [r["lr"]["statement"], f"En la escala verbal: {r['lr']['verbal']}.",
                 "Esta conclusión no expresa la probabilidad de que la voz pertenezca o no a una persona determinada: "
                 "esa valoración requiere considerar las demás pruebas y corresponde al juzgador."]
    else:
        concl = ["El perito no puede emitir una conclusión evaluativa con el sistema automático por las razones "
                 "consignadas en la sección 6."]
    S.append(("7. Conclusión", concl))
    S.append(("8. Limitaciones y factores de incertidumbre", list(r["limitations"])))
    S.append(("9. Referencias", list(REFERENCES)))
    anexo: List[Any] = []
    if r["deviations"]:
        anexo.append(("table", [["Fecha UTC", "Parámetro", "Anterior", "Nuevo", "Justificación"]] +
                      [[d["ts_utc"], d["key"], d["old"], d["new"], d["reason"]] for d in r["deviations"]]))
    else:
        anexo.append("Se utilizó la configuración por defecto, sin modificaciones.")
    if r.get("reference"):
        ref = r["reference"]
        anexo.append(("table", [["Población de referencia", ref["name"]], ["Condición", ref["condition"]],
                                ["Hablantes", ref["n_speakers"]], ["Hash del corpus", ref["corpus_hash"]],
                                ["Calibración", f"a={ref['calibration']['a']:.4f} b={ref['calibration']['b']:.4f}"]]))
    S.append(("Anexo técnico", anexo))
    return S


def build_docx(r: Dict[str, Any], out: Path) -> Path:
    from docx import Document
    from docx.shared import Cm

    doc = Document()
    doc.add_heading("Informe pericial de comparación forense de voces", 0)
    for title, items in _sections(r):
        doc.add_heading(title, 1)
        for it in items:
            if isinstance(it, str):
                doc.add_paragraph(it)
            elif it[0] == "table":
                rows = it[1]
                t = doc.add_table(rows=len(rows), cols=len(rows[0]))
                t.style = "Table Grid"
                for i, row in enumerate(rows):
                    for j, v in enumerate(row):
                        t.cell(i, j).text = "" if v is None else str(v)
            elif it[0] == "img":
                doc.add_picture(io.BytesIO(it[1]), width=Cm(it[2]))
    doc.add_paragraph("\n\n______________________________\nFirma del perito")
    doc.save(out)
    return out


def build_pdf(r: Dict[str, Any], out: Path) -> Path:
    from reportlab.lib.pagesizes import A4
    from reportlab.lib.styles import getSampleStyleSheet
    from reportlab.lib.units import cm
    from reportlab.platypus import Image, Paragraph, SimpleDocTemplate, Spacer, Table, TableStyle
    from reportlab.lib import colors
    from reportlab.lib.utils import ImageReader

    st = getSampleStyleSheet()
    small = st["BodyText"].clone("small", fontSize=7.5, leading=9)
    els: List[Any] = [Paragraph("Informe pericial de comparación forense de voces", st["Title"])]
    for title, items in _sections(r):
        els.append(Paragraph(title, st["Heading2"]))
        for it in items:
            if isinstance(it, str):
                els.append(Paragraph(it.replace("&", "&amp;").replace("<", "&lt;"), st["BodyText"]))
            elif it[0] == "table":
                data = [[Paragraph("" if v is None else str(v).replace("&", "&amp;").replace("<", "&lt;"), small)
                         for v in row] for row in it[1]]
                t = Table(data, colWidths=[17 * cm / len(data[0])] * len(data[0]))
                t.setStyle(TableStyle([("GRID", (0, 0), (-1, -1), 0.3, colors.grey)]))
                els += [t, Spacer(1, 6)]
            elif it[0] == "img":
                ir = ImageReader(io.BytesIO(it[1]))
                w, h = ir.getSize()
                els.append(Image(io.BytesIO(it[1]), width=it[2] * cm, height=it[2] * cm * h / w))
    els.append(Spacer(1, 40))
    els.append(Paragraph("______________________________<br/>Firma del perito", st["BodyText"]))
    SimpleDocTemplate(str(out), pagesize=A4, title="Informe pericial").build(els)
    return out
