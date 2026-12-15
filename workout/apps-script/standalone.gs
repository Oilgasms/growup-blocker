/**
 * Workout web app — STANDALONE, vintage-receipt design (matches the launcher).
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

  if (p.v === "brief") return workoutBrief_(row);   // the launcher's TODAY blurb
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

/* ============================ THE PAGE ============================ */

const WORKOUT_HEAD =
  '<!DOCTYPE html><html lang="en"><head><meta charset="utf-8">' +
  '<meta name="viewport" content="width=device-width, initial-scale=1">' +
  '<link rel="preconnect" href="https://fonts.googleapis.com">' +
  '<link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>' +
  '<link href="https://fonts.googleapis.com/css2?family=Space+Mono:wght@400;700&family=League+Spartan:wght@800&display=swap" rel="stylesheet">' +
  '<style>' +
  ':root{--paper:#FFFFFF;--ink:#111111;--mut:#8A8A8A;--line:#D2D2D2;--red:#B23A2B}' +
  '@media (prefers-color-scheme:dark){:root{--paper:#171410;--ink:#ECE5D4;--mut:#8A8370;--line:#363027;--red:#DE6A55}}' +
  '*{box-sizing:border-box;margin:0}html,body{background:var(--paper)}' +
  "body{font-family:'Space Mono',ui-monospace,monospace;color:var(--ink);-webkit-font-smoothing:antialiased}" +
  'main{max-width:620px;margin:0;padding:46px 26px 54px}' +
  '.kick{font-size:12px;letter-spacing:.28em;color:var(--mut)}' +
  "h1{font-family:'League Spartan',Arial,sans-serif;font-weight:800;font-size:clamp(46px,19vw,78px);line-height:.82;letter-spacing:-.03em;text-transform:uppercase;margin:12px 0 0}" +
  '.redrule{border:none;border-top:2.5px solid var(--red);margin:14px 0 6px}' +
  '.sub{font-size:14px;color:var(--mut)}' +
  '.sets{margin-top:30px}' +
  '.row{display:flex;align-items:baseline;margin:10px 0;font-size:14px}' +
  '.row .n{white-space:nowrap;font-weight:700;letter-spacing:.1em}' +
  '.row .d{flex:1;border-bottom:1.7px dotted var(--line);margin:0 8px 4px}' +
  '.row .v{white-space:normal;text-align:right;max-width:58%;line-height:1.35}' +
  '.bike{margin-top:18px;font-size:12.5px;color:var(--mut);letter-spacing:.14em;text-transform:uppercase}' +
  '.sec{display:flex;align-items:center;gap:12px;margin:34px 0 14px}' +
  '.sec span{font-size:12px;letter-spacing:.3em;color:var(--mut)}' +
  '.sec::after{content:"";flex:1;border-top:2.5px solid var(--red)}' +
  '.note{display:flex;gap:13px;margin:9px 0;font-size:14px;line-height:1.5}' +
  '.note .mk{flex:0 0 auto;min-width:24px;font-weight:700;color:var(--red)}' +
  '.rest{font-size:17px;color:var(--mut);margin-top:30px;line-height:1.5}' +
  '.end{margin-top:40px;border-top:1.5px dashed var(--line)}' +
  '</style></head><body>';

function workoutPageHtml_(row, key) {
  var get = function (i) { return row ? String(row[i] == null ? "" : row[i]).trim() : ""; };
  var morning = get(W_COL.morning), lunch = get(W_COL.lunch), evening = get(W_COL.evening),
      bike = get(W_COL.bike), notes = get(W_COL.notes);

  var parts = key.split("-").map(Number);
  var when = new Date(Date.UTC(parts[0], parts[1] - 1, parts[2], 12));
  var kick = (Utilities.formatDate(when, "UTC", "EEE") + " · " + Utilities.formatDate(when, "UTC", "dd MMM y")).toUpperCase();
  var longDate = Utilities.formatDate(when, "UTC", "EEEE, MMMM d");

  var header = '<div class="kick">' + kick + '</div><h1>Workout</h1><hr class="redrule">' +
               '<div class="sub">' + longDate + '</div>';

  var sets = [["Morning", morning], ["Lunch", lunch], ["Evening", evening]]
    .filter(function (s) { return s[1]; })
    .map(function (s) {
      return '<div class="row"><span class="n">' + s[0].toUpperCase() +
             '</span><span class="d"></span><span class="v">' + moveHtml_(s[1]) + '</span></div>';
    }).join("");

  var lines = notes.split(/\r?\n/).map(function (l) { return l.trim().replace(/^"+|"+$/g, "").trim(); })
    .filter(function (l) { return l && l !== "@"; });
  var notesHtml = lines.length ?
    '<div class="sec"><span>THE NOTES</span></div>' +
    lines.map(function (l) {
      var m = l.match(/^(\d+[A-Za-z]?)[.:)]\s*(.*)$/);
      var mk = m ? m[1] : "·", tx = m ? m[2] : l;
      return '<div class="note"><span class="mk">' + esc_(mk) + '</span><span>' + esc_(tx) + '</span></div>';
    }).join("") : "";

  var body;
  if (!sets && !notesHtml) {
    body = '<main>' + header + '<p class="rest">Rest day. Spin the legs out, eat well, sleep.</p><div class="end"></div></main>';
  } else {
    body = '<main>' + header +
           (sets ? '<section class="sets">' + sets + '</section>' : "") +
           (bike ? '<p class="bike">Bike · ' + esc_(bike) + '</p>' : "") +
           notesHtml +
           '<div class="end"></div></main>';
  }
  return WORKOUT_HEAD + body + '</body></html>';
}

/** Short JSON for the launcher's TODAY page: {"lines": ["morning: ...", "lunch: ...", ...]} */
function workoutBrief_(row) {
  var get = function (i) { return row ? String(row[i] == null ? "" : row[i]).replace(/\s+/g, " ").trim() : ""; };
  var lines = [["morning", W_COL.morning], ["lunch", W_COL.lunch], ["evening", W_COL.evening], ["bike", W_COL.bike]]
    .filter(function (s) { return get(s[1]); })
    .map(function (s) {
      var t = get(s[1]).replace(/\s@\s*.+$/, "");
      return s[0] + ": " + (t.length > 60 ? t.slice(0, 59) + "…" : t);
    });
  if (!lines.length) lines = ["rest day"];
  return ContentService.createTextOutput(JSON.stringify({ lines: lines }))
    .setMimeType(ContentService.MimeType.JSON);
}

function moveHtml_(t) {
  return esc_(t).replace(/\s@\s*(.+)$/, ' <span style="color:var(--mut);font-style:italic">@ $1</span>');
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
