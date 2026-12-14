(() => {
  'use strict';

  // ---------------------------------------------------------------------------------------------
  // Diyagram yerleşimi. Otomatın kendisi (durumlar, geçişler, minimizasyon) sunucudan gelir;
  // burada yalnızca durumların nereye çizileceği ve ekranda nasıl adlandırılacağı tanımlı.
  // ---------------------------------------------------------------------------------------------
  const R = 46;
  const STATES = {
    'START': { sub: '0', label: 'Başlangıç', x: 100, y: 170 },
    'OPEN': { sub: '1', label: 'Açık', x: 300, y: 170 },
    'UPLOADING': { sub: '2', label: 'Yükleniyor', x: 510, y: 170 },
    'COMPLETED': { sub: '3', label: 'Tamamlandı', x: 760, y: 85 },
    'ABORTED': { sub: '4', label: 'İptal edildi', x: 760, y: 275 },
    'COMPLETED+ABORTED': { sub: '3,4', label: 'Kapandı', x: 760, y: 180 },
    'TRAP': { sub: '⊥', label: 'Tuzak', x: 400, y: 405 },
  };
  const BENDS = { 'OPEN>ABORTED': 120, 'OPEN>COMPLETED+ABORTED': 150 };
  const LOOP_ANGLES = { 'TRAP': 90 };

  const SCENARIOS = [
    { title: 'Geçerli yükleme', word: 'init part part part complete', verdict: 'VALID',
      file: 'gecerli-yukleme.bin', steps: ['part', 'part', 'part', 'complete'] },
    { title: 'Parçasız complete', word: 'init complete', verdict: 'VIOLATION',
      file: 'parcasiz-complete.bin', steps: ['complete'] },
    { title: 'Abort sonrası parça', word: 'init part abort part', verdict: 'VIOLATION',
      file: 'abort-sonrasi-parca.bin', steps: ['part', 'abort', 'part'] },
    { title: 'Yanlış parça sayısı', word: 'init part part complete(3)', verdict: 'VIOLATION',
      file: 'yanlis-sayi.bin', steps: ['part', 'part', 'complete+1'] },
    { title: 'Yarım kalan yükleme', word: 'init part part', verdict: 'INCONCLUSIVE',
      file: 'yarim-kalan.bin', steps: ['part', 'part'] },
  ];

  const GLYPH = { VALID: '✓', VIOLATION: '✗', INCONCLUSIVE: '?' };

  const model = {
    sessions: new Map(),
    events: [],
    messages: new Map(),      // uploadId -> son kararın açıklaması
    settings: { mode: 'STRICT', leakTimeoutSeconds: 30 },
    automaton: null,
    delta: {},                // tam DFA: delta[durum][sembol] = durum
    view: 'full',
    selected: null,
    followNextInit: false,
    clockOffset: 0,
    demoCounter: 0,
  };

  const $ = (selector) => document.querySelector(selector);
  const svg = $('#diagram');

  // ---------------------------------------------------------------------------------------------
  // Yardımcılar
  // ---------------------------------------------------------------------------------------------
  const esc = (value) => String(value ?? '').replace(/[&<>"']/g,
    (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));

  const wait = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
  const serverNow = () => Date.now() + model.clockOffset;

  function formatBytes(bytes) {
    const units = ['B', 'KB', 'MB', 'GB'];
    let value = bytes;
    let unit = 0;
    while (value >= 1024 && unit < units.length - 1) { value /= 1024; unit++; }
    return value.toLocaleString('tr-TR', { maximumFractionDigits: value < 10 && unit > 0 ? 1 : 0 }) + ' ' + units[unit];
  }

  const partCount = (session) => Object.keys(session.parts).length;
  const totalBytes = (session) => Object.values(session.parts).reduce((sum, size) => sum + size, 0);

  /** Özgün durum adını, seçili görünümdeki (tam ya da minimal) düğüme çevirir. */
  function nodeOf(stateName) {
    const found = model.automaton[model.view].states.find((s) => s.members.includes(stateName));
    return found ? found.name : stateName;
  }

  const trapNode = () => model.automaton[model.view].states.find((s) => s.trap).name;

  /** q₁ gibi durum adı (HTML). */
  function q(stateName) {
    const meta = STATES[nodeOf(stateName)] || { sub: '?' };
    return `q<sub>${esc(meta.sub)}</sub>`;
  }

  // ---------------------------------------------------------------------------------------------
  // Diyagram
  // ---------------------------------------------------------------------------------------------
  function unit(x, y) {
    const length = Math.hypot(x, y) || 1;
    return { x: x / length, y: y / length };
  }

  function edgeGeometry(a, b, bend) {
    const n = unit(-(b.y - a.y), b.x - a.x);
    const cx = (a.x + b.x) / 2 + n.x * bend;
    const cy = (a.y + b.y) / 2 + n.y * bend;
    const ua = unit(cx - a.x, cy - a.y);
    const ub = unit(cx - b.x, cy - b.y);
    const sx = a.x + ua.x * R, sy = a.y + ua.y * R;
    const ex = b.x + ub.x * (R + 4), ey = b.y + ub.y * (R + 4);
    const mx = 0.25 * sx + 0.5 * cx + 0.25 * ex;
    const my = 0.25 * sy + 0.5 * cy + 0.25 * ey;
    // Etiket: eğri kenarlarda eğrinin dış tarafına, düz kenarlarda yukarıya.
    const side = bend !== 0 ? 1 : (n.y > 0 ? -1 : 1);
    return {
      d: `M${sx.toFixed(1)},${sy.toFixed(1)} Q${cx.toFixed(1)},${cy.toFixed(1)} ${ex.toFixed(1)},${ey.toFixed(1)}`,
      lx: mx + n.x * 21 * side,
      ly: my + n.y * 21 * side,
    };
  }

  function loopGeometry(a, angleDegrees) {
    const t = angleDegrees * Math.PI / 180;
    const spread = 0.42;
    const point = (angle, radius) => ({ x: a.x + Math.cos(angle) * radius, y: a.y + Math.sin(angle) * radius });
    const s = point(t - spread, R);
    const e = point(t + spread, R + 4);
    const c1 = point(t - spread * 1.5, R + 72);
    const c2 = point(t + spread * 1.5, R + 72);
    const label = point(t, R + 68);
    const f = (p) => `${p.x.toFixed(1)},${p.y.toFixed(1)}`;
    return { d: `M${f(s)} C${f(c1)} ${f(c2)} ${f(e)}`, lx: label.x, ly: label.y };
  }

  function marker(id, color) {
    return `<marker id="${id}" viewBox="0 0 10 10" refX="9" refY="5" markerUnits="userSpaceOnUse"
      markerWidth="11" markerHeight="11" orient="auto"><path d="M0,1 L10,5 L0,9 z" fill="${color}"/></marker>`;
  }

  function renderDiagram() {
    const automaton = model.automaton[model.view];
    const css = getComputedStyle(document.documentElement);
    const color = (name) => css.getPropertyValue(name).trim();
    const byName = Object.fromEntries(automaton.states.map((s) => [s.name, s]));

    let edges = '';
    for (const t of automaton.transitions) {
      const a = STATES[t.from], b = STATES[t.to];
      if (!a || !b) continue;
      const loop = t.from === t.to;
      const toTrap = byName[t.to].trap && !loop;
      const geometry = loop
        ? loopGeometry(a, LOOP_ANGLES[t.from] ?? -90)
        : edgeGeometry(a, b, BENDS[`${t.from}>${t.to}`] ?? 0);
      const label = toTrap ? '' : (byName[t.from].trap ? 'Σ' : t.symbols.join(', '));
      edges += `<g class="edge${toTrap ? ' edge--trap' : ''}" data-edge="${esc(t.from)}>${esc(t.to)}">
        <path d="${geometry.d}"/><text x="${geometry.lx.toFixed(1)}" y="${geometry.ly.toFixed(1)}">${esc(label)}</text></g>`;
    }

    let nodes = '';
    for (const s of automaton.states) {
      const meta = STATES[s.name];
      if (!meta) continue;
      const kind = s.trap ? 'trap' : (s.accepting ? 'accepting' : 'plain');
      if (s.start) {
        nodes += `<line class="start-arrow" x1="${meta.x - R - 42}" y1="${meta.y}" x2="${meta.x - R - 4}" y2="${meta.y}"/>`;
      }
      nodes += `<g transform="translate(${meta.x},${meta.y})"><g class="state" data-state="${esc(s.name)}" data-kind="${kind}">
        <circle r="${R}"/>${s.accepting ? `<circle r="${R - 6}"/>` : ''}
        <text class="q" y="-7">q<tspan dy="7">${esc(meta.sub)}</tspan></text>
        <text class="name" y="17">${esc(meta.label)}</text></g></g>`;
    }

    svg.innerHTML = `<defs>
      ${marker('arrow', color('--ink'))}${marker('arrow-faint', color('--rule'))}
      ${marker('arrow-signal', color('--signal'))}${marker('arrow-violation', color('--violation'))}
      </defs><g>${edges}</g><g>${nodes}</g><g id="tokens"></g>`;

    const full = model.automaton.full.states.length;
    const minimal = model.automaton.minimal.states.length;
    $('#diagram-desc').innerHTML = `<span class="notation">L = ${esc(model.automaton.regex)}</span><br>`
      + (model.view === 'full'
        ? `Tam DFA ${full} durumlu. Kesik çizgiler tuzak durumuna gider: tanımlı olmayan her çağrı protokol ihlalidir. `
        : `Minimal DFA ${minimal} durumlu. q<sub>3</sub> ile q<sub>4</sub> ayırt edilemez: ikisi de kabul eder ve ikisinden de her sembol tuzağa gider. `)
      + 'Parça sayısı kuralı bu otomatta yok; düzgün olmadığı için sayaçla denetleniyor.';

    document.querySelectorAll('.tab').forEach((tab) => {
      const view = tab.dataset.view;
      tab.setAttribute('aria-pressed', String(view === model.view));
      tab.textContent = (view === 'full' ? 'Tam DFA' : 'Minimal DFA') + ', '
        + model.automaton[view].states.length + ' durum';
    });
    markCurrent();
  }

  function markCurrent() {
    svg.querySelectorAll('.state.is-current').forEach((el) => el.classList.remove('is-current'));
    const session = model.sessions.get(model.selected);
    if (!session) return;
    const el = svg.querySelector(`.state[data-state="${nodeOf(session.state)}"]`);
    if (el) el.classList.add('is-current');
  }

  const reducedMotion = window.matchMedia('(prefers-reduced-motion: reduce)');

  /** Okunan sembolü diyagramda gösterir: kenar yanar, üzerinden bir jeton geçer. */
  function fire(event) {
    const from = nodeOf(event.from);
    const to = event.accepted ? nodeOf(event.to) : trapNode();
    const edge = svg.querySelector(`.edge[data-edge="${from}>${to}"]`);
    if (!edge) return;

    const cls = event.accepted ? 'is-fired' : 'is-refused';
    const text = edge.querySelector('text');
    const isTrapEdge = edge.classList.contains('edge--trap');
    if (isTrapEdge) text.textContent = event.symbol;
    edge.classList.remove('is-fired', 'is-refused');
    edge.classList.add(cls);
    clearTimeout(edge._timer);
    edge._timer = setTimeout(() => edge.classList.remove(cls), 1400);

    if (!event.accepted && event.to === event.from) {
      const current = svg.querySelector(`.state[data-state="${from}"]`);
      if (current) {
        current.classList.remove('is-shaking');
        void current.getBoundingClientRect();
        current.classList.add('is-shaking');
      }
    }

    if (reducedMotion.matches) return;
    const path = edge.querySelector('path');
    const length = path.getTotalLength();
    const token = document.createElementNS('http://www.w3.org/2000/svg', 'circle');
    token.setAttribute('r', '6');
    token.setAttribute('class', event.accepted ? 'token' : 'token token--bad');
    svg.querySelector('#tokens').appendChild(token);
    const started = performance.now();
    const duration = 420;
    const frame = (now) => {
      const progress = Math.min(1, (now - started) / duration);
      const eased = 1 - Math.pow(1 - progress, 3);
      const p = path.getPointAtLength(length * eased);
      token.setAttribute('cx', p.x);
      token.setAttribute('cy', p.y);
      if (progress < 1) requestAnimationFrame(frame); else token.remove();
    };
    requestAnimationFrame(frame);
  }

  // ---------------------------------------------------------------------------------------------
  // Seçili oturum: iz şeridi, hüküm, çağrı düğmeleri
  // ---------------------------------------------------------------------------------------------
  function renderFocus() {
    const session = model.sessions.get(model.selected);
    const title = $('#focus-title');
    const tape = $('#tape');
    const verdict = $('#verdict');

    document.querySelectorAll('[data-send]').forEach((button) => {
      const spec = button.dataset.send;
      if (spec === 'init') return;
      button.disabled = !session;
      const symbol = spec.split('+')[0];
      const illegal = !!session && (spec === 'complete+1' || model.delta[session.state][symbol] === 'TRAP');
      button.dataset.illegal = String(illegal);
      button.title = session
        ? `δ(${plainQ(session.state)}, ${symbol}) = ${plainQ(model.delta[session.state][symbol])}`
          + (spec === 'complete+1' ? ', ama bildirilen sayı yanlış' : '')
        : 'Önce bir oturum seçin';
    });

    if (!session) {
      title.textContent = 'Seçili oturum yok';
      tape.innerHTML = '';
      verdict.dataset.verdict = 'NONE';
      verdict.innerHTML = '';
      return;
    }

    title.innerHTML = `${esc(session.fileName || 'adsız')} <code>${esc(session.uploadId)}</code>`;

    let cells = session.traceLength > session.trace.length ? '<span class="is-gap">…</span>' : '';
    for (const step of session.trace) {
      cells += `<span class="${step.accepted ? '' : 'is-refused'}">${esc(step.symbol)}</span>`;
    }
    if (session.verdict === 'INCONCLUSIVE') cells += '<span class="is-next">&nbsp;</span>';
    tape.innerHTML = cells;

    const last = session.trace[session.trace.length - 1];
    let headline, detail;
    if (session.verdict === 'VALID') {
      headline = 'Geçerli';
      detail = 'İz dilin bir kelimesi; oturum kabul durumunda kapandı.';
    } else if (session.verdict === 'VIOLATION') {
      headline = 'Protokol ihlali';
      detail = esc(session.violation || 'Oturum tuzak durumunda.') + ' Hiçbir devam bunu düzeltemez.';
    } else if (session.leaked) {
      headline = 'Sızıntı şüphesi';
      detail = `${model.settings.leakTimeoutSeconds} saniyedir çağrı yok. ${partCount(session)} parça `
        + `(${formatBytes(totalBytes(session))}) depoda sahipsiz duruyor.`;
    } else {
      headline = 'Henüz belli değil';
      detail = 'İz, geçerli bir kelimenin ön eki. complete ya da abort bekleniyor.';
    }
    if (last && !last.accepted && session.verdict !== 'VIOLATION') {
      detail = 'Son çağrı reddedildi, durum korundu. ' + esc(model.messages.get(session.uploadId) || '');
    }
    const formula = last
      ? `δ(${q(last.from)}, ${esc(last.symbol)}) = ${last.accepted ? q(last.to) : q('TRAP')}`
      : '';

    verdict.dataset.verdict = session.verdict;
    verdict.innerHTML = `<span class="verdict__glyph">${GLYPH[session.verdict]}</span>
      <strong>${headline}</strong><p>${detail}</p><p class="notation">${formula}</p>`;
  }

  function plainQ(stateName) {
    const meta = STATES[stateName] || { sub: '?' };
    return 'q' + meta.sub;
  }

  // ---------------------------------------------------------------------------------------------
  // Oturum listesi
  // ---------------------------------------------------------------------------------------------
  function renderSessions() {
    const list = $('#sessions');
    const sessions = [...model.sessions.values()].sort((a, b) => b.createdAt - a.createdAt);

    if (sessions.length === 0) {
      list.innerHTML = '<li><span class="empty">Henüz oturum yok. Bir senaryo çalıştırın ya da init gönderin.</span></li>';
      $('#summary').textContent = '';
      return;
    }

    const open = sessions.filter((s) => s.verdict === 'INCONCLUSIVE');
    const leaks = open.filter((s) => s.leaked).length;
    const orphanBytes = sessions.filter((s) => s.verdict !== 'VALID').reduce((sum, s) => sum + totalBytes(s), 0);
    $('#summary').textContent = `${open.length} açık oturum, ${leaks} sızıntı, `
      + `${formatBytes(orphanBytes)} kapanmamış parça`;

    list.innerHTML = sessions.map((s) => {
      const meta = STATES[s.state] || { label: s.state };
      const facts = `${meta.label}, ${partCount(s)} parça, ${formatBytes(totalBytes(s))}`;
      let action = '';
      if (s.verdict === 'INCONCLUSIVE' && s.leaked) {
        action = `<button class="btn btn--quiet" type="button" data-abort="${esc(s.uploadId)}">abort gönder</button>`;
      } else if (s.verdict !== 'INCONCLUSIVE') {
        action = `<button class="btn btn--quiet" type="button" data-remove="${esc(s.uploadId)}">Kaldır</button>`;
      }
      const clock = s.verdict === 'INCONCLUSIVE'
        ? `<span class="session__clock" data-leaked="${s.leaked}" data-clock="${esc(s.uploadId)}"><i></i></span>` : '';
      return `<li aria-current="${s.uploadId === model.selected}">
        <button class="session" type="button" data-select="${esc(s.uploadId)}" data-verdict="${s.verdict}">
          <span class="session__glyph">${GLYPH[s.verdict]}</span>
          <span class="session__name">${esc(s.fileName || 'adsız')}</span>
          <span class="session__meta">${s.leaked ? '<b>sızıntı</b>, ' : ''}${esc(facts)}</span>
          ${clock}
        </button>${action}</li>`;
    }).join('');
    tickClocks();
  }

  /** Zaman aşımına ne kadar kaldığını gösteren ince çubuklar. */
  function tickClocks() {
    const timeout = model.settings.leakTimeoutSeconds * 1000;
    document.querySelectorAll('[data-clock]').forEach((el) => {
      const session = model.sessions.get(el.dataset.clock);
      if (!session || session.leaked) return;
      const ratio = Math.max(0, Math.min(1, (serverNow() - session.lastEventAt) / timeout));
      el.firstElementChild.style.width = (ratio * 100).toFixed(1) + '%';
    });
  }

  // ---------------------------------------------------------------------------------------------
  // İstek akışı
  // ---------------------------------------------------------------------------------------------
  function requestLine(event) {
    const id = event.uploadId;
    switch (event.symbol) {
      case 'init': return 'POST /uploads';
      case 'part': return `PUT /uploads/${id}/parts/n`;
      case 'complete': return `POST /uploads/${id}/complete`;
      case 'abort': return `DELETE /uploads/${id}`;
      case 'list': return `GET /uploads/${id}/parts`;
      default: return '';
    }
  }

  function renderFeed() {
    const rows = model.events.slice(0, 120).map((event) => {
      const time = new Date(event.at - model.clockOffset).toLocaleTimeString('tr-TR');
      if (event.kind === 'leak') {
        return `<tr data-kind="leak"><td>${time}</td><td>${esc(event.uploadId)}</td><td>sızıntı</td>
          <td>zaman aşımı</td><td>${esc(event.message)}</td></tr>`;
      }
      let transition;
      if (event.accepted) {
        transition = `δ(${q(event.from)}, ${esc(event.symbol)}) = ${q(event.to)}`;
      } else if (event.rule === 'COUNTER') {
        transition = 'sayaç kuralı';
      } else {
        transition = `δ(${q(event.from)}, ${esc(event.symbol)}) = ${q('TRAP')}`;
      }
      return `<tr data-ok="${event.accepted}"><td>${time}</td><td>${esc(requestLine(event))}</td>
        <td>${event.httpStatus}</td><td>${transition}</td><td>${esc(event.message)}</td></tr>`;
    });
    $('#feed').innerHTML = rows.join('');
    $('#feed-empty').hidden = rows.length > 0;
  }

  function renderSettings() {
    document.querySelectorAll('input[name="mode"]').forEach((radio) => {
      radio.checked = radio.value === model.settings.mode;
    });
    const timeout = $('#timeout');
    if (document.activeElement !== timeout) timeout.value = model.settings.leakTimeoutSeconds;
  }

  function renderAll() {
    renderSettings();
    renderDiagram();
    renderSessions();
    renderFocus();
    renderFeed();
  }

  // ---------------------------------------------------------------------------------------------
  // Sunucu ile konuşma
  // ---------------------------------------------------------------------------------------------
  async function request(method, url, body) {
    const options = { method };
    if (body) {
      options.body = body;
      options.headers = { 'Content-Type': body instanceof Blob ? 'application/octet-stream' : 'application/json' };
    }
    const response = await fetch(url, options);
    let data = null;
    try { data = await response.json(); } catch (ignored) { /* gövdesiz yanıt */ }
    return { ok: response.ok, status: response.status, data };
  }

  // Yükleme API'si: protokolün beş sembolü.
  const api = {
    init: (fileName) => request('POST', '/uploads?fileName=' + encodeURIComponent(fileName)),
    part: (id, number, blob) => request('PUT', `/uploads/${id}/parts/${number}`, blob),
    complete: (id, expectedParts) => request('POST', `/uploads/${id}/complete?expectedParts=${expectedParts}`),
    abort: (id) => request('DELETE', `/uploads/${id}`),
    list: (id) => request('GET', `/uploads/${id}/parts`),
  };

  function absorb(result) {
    const session = result.data && result.data.session;
    if (session) model.sessions.set(session.uploadId, session);
    return result;
  }

  const demoBlob = () => new Blob([new Uint8Array(32 * 1024 + Math.floor(Math.random() * 96) * 1024)]);

  /** Konsol ve senaryolar için: bir sembolü gerçek bir HTTP isteği olarak gönderir. */
  async function send(spec, id, fileName) {
    if (spec === 'init') {
      model.followNextInit = true;
      return absorb(await api.init(fileName || `demo-${++model.demoCounter}.bin`));
    }
    const session = model.sessions.get(id);
    const numbers = session ? Object.keys(session.parts).map(Number) : [];
    switch (spec) {
      case 'part': return absorb(await api.part(id, (numbers.length ? Math.max(...numbers) : 0) + 1, demoBlob()));
      case 'list': return absorb(await api.list(id));
      case 'complete': return absorb(await api.complete(id, numbers.length));
      case 'complete+1': return absorb(await api.complete(id, numbers.length + 1));
      case 'abort': return absorb(await api.abort(id));
      default: throw new Error('Bilinmeyen sembol: ' + spec);
    }
  }

  async function loadSnapshot() {
    const { data } = await request('GET', '/api/monitor/snapshot');
    model.clockOffset = data.now - Date.now();
    model.settings = data.settings;
    model.automaton = data.automaton;
    model.delta = {};
    for (const t of data.automaton.full.transitions) {
      model.delta[t.from] = model.delta[t.from] || {};
      for (const symbol of t.symbols) model.delta[t.from][symbol] = t.to;
    }
    model.sessions = new Map(data.sessions.map((s) => [s.uploadId, s]));
    model.events = data.events.slice().reverse();
    if (!model.sessions.has(model.selected)) model.selected = null;
    $('#store').textContent = 'Durum deposu: ' + (data.store === 'redis' ? 'Redis' : 'bellek');
    renderAll();
  }

  function onEvent(event) {
    if (event.kind === 'reset' || event.kind === 'settings') {
      loadSnapshot();
      return;
    }
    if (event.kind === 'removed') {
      model.sessions.delete(event.uploadId);
      if (model.selected === event.uploadId) model.selected = null;
      markCurrent();
      renderSessions();
      renderFocus();
      return;
    }
    if (event.session) model.sessions.set(event.session.uploadId, event.session);
    if (event.message && event.uploadId) model.messages.set(event.uploadId, event.message);

    if (event.kind === 'transition' || event.kind === 'leak') {
      model.events.unshift(event);
      if (model.events.length > 200) model.events.length = 200;
      renderFeed();
    }
    if (event.kind === 'transition') {
      if (event.symbol === 'init' && (model.followNextInit || !model.selected)) {
        model.selected = event.uploadId;
        model.followNextInit = false;
      }
      if (event.uploadId === model.selected) fire(event);
    }
    markCurrent();
    renderSessions();
    renderFocus();
  }

  function connect() {
    const live = $('#live');
    const source = new EventSource('/api/monitor/stream');
    source.addEventListener('monitor', (message) => onEvent(JSON.parse(message.data)));
    source.onopen = () => {
      live.dataset.state = 'on';
      live.textContent = 'Canlı';
      loadSnapshot();
    };
    source.onerror = () => {
      live.dataset.state = 'lost';
      live.textContent = 'Bağlantı koptu, yeniden deneniyor';
    };
  }

  // ---------------------------------------------------------------------------------------------
  // Kullanıcı eylemleri
  // ---------------------------------------------------------------------------------------------
  document.querySelectorAll('.tab').forEach((tab) => tab.addEventListener('click', () => {
    model.view = tab.dataset.view;
    renderDiagram();
  }));

  document.querySelectorAll('[data-send]').forEach((button) => button.addEventListener('click', () => {
    send(button.dataset.send, model.selected);
  }));

  $('#sessions').addEventListener('click', (event) => {
    const target = event.target.closest('[data-select], [data-abort], [data-remove]');
    if (!target) return;
    if (target.dataset.select) {
      model.selected = target.dataset.select;
      markCurrent();
      renderSessions();
      renderFocus();
    } else if (target.dataset.abort) {
      send('abort', target.dataset.abort);
    } else {
      request('DELETE', '/api/monitor/sessions/' + target.dataset.remove);
    }
  });

  document.querySelectorAll('input[name="mode"]').forEach((radio) => radio.addEventListener('change', () => {
    request('PUT', '/api/monitor/settings', JSON.stringify({ mode: radio.value }));
  }));

  $('#timeout').addEventListener('change', (event) => {
    const seconds = Math.max(1, Math.min(3600, Number(event.target.value) || 30));
    request('PUT', '/api/monitor/settings', JSON.stringify({ leakTimeoutSeconds: seconds }));
  });

  $('#reset').addEventListener('click', () => request('POST', '/api/monitor/reset'));

  // Hazır senaryolar
  $('#scenarios').innerHTML = SCENARIOS.map((s, i) => `<li>
    <button class="scenario" type="button" data-scenario="${i}" data-verdict="${s.verdict}">
      <span class="scenario__title">${esc(s.title)}</span>
      <span class="scenario__glyph" title="${s.verdict === 'VALID' ? 'Kelime dilde' : s.verdict === 'VIOLATION' ? 'Kelime dilde değil' : 'Geçerli bir kelimenin ön eki'}">${GLYPH[s.verdict]}</span>
      <span class="scenario__word">${esc(s.word)}</span>
    </button></li>`).join('');

  $('#scenarios').addEventListener('click', async (event) => {
    const button = event.target.closest('[data-scenario]');
    if (!button) return;
    const scenario = SCENARIOS[Number(button.dataset.scenario)];
    const buttons = document.querySelectorAll('[data-scenario]');
    buttons.forEach((b) => { b.disabled = true; });
    try {
      const created = await send('init', null, scenario.file);
      const id = created.data.uploadId;
      for (const step of scenario.steps) {
        await wait(650);
        await send(step, id);
      }
    } finally {
      buttons.forEach((b) => { b.disabled = false; });
    }
  });

  // Gerçek dosya: tarayıcıda parçalanır, parçalar sırayla PUT edilir.
  $('#upload').addEventListener('submit', async (event) => {
    event.preventDefault();
    const file = $('#file').files[0];
    if (!file) return;
    const chunkSize = Number($('#chunk').value);
    const total = Math.max(1, Math.ceil(file.size / chunkSize));
    const leaveOpen = $('#leave-open').checked;
    const submit = event.target.querySelector('button[type="submit"]');
    const fill = $('#progress-fill');
    const text = $('#progress-text');
    $('#progress').hidden = false;
    fill.style.width = '0';
    submit.disabled = true;
    try {
      model.followNextInit = true;
      const created = absorb(await api.init(file.name));
      const id = created.data.uploadId;
      for (let number = 1; number <= total; number++) {
        const result = absorb(await api.part(id, number, file.slice((number - 1) * chunkSize, number * chunkSize)));
        if (!result.ok) {
          text.textContent = `Parça ${number} reddedildi: ${(result.data && result.data.message) || result.status}`;
          return;
        }
        fill.style.width = (number / total * 100).toFixed(1) + '%';
        text.textContent = `Parça ${number} / ${total} yüklendi`;
      }
      if (leaveOpen) {
        text.textContent = `${total} parça yüklendi, complete gönderilmedi. Zaman aşımını bekleyin.`;
        return;
      }
      const completed = absorb(await api.complete(id, total));
      text.textContent = completed.ok
        ? `Tamamlandı: ${total} parça, ${formatBytes(completed.data.size)} sunucuda birleştirildi.`
        : `complete reddedildi: ${(completed.data && completed.data.message) || completed.status}`;
    } catch (error) {
      text.textContent = 'Yükleme başarısız: sunucuya ulaşılamadı.';
    } finally {
      submit.disabled = false;
    }
  });

  setInterval(tickClocks, 400);
  loadSnapshot().then(connect).catch(() => {
    $('#live').dataset.state = 'lost';
    $('#live').textContent = 'Sunucuya ulaşılamadı';
  });
})();
