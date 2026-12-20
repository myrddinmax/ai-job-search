// Plataforma web de Anahí — shell, enrutador y autenticación.
import { api, auth } from './api.js';
import { esc, $, ICON, toast } from './ui.js';

const ROUTES = {
  '/': ['home', 'Inicio', ICON.home],
  '/entrenamiento': ['training', 'Entrenamiento', ICON.train],
  '/ejercicios': ['exercises', 'Ejercicios', ICON.lib],
  '/nutricion': ['nutrition', 'Nutrición', ICON.food],
  '/progreso': ['progress', 'Progreso', ICON.chart],
  '/coach': ['coach', 'Anahí Coach', ICON.coach],
  '/ajustes': ['settings', 'Ajustes', ICON.gear],
};
const SHORT = { 'Entrenamiento': 'Entrenar', 'Anahí Coach': 'Coach' };
export const state = { me: null };

export function navigate(path) { history.pushState({}, '', path); route(); }
window.addEventListener('popstate', () => route());
document.addEventListener('click', (e) => {
  const a = e.target.closest('a[data-link]');
  if (a && !e.metaKey && !e.ctrlKey) { e.preventDefault(); navigate(a.getAttribute('href')); }
});

export function setTheme(t) {
  localStorage.setItem('anahi.theme', t);
  const d = t === 'dark' || (t === 'auto' && matchMedia('(prefers-color-scheme: dark)').matches);
  document.documentElement.dataset.theme = d ? 'dark' : 'light';
}

function shell() {
  $('#app').innerHTML = `<div class="shell">
    <aside class="side"><a class="brand" href="/" data-link><img src="/img/logo.svg" alt=""><div><b>Anahí</b><span>Fuerza que florece</span></div></a>
      <nav class="nav" aria-label="Principal">${Object.entries(ROUTES).map(([p, [, n, i]]) => `<a href="${p}" data-link data-p="${p}" aria-label="${n}">${i}<span class="lbl-l">${n}</span><span class="lbl-s" aria-hidden="true">${SHORT[n] || n}</span></a>`).join('')}</nav>
      <div class="foot"><button class="btn ghost sm" id="themeBtn">${ICON.moon} Tema</button></div></aside>
    <main id="view" tabindex="-1"></main></div>`;
  $('#themeBtn').onclick = () => setTheme(document.documentElement.dataset.theme === 'dark' ? 'light' : 'dark');
}

async function route() {
  if (!auth.token) return renderAuth();
  if (!state.me) {
    try { state.me = await api('/api/me'); } catch { return renderAuth(); }
    shell();
  }
  const path = location.pathname.replace(/\/$/, '') || '/';
  const [mod, title] = ROUTES[path] || ROUTES['/'];
  document.title = `${title} — Anahí`;
  document.querySelectorAll('.nav a').forEach((a) => a.classList.toggle('active', a.dataset.p === (ROUTES[path] ? path : '/')));
  const view = $('#view');
  view.innerHTML = '<div class="empty">Cargando…</div>';
  try {
    const m = await import(`./views/${mod}.js`);
    view.innerHTML = '';
    view.classList.remove('fade'); void view.offsetWidth; view.classList.add('fade');
    await m.render(view);
  } catch (e) {
    console.error(e);
    view.innerHTML = `<div class="card"><h2>Algo salió mal</h2><p class="muted">${esc(e.message)}</p></div>`;
  }
}

function renderAuth(mode = 'login') {
  $('#app').innerHTML = `<div class="auth"><div class="card fade">
    <div class="hero"><img src="/img/logo.svg" alt=""><h1>Anahí</h1><p class="muted">Fuerza que florece</p></div>
    <form id="af" class="stack">
      ${mode === 'register' ? '<label class="f">Tu nombre<input name="name" required autocomplete="name"></label>' : ''}
      <label class="f">Correo<input name="email" type="email" required autocomplete="username"></label>
      <label class="f">Contraseña<input name="password" type="password" required minlength="8" autocomplete="${mode === 'register' ? 'new-password' : 'current-password'}"></label>
      <button class="btn" style="width:100%;justify-content:center">${mode === 'register' ? 'Crear cuenta' : 'Entrar'}</button>
      <p class="center small">${mode === 'register' ? '¿Ya tenés cuenta? <a href="#" id="sw">Entrá</a>' : '¿Primera vez? <a href="#" id="sw">Creá tu cuenta</a>'}</p>
      <p class="center small muted"><a href="/privacidad">Privacidad</a></p>
    </form></div></div>`;
  $('#sw').onclick = (e) => { e.preventDefault(); renderAuth(mode === 'login' ? 'register' : 'login'); };
  $('#af').onsubmit = async (e) => {
    e.preventDefault();
    const body = Object.fromEntries(new FormData(e.target));
    try {
      const r = await api(`/api/auth/${mode}`, { method: 'POST', body: { ...body, device: 'web' } });
      auth.token = r.token;
      if (mode === 'register' && body.name) await api('/api/actions/update_profile', { method: 'POST', body: { name: body.name } });
      state.me = null;
      history.replaceState({}, '', mode === 'register' ? '/ajustes' : '/');
      route();
    } catch (err) { toast('⚠️ ' + err.message, 4000); }
  };
}

route();
