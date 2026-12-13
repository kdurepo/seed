/* S buddies: the cute companion characters and line icons used by the watch, phone and PC screens.
   Everything is drawn as SVG here, so the UI has no emoji or text glyphs standing in for pictures. */
(function () {
  const PAL = {
    jarvis: { body: '#8fe3d6', shade: '#5cc4b4', cheek: '#ffb3c1', ink: '#0d2b28' },
    pc:     { body: '#c6b6ff', shade: '#9d88f0', cheek: '#ffb3d0', ink: '#1d1640' },
    phone:  { body: '#ffd08a', shade: '#f2ad55', cheek: '#ff9f9f', ink: '#3a2408' },
    watch:  { body: '#9fd8ff', shade: '#6fb6ea', cheek: '#ffb3c1', ink: '#0c2638' },
    node:   { body: '#b9c8cf', shade: '#8ea2ab', cheek: '#f4b4c0', ink: '#1a262c' }
  };
  const MOUTH = {
    idle:   'M43 66 Q50 71 57 66',
    happy:  'M41 64 Q50 75 59 64 Q50 69 41 64Z',
    talk:   'M44 65 Q50 72 56 65 Q50 68 44 65Z',
    think:  'M47 67 a3 2.4 0 1 0 6 0 a3 2.4 0 1 0 -6 0',
    listen: 'M45 66 Q50 69 55 66',
    sad:    'M43 69 Q50 64 57 69',
    sleep:  'M45 67 L55 67'
  };
  function hat(kind, p) {
    switch (kind) {
      case 'jarvis': return `<line x1="50" y1="19" x2="50" y2="9" stroke="${p.shade}" stroke-width="2.4" stroke-linecap="round"/><path class="spark" d="M50 1 L52.4 6.6 L58 9 L52.4 11.4 L50 17 L47.6 11.4 L42 9 L47.6 6.6Z" fill="#fff3a8"/>`;
      case 'pc': return `<path d="M22 46 Q22 26 50 24 Q78 26 78 46" fill="none" stroke="${p.ink}" stroke-width="3" stroke-linecap="round" opacity=".75"/><rect x="15" y="44" width="9" height="15" rx="4" fill="${p.ink}" opacity=".8"/><rect x="76" y="44" width="9" height="15" rx="4" fill="${p.ink}" opacity=".8"/>`;
      case 'phone': return `<path d="M50 20 Q49 12 43 8 Q51 6 54 13 Q58 7 65 9 Q59 13 51 20Z" fill="#8fdc8c"/>`;
      case 'watch': return `<circle cx="27" cy="25" r="7" fill="${p.shade}"/><circle cx="73" cy="25" r="7" fill="${p.shade}"/>`;
    }
    return '';
  }
  /** buddy(kind, mood, opts) -> SVG markup. mood: idle | happy | talk | think | listen | sad | sleep */
  function buddy(kind, mood, opts) {
    opts = opts || {};
    const p = PAL[kind] || PAL.node, m = MOUTH[mood] ? mood : 'idle';
    const closed = m === 'sleep' || m === 'happy';
    const eyes = closed
      ? `<path d="M33 53 Q38 ${m === 'happy' ? 47 : 56} 43 53" fill="none" stroke="${p.ink}" stroke-width="3" stroke-linecap="round"/><path d="M57 53 Q62 ${m === 'happy' ? 47 : 56} 67 53" fill="none" stroke="${p.ink}" stroke-width="3" stroke-linecap="round"/>`
      : `<g class="eyes"><ellipse cx="38" cy="${m === 'think' ? 50 : 53}" rx="5.6" ry="${m === 'listen' ? 8.6 : 7.4}" fill="${p.ink}"/><ellipse cx="62" cy="${m === 'think' ? 50 : 53}" rx="5.6" ry="${m === 'listen' ? 8.6 : 7.4}" fill="${p.ink}"/><circle cx="40" cy="${m === 'think' ? 47 : 50}" r="2.1" fill="#fff"/><circle cx="64" cy="${m === 'think' ? 47 : 50}" r="2.1" fill="#fff"/></g>`;
    const extra = m === 'think' ? `<g class="dots"><circle cx="80" cy="20" r="3.4"/><circle cx="89" cy="12" r="2.6"/><circle cx="95" cy="5" r="1.9"/></g>`
      : m === 'listen' ? `<g class="waves" fill="none" stroke="${p.shade}" stroke-width="2.4" stroke-linecap="round"><path d="M9 46 Q4 56 9 66"/><path d="M91 46 Q96 56 91 66"/></g>`
      : m === 'sleep' ? `<text x="76" y="22" font-size="12" font-weight="800" fill="${p.shade}" font-family="system-ui">z</text>` : '';
    const cls = `buddy b-${kind} m-${m}${opts.cls ? ' ' + opts.cls : ''}`;
    return `<svg class="${cls}" viewBox="0 0 100 100" ${opts.size ? `width="${opts.size}" height="${opts.size}"` : ''} aria-hidden="true">
<ellipse class="shadow" cx="50" cy="94" rx="26" ry="4" fill="#000" opacity=".25"/>
<g class="bod">${hat(kind, p)}<rect x="14" y="20" width="72" height="70" rx="33" fill="${p.body}"/><path d="M20 70 Q50 98 80 70 Q80 88 50 90 Q20 88 20 70Z" fill="${p.shade}" opacity=".45"/><ellipse cx="34" cy="32" rx="9" ry="5" fill="#fff" opacity=".45"/>
${eyes}<ellipse cx="28" cy="64" rx="6" ry="3.6" fill="${p.cheek}" opacity=".75"/><ellipse cx="72" cy="64" rx="6" ry="3.6" fill="${p.cheek}" opacity=".75"/>
<path class="mouth" d="${MOUTH[m]}" fill="${m === 'happy' || m === 'talk' ? p.ink : 'none'}" stroke="${p.ink}" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"/></g>${extra}</svg>`;
  }

  /* Line icons, 24×24, stroke = currentColor. */
  const P = {
    mic: '<rect x="9" y="3" width="6" height="11" rx="3"/><path d="M5 11a7 7 0 0 0 14 0M12 18v3"/>',
    send: '<path d="M12 19V5M6 11l6-6 6 6"/>',
    stop: '<rect x="6" y="6" width="12" height="12" rx="2.5"/>',
    gear: '<circle cx="12" cy="12" r="3.2"/><path d="M12 2.5v3M12 18.5v3M2.5 12h3M18.5 12h3M5.3 5.3l2.1 2.1M16.6 16.6l2.1 2.1M5.3 18.7l2.1-2.1M16.6 7.4l2.1-2.1"/>',
    menu: '<path d="M4 7h16M4 12h16M4 17h16"/>',
    board: '<rect x="3.5" y="4" width="17" height="16" rx="3"/><path d="M9 4v16M15 4v16"/>',
    plug: '<path d="M9 3v5M15 3v5M6 8h12v3a6 6 0 0 1-12 0zM12 17v4"/>',
    link: '<path d="M10 14a4 4 0 0 0 5.6 0l3-3a4 4 0 0 0-5.6-5.6l-1 1M14 10a4 4 0 0 0-5.6 0l-3 3a4 4 0 0 0 5.6 5.6l1-1"/>',
    check: '<path d="M5 12.5l4.5 4.5L19 7.5"/>',
    x: '<path d="M6 6l12 12M18 6L6 18"/>',
    alert: '<path d="M12 4l9 16H3z"/><path d="M12 10v4M12 17v.5"/>',
    tool: '<path d="M14.5 6.5a4 4 0 0 0-5 5L4 17l3 3 5.5-5.5a4 4 0 0 0 5-5l-2.5 2.5-2.5-.5-.5-2.5z"/>',
    chevron: '<path d="M9 6l6 6-6 6"/>',
    back: '<path d="M15 6l-6 6 6 6"/>',
    battery: '<rect x="3" y="7" width="16" height="10" rx="2.5"/><path d="M21 10.5v3M6.5 10.5v3M9.5 10.5v3"/>',
    flashlight: '<path d="M8 3h8l-1.5 6h-5zM9.5 9h5v11a1 1 0 0 1-1 1h-3a1 1 0 0 1-1-1z"/><path d="M12 13v2"/>',
    ring: '<path d="M6 16V11a6 6 0 0 1 12 0v5l2 2H4zM10 21h4"/>',
    bell: '<path d="M6 16V11a6 6 0 0 1 12 0v5l2 2H4zM10 21h4"/>',
    music: '<path d="M9 18V6l11-2v12"/><circle cx="6.5" cy="18" r="2.5"/><circle cx="17.5" cy="16" r="2.5"/>',
    volume: '<path d="M4 10v4h4l5 4V6L8 10zM16.5 9a4 4 0 0 1 0 6M19 6.5a7.5 7.5 0 0 1 0 11"/>',
    alarm: '<circle cx="12" cy="13" r="7"/><path d="M12 9.5V13l2.5 2M4 5l3-2.5M20 5l-3-2.5"/>',
    timer: '<circle cx="12" cy="13.5" r="7"/><path d="M12 13.5V10M10 3h4"/>',
    call: '<path d="M5 4h4l2 5-2.5 1.5a11 11 0 0 0 5 5L15 13l5 2v4a1 1 0 0 1-1 1A16 16 0 0 1 4 5a1 1 0 0 1 1-1z"/>',
    monitor: '<rect x="3" y="4" width="18" height="12" rx="2"/><path d="M8 20h8M12 16v4"/>',
    branch: '<circle cx="6" cy="5" r="2"/><circle cx="6" cy="19" r="2"/><circle cx="18" cy="8" r="2"/><path d="M6 7v10M18 10c0 4-6 3-12 7"/>',
    lock: '<rect x="5" y="10.5" width="14" height="10" rx="2.5"/><path d="M8 10.5V8a4 4 0 0 1 8 0v2.5"/>',
    folder: '<path d="M3.5 7a2 2 0 0 1 2-2H10l2 2.5h6.5a2 2 0 0 1 2 2V17a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2z"/>',
    sparkle: '<path d="M12 3l2 5.5L19.5 10 14 12l-2 5.5L10 12 4.5 10 10 8.5z"/>',
    keyboard: '<rect x="3" y="6" width="18" height="12" rx="2.5"/><path d="M7 10h.5M10.5 10h.5M14 10h.5M17 10h.5M8 14h8"/>',
    play: '<path d="M8 5.5v13l10-6.5z"/>',
    dot: '<circle cx="12" cy="12" r="3"/>'
  };
  const ALIAS = { find_phone: 'ring', set_alarm: 'alarm', set_timer: 'timer', media: 'music', dial: 'call', open_url: 'link', notify: 'bell', system_info: 'monitor', git_status: 'branch', lock_screen: 'lock', list_dir: 'folder' };
  function icon(name, size) {
    const d = P[name] || P[ALIAS[name]] || P.tool;
    const s = size || 18;
    return `<svg class="ic" width="${s}" height="${s}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${d}</svg>`;
  }
  const CSS = `
.buddy{overflow:visible;display:block}
.buddy .bod{transform-origin:50% 92%;animation:b-bob 3.2s ease-in-out infinite}
.buddy .eyes{transform-origin:50% 53%;animation:b-blink 4.6s infinite}
.buddy.m-talk .mouth{transform-origin:50% 66%;animation:b-talk .32s ease-in-out infinite alternate}
.buddy.m-happy .bod{animation:b-hop .9s ease-in-out infinite}
.buddy.m-think .dots circle{fill:currentColor;opacity:.3;animation:b-dot 1.2s infinite}
.buddy.m-think .dots circle:nth-child(2){animation-delay:.2s}.buddy.m-think .dots circle:nth-child(3){animation-delay:.4s}
.buddy.m-listen .waves{animation:b-wave 1s ease-in-out infinite}
.buddy.m-sleep .bod{animation:b-bob 5s ease-in-out infinite;filter:saturate(.45)}
.buddy.m-sad .bod{filter:saturate(.7)}
.buddy .spark{transform-origin:50px 9px;animation:b-spark 2.4s ease-in-out infinite}
.buddy.still .bod,.buddy.still .eyes,.buddy.still .spark{animation:none}
@keyframes b-bob{50%{transform:translateY(-2.5px) scale(1.01,.99)}}
@keyframes b-hop{40%{transform:translateY(-7px) scale(.98,1.03)}70%{transform:translateY(0) scale(1.04,.96)}}
@keyframes b-blink{0%,92%,100%{transform:scaleY(1)}95%{transform:scaleY(.1)}}
@keyframes b-talk{to{transform:scaleY(1.7)}}
@keyframes b-dot{50%{opacity:1}}
@keyframes b-wave{50%{opacity:.25;transform:scale(1.06)}}
@keyframes b-spark{50%{transform:scale(.75) rotate(20deg)}}
@media (prefers-reduced-motion:reduce){.buddy *{animation:none!important}}`;
  const st = document.createElement('style');
  st.textContent = CSS;
  document.head.appendChild(st);
  window.Buddy = { buddy, icon };
})();
