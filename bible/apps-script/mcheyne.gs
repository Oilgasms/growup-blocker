/**
 * M'Cheyne daily email: full Bible text + D. A. Carson "For the Love of God" (Vol. 1 & 2)
 * + real human-narrated audio. Replaces ALL code in your M'Cheyne Apps Script project
 * (the one attached to the BIBLE TRACKER sheet). It includes the launcher's Reading page,
 * so you don't need a separate "reading" file.
 *
 * WHAT CHANGED (Jan 2027)
 *  - Readers come from the BIBLE TRACKER's Readers tab now, not from the code.
 *
 * WHAT CHANGED (Dec 2026)
 *  - The old NLT API (api.nlt.to) shuts down on Jan 1, 2027. The NLT now comes from API.Bible
 *    (American Bible Society), which Tyndale moved it to. Free Starter plan; setup below.
 *    If API.Bible is ever down or not set up, the email falls back to the free Berean Standard
 *    Bible (BSB) from bible.helloao.org, so it never arrives empty.
 *  - "Listen" now plays real people reading the chapters (three narrators to choose from),
 *    not your phone's built-in voice. The narration is the BSB (no free NLT audio exists), so the
 *    wording is a little different from the NLT text. Each reading in the email gets its own ▶ link.
 *  - Other readers are rows on the sheet's Readers tab (Name | Email | Start | Last sent).
 *    Start blank: they get the same day as you, by the sheet's dates. Start a date: they begin
 *    Day 1 on that date, then Day 2, 3... The script fills in Last sent itself.
 *
 * NLT SETUP (API.Bible, about 10 minutes, once)
 *  1. Sign up at https://scripture.api.bible and create an app on the free Starter plan.
 *  2. In the dashboard, add the New Living Translation to your app's Bibles (Starter allows 3).
 *  3. Copy your API key. In Apps Script: Project Settings > Script Properties > Add:
 *       API_BIBLE_KEY  =  your key        (keep it there; don't paste it in emails or chats)
 *  4. Run findNltBible. It finds the NLT on your account and saves its ID (logs what it found).
 *  5. Run testBible: it logs a few NLT passages. If it says "BSB", the NLT isn't working yet.
 *  You can delete the old NLT_API_KEY property after Jan 1.
 *
 * AFTER PASTING THIS IN
 *  1. Add people on the Readers tab. Run sendReadersReading: it sends today's day to anyone on
 *     their own start date who hasn't had today's yet (never twice in a day).
 *  2. Run sendTodaysReading to check your own email still looks right.
 *  3. Run setupDailyTrigger once (it makes two: yours, and an earlier one for readers).
 *  4. Deploy > Manage deployments > pencil > Version: New version > Deploy (so the Listen page and
 *     the launcher's Reading page pick up the new code). The trigger keeps running as before.
 *
 * Carson setup (only if the Carson tabs ever need re-importing; needs Services > Drive API):
 *  1. Make a Google Drive folder named exactly:  Carson Vol 1 PDFs  with the PDF pieces of Volume 1.
 *     Do the same for Volume 2 with a folder named:  Carson Vol 2 PDFs
 *  2. Run importCarsonVol1 (again until it says "saved 365 days"), then importCarsonVol2 the same way.
 *
 * "Listen" link in the email (one-time setup, already done if you had it before):
 *  1. Deploy > New deployment > gear icon > Web app. Execute as: Me. Who has access: Anyone.
 *  2. Project Settings > Script Properties > add LISTEN_URL with the Web app URL (ends in /exec).
 *  3. Run setupListen and open the link it logs.
 *
 * "Reading" page for the Grow Up launcher: your Listen link with &v=read on the end.
 */
  
const SHEET_NAME = "M'Cheyne Plan";
const SEND_HOUR = 5;      // your email (and readers with no start date), in this script's time zone
const SEND_MINUTE = 30;
const READERS_HOUR = 2;   // readers' own-date emails go out earlier: 2am here is 4am Eastern
const READERS_MINUTE = 0;
const SENDER_NAME = "M'Cheyne Daily"; // the name shown as the sender, instead of yours
const READERS_TAB = "Readers"; // Name | Email | Start (blank = same day as you) | Last sent

/** Everyone on the Readers tab: { row, name, email, start ("" or yyyy-MM-dd), last }. */
function readers_(ss, tz) {
  let sh = ss.getSheetByName(READERS_TAB);
  if (!sh) {
    sh = ss.insertSheet(READERS_TAB);
    sh.getRange(1, 1, 1, 4).setValues([["Name", "Email", "Start", "Last sent"]]).setFontWeight("bold");
    sh.setFrozenRows(1);
  }
  const key = v => v instanceof Date ? Utilities.formatDate(v, tz, "yyyy-MM-dd") : String(v || "").trim();
  return sh.getDataRange().getValues().slice(1).map((r, i) => ({
    row: i + 2, name: String(r[0] || "").trim(), email: String(r[1] || "").trim(), start: key(r[2]), last: key(r[3]),
  })).filter(r => /^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(r.email) && !/example\.com$/i.test(r.email));
}

function markSent_(ss, r, todayKey) {
  ss.getSheetByName(READERS_TAB).getRange(r.row, 4).setNumberFormat("@").setValue(todayKey);
}

const BIBLE_API = "https://bible.helloao.org/api";
const AUDIO_API = "https://audio.bible.helloao.org/api";
const TRANSLATION = "BSB";       // Berean Standard Bible
const NARRATOR = "souer";        // default voice for the email links: "souer", "david" or "hays"
const PAGES_PER_PART = 40;          // only used if automatic splitting works
const MAX_RUN_MS = 4.5 * 60 * 1000; // stop before Apps Script's 6-minute limit
  
const API_BIBLE = "https://api.scripture.api.bible/v1";
const API_BIBLE_ABBR = "NLT";      // the translation to find on your API.Bible account
  
const NLT_COPYRIGHT =
  "Scripture quotations are taken from the Holy Bible, New Living Translation, " +
  "copyright © 1996, 2004, 2015 by Tyndale House Foundation. Used by permission of " +
  "Tyndale House Publishers, a Division of Tyndale House Ministries, Carol Stream, " +
  "Illinois 60188. All rights reserved.";
const BSB_COPYRIGHT =
  "Scripture from the Berean Standard Bible (BSB), public domain, via the Free Use Bible API (bible.helloao.org).";
const AUDIO_CREDIT = "Audio: Berean Standard Bible narration, via the Free Use Bible API.";
  
const CARSON = [
  {
    tab: "Carson Vol 1",
    title: "For the Love of God, Vol. 1",
    folder: "Carson Vol 1 PDFs",
    url: "https://media.thegospelcoalition.org/documents/carson/1998_for_the_love_of_God.pdf",
    docIds: [],
  },
  {
    tab: "Carson Vol 2",
    title: "For the Love of God, Vol. 2",
    folder: "Carson Vol 2 PDFs",
    url: "https://media.thegospelcoalition.org/wp-content/uploads/2024/01/08222329/ForTheLoveOfGodVol2.pdf",
    docIds: [],
  },
];
  
/* ============================ DAILY EMAIL ============================ */
  
function sendTodaysReading() {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  PropertiesService.getScriptProperties().setProperty("SHEET_ID", ss.getId());
  const tz = Session.getScriptTimeZone();
  const todayKey = Utilities.formatDate(new Date(), tz, "yyyy-MM-dd");
  const prettyDate = Utilities.formatDate(new Date(), tz, "EEEE, MMMM d");
  const rows = ss.getSheetByName(SHEET_NAME).getDataRange().getValues();
  
  // You, and readers with no start date: the row for today's date.
  const mine = findRow_(rows, todayKey, null, tz);
  if (mine) {
    const same = readers_(ss, tz).filter(r => !r.start);
    sendDay_(ss, mine, [Session.getEffectiveUser().getEmail()].concat(same.map(r => r.email)), prettyDate,
      listenLink_(todayKey, null), true);
    same.forEach(r => markSent_(ss, r, todayKey));
  } else {
    Logger.log("No plan row found for " + todayKey);
  }
  
}
  
/** Readers on their own start date get their own day number. Runs on its own trigger, and is safe
 *  to run by hand: anyone who already had today's email is skipped (the Last sent column). */
function sendReadersReading() {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  PropertiesService.getScriptProperties().setProperty("SHEET_ID", ss.getId());
  const tz = Session.getScriptTimeZone();
  const todayKey = Utilities.formatDate(new Date(), tz, "yyyy-MM-dd");
  const prettyDate = Utilities.formatDate(new Date(), tz, "EEEE, MMMM d");
  const rows = ss.getSheetByName(SHEET_NAME).getDataRange().getValues();
  readers_(ss, tz).forEach(r => {
    if (!/^\d{4}-\d{2}-\d{2}$/.test(r.start) || r.last === todayKey) return;
    const day = daysBetween_(r.start, todayKey) + 1;
    if (day < 1) return; // hasn't started yet
    const row = findRow_(rows, null, day, tz);
    if (!row) return; // finished the plan
    try {
      sendDay_(ss, row, [r.email], prettyDate, listenLink_(todayKey, day), false);
      markSent_(ss, r, todayKey);
      Logger.log("Sent Day " + day + " to " + (r.name || r.email) + ".");
    } catch (e) {
      Logger.log("Couldn't send to " + r.email + ": " + e.message);
    }
  });
}
  
/** A preview: sends Day 1 now to readers whose start date is still ahead, so they see what's coming. */
function sendReaderTest() {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  PropertiesService.getScriptProperties().setProperty("SHEET_ID", ss.getId());
  const tz = Session.getScriptTimeZone();
  const rows = ss.getSheetByName(SHEET_NAME).getDataRange().getValues();
  const row = findRow_(rows, null, 1, tz);
  const todayKey = Utilities.formatDate(new Date(), tz, "yyyy-MM-dd");
  readers_(ss, tz).forEach(r => {
    if (!/^\d{4}-\d{2}-\d{2}$/.test(r.start) || daysBetween_(r.start, todayKey) >= 0) return;
    const s = r.start.split("-");
    const startPretty = Utilities.formatDate(new Date(+s[0], s[1] - 1, +s[2]), tz, "EEEE, MMMM d");
    sendDay_(ss, row, [r.email], startPretty, listenLink_(todayKey, 1), false);
    Logger.log("Sent Day 1 to " + r.email + ".");
  });
}
  
function sendDay_(ss, row, to, prettyDate, listenLink, showTracker) {
  const day = row[0];
  const readings = readingsOf_(row);
  resetUsed_();
  const listenButton = listenLink ?
    '<p style="margin:14px 0 4px"><a href="' + listenLink + '" style="display:inline-block;background:#2b5d8a;color:#ffffff;' +
    'text-decoration:none;padding:10px 18px;border-radius:6px;font-family:Arial,sans-serif;font-size:15px">' +
    "▶ Listen to today’s reading</a></p>" : "";
  
  const subject = "M'Cheyne Day " + day + " – " + readings.map(r => r.ref).join(" · ");
  
  const sections = readings.map(r =>
    '<div style="margin:28px 0;padding-top:12px;border-top:2px solid #ddd">' +
    '<div style="color:#888;font-size:12px;letter-spacing:1px;text-transform:uppercase">' +
    r.label + " reading</div>" +
    '<div style="font-size:22px;font-weight:bold;margin:2px 0 4px">' + esc_(String(r.ref)) + "</div>" +
    audioLinks_(r.ref) +
    fetchPassage_(r.ref) + "</div>"
  ).join("");
  
  const carson = carsonSection_(ss, day);
  
  const html =
    '<div style="font-family:Georgia,serif;max-width:620px;margin:auto;line-height:1.65;font-size:16px;color:#222">' +
    "<h2 style='margin-bottom:0'>M'Cheyne – Day " + day + "</h2>" +
    "<p style='color:#666;margin-top:2px'>" + prettyDate + "</p>" + listenButton +
    (Number(day) === 1 && !showTracker ?
      '<p style="font-size:15px;color:#555">Robert Murray M’Cheyne’s plan takes you through the New Testament and Psalms ' +
      "twice and the rest of the Bible once in a year: four chapters a day, two “family” and two “secret” (personal). " +
      "Fall behind? Just pick up with today’s readings.</p>" : "") +
    sections + carson +
    (showTracker ? '<p style="margin-top:32px"><a href="' + ss.getUrl() + '">Open tracker</a></p>' : "") +
    '<p style="color:#888;font-size:11px;line-height:1.4">' + creditLine_() + " " + AUDIO_CREDIT +
    (carson ? " Devotional commentary: D. A. Carson, For the Love of God, Vols. 1 and 2 (Crossway), " +
      "made freely available by The Gospel Coalition." : "") +
    "</p>" + USED_.fums.join("") + "</div>";
  
  const text =
    "M'Cheyne – Day " + day + " (" + prettyDate + ")\n\n" +
    readings.map(r => r.label + ": " + r.ref).join("\n") +
    (listenLink ? "\n\nListen: " + listenLink : "") +
    "\n\nThis email is best viewed in HTML.\n\n" + creditLine_();
  
  MailApp.sendEmail({ to: to.join(","), subject: subject, body: text, htmlBody: html, name: SENDER_NAME });
}
  
function readingsOf_(row) {
  return [
    { label: "Family", ref: row[2] }, { label: "Family", ref: row[4] },
    { label: "Secret", ref: row[6] }, { label: "Secret", ref: row[8] },
  ].filter(r => r.ref);
}
  
/** The plan row for a date ("yyyy-MM-dd"), or for a day number if one is given. */
function findRow_(rows, key, dayNum, tz) {
  for (let i = 1; i < rows.length; i++) {
    if (dayNum) { if (Number(rows[i][0]) === Number(dayNum)) return rows[i]; continue; }
    const d = toDate_(rows[i][1]);
    if (d && Utilities.formatDate(d, tz, "yyyy-MM-dd") === key) return rows[i];
  }
  return null;
}
  
function daysBetween_(a, b) {
  const x = String(a).split("-"), y = String(b).split("-");
  return Math.round((Date.UTC(+y[0], y[1] - 1, +y[2]) - Date.UTC(+x[0], x[1] - 1, +x[2])) / 864e5);
}
  
function listenLink_(dateKey, dayNum) {
  const props = PropertiesService.getScriptProperties();
  const url = props.getProperty("LISTEN_URL"), tok = props.getProperty("LISTEN_TOKEN");
  if (!url || !tok) return "";
  return url + (url.indexOf("?") < 0 ? "?" : "&") + "t=" + encodeURIComponent(tok) + "&d=" + dateKey +
    (dayNum ? "&day=" + dayNum : "");
}
  
/* ============================ BIBLE TEXT (free BSB) ============================ */
  
const BOOKS_ = ("GEN Genesis|EXO Exodus|LEV Leviticus|NUM Numbers|DEU Deuteronomy|JOS Joshua|JDG Judges|RUT Ruth|" +
  "1SA 1 Samuel|2SA 2 Samuel|1KI 1 Kings|2KI 2 Kings|1CH 1 Chronicles|2CH 2 Chronicles|EZR Ezra|NEH Nehemiah|" +
  "EST Esther|JOB Job|PSA Psalms|PSA Psalm|PRO Proverbs|ECC Ecclesiastes|SNG Song of Solomon|SNG Song of Songs|" +
  "ISA Isaiah|JER Jeremiah|LAM Lamentations|EZK Ezekiel|DAN Daniel|HOS Hosea|JOL Joel|AMO Amos|OBA Obadiah|" +
  "JON Jonah|MIC Micah|NAM Nahum|HAB Habakkuk|ZEP Zephaniah|HAG Haggai|ZEC Zechariah|MAL Malachi|MAT Matthew|" +
  "MRK Mark|LUK Luke|JHN John|ACT Acts|ROM Romans|1CO 1 Corinthians|2CO 2 Corinthians|GAL Galatians|" +
  "EPH Ephesians|PHP Philippians|COL Colossians|1TH 1 Thessalonians|2TH 2 Thessalonians|1TI 1 Timothy|" +
  "2TI 2 Timothy|TIT Titus|PHM Philemon|HEB Hebrews|JAS James|1PE 1 Peter|2PE 2 Peter|1JN 1 John|2JN 2 John|" +
  "3JN 3 John|JUD Jude|REV Revelation").split("|").reduce((m, s) => {
    m[s.slice(4).toLowerCase()] = s.slice(0, 3); return m;
  }, {});
  
/** "Jeremiah 36, 45" -> ["Jeremiah 36", "Jeremiah 45"] */
function splitRefs_(ref) {
  const parts = String(ref).split(",").map(s => s.trim()).filter(Boolean);
  const out = [];
  let book = "";
  parts.forEach((p, i) => {
    const m = p.match(/^((?:[1-3]\s)?[A-Za-z ]+?)\s+\d/);
    if (m) book = m[1];
    out.push(/^\d/.test(p) && i > 0 ? book + " " + p : p);
  });
  return out;
}
  
/** "Deuteronomy 27-28:19" -> {book, id:"DEU", parts:[{ch:27},{ch:28,to:19}]} */
function parseRef_(ref) {
  const m = String(ref).trim().replace(/[–—]/g, "-").match(/^((?:[1-3]\s*)?[A-Za-z][A-Za-z ]*?)\s+(\d[\d:\-\s]*)$/);
  if (!m) throw new Error("Can't read the reference '" + ref + "'");
  const book = m[1].replace(/\s+/g, " ").trim();
  const id = BOOKS_[book.toLowerCase()];
  if (!id) throw new Error("Unknown book '" + book + "'");
  const r = m[2].replace(/\s+/g, "").match(/^(\d+)(?::(\d+))?(?:-(\d+)(?::(\d+))?)?$/);
  if (!r) throw new Error("Can't read the chapters in '" + ref + "'");
  const c1 = +r[1], v1 = r[2] ? +r[2] : null, x = r[3] ? +r[3] : null, v2 = r[4] ? +r[4] : null;
  const parts = [];
  if (v1 && x && !v2) {
    parts.push({ ch: c1, from: v1, to: x });                 // 6:12-42
  } else {
    const endCh = x || c1;                                     // 9-10, 27-28:19, 9:8-10:4
    for (let ch = c1; ch <= endCh; ch++) {
      parts.push({ ch: ch, from: ch === c1 ? v1 : null, to: ch === endCh ? v2 : null });
    }
    if (v1 && !x) parts[0].to = v1;                            // a single verse: 3:16
  }
  return { book: book, id: id, parts: parts };
}
  
const CHAPTER_CACHE_ = {};
function chapter_(id, ch) {
  const k = id + "/" + ch;
  if (CHAPTER_CACHE_[k]) return CHAPTER_CACHE_[k];
  const url = BIBLE_API + "/" + TRANSLATION + "/" + id + "/" + ch + ".json";
  let resp;
  for (let tries = 0; tries < 3; tries++) {
    resp = UrlFetchApp.fetch(url, { muteHttpExceptions: true });
    if (resp.getResponseCode() === 200) break;
    Utilities.sleep(800 * (tries + 1));
  }
  if (resp.getResponseCode() !== 200) throw new Error("Bible API error " + resp.getResponseCode() + " for " + k);
  return (CHAPTER_CACHE_[k] = JSON.parse(resp.getContentText()).chapter);
}
  
/** HTML for a reading like "Psalms 119:1-24" or "Jeremiah 36, 45": NLT if set up, else BSB. */
function fetchPassage_(ref) {
  const key = PropertiesService.getScriptProperties().getProperty("API_BIBLE_KEY");
  return splitRefs_(ref).map(r => {
    let p;
    try { p = parseRef_(r); } catch (e) {
      Logger.log(e.message);
      return '<p style="color:#b00">Couldn\'t load ' + esc_(r) + ".</p>";
    }
    if (key) {
      try { const h = nltHtml_(p, key); USED_.nlt = true; return h; }
      catch (e) { Logger.log("API.Bible: " + e.message + " (using the BSB for " + r + ")"); }
    }
    try { const h = bsbHtml_(p); USED_.bsb = true; return h; }
    catch (e) {
      Logger.log("Couldn't load " + r + ": " + e.message);
      return '<p style="color:#b00">Couldn\'t load ' + esc_(r) + ".</p>";
    }
  }).join("");
}
  
function bsbHtml_(p) {
  const multi = p.parts.length > 1;
  return p.parts.map(pt =>
    (multi ? '<p style="font-size:18px;font-weight:bold;margin:18px 0 6px">Chapter ' + pt.ch + "</p>" : "") +
    renderChapter_(chapter_(p.id, pt.ch).content, pt.from, pt.to)).join("");
}
  
/* ---------- which translation(s) this email used, for the credit line ---------- */
let USED_ = { nlt: false, bsb: false, fums: [] };
function resetUsed_() { USED_ = { nlt: false, bsb: false, fums: [] }; }
function creditLine_() {
  if (USED_.nlt && USED_.bsb) return NLT_COPYRIGHT + " Some passages: " + BSB_COPYRIGHT;
  return USED_.bsb ? BSB_COPYRIGHT : NLT_COPYRIGHT;
}
  
/* ============================ NLT TEXT (API.Bible) ============================ */
  
/** Finds the NLT on your API.Bible account, saves its ID, and logs every English Bible you can use. */
function findNltBible() {
  const key = PropertiesService.getScriptProperties().getProperty("API_BIBLE_KEY");
  if (!key) { Logger.log("Add API_BIBLE_KEY in Project Settings > Script Properties first."); return; }
  const list = apiBibleJson_("/bibles?language=eng", key).data || [];
  list.forEach(b => Logger.log(b.id + "  " + b.abbreviationLocal + "  " + b.nameLocal));
  const nlt = list.filter(b => [b.abbreviation, b.abbreviationLocal].some(a => String(a).toUpperCase() === API_BIBLE_ABBR))[0];
  if (!nlt) {
    Logger.log("No " + API_BIBLE_ABBR + " on your account yet. Add the New Living Translation to your app in the " +
      "API.Bible dashboard (it can take a little while to be approved), then run this again.");
    return;
  }
  PropertiesService.getScriptProperties().setProperty("API_BIBLE_ID", nlt.id);
  Logger.log("Found it: " + nlt.nameLocal + " (" + nlt.id + "). Saved. Now run testBible.");
}
  
function bibleId_(key) {
  const props = PropertiesService.getScriptProperties();
  let id = props.getProperty("API_BIBLE_ID");
  if (id) return id;
  findNltBible();
  id = props.getProperty("API_BIBLE_ID");
  if (!id) throw new Error("no " + API_BIBLE_ABBR + " on this API.Bible account (run findNltBible)");
  return id;
}
  
/** GET an API.Bible path and return the parsed JSON (throws on errors). */
function apiBibleJson_(path, key) {
  const resp = UrlFetchApp.fetch(API_BIBLE + path, { headers: { "api-key": key }, muteHttpExceptions: true });
  const code = resp.getResponseCode();
  if (code !== 200) {
    const why = code === 401 ? "the API key wasn't accepted" : code === 403 ? "this Bible isn't licensed on your app yet" :
      code === 429 ? "the monthly limit was reached" : "error " + code;
    throw new Error(why + " (" + path + "): " + resp.getContentText().slice(0, 200));
  }
  return JSON.parse(resp.getContentText());
}
  
/** One API.Bible chapter or passage: {content, copyright, fums}, cached for 6 hours to save calls. */
function apiBiblePassage_(path, key) {
  const cache = CacheService.getScriptCache();
  const ck = "AB_" + path.replace(/[^\w.\-]/g, "_").slice(0, 200);
  const hit = cache.get(ck);
  if (hit) { try { return JSON.parse(hit); } catch (e) {} }
  const j = apiBibleJson_(path, key);
  const out = { content: (j.data && j.data.content) || "", copyright: (j.data && j.data.copyright) || "",
    fums: (j.meta && j.meta.fumsNoScript) || "" };
  if (!out.content) throw new Error("empty passage (" + path + ")");
  try { const s = JSON.stringify(out); if (s.length < 95000) cache.put(ck, s, 6 * 3600); } catch (e) {}
  return out;
}
  
/** NLT HTML for a parsed reference. Whole chapters use /chapters, verse ranges use /passages. */
function nltHtml_(p, key) {
  const bible = bibleId_(key);
  const q = "content-type=html&include-notes=false&include-titles=true&include-verse-numbers=true&include-verse-spans=false";
  const hasVerses = p.parts.some(x => x.from || x.to);
  const last = p.parts[p.parts.length - 1], first = p.parts[0];
  let calls;
  if (!hasVerses || !last.to) {
    const multi = p.parts.length > 1;
    calls = p.parts.map(pt => ({
      path: "/bibles/" + bible + "/chapters/" + p.id + "." + pt.ch + "?" + q + "&include-chapter-numbers=false",
      head: multi ? pt.ch : null, from: pt.from, to: pt.to,
    }));
  } else {
    const cross = first.ch !== last.ch;
    calls = [{ path: "/bibles/" + bible + "/passages/" + p.id + "." + first.ch + "." + (first.from || 1) + "-" +
      p.id + "." + last.ch + "." + last.to + "?" + q + "&include-chapter-numbers=" + cross }];
  }
  return calls.map(c => {
    const r = apiBiblePassage_(c.path, key);
    if (r.fums && USED_.fums.indexOf(r.fums) < 0) USED_.fums.push(r.fums);
    return (c.head ? '<p style="font-size:18px;font-weight:bold;margin:18px 0 6px">Chapter ' + c.head + "</p>" : "") +
      cleanApiBible_(r.content);
  }).join("");
}
  
/** API.Bible's HTML (USX classes like p, q1, s1, v) -> the same look as the email's other text. */
function cleanApiBible_(html) {
  let h = String(html);
  h = h.replace(/<span[^>]*\bclass="v"[^>]*>\s*(\d+)\s*<\/span>/g, '<sup style="color:#999;font-size:11px">$1</sup>&nbsp;');
  h = h.replace(/<p[^>]*\bclass="c"[^>]*>\s*(\d+)\s*<\/p>/g, '<p style="font-size:18px;font-weight:bold;margin:18px 0 6px">Chapter $1</p>');
  h = h.replace(/<\/?span\b[^>]*>/g, "");
  h = h.replace(/<(p|div|h\d)\b([^>]*)>/g, (m, tag, attrs) => {
    if (/\bstyle=/.test(attrs)) return m; // already styled above
    const cls = ((attrs.match(/class="([^"]*)"/) || [])[1] || "").split(/\s+/)[0];
    let style = "margin:0 0 10px";
    let q = cls.match(/^(?:q|pi|li)(\d?)$/);
    if (q) style = "margin:0 0 2px " + (16 * (Number(q[1]) || 1)) + "px";
    else if (/^(?:s\d?|ms\d?|qa|sp|sr|cl)$/.test(cls) || /^h\d$/.test(tag)) style = "font-weight:bold;font-style:italic;margin:16px 0 4px";
    else if (/^(?:r|mr)$/.test(cls)) style = "color:#999;font-size:13px;margin:0 0 6px";
    else if (/^(?:d|qc)$/.test(cls)) style = "font-style:italic;margin:0 0 8px";
    else if (cls === "b") style = "margin:0 0 8px";
    return "<" + (/^h\d$/.test(tag) ? "p" : tag) + ' style="' + style + '">';
  });
  return h.replace(/<\/h\d>/g, "</p>");
}
  
function flat_(a) {
  return (a || []).map(x => typeof x === "string" ? x : (x && x.text) || "").join(" ").replace(/\s+/g, " ").trim();
}
  
/** One chapter's JSON content -> HTML (verses from..to; null means the whole chapter). */
function renderChapter_(content, from, to) {
  let out = "", open = false, heads = [], vn = null;
  const inRange = n => (!from || n >= from) && (!to || n <= to);
  const close = () => { if (open) { out += "</p>"; open = false; } };
  const openP = () => { if (!open) { out += '<p style="margin:0 0 10px">'; open = true; } };
  const num = () => {
    if (vn == null) return "";
    const s = '<sup style="color:#999;font-size:11px">' + vn + "</sup>&nbsp;";
    vn = null; return s;
  };
  const head = t => '<p style="font-weight:bold;font-style:italic;margin:16px 0 4px">' + esc_(t) + "</p>";
  content.forEach(item => {
    if (item.type === "heading" || item.type === "hebrew_subtitle") { const t = flat_(item.content); if (t) heads.push(t); return; }
    if (item.type === "line_break") { close(); return; }
    if (item.type !== "verse") return;
    if (!inRange(item.number)) { heads = []; return; }
    if (heads.length) { close(); heads.forEach(h => { out += head(h); }); heads = []; }
    vn = item.number;
    (item.content || []).forEach(c => {
      if (typeof c === "string") { openP(); out += num() + esc_(c) + " "; }
      else if (c.lineBreak) close();
      else if (c.heading) { close(); out += head(c.heading); }
      else if (c.text != null) {
        if (c.poem) { close(); out += '<div style="margin:0 0 2px ' + (Number(c.poem) * 16) + 'px">' + num() + esc_(c.text) + "</div>"; }
        else { openP(); out += num() + (c.descriptive ? "<em>" + esc_(c.text) + "</em>" : esc_(c.text)) + " "; }
      }
      // footnote markers ({noteId}) are left out
    });
  });
  close();
  return out;
}
  
/** The chapters of a reading, for audio: [{name:"Psalm 119", id:"PSA", ch:119, partial:true}] */
function chaptersOf_(ref) {
  const out = [];
  splitRefs_(ref).forEach(r => {
    try {
      const p = parseRef_(r);
      const name = p.id === "PSA" ? "Psalm" : p.book;
      p.parts.forEach(pt => out.push({ name: name + " " + pt.ch, id: p.id, ch: pt.ch, partial: !!(pt.from || pt.to) }));
    } catch (e) { Logger.log(e.message); }
  });
  return out;
}
  
function audioUrl_(id, ch, voice) {
  return AUDIO_API + "/" + TRANSLATION + "/" + id + "/" + ch + "/audio/" + (voice || NARRATOR) + ".mp3";
}
  
/** Small "▶ Listen" link(s) under a reading's title in the email. */
function audioLinks_(ref) {
  const chs = chaptersOf_(ref);
  if (!chs.length) return "";
  const a = (c, label) => '<a href="' + audioUrl_(c.id, c.ch) + '" style="color:#2b5d8a;text-decoration:none">' + label + "</a>";
  const links = chs.length === 1 ? a(chs[0], "▶ Listen") :
    "▶ Listen: " + chs.map(c => a(c, c.name.replace(/^.* /, "ch. "))).join(" · ");
  return '<div style="font-family:Arial,sans-serif;font-size:13px;margin:0 0 12px">' + links +
    (chs.some(c => c.partial) ? ' <span style="color:#999">(audio is the whole chapter)</span>' : "") + "</div>";
}
  
function toDate_(v) {
  if (v instanceof Date) return v;
  if (!v) return null;
  const d = new Date(v);
  return isNaN(d) ? null : d;
}
  
/* ============================ CARSON: EMAIL SIDE ============================ */
  
function carsonSection_(ss, day) {
  return CARSON.map(v => {
    const sh = ss.getSheetByName(v.tab);
    if (!sh) return "";
    const data = sh.getDataRange().getValues();
    let row = null;
    for (let i = 1; i < data.length; i++) {
      if (Number(data[i][0]) === Number(day)) { row = data[i]; break; }
    }
    if (!row) return "";
    const paras = String(row[2]).split(/\n\n/).map((p, i) =>
      '<p style="margin:0 0 12px">' + (i === 0 ? boldLead_(esc_(p)) : esc_(p)) + "</p>").join("");
    return '<div style="margin:36px 0 0;padding-top:12px;border-top:2px solid #ddd">' +
      '<div style="color:#888;font-size:12px;letter-spacing:1px;text-transform:uppercase">D. A. Carson</div>' +
      '<div style="font-size:18px;font-weight:bold;margin:2px 0 2px">' + v.title + "</div>" +
      '<div style="color:#888;font-size:13px;margin-bottom:10px">' + esc_(String(row[1])) + "</div>" +
      paras + "</div>";
  }).join("");
}
  
function esc_(s) {
  return String(s).replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;");
}
  
function boldLead_(s) {
  return s.replace(/^((?:[A-Z0-9’'“”"\-—,.:;()]+\s+){2,})/, "<strong>$1</strong>");
}
  
/* ============================ CARSON: ONE-TIME IMPORT ============================ */
  
async function importCarsonVol1() { await importCarsonVolume_(CARSON[0]); }
async function importCarsonVol2() { await importCarsonVolume_(CARSON[1]); }
  
async function importCarsonVolume_(v) {
  let text;
  if (v.docIds && v.docIds.length) {
    text = v.docIds.map(id => DocumentApp.openById(id).getBody().getText()).join("\n");
  } else {
    text = await convertPdfInParts_(v);
    if (text === null) return; // ran out of time; run again
  }
  saveCarson_(v, text);
}
  
/** Natural sort so "part 2" comes before "part 10". */
function naturalCompare_(a, b) {
  const ax = a.match(/\d+|\D+/g) || [], bx = b.match(/\d+|\D+/g) || [];
  for (let i = 0; i < Math.min(ax.length, bx.length); i++) {
    const x = ax[i], y = bx[i];
    if (/^\d+$/.test(x) && /^\d+$/.test(y)) { if (Number(x) !== Number(y)) return Number(x) - Number(y); }
    else if (x !== y) return x < y ? -1 : 1;
  }
  return ax.length - bx.length;
}
  
/** PDF pieces you put in a Drive folder named v.folder (or null if there's no such folder). */
function folderPdfs_(v) {
  const it = DriveApp.getFoldersByName(v.folder);
  if (!it.hasNext()) return null;
  const files = [];
  const fi = it.next().getFiles();
  while (fi.hasNext()) {
    const f = fi.next();
    if (f.getMimeType() === MimeType.PDF) files.push(f);
  }
  if (!files.length) return null;
  files.sort((a, b) => naturalCompare_(a.getName(), b.getName()));
  return files;
}
  
/** Converts each PDF piece to a Google Doc (one at a time, resumable) and returns all the text.
 *  Returns null if it had to stop early (run the function again to continue). */
async function convertPdfInParts_(v) {
  const start = Date.now();
  let jobs;
  const files = folderPdfs_(v);
  if (files) {
    jobs = files.map(f => ({ name: v.tab + " conv " + f.getName(), blob: async () => f.getBlob() }));
    Logger.log("Using " + files.length + " PDF pieces from your Drive folder '" + v.folder + "'.");
  } else {
    jobs = await autoSplitJobs_(v);
  }
  
  for (let p = 0; p < jobs.length; p++) {
    if (findDocId_(jobs[p].name)) continue; // converted on an earlier run
    if (Date.now() - start > MAX_RUN_MS) {
      Logger.log("Converted pieces so far are saved. Run again to continue (stopped before piece " + (p + 1) + " of " + jobs.length + ").");
      return null;
    }
    const blob = (await jobs[p].blob()).setContentType("application/pdf");
    const created = Drive.Files.create({ name: jobs[p].name, mimeType: MimeType.GOOGLE_DOCS }, blob, { ocrLanguage: "en" });
    PropertiesService.getScriptProperties().setProperty("doc:" + jobs[p].name, created.id); // remember it (Drive search can lag)
    Logger.log("Converted piece " + (p + 1) + " of " + jobs.length + ".");
  }
  
  let text = "";
  const ids = [];
  for (let p = 0; p < jobs.length; p++) {
    const id = findDocId_(jobs[p].name);
    if (!id) throw new Error("Couldn't find the converted Doc for piece " + (p + 1) + ". Run again.");
    ids.push(id);
    text += DocumentApp.openById(id).getBody().getText() + "\n";
  }
  ids.forEach(id => { try { DriveApp.getFileById(id).setTrashed(true); } catch (e) {} }); // tidy up temporary Docs
  jobs.forEach(j => PropertiesService.getScriptProperties().deleteProperty("doc:" + j.name));
  return text;
}
  
/** Finds a converted Doc by its remembered ID, falling back to a Drive name search. */
function findDocId_(name) {
  const id = PropertiesService.getScriptProperties().getProperty("doc:" + name);
  if (id) {
    try { DriveApp.getFileById(id); return id; } catch (e) {}
  }
  const it = DriveApp.getFilesByName(name);
  return it.hasNext() ? it.next().getId() : null;
}
  
/** Tries to split the PDF automatically. Many PDFs are locked so this can fail; then use the folder method. */
async function autoSplitJobs_(v) {
  try {
    const resp = UrlFetchApp.fetch(v.url, { muteHttpExceptions: true });
    if (resp.getResponseCode() !== 200) throw new Error("download failed, HTTP " + resp.getResponseCode());
    const srcBytes = new Uint8Array(resp.getBlob().getBytes());
    loadPdfLib_();
    const src = await PDFLib.PDFDocument.load(srcBytes, { ignoreEncryption: true });
    const total = src.getPageCount();
    const parts = Math.ceil(total / PAGES_PER_PART);
    Logger.log(v.tab + ": " + total + " pages -> " + parts + " parts.");
    const jobs = [];
    for (let p = 0; p < parts; p++) {
      jobs.push({
        name: v.tab + " conv part " + (p < 9 ? "0" : "") + (p + 1),
        blob: async () => {
          const out = await PDFLib.PDFDocument.create();
          const idx = [];
          for (let i = p * PAGES_PER_PART; i < Math.min(total, (p + 1) * PAGES_PER_PART); i++) idx.push(i);
          const pages = await out.copyPages(src, idx);
          pages.forEach(pg => out.addPage(pg));
          const bytes = await out.save();
          const signed = Array.from(new Int8Array(bytes.buffer, bytes.byteOffset, bytes.length));
          return Utilities.newBlob(signed, "application/pdf", "piece.pdf");
        },
      });
    }
    return jobs;
  } catch (e) {
    throw new Error("Automatic splitting didn't work for this PDF (" + e.message + "). " +
      "Please use the folder method: put PDF pieces of this volume in a Drive folder named '" + v.folder + "', then run this again.");
  }
}
  
function loadPdfLib_() {
  if (typeof PDFLib !== "undefined") return;
  const code = UrlFetchApp.fetch("https://cdn.jsdelivr.net/npm/pdf-lib@1.17.1/dist/pdf-lib.min.js").getContentText()
    .replace(/setTimeout\(.*?,.*?(\d*?)\)/g, "Utilities.sleep($1);return t();");
  eval(code);
}
  
function saveCarson_(v, text) {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  Logger.log("Extracted " + text.length + " characters.");
  
  const planKeys = loadPlanKeys_(ss);
  const entries = parseCarson_(text);
  Logger.log("Found " + entries.length + " daily entries (expected 365).");
  
  const rows = [];
  const seen = {};
  let unmatched = 0;
  entries.forEach((e, i) => {
    let day = planKeys[refsKey_(e.refs)];
    if (!day && entries.length === 365) day = i + 1;
    if (!day || seen[day]) { unmatched++; return; }
    seen[day] = true;
    rows.push([day, e.refs, e.text]);
  });
  rows.sort((a, b) => a[0] - b[0]);
  
  const sh = ss.getSheetByName(v.tab) || ss.insertSheet(v.tab);
  sh.clear();
  sh.getRange(1, 1, 1, 3).setValues([["Day", "Readings", "Commentary"]]);
  if (rows.length) sh.getRange(2, 1, rows.length, 3).setValues(rows);
  
  Logger.log(v.title + ": saved " + rows.length + " days to tab '" + v.tab + "'; " + unmatched + " entries unmatched.");
}
  
function loadPlanKeys_(ss) {
  const rows = ss.getSheetByName(SHEET_NAME).getDataRange().getValues();
  const map = {};
  for (let i = 1; i < rows.length; i++) {
    const k = refsKey_([rows[i][2], rows[i][4], rows[i][6], rows[i][8]].join(";"));
    if (rows[i][0] !== "" && !map[k]) map[k] = Number(rows[i][0]);
  }
  return map;
}
  
function refsKey_(refs) {
  return String(refs).split(";").map(p => {
    p = p.trim().toLowerCase().replace(/[—–]/g, "-")
      .replace(/song of (songs|solomon)/, "song").replace(/^psalms/, "psalm");
    const m = p.match(/^((?:[1-3]\s?)?[a-z]+)(?:\s+(\d+))?/);
    return m ? m[1].replace(/\s/g, "") + " " + (m[2] || "1") : p;
  }).join("|");
}
  
const MONTH_LINE = /^(?:JANUARY|FEBRUARY|MARCH|APRIL|MAY|JUNE|JULY|AUGUST|SEPTEMBER|OCTOBER|NOVEMBER|DECEMBER)\s+\d{1,2}$/i;
const NOISE_LINE = /^(?:l|I|\d{1,3}|[ivxl]{1,6})$/;
  
function isRefs_(s) {
  if (s.length < 12 || s.length > 140) return false;
  const parts = s.split(";");
  if (parts.length !== 4) return false;
  return parts.every(p => {
    p = p.trim();
    return p.length < 45 && /^(?:[1-3]\s?)?[A-Z][A-Za-z]*(?:\s(?:of\s)?[A-Z][a-z]+)?\s*(?:\d+|$)/.test(p);
  });
}
  
function parseCarson_(text) {
  const lines = text.replace(/\u000b/g, "\n").split(/\r?\n/).map(s => s.trim());
  // The books have the odd typo in a heading (e.g. "Isaiah 42: Revelation 12" with a colon
  // instead of a semicolon). Only for spotting headings, treat ": <BookName>" as a separator.
  const fixSep_ = s => s.replace(/:\s+(?=(?:[1-3]\s?)?[A-Z][a-z])/g, "; ");
  const starts = [];
  for (let i = 0; i < lines.length; i++) {
    const L = fixSep_(lines[i]);
    const semis = (L.match(/;/g) || []).length;
    if (isRefs_(L)) {
      starts.push({ refs: L, from: i + 1 });
    } else if (semis >= 1 && semis < 3 && i + 1 < lines.length && isRefs_(L + " " + fixSep_(lines[i + 1]))) {
      starts.push({ refs: L + " " + fixSep_(lines[i + 1]), from: i + 2 });
      i++;
    }
  }
  return starts.map((s, k) => {
    const last = k === starts.length - 1;
    const end = last ? Math.min(lines.length, s.from + 90) : starts[k + 1].from - 1;
    let body = lines.slice(s.from, end);
    if (last) {
      const cut = body.findIndex(l => /^(INDEX|Index|NOTES|Notes)\b/.test(l));
      if (cut !== -1) body = body.slice(0, cut);
    }
    return { refs: s.refs, text: toParagraphs_(body).join("\n\n") };
  });
}
  
function toParagraphs_(lines) {
  const clean = lines.filter(l => l === "" || (!MONTH_LINE.test(l) && !NOISE_LINE.test(l)));
  const maxLen = Math.min(200, Math.max.apply(null, clean.map(l => l.length).concat([40])));
  const paras = [];
  let cur = "", prev = "";
  clean.forEach(l => {
    if (l === "") { if (cur) paras.push(cur); cur = ""; prev = ""; return; }
    if (!cur) {
      cur = l;
    } else {
      const endsSentence = /[.?!”"')\]]$/.test(prev);
      if (endsSentence && prev.length < maxLen * 0.8) { paras.push(cur); cur = l; }
      else cur += (/[-—]$/.test(prev) ? "" : " ") + l;
    }
    prev = l;
  });
  if (cur) paras.push(cur);
  return paras;
}
  
/* ============================ LISTEN PAGE (narrated audio) ============================ */
  
/**
 * The "▶ Listen" link in the email opens this page (a Google Apps Script web app). It plays the
 * day's chapters one after another, read by real narrators, with Carson's entry below to read along.
 * The launcher's Bible "Reading" page shares this same front door: add &v=read to the link.
 */
function doGet(e) {
  const props = PropertiesService.getScriptProperties();
  const p = (e && e.parameter) || {};
  const tok = props.getProperty("LISTEN_TOKEN");
  if (!tok || p.t !== tok) return HtmlService.createHtmlOutput("This link isn't valid. Use the Listen link from the email.");
  const tz = Session.getScriptTimeZone();
  const key = /^\d{4}-\d{2}-\d{2}$/.test(p.d || "") ? p.d : Utilities.formatDate(new Date(), tz, "yyyy-MM-dd");
  const dayNum = /^\d+$/.test(p.day || "") ? Number(p.day) : null;
  if (p.v === "read") return readingPage_(key, dayNum);
  if (p.v === "brief") return readingBrief_(key);
  if (p.v === "days") return readingDays_(key, Number(p.n) || 14);
  let data;
  try { data = listenData_(key, dayNum); }
  catch (err) { return HtmlService.createHtmlOutput("Couldn't load the reading: " + esc_(String(err.message || err))); }
  if (!data) return HtmlService.createHtmlOutput("No M'Cheyne reading found for " + esc_(key) + ".");
  const json = JSON.stringify(data).replace(/</g, "\\u003c").replace(/\u2028/g, "\\u2028").replace(/\u2029/g, "\\u2029");
  return HtmlService.createHtmlOutput(LISTEN_PAGE.replace("__DATA__", function () { return json; }))
    .setTitle("M'Cheyne Day " + data.day)
    .addMetaTag("viewport", "width=device-width, initial-scale=1");
}
  
function listenSpreadsheet_() {
  const id = PropertiesService.getScriptProperties().getProperty("SHEET_ID");
  return id ? SpreadsheetApp.openById(id) : SpreadsheetApp.getActiveSpreadsheet();
}
  
/** Everything the Listen page needs for one day: the chapters to play and Carson's entry. */
function listenData_(key, dayNum) {
  const ss = listenSpreadsheet_();
  const tz = Session.getScriptTimeZone();
  const rows = ss.getSheetByName(SHEET_NAME).getDataRange().getValues();
  const match = findRow_(rows, key, dayNum, tz);
  if (!match) return null;
  const day = match[0];
  
  const tracks = [];
  readingsOf_(match).forEach(r => {
    chaptersOf_(r.ref).forEach(c => tracks.push({ label: r.label + " reading", ref: String(r.ref), name: c.name, id: c.id, ch: c.ch, partial: c.partial }));
  });
  
  const carson = [];
  CARSON.forEach(v => {
    const sh = ss.getSheetByName(v.tab);
    if (!sh) return;
    const data = sh.getDataRange().getValues();
    for (let i = 1; i < data.length; i++) {
      if (Number(data[i][0]) !== Number(day)) continue;
      const paras = String(data[i][2]).split(/\n\n/).map(s => s.replace(/\s+/g, " ").trim()).filter(Boolean);
      if (paras.length) carson.push({ title: v.title, sub: String(data[i][1] || ""), paras: paras });
      break;
    }
  });
  
  return {
    day: day, tr: TRANSLATION, audio: AUDIO_API, voice: NARRATOR,
    date: Utilities.formatDate(new Date(key + "T12:00:00Z"), "UTC", "EEEE, MMMM d"),
    tracks: tracks, carson: carson,
  };
}
  
/** Run once after you've deployed the web app and added LISTEN_URL (see the header). */
function setupListen() {
  const props = PropertiesService.getScriptProperties();
  if (!props.getProperty("LISTEN_TOKEN")) props.setProperty("LISTEN_TOKEN", Utilities.getUuid().replace(/-/g, ""));
  const url = props.getProperty("LISTEN_URL");
  if (!url) { Logger.log("Add LISTEN_URL (the Web app URL ending in /exec) in Project Settings > Script Properties, then run this again."); return; }
  if (!/\/exec$/.test(url)) Logger.log("Heads up: LISTEN_URL should end in /exec.");
  props.setProperty("SHEET_ID", SpreadsheetApp.getActiveSpreadsheet().getId());
  const key = Utilities.formatDate(new Date(), Session.getScriptTimeZone(), "yyyy-MM-dd");
  Logger.log("Done. Open this link to try it:\n" + url + "?t=" + props.getProperty("LISTEN_TOKEN") + "&d=" + key);
  Logger.log("Bible reading page for the launcher (add &v=read):\n" +
    url + "?t=" + props.getProperty("LISTEN_TOKEN") + "&v=read");
}
  
/** Loads today's reading the way the Listen page does and logs a summary (nothing is sent). */
function testListen() {
  const key = Utilities.formatDate(new Date(), Session.getScriptTimeZone(), "yyyy-MM-dd");
  const d = listenData_(key, null);
  if (!d) { Logger.log("No reading found for " + key); return; }
  d.tracks.forEach(t => Logger.log(t.label + " – " + t.name + ": " + audioUrl_(t.id, t.ch)));
  d.carson.forEach(c => Logger.log("Carson – " + c.title + ": " + c.paras.length + " paragraphs"));
}
  
const LISTEN_PAGE = String.raw`<!DOCTYPE html>
<html><head><meta charset="utf-8">
<style>
:root{--bg:#fbfaf7;--fg:#222;--mut:#777;--acc:#2b5d8a;--hl:#fff3c4;--line:#e3e0d8}
@media (prefers-color-scheme:dark){:root{--bg:#1c1c1e;--fg:#e8e6e1;--mut:#9a9a9a;--acc:#7db3e6;--hl:#4a4320;--line:#3a3a3c}}
*{box-sizing:border-box}
body{margin:0;background:var(--bg);color:var(--fg);font-family:Georgia,serif;line-height:1.6;font-size:18px}
#bar{position:sticky;top:0;background:var(--bg);border-bottom:1px solid var(--line);padding:10px 14px;z-index:5}
#bar .row{display:flex;gap:8px;align-items:center;flex-wrap:wrap;max-width:680px;margin:0 auto 6px}
button{font:inherit;font-family:Arial,sans-serif;font-size:16px;border:1px solid var(--line);background:transparent;color:var(--fg);border-radius:8px;padding:8px 12px;cursor:pointer}
#play{background:var(--acc);color:#fff;border-color:var(--acc);flex:1;font-weight:bold}
select{font-family:Arial,sans-serif;font-size:14px;background:transparent;color:var(--fg);border:1px solid var(--line);border-radius:6px;padding:5px}
label{font-family:Arial,sans-serif;font-size:14px;color:var(--mut)}
audio{width:100%;max-width:680px;display:block;margin:4px auto 0;height:36px}
#status{font-family:Arial,sans-serif;font-size:13px;color:var(--mut);max-width:680px;margin:4px auto 0}
main{max-width:680px;margin:0 auto;padding:6px 18px 90px}
h1{font-size:24px;margin:18px 0 0}
.date{color:var(--mut);margin:0 0 14px}
.trk{display:flex;gap:12px;align-items:baseline;padding:10px 8px;border-bottom:1px solid var(--line);cursor:pointer;border-radius:6px}
.trk .lab{font-family:Arial,sans-serif;font-size:11px;letter-spacing:1px;text-transform:uppercase;color:var(--mut);min-width:118px}
.trk .nm{font-size:19px}
.trk .note{font-family:Arial,sans-serif;font-size:12px;color:var(--mut)}
.trk.now{background:var(--hl)}
.sec{margin-top:34px;padding-top:10px;border-top:2px solid var(--line)}
.sec .lab{font-family:Arial,sans-serif;font-size:12px;letter-spacing:1px;text-transform:uppercase;color:var(--mut)}
h2{font-size:21px;margin:2px 0 2px}
.sub{color:var(--mut);font-size:14px;margin-bottom:10px;font-style:italic}
p{margin:0 0 12px}
</style></head>
<body>
<div id="bar">
  <div class="row"><button id="prev" title="Previous chapter">&#9198;</button><button id="play">&#9654; Play</button><button id="next" title="Next chapter">&#9197;</button></div>
  <div class="row">
    <label>Speed <select id="rate"><option>0.8</option><option>0.9</option><option selected>1</option><option>1.1</option><option>1.25</option><option>1.5</option><option>1.75</option></select></label>
    <label>Narrator <select id="voice"><option value="souer">Bob Souer</option><option value="david">David</option><option value="hays">Hays</option></select></label>
    <label><input type="checkbox" id="carson" checked> Show Carson</label>
  </div>
  <div id="note" style="font-family:Arial,sans-serif;font-size:12px;color:var(--mut);max-width:680px;margin:0 auto 4px">Narration: Berean Standard Bible (free), so the wording differs a little from the NLT.</div>
  <audio id="a" preload="none" controls></audio>
  <div id="status">Tap Play to start, or tap a chapter to start there.</div>
</div>
<main id="main"></main>
<script>
var DATA = __DATA__;
(function(){
var $ = function(id){ return document.getElementById(id); };
var a = $('a'), cur = 0, seekTo = null, rows = [];
var prefs = {rate:'1', voice: DATA.voice || 'souer', carson:true};
try { var s = localStorage.getItem('mcheyne_audio'); if (s) { var p = JSON.parse(s); for (var k in p) prefs[k] = p[k]; } } catch(e){}
function savePrefs(){ try { localStorage.setItem('mcheyne_audio', JSON.stringify(prefs)); } catch(e){} }
  
var main = $('main');
var h1 = document.createElement('h1'); h1.textContent = 'M\u2019Cheyne \u2013 Day ' + DATA.day; main.appendChild(h1);
var dt = document.createElement('div'); dt.className = 'date'; dt.textContent = DATA.date; main.appendChild(dt);
DATA.tracks.forEach(function(t, i){
  var r = document.createElement('div'); r.className = 'trk';
  var l = document.createElement('span'); l.className = 'lab'; l.textContent = t.label; r.appendChild(l);
  var n = document.createElement('span'); n.className = 'nm'; n.textContent = t.name; r.appendChild(n);
  if (t.partial) { var o = document.createElement('span'); o.className = 'note'; o.textContent = 'today: ' + t.ref.replace(/^.*?(\d)/, '$1') + ' \u00b7 audio is the whole chapter'; r.appendChild(o); }
  r.onclick = function(){ playAt(i); };
  main.appendChild(r); rows.push(r);
});
var carsonBoxes = [];
(DATA.carson || []).forEach(function(c){
  var d = document.createElement('div'); d.className = 'sec';
  var l = document.createElement('div'); l.className = 'lab'; l.textContent = 'D. A. Carson \u00b7 read along'; d.appendChild(l);
  var h = document.createElement('h2'); h.textContent = c.title; d.appendChild(h);
  if (c.sub) { var sb = document.createElement('div'); sb.className = 'sub'; sb.textContent = c.sub; d.appendChild(sb); }
  c.paras.forEach(function(t){ var p = document.createElement('p'); p.textContent = t; d.appendChild(p); });
  main.appendChild(d); carsonBoxes.push(d);
});
function showCarson(){ carsonBoxes.forEach(function(d){ d.style.display = prefs.carson ? '' : 'none'; }); }
  
function src(t){ return DATA.audio + '/' + DATA.tr + '/' + t.id + '/' + t.ch + '/audio/' + prefs.voice + '.mp3'; }
function mark(i){
  rows.forEach(function(r, j){ r.classList.toggle('now', j === i); });
  if (rows[i]) try { rows[i].scrollIntoView({block:'nearest', behavior:'smooth'}); } catch(e){}
  var t = DATA.tracks[i];
  $('status').textContent = t ? ('Chapter ' + (i + 1) + ' of ' + DATA.tracks.length + ' \u00b7 ' + t.name) : '';
  if (t && 'mediaSession' in navigator) try { navigator.mediaSession.metadata = new MediaMetadata({ title: t.name, artist: 'M\u2019Cheyne Day ' + DATA.day, album: t.label }); } catch(e){}
}
function playAt(i){
  if (i >= DATA.tracks.length) { cur = 0; mark(-1); $('status').textContent = 'Finished. Well done.'; btn(); return; }
  if (i < 0) i = 0;
  cur = i; a.src = src(DATA.tracks[i]); a.playbackRate = parseFloat(prefs.rate) || 1;
  var pr = a.play(); if (pr && pr.catch) pr.catch(function(){});
  mark(i);
}
function btn(){ $('play').innerHTML = a.paused ? '&#9654; Play' : '&#9208; Pause'; }
a.addEventListener('play', btn); a.addEventListener('pause', btn);
a.addEventListener('loadedmetadata', function(){ a.playbackRate = parseFloat(prefs.rate) || 1; if (seekTo != null) { try { a.currentTime = seekTo; } catch(e){} seekTo = null; } });
a.addEventListener('ended', function(){ playAt(cur + 1); });
a.addEventListener('error', function(){
  var t = DATA.tracks[cur];
  $('status').textContent = 'Couldn\u2019t load the audio for ' + (t ? t.name : 'this chapter') + '. Skipping\u2026';
  setTimeout(function(){ playAt(cur + 1); }, 1500);
});
if ('mediaSession' in navigator) try {
  navigator.mediaSession.setActionHandler('previoustrack', function(){ playAt(cur - 1); });
  navigator.mediaSession.setActionHandler('nexttrack', function(){ playAt(cur + 1); });
} catch(e){}
  
$('play').onclick = function(){ if (!a.src) playAt(cur); else if (a.paused) a.play(); else a.pause(); };
$('prev').onclick = function(){ if (a.src && a.currentTime > 5) { a.currentTime = 0; return; } playAt(cur - 1); };
$('next').onclick = function(){ playAt(cur + 1); };
$('rate').value = prefs.rate; $('voice').value = prefs.voice; $('carson').checked = !!prefs.carson; showCarson();
$('rate').onchange = function(){ prefs.rate = this.value; savePrefs(); a.playbackRate = parseFloat(this.value) || 1; };
$('voice').onchange = function(){
  prefs.voice = this.value; savePrefs();
  if (a.src) { var was = !a.paused; seekTo = a.currentTime; a.src = src(DATA.tracks[cur]); if (was) { var pr = a.play(); if (pr && pr.catch) pr.catch(function(){}); } }
};
$('carson').onchange = function(){ prefs.carson = this.checked; savePrefs(); showCarson(); };
})();
</script></body></html>`;
  
/* ============================ READING PAGE (vintage receipt, for the launcher) ============================ */
  
/**
 * Bible READING view for the Grow Up launcher. Reached through the same doGet by adding &v=read.
 */
function readingPage_(key, dayNum) {
  var ss = listenSpreadsheet_();
  var tz = Session.getScriptTimeZone();
  var rows = ss.getSheetByName(SHEET_NAME).getDataRange().getValues();
  var match = findRow_(rows, key, dayNum, tz);
  if (!match) {
    return HtmlService.createHtmlOutput(READ_HEAD +
      '<main><h1>Reading</h1><hr class="redrule"><div class="sub">No reading found for ' + esc_(key) + '.</div></main></body></html>')
      .setTitle("Reading").addMetaTag("viewport", "width=device-width, initial-scale=1");
  }
  
  var day = match[0];
  var readings = readingsOf_(match);
  resetUsed_();
  var prettyDate = Utilities.formatDate(new Date(key + "T12:00:00Z"), "UTC", "EEEE, MMMM d");
  
  var sections = readings.map(function (r) {
    return '<section class="read"><div class="lab">' + esc_(r.label) + ' reading</div>' +
      '<div class="ref">' + esc_(String(r.ref)) + '</div>' +
      '<div class="passage">' + fetchPassage_(r.ref) + '</div></section>';
  }).join("");
  
  var carson = readingCarson_(ss, day);
  
  var html = READ_HEAD +
    '<main><div class="kick">M’CHEYNE · DAY ' + esc_(String(day)) + '</div>' +
    '<h1>Reading</h1><hr class="redrule"><div class="sub">' + esc_(prettyDate) + '</div>' +
    sections + carson + '<div class="end"></div><p class="sub" style="margin-top:14px;font-size:11px">' +
    esc_(creditLine_()) + '</p>' + USED_.fums.join("") + '</main></body></html>';
  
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
  
/* ============================ SETUP ============================ */
  
/** Checks the text source: logs a few passages and whether each came from the NLT or the BSB. */
function testBible() {
  ["John 3:16", "Psalms 119:1-24", "Deuteronomy 27-28:19", "Jeremiah 36, 45"].forEach(r => {
    resetUsed_();
    const t = fetchPassage_(r).replace(/<[^>]+>/g, " ").replace(/&nbsp;/g, " ").replace(/\s+/g, " ").trim();
    Logger.log((USED_.nlt ? "NLT" : "BSB") + " | " + r + ": " + t.slice(0, 140));
  });
}
  
/** Run once (and again if you change the send times): your email at SEND_HOUR, readers' at READERS_HOUR. */
function setupDailyTrigger() {
  ScriptApp.getProjectTriggers().forEach(t => {
    if (/^(sendTodaysReading|sendReadersReading)$/.test(t.getHandlerFunction())) ScriptApp.deleteTrigger(t);
  });
  ScriptApp.newTrigger("sendTodaysReading").timeBased().everyDays(1)
    .atHour(SEND_HOUR).nearMinute(SEND_MINUTE).create();
  ScriptApp.newTrigger("sendReadersReading").timeBased().everyDays(1)
    .atHour(READERS_HOUR).nearMinute(READERS_MINUTE).create();
  Logger.log("Your email: about " + SEND_HOUR + ":" + ("0" + SEND_MINUTE).slice(-2) + ". READERS: about " +
    READERS_HOUR + ":" + ("0" + READERS_MINUTE).slice(-2) + " (" + Session.getScriptTimeZone() + ").");
}
  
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
  
/* ============ LAUNCHER: BIBLE TOOL (next 14 days + Carson, for the phone) ============ */
function readingDays_(key, n) {
  n = Math.max(1, Math.min(n, 31));
  const ss = listenSpreadsheet_();
  const tz = Session.getScriptTimeZone();
  const rows = ss.getSheetByName(SHEET_NAME).getDataRange().getValues();
  const byDate = {};
  for (let i = 1; i < rows.length; i++) {
    const d = toDate_(rows[i][1]);
    if (d) byDate[Utilities.formatDate(d, tz, "yyyy-MM-dd")] = rows[i];
  }
  const carson = CARSON.map(v => {
    const sh = ss.getSheetByName(v.tab);
    const map = {};
    if (sh) sh.getDataRange().getValues().slice(1).forEach(r => { if (r[0] !== "") map[Number(r[0])] = r; });
    return { title: v.title, map: map };
  });
  const start = new Date(key + "T12:00:00Z").getTime();
  const days = [];
  for (let i = 0; i < n; i++) {
    const k = Utilities.formatDate(new Date(start + i * 86400000), "UTC", "yyyy-MM-dd");
    const row = byDate[k];
    if (!row) continue;
    const day = Number(row[0]);
    days.push({
      date: k, day: day,
      lines: [row[2], row[4], row[6], row[8]].filter(r => r).map(r => String(r)),
      carson: carson.filter(c => c.map[day]).map(c => ({
        title: c.title, sub: String(c.map[day][1] || ""),
        paras: String(c.map[day][2]).split(/\n\n/).map(s => s.replace(/\s+/g, " ").trim()).filter(Boolean),
      })),
    });
  }
  return ContentService.createTextOutput(JSON.stringify({ days: days })).setMimeType(ContentService.MimeType.JSON);
}
  