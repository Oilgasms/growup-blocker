// Relay.gs — texts on the computer, the log, mixtape and runs. Part of the one phonesmart Google script: see Main.gs.

/**
 * Relay for the Grow Up launcher's computer page: lets a computer use the phone when the two aren't on the
 * same Wi-Fi (school, work, the phone on mobile data). Both talk to this script in your own Google account:
 * the computer leaves a request here, the phone (which checks in every few seconds while you're using it)
 * picks it up, answers, and the answer comes back to the computer. Nothing is kept: requests and answers
 * live in this script's cache for two minutes at most.
 *
 * Setup (once):
 *  1. script.google.com > New project. Delete the starter code, paste this in, Save.
 *  2. Deploy > New deployment > gear > Web app. Execute as: Me. Who has access: Anyone. Deploy.
 *     Approve the permissions, then copy the Web app URL (ends in /exec).
 *  3. Project Settings > Script Properties > add RELAY_URL = that /exec URL.
 *  4. Back in the editor, run setupRelay, and copy the link it logs (it ends in &relay=1).
 *  5. Get that link onto the phone: on the computer page at home (DROP tab, paste it, send: the phone picks it
 *     up by itself), or type it in on the phone (APPS > texts on computer > relay link).
 *  6. On any computer, open the same link. Bookmark it.
 * The link is a key: anyone with the whole link can use your phone's computer page. Run setupRelay again
 * to make a new one (the old one stops working; put the new one on the phone).
 *
 * The log: the computer page's LOG tab reads and writes a day of your workout sheet and your M'Cheyne
 * ticks through here (the phone asks; this script, as you, touches the sheets). Run setupLog once to
 * give it access to them.
 *
 * The mixtape: the phone also sends its weekly top 10 here once a day. Run setupMixtape once to get a
 * read-only link to it (for the Yukon town's record corner): it shows the songs, never the phone.
 */

var CHUNK = 30000;          // the cache keeps values up to 100 KB; text can be 3 bytes a letter
var CACHE = CacheService.getScriptCache();

function relayOk_(t) {
  var k = PropertiesService.getScriptProperties().getProperty("RELAY_TOKEN");
  return !!k && t === k;
}

function out_(o) {
  return ContentService.createTextOutput(JSON.stringify(o)).setMimeType(ContentService.MimeType.JSON);
}

/** Long values in pieces: key → piece count, key:0, key:1 … */
function put_(k, s, ttl) {
  var n = Math.max(1, Math.ceil(s.length / CHUNK)), o = {};
  for (var i = 0; i < n; i++) o[k + ":" + i] = s.substr(i * CHUNK, CHUNK);
  CACHE.putAll(o, ttl);
  CACHE.put(k, String(n), ttl);
}

function get_(k) {
  var n = Number(CACHE.get(k) || 0);
  if (!n) return null;
  var keys = [];
  for (var i = 0; i < n; i++) keys.push(k + ":" + i);
  var m = CACHE.getAll(keys), s = "";
  for (var j = 0; j < keys.length; j++) {
    if (m[keys[j]] == null) return null;
    s += m[keys[j]];
  }
  return s;
}

function drop_(k) {
  var n = Number(CACHE.get(k) || 0), keys = [k];
  for (var i = 0; i < n; i++) keys.push(k + ":" + i);
  CACHE.removeAll(keys);
}

function queue_(fn) {
  var lock = LockService.getScriptLock();
  lock.waitLock(10000);
  try {
    var q = JSON.parse(CACHE.get("q") || "[]");
    var r = fn(q);
    CACHE.put("q", JSON.stringify(r.q), 300);
    return r.out;
  } finally {
    lock.releaseLock();
  }
}

/** The page: a small loader that fetches the phone's own page through the relay. */
function relayGet_(e) {
  var p = (e && e.parameter) || {};
  if (p.mix) return p.runs ? runsOut_(p.mix) : mixtapeOut_(p.mix);
  if (!relayOk_(p.t)) {
    return HtmlService.createHtmlOutput("<p style='font-family:monospace;padding:30px'>This link isn't valid. Use the link setupRelay logged.</p>");
  }
  return HtmlService.createHtmlOutput(PAGE.replace("%TOKEN%", p.t))
    .setTitle("Phone")
    .setFaviconUrl("https://raw.githubusercontent.com/Oilgasms/growup-blocker/main/relay/icon.png")
    .addMetaTag("viewport", "width=device-width, initial-scale=1");
}

/** From the page (google.script.run): one request to the phone; waits up to 25 s for the answer. */
function call(t, reqJson) {
  if (!relayOk_(t)) return JSON.stringify({ status: 401, type: "application/json", body: "{\"error\":\"This link isn't valid.\"}" });
  var id = Utilities.getUuid();
  put_("r:" + id, reqJson, 120);
  queue_(function (q) { q.push(id); return { q: q }; });
  CACHE.put("wanted", String(Date.now()), 21600);
  var end = Date.now() + 25000;
  while (Date.now() < end) {
    var a = get_("a:" + id);
    if (a) { drop_("a:" + id); return a; }
    Utilities.sleep(250);
  }
  var taken = queue_(function (q) {                      // nobody took it: take it back
    var i = q.indexOf(id);
    if (i >= 0) q.splice(i, 1);
    return { q: q, out: i < 0 };
  });
  drop_("r:" + id);
  return JSON.stringify({ status: 504, taken: taken, seen: Number(CACHE.get("seen") || 0) });
}

/** From the phone: v=poll (waits up to `wait` seconds for requests), v=answer (answers to them). */
function relayPost_(e) {
  var b = {};
  try { b = JSON.parse((e && e.postData && e.postData.contents) || "{}"); } catch (x) {}
  if (!relayOk_(b.t)) return out_({ error: "This link isn't valid. Use the link setupRelay logged." });
  if (b.v === "poll") {
    CACHE.put("seen", String(Date.now()), 21600);
    var end = Date.now() + Math.min(25, Math.max(0, Number(b.wait) || 0)) * 1000;
    while (true) {
      var peek = CACHE.get("q");                        // nothing waiting: don't take the lock just to look
      var ids = !peek || peek === "[]" ? [] : queue_(function (q) { return { q: [], out: q }; });
      if (ids.length) {
        var reqs = [];
        for (var i = 0; i < ids.length; i++) {
          var r = get_("r:" + ids[i]);
          drop_("r:" + ids[i]);
          if (!r) continue;
          try { reqs.push({ id: ids[i], r: JSON.parse(r) }); } catch (x) {}   // one bad one doesn't lose the rest
        }
        return out_({ reqs: reqs, active: true });
      }
      if (Date.now() >= end) break;
      Utilities.sleep(250);
    }
    return out_({ reqs: [], active: Date.now() - Number(CACHE.get("wanted") || 0) < 3 * 60000 });
  }
  if (b.v === "answer") {
    var as = b.answers || [];
    for (var k = 0; k < as.length; k++) put_("a:" + as[k].id, JSON.stringify(as[k]), 120);
    return out_({ ok: true });
  }
  if (b.v === "mixtape") return out_(mixtapeIn_(b));
  if (b.v === "runs") return out_(runsIn_(b));
  if (b.v === "sheet") {
    try { var so = sheetOp_(b); if (so && typeof so === "object" && !Array.isArray(so)) so.rv = RELAY_VERSION; return out_(so); } catch (x) { return out_({ error: "The sheet said: " + (x && x.message || x) }); }
  }
  return out_({ error: "?" });
}

// ---- the mixtape: kept in Script Properties (a property holds ~9 KB, so each week goes in pieces)
var MIX_PIECE = 8000, MIX_WEEKS = 5;

function mixtapeIn_(b) {
  var props = PropertiesService.getScriptProperties(), weeks = b.weeks || [];
  var lock = LockService.getScriptLock();
  lock.waitLock(10000);
  try {
    var have = JSON.parse(props.getProperty("MIX_WEEKS") || "[]");
    for (var i = 0; i < weeks.length; i++) {
      var w = weeks[i];
      if (!w || !/^\d{4}-\d{2}-\d{2}$/.test(w.from || "")) continue;
      var s = JSON.stringify(w), n = Math.ceil(s.length / MIX_PIECE), o = {};
      mixDrop_(props, w.from);
      for (var k = 0; k < n; k++) o["MIX_" + w.from + "_" + k] = s.substr(k * MIX_PIECE, MIX_PIECE);
      o["MIX_" + w.from] = String(n);
      props.setProperties(o);
      if (have.indexOf(w.from) < 0) have.push(w.from);
    }
    have.sort();
    while (have.length > MIX_WEEKS) mixDrop_(props, have.shift());
    props.setProperty("MIX_WEEKS", JSON.stringify(have));
    props.setProperty("MIX_AT", String(Number(b.at) || Date.now()));
  } finally {
    lock.releaseLock();
  }
  return { ok: true };
}

function mixDrop_(props, from) {
  var n = Number(props.getProperty("MIX_" + from) || 0);
  for (var k = 0; k < n; k++) props.deleteProperty("MIX_" + from + "_" + k);
  props.deleteProperty("MIX_" + from);
}

function mixtapeOut_(key) {
  var props = PropertiesService.getScriptProperties(), want = props.getProperty("MIXTAPE_KEY");
  if (!want || key !== want) return out_({ error: "This link isn't valid." });
  var have = JSON.parse(props.getProperty("MIX_WEEKS") || "[]"), weeks = [];
  for (var i = have.length - 1; i >= 0; i--) {                 // newest first
    var n = Number(props.getProperty("MIX_" + have[i]) || 0), s = "";
    for (var k = 0; k < n; k++) s += props.getProperty("MIX_" + have[i] + "_" + k) || "";
    try { weeks.push(JSON.parse(s)); } catch (x) {}
  }
  return out_({ at: Number(props.getProperty("MIX_AT") || 0), weeks: weeks });
}

// ---- runs from OpenTracks on the phone, for the town: in Strava's shape (no map points), kept in Script
// Properties in pieces, and read with the mixtape's link plus &runs=1. Every run is kept, up to 600.
var RUN_PIECE = 8000, RUN_MAX = 600;

function runsAll_(props) {
  var n = Number(props.getProperty("RUNS") || 0), s = "";
  for (var k = 0; k < n; k++) s += props.getProperty("RUNS_" + k) || "";
  try { return s ? JSON.parse(s) : []; } catch (x) { return []; }
}

function runsIn_(b) {
  var props = PropertiesService.getScriptProperties(), got = b.runs || [];
  var lock = LockService.getScriptLock();
  lock.waitLock(10000);
  try {
    var all = runsAll_(props), at = {};
    for (var i = 0; i < all.length; i++) at[all[i].id] = i;
    for (var j = 0; j < got.length; j++) {
      var r = got[j];
      if (!r || !/^phone-\d+$/.test(String(r.id)) || !/^\d{4}-\d{2}-\d{2}T/.test(String(r.start_date_local))) continue;
      var keep = { id: String(r.id), name: String(r.name || "").slice(0, 80), sport_type: String(r.sport_type || "Run").slice(0, 30),
        start_date_local: String(r.start_date_local).slice(0, 20), distance: Number(r.distance) || 0, total_elevation_gain: Number(r.total_elevation_gain) || 0,
        moving_time: Number(r.moving_time) || 0, commute: !!r.commute, profile: (r.profile || []).slice(0, 30).map(Number), source: "phone" };
      if (at[keep.id] != null) all[at[keep.id]] = keep; else { at[keep.id] = all.length; all.push(keep); }
    }
    all.sort(function (a, c) { return a.start_date_local < c.start_date_local ? -1 : 1; });
    if (all.length > RUN_MAX) all = all.slice(all.length - RUN_MAX);
    var str = JSON.stringify(all), n = Math.ceil(str.length / RUN_PIECE), old = Number(props.getProperty("RUNS") || 0), o = {};
    for (var k = 0; k < n; k++) o["RUNS_" + k] = str.substr(k * RUN_PIECE, RUN_PIECE);
    o.RUNS = String(n);
    props.setProperties(o);
    for (var d = n; d < old; d++) props.deleteProperty("RUNS_" + d);
  } finally {
    lock.releaseLock();
  }
  return { ok: true };
}

function runsOut_(key) {
  var props = PropertiesService.getScriptProperties(), want = props.getProperty("MIXTAPE_KEY");
  if (!want || key !== want) return out_({ error: "This link isn't valid." });
  return out_({ runs: runsAll_(props) });
}

/** Run once from the editor: logs a read-only link to your mixtape (for the town). Run again for a new one. */
function setupMixtape() {
  var props = PropertiesService.getScriptProperties();
  var url = props.getProperty("RELAY_URL");
  if (!url) throw new Error("Add RELAY_URL (the /exec web app URL) in Project Settings > Script Properties first.");
  var key = Utilities.getUuid().replace(/-/g, "");
  props.setProperty("MIXTAPE_KEY", key);
  Logger.log("Your mixtape link (read-only; put it in the yukon repo's MIXTAPE_URL secret):\n" + url + "?mix=" + key);
}

/** Run once from the editor: makes the key and logs your link. Run again for a new key. */
function setupRelay() {
  var props = PropertiesService.getScriptProperties();
  var url = props.getProperty("RELAY_URL");
  if (!url) throw new Error("Add RELAY_URL (the /exec web app URL) in Project Settings > Script Properties first.");
  var tok = Utilities.getUuid().replace(/-/g, "") + Utilities.getUuid().replace(/-/g, "").slice(0, 8);
  props.setProperty("RELAY_TOKEN", tok);
  Logger.log("Your relay link (keep it private):\n" + url + "?t=" + tok + "&relay=1");
}

// the little phone, for the loading screen
var ICON = "<svg viewBox='0 0 64 64'>  <g transform='rotate(-14 32 32)' stroke='#1a1a1a' stroke-width='3.4' stroke-linejoin='round' stroke-linecap='round'>    <path d='M46 21 L46 28' />    <rect x='18.5' y='7.5' width='27' height='49' rx='6' fill='#fff'/>    <rect x='23.5' y='15.5' width='17' height='17.5' rx='1.5' fill='none' stroke-width='2.4'/>    <path d='M28.5 11.8 L35.5 11.8' stroke-width='2.2'/>    <circle cx='32' cy='43' r='5' fill='none' stroke-width='2.4'/>  </g>  <g transform='rotate(-14 32 32)' fill='#1a1a1a'>    <circle cx='32' cy='43' r='1.6'/>  </g></svg>";

var PAGE = [
  "<!DOCTYPE html><html><head><meta charset='utf-8'>",
  "<style>body{font-family:ui-monospace,Menlo,Consolas,monospace;background:#fff;color:#111;margin:0}",
  "#wake{max-width:420px;margin:16vh auto 0;padding:0 30px;font-size:14px;line-height:1.6;text-align:center}",
  "#wake svg{width:64px;height:64px;transform-origin:50% 70%;animation:buzz 2.4s ease-in-out infinite}",
  "@keyframes buzz{0%,40%,100%{transform:rotate(0)}48%{transform:rotate(-10deg)}52%{transform:rotate(10deg)}56%{transform:rotate(-9deg)}60%{transform:rotate(9deg)}64%{transform:rotate(-5deg)}68%{transform:rotate(4deg)}72%{transform:rotate(0)}}",
  ".zz{display:inline-block;color:#777;animation:zz 2.4s ease-in-out infinite}",
  "@keyframes zz{0%{opacity:0;transform:translate(0,4px)}50%{opacity:1}100%{opacity:0;transform:translate(6px,-8px)}}</style></head><body>",
  "<div id='wake'>" + ICON + "<span class='zz'>z</span><span class='zz' style='animation-delay:.8s'>z</span>",
  "<p><b>Waking your phone…</b><br><span id='why' style='color:#777'></span></p></div>",
  "<script>",
  "(function () {",                                // all in here: the phone's page brings its own names
  "window.RELAY = true;",
  "var TOKEN = '%TOKEN%';",
  // one request through Google, at most 4 at a time; after the phone misses one, fail fast for 15 s
  "var busy = 0, waiting = [], downUntil = 0;",
  "function relay(m, u, b, b64) {",
  "  if (Date.now() < downUntil) return Promise.reject(new TypeError('phone not answering'));",
  "  return new Promise(function (ok, no) {",
  "    function go() {",
  "      busy++;",
  "      google.script.run.withSuccessHandler(function (s) {",
  "        busy--; next(); var a = JSON.parse(s);",
  "        if (a.status === 504) { downUntil = Date.now() + 15000; no(new TypeError('phone not answering')); } else ok(a);",
  "      }).withFailureHandler(function (e) { busy--; next(); no(new TypeError(String(e))); })",
  "        .call(TOKEN, JSON.stringify({ m: m, u: u, b: b || '', b64: !!b64 }));",
  "    }",
  "    if (busy < 4) go(); else waiting.push(go);",
  "  });",
  "}",
  "function next() { if (waiting.length && busy < 4) waiting.shift()(); }",
  "function bytes(a) {",
  "  if (!a.b64) return new TextEncoder().encode(a.body || '');",
  "  var bin = atob(a.body || ''), u = new Uint8Array(bin.length);",
  "  for (var i = 0; i < bin.length; i++) u[i] = bin.charCodeAt(i);",
  "  return u;",
  "}",
  "function resp(a) {",
  "  return { status: a.status, ok: a.status >= 200 && a.status < 300,",
  "    headers: { get: function (k) { k = k.toLowerCase(); return k === 'content-type' ? a.type : k === 'content-disposition' ? a.disp : null; } },",
  "    json: function () { return Promise.resolve(JSON.parse(new TextDecoder().decode(bytes(a)))); },",
  "    text: function () { return Promise.resolve(new TextDecoder().decode(bytes(a))); },",
  "    blob: function () { return Promise.resolve(new Blob([bytes(a)], { type: a.type || '' })); } };",
  "}",
  // the page's own fetch('/api/…') goes through the relay; anything else (Google's own) is left alone
  "var realFetch = window.fetch.bind(window);",
  "window.fetch = function (url, opt) {",
  "  url = String(url); if (url.charAt(0) !== '/') return realFetch(url, opt);",
  "  opt = opt || {};",
  "  return relay(opt.method || 'GET', url, typeof opt.body === 'string' ? opt.body : '').then(resp);",
  "};",
  // file uploads: read the file, send it whole (8 MB at most)
  "var RelayXHR = window.RelayXHR = function () { this.upload = {}; this.status = 0; this.responseText = ''; };",
  "RelayXHR.prototype.open = function (m, u) { this.m = m; this.u = u; };",
  "RelayXHR.prototype.setRequestHeader = function () {};",
  "RelayXHR.prototype.send = function (file) {",
  "  var x = this;",
  "  if (file.size > 4 * 1024 * 1024) { x.status = 413; x.responseText = JSON.stringify({ error: 'Through the relay, 4 MB at most. Bigger files: send them at home on the same Wi-Fi.' }); x.onload && x.onload(); return; }",
  "  var fr = new FileReader();",
  "  fr.onload = function () {",
  "    var b64 = String(fr.result).split(',')[1] || '';",
  "    x.upload.onprogress && x.upload.onprogress({ lengthComputable: true, loaded: file.size * 0.3, total: file.size });",
  "    relay('POST', x.u + '&type=' + encodeURIComponent(file.type || ''), b64, true).then(function (a) {",
  "      x.status = a.status; x.responseText = new TextDecoder().decode(bytes(a));",
  "      x.upload.onprogress && x.upload.onprogress({ lengthComputable: true, loaded: file.size, total: file.size });",
  "      x.onload && x.onload();",
  "    }, function (e) { x.onerror && x.onerror(e); });",
  "  };",
  "  fr.readAsDataURL(file);",
  "};",
  // pictures: <img src='/api/…'> fetched through the relay when they come into view
  "var seenImg = new WeakSet(), lazy = new IntersectionObserver(function (es) {",
  "  es.forEach(function (e) { if (e.isIntersecting) { lazy.unobserve(e.target); load(e.target); } });",
  "}, { rootMargin: '200px' });",
  "function load(img) {",
  "  var u = img.getAttribute('data-relay');",
  "  relay('GET', u).then(function (a) { if (a.status === 200) img.src = 'data:' + (a.type || 'image/jpeg') + ';base64,' + (a.b64 ? a.body : btoa(a.body)); }, function () {});",
  "}",
  "function fix(n) {",
  "  if (!n || n.nodeType !== 1) return;",
  "  var imgs = n.tagName === 'IMG' ? [n] : n.querySelectorAll ? n.querySelectorAll('img') : [];",
  "  for (var i = 0; i < imgs.length; i++) {",
  "    var img = imgs[i], s = img.getAttribute('src') || '';",
  "    if (s.indexOf('/api/') !== 0) continue;",
  "    img.setAttribute('data-relay', s); img.removeAttribute('src');",
  "    if (img.loading === 'lazy') lazy.observe(img); else load(img);",
  "  }",
  "}",
  "new MutationObserver(function (ms) {",
  "  ms.forEach(function (m) {",
  "    if (m.type === 'attributes') fix(m.target); else m.addedNodes.forEach(fix);",
  "  });",
  "}).observe(document.documentElement, { childList: true, subtree: true, attributes: true, attributeFilter: ['src'] });",
  // links to /api/… (exports, full photos, memos): fetched through the relay, then saved
  "document.addEventListener('click', function (ev) {",
  "  var a = ev.target.closest && ev.target.closest('a'); if (!a) return;",
  "  var h = a.getAttribute('href') || ''; if (h.indexOf('/api/') !== 0) return;",
  "  ev.preventDefault();",
  "  var plain = !a.children.length, was = a.textContent;",          // a picture inside: dim it instead
  "  if (plain) a.textContent = 'getting it…'; else a.style.opacity = '0.4';",
  "  function back() { if (plain) a.textContent = was; else a.style.opacity = ''; }",
  "  relay('GET', h).then(function (r) {",
  "    back();",
  "    if (r.status !== 200) { alert(r.status === 413 ? 'Too big to come through the relay.' : 'The phone said no (' + r.status + ').'); return; }",
  "    var name = (/filename=\"([^\"]+)\"/.exec(r.disp || '') || [])[1] || a.getAttribute('download') || 'file';",
  "    var url = URL.createObjectURL(new Blob([bytes(r)], { type: r.type || '' }));",
  "    var d = document.createElement('a'); d.href = url; d.download = name; document.body.appendChild(d); d.click(); d.remove();",
  "    setTimeout(function () { URL.revokeObjectURL(url); }, 60000);",
  "  }, function () { back(); alert(\"Couldn't reach the phone.\"); });",
  "}, true);",
  // the phone's own page, put in place of this one
  "function boot(tries) {",
  "  relay('GET', '/').then(function (a) {",
  "    if (a.status !== 200) throw new Error('not yet');",
  "    var doc = new DOMParser().parseFromString(new TextDecoder().decode(bytes(a)), 'text/html');",
  "    document.title = doc.title || 'Phone';",
  "    doc.head.querySelectorAll('style').forEach(function (s) { document.head.appendChild(s); });",
  "    document.body.innerHTML = doc.body.innerHTML;",
  "    document.body.querySelectorAll('script').forEach(function (old) {",
  "      var s = document.createElement('script'); s.textContent = old.textContent; old.replaceWith(s);",
  "    });",
  "  }).catch(function () {",
  "    downUntil = 0;",
  "    document.getElementById('why').textContent = tries < 11 ? 'To save battery, a resting phone only checks in every few minutes. Give it up to 5.'",
  "      : 'Still waiting. Is the phone on and online, with the computer page turned on and the relay link in it?';",
  "    setTimeout(function () { boot(tries + 1); }, 4000);",
  "  });",
  "}",
  "boot(0);",
  "})();",
  "</script></body></html>"
].join("\n");


// ---- the log: one day of the workout sheet and the M'Cheyne plan, read and written
var LOG_WORKOUT_ID = "1ezfrNTfIvEWl_mphezu3zOHHLqCIJjRi4sE3gAHbHho";
var LOG_BIBLE_ID = "18H8UIzPnUcA-tuPPp8i17TbBM9CE_TSY3s4U0hl5XuA";
var LOG_BOOKS_ID = "12y_x_81x0vXwEpqRJrU5eJaUcmWHCnVl7XMGSq_guTE";
var LOG_FIELDS = ["bike", "morning", "lunch", "evening", "notes", "drinks", "weight"];
var LOG_SLOTS = ["bike", "morning", "lunch", "evening"];                 // the cells that get coloured
var LOG_WEEKDAYS = ["monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"];
// Google's own green, yellow and red: the colours already in your sheet, and what the town reads.
var LOG_COLOURS = { done: "#34a853", rest: "#fbbc04", missed: "#ea4335" };

/** Goes up whenever the phone needs something new from this script: the phone says so when the deployed one is older. */
var RELAY_VERSION = 3;

function sheetOp_(b) {
  if (b.op === "books") return { rows: booksList_() };
  if (b.op === "book") return bookAdd_(b.row || {});
  var d = String(b.d || "");
  if (!/^\d{4}-\d{2}-\d{2}$/.test(d)) return { error: "Which day?" };
  if (b.op === "week") return weekRows_(d);
  if (b.op === "save") {
    var w = workoutDay_(d);
    if (w.row && (b.cells || b.fills)) {                                  // the grid: any column, by its header
      for (var h in (b.cells || {})) {
        var hk = String(h).trim().toLowerCase(), at = w.all[hk];
        if (at == null || at === 0 || hk === "day" || hk === "date") continue;
        var cv = b.cells[h];
        if (!/^notes?$/i.test(h) && /^\s*-?\d+(\.\d+)?\s*$/.test(String(cv))) cv = Number(cv);
        w.sheet.getRange(w.row, at + 1).setValue(cv == null ? "" : cv);
      }
      for (var f in (b.fills || {})) {
        var fk = String(f).trim().toLowerCase(), fa = w.all[fk];
        if (fa == null || fa === 0 || fk === "day" || fk === "date") continue;
        w.sheet.getRange(w.row, fa + 1).setBackground(LOG_COLOURS[b.fills[f]] || null);
      }
      if (b.only === "sheet" && !b.workout && !b.colours && !b.bible) { SpreadsheetApp.flush(); return weekRow_(w, d); }
    }
    if (w.row && (b.workout || b.colours)) {
      for (var k in (b.workout || {})) {
        if (LOG_FIELDS.indexOf(k) < 0 || w.cols[k] == null) continue;
        var v = b.workout[k];
        if ((k === "weight" || k === "drinks") && /^\s*-?\d+(\.\d+)?\s*$/.test(String(v))) v = Number(v);
        w.sheet.getRange(w.row, w.cols[k] + 1).setValue(v == null ? "" : v);
      }
      for (var c in (b.colours || {})) {
        if (LOG_SLOTS.indexOf(c) < 0 || w.cols[c] == null) continue;
        w.sheet.getRange(w.row, w.cols[c] + 1).setBackground(LOG_COLOURS[b.colours[c]] || null);
      }
    }
    var bb = bibleDay_(d);
    if (b.bible && bb.row) {
      (b.bible.done || []).forEach(function (on, i) { if (bb.readings[i]) bb.sheet.getRange(bb.row, bb.readings[i].col + 1).setValue(!!on); });
      if (b.bible.notes != null && bb.notesCol != null) bb.sheet.getRange(bb.row, bb.notesCol + 1).setValue(String(b.bible.notes));
    }
    SpreadsheetApp.flush();
  }
  var wd = workoutDay_(d);
  // the lift history reads every Phase tab: only for the SHEETS tab, not the check-in (nolifts)
  return { d: d, workout: shown_(wd), bible: shown_(bibleDay_(d)), lifts: b.nolifts ? [] : liftsBefore_(d, wd.ss), at: Date.now() };
}

function shown_(o) { var c = {}; for (var k in o) if (k !== "sheet" && k !== "cols" && k !== "ss" && k !== "all" && k !== "ix") c[k] = o[k]; return c; }

/** The week starting on day d (seven rows of the newest Phase tab), every column, as a grid: for the LOG tab's sheet. */
function weekRows_(d) {
  var ss = SpreadsheetApp.openById(LOG_WORKOUT_ID), tz = ss.getSpreadsheetTimeZone(), sheet = phaseTabs_(ss)[0];
  if (!sheet) return { error: "No Phase tab in the workout sheet." };
  var ix = indexTab_(sheet, tz);
  if (ix.cols.morning == null) return { error: "Couldn't find the Morning and Notes columns." };
  var heads = ix.heads.filter(function (h) { return h.i > 0 && h.k !== "day"; });
  var width = ix.rows[0].length, out = [];
  var hits = [];
  for (var n = 0; n < 7; n++) {
    var dd = new Date(Date.parse(d + "T12:00:00Z") + n * 864e5).toISOString().slice(0, 10);
    hits.push({ d: dd, hit: ix.days.filter(function (x) { return x.d === dd; })[0] });
  }
  var rs = hits.filter(function (h) { return h.hit; }).map(function (h) { return h.hit.r; });
  var lo = rs.length ? Math.min.apply(null, rs) : 0, hi = rs.length ? Math.max.apply(null, rs) : 0;
  var bgs = rs.length ? sheet.getRange(lo + 1, 1, hi - lo + 1, width).getBackgrounds() : [];
  hits.forEach(function (h) {
    if (!h.hit) { out.push({ d: h.d, row: 0 }); return; }
    var r = h.hit.r, bg = bgs[r - lo];
    out.push({ d: h.d, row: r + 1,
      cells: heads.map(function (x) { return cellText_(ix.rows[r][x.i], tz); }),
      fills: heads.map(function (x) { return colourOf_(bg[x.i]); }) });
  });
  return { tab: sheet.getName(), heads: heads.map(function (h) { return h.name; }), days: out, at: Date.now() };
}

/** One row again after a grid save. */
function weekRow_(w, d) {
  var tz = w.ss.getSpreadsheetTimeZone(), ix = w.ix, heads = ix.heads.filter(function (h) { return h.i > 0 && h.k !== "day"; });
  var vals = w.sheet.getRange(w.row, 1, 1, ix.rows[0].length).getValues()[0], bg = w.sheet.getRange(w.row, 1, 1, ix.rows[0].length).getBackgrounds()[0];
  return { d: d, saved: true, day: { d: d, row: w.row, cells: heads.map(function (x) { return cellText_(vals[x.i], tz); }), fills: heads.map(function (x) { return colourOf_(bg[x.i]); }) } };
}

function cellText_(v, tz) {
  if (v == null) return "";
  if (v instanceof Date) return Utilities.formatDate(v, tz, "yyyy-MM-dd");
  return String(v);
}

/** A cell's colour as the town reads it: done (green), rest (yellow), missed (red), or "". */
function colourOf_(hex) {
  hex = String(hex || "").replace("#", "");
  if (hex.length < 6) return "";
  var r = parseInt(hex.slice(-6, -4), 16), g = parseInt(hex.slice(-4, -2), 16), bl = parseInt(hex.slice(-2), 16);
  if (g > r + 30 && g > bl + 20) return "done";
  if (r > 180 && g > 130 && bl < 120) return "rest";
  if (r > g + 60 && r > bl + 40) return "missed";
  return "";
}

/** The workout tabs, newest phase first. */
function phaseTabs_(ss) {
  var tabs = ss.getSheets().filter(function (s) { return /^phase\s*\d+/i.test(s.getName()); });
  tabs.sort(function (a, c) { return Number(c.getName().match(/\d+/)[0]) - Number(a.getName().match(/\d+/)[0]); });
  return tabs;
}

/** Every day row of a Phase tab: its columns, its rows, and [{r, d}] (row index from 0, "yyyy-MM-dd"). */
function indexTab_(sheet, tz) {
  var rows = sheet.getDataRange().getValues(), cols = {}, days = [], all = {}, heads = [];
  for (var i = 0; i < Math.min(rows.length, 15); i++) {
    var names = rows[i].map(function (c) { return String(c == null ? "" : c).trim().toLowerCase(); });
    if (names.indexOf("morning") < 0 || names.indexOf("notes") < 0) continue;
    LOG_FIELDS.forEach(function (n) { var at = names.indexOf(n); if (at >= 0) cols[n] = at; });
    names.forEach(function (n, at) { if (n && all[n] == null) { all[n] = at; heads.push({ k: n, i: at, name: String(rows[i][at]).trim() }); } });
    break;
  }
  if (cols.morning == null) return { rows: rows, cols: cols, days: days, all: all, heads: heads };
  var weekStart = null;
  for (var r = 0; r < rows.length; r++) {
    var a = rows[r][0], next = rows[r + 1] || [];
    if (a instanceof Date) {
      var k = Utilities.formatDate(a, tz, "yyyy-MM-dd");
      var header = String(rows[r][cols.morning] || "").trim().toLowerCase() === "morning" ||
        (!rows[r][cols.morning] && !rows[r][cols.notes] && LOG_WEEKDAYS.indexOf(String(next[0]).trim().toLowerCase()) >= 0);
      if (header) weekStart = k; else days.push({ r: r, d: k });
      continue;
    }
    var s = String(a == null ? "" : a).trim(), m = s.match(/^(\d{1,2})[./-](\d{1,2})[./-](\d{4})$/);
    if (m) { weekStart = m[3] + "-" + ("0" + m[1]).slice(-2) + "-" + ("0" + m[2]).slice(-2); continue; }
    var wd = LOG_WEEKDAYS.indexOf(s.toLowerCase());
    if (wd >= 0 && weekStart) days.push({ r: r, d: new Date(Date.parse(weekStart + "T12:00:00Z") + wd * 864e5).toISOString().slice(0, 10) });
  }
  return { rows: rows, cols: cols, days: days, all: all, heads: heads };
}

/** The day's row in the newest Phase tab: its cells by name, their colours, and where they are. */
function workoutDay_(d) {
  var ss = SpreadsheetApp.openById(LOG_WORKOUT_ID), tz = ss.getSpreadsheetTimeZone(), sheet = phaseTabs_(ss)[0];
  if (!sheet) return { error: "No Phase tab in the workout sheet." };
  var ix = indexTab_(sheet, tz);
  if (ix.cols.morning == null) return { error: "Couldn't find the Morning and Notes columns." };
  var hit = ix.days.filter(function (x) { return x.d === d; })[0];
  var out = { ss: ss, sheet: sheet, cols: ix.cols, all: ix.all, ix: ix, tab: sheet.getName(), row: hit ? hit.r + 1 : 0, fields: {}, colours: {} };
  if (hit) {
    for (var n in ix.cols) out.fields[n] = cellText_(ix.rows[hit.r][ix.cols[n]], tz);
    var bg = sheet.getRange(hit.r + 1, 1, 1, ix.rows[0].length).getBackgrounds()[0];
    LOG_SLOTS.forEach(function (n) { if (ix.cols[n] != null) out.colours[n] = colourOf_(bg[ix.cols[n]]); });
  }
  return out;
}

/** "1A. Barbell Bench Press: 3.6.190 (...)" → "barbell bench press" (how the town matches lifts too). */
function liftKey_(name) {
  return String(name).replace(/\(.*?\)/g, "").toLowerCase().replace(/[^a-z0-9 ]+/g, " ").replace(/\s+/g, " ").trim();
}

/** Every lift you've written down before day d, with the last time you did it (days marked missed or rest are skipped). */
function liftsBefore_(d, ss) {
  ss = ss || SpreadsheetApp.openById(LOG_WORKOUT_ID);
  var tz = ss.getSpreadsheetTimeZone(), seen = {};
  phaseTabs_(ss).forEach(function (sheet) {
    var ix = indexTab_(sheet, tz);
    if (ix.cols.notes == null || !ix.days.length) return;
    var bgs = sheet.getRange(1, 1, ix.rows.length, ix.rows[0].length).getBackgrounds();
    ix.days.forEach(function (x) {
      if (x.d >= d) return;
      var st = ix.cols.morning != null ? colourOf_(bgs[x.r][ix.cols.morning]) : "";
      if (st === "missed" || st === "rest") return;
      String(ix.rows[x.r][ix.cols.notes] || "").split("\n").forEach(function (line) {
        var m = line.match(/^\s*\d+[A-Za-z]?[.)]\s*([^:]{2,80}?):\s*(.*)$/);
        if (!m || !/\d/.test(m[2])) return;
        var k = liftKey_(m[1]);
        if (!k) return;
        var o = seen[k] || (seen[k] = { name: m[1].trim(), n: 0, date: "", spec: "" });
        o.n++;
        if (x.d > o.date) { o.date = x.d; o.spec = m[2].trim().slice(0, 120); o.name = m[1].trim(); }
      });
    });
  });
  var out = [];
  for (var k in seen) out.push({ key: k, name: seen[k].name, n: seen[k].n, date: seen[k].date, spec: seen[k].spec });
  out.sort(function (a, b) { return a.date < b.date ? 1 : a.date > b.date ? -1 : b.n - a.n; });
  return out;
}

/** The day's four readings on the M'Cheyne plan, with their ticks. */
function bibleDay_(d) {
  var ss = SpreadsheetApp.openById(LOG_BIBLE_ID), tz = ss.getSpreadsheetTimeZone();
  var sheet = ss.getSheets().filter(function (s) { return /cheyne\s*plan/i.test(s.getName().replace(/[^A-Za-z ]/g, "")); })[0];
  if (!sheet) return { error: "No M'Cheyne Plan tab in the Bible sheet." };
  var rows = sheet.getDataRange().getValues(), head = rows[0].map(function (c) { return String(c).trim().toLowerCase(); });
  var dateCol = head.indexOf("date"), notesCol = head.indexOf("notes"), dayCol = head.indexOf("day"), readings = [];
  head.forEach(function (h, i) { if (/^(family|secret)\s*\d/.test(h) && head[i + 1] === "done") readings.push({ label: rows[0][i], col: i + 1, refCol: i }); });
  var out = { sheet: sheet, row: 0, readings: [], notesCol: notesCol >= 0 ? notesCol : null };
  for (var r = 1; r < rows.length; r++) {
    if (!(rows[r][dateCol] instanceof Date) || Utilities.formatDate(rows[r][dateCol], tz, "yyyy-MM-dd") !== d) continue;
    out.row = r + 1;
    out.day = dayCol >= 0 ? rows[r][dayCol] : null;
    out.notes = notesCol >= 0 ? cellText_(rows[r][notesCol], tz) : "";
    out.readings = readings.map(function (x) { return { label: x.label, ref: String(rows[r][x.refCol]), done: rows[r][x.col] === true, col: x.col }; });
    break;
  }
  return out;
}

// ---- books: the same rows as the book tracker script, so the phone needs no second link
function booksSheet2_() { return SpreadsheetApp.openById(LOG_BOOKS_ID).getSheets()[0]; }

function booksList_() {
  var sh = booksSheet2_(), tz = sh.getParent().getSpreadsheetTimeZone(), values = sh.getDataRange().getValues(), rows = [];
  for (var i = 1; i < values.length; i++) {
    var r = values[i];
    if (!String(r[1]).trim()) continue;
    var rating = r[4] instanceof Date ? (r[4].getMonth() + 1) + "/" + r[4].getDate() : String(r[4]).trim();   // "4/5" that turned into Apr 5
    rows.push({ date: r[0] instanceof Date ? Utilities.formatDate(r[0], tz, "yyyy-MM-dd") : String(r[0]).trim(), title: String(r[1]).trim(),
      author: String(r[2]).trim(), pages: r[3], rating: rating, cover: String(r[5]).trim(), review: String(r[6]).trim() });
  }
  return rows;
}

function bookAdd_(b) {
  var title = String(b.title || "").trim();
  if (!title) return { error: "No title." };
  var parts = String(b.date || "").split("-"), when = parts.length === 3 ? new Date(+parts[0], +parts[1] - 1, +parts[2]) : new Date();
  var shown = (when.getMonth() + 1) + "/" + when.getDate() + "/" + when.getFullYear();
  var rating = b.rating ? String(b.rating).replace(/\.0$/, "") + "/5" : "";
  var plain = function (v) { var s = String(v || ""); return /^[=+\-@]/.test(s) ? "'" + s : s; };
  var lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    var sh = booksSheet2_(), tz = sh.getParent().getSpreadsheetTimeZone(), values = sh.getDataRange().getValues();
    for (var i = 1; i < values.length; i++) {
      var d = values[i][0] instanceof Date ? Utilities.formatDate(values[i][0], tz, "M/d/yyyy") : String(values[i][0]).trim().replace(/^0/, "").replace(/\/0/, "/");
      if (String(values[i][1]).trim().toLowerCase() === title.toLowerCase() && d === shown) return { ok: true, already: true };
    }
    sh.appendRow([shown, plain(title), plain(b.author), b.pages ? Number(b.pages) : "", "", plain(b.cover), plain(b.review)]);
    if (rating) sh.getRange(sh.getLastRow(), 5).setNumberFormat("@").setValue(rating);   // "4/5" as written, not April 5
  } finally {
    lock.releaseLock();
  }
  return { ok: true };
}

/** Run once from the editor (and approve): lets this script read and write your workout and Bible sheets. */
function setupLog() {
  var w = workoutDay_(Utilities.formatDate(new Date(), Session.getScriptTimeZone(), "yyyy-MM-dd"));
  var b = bibleDay_(Utilities.formatDate(new Date(), Session.getScriptTimeZone(), "yyyy-MM-dd"));
  var books = booksList_();
  Logger.log("Workout sheet: " + (w.error || "tab " + w.tab + (w.row ? ", today is row " + w.row : ", no row for today")) +
    "\nBible sheet: " + (b.error || (b.row ? "today is row " + b.row + ": " + b.readings.map(function (x) { return x.ref; }).join(", ") : "no row for today")) +
    "\nBooks sheet: " + books.length + " books" +
    "\nAll set. Now Deploy > Manage deployments > edit > Version: New version > Deploy.");
}
