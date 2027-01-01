/* Profile menu (1-Jan-2027, Naimuddin: "combine all of the functions into the profile icon"). One file for every page with the standard header.
   It moves the buttons that are already in the header into a menu under the round initials, with their ids and clicks untouched:
   a button the page hides stays hidden here too. */
(function () {
  var head = document.querySelector('.site-header'), right = head && head.querySelector('.header-right'), pill = right && right.querySelector('.header-user, .hdr-user'); if (!pill || head.querySelector('.tpm')) return;
  var q = function (s) { return right.querySelector(s); }, av = pill.querySelector('.user-avatar, .hdr-user-avatar'), theme = q('.theme-toggle, .header-theme-toggle, .hdr-theme-toggle'), out = q('.header-logout-btn, .hdr-logout-btn'), live = q('.sys-status');
  var P = 'html .site-header .tpm ', st = document.createElement('style');
  st.textContent = /* the second value is for pages without the --tmh colours */ 'html .site-header .tpm{--p-bg:var(--tmh-bg,#1C1C1A);--p-border2:var(--tmh-border2,#36362F);--p-border:var(--tmh-border,#2C2C28);--p-hover:var(--tmh-hover,#2A2A27);--p-muted:var(--tmh-muted,#7A7A72);--p-red:var(--tmh-red,#F0664A);--p-accent-border:var(--tmh-accent-border,#F7A600);--p-accent:var(--tmh-accent,#F7A600);position:relative;flex:none}html[data-theme=light] .site-header .tpm{--p-bg:var(--tmh-bg,#FFFFFF);--p-border2:var(--tmh-border2,#D6D6CF);--p-border:var(--tmh-border,#E4E4DE);--p-hover:var(--tmh-hover,#ECECE6);--p-muted:var(--tmh-muted,#8A8A83);--p-red:var(--tmh-red,#D93A1B);--p-accent-border:var(--tmh-accent-border,#F7A600);--p-accent:var(--tmh-accent,#8A5F00);}html .site-header .tpm[hidden]{display:none!important}' +
    P + '.tpm-b{width:42px;height:42px;padding:0;border:2px solid transparent;border-radius:50%;background:none;cursor:pointer;display:grid;place-items:center;position:relative}' + P + '.tpm-b:hover,' + P + '.tpm-b[aria-expanded=true]{border-color:var(--p-accent-border)}' + P + '.tpm-b:focus-visible{outline:2px solid var(--p-accent);outline-offset:2px}' +
    P + '.tpm-b .tpm-a{width:36px;height:36px;border-radius:50%;background:#F5A800;color:#111;font:800 13px Manrope,system-ui,sans-serif;display:grid;place-items:center}' +
    P + '.tpm-b.bad::after{content:"";position:absolute;right:0;top:0;width:11px;height:11px;border-radius:50%;background:var(--p-red);border:2px solid var(--p-bg)}' +
    P + '.tpm-m{position:absolute;right:0;top:calc(100% + 8px);width:min(290px,calc(100vw - 24px));padding:8px;background:var(--p-bg);border:1px solid var(--p-border2);border-radius:14px;box-shadow:0 12px 32px rgba(0,0,0,.18);z-index:200}' + P + '.tpm-m[hidden]{display:none!important}' +
    P + '.header-user,' + P + '.hdr-user{width:100%;padding:8px 10px 12px!important;border:0!important;border-bottom:1px solid var(--p-border)!important;border-radius:0!important;background:none!important;margin:0 0 6px!important}' + P + '.tpm-m .user-name,' + P + '.tpm-m .hdr-user-name{display:block!important;flex:1;font-size:15px!important;font-weight:700;color:inherit!important;overflow:hidden;text-overflow:ellipsis}' +
    P + '.tpm-r,' + P + '.tpm-m .sys-status{display:flex!important;align-items:center!important;justify-content:flex-start!important;gap:12px!important;width:100%!important;height:auto!important;min-height:44px!important;padding:0 10px!important;border:0!important;border-radius:10px!important;background:none!important;color:inherit!important;font:600 14.5px Manrope,system-ui,sans-serif!important;text-decoration:none!important;cursor:pointer;text-align:left;box-shadow:none!important}' +
    P + '.tpm-r[hidden]{display:none!important}' + P + '.tpm-r:hover{background:var(--p-hover)!important}' + P + '.tpm-r svg{width:19px!important;height:19px!important;flex:none}' + P + '.tpm-r>*{pointer-events:none}' + P + '.admin-btn-label{display:inline!important}' +
    P + '.tpm-m .sys-status{cursor:default;color:var(--p-muted)!important;font-size:13px!important;min-height:36px!important;white-space:normal!important;overflow-wrap:anywhere}' + P + '.tpm-m .sys-status>:first-child{flex:none}' + P + '.tpm-m #huser{gap:9px!important}' + P + '.tpm-m .sys-status span:last-child{display:inline!important}' + P + '.tpm-m .status-dot{margin:0 5px}' +
    P + '.tpm-out{color:var(--p-red)!important;border-top:1px solid var(--p-border)!important;border-radius:0 0 10px 10px!important;margin-top:6px!important}';
  // Phone: logo, page name and the round icon on one line (not where the page has more buttons of its own)
  if (!right.querySelector('.tmh-action, .hamburger-btn')) st.textContent += '@media(max-width:640px){html .site-header{flex-wrap:nowrap!important}html .site-header .header-logo{flex:1 1 auto!important;min-width:0}html .site-header .header-right{margin-left:0!important}}';
  document.head.appendChild(st);
  var box = document.createElement('div'); box.className = 'tpm';
  box.innerHTML = '<button type="button" class="tpm-b" aria-haspopup="true" aria-expanded="false" aria-label="My profile and settings"><span class="tpm-a"></span></button><div class="tpm-m" hidden></div>';
  var btn = box.firstChild, menu = box.lastChild, ini = btn.firstChild;
  right.appendChild(box); menu.appendChild(pill);
  var row = function (el, label, cls) { if (!el) return; el.classList.add('tpm-r'); if (cls) el.classList.add(cls); if (label) { var s = document.createElement('span'); s.className = 'tpm-t'; s.textContent = label; el.appendChild(s); } menu.appendChild(el); return el; };
  row(theme, 'Dark mode'); right.querySelectorAll('.header-admin-btn').forEach(function (b) { row(b); }); if (live) menu.appendChild(live); row(out, 'Log out', 'tpm-out');
  var open = function (on) { menu.hidden = !on; btn.setAttribute('aria-expanded', String(on)); };
  var draw = function () {
    ini.textContent = av.textContent; box.hidden = pill.hidden || getComputedStyle(pill).visibility === 'hidden'; if (box.hidden) open(false);
    if (theme) theme.querySelector('.tpm-t').textContent = document.documentElement.getAttribute('data-theme') === 'light' ? 'Dark mode' : 'Light mode';
    btn.classList.toggle('bad', !!(live && live.querySelector('.is-error')));
  };
  btn.addEventListener('click', function () { open(menu.hidden); });
  document.addEventListener('click', function (e) { if (!box.contains(e.target)) open(false); });
  document.addEventListener('keydown', function (e) { if (e.key === 'Escape' && !menu.hidden) { open(false); btn.focus(); } });
  var o = new MutationObserver(draw); o.observe(pill, { attributes: true, childList: true, characterData: true, subtree: true }); o.observe(document.documentElement, { attributes: true, attributeFilter: ['data-theme'] }); if (live) o.observe(live, { attributes: true, subtree: true });
  draw();
})();
