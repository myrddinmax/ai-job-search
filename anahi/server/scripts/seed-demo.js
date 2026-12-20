// Crea una cuenta DEMO con 4 semanas de registros ficticios para evaluar la interfaz.
// Uso: node scripts/seed-demo.js [email] [password]   (nunca se ejecuta automáticamente)
import { openDb } from '../src/db.js';
import { createUser } from '../src/auth.js';
import { runTool } from '../src/tools.js';
import * as store from '../src/store.js';
import { today, addDays } from '../src/summary.js';

const email = process.argv[2] || 'demo@anahi.app', password = process.argv[3] || 'demo-anahi-2026';
const db = openDb();
let user = db.prepare('SELECT id FROM users WHERE email = ?').get(email);
if (user) { console.log('La cuenta demo ya existe:', email); process.exit(0); }
user = createUser(db, { email, password, name: 'Demo' });
const ctx = { db, userId: user.id };
let seed = 7; const rnd = () => ((seed = (seed * 16807) % 2147483647) / 2147483647);
await runTool(ctx, 'update_profile', { name: 'Dahiana (demo)', age: 29, sex: 'f', heightCm: 163, weightKg: 63, activity: 'moderado', goal: 'recomposicion', equipment: ['mancuernas', 'banda', 'banco'], daysPerWeek: 4, minutesPerSession: 45, dietPreferences: 'Le encanta la chipa y el tereré' });
const plan = await runTool(ctx, 'generate_plan', { save: true });
const t = today();
for (let i = 27; i >= 0; i--) {
  const d = addDays(t, -i);
  const w = 63 - (27 - i) * 0.04 + (rnd() - 0.5) * 0.4;
  if (i % 3 === 0) await runTool(ctx, 'log_body', { weightKg: Math.round(w * 10) / 10, date: d, ...(i % 9 === 0 ? { waistCm: Math.round((78 - (27 - i) * 0.08) * 10) / 10, hipCm: 98 } : {}) });
  if (i === 0) continue;
  await runTool(ctx, 'log_food', { date: d, meal: 'desayuno', time: '07:30', estimated: false, source: 'base', items: [{ name: 'Cocido (yerba con leche y azúcar)', grams: 250, kcal: 138, protein: 4, carbs: 21, fat: 4 }, { name: 'Chipa almidón', grams: 50, kcal: 180, protein: 4, carbs: 22.5, fat: 8 }] });
  await runTool(ctx, 'log_food', { date: d, meal: 'almuerzo', time: '12:30', estimated: true, source: 'base', items: [{ name: 'Pechuga de pollo a la plancha', grams: 130 + Math.round(rnd() * 50), kcal: 250, protein: 47, carbs: 0, fat: 5.5 }, { name: 'Mandioca hervida', grams: 200, kcal: 250, protein: 2, carbs: 60, fat: 0.6, fiber: 3.2 }, { name: 'Ensalada mixta', grams: 150, kcal: 30, protein: 1.5, carbs: 5.7, fat: 0.3, fiber: 2.4 }] });
  await runTool(ctx, 'log_food', { date: d, meal: 'cena', time: '20:30', estimated: true, source: 'base', items: [{ name: rnd() > 0.5 ? 'Vori vori de pollo' : 'Bife koygua', grams: 350, kcal: 400 + Math.round(rnd() * 150), protein: 22 + Math.round(rnd() * 10), carbs: 38, fat: 14 }] });
  for (let k = 0; k < 4 + Math.round(rnd() * 3); k++) await runTool(ctx, 'log_water', { ml: 400, date: d });
  await runTool(ctx, 'log_sleep', { hours: Math.round((6 + rnd() * 2.5) * 2) / 2, quality: 3 + Math.round(rnd()), date: d });
  await runTool(ctx, 'log_mood', { mood: 3 + Math.round(rnd() * 2), energy: 2 + Math.round(rnd() * 3), date: d });
  if ([1, 2, 4, 5].includes(new Date(d + 'T12:00:00').getDay())) {
    const day = plan.days[i % plan.days.length];
    const prog = (27 - i) / 27;
    await runTool(ctx, 'log_workout', { name: day.name, date: d, durationMin: 42 + Math.round(rnd() * 10), exercises: day.exercises.map((e) => ({ exerciseId: e.exerciseId, sets: Array.from({ length: e.sets }, () => ({ reps: e.reps, weightKg: e.unit === 'reps' ? Math.round((6 + prog * 3) * 2) / 2 : 0 })) })) });
  }
}
for (let i = 0; i < 7; i++) {
  const d = addDays(t, i), dow = new Date(d + 'T12:00:00').getDay();
  if ([1, 2, 4, 5].includes(dow)) store.upsert(db, user.id, 'plan', { date: d, routineId: plan.id, dayIndex: [1, 2, 4, 5].indexOf(dow) % plan.days.length, name: plan.days[[1, 2, 4, 5].indexOf(dow) % plan.days.length].name, done: false });
}
await runTool(ctx, 'log_food', { meal: 'desayuno', time: '07:40', source: 'base', estimated: false, items: [{ name: 'Yogur griego natural', grams: 170, kcal: 165, protein: 15.3, carbs: 6.6, fat: 8.5 }, { name: 'Banana', grams: 120, kcal: 107, protein: 1.3, carbs: 27.4, fat: 0.4, fiber: 3.1 }] });
await runTool(ctx, 'log_water', { ml: 750 });
await runTool(ctx, 'log_sleep', { hours: 7.5, quality: 4 });
await runTool(ctx, 'remember', { text: 'Prefiere entrenar a la mañana antes del trabajo' });
console.log(`Cuenta demo creada: ${email} / ${password}`);
