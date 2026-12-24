'use strict';
// Light / dark / follow-Windows. The choice lives in localStorage so every window of the app picks it up.
(function () {
  const mq = matchMedia('(prefers-color-scheme: dark)');
  const read = () => { try { return localStorage.getItem('vg-theme') || 'system'; } catch { return 'system'; } };
  const apply = () => {
    const t = read();
    document.documentElement.dataset.theme = t === 'system' ? (mq.matches ? 'dark' : 'light') : t;
  };
  window.setTheme = (t) => { try { localStorage.setItem('vg-theme', t || 'system'); } catch { /* ignore */ } apply(); };
  mq.addEventListener('change', apply);
  addEventListener('storage', apply);
  apply();
})();

// Dialog windows: size the window to its content (grows and shrinks, e.g. after "Hide details").
window.fitWindow = function () {
  const pad = document.querySelector('.pad');
  if (!pad || !window.api || !api.resizeWindow) return;
  requestAnimationFrame(() => {
    const prev = pad.style.flex;
    pad.style.flex = 'none';
    const h = Math.ceil(pad.getBoundingClientRect().height) + 4;   // a little spare: scaled screens round down
    pad.style.flex = prev;
    api.resizeWindow(h);
  });
};
window.addEventListener('load', () => {
  window.fitWindow();
  setTimeout(window.fitWindow, 250);
  // refit whenever the text wraps differently (long paths, fonts arriving late, hidden details)
  let ft;
  const refit = () => { clearTimeout(ft); ft = setTimeout(window.fitWindow, 40); };
  if (window.ResizeObserver) { const ro = new ResizeObserver(refit); document.querySelectorAll('.pad > *').forEach((el) => ro.observe(el)); }
  if (document.fonts && document.fonts.ready) document.fonts.ready.then(refit);
});
