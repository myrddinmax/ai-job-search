// Herramientas de Anahí: una sola definición usada por
//   • el servidor MCP (ChatGPT developer mode / Apps, Claude, otros clientes MCP)
//   • las GPT Actions (OpenAPI)  • el coach dentro de la app (function calling).
import { z } from 'zod';
import * as store from './store.js';
import { EXERCISES, EXERCISE_BY_ID, searchExercises, searchFoods, scaleFood, EQUIPMENT } from './catalog.js';
import { computeTargets, GOALS, ACTIVITY } from './nutrition.js';
import { buildSession, generateRoutine, suggestProgression, readiness } from './planner.js';
import { dailySummary, progressReport, getProfile, today, nowTime, tzOf, addDays, latestWeight } from './summary.js';
import { lookupBarcode } from './off.js';

const date = z.string().regex(/^\d{4}-\d{2}-\d{2}$/).describe('Fecha YYYY-MM-DD (por defecto hoy en la zona horaria del usuario)');
const meal = z.enum(['desayuno', 'almuerzo', 'merienda', 'cena', 'snack']);
const equipmentEnum = z.enum(Object.keys(EQUIPMENT));

function ctxToday(ctx) { return today(tzOf(getProfile(ctx.db, ctx.userId))); }
function ctxTime(ctx) { return nowTime(tzOf(getProfile(ctx.db, ctx.userId))); }

export const TOOLS = [
  {
    name: 'get_profile', title: 'Ver perfil y metas', readOnly: true,
    description: 'Devuelve el perfil de la usuaria (objetivo, equipamiento, lesiones, preferencias alimentarias), sus metas diarias calculadas y las notas que el coach recuerda. Llamalo antes de recomendar entrenamientos o comidas.',
    schema: z.object({}),
    handler: (ctx) => {
      const p = getProfile(ctx.db, ctx.userId);
      const lw = latestWeight(ctx.db, ctx.userId);
      return { profile: p, targets: computeTargets(p, lw?.weightKg), latestWeight: lw ? { kg: lw.weightKg, date: lw.date } : null,
        memories: store.list(ctx.db, ctx.userId, 'coach_memory').map((m) => m.text), today: ctxToday(ctx) };
    },
  },
  {
    name: 'update_profile', title: 'Actualizar perfil', readOnly: false,
    description: 'Actualiza campos del perfil. Sólo enviá los campos que cambian.',
    schema: z.object({
      name: z.string().optional(), age: z.number().int().min(12).max(100).optional(), sex: z.enum(['f', 'm']).optional(),
      heightCm: z.number().min(100).max(230).optional(), weightKg: z.number().min(30).max(300).optional(),
      activity: z.enum(Object.keys(ACTIVITY)).optional(), goal: z.enum(Object.keys(GOALS)).optional(),
      equipment: z.array(equipmentEnum).optional(), daysPerWeek: z.number().int().min(1).max(7).optional(),
      minutesPerSession: z.number().int().min(10).max(180).optional(), injuries: z.string().optional(),
      dietPreferences: z.string().optional(), restrictions: z.array(z.string()).optional(),
      targets: z.object({ kcal: z.number().optional(), protein: z.number().optional(), carbs: z.number().optional(), fat: z.number().optional(), waterMl: z.number().optional() }).optional(),
    }),
    handler: (ctx, args) => {
      const p = { ...getProfile(ctx.db, ctx.userId), ...args };
      delete p.id; delete p._updatedAt;
      store.upsert(ctx.db, ctx.userId, 'profile', p, 'me');
      return { ok: true, profile: p, targets: computeTargets(p) };
    },
  },
  {
    name: 'get_daily_summary', title: 'Resumen del día', readOnly: true,
    description: 'Calorías, macronutrientes, agua consumidos vs. metas, lo que falta, entrenamientos, sueño, ánimo y readiness del día. Usalo para preguntas como "¿cuántas proteínas me faltan?".',
    schema: z.object({ date: date.optional() }),
    handler: (ctx, { date: d }) => dailySummary(ctx.db, ctx.userId, d),
  },
  {
    name: 'log_food', title: 'Registrar comida', readOnly: false,
    description: 'Registra uno o más alimentos con sus nutrientes. Si los valores son estimaciones (foto, descripción), marcá estimated=true. Antes de registrar estimaciones de una foto, mostrá el detalle a la usuaria y pedí confirmación.',
    schema: z.object({
      items: z.array(z.object({
        name: z.string(), grams: z.number().min(0).optional(), kcal: z.number().min(0), protein: z.number().min(0), carbs: z.number().min(0),
        fat: z.number().min(0), fiber: z.number().min(0).optional(),
      })).min(1).max(30),
      meal: meal.optional(), date: date.optional(), time: z.string().optional(),
      source: z.enum(['foto_ia', 'texto_ia', 'voz', 'manual', 'base', 'codigo_barras', 'etiqueta', 'chatgpt']).optional(),
      estimated: z.boolean().optional(),
    }),
    handler: (ctx, a) => {
      const d = a.date || ctxToday(ctx);
      const ids = a.items.map((it) => store.upsert(ctx.db, ctx.userId, 'food', {
        date: d, time: a.time || ctxTime(ctx), meal: a.meal || guessMeal(a.time || ctxTime(ctx)), ...it, fiber: it.fiber ?? 0,
        source: a.source || 'chatgpt', estimated: a.estimated ?? true,
      }).id);
      const s = dailySummary(ctx.db, ctx.userId, d);
      return { ok: true, ids, consumed: s.consumed, remaining: s.remaining };
    },
  },
  {
    name: 'search_foods', title: 'Buscar alimentos', readOnly: true,
    description: 'Busca en la base local de alimentos de referencia (incluye platos paraguayos) y devuelve nutrientes por 100 g y por porción típica.',
    schema: z.object({ query: z.string().min(2), grams: z.number().optional() }),
    handler: (_ctx, { query, grams }) => ({ results: searchFoods(query, 8).map((f) => ({ ...f, scaled: scaleFood(f, grams ?? f.portion.grams) })) }),
  },
  {
    name: 'lookup_barcode', title: 'Buscar código de barras', readOnly: true,
    description: 'Busca un producto envasado por código de barras en Open Food Facts.',
    schema: z.object({ barcode: z.string() }),
    handler: (_ctx, { barcode }) => lookupBarcode(barcode),
  },
  {
    name: 'log_water', title: 'Registrar agua', readOnly: false,
    description: 'Registra consumo de agua en mililitros y devuelve el progreso de hidratación del día.',
    schema: z.object({ ml: z.number().min(1).max(5000), date: date.optional() }),
    handler: (ctx, { ml, date: d }) => {
      d ||= ctxToday(ctx);
      store.upsert(ctx.db, ctx.userId, 'water', { date: d, time: ctxTime(ctx), ml });
      const s = dailySummary(ctx.db, ctx.userId, d);
      return { ok: true, waterMl: s.consumed.waterMl, targetMl: s.targets.waterMl, percent: Math.round((s.consumed.waterMl / s.targets.waterMl) * 100) };
    },
  },
  {
    name: 'log_body', title: 'Registrar peso y medidas', readOnly: false,
    description: 'Registra peso corporal y/o medidas (cm).',
    schema: z.object({ weightKg: z.number().min(30).max(300).optional(), bodyFatPct: z.number().min(3).max(60).optional(), waistCm: z.number().optional(), hipCm: z.number().optional(), chestCm: z.number().optional(), armCm: z.number().optional(), thighCm: z.number().optional(), date: date.optional(), notes: z.string().optional() }),
    handler: (ctx, a) => ({ ok: true, id: store.upsert(ctx.db, ctx.userId, 'body', { ...a, date: a.date || ctxToday(ctx) }).id }),
  },
  {
    name: 'log_sleep', title: 'Registrar sueño', readOnly: false,
    description: 'Registra horas de sueño (y calidad 1-5) y devuelve el readiness recalculado.',
    schema: z.object({ hours: z.number().min(0).max(16), quality: z.number().int().min(1).max(5).optional(), date: date.optional() }),
    handler: (ctx, a) => {
      const d = a.date || ctxToday(ctx);
      const prev = store.list(ctx.db, ctx.userId, 'sleep', { from: d, to: d }).pop();
      store.upsert(ctx.db, ctx.userId, 'sleep', { date: d, hours: a.hours, quality: a.quality ?? null }, prev?.id);
      return { ok: true, readiness: dailySummary(ctx.db, ctx.userId, d).readiness };
    },
  },
  {
    name: 'log_mood', title: 'Registrar ánimo y energía', readOnly: false,
    description: 'Registra estado de ánimo y energía (1 = muy bajo, 5 = excelente).',
    schema: z.object({ mood: z.number().int().min(1).max(5).optional(), energy: z.number().int().min(1).max(5).optional(), notes: z.string().optional(), date: date.optional() }),
    handler: (ctx, a) => {
      const d = a.date || ctxToday(ctx);
      const prev = store.list(ctx.db, ctx.userId, 'mood', { from: d, to: d }).pop();
      store.upsert(ctx.db, ctx.userId, 'mood', { ...(prev || {}), ...a, date: d, id: undefined, _updatedAt: undefined }, prev?.id);
      return { ok: true, readiness: dailySummary(ctx.db, ctx.userId, d).readiness };
    },
  },
  {
    name: 'get_readiness', title: 'Disposición para entrenar', readOnly: true,
    description: 'Calcula la disposición (readiness 0-100) según sueño, energía y ánimo del día y recomienda cómo ajustar el entrenamiento.',
    schema: z.object({ date: date.optional(), sleepHours: z.number().optional(), energy: z.number().int().min(1).max(5).optional() }),
    handler: (ctx, a) => {
      const s = dailySummary(ctx.db, ctx.userId, a.date);
      return readiness({ sleepHours: a.sleepHours ?? s.sleep?.hours, sleepQuality: s.sleep?.quality, energy: a.energy ?? s.mood?.energy, mood: s.mood?.mood });
    },
  },
  {
    name: 'get_history', title: 'Historial', readOnly: true,
    description: 'Devuelve registros históricos por tipo y rango de fechas (máx. 120 días).',
    schema: z.object({ types: z.array(z.enum(['food', 'water', 'workout', 'body', 'sleep', 'mood', 'plan'])).min(1), from: date.optional(), to: date.optional(), days: z.number().int().min(1).max(120).optional() }),
    handler: (ctx, a) => {
      const to = a.to || ctxToday(ctx);
      const from = a.from || addDays(to, -((a.days ?? 7) - 1));
      const out = { from, to };
      for (const t of a.types) out[t] = store.list(ctx.db, ctx.userId, t, { from, to, limit: 2000 }).map(({ _updatedAt, ...r }) => r);
      return out;
    },
  },
  {
    name: 'get_progress_report', title: 'Reporte de progreso', readOnly: true,
    description: 'Compara la evolución semana a semana (calorías, proteína, agua, entrenamientos, volumen, peso, sueño, energía) de las últimas N semanas.',
    schema: z.object({ weeks: z.number().int().min(1).max(26).optional() }),
    handler: (ctx, { weeks }) => progressReport(ctx.db, ctx.userId, weeks ?? 4),
  },
  {
    name: 'search_exercises', title: 'Buscar ejercicios', readOnly: true,
    description: 'Busca en la biblioteca de ejercicios por grupo, músculo, texto o equipamiento disponible. Devuelve indicaciones de técnica, respiración y errores comunes.',
    schema: z.object({ query: z.string().optional(), group: z.enum(['piernas', 'gluteos', 'pecho', 'espalda', 'hombros', 'brazos', 'core', 'cardio']).optional(), muscle: z.string().optional(), equipment: z.array(equipmentEnum).optional().describe('Equipamiento disponible; omitir = cualquiera. [] = sólo peso corporal') }),
    handler: (ctx, a) => ({ exercises: searchExercises({ ...a, custom: store.list(ctx.db, ctx.userId, 'custom_exercise') }).map(({ motion, props, ...e }) => e) }),
  },
  {
    name: 'generate_workout', title: 'Generar sesión de entrenamiento', readOnly: true,
    description: 'Genera una sesión con los ejercicios de la biblioteca según minutos, equipamiento, energía y lesiones del perfil. Podés ajustarla después y guardarla con save_routine o registrarla con log_workout.',
    schema: z.object({ minutes: z.number().int().min(10).max(120).optional(), equipment: z.array(equipmentEnum).optional(), focus: z.string().optional().describe('full, upper, lower o un grupo muscular (piernas, gluteos, pecho...)'), energy: z.number().int().min(1).max(5).optional(), dumbbellKg: z.number().optional() }),
    handler: (ctx, a) => {
      const p = getProfile(ctx.db, ctx.userId);
      const s = buildSession({ type: ['upper', 'lower', 'full'].includes(a.focus) ? a.focus : 'full', focus: ['upper', 'lower', 'full'].includes(a.focus) ? undefined : a.focus,
        minutes: a.minutes ?? p.minutesPerSession ?? 45, equipment: a.equipment ?? p.equipment ?? [], goal: p.goal, level: p.level ?? 2, injuries: p.injuries, energy: a.energy ?? 3, variant: new Date().getDate() });
      if (a.dumbbellKg) s.load = `Usá las mancuernas de ${a.dumbbellKg} kg; si un ejercicio queda liviano, hacé tempo lento (3 s bajando) o pausas.`;
      return s;
    },
  },
  {
    name: 'generate_plan', title: 'Generar plan semanal', readOnly: false,
    description: 'Genera un plan semanal completo según el perfil y lo guarda como rutina activa.',
    schema: z.object({ daysPerWeek: z.number().int().min(1).max(7).optional(), minutes: z.number().int().optional(), equipment: z.array(equipmentEnum).optional(), save: z.boolean().optional() }),
    handler: (ctx, a) => {
      const r = generateRoutine(getProfile(ctx.db, ctx.userId), a);
      if (a.save !== false) r.id = store.upsert(ctx.db, ctx.userId, 'routine', { ...r, active: true, createdAt: Date.now() }).id;
      return r;
    },
  },
  {
    name: 'save_routine', title: 'Guardar rutina', readOnly: false,
    description: 'Guarda una rutina (creada o modificada en la conversación) para que aparezca en la app.',
    schema: z.object({ name: z.string(), notes: z.string().optional(), days: z.array(z.object({ name: z.string(), exercises: z.array(z.object({ exerciseId: z.string().describe('id de search_exercises'), sets: z.number().int(), reps: z.number().int(), rest: z.number().int().optional(), weightKg: z.number().optional() })) })).min(1), active: z.boolean().optional() }),
    handler: (ctx, a) => {
      const bad = a.days.flatMap((d) => d.exercises).filter((e) => !EXERCISE_BY_ID[e.exerciseId] && !store.get(ctx.db, ctx.userId, 'custom_exercise', e.exerciseId));
      if (bad.length) return { ok: false, error: 'Ejercicios desconocidos: ' + bad.map((b) => b.exerciseId).join(', ') + '. Usá search_exercises.' };
      const days = a.days.map((d) => ({ ...d, exercises: d.exercises.map((e) => ({ ...e, name: EXERCISE_BY_ID[e.exerciseId]?.name, rest: e.rest ?? 90, unit: EXERCISE_BY_ID[e.exerciseId]?.kind === 'time' ? 'segundos' : 'reps' })) }));
      const rec = store.upsert(ctx.db, ctx.userId, 'routine', { name: a.name, notes: a.notes || '', days, source: 'chatgpt', active: a.active ?? true, createdAt: Date.now() });
      return { ok: true, id: rec.id };
    },
  },
  {
    name: 'get_routines', title: 'Ver rutinas', readOnly: true,
    description: 'Lista las rutinas guardadas.',
    schema: z.object({}),
    handler: (ctx) => ({ routines: store.list(ctx.db, ctx.userId, 'routine').map(({ _updatedAt, ...r }) => r) }),
  },
  {
    name: 'schedule_workout', title: 'Agendar entrenamiento', readOnly: false,
    description: 'Agenda un día de una rutina en el calendario.',
    schema: z.object({ date, routineId: z.string(), dayIndex: z.number().int().min(0) }),
    handler: (ctx, a) => {
      const r = store.get(ctx.db, ctx.userId, 'routine', a.routineId);
      if (!r) return { ok: false, error: 'Rutina no encontrada' };
      return { ok: true, id: store.upsert(ctx.db, ctx.userId, 'plan', { ...a, name: r.days?.[a.dayIndex]?.name ?? r.name, done: false }).id };
    },
  },
  {
    name: 'log_workout', title: 'Registrar entrenamiento', readOnly: false,
    description: 'Registra un entrenamiento realizado con series, repeticiones y cargas.',
    schema: z.object({ name: z.string(), date: date.optional(), durationMin: z.number().optional(), notes: z.string().optional(), exercises: z.array(z.object({ exerciseId: z.string().optional(), name: z.string().optional(), sets: z.array(z.object({ reps: z.number(), weightKg: z.number().optional() })) })).min(1) }),
    handler: (ctx, a) => {
      const exercises = a.exercises.map((e) => ({ exerciseId: e.exerciseId || null, name: e.name || EXERCISE_BY_ID[e.exerciseId]?.name, sets: e.sets.map((s) => ({ ...s, weightKg: s.weightKg ?? 0, done: true })) }));
      return { ok: true, id: store.upsert(ctx.db, ctx.userId, 'workout', { name: a.name, date: a.date || ctxToday(ctx), durationSec: Math.round((a.durationMin || 0) * 60), status: 'completado', exercises, notes: a.notes || '', source: 'chatgpt' }).id };
    },
  },
  {
    name: 'get_progression', title: 'Sugerencia de progresión', readOnly: true,
    description: 'Sugiere la carga para la próxima sesión de un ejercicio según el historial (doble progresión).',
    schema: z.object({ exerciseId: z.string(), targetReps: z.number().int().optional() }),
    handler: (ctx, { exerciseId, targetReps }) => {
      const ws = store.list(ctx.db, ctx.userId, 'workout').filter((w) => (w.exercises || []).some((e) => e.exerciseId === exerciseId));
      const last = ws.pop();
      const sets = last?.exercises.find((e) => e.exerciseId === exerciseId)?.sets || [];
      return { exercise: EXERCISE_BY_ID[exerciseId]?.name ?? exerciseId, lastDate: last?.date ?? null, lastSets: sets, suggestion: suggestProgression(EXERCISE_BY_ID[exerciseId], sets, targetReps ?? 10) };
    },
  },
  {
    name: 'remember', title: 'Recordar dato', readOnly: false,
    description: 'Guarda un dato relevante y duradero de la usuaria (preferencia, contexto, logro) para dar continuidad entre conversaciones. No guardes datos médicos sensibles salvo que la usuaria lo pida.',
    schema: z.object({ text: z.string().min(3).max(500) }),
    handler: (ctx, { text }) => ({ ok: true, id: store.upsert(ctx.db, ctx.userId, 'coach_memory', { text, date: ctxToday(ctx) }).id }),
  },
  {
    name: 'delete_entry', title: 'Borrar registro', readOnly: false, destructive: true,
    description: 'Borra un registro (por ejemplo una comida mal cargada). Requiere el id obtenido de get_daily_summary o get_history.',
    schema: z.object({ collection: z.enum(['food', 'water', 'workout', 'body', 'sleep', 'mood', 'plan', 'routine', 'coach_memory']), id: z.string() }),
    handler: (ctx, { collection, id }) => {
      if (!store.get(ctx.db, ctx.userId, collection, id)) return { ok: false, error: 'No encontrado' };
      store.remove(ctx.db, ctx.userId, collection, id);
      return { ok: true };
    },
  },
];

export const TOOL_BY_NAME = Object.fromEntries(TOOLS.map((t) => [t.name, t]));

function guessMeal(time = '12:00') {
  const h = Number(String(time).slice(0, 2));
  return h < 10 ? 'desayuno' : h < 15 ? 'almuerzo' : h < 19 ? 'merienda' : 'cena';
}

/** Ejecuta una herramienta validando los argumentos. */
export async function runTool(ctx, name, args = {}) {
  const t = TOOL_BY_NAME[name];
  if (!t) throw Object.assign(new Error(`Herramienta desconocida: ${name}`), { status: 404 });
  const parsed = t.schema.safeParse(args ?? {});
  if (!parsed.success) throw Object.assign(new Error('Argumentos inválidos: ' + parsed.error.issues.map((i) => `${i.path.join('.')}: ${i.message}`).join('; ')), { status: 400 });
  return await t.handler(ctx, parsed.data);
}

export function jsonSchemaOf(t) {
  const s = z.toJSONSchema(t.schema, { target: 'draft-2020-12' });
  delete s.$schema;
  return s;
}

export { EXERCISES };
