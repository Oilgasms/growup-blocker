/**
 * Bible READING view for the Grow Up launcher — add-on to your M'Cheyne script.
 * It reuses what that script already has (fetchPassage_, CARSON, SHEET_NAME, toDate_,
 * esc_, listenSpreadsheet_, the NLT_API_KEY property), and renders today's reading as a
 * vintage page that matches the launcher and the workout page.
 *
 * ── How to add it ────────────────────────────────────────────────────────────
 * 1. Open your M'Cheyne Apps Script project (the one with sendTodaysReading / doGet).
 * 2. Files ▸ +  ▸ Script, name it "reading", and paste THIS whole file in. Save.
 * 3. In your EXISTING doGet(e), add ONE line right after the line that computes `key`
 *    (…`const key = …;`):
 *
 *        if (p.v === "read") return readingPage_(key);
 *
 *    So the top of doGet reads:
 *        const key = /^\d{4}-\d{2}-\d{2}$/.test(p.d || "") ? p.d : Utilities.formatDate(new Date(), tz, "yyyy-MM-dd");
 *        if (p.v === "read") return readingPage_(key);     // ← add this line
 *        if (p.v === "brief") return readingBrief_(key);   // ← and this one (TODAY blurb)
 *
 * 4. Deploy ▸ Manage deployments ▸ ✏️ (pencil) ▸ Version: New version ▸ Deploy.
 * 5. Your launcher Bible link is your Listen web-app URL with the token, plus &v=read:
 *        https://script.google.com/.../exec?t=YOUR_TOKEN&v=read
 *    (Run setupListen if you need the token again — it logs the link; just add &v=read.)
 * 6. Sidephone ▸ Grow Up launcher ▸ APPS ▸ setup ▸ Bible reading ▸ paste that link.
 * ─────────────────────────────────────────────────────────────────────────────
 */

function readingPage_(key) {
  var ss = listenSpreadsheet_();
  var sheet = ss.getSheetByName(SHEET_NAME);
  var tz = Session.getScriptTimeZone();
  var apiKey = PropertiesService.getScriptProperties().getProperty("NLT_API_KEY");
  if (!apiKey) return HtmlService.createHtmlOutput("Missing NLT_API_KEY in Script Properties.");

  var rows = sheet.getDataRange().getValues();
  var match = null;
  for (var i = 1; i < rows.length; i++) {
    var dd = toDate_(rows[i][1]);
    if (dd && Utilities.formatDate(dd, tz, "yyyy-MM-dd") === key) { match = rows[i]; break; }
  }
  if (!match) {
    return HtmlService.createHtmlOutput(READ_HEAD +
      '<main><h1>Reading</h1><hr class="redrule"><p class="sub">No reading found for ' + key + '.</p></main></body></html>')
      .setTitle("Reading").addMetaTag("viewport", "width=device-width, initial-scale=1");
  }

  var day = match[0];
  var readings = [
    { label: "Family", ref: match[2] }, { label: "Family", ref: match[4] },
    { label: "Secret", ref: match[6] }, { label: "Secret", ref: match[8] },
  ].filter(function (r) { return r.ref; });

  var prettyDate = Utilities.formatDate(new Date(key + "T12:00:00Z"), "UTC", "EEEE, MMMM d");

  var sections = readings.map(function (r) {
    return '<section class="read"><div class="lab">' + r.label + ' reading</div>' +
      '<div class="ref">' + esc_(String(r.ref)) + '</div>' +
      '<div class="passage">' + fetchPassage_(r.ref, apiKey) + '</div></section>';
  }).join("");

  var carson = readingCarson_(ss, day);

  var html = READ_HEAD +
    '<main><div class="kick">M’CHEYNE · DAY ' + day + '</div>' +
    '<h1>Reading</h1><hr class="redrule"><div class="sub">' + prettyDate + '</div>' +
    sections + carson + '<div class="end"></div></main></body></html>';

  return HtmlService.createHtmlOutput(html)
    .setTitle("Reading – Day " + day)
    .addMetaTag("viewport", "width=device-width, initial-scale=1");
}

function readingCarson_(ss, day) {
  return CARSON.map(function (v) {
    var sh = ss.getSheetByName(v.tab);
    if (!sh) return "";
    var data = sh.getDataRange().getValues();
    var row = null;
    for (var i = 1; i < data.length; i++) {
      if (Number(data[i][0]) === Number(day)) { row = data[i]; break; }
    }
    if (!row) return "";
    var paras = String(row[2]).split(/\n\n/).map(function (p, i) {
      return '<p class="dev' + (i === 0 ? " first" : "") + '">' + esc_(p) + '</p>';
    }).join("");
    return '<div class="sec"><span>FOR THE LOVE OF GOD · D. A. CARSON</span></div>' +
      '<div class="devref">' + esc_(String(row[1])) + ' — ' + esc_(v.title) + '</div>' + paras;
  }).join("");
}

var READ_HEAD =
  '<!DOCTYPE html><html lang="en"><head><meta charset="utf-8">' +
  '<meta name="viewport" content="width=device-width, initial-scale=1">' +
  '<link rel="preconnect" href="https://fonts.googleapis.com">' +
  '<link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>' +
  '<link href="https://fonts.googleapis.com/css2?family=Space+Mono:wght@400;700&family=League+Spartan:wght@800&family=Spectral:ital,wght@0,400;0,500;1,400&display=swap" rel="stylesheet">' +
  '<style>' +
  ':root{--paper:#FFFFFF;--ink:#111111;--mut:#8A8A8A;--line:#D2D2D2;--red:#B23A2B}' +
  '@media (prefers-color-scheme:dark){:root{--paper:#171410;--ink:#ECE5D4;--mut:#8A8370;--line:#363027;--red:#DE6A55}}' +
  '*{box-sizing:border-box;margin:0}html,body{background:var(--paper)}' +
  "body{font-family:'Space Mono',ui-monospace,monospace;color:var(--ink);-webkit-font-smoothing:antialiased}" +
  'main{max-width:620px;margin:0;padding:46px 26px 56px}' +
  '.kick{font-size:12px;letter-spacing:.26em;color:var(--mut)}' +
  "h1{font-family:'League Spartan',Arial,sans-serif;font-weight:800;font-size:clamp(46px,19vw,78px);line-height:.82;letter-spacing:-.03em;text-transform:uppercase;margin:12px 0 0}" +
  '.redrule{border:none;border-top:2.6px solid var(--red);margin:14px 0 6px}' +
  '.sub{font-size:14px;color:var(--mut)}' +
  '.read{margin-top:34px}' +
  '.lab{font-size:11px;letter-spacing:.24em;color:var(--red);font-weight:700;text-transform:uppercase}' +
  ".ref{font-family:'Spectral',Georgia,serif;font-style:italic;font-size:27px;margin:4px 0 12px}" +
  ".passage{font-family:'Spectral',Georgia,serif;font-size:17px;line-height:1.72}" +
  '.passage p{margin:0 0 10px}' +
  ".passage sup{color:var(--red)!important;font-family:'Space Mono',monospace;font-size:10px!important;font-weight:700}" +
  '.sec{display:flex;align-items:center;gap:12px;margin:36px 0 10px}' +
  '.sec span{font-size:11px;letter-spacing:.22em;color:var(--mut)}' +
  '.sec::after{content:"";flex:1;border-top:2.6px solid var(--red)}' +
  ".devref{font-family:'Spectral',Georgia,serif;font-style:italic;color:var(--mut);font-size:14px;margin-bottom:12px}" +
  ".dev{font-family:'Spectral',Georgia,serif;font-size:16.5px;line-height:1.75;margin:0 0 14px}" +
  ".dev.first::first-letter{font-family:'League Spartan',Arial,sans-serif;font-weight:800;font-size:52px;line-height:.8;float:left;margin:6px 10px 0 0;color:var(--red)}" +
  '.end{margin-top:40px;border-top:1.5px dashed var(--line)}' +
  '</style></head><body>';

/** Short JSON for the launcher's TODAY page: {"lines": ["Genesis 1", "Matthew 1", ...]} */
function readingBrief_(key) {
  var sheet = listenSpreadsheet_().getSheetByName(SHEET_NAME);
  var tz = Session.getScriptTimeZone();
  var rows = sheet.getDataRange().getValues();
  var lines = [];
  for (var i = 1; i < rows.length; i++) {
    var dd = toDate_(rows[i][1]);
    if (dd && Utilities.formatDate(dd, tz, "yyyy-MM-dd") === key) {
      lines = [rows[i][2], rows[i][4], rows[i][6], rows[i][8]]
        .filter(function (r) { return r; }).map(function (r) { return String(r); });
      break;
    }
  }
  return ContentService.createTextOutput(JSON.stringify({ lines: lines }))
    .setMimeType(ContentService.MimeType.JSON);
}
