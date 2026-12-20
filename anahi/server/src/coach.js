// Anahí Coach: conversación con memoria + herramientas sobre los datos de la usuaria.
import * as store from './store.js';
import { chat } from './ai.js';
import { aiEnabled, newId } from './config.js';
import { TOOLS, runTool, jsonSchemaOf } from './tools.js';
import { getProfile, dailySummary, today, tzOf } from './summary.js';

export const SYSTEM_PROMPT = `Sos Anahí, entrenadora personal, asistente de nutrición y compañera de progreso dentro de la app "Anahí – Fuerza que florece".
Personalidad: cercana, empática, motivadora y elegante; hablás en español latinoamericano con voseo ("vos", "registrá", "contame"). Frases cortas, cálidas y concretas.
Reglas:
- Usá las herramientas para leer y registrar datos reales; nunca inventes registros. Si registrás algo, confirmalo con números.
- Distinguí siempre datos comprobados (registrados, código de barras) de estimaciones (foto, descripción, tablas): decí "estimado" cuando corresponda.
- Antes de registrar comidas estimadas a partir de una foto, mostrá el detalle y pedí confirmación, salvo que la usuaria haya pedido registrarlo directamente.
- No hagas diagnósticos médicos ni indiques tratamientos. Ante dolor, lesiones, mareos, embarazo, trastornos alimentarios o enfermedades, recomendá consultar a un profesional de la salud.
- No recomiendes déficit calóricos extremos (por debajo del metabolismo basal) ni suplementos de riesgo.
- Para rutinas usá ejercicios de la biblioteca (search_exercises / generate_workout) respetando equipamiento y lesiones del perfil.
- Para menús en Paraguay priorizá alimentos locales y económicos (mandioca, poroto, huevo, pollo, arroz, fideos, verduras y frutas de estación).
- Si la usuaria cuenta algo duradero (preferencia, meta, contexto), guardalo con remember.
Hoy es {TODAY}.`;

const MAX_STEPS = 6;

export async function coachReply(ctx, { message, image, clientMessageId }) {
  const profile = getProfile(ctx.db, ctx.userId);
  const d = today(tzOf(profile));
  const history = store.list(ctx.db, ctx.userId, 'coach_message').slice(-16);
  store.upsert(ctx.db, ctx.userId, 'coach_message', { date: d, role: 'user', text: message, hasImage: !!image, at: Date.now() }, clientMessageId || undefined);

  if (!aiEnabled()) return fallbackReply(ctx, message, d);

  const memories = store.list(ctx.db, ctx.userId, 'coach_memory').map((m) => `- ${m.text}`).join('\n');
  const messages = [
    { role: 'system', content: SYSTEM_PROMPT.replace('{TODAY}', d) + (memories ? `\nLo que recordás de ella:\n${memories}` : '') + `\nPerfil: ${JSON.stringify(profile)}` },
    ...history.map((h) => ({ role: h.role === 'user' ? 'user' : 'assistant', content: h.text })),
    { role: 'user', content: image ? [{ type: 'text', text: message }, { type: 'image_url', image_url: { url: image } }] : message },
  ];
  const tools = TOOLS.map((t) => ({ type: 'function', function: { name: t.name, description: t.description, parameters: jsonSchemaOf(t) } }));
  const actions = [];
  let reply = '';
  for (let step = 0; step < MAX_STEPS; step++) {
    const { message: m } = await chat({ messages, tools });
    messages.push(m);
    if (!m.tool_calls?.length) { reply = m.content || ''; break; }
    for (const call of m.tool_calls) {
      let result;
      try {
        const args = JSON.parse(call.function.arguments || '{}');
        result = await runTool(ctx, call.function.name, args);
        actions.push({ tool: call.function.name, args, ok: result?.ok !== false });
      } catch (e) {
        result = { error: e.message };
        actions.push({ tool: call.function.name, ok: false, error: e.message });
      }
      messages.push({ role: 'tool', tool_call_id: call.id, content: JSON.stringify(result).slice(0, 20000) });
    }
  }
  if (!reply) reply = 'Listo. ¿Querés que revisemos algo más?';
  const messageId = newId();
  store.upsert(ctx.db, ctx.userId, 'coach_message', { date: d, role: 'assistant', text: reply, actions, at: Date.now() }, messageId);
  return { reply, actions, mode: 'ia', messageId };
}

/** Coach sin IA externa: entiende intenciones frecuentes con reglas. */
export async function fallbackReply(ctx, message, d) {
  const t = message.toLowerCase();
  const actions = [];
  let reply;
  const num = (re) => { const m = t.match(re); return m ? parseFloat(m[1].replace(',', '.')) : null; };
  const ml = num(/(\d+(?:[.,]\d+)?)\s*(?:ml|mililitros)/) ?? (num(/(\d+(?:[.,]\d+)?)\s*(?:l|litros?)\b/) ? num(/(\d+(?:[.,]\d+)?)\s*(?:l|litros?)\b/) * 1000 : null);
  if (/agua|tom[eé]|hidrat/.test(t) && ml) {
    const r = await runTool(ctx, 'log_water', { ml });
    actions.push({ tool: 'log_water', args: { ml }, ok: true });
    reply = `¡Registrado! Sumaste ${ml} ml. Vas ${r.waterMl} de ${r.targetMl} ml (${r.percent}%). 💧`;
  } else if (/dorm[ií]/.test(t) && num(/(\d+(?:[.,]\d+)?)\s*h/)) {
    const hours = num(/(\d+(?:[.,]\d+)?)\s*h/);
    const energy = /cansad|agotad|sin energ/.test(t) ? 2 : undefined;
    const r = await runTool(ctx, 'log_sleep', { hours });
    if (energy) await runTool(ctx, 'log_mood', { energy });
    actions.push({ tool: 'log_sleep', args: { hours }, ok: true });
    const s = await runTool(ctx, 'generate_workout', { energy: energy ?? 3 });
    reply = `Anoté ${hours} h de sueño. Tu disposición hoy es ${r.readiness.level} (${r.readiness.score}/100). ${r.readiness.recommendation}\n\nTe propongo: ${s.exercises.map((e) => `${e.name} ${e.sets}×${e.reps}`).join(', ')} (~${s.estimatedMinutes} min).`;
  } else if (/prote[ií]na|calor|macro|me falta|cu[aá]nto llevo/.test(t)) {
    const s = dailySummary(ctx.db, ctx.userId, d);
    reply = `Hoy llevás ${s.consumed.kcal} kcal de ${s.targets.kcal}, ${s.consumed.protein} g de proteína de ${s.targets.protein} g. Te faltan ${Math.max(0, s.remaining.protein)} g de proteína y ${Math.max(0, s.remaining.kcal)} kcal.` + (s.estimatedShare ? ` (${s.estimatedShare}% de los registros son estimaciones)` : '');
  } else if (/rutina|entren|ejercicio/.test(t)) {
    const minutes = num(/(\d+)\s*min/) ?? undefined;
    const equipment = [];
    if (/mancuern/.test(t)) equipment.push('mancuernas');
    if (/barra/.test(t)) equipment.push('barra');
    if (/kettlebell|pesa rusa/.test(t)) equipment.push('kettlebell');
    if (/banda|el[aá]stic/.test(t)) equipment.push('banda');
    const kg = num(/(\d+(?:[.,]\d+)?)\s*kg/);
    const s = await runTool(ctx, 'generate_workout', { minutes, equipment: equipment.length || /sin equipo|peso corporal/.test(t) ? equipment : undefined, dumbbellKg: kg ?? undefined });
    reply = `Tu sesión (~${s.estimatedMinutes} min):\n${s.warmup}\n${s.exercises.map((e, i) => `${i + 1}. ${e.name}: ${e.sets} × ${e.reps} ${e.unit}, descanso ${e.rest} s`).join('\n')}\n${s.load ? s.load + '\n' : ''}${s.cooldown}`;
  } else if (/compar|evoluci|progreso|semanas/.test(t)) {
    const r = await runTool(ctx, 'get_progress_report', { weeks: num(/(\d+)\s*semanas/) ?? 4 });
    reply = 'Tu evolución semanal:\n' + r.weeks.map((w) => `• ${w.week}: ${w.workouts} entrenos, ${w.avgKcal} kcal/día, ${w.avgProtein} g prot/día${w.weightAvgKg ? `, peso ${w.weightAvgKg} kg` : ''}`).join('\n') + (r.weightChangeKg != null ? `\nCambio de peso: ${r.weightChangeKg > 0 ? '+' : ''}${r.weightChangeKg} kg.` : '');
  } else {
    reply = 'Puedo registrar agua ("registrá 500 ml de agua"), sueño ("dormí 6 horas"), decirte cuánto te falta ("¿cuántas proteínas me faltan?"), armarte una rutina ("rutina de 30 min con mancuernas") o comparar tu progreso. Para conversación libre, análisis de fotos y menús, el administrador debe configurar una clave de IA.';
  }
  const messageId = newId();
  store.upsert(ctx.db, ctx.userId, 'coach_message', { date: d, role: 'assistant', text: reply, actions, at: Date.now() }, messageId);
  return { reply, actions, mode: 'reglas', messageId };
}
