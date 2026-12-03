const N = window.Native || null;
const nb = (n, ...a) => { try { if (N && typeof N[n] === 'function') return N[n](...a); } catch (e) { console.warn(e); } return null; };
const $ = (s, r = document) => r.querySelector(s), $$ = (s, r = document) => [...r.querySelectorAll(s)];
const esc = s => String(s).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const J = (s, d) => { try { const v = JSON.parse(s); return v === null ? d : v; } catch (e) { return d; } };
const store = { get(k, d) { try { const v = localStorage.getItem('rd_' + k); return v === null ? d : JSON.parse(v); } catch (e) { return d; } }, set(k, v) { try { localStorage.setItem('rd_' + k, JSON.stringify(v)); } catch (e) {} } };
const toast = m => nb('toast', m);
const vib = (ms = 20) => nb('vibrate', ms);
const copy = t => { nb('copy', t); };
const uid = () => Date.now().toString(36) + Math.random().toString(36).slice(2, 6);
function range(el) { const f = () => el.style.setProperty('--p', ((el.value - el.min) / (el.max - el.min) * 100) + '%'); el.addEventListener('input', f); f(); return f; }
const fmt2 = n => String(n).padStart(2, '0');
