/**
 * phonesmart's Google script: everything the phone and the computer use, in ONE Apps Script
 * project, with ONE web-app link. It lives in the M'Cheyne project (the one attached to the
 * BIBLE TRACKER sheet), so the Bible links and the daily emails keep working as they are.
 *
 *   Main.gs     this file: the one doGet/doPost that sends each request to the right part,
 *               moving settings in from the old projects, and showLinks
 *   Bible.gs    M'Cheyne emails, Listen page, the launcher's Reading page. Readers: the
 *               Readers tab on the BIBLE TRACKER sheet
 *   Relay.gs    texts on the computer, the log, mixtape and runs
 *   Workout.gs  the workout page and TODAY line
 *   Books.gs    the book tracker
 *   Paper.gs    the Morning Paper
 *
 * Which part answers is decided by the link's secret: each part keeps its own token
 * (RELAY_TOKEN, LISTEN_TOKEN, WORKOUT_LISTEN_TOKEN, BOOKS_TOKEN, and TOKEN for the paper),
 * so every link the phone has keeps its ?t=… and only the start of the link changes.
 *
 * ── MOVING IN (once, about 20 minutes) ────────────────────────────────────────────────────
 *  1. Open each OLD project (relay, workout, books, paper). Add a file, paste in only the
 *     moveOut function from the bottom of this file, and run it. It copies that project's
 *     settings into a private spreadsheet in your Drive called "phonesmart moved settings".
 *     In the paper project, also run stopPaper, so you don't get two papers.
 *  2. Open the M'Cheyne project (Extensions > Apps Script from BIBLE TRACKER). Delete every
 *     file in it. Add the six files from the repo's google/ folder, with the same names.
 *  3. Run moveIn. It brings the settings over and trashes the spreadsheet.
 *  4. Run setupDailyTrigger (Bible emails) and setup (the paper's daily schedule).
 *  5. Deploy > Manage deployments > pencil > Version: New version > Deploy.
 *  6. Run showLinks. It logs every link and emails them to you. On the phone, replace each
 *     link with the new one (APPS > setup, and APPS > texts on computer for the relay).
 *     Update the yukon repo's MIXTAPE_URL secret with the mixtape link too.
 *  7. When everything works for a day, delete the old projects.
 * ───────────────────────────────────────────────────────────────────────────────────────────
 */

function tokenIs_(name, t) {
  var k = PropertiesService.getScriptProperties().getProperty(name);
  return !!k && !!t && t === k;
}

function doGet(e) {
  var p = (e && e.parameter) || {};
  if (p.mix) return relayGet_(e);                       // the yukon town's mixtape and runs
  if (p.token !== undefined) return paperGet_(e);       // the paper's own ?token=
  if (tokenIs_("LISTEN_TOKEN", p.t)) return bibleGet_(e);
  if (tokenIs_("WORKOUT_LISTEN_TOKEN", p.t)) return workoutGet_(e);
  if (tokenIs_("BOOKS_TOKEN", p.t)) return booksGet_(e);
  if (tokenIs_("RELAY_TOKEN", p.t)) return relayGet_(e);
  if (!p.t) return paperGet_(e);                        // the bare link: the paper, as before
  return HtmlService.createHtmlOutput("<p style='font-family:monospace;padding:30px'>This link isn't valid. Run showLinks for the current ones.</p>");
}

function doPost(e) {
  var p = (e && e.parameter) || {};
  if (tokenIs_("BOOKS_TOKEN", p.t)) return booksPost_(e);
  return relayPost_(e);                                 // checks its own token in the body
}

/** Logs every link, and emails them to you so they're easy to copy on the phone. */
function showLinks() {
  var props = PropertiesService.getScriptProperties();
  var url = props.getProperty("LISTEN_URL") || ScriptApp.getService().getUrl();
  if (!url) throw new Error("Deploy the web app first (Deploy > New deployment > Web app), then run this again.");
  ["RELAY_URL", "WORKOUT_LISTEN_URL", "BOOKS_URL", "LISTEN_URL"].forEach(function (k) { props.setProperty(k, url); });
  var t = function (k) { return props.getProperty(k); };
  var lines = [];
  var add = function (label, tok, link, fix) {
    lines.push(label + ":\n" + (tok ? link : "(no token yet: run " + fix + ")"));
  };
  add("Texts on computer (relay)", t("RELAY_TOKEN"), url + "?t=" + t("RELAY_TOKEN") + "&relay=1", "setupRelay");
  add("Bible reading", t("LISTEN_TOKEN"), url + "?t=" + t("LISTEN_TOKEN") + "&v=read", "setupListen");
  add("Workout", t("WORKOUT_LISTEN_TOKEN"), url + "?t=" + t("WORKOUT_LISTEN_TOKEN"), "setupWorkoutListen");
  add("Book tracker", t("BOOKS_TOKEN"), url + "?t=" + t("BOOKS_TOKEN"), "setupBooks");
  lines.push("Morning paper:\n" + url + (t("TOKEN") ? "?token=" + t("TOKEN") : ""));
  add("Mixtape (the yukon repo's MIXTAPE_URL secret)", t("MIXTAPE_KEY"), url + "?mix=" + t("MIXTAPE_KEY"), "setupMixtape");
  var text = lines.join("\n\n");
  Logger.log(text);
  MailApp.sendEmail(Session.getEffectiveUser().getEmail(), "phonesmart links",
    "Your links from the one phonesmart Google script. Keep them private.\n\n" + text);
}

var MOVED_NAME = "phonesmart moved settings";

/** Run in the combined project after moveOut has run in each old one. */
function moveIn() {
  var files = DriveApp.getFilesByName(MOVED_NAME);
  if (!files.hasNext()) throw new Error("No \"" + MOVED_NAME + "\" spreadsheet. Run moveOut in the old projects first.");
  var props = PropertiesService.getScriptProperties();
  var n = 0;
  while (files.hasNext()) {
    var f = files.next();
    var rows = SpreadsheetApp.open(f).getSheets()[0].getDataRange().getValues();
    rows.forEach(function (r) {
      var k = String(r[1] || "").trim();
      if (!k) return;
      if (props.getProperty(k) && props.getProperty(k) !== String(r[2])) {
        Logger.log("Kept this project's own " + k + " (the " + r[0] + " project had a different one).");
        return;
      }
      props.setProperty(k, String(r[2])); n++;
    });
    f.setTrashed(true);
  }
  Logger.log("Moved " + n + " settings in. Next: setupDailyTrigger, setup, a new deployment version, then showLinks.");
}

/**
 * Paste THIS function into each OLD project and run it there. It copies that project's
 * Script Properties into a private spreadsheet in your Drive for moveIn to pick up.
 * (Links and the saved paper are left behind: showLinks and the next paper remake them.)
 */
function moveOut() {
  var skip = /(_URL|^SHEET_ID|^paper_.*|^edition)$/;
  var all = PropertiesService.getScriptProperties().getProperties();
  var rows = Object.keys(all).filter(function (k) { return !skip.test(k); })
    .map(function (k) { return [ScriptApp.getScriptId().slice(0, 8), k, all[k]]; });
  var files = DriveApp.getFilesByName("phonesmart moved settings");
  var ss = files.hasNext() ? SpreadsheetApp.open(files.next()) : SpreadsheetApp.create("phonesmart moved settings");
  var sh = ss.getSheets()[0];
  if (rows.length) {
    var at = sh.getLastRow() + 1;
    sh.getRange(at, 1, rows.length, 3).setNumberFormat("@").setValues(rows);
  }
  Logger.log("Copied " + rows.length + " settings: " + rows.map(function (r) { return r[1]; }).join(", "));
}
