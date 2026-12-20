import { api, records, todayStr, addDays } from '../api.js';
import { esc, toast, ICON, $ } from '../ui.js';
import { resizeImage } from './nutrition.js';

const SUGGEST = ['¿Cuántas proteínas me faltan hoy?', 'Hoy tengo 30 minutos y dos mancuernas de 10 kg. Preparame una rutina.', 'Registrá 500 ml de agua', 'Compará mi evolución de las últimas cuatro semanas y recomendame ajustes.', 'Preparame un menú semanal económico con alimentos disponibles en Paraguay.'];
const TOOL_NAMES = { log_water: '💧 agua registrada', log_food: '🍽️ comida registrada', log_sleep: '😴 sueño registrado', log_mood: '🙂 ánimo registrado', log_body: '⚖️ peso registrado', save_routine: '🏋️ rutina guardada', generate_plan: '📅 plan creado', log_workout: '✅ entreno registrado', remember: '📝 lo recordaré', schedule_workout: '🗓️ agendado', update_profile: '👤 perfil actualizado', delete_entry: '🗑️ registro borrado' };

export async function render(v) {
  const [hist, status] = await Promise.all([records.list('coach_message', { from: addDays(todayStr(), -30) }), api('/api/ai/status')]);
  let image = null;
  v.innerHTML = `<div class="topbar"><div><h1>Anahí Coach</h1><div class="sub">${status.enabled ? `IA conectada · ${esc(status.model)}` : 'Modo básico (reglas). Configurá AI_API_KEY en el servidor para conversación libre y fotos.'}</div></div></div>
    <div class="card chat"><div class="msgs" id="msgs" aria-live="polite"></div>
      <div class="suggest">${SUGGEST.map((s) => `<button class="chip" data-s="${esc(s)}">${esc(s)}</button>`).join('')}</div>
      <div id="prev" class="small muted"></div>
      <form class="composer" id="cf"><label class="btn soft" title="Adjuntar foto" style="padding:10px 12px">${ICON.camera}<input type="file" accept="image/*" id="img" hidden></label>
        <textarea id="txt" rows="1" placeholder="Escribile a Anahí…" aria-label="Mensaje"></textarea><button class="btn" aria-label="Enviar">${ICON.send}</button></form>
      <p class="small muted" style="margin:6px 0 0">Anahí no reemplaza a profesionales de la salud. Las estimaciones nutricionales son aproximadas.</p></div>`;
  const msgs = $('#msgs', v);
  const add = (m) => {
    const el = document.createElement('div');
    el.className = `msg ${m.role}`;
    el.innerHTML = esc(m.text) + (m.hasImage ? ' 📷' : '') + (m.actions?.length ? `<div class="acts">${m.actions.filter((a) => TOOL_NAMES[a.tool]).map((a) => `<span class="badge ok">${TOOL_NAMES[a.tool]}</span>`).join('')}</div>` : '');
    msgs.append(el); msgs.scrollTop = msgs.scrollHeight;
    return el;
  };
  if (!hist.length) add({ role: 'assistant', text: '¡Hola! Soy Anahí 🌸 Puedo armarte rutinas, registrar comidas y agua, analizar tu progreso y adaptar el entrenamiento a cómo te sentís. ¿En qué te ayudo hoy?' });
  hist.sort((a, b) => (a.at || 0) - (b.at || 0)).forEach(add);
  const send = async (text) => {
    if (!text.trim() && !image) return;
    add({ role: 'user', text, hasImage: !!image });
    $('#txt', v).value = ''; $('#prev', v).textContent = '';
    const typing = add({ role: 'assistant', text: '…' });
    try {
      const r = await api('/api/coach', { method: 'POST', body: { message: text, image } });
      typing.remove(); add({ role: 'assistant', text: r.reply, actions: r.actions });
    } catch (e) { typing.remove(); toast('⚠️ ' + e.message, 5000); }
    image = null;
  };
  $('#cf', v).onsubmit = (e) => { e.preventDefault(); send($('#txt', v).value); };
  $('#txt', v).onkeydown = (e) => { if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); send(e.target.value); } };
  v.querySelectorAll('[data-s]').forEach((b) => (b.onclick = () => send(b.dataset.s)));
  $('#img', v).onchange = async (e) => { if (e.target.files[0]) { image = await resizeImage(e.target.files[0]); $('#prev', v).textContent = '📷 Foto adjunta: escribí qué querés que haga (p. ej. "registrá los nutrientes").'; } };
}
