/**
 * Workout web app — STANDALONE.
 * This is a complete, self-contained script: it does NOT need your workout email project.
 * Put it in its own new Apps Script project (script.google.com > New project).
 *
 * It reads today's workout straight from the sheet and shows it as a page, so the
 * Grow Up launcher can open it on a phone with no browser.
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

  var sheet = ss.getSheetByName(WORKOUT_TAB);
  var inner = null;
  if (sheet) {
    var values = sheet.getDataRange().getValues();
    workoutFindColumns_(values);
    var days = workoutIndexDays_(values, function (d) { return Utilities.formatDate(d, ssTz, "yyyy-MM-dd"); });
    var row = days[key];
    if (row) {
      var email = workoutBuildEmail_(row, key, ss.getUrl());
      if (email) inner = email.html;
    }
  }
  if (!inner) {
    inner = '<div style="max-width:620px;color:#222;padding:4px 0">' +
            "<h2>Nothing planned</h2><p style=\"color:#666\">No workout for " + key + ".</p></div>";
  }
  inner = inner.replace("margin:auto", "margin:0");   // all the way left, like a receipt

  var page = "<!DOCTYPE html><html><head><meta charset=\"utf-8\">" +
    "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">" +
    "<style>html,body{margin:0;background:#fff}body{padding:16px}</style></head><body>" +
    inner + "</body></html>";

  return HtmlService.createHtmlOutput(page)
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
  var map = {};
  var weekStartMs = null;
  var dayMs = 86400000;
  var keyOf = function (ms) { return new Date(ms).toISOString().slice(0, 10); };
  var put = function (k, r) { if (!map[k]) map[k] = r; };

  for (var i = 0; i < rows.length; i++) {
    var r = rows[i];
    var a = r[0];
    var next = rows[i + 1] || [];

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

    var m = s.match(/^(\d{1,2})[./-](\d{1,2})[./-](\d{4})$/);  // 09.07.2026 (month.day.year)
    if (m) { weekStartMs = Date.UTC(+m[3], +m[1] - 1, +m[2]); continue; }

    var wd = W_WEEKDAYS.indexOf(s.toLowerCase());
    if (wd !== -1) { if (weekStartMs !== null) put(keyOf(weekStartMs + wd * dayMs), r); continue; }

    m = s.match(/^([A-Za-z]+)\.?\s+(\d{1,2})(?:st|nd|rd|th)?,?\s+(\d{4})$/);  // October 26 2026
    if (m && W_MONTHS[m[1].toLowerCase().slice(0, 3)]) {
      put(keyOf(Date.UTC(+m[3], W_MONTHS[m[1].toLowerCase().slice(0, 3)] - 1, +m[2])), r);
    }
  }
  return map;
}

function workoutBuildEmail_(row, key, sheetUrl) {
  var clean = function (v) { return String(v == null ? "" : v).trim(); };
  var morning = clean(row[W_COL.morning]);
  var lunch = clean(row[W_COL.lunch]);
  var evening = clean(row[W_COL.evening]);
  var bike = clean(row[W_COL.bike]);
  var notes = clean(row[W_COL.notes]);
  if (!morning && !lunch && !evening && !notes) return null;

  var parts = key.split("-").map(Number);
  var when = new Date(Date.UTC(parts[0], parts[1] - 1, parts[2], 12));
  var longDate = Utilities.formatDate(when, "UTC", "EEEE, MMMM d");
  var shortDate = Utilities.formatDate(when, "UTC", "EEE MMM d");

  var lines = notes.split(/\r?\n/)
    .map(function (l) { return l.trim().replace(/^"+|"+$/g, "").trim(); })
    .filter(function (l) { return l && l !== "@"; });

  var esc = function (s) { return String(s).replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;"); };
  var block = function (label, text) {
    return !text ? "" :
      '<div style="margin:0 0 14px"><div style="color:#888;font-size:12px;letter-spacing:1px;text-transform:uppercase">' +
      label + '</div><div style="font-size:22px;font-weight:bold">' + esc(text) + "</div></div>";
  };

  var notesHtml = !lines.length ? "" :
    '<div style="margin-top:18px;padding-top:12px;border-top:2px solid #ddd">' +
    '<div style="color:#888;font-size:12px;letter-spacing:1px;text-transform:uppercase;margin-bottom:8px">Notes</div>' +
    lines.map(function (l) {
      var m = l.match(/^(\d+[A-Za-z]?[.:)]\s*)(.*)$/);  // bold a leading "1A." / "2B." marker
      return '<div style="margin:0 0 7px">' + (m ? "<strong>" + esc(m[1]) + "</strong>" + esc(m[2]) : esc(l)) + "</div>";
    }).join("") + "</div>";

  var html =
    '<div style="font-family:Georgia,serif;max-width:620px;margin:auto;line-height:1.55;font-size:16px;color:#222">' +
    "<h2 style='margin-bottom:0'>Today's workout</h2>" +
    "<p style='color:#666;margin-top:2px'>" + longDate + "</p>" +
    block("Morning", morning) + block("Lunch", lunch) + block("Evening", evening) +
    (bike ? '<div style="color:#888;font-size:13px;margin:0 0 6px">Bike: ' + esc(bike) + "</div>" : "") +
    notesHtml +
    '<p style="margin-top:28px"><a href="' + sheetUrl + '">Open workout sheet</a></p></div>';

  var headline = [morning, lunch, evening].filter(Boolean).join(" / ");
  return { subject: "Workout - " + shortDate + (headline ? ": " + headline : ""), html: html };
}
