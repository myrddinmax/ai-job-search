# VozForense — Comparación forense de hablantes (dubitada vs. indubitada)

Aplicación de escritorio para Windows (100 % local) que evalúa grabaciones de voz en el **marco de
razón de verosimilitud (LR)** recomendado por ENFSI (2015) y el consenso de validación de Morrison et al. (2021).

> El sistema **no** dice "es la misma persona". Informa cuánto más probables son los resultados bajo
> Hp (mismo hablante) que bajo Hd (otro hablante de la población de referencia), con incertidumbre,
> y se niega a concluir si no hay calibración válida, si la muestra no supera la compuerta de calidad
> o si hay alertas de integridad sin revisar.

## Instalación y uso (perito)
1. Descargue la carpeta `VozForense-Windows-x64` (artefacto de compilación) y descomprímala, p.ej. en `C:\VozForense`.
2. Ejecute `VozForense.exe` (o `Iniciar_VozForense.bat`). Se abre el navegador en `http://127.0.0.1:8765`.
   La ventana negra es el servidor local: ciérrela para salir. No requiere internet ni instalación.
3. Flujo: **Casos → Muestras → Población de referencia → Análisis → Informe**.
   - Cargue indubitada(s) y dubitada(s) documentando la procedencia (obligatorio). Se calcula SHA-256 y el
     original queda en solo lectura en `%LOCALAPPDATA%\VozForense\cases\`.
   - Revise las alertas de calidad. Si hay más de un hablante, abra "Ver / seleccionar" e indique las regiones
     del hablante de interés (diarización manual, queda registrada).
   - Elija la población de referencia más comparable (sexo, idioma, condición de canal). Vienen incluidas
     poblaciones de **español rioplatense (OpenSLR 61)** en tres condiciones (limpio / WhatsApp-Opus / telefónico),
     masculino y femenino, con su dossier de validación en `dossiers\`.
   - Ejecute la comparación y descargue el informe en PDF o DOCX.
4. Autodiagnóstico: `VozForense.exe --selftest` verifica modelos (hash), ffmpeg y el pipeline.

## Poblaciones propias (muy recomendado para casos de Paraguay)
Las poblaciones incluidas **no son de español paraguayo**. Para casos reales construya una población propia:
`Población de referencia → Construir`, carpeta con una subcarpeta por hablante (≥ 2 grabaciones c/u; mínimo 10,
recomendado ≥ 30 hablantes del mismo sexo), en la **misma condición de canal** que el caso (p.ej. notas de voz de
WhatsApp vs. toma directa). El sistema calcula EER, Cllr, Cllr_min, Tippett, DET y genera el dossier.

## Para desarrolladores
```
pip install -r requirements-dev.txt
python scripts/fetch_models.py
python -m pytest                       # núcleo estadístico + custodia
VF_TEST_CORPUS=<corpus etiquetado> python -m pytest   # + prueba de sanidad con voces reales
python -m vozforense                   # inicia la app
```
El ejecutable Windows se compila con GitHub Actions (`.github/workflows/vozforense-windows.yml`).

Documentación: `docs/MANUAL_TECNICO.md`, `docs/LIMITACIONES_Y_ALCANCE.md`, `docs/PROTOCOLO_VERIFICACION.md`.
