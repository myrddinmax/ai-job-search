# Limitaciones conocidas y alcance de uso
*(redactado para lectura por el tribunal y por la contraparte)*

1. **Naturaleza del resultado.** El sistema produce una razón de verosimilitud (LR). No expresa la probabilidad de
   que una voz pertenezca a una persona. Interpretarlo así constituye la "falacia del fiscal".
2. **Población de referencia.** El LR depende de la población elegida. Las poblaciones incluidas provienen de
   habla leída en español rioplatense de Argentina (OpenSLR 61) y **no representan el español de Paraguay** ni el
   contacto con guaraní (jopara). Si no se usa una población paraguaya, esa brecha es una limitación material.
3. **Condición de canal.** Las condiciones "WhatsApp" y "telefónico" incluidas son simulaciones por recodificación,
   no grabaciones reales por esos canales. La discordancia entre dubitada e indubitada (canal, códec, ruido,
   estilo de habla, tiempo transcurrido) es la principal fuente de error.
4. **Duración.** Con poca habla neta la incertidumbre crece. Por debajo de 3 s el sistema no emite LR.
5. **Modelo.** El extractor de embeddings fue entrenado en VoxCeleb (mayoritariamente inglés). Su desempeño en
   español se mide en cada población de referencia (dossier), no se presume.
6. **Anti-spoofing.** No se implementa detección automática de voz sintética o convertida. Los controles de
   integridad se limitan a silencios digitales y discontinuidades de muestra. La autenticidad debe examinarse
   por separado cuando esté controvertida.
7. **Diarización.** No hay diarización automática: el perito selecciona manualmente las regiones del hablante.
8. **Rama fonética.** Es de apoyo y control; no se fusiona con el LR. Las divergencias se señalan para revisión.
9. **Tope del LR.** El valor informado se limita al rango que la cantidad de comparaciones de validación permite sostener.
10. **Estados especiales.** Emoción, enfermedad, intoxicación, disimulo o imitación no se evalúan automáticamente.
