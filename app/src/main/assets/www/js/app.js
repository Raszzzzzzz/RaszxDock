const NB = window.Native || null;
const nb = (n, ...a) => { try { if (NB && typeof NB[n] === 'function') return NB[n](...a); } catch (e) { console.warn(e); } return null; };
const $ = (s, r = document) => r.querySelector(s), $$ = (s, r = document) => [...r.querySelectorAll(s)];
const esc = s => String(s).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
function toast(m, t = 2200) { const e = $('#toast'); e.textContent = m; e.classList.add('show'); clearTimeout(toast._); toast._ = setTimeout(() => e.classList.remove('show'), t); }
const J = (s, d) => { try { return JSON.parse(s); } catch (e) { return d; } };

let S = { overlay: false, notif: true, a11y: false, write: false, battery: false, running: false, prefs: { side: 'right', iconDp: 44, opacity: 90, autoHide: true, hideDelay: 4000, accent: '#5EEAD4', recMic: false } };
let TOOLS = [];
const TABS = [['home', '🏠', 'Beranda'], ['tools', '🧰', 'Alat'], ['dock', '🎛', 'Dock'], ['info', 'ℹ️', 'Info']];

function go(id) {
  $$('.view').forEach(v => v.classList.toggle('active', v.id === 'v-' + id));
  $$('.tab').forEach(t => t.classList.toggle('on', t.dataset.t === id));
}

/* ---------- beranda ---------- */
const PERMS = [
  ['overlay', 'Tampil di atas aplikasi lain', 'Wajib. Agar dock dan panel bisa melayang.', 'requestOverlay', 'req'],
  ['notif', 'Notifikasi', 'Disarankan. Menampilkan status dock dan menjaganya tetap hidup (Android 13+).', 'requestNotif', 'opt'],
  ['a11y', 'Layanan aksesibilitas', 'Opsional. Untuk Aksi cepat, Screenshot, dan Scan teks.', 'openA11y', 'opt'],
  ['write', 'Ubah setelan sistem', 'Opsional. Untuk alat Kecerahan.', 'requestWrite', 'opt'],
  ['battery', 'Tanpa batasan baterai', 'Disarankan. Agar dock tidak dimatikan sistem.', 'requestBattery', 'opt']
];
function refreshState() {
  const st = J(nb('getState'), null); if (st) S = Object.assign(S, st);
  $('#perms').innerHTML = PERMS.map(([k, t, d, fn, kind]) => `
    <div class="card perm"><div class="m"><b>${t}</b><small>${d}</small></div>
    ${S[k] ? '<span class="st ok">Aktif</span>' : `<button class="btn sm ${kind === 'req' ? 'primary' : ''}" data-fn="${fn}">Atur</button>`}</div>`).join('');
  $$('#perms [data-fn]').forEach(b => b.onclick = () => nb(b.dataset.fn));
  const on = S.running, warn = !S.overlay;
  $('#pill').className = 'pill ' + (warn ? 'warn' : on ? 'on' : '');
  $('#pill span').textContent = warn ? 'Butuh izin' : on ? 'Aktif' : 'Mati';
  $('#ring').classList.toggle('on', on);
  $('#hTitle').textContent = on ? 'Dock aktif' : 'Dock mati';
  $('#hSub').textContent = on ? 'Dock tampil di tepi layar. Ketuk tab kecil untuk membukanya.' : 'Nyalakan untuk menampilkan dock di tepi layar.';
  const b = $('#btnToggle'); b.textContent = on ? 'Matikan dock' : 'Nyalakan dock'; b.className = 'btn big ' + (on ? 'stop' : 'primary');
}
window.refreshState = refreshState;
function toggleDock() {
  if (S.running) { nb('stopDock'); S.running = false; refreshState(); setTimeout(refreshState, 500); return; }
  const r = nb('startDock');
  if (typeof r === 'string' && r.startsWith('error')) { toast(r.replace(/^error:\s*/, ''), 3200); nb('requestOverlay'); return; }
  S.running = true; refreshState(); setTimeout(refreshState, 700);
}

/* ---------- alat ---------- */
function loadTools() { TOOLS = J(nb('getTools'), []); }
function renderTools() {
  const cats = [...new Set(TOOLS.map(t => t.cat))];
  $('#toolList').innerHTML = cats.map(c => `<div class="card"><div class="cat">${esc(c)}</div>` + TOOLS.filter(t => t.cat === c).map(t => `
    <div class="tool" data-id="${t.id}"><div class="e">${t.emoji}</div>
    <div class="m"><b>${esc(t.name)}${t.needA11y ? ' <span class="st opt">aksesibilitas</span>' : ''}</b><small>${esc(t.desc)}</small></div>
    <button class="btn sm" data-open>Buka</button>
    <label class="sw2"><input type="checkbox" ${t.pinned ? 'checked' : ''}><span></span></label></div>`).join('') + '</div>').join('');
  $$('#toolList .tool').forEach(r => {
    const id = r.dataset.id;
    $('[data-open]', r).onclick = () => { if (!S.overlay) { toast('Beri izin overlay dulu'); nb('requestOverlay'); return; } nb('openTool', id); };
    $('input', r).onchange = e => { pin(id, e.target.checked); };
  });
}
function pinnedIds() { return TOOLS.filter(t => t.pinned).map(t => t.id); }
let order = [];
function pin(id, on) {
  order = order.filter(x => x !== id); if (on) order.push(id);
  TOOLS.forEach(t => t.pinned = order.includes(t.id));
  nb('setPinned', JSON.stringify(order)); renderOrder();
}
function renderOrder() {
  $('#order').innerHTML = order.length ? order.map((id, i) => { const t = TOOLS.find(x => x.id === id); if (!t) return ''; return `
    <div class="ord" data-i="${i}"><div class="e" style="font-size:20px">${t.emoji}</div><div class="m">${esc(t.name)}</div>
    <button data-d="-1">↑</button><button data-d="1">↓</button></div>`; }).join('') : '<small style="color:var(--muted)">Belum ada alat yang disematkan.</small>';
  $$('#order .ord').forEach(r => $$('button', r).forEach(b => b.onclick = () => {
    const i = +r.dataset.i, j = i + +b.dataset.d; if (j < 0 || j >= order.length) return;
    [order[i], order[j]] = [order[j], order[i]]; nb('setPinned', JSON.stringify(order)); renderOrder();
  }));
}

/* ---------- dock ---------- */
function setPref(k, v) { S.prefs[k] = v; nb('setPref', k, String(v)); }
function slider(host, key, label, min, max, step, fmt, toUI = v => v, fromUI = v => v) {
  const w = document.createElement('div'); w.className = 'slider';
  w.innerHTML = `<div class="l"><span>${label}</span><b></b></div><input type="range" min="${min}" max="${max}" step="${step}">`;
  host.appendChild(w); const i = $('input', w), o = $('b', w);
  const paint = () => { o.textContent = fmt(+i.value); i.style.setProperty('--p', ((i.value - min) / (max - min) * 100) + '%'); };
  i.value = toUI(S.prefs[key]); paint();
  i.oninput = () => { paint(); }; i.onchange = () => setPref(key, fromUI(+i.value));
}
function buildDock() {
  const p = S.prefs;
  $$('#sideSeg button').forEach(b => { b.classList.toggle('on', b.dataset.v === p.side); b.onclick = () => { setPref('side', b.dataset.v); $$('#sideSeg button').forEach(x => x.classList.toggle('on', x === b)); }; });
  slider($('#sl'), 'iconDp', 'Ukuran ikon', 32, 64, 2, v => v + ' dp');
  slider($('#sl'), 'opacity', 'Transparansi dock', 30, 100, 5, v => v + '%');
  const colors = ['#5EEAD4', '#8B5CF6', '#F472B6', '#FB923C', '#FACC15', '#4ADE80', '#60A5FA', '#FFFFFF'];
  $('#swatches').innerHTML = colors.map(c => `<button data-c="${c}" style="background:${c}" class="${c.toLowerCase() === (p.accent || '').toLowerCase() ? 'on' : ''}"></button>`).join('');
  $$('#swatches button').forEach(b => b.onclick = () => { setPref('accent', b.dataset.c); $$('#swatches button').forEach(x => x.classList.toggle('on', x === b)); });
  $('#autoHide').checked = p.autoHide; $('#autoHide').onchange = e => setPref('autoHide', e.target.checked);
  slider($('#slHide'), 'hideDelay', 'Mengecil setelah', 2, 15, 0.5, v => v.toFixed(1) + ' dtk', v => v / 1000, v => Math.round(v * 1000));
  $('#recMic').checked = p.recMic; $('#recMic').onchange = e => setPref('recMic', e.target.checked);
}

function boot() {
  const info = J(nb('info'), { version: '1.0', author: 'RASZXCODING' });
  $('#ver').textContent = 'v' + info.version + ' · by ' + info.author;
  $('#about').textContent = 'Dock melayang berisi banyak alat: produktivitas, kontrol HP, jendela web & video, AI & scan, dan game. Dibuat oleh ' + info.author + '.';
  $('#tabs').innerHTML = TABS.map(([id, ic, lb]) => `<button class="tab" data-t="${id}"><span class="i">${ic}</span>${lb}</button>`).join('');
  $$('.tab').forEach(t => t.onclick = () => go(t.dataset.t));
  loadTools(); order = J(nb('getPinned'), pinnedIds());
  refreshState(); renderTools(); renderOrder(); buildDock();
  $('#btnToggle').onclick = toggleDock;
  go('home');
  setInterval(() => { if (!document.hidden) refreshState(); }, 3000);
}
document.addEventListener('DOMContentLoaded', boot);
