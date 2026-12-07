/**
 * Workout web app — STANDALONE, editorial design.
 * Self-contained: it does NOT need your workout email project.
 * Put it in its own new Apps Script project (script.google.com > New project).
 *
 * Setup:
 *  1. script.google.com > New project. Delete the starter code, paste this in, Save.
 *  2. Deploy > New deployment > gear > Web app. Execute as: Me. Who has access: Anyone. Deploy.
 *     Approve the permissions, then copy the Web app URL (ends in /exec).
 *  3. Project Settings > Script Properties > add WORKOUT_LISTEN_URL = that /exec URL.
 *  4. Back in the editor, run setupWorkoutListen, and copy the link it logs.
 *  5. On the Sidephone: Grow Up launcher > APPS > setup > paste that link in "Workout".
 */

const WORKOUT_SHEET_ID = "1ezfrNTfIvEWl_mphezu3zOHHLqCIJjRi4sE3gAHbHho";
const WORKOUT_TAB = "Phase 3: Getting Serious";

// Column positions (0 = A); only a fallback. The header row (Morning/Lunch/Evening/Notes) wins.
// Current layout: A date, B day, C bike, D Morning, E Lunch, F Evening, G Notes
const W_COL = { bike: 2, morning: 3, lunch: 4, evening: 5, notes: 6 };
const W_WEEKDAYS = ["monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"];
const W_MONTHS = { jan: 1, feb: 2, mar: 3, apr: 4, may: 5, jun: 6, jul: 7, aug: 8, sep: 9, oct: 10, nov: 11, dec: 12 };

/* ============================ WEB APP ============================ */

function doGet(e) {
  var props = PropertiesService.getScriptProperties();
  var p = (e && e.parameter) || {};
  var tok = props.getProperty("WORKOUT_LISTEN_TOKEN");
  if (!tok || p.t !== tok) {
    return HtmlService.createHtmlOutput("This link isn't valid. Use the workout link from setup.");
  }

  var ss = SpreadsheetApp.openById(WORKOUT_SHEET_ID);
  var ssTz = ss.getSpreadsheetTimeZone();
  var key = /^\d{4}-\d{2}-\d{2}$/.test(p.d || "") ? p.d
          : Utilities.formatDate(new Date(), ssTz, "yyyy-MM-dd");

  var row = null;
  var sheet = ss.getSheetByName(WORKOUT_TAB);
  if (sheet) {
    var values = sheet.getDataRange().getValues();
    workoutFindColumns_(values);
    var days = workoutIndexDays_(values, function (d) { return Utilities.formatDate(d, ssTz, "yyyy-MM-dd"); });
    row = days[key] || null;
  }

  return HtmlService.createHtmlOutput(workoutPageHtml_(row, key))
    .setTitle("Workout " + key)
    .addMetaTag("viewport", "width=device-width, initial-scale=1");
}

function setupWorkoutListen() {
  var props = PropertiesService.getScriptProperties();
  if (!props.getProperty("WORKOUT_LISTEN_TOKEN")) {
    props.setProperty("WORKOUT_LISTEN_TOKEN", Utilities.getUuid().replace(/-/g, ""));
  }
  var url = props.getProperty("WORKOUT_LISTEN_URL");
  if (!url) {
    Logger.log("Add WORKOUT_LISTEN_URL (the Web app URL ending in /exec) in Project Settings > Script Properties, then run this again.");
    return;
  }
  if (!/\/exec$/.test(url)) Logger.log("Heads up: WORKOUT_LISTEN_URL should end in /exec.");
  var key = Utilities.formatDate(new Date(), Session.getScriptTimeZone(), "yyyy-MM-dd");
  Logger.log("Done. Paste this into the launcher's setup (Workout):\n" +
    url + "?t=" + props.getProperty("WORKOUT_LISTEN_TOKEN"));
  Logger.log("Preview in a browser:\n" +
    url + "?t=" + props.getProperty("WORKOUT_LISTEN_TOKEN") + "&d=" + key);
}

/* ============================ THE PAGE (editorial) ============================ */

const WORKOUT_HEAD =
  '<!DOCTYPE html><html lang="en"><head><meta charset="utf-8">' +
  '<meta name="viewport" content="width=device-width, initial-scale=1">' +
  '<link rel="preconnect" href="https://fonts.googleapis.com">' +
  '<link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>' +
  '<link href="https://fonts.googleapis.com/css2?family=Fraunces:ital,opsz,wght@0,9..144,400;0,9..144,600;1,9..144,500&family=Inter:wght@400;500;600&display=swap" rel="stylesheet">' +
  '<style>' +
  ':root{--paper:#FBFAF7;--ink:#1C1A15;--mut:#8C867B;--line:#E8E3D9;--accent:#C75B39}' +
  '@media (prefers-color-scheme:dark){:root{--paper:#14130E;--ink:#ECE8DE;--mut:#908A7E;--line:#2E2B23;--accent:#E3906A}}' +
  '*{box-sizing:border-box;margin:0}html,body{background:var(--paper)}' +
  "body{font-family:'Inter',-apple-system,Segoe UI,Roboto,sans-serif;color:var(--ink);-webkit-font-smoothing:antialiased}" +
  'article{max-width:640px;margin:0;padding:54px 26px 76px;animation:rise .55s ease both}' +
  '@keyframes rise{from{opacity:0;transform:translateY(8px)}to{opacity:1;transform:none}}' +
  '.bar{display:block;width:38px;height:4px;background:var(--accent);border-radius:2px}' +
  '.kicker{font-size:12px;font-weight:600;letter-spacing:.2em;text-transform:uppercase;color:var(--mut);margin:20px 0 12px}' +
  "h1{font-family:'Fraunces',Georgia,serif;font-weight:600;font-optical-sizing:auto;font-size:clamp(44px,16vw,70px);line-height:.9;letter-spacing:-.025em}" +
  '.date{font-size:15px;color:var(--mut);margin-top:12px;letter-spacing:.01em}' +
  '.sets{margin-top:38px}' +
  '.set{padding:20px 0;border-top:1px solid var(--line)}.set:first-child{border-top:none;padding-top:0}' +
  '.lab{font-size:11.5px;font-weight:600;letter-spacing:.18em;text-transform:uppercase;color:var(--accent);margin-bottom:9px}' +
  ".move{font-family:'Fraunces',Georgia,serif;font-weight:400;font-size:clamp(23px,7.2vw,31px);line-height:1.16;letter-spacing:-.01em}" +
  '.move .at{color:var(--mut);font-style:italic}' +
  '.bike{margin-top:24px;font-size:13.5px;color:var(--mut);letter-spacing:.06em;text-transform:uppercase}' +
  '.notes{margin-top:46px;border-top:1px solid var(--line);padding-top:28px}' +
  ".nkicker{font-family:'Fraunces',Georgia,serif;font-style:italic;font-weight:500;font-size:23px;color:var(--ink);margin-bottom:16px}" +
  '.notes ol{list-style:none;padding:0}' +
  '.notes li{display:flex;gap:15px;padding:11px 0;font-size:16.5px;line-height:1.55;border-bottom:1px solid var(--line)}.notes li:last-child{border-bottom:none}' +
  '.mk{flex:0 0 auto;min-width:28px;font-weight:600;font-size:12.5px;color:var(--accent);padding-top:4px;letter-spacing:.04em}' +
  ".rest{font-family:'Fraunces',Georgia,serif;font-style:italic;font-size:24px;color:var(--mut);margin-top:40px;line-height:1.3}" +
  'footer{margin-top:62px;text-align:center;color:var(--line);letter-spacing:.7em;font-size:15px}' +
  '</style></head><body>';

function workoutPageHtml_(row, key) {
  var get = function (i) { return row ? String(row[i] == null ? "" : row[i]).trim() : ""; };
  var morning = get(W_COL.morning), lunch = get(W_COL.lunch), evening = get(W_COL.evening),
      bike = get(W_COL.bike), notes = get(W_COL.notes);

  var parts = key.split("-").map(Number);
  var when = new Date(Date.UTC(parts[0], parts[1] - 1, parts[2], 12));
  var day = Utilities.formatDate(when, "UTC", "EEEE");
  var longDate = Utilities.formatDate(when, "UTC", "MMMM d, y");

  var header =
    '<header><span class="bar"></span><p class="kicker">Grow&nbsp;Up &middot; Training Log</p>' +
    '<h1>' + day + '</h1><p class="date">' + longDate + '</p></header>';

  var sets = [["Morning", morning], ["Lunch", lunch], ["Evening", evening]]
    .filter(function (s) { return s[1]; })
    .map(function (s) { return '<div class="set"><p class="lab">' + s[0] + '</p><p class="move">' + moveHtml_(s[1]) + '</p></div>'; })
    .join("");

  var lines = notes.split(/\r?\n/).map(function (l) { return l.trim().replace(/^"+|"+$/g, "").trim(); })
    .filter(function (l) { return l && l !== "@"; });
  var notesHtml = lines.length ?
    '<section class="notes"><p class="nkicker">The notes</p><ol>' +
    lines.map(function (l) {
      var m = l.match(/^(\d+[A-Za-z]?)[.:)]\s*(.*)$/);
      var mk = m ? m[1] : "·", tx = m ? m[2] : l;
      return '<li><span class="mk">' + esc_(mk) + '</span><span>' + esc_(tx) + '</span></li>';
    }).join("") + '</ol></section>' : "";

  var body;
  if (!sets && !notesHtml) {
    body = '<article>' + header + '<p class="rest">Rest day. Spin the legs out, eat well, sleep.</p>' +
           '<footer>&middot; &middot; &middot; &middot; &middot; &middot; &middot;</footer></article>';
  } else {
    body = '<article>' + header +
           (sets ? '<section class="sets">' + sets + '</section>' : "") +
           (bike ? '<p class="bike">Bike &middot; ' + esc_(bike) + '</p>' : "") +
           notesHtml +
           '<footer>&middot; &middot; &middot; &middot; &middot; &middot; &middot;</footer></article>';
  }
  return WORKOUT_HEAD + body + '</body></html>';
}

function moveHtml_(t) {
  return esc_(t).replace(/\s@\s*(.+)$/, ' <span class="at">@ $1</span>');
}
function esc_(s) {
  return String(s).replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;");
}

/* ============================ SHEET READING (self-contained) ============================ */

function workoutFindColumns_(rows) {
  for (var i = 0; i < Math.min(rows.length, 15); i++) {
    var names = rows[i].map(function (c) { return String(c == null ? "" : c).trim().toLowerCase(); });
    if (names.indexOf("morning") === -1 && names.indexOf("evening") === -1) continue;
    ["bike", "morning", "lunch", "evening", "notes"].forEach(function (n) {
      var at = names.indexOf(n);
      if (at !== -1) W_COL[n] = at;
    });
    return;
  }
}

function workoutIndexDays_(rows, fmt) {
  var map = {}, weekStartMs = null, dayMs = 86400000;
  var keyOf = function (ms) { return new Date(ms).toISOString().slice(0, 10); };
  var put = function (k, r) { if (!map[k]) map[k] = r; };
  for (var i = 0; i < rows.length; i++) {
    var r = rows[i], a = r[0], next = rows[i + 1] || [];
    if (a instanceof Date) {
      var k = fmt(a);
      var c = String(r[W_COL.morning] || "").trim().toLowerCase();
      var looksLikeHeader = c === "morning" ||
        (!r[W_COL.morning] && !r[W_COL.evening] && !r[W_COL.notes] &&
         W_WEEKDAYS.indexOf(String(next[0]).trim().toLowerCase()) !== -1);
      if (looksLikeHeader) weekStartMs = Date.parse(k + "T00:00:00Z");
      else put(k, r);
      continue;
    }
    if (typeof a !== "string") continue;
    var s = a.trim();
    var m = s.match(/^(\d{1,2})[./-](\d{1,2})[./-](\d{4})$/);
    if (m) { weekStartMs = Date.UTC(+m[3], +m[1] - 1, +m[2]); continue; }
    var wd = W_WEEKDAYS.indexOf(s.toLowerCase());
    if (wd !== -1) { if (weekStartMs !== null) put(keyOf(weekStartMs + wd * dayMs), r); continue; }
    m = s.match(/^([A-Za-z]+)\.?\s+(\d{1,2})(?:st|nd|rd|th)?,?\s+(\d{4})$/);
    if (m && W_MONTHS[m[1].toLowerCase().slice(0, 3)]) {
      put(keyOf(Date.UTC(+m[3], W_MONTHS[m[1].toLowerCase().slice(0, 3)] - 1, +m[2])), r);
    }
  }
  return map;
}
