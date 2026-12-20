import { test, describe, before, after } from 'node:test';
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import { startServer } from './helpers.js';

let S;
before(async () => { S = await startServer(); });
after(async () => { await S.close(); });

describe('autenticación', () => {
  test('registro, login, /me y errores', async () => {
    const r = await S.call('POST', '/api/auth/register', { body: { email: 'Dahiana@Test.py', password: 'clave-segura-1', name: 'Dahiana' } });
    assert.equal(r.status, 201);
    assert.match(r.body.token, /^anh_s_/);
    const dup = await S.call('POST', '/api/auth/register', { body: { email: 'dahiana@test.py', password: 'clave-segura-1' } });
    assert.equal(dup.status, 409);
    const bad = await S.call('POST', '/api/auth/login', { body: { email: 'dahiana@test.py', password: 'incorrecta' } });
    assert.equal(bad.status, 401);
    const ok = await S.call('POST', '/api/auth/login', { body: { email: 'dahiana@test.py', password: 'clave-segura-1' } });
    assert.equal(ok.status, 200);
    const me = await S.call('GET', '/api/me', { token: ok.body.token });
    assert.equal(me.body.user.email, 'dahiana@test.py');
    assert.equal((await S.call('GET', '/api/me')).status, 401);
    const short = await S.call('POST', '/api/auth/register', { body: { email: 'x@y.com', password: '123' } });
    assert.equal(short.status, 400);
  });
  test('tokens personales: crear, usar y revocar', async () => {
    const { token } = await S.register();
    const pat = (await S.call('POST', '/api/tokens', { token, body: { label: 'GPT' } })).body.token;
    assert.match(pat, /^anh_pat_/);
    assert.equal((await S.call('GET', '/api/me', { token: pat })).status, 200);
    const list = (await S.call('GET', '/api/tokens', { token })).body.tokens;
    const id = list.find((t) => t.kind === 'pat').id;
    await S.call('DELETE', `/api/tokens/${id}`, { token });
    assert.equal((await S.call('GET', '/api/me', { token: pat })).status, 401);
  });
});

describe('sincronización', () => {
  test('push idempotente, pull incremental y LWW', async () => {
    const { token } = await S.register();
    const id = crypto.randomUUID();
    const ch = { collection: 'water', id, data: { date: '2026-12-20', ml: 250 }, updatedAt: 1000 };
    const p1 = await S.call('POST', '/api/sync/push', { token, body: { device: 'tel', changes: [ch] } });
    assert.equal(p1.body.results[0].applied, true);
    // Reintento idéntico: no duplica
    const p2 = await S.call('POST', '/api/sync/push', { token, body: { device: 'tel', changes: [ch] } });
    assert.equal(p2.body.results[0].applied, false);
    const all = await S.call('GET', '/api/sync/pull?since=0', { token });
    assert.equal(all.body.changes.filter((c) => c.id === id).length, 1);
    // Versión más vieja desde otro dispositivo: se rechaza y se devuelve la del servidor
    const old = await S.call('POST', '/api/sync/push', { token, body: { device: 'web', changes: [{ ...ch, data: { date: '2026-12-20', ml: 999 }, updatedAt: 500 }] } });
    assert.equal(old.body.results[0].applied, false);
    assert.equal(old.body.results[0].server.data.ml, 250);
    // Versión más nueva gana
    await S.call('POST', '/api/sync/push', { token, body: { device: 'web', changes: [{ ...ch, data: { date: '2026-12-20', ml: 500 }, updatedAt: 2000 }] } });
    const cursor = all.body.cursor;
    const inc = await S.call('GET', `/api/sync/pull?since=${cursor}`, { token });
    assert.equal(inc.body.changes.length, 1);
    assert.equal(inc.body.changes[0].data.ml, 500);
    // Borrado con lápida
    await S.call('POST', '/api/sync/push', { token, body: { device: 'web', changes: [{ collection: 'water', id, deleted: true, updatedAt: 3000 }] } });
    const del = await S.call('GET', `/api/sync/pull?since=${inc.body.cursor}`, { token });
    assert.equal(del.body.changes[0].deleted, true);
    assert.equal(del.body.changes[0].data, null);
  });
  test('aislamiento entre usuarias', async () => {
    const a = await S.register(), b = await S.register();
    await S.call('POST', '/api/sync/push', { token: a.token, body: { changes: [{ collection: 'body', id: 'x1', data: { date: '2026-12-01', weightKg: 60 } }] } });
    const pb = await S.call('GET', '/api/sync/pull?since=0', { token: b.token });
    assert.equal(pb.body.changes.length, 0);
  });
  test('colección inválida y paginación', async () => {
    const { token } = await S.register();
    const bad = await S.call('POST', '/api/sync/push', { token, body: { changes: [{ collection: 'hack', id: '1', data: {} }] } });
    assert.equal(bad.status, 400);
    const changes = Array.from({ length: 30 }, (_, i) => ({ collection: 'water', id: 'w' + i, data: { date: '2026-12-20', ml: 100 } }));
    await S.call('POST', '/api/sync/push', { token, body: { changes } });
    const p = await S.call('GET', '/api/sync/pull?since=0&limit=20', { token });
    assert.equal(p.body.changes.length, 20);
    assert.equal(p.body.hasMore, true);
    const p2 = await S.call('GET', `/api/sync/pull?since=${p.body.cursor}&limit=20`, { token });
    assert.equal(p2.body.changes.length, 10);
    assert.equal(p2.body.hasMore, false);
  });
  test('exportar e importar en otra cuenta', async () => {
    const a = await S.register(), b = await S.register();
    await S.call('POST', '/api/actions/log_water', { token: a.token, body: { ml: 300, date: '2026-12-19' } });
    await S.call('POST', '/api/actions/log_body', { token: a.token, body: { weightKg: 61.5, date: '2026-12-19' } });
    const exp = await S.call('GET', '/api/export', { token: a.token });
    assert.equal(exp.body.format, 'anahi-export');
    const imp = await S.call('POST', '/api/import', { token: b.token, body: exp.body });
    assert.equal(imp.body.applied, 2);
    const w = await S.call('GET', '/api/records/water', { token: b.token });
    assert.equal(w.body.items[0].ml, 300);
  });
});

describe('herramientas y resúmenes', () => {
  test('perfil → metas, comida, agua y proteína faltante', async () => {
    const { token } = await S.register();
    const p = await S.call('POST', '/api/actions/update_profile', { token, body: { name: 'Dahiana', age: 28, sex: 'f', heightCm: 162, weightKg: 60, activity: 'moderado', goal: 'recomposicion', equipment: ['mancuernas'] } });
    assert.equal(p.status, 200);
    // Mifflin: 10*60+6.25*162-5*28-161 = 1311.5 ; *1.55 = 2032.8 ; -10% = 1829.5 → 1830
    assert.equal(p.body.targets.kcal, 1830);
    assert.equal(p.body.targets.protein, 120);
    const date = '2026-12-20';
    await S.call('POST', '/api/actions/log_food', { token, body: { date, meal: 'almuerzo', items: [{ name: 'Pollo', grams: 150, kcal: 248, protein: 46.5, carbs: 0, fat: 5.4 }, { name: 'Mandioca', grams: 200, kcal: 250, protein: 2, carbs: 60, fat: 0.6 }] } });
    const w = await S.call('POST', '/api/actions/log_water', { token, body: { ml: 500, date } });
    assert.equal(w.body.waterMl, 500);
    const s = await S.call('GET', `/api/summary?date=${date}`, { token });
    assert.equal(s.body.consumed.protein, 48.5);
    assert.equal(s.body.remaining.protein, 71.5);
    assert.equal(s.body.consumed.kcal, 498);
    assert.equal(s.body.meals.almuerzo.length, 2);
  });
  test('validación de argumentos y herramienta desconocida', async () => {
    const { token } = await S.register();
    assert.equal((await S.call('POST', '/api/actions/log_water', { token, body: { ml: -3 } })).status, 400);
    assert.equal((await S.call('POST', '/api/actions/rm_rf', { token, body: {} })).status, 404);
  });
  test('rutina respeta equipamiento y lesiones', async () => {
    const { token } = await S.register();
    await S.call('POST', '/api/actions/update_profile', { token, body: { goal: 'hipertrofia', equipment: [], injuries: 'dolor de rodilla', daysPerWeek: 3, minutesPerSession: 45 } });
    const r = await S.call('POST', '/api/actions/generate_plan', { token, body: {} });
    assert.equal(r.body.days.length, 3);
    const cat = (await S.call('GET', '/api/catalog')).body.exercises;
    const byId = Object.fromEntries(cat.map((e) => [e.id, e]));
    for (const d of r.body.days) {
      assert.ok(d.exercises.length >= 3);
      for (const e of d.exercises) {
        assert.deepEqual(byId[e.exerciseId].equipment, [], `${e.exerciseId} requiere equipamiento`);
        assert.ok(!['squat', 'lunge', 'jumping_jack', 'high_knees'].includes(byId[e.exerciseId].motion), `${e.exerciseId} contraindicado para rodilla`);
      }
    }
    const routines = await S.call('POST', '/api/actions/get_routines', { token, body: {} });
    assert.equal(routines.body.routines.length, 1);
  });
  test('sesión de 30 min con mancuernas de 10 kg', async () => {
    const { token } = await S.register();
    const s = await S.call('POST', '/api/actions/generate_workout', { token, body: { minutes: 30, equipment: ['mancuernas'], dumbbellKg: 10 } });
    assert.ok(s.body.exercises.length >= 3);
    assert.ok(s.body.estimatedMinutes <= 40, `estimado ${s.body.estimatedMinutes}`);
    assert.match(s.body.load, /10 kg/);
  });
  test('progresión de cargas y reporte semanal', async () => {
    const { token } = await S.register();
    await S.call('POST', '/api/actions/log_workout', { token, body: { name: 'Piernas', date: '2026-12-10', exercises: [{ exerciseId: 'sentadilla_barra', sets: [{ reps: 8, weightKg: 40 }, { reps: 8, weightKg: 40 }, { reps: 8, weightKg: 40 }] }] } });
    const p = await S.call('POST', '/api/actions/get_progression', { token, body: { exerciseId: 'sentadilla_barra', targetReps: 8 } });
    assert.equal(p.body.suggestion.action, 'subir');
    assert.equal(p.body.suggestion.weightKg, 42.5);
    await S.call('POST', '/api/actions/log_body', { token, body: { weightKg: 62, date: '2026-11-25' } });
    await S.call('POST', '/api/actions/log_body', { token, body: { weightKg: 61, date: '2026-12-18' } });
    const rep = await S.call('GET', '/api/report?weeks=4', { token });
    assert.equal(rep.body.weeks.length, 4);
    assert.equal(rep.body.weeks.reduce((s, w) => s + w.workouts, 0), 1);
  });
  test('sueño corto baja la disposición y borrar registros', async () => {
    const { token } = await S.register();
    const r = await S.call('POST', '/api/actions/log_sleep', { token, body: { hours: 5, date: '2026-12-20' } });
    await S.call('POST', '/api/actions/log_mood', { token, body: { energy: 2, date: '2026-12-20' } });
    const rd = await S.call('POST', '/api/actions/get_readiness', { token, body: { date: '2026-12-20' } });
    assert.ok(r.body.readiness.score < 70);
    assert.equal(rd.body.level, 'baja');
    const f = await S.call('POST', '/api/actions/log_food', { token, body: { items: [{ name: 'Error', kcal: 1, protein: 0, carbs: 0, fat: 0 }] } });
    const d = await S.call('POST', '/api/actions/delete_entry', { token, body: { collection: 'food', id: f.body.ids[0] } });
    assert.equal(d.body.ok, true);
  });
  test('alimentos: búsqueda, texto sin IA', async () => {
    const r = await S.call('GET', '/api/foods/search?q=chipa');
    assert.ok(r.body.results.some((f) => f.id === 'chipa_almidon'));
    const { token } = await S.register();
    const t = await S.call('POST', '/api/ai/food-text', { token, body: { text: '2 huevos, 150 g de arroz blanco y una banana' } });
    assert.equal(t.body.source, 'base');
    const names = t.body.items.map((i) => i.name);
    assert.ok(names.includes('Huevo entero cocido') && names.includes('Arroz blanco cocido') && names.includes('Banana'), names.join());
    const egg = t.body.items.find((i) => i.name.startsWith('Huevo'));
    assert.equal(egg.grams, 100);
    const rice = t.body.items.find((i) => i.name.startsWith('Arroz'));
    assert.equal(rice.grams, 150);
    assert.equal(rice.kcal, 195);
  });
});

describe('coach por reglas (sin clave de IA)', () => {
  test('registra agua y responde proteínas faltantes', async () => {
    const { token } = await S.register();
    const a = await S.call('POST', '/api/coach', { token, body: { message: 'Anahí, registrá 500 ml de agua y actualizá mi progreso' } });
    assert.equal(a.body.mode, 'reglas');
    assert.match(a.body.reply, /500 ml/);
    const b = await S.call('POST', '/api/coach', { token, body: { message: '¿Cuántas proteínas me faltan para hoy?' } });
    assert.match(b.body.reply, /proteína/);
    const c = await S.call('POST', '/api/coach', { token, body: { message: 'Hoy estoy cansada y dormí solamente 5 horas. Adaptá mi entrenamiento.' } });
    assert.match(c.body.reply, /5 h/);
    const d = await S.call('POST', '/api/coach', { token, body: { message: 'Hoy solamente tengo 30 minutos y dos mancuernas de 10 kg. Preparame una rutina.' } });
    assert.match(d.body.reply, /1\. /);
    const hist = await S.call('GET', '/api/records/coach_message', { token });
    assert.equal(hist.body.items.length, 8);
  });
});
