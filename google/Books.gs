// Books.gs — the book tracker sheet. Part of the one phonesmart Google script: see Main.gs.

/**
 * Book tracker link for the Grow Up launcher: adds a row to your BOOK TRACKER sheet when you finish a book
 * on the phone (or on the computer page), and lets the launcher read the rows you already have.
 * Columns, as in your sheet: Date Completed | Title | Author | Pages | Rating | Book Cover URL | Review
 *
 * Setup (once):
 *  1. script.google.com > New project. Delete the starter code, paste this in, Save.
 *  2. Deploy > New deployment > gear > Web app. Execute as: Me. Who has access: Anyone. Deploy.
 *     Approve the permissions, then copy the Web app URL (ends in /exec).
 *  3. Project Settings > Script Properties > add BOOKS_URL = that /exec URL.
 *  4. Back in the editor, run setupBooks, and copy the link it logs (it ends in ?t=...).
 *  5. On the phone: Grow Up launcher > APPS > setup > paste that link in "Book tracker".
 * The ?t= part is a secret: anyone with the whole link can add rows to the sheet.
 */

const BOOKS_SHEET_ID = "12y_x_81x0vXwEpqRJrU5eJaUcmWHCnVl7XMGSq_guTE";   // BOOK TRACKER
const BOOKS_TAB = "";                                                  // "" = the first tab

function booksSheet_() {
  var ss = SpreadsheetApp.openById(BOOKS_SHEET_ID);
  return BOOKS_TAB ? ss.getSheetByName(BOOKS_TAB) : ss.getSheets()[0];
}

function booksOk_(p) {
  var tok = PropertiesService.getScriptProperties().getProperty("BOOKS_TOKEN");
  return tok && p && p.t === tok;
}

function booksJson_(o) {
  return ContentService.createTextOutput(JSON.stringify(o)).setMimeType(ContentService.MimeType.JSON);
}

/** GET ?t=…&v=list : every row, for the phone's READ list. */
function booksGet_(e) {
  var p = (e && e.parameter) || {};
  if (!booksOk_(p)) return booksJson_({ error: "This link isn't valid. Use the link setupBooks logged." });
  var sh = booksSheet_();
  var tz = sh.getParent().getSpreadsheetTimeZone();
  var values = sh.getDataRange().getValues();
  var rows = [];
  for (var i = 1; i < values.length; i++) {
    var r = values[i];
    if (!String(r[1]).trim()) continue;
    var d = r[0] instanceof Date ? Utilities.formatDate(r[0], tz, "yyyy-MM-dd") : String(r[0]).trim();
    rows.push({ date: d, title: String(r[1]).trim(), author: String(r[2]).trim(), pages: r[3], rating: String(r[4]).trim(),
                cover: String(r[5]).trim(), review: String(r[6]).trim() });
  }
  return booksJson_({ ok: true, rows: rows });
}

/** POST ?t=… with JSON {date: "yyyy-MM-dd", title, author, pages, rating: 4.5, cover, review}: adds the row.
 *  The same title on the same date isn't added twice (so sending again is safe). */
function booksPost_(e) {
  var p = (e && e.parameter) || {};
  if (!booksOk_(p)) return booksJson_({ error: "This link isn't valid. Use the link setupBooks logged." });
  var b = {};
  try { b = JSON.parse(e.postData.contents); } catch (err) { return booksJson_({ error: "Couldn't read that." }); }
  var title = String(b.title || "").trim();
  if (!title) return booksJson_({ error: "No title." });
  var parts = String(b.date || "").split("-");
  var when = parts.length === 3 ? new Date(+parts[0], +parts[1] - 1, +parts[2]) : new Date();
  var shown = (when.getMonth() + 1) + "/" + when.getDate() + "/" + when.getFullYear();   // like the rows you typed
  var rating = b.rating ? String(b.rating).replace(/\.0$/, "") + "/5" : "";

  var lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    var sh = booksSheet_();
    var tz = sh.getParent().getSpreadsheetTimeZone();
    var values = sh.getDataRange().getValues();
    for (var i = 1; i < values.length; i++) {
      var d = values[i][0] instanceof Date ? Utilities.formatDate(values[i][0], tz, "M/d/yyyy")   // the sheet's own time zone
                                           : String(values[i][0]).trim().replace(/^0/, "").replace(/\/0/, "/");
      if (String(values[i][1]).trim().toLowerCase() === title.toLowerCase() && d === shown) {
        return booksJson_({ ok: true, already: true });
      }
    }
    sh.appendRow([shown, plain_(title), plain_(b.author), b.pages ? Number(b.pages) : "", "", plain_(b.cover), plain_(b.review)]);
    if (rating) sh.getRange(sh.getLastRow(), 5).setNumberFormat("@").setValue(rating);   // "4/5" as written, not April 5
  } finally {
    lock.releaseLock();
  }
  return booksJson_({ ok: true });
}

/** Text stays text: a leading = + - or @ would otherwise be read as a formula. */
function plain_(v) {
  var s = String(v || "");
  return /^[=+\-@]/.test(s) ? "'" + s : s;
}

function setupBooks() {
  var props = PropertiesService.getScriptProperties();
  if (!props.getProperty("BOOKS_TOKEN")) props.setProperty("BOOKS_TOKEN", Utilities.getUuid().replace(/-/g, ""));
  var url = props.getProperty("BOOKS_URL");
  if (!url) {
    Logger.log("Add BOOKS_URL (the Web app URL ending in /exec) in Project Settings > Script Properties, then run this again.");
    return;
  }
  booksSheet_();   // asks for permission to the sheet now, not on the first book
  Logger.log("Paste this into the launcher's setup, under Book tracker:\n" + url + "?t=" + props.getProperty("BOOKS_TOKEN"));
}
