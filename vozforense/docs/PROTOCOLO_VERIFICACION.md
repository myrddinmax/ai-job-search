# Protocolo de verificación periódica y recalibración

**En cada inicio:** la app verifica los SHA-256 de los modelos y la cadena del log de auditoría (barra superior).

**Mensual o antes de cada pericia:**
1. `VozForense.exe --selftest` → debe terminar con `AUTOTEST OK`.
2. Revisar en "Población de referencia" que la calibración a usar muestre sanidad ✔ y que su EER/Cllr sean aceptables.
3. Pares de control: comparar dos grabaciones conocidas del mismo hablante (esperado log10 LR > 0) y de hablantes
   distintos (esperado < 0) en la condición del caso. Archivar el resultado.

**Recalibrar cuando:** cambie la condición acústica del caso, se agreguen hablantes a la población, se actualice el
modelo (el sistema rechaza calibraciones hechas con otro modelo) o la verificación de control falle.

**Criterios orientativos de aceptación de una calibración:** Cllr (validación cruzada) < 0.5; Cllr − Cllr_min < 0.1
(buena calibración); sanidad superada; ≥ 30 hablantes. Documentar cualquier excepción.

**Peer review:** el informe, el log de auditoría (`audit_log.jsonl`) y el dossier permiten que un segundo perito
reproduzca el análisis con la misma versión y configuración.
