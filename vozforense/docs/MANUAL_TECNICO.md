# Manual técnico — VozForense 1.0

## 1. Arquitectura
- Backend Python (FastAPI) escuchando solo en `127.0.0.1`; interfaz HTML/JS servida localmente (sin CDN).
- Inferencia ONNX vía **sherpa-onnx** (sin PyTorch: ejecutable liviano, CPU, determinista).
- Persistencia: SQLite con migraciones (`PRAGMA user_version`), log de auditoría JSONL encadenado por SHA-256.
- Decodificación universal con ffmpeg (incluido): WAV, FLAC, MP3, OGG/Opus, AAC/M4A, AMR, GSM, audio de video.

## 2. Pipeline
| Etapa | Implementación | Función |
|---|---|---|
| Ingesta | SHA-256, copia de solo lectura, re-verificación en cada uso | `cases.Store.add_sample`, `verify_sample` |
| Metadatos | códec, frecuencia y canales de origen (ffmpeg) | `core.probe` |
| Decodificación | PCM float32 mono 16 kHz; canal y regiones opcionales | `core.decode`, `Store.load_audio` |
| VAD | Silero VAD (ONNX), umbral 0.5 | `core.vad_segments` |
| Calidad | habla neta, SNR (energía voz vs. no-voz), clipping, ancho de banda efectivo (99.5 % energía), factor de cresta | `core.quality` |
| Integridad | silencios digitales internos, discontinuidades abruptas | `cases.integrity_checks` |
| Embeddings | WeSpeaker ResNet34-LM (VoxCeleb2), 256-d, L2 | `core.embedding` |
| Puntuación | coseno + AS-Norm1 (top-K de la cohorte) | `stats.as_norm` |
| Calibración | regresión logística ponderada (prior 0.5), estilo BOSARIS | `stats.fit_logistic_calibration` |
| Incertidumbre | bootstrap (300 réplicas, semilla fija) de los trials de calibración | `stats.bootstrap_log10lr` |
| Tope del LR | log10 LR ∈ [−log10 N_mismo, log10 N_distinto] | `stats.empirical_bounds` |
| Fonética | F0, F1–F4, jitter, shimmer, HNR, CPPS, articulación, pausas (Praat) | `phonetic.analyze` |
| Mahalanobis | diagonal, desvíos entre-hablantes de la población | `phonetic.compare` |

## 3. Elección del modelo
WeSpeaker ResNet34-LM: EER publicado 0.72 % en VoxCeleb1-O (Wang et al., 2023); ONNX oficial distribuido por
el proyecto k2-fsa/sherpa-onnx, fijado por SHA-256 (`scripts/fetch_models.py`). Se descartó implementar un
extractor propio (MFCC+DTW) como motor de decisión, por su desempeño muy inferior.

## 4. Calibración y validación
- Trials mismo-hablante: todos los pares intra-hablante (máx. 60 por hablante). Distinto-hablante: hasta 40 000 pares aleatorios (semilla fija).
- AS-Norm: cohorte = embedding medio por hablante, **excluyendo los dos hablantes del trial**.
- Validación cruzada de 5 particiones por hablante: cada trial se calibra con un modelo que no vio a ninguno de
  sus hablantes. Con esos LLR se calculan Cllr, FAR/FRR (LR=1) y Tippett. EER y Cllr_min (PAV) sobre scores.
- Prueba de sanidad: mediana LLR(VC) > 0 en mismo-hablante y < 0 en distinto-hablante; si falla, la calibración
  queda inhabilitada.
- Los datos de calibración se guardan con su SHA-256; si se alteran, el sistema se niega a usarlos.

## 5. Compuerta de admisibilidad (valores por defecto)
| Parámetro | Valor | Fundamento |
|---|---|---|
| Habla neta mínima (bloqueo) | 3 s | Por debajo, el desempeño de sistemas x-vector/ResNet se degrada severamente (EER > 10–15 % en evaluaciones de duración corta, p.ej. NIST SRE, VoxSRC). |
| Habla neta (advertencia) | 15 s | Sobre ~15–30 s la mejora se satura en condiciones similares. |
| SNR mínima (bloqueo) | 5 dB | Degradación severa de embeddings por debajo de ~5 dB. |
| SNR (advertencia) | 15 dB | |
| Banda angosta | < 4200 Hz | Detecta audio telefónico upsampleado. |
Todos son configurables por caso; cada cambio exige justificación y aparece en el informe.

## 6. Reproducibilidad
Mismas entradas + misma configuración ⇒ mismos resultados: semillas fijas, inferencia ONNX en CPU,
recortes deterministas. Cada análisis registra hash de configuración, hashes de modelos y versión.

## 7. Referencias
Ver la sección de referencias del informe (`vozforense/report.py: REFERENCES`).
