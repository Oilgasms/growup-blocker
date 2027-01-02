/**
 * THE MORNING PAPER (Google Apps Script version)
 * One finite email a day instead of endless feeds. Runs inside your own Google account,
 * sends from your own Gmail. No passwords, keys or 2-step verification needed.
 *
 * SETUP (once, on a computer):
 *   1. Go to script.google.com and click "New project". Name it "Morning Paper".
 *   2. Delete what's in the editor, paste this whole file in, and press Save (the disk icon).
 *   3. Project Settings (gear icon, left): set Time zone to "(GMT-07:00) Whitehorse".
 *   4. Back in the editor, pick "setup" in the function dropdown at the top and press Run.
 *      Google asks for permission: Review permissions, choose your account. If it says
 *      "Google hasn't verified this app": Advanced, then "Go to Morning Paper (unsafe)".
 *      (It's "unverified" only because you wrote it yourself; it's your own script.)
 *      setup() schedules the daily paper and sends today's edition straight away.
 *
 * REDDIT: Reddit blocks requests from Google's and GitHub's servers. If you get Reddit API keys,
 * put them in Project Settings > Script Properties as REDDIT_CLIENT_ID and REDDIT_CLIENT_SECRET
 * (not in this file) and the Reddit sections will start working.
 *
 * To change what's in it, edit CONFIG below and Save. To send one now: run "sendPaperNow".
 * To stop it: run "stopPaper".
 *
 * ON YOUR PHONE (the Grow Up launcher's "news brief"): Deploy > New deployment > type "Web app",
 * Execute as "Me", Who has access "Anyone" > Deploy, and copy the Web app URL into the launcher's
 * setup, "News brief" link. It shows this morning's paper, and the top 3 front-page headlines
 * appear under "news brief" on the TODAY page. (The paper has your newsletters in it: to lock the
 * link, add a Script Property TOKEN = any secret word, then end the URL with ?token=that-word.)
 * After pasting a new version of this file: Deploy > Manage deployments > pencil > Version
 * "New version" > Deploy. The link stays the same.
 */

const CONFIG = {
  title: 'The Morning Paper',
  sendTo: '',            // blank = your own Gmail address. Or put another address in quotes.
  sendHour: 7,           // Google runs daily jobs within a window; 7 + nearMinute 50 lands ~7:35-8:05.
  sendMinute: 50,

  weather: { place: 'Whitehorse', latitude: 60.7212, longitude: -135.0568 },

  nhlTeam: 'EDM',

  // Reddit blocks Google's servers, so Reddit comes in through its Daily Digest email instead
  // (see redditDigest below). These direct sections only work if you add Reddit API keys.
  reddit: [],

  // Clickable headlines with a short summary. "section" is where they go in the paper.
  // sinceHours: everything published in that many hours (instead of a fixed count).
  headlines: [
    // mix: stories from feeds in the same section are interleaved, each tagged with its source.
    { name: 'The New York Times', section: 'Front Page', feed: 'https://rss.nytimes.com/services/xml/rss/nyt/HomePage.xml', count: 5, lead: true, mix: true },
    { name: 'CBC News', section: 'Front Page', feed: 'https://www.cbc.ca/webfeed/rss/rss-topstories', count: 4, mix: true },
    // Yukon News also carries other B.C./Alberta papers' stories, tagged "Regional News": skip those.
    // onlyNew: a story is shown once, so slow news days don't repeat yesterday's headlines.
    { name: 'Yukon News', section: 'The North', feed: 'https://www.yukon-news.com/feed/', count: 5, skipCategories: ['Regional News'], onlyNew: true },
    // CBC North covers Yukon, N.W.T. and Nunavut: keep only stories that mention Yukon places.
    { name: 'CBC North', section: 'The North', feed: 'https://www.cbc.ca/webfeed/rss/rss-canada-north', count: 5, onlyNew: true,
      mustMention: ['Yukon', 'Whitehorse', 'Dawson', 'Watson Lake', 'Haines Junction', 'Carcross', 'Carmacks',
        'Faro', 'Mayo', 'Old Crow', 'Teslin', 'Ross River', 'Pelly Crossing', 'Beaver Creek', 'Klondike',
        'Tagish', 'Atlin', 'Skagway', 'Alaska Highway', 'Kluane', 'Burwash', 'Destruction Bay', 'Keno'] },
    // The Times' own top opinion pieces, in its order.
    { name: 'The New York Times', section: 'Opinion', feed: 'https://rss.nytimes.com/services/xml/rss/nyt/Opinion.xml', count: 4 },
  ],

  // Newsletters you get by email (all Substacks, including The Line): each new issue in your
  // Gmail goes into the paper, then gets the label "Morning Paper" (and is archived, if archive
  // is true) so it's only included once and your inbox stays quiet. Find them under that label.
  emailNewsletters: {
    title: 'Newsletters',
    // Substack's own sign-in codes, receipts and account emails are left out.
    search: '(from:substack.com OR from:readtheline.ca) -subject:"verification code" -subject:"sign in"' +
        ' -subject:"receipt" -subject:"payment" -subject:"password"',
    archive: true,
    maxPerPaper: 25,       // all of them: every issue that's arrived since the last paper
    asHeadlines: true,     // clickable headline + opening line, not the whole issue
  },

  // Reddit's Daily Digest email: same treatment, with its pictures shown full-width.
  redditDigest: {
    title: 'Reddit',
    search: 'from:redditmail.com',
    archive: true,
    maxPerPaper: 2,
    bigImages: true,
  },

  // Newsletters by web feed (only works for sites that don't block Google's servers;
  // Substack does, which is why the email route above exists).
  newsletters: [],

  // THE FRIDAY READER: on Thursday afternoon, an email with about 20 of the week's best essays
  // from your newsletters (long ones, not paywalled, at most 2 per writer). Press "keep" on 7.
  // Friday late morning, those 7 arrive as one PDF to print: one essay a day, Saturday to Friday.
  // Turn it on by running setupReader once (and after changing the days or times here).
  reader: {
    title: 'The Friday Reader',
    shortlistDay: 'THURSDAY', shortlistHour: 16,
    printDay: 'FRIDAY', printHour: 11,
    shortlist: 20,       // how many to choose from
    keep: 7,             // one a day
    minWords: 1200,      // shorter posts aren't essays
    maxWords: 12000,     // longer ones are books
    perWriter: 2,
    // Writers who go to the top of the list when they post (matched against the email's sender name,
    // which is the writer or the newsletter's name). Their paid-only posts are still left out.
    favourites: ['Kingsnorth', 'Abbey of Misrule', 'Libresco', 'Other Feminisms', 'Dougald', 'Writing Home',
      'Sacasas', 'Convivial Society', 'Karlsson', 'Escaping Flatland', 'After Babel', 'Haidt', 'Crawford', 'Archedelia',
      'Gurwinder', 'The Prism', 'Sarris', 'Mostly Water', 'Arnade', 'Celine Nguyen', 'personal canon',
      'Henry Oliver', 'Common Reader', 'Gioia', 'Honest Broker', 'Justin E. H. Smith', 'Hinternet', 'Ian Leslie', 'Ruffian',
      'Erik Hoel', 'Intrinsic Perspective', 'Mastroianni', 'Experimental History', 'Sam Kriss', 'Numb at the Lodge',
      'Anne Helen Petersen', 'Culture Study', 'Haley Nahman', 'Maybe Baby'],
    // Leave these out of the shortlist (roundups, podcasts, link posts...): words in the title.
    skipTitles: ['links', 'roundup', 'round-up', 'podcast', 'episode', 'open thread', 'giveaway', 'announcement', 'sale', 'discount'],
  },

  // Order of sections in the paper.
  sections: ['Front Page', 'The North', 'Sports', 'Opinion', 'Newsletters', 'Reddit'],
};

// ======================================================================= entry points
function setup() {
  stopPaper();
  ScriptApp.newTrigger('dailyPaper').timeBased()
      .atHour(CONFIG.sendHour).nearMinute(CONFIG.sendMinute).everyDays(1)
      .inTimezone(Session.getScriptTimeZone()).create();
  Logger.log('Scheduled daily at about %s:%s (%s).', CONFIG.sendHour, CONFIG.sendMinute, Session.getScriptTimeZone());
  sendPaperNow();
}

function stopPaper() {
  ScriptApp.getProjectTriggers()
      .filter(function (t) { return t.getHandlerFunction() === 'dailyPaper'; })
      .forEach(function (t) { ScriptApp.deleteTrigger(t); });
}

function dailyPaper() { sendPaperNow(); }

function sendPaperNow() {
  const page = buildPaper();
  const to = CONFIG.sendTo || Session.getEffectiveUser().getEmail();
  const subject = CONFIG.title + ': ' + fmt(new Date(), 'EEE MMM d');
  GmailApp.sendEmail(to, subject, toText(page), { htmlBody: page, name: CONFIG.title });
  commitSeen();
  fileNewsletterEmails();
  savePaper(page);
  PropertiesService.getScriptProperties().setProperty('edition', String(EDITION.n));
  Logger.log('Sent to %s. Problems: %s', to, PROBLEMS.length ? PROBLEMS.join('; ') : 'none');
}

/**
 * For trying out changes: sends a paper that includes the last 2 days of newsletters even if
 * they were already in a paper, and changes nothing (no filing, no "seen" stories, no edition).
 */
function sendTestPaper() {
  TEST_MODE.on = true;
  try {
    const page = buildPaper();
    const to = CONFIG.sendTo || Session.getEffectiveUser().getEmail();
    GmailApp.sendEmail(to, CONFIG.title + ' (test): ' + fmt(new Date(), 'EEE MMM d'), toText(page),
        { htmlBody: page, name: CONFIG.title });
    Logger.log('Test paper sent to %s. Problems: %s', to, PROBLEMS.length ? PROBLEMS.join('; ') : 'none');
  } finally {
    TEST_MODE.on = false;
  }
}

/**
 * Troubleshooting: run this and read the Execution log. It shows what Gmail finds for the
 * newsletter and Reddit searches, step by step, without sending or filing anything.
 */
function checkEmails() {
  Logger.log('This script runs in: %s', Session.getEffectiveUser().getEmail());
  paperLabel();
  [CONFIG.emailNewsletters, CONFIG.redditDigest].forEach(function (cfg) {
    if (!cfg) return;
    [
      ['Any time (incl. Trash)', 'in:anywhere (' + cfg.search + ')'],
      ['Last 7 days', 'in:anywhere (' + cfg.search + ') newer_than:7d'],
      ['Last 7 days, not yet in a paper', 'in:anywhere (' + cfg.search + ') newer_than:7d -label:' + PAPER_LABEL.toLowerCase().replace(/ /g, '-')],
    ].forEach(function (q) {
      const found = GmailApp.search(q[1], 0, 5);
      Logger.log('%s | %s: %s found', cfg.title, q[0], found.length === 5 ? '5+' : String(found.length));
      if (q[0] === 'Last 7 days') {
        found.forEach(function (t) {
          Logger.log('    %s | %s | %s%s', fmt(t.getLastMessageDate(), 'MMM d'), t.getMessages()[0].getFrom(),
              t.getFirstMessageSubject(), t.isInTrash() ? '  (in Trash)' : '');
        });
      }
    });
  });
}

/** Builds the paper and logs a text version, without emailing. Handy for testing. */
function previewPaper() {
  Logger.log(toText(buildPaper()));
  Logger.log('Problems: %s', PROBLEMS.length ? PROBLEMS.join('; ') : 'none');
}

// ======================================================================= on the phone
/**
 * The web app: this morning's paper as a page, or with ?v=brief the top front-page headlines
 * as {"lines":[...]} for the launcher's TODAY page. Uses the paper saved when it was sent;
 * if today's hasn't gone out yet, builds one (without marking anything as used).
 */
function doGet(e) {
  const p = (e && e.parameter) || {};
  const token = PropertiesService.getScriptProperties().getProperty('TOKEN');
  if (token && p.token !== token) return HtmlService.createHtmlOutput('Not this one.');
  if (p.essay || p.v === 'essays') return readerGet(p);
  if (p.v === 'brief') {
    let lines = savedHeadlines();
    if (!lines) {
      buildPaper();
      lines = FRONT.slice(0, 3);
    }
    return ContentService.createTextOutput(JSON.stringify({ lines: lines }))
        .setMimeType(ContentService.MimeType.JSON);
  }
  const page = savedPaper() || buildPaper();
  return HtmlService.createHtmlOutput(page)
      .setTitle(CONFIG.title)
      .addMetaTag('viewport', 'width=device-width, initial-scale=1');
}

/** Keep today's paper (gzipped, split into pieces small enough for Script Properties). */
function savePaper(page) {
  const props = PropertiesService.getScriptProperties();
  const old = Number(props.getProperty('paper_n') || 0);
  for (let i = 0; i < old; i++) props.deleteProperty('paper_' + i);
  const packed = Utilities.base64Encode(Utilities.gzip(Utilities.newBlob(page, 'text/html', 'paper.html')).getBytes());
  const out = { paper_day: fmt(new Date(), 'yyyy-MM-dd'), paper_n: '0', paper_heads: JSON.stringify(FRONT.slice(0, 3)) };
  let n = 0;
  for (let i = 0; i < packed.length; i += 8000) out['paper_' + n++] = packed.slice(i, i + 8000);
  out.paper_n = String(n);
  props.setProperties(out);
}

function savedPaper() {
  const props = PropertiesService.getScriptProperties();
  if (props.getProperty('paper_day') !== fmt(new Date(), 'yyyy-MM-dd')) return null;
  const n = Number(props.getProperty('paper_n') || 0);
  let packed = '';
  for (let i = 0; i < n; i++) packed += props.getProperty('paper_' + i) || '';
  if (!packed) return null;
  try {
    return Utilities.ungzip(Utilities.newBlob(Utilities.base64Decode(packed), 'application/x-gzip')).getDataAsString();
  } catch (err) {
    return null;
  }
}

function savedHeadlines() {
  const props = PropertiesService.getScriptProperties();
  if (props.getProperty('paper_day') !== fmt(new Date(), 'yyyy-MM-dd')) return null;
  try {
    const h = JSON.parse(props.getProperty('paper_heads') || '[]');
    return h.length ? h : null;
  } catch (err) {
    return null;
  }
}

// ======================================================================= helpers
const FRONT = [];            // today's front-page headlines, in the paper's order
const UA = 'MorningPaper/1.0 (personal daily digest)';
const PROBLEMS = [];
const PENDING_SEEN = {};  // feed -> ids to remember once the paper is sent
const PENDING_THREADS = []; // newsletter emails to label/archive once the paper is sent
const EDITION = { n: 1 };    // running issue number, saved once the paper is sent
const TEST_MODE = { on: false };
let NEWSLETTER_BUDGET = 0;   // characters left before Gmail would clip the email

function TZ() { return Session.getScriptTimeZone(); }
function fmt(d, pattern) { return Utilities.formatDate(d, TZ(), pattern); }

function fetchText(url, opts) {
  const o = Object.assign({ muteHttpExceptions: true, headers: { 'User-Agent': UA } }, opts || {});
  let r;
  try { r = UrlFetchApp.fetch(url, o); } catch (e) {  // network hiccup: wait a moment, try once more
    Utilities.sleep(3000);
    r = UrlFetchApp.fetch(url, o);
  }
  const code = r.getResponseCode();
  if (code >= 400) throw new Error('HTTP ' + code + ' from ' + url.split('/')[2]);
  return r.getContentText('UTF-8');
}
function fetchJson(url, opts) { return JSON.parse(fetchText(url, opts)); }

function esc(s) {
  return String(s == null ? '' : s).replace(/&/g, '&amp;').replace(/</g, '&lt;')
      .replace(/>/g, '&gt;').replace(/"/g, '&quot;').replace(/'/g, '&#39;');
}
function unescapeHtml(s) {
  return String(s || '').replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&quot;/g, '"')
      .replace(/&nbsp;/g, ' ')
      .replace(/&#x([0-9a-f]+);/gi, function (_, h) { return String.fromCodePoint(parseInt(h, 16)); })
      .replace(/&#(\d+);/g, function (_, d) { return String.fromCodePoint(Number(d)); })
      .replace(/&amp;/g, '&');
}
/** A headline that opens the article when tapped (plain text if there's no link). */
function link(url, text) {
  if (!/^https?:\/\//.test(url || '')) return esc(text);
  return '<a href="' + esc(url) + '" style="color:#111;text-decoration:none">' + esc(text) + '</a>';
}
function stripTags(s) { return unescapeHtml(String(s || '').replace(/<[^>]+>/g, '')).trim(); }
function shorten(s, n) { return s.length <= n ? s : s.slice(0, n).replace(/\s+\S*$/, '') + '…'; }

// ---- newspaper styles (inline: email apps ignore most stylesheets)
const SERIF = "Georgia,'Times New Roman',Times,serif";
const SANS = "'Helvetica Neue',Arial,sans-serif";

/** Section header: heavy rule above, thin rule below, spaced capitals. */
function section(title, body) {
  return '<table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="margin:30px 0 6px">' +
      '<tr><td style="border-top:3px solid #111;border-bottom:1px solid #111;padding:5px 0;text-align:center;' +
      'font-family:' + SERIF + ';font-size:13px;font-weight:bold;letter-spacing:4px;text-transform:uppercase">' +
      esc(title) + '</td></tr></table>' + body;
}

/** Small label naming the source inside a section ("YUKON NEWS"). */
function kicker(text) {
  return '<p style="margin:14px 0 2px;font-family:' + SANS + ';font-size:10px;font-weight:bold;letter-spacing:1.5px;' +
      'text-transform:uppercase;color:#8a1c1c">' + esc(text) + '</p>';
}

/**
 * One story: picture, source tag, headline, byline, summary, thin rule under it.
 * The lead story gets a full-width photo; others a small one beside the text.
 */
function story(i, big, showSource) {
  let pic = '';
  if (i.image) {
    pic = big
        ? '<img src="' + esc(i.image) + '" alt="" style="display:block;width:100%;height:auto;margin:4px 0 8px">'
        : '<img src="' + esc(i.image) + '" alt="" width="96" style="float:right;width:96px;height:auto;margin:2px 0 4px 10px">';
  }
  return '<div style="padding:8px 0 10px;border-bottom:1px solid #ddd;overflow:hidden">' + pic +
      (showSource && i.source ? '<p style="margin:0 0 2px;font-family:' + SANS + ';font-size:9px;font-weight:bold;' +
          'letter-spacing:1.5px;text-transform:uppercase;color:#8a1c1c">' + esc(i.source) + '</p>' : '') +
      '<p style="margin:0 0 3px;font-family:' + SERIF + ';font-weight:bold;line-height:1.2;font-size:' +
      (big ? '25px' : '18px') + '">' + link(i.link, i.title) + '</p>' +
      (i.author ? '<p style="margin:0 0 3px;font-family:' + SANS + ';font-size:10px;letter-spacing:1px;' +
          'text-transform:uppercase;color:#555">By ' + esc(i.author) + '</p>' : '') +
      (i.summary ? '<p style="margin:0;font-family:' + SERIF + ';font-size:' + (big ? '16px' : '14px') +
          ';line-height:1.4;color:#333">' + esc(stripTags(i.summary)) + '</p>' : '') +
      '</div>';
}

/** Interleave several feeds' stories (A1, B1, A2, B2...), each tagged with its source. */
function mixedStories(lists, lead) {
  const out = [];
  for (let n = 0; lists.some(function (l) { return n < l.length; }); n++) {
    lists.forEach(function (l) { if (n < l.length) out.push(l[n]); });
  }
  if (lead) out.forEach(function (i) { FRONT.push(stripTags(i.title)); });   // the front page, for the phone
  return out.map(function (i, n) { return story(i, lead && n === 0, true); }).join('');
}

function quiet(text) {
  return '<p style="margin:4px 0;font-style:italic;color:#777;font-size:13px">' + esc(text) + '</p>';
}

/** Runs one section; if it fails, the paper still goes out without it. */
function safe(name, fn) {
  try { return fn(); } catch (e) {
    PROBLEMS.push(name + ': ' + e.message);
    Logger.log('%s failed: %s', name, e.stack || e);
    return '';
  }
}

function cleanHtml(raw) {
  return String(raw || '')
      .replace(/<(script|style|iframe|svg|form|button|video|audio|noscript)\b[\s\S]*?<\/\1>/gi, '')
      .replace(/<(script|iframe|input|button|source)\b[^>]*>/gi, '')
      .replace(/\son\w+="[^"]*"/gi, '')
      .replace(/<a[^>]*>\s*(<span[^>]*>)?\s*Read more\s*(<\/span>)?\s*<\/a>/gi, '')
      .replace(/<img /gi, '<img style="max-width:100%;height:auto" ');
}

function ordinal(n) {
  n = Number(n);
  if (!isFinite(n)) return String(n);
  const s = (n % 100 >= 10 && n % 100 <= 20) ? 'th' : ({ 1: 'st', 2: 'nd', 3: 'rd' }[n % 10] || 'th');
  return n + s;
}

// ======================================================================= weather
const WMO = { 0: 'clear', 1: 'mostly clear', 2: 'partly cloudy', 3: 'cloudy', 45: 'foggy', 48: 'icy fog',
  51: 'light drizzle', 53: 'drizzle', 55: 'heavy drizzle', 56: 'freezing drizzle', 57: 'freezing drizzle',
  61: 'light rain', 63: 'rain', 65: 'heavy rain', 66: 'freezing rain', 67: 'freezing rain',
  71: 'light snow', 73: 'snow', 75: 'heavy snow', 77: 'snow grains', 80: 'showers', 81: 'showers',
  82: 'heavy showers', 85: 'snow showers', 86: 'heavy snow showers', 95: 'thunderstorms',
  96: 'thunderstorms with hail', 99: 'thunderstorms with hail' };

function weather() {
  const w = CONFIG.weather;
  const d = fetchJson('https://api.open-meteo.com/v1/forecast?latitude=' + w.latitude + '&longitude=' + w.longitude +
      '&timezone=' + encodeURIComponent(TZ()) +
      '&current=temperature_2m,apparent_temperature,weather_code,wind_speed_10m' +
      '&daily=temperature_2m_max,temperature_2m_min,weather_code,precipitation_probability_max,sunrise,sunset,daylight_duration' +
      '&forecast_days=1');
  const c = d.current, day = d.daily;
  const hi = Math.round(day.temperature_2m_max[0]), lo = Math.round(day.temperature_2m_min[0]);
  const sky = WMO[day.weather_code[0]] || 'mixed';
  const rise = day.sunrise[0].slice(-5), set = day.sunset[0].slice(-5);
  const light = (day.daylight_duration[0] / 3600).toFixed(1);
  const pop = day.precipitation_probability_max[0] || 0;
  // Shown as a strip under the masthead, like a newspaper's weather "ear".
  return '<p style="margin:6px 0 0;text-align:center;font-family:' + SERIF + ';font-size:14px">' +
      '<b>' + esc(w.place) + ' ' + Math.round(c.temperature_2m) + '°C</b> (feels ' + Math.round(c.apparent_temperature) +
      '°), ' + esc(sky) + ' · High ' + hi + '° Low ' + lo + '°' + (pop >= 20 ? ' · ' + pop + '% precip.' : '') + '</p>' +
      '<p style="margin:2px 0 0;text-align:center;font-family:' + SANS + ';font-size:11px;color:#555">' +
      'Sunrise ' + rise + ' · Sunset ' + set + ' · ' + light + ' h of daylight</p>';
}

// ======================================================================= hockey
function teamName(t) {
  const place = (t.placeName || {}).default || '', common = (t.commonName || {}).default || '';
  return (place + ' ' + common).trim() || t.abbrev || '?';
}

function nhl() {
  const abbr = CONFIG.nhlTeam, now = new Date();
  const games = fetchJson('https://api-web.nhle.com/v1/club-schedule-season/' + abbr + '/now').games || [];
  const done = games.filter(function (g) { return g.gameState === 'OFF' || g.gameState === 'FINAL'; });
  const next = games.filter(function (g) { return ['FUT', 'PRE', 'LIVE', 'CRIT'].indexOf(g.gameState) >= 0; });
  let out = '';
  if (done.length) {
    const g = done[done.length - 1];
    const usHome = g.homeTeam.abbrev === abbr;
    const us = usHome ? g.homeTeam : g.awayTeam, them = usHome ? g.awayTeam : g.homeTeam;
    const how = { OT: ' (OT)', SO: ' (shootout)' }[(g.gameOutcome || {}).lastPeriodType] || '';
    out += '<p style="font-family:' + SERIF + ';font-size:19px;font-weight:bold;margin:2px 0 4px">' + (us.score > them.score ? 'Oilers win' : 'Oilers lose') + '</p>' +
        '<p style="font-size:15px;margin:0 0 4px">' +
        esc(teamName(us)) + ' ' + us.score + ', ' + esc(teamName(them)) + ' ' + them.score + how +
        ' <span style="color:#666">(' + fmt(new Date(g.startTimeUTC), 'EEE MMM d') + ')</span></p>';
  }
  if (next.length) {
    const g = next[0], home = g.homeTeam.abbrev === abbr, opp = home ? g.awayTeam : g.homeTeam;
    const when = new Date(g.startTimeUTC);
    const day = fmt(when, 'yyyy-MM-dd') === fmt(now, 'yyyy-MM-dd') ? 'Tonight' : fmt(when, 'EEEE MMM d');
    out += '<p style="margin:4px 0">Next: ' + day + ' ' + (home ? 'vs' : 'at') + ' ' + esc(teamName(opp)) +
        ', ' + fmt(when, 'h:mm a') + '.</p>';
  }
  try {
    const st = fetchJson('https://api-web.nhle.com/v1/standings/now').standings || [];
    st.forEach(function (t) {
      if ((t.teamAbbrev || {}).default === abbr) {
        out += '<p style="margin:4px 0;color:#444">' + t.wins + '-' + t.losses + '-' + t.otLosses + ', ' + t.points +
            ' pts · ' + ordinal(t.divisionSequence) + ' in the ' + esc(t.divisionName) + '</p>';
      }
    });
  } catch (e) { PROBLEMS.push('Standings: ' + e.message); }
  return kicker('Edmonton Oilers') + (out || quiet('No games found.'));
}

// ======================================================================= reddit
function postImage(p) {
  const url = p.url_overridden_by_dest || p.url || '';
  if (/\.(jpe?g|png|gif|webp)(\?|$)/i.test(url)) return url;
  if (p.is_gallery && p.media_metadata) {
    const first = p.media_metadata[Object.keys(p.media_metadata)[0]];
    if (first && first.s && first.s.u) return unescapeHtml(first.s.u);
  }
  const imgs = (p.preview || {}).images || [];
  if (imgs.length && !p.is_video) return unescapeHtml(imgs[0].source.url);
  return null;
}

let REDDIT_TOKEN = null;

/** Reddit data: app keys if you've added them (reliable), otherwise the public address. */
function redditJson(path) {
  const props = PropertiesService.getScriptProperties();
  const id = props.getProperty('REDDIT_CLIENT_ID'), secret = props.getProperty('REDDIT_CLIENT_SECRET');
  if (id && secret) {
    if (!REDDIT_TOKEN) {
      REDDIT_TOKEN = fetchJson('https://www.reddit.com/api/v1/access_token', {
        method: 'post', payload: { grant_type: 'client_credentials' },
        headers: { 'User-Agent': UA, Authorization: 'Basic ' + Utilities.base64Encode(id + ':' + secret) },
      }).access_token;
    }
    return fetchJson('https://oauth.reddit.com' + path, { headers: { 'User-Agent': UA, Authorization: 'bearer ' + REDDIT_TOKEN } });
  }
  return fetchJson('https://www.reddit.com' + path);
}

function redditSub(cfg) {
  const want = cfg.posts || 5, ncom = cfg.comments || 0;
  const data = redditJson('/r/' + cfg.sub + '/top.json?t=day&limit=' + (want * 3) + '&raw_json=1');
  let n = 0, out = '';
  const kids = data.data.children;
  for (let i = 0; i < kids.length && n < want; i++) {
    const p = kids[i].data;
    if (p.stickied || p.is_video || p.over_18) continue;
    const url = p.url_overridden_by_dest || '';
    if (/(youtube\.com|youtu\.be|streamable|v\.redd\.it|tiktok|clips?\.|streamja|gfycat)/i.test(url)) continue;
    n++;
    out += '<p style="margin:16px 0 4px;font-size:16px"><b>' + n + '. ' + link('https://www.reddit.com' + p.permalink, p.title) + '</b> ' +
        '<span style="color:#666;font-size:13px">▲' + (p.score || 0).toLocaleString() + ' · ' +
        (p.num_comments || 0).toLocaleString() + ' comments</span></p>';
    const img = postImage(p);
    if (img) out += '<img src="' + esc(img) + '" alt="" style="max-width:100%;height:auto;border:1px solid #ccc">';
    const text = (p.selftext || '').trim();
    if (text) out += '<p style="margin:4px 0;white-space:pre-wrap">' + esc(shorten(text, 700)) + '</p>';
    if (ncom) {
      try {
        const thread = redditJson('/comments/' + p.id + '.json?limit=' + (ncom + 2) + '&depth=1&sort=top&raw_json=1');
        thread[1].data.children
            .filter(function (c) { return c.kind === 't1' && !c.data.stickied; })
            .slice(0, ncom)
            .forEach(function (c) {
              out += '<p style="margin:4px 0 4px 14px;padding-left:8px;border-left:3px solid #ddd;font-size:14px">' +
                  esc(shorten(c.data.body || '', 400)) + ' <span style="color:#888">— ' + esc(c.data.author) + '</span></p>';
            });
      } catch (e) { PROBLEMS.push('r/' + cfg.sub + ' comments: ' + e.message); }
    }
  }
  const note = cfg.note ? '<p style="color:#666;font-size:13px;margin:0">' + esc(cfg.note) + '</p>' : '';
  return kicker('r/' + cfg.sub) + note + out;
}

// ======================================================================= feeds
function parseFeed(url) {
  const doc = XmlService.parse(fetchText(url));
  const channel = doc.getRootElement().getChild('channel');
  const contentNs = XmlService.getNamespace('content', 'http://purl.org/rss/1.0/modules/content/');
  const dcNs = XmlService.getNamespace('dc', 'http://purl.org/dc/elements/1.1/');
  const mediaNs = XmlService.getNamespace('media', 'http://search.yahoo.com/mrss/');
  return channel.getChildren('item').map(function (it) {
    const pub = it.getChildText('pubDate');
    const enc = it.getChild('encoded', contentNs);
    const by = it.getChild('creator', dcNs);
    return {
      title: it.getChildText('title') || '',
      link: (it.getChildText('link') || '').trim(),
      id: (it.getChildText('guid') || it.getChildText('link') || it.getChildText('title') || '').trim(),
      summary: it.getChildText('description') || '',
      content: enc ? enc.getText() : '',
      author: by ? by.getText() : '',
      categories: it.getChildren('category').map(function (c) { return c.getText().trim(); }),
      image: feedImage(it, mediaNs, (enc ? enc.getText() : '') + ' ' + (it.getChildText('description') || '')),
      when: pub ? new Date(pub) : null,
    };
  });
}

/** Stories/posts already sent are remembered (per feed) so each appears exactly once. */
function seenList(feed) {
  const raw = PropertiesService.getScriptProperties().getProperty('seen:' + feed);
  return raw ? JSON.parse(raw) : null;
}
function commitSeen() {
  const props = PropertiesService.getScriptProperties();
  Object.keys(PENDING_SEEN).forEach(function (feed) {
    props.setProperty('seen:' + feed, JSON.stringify(PENDING_SEEN[feed].slice(0, 60)));
  });
}

/** A story's picture: media:content / media:thumbnail / an image enclosure / the first <img> in its text. */
function feedImage(it, mediaNs, html) {
  const attr = function (el, name) { const a = el && el.getAttribute(name); return a ? a.getValue() : ''; };
  const tries = [it.getChild('content', mediaNs), it.getChild('thumbnail', mediaNs)];
  const encl = it.getChild('enclosure');
  if (encl && /^image\//.test(attr(encl, 'type'))) tries.push(encl);
  for (let i = 0; i < tries.length; i++) {
    const u = attr(tries[i], 'url');
    if (/^https?:/.test(u)) return u;
  }
  const m = String(html).match(/<img[^>]+src=["']([^"']+)["']/i);
  return m && /^https?:/.test(m[1]) ? unescapeHtml(m[1]) : '';
}

function headlines(cfg) {
  const items = headlineItems(cfg);
  if (!items.length) return kicker(cfg.name) + quiet('Nothing new since the last paper.');
  return kicker(cfg.name) + items.map(function (i, n) { return story(i, cfg.lead && n === 0); }).join('');
}

/** The stories a headline feed contributes today, after its filters. */
function headlineItems(cfg) {
  const skip = cfg.skipCategories || [];
  const must = cfg.mustMention ? new RegExp('\\b(' + cfg.mustMention.join('|') + ')\\b', 'i') : null;
  let items = parseFeed(cfg.feed).filter(function (i) {
    if (i.categories.some(function (c) { return skip.indexOf(c) >= 0; })) return false;
    return !must || must.test(i.title + ' ' + stripTags(i.summary));
  });
  if (cfg.onlyNew && !TEST_MODE.on) {
    const seen = seenList(cfg.feed) || [];
    PENDING_SEEN[cfg.feed] = items.map(function (i) { return i.id; }).concat(seen).slice(0, 60);
    items = items.filter(function (i) { return seen.indexOf(i.id) < 0; });
  }
  if (cfg.sinceHours) {
    const cutoff = new Date(Date.now() - cfg.sinceHours * 3600 * 1000);
    items = items.filter(function (i) { return !i.when || isNaN(i.when) || i.when >= cutoff; });
  }
  return items.slice(0, cfg.count || 5).map(function (i) { i.source = cfg.name; return i; });
}

function newsletter(cfg) {
  const items = parseFeed(cfg.feed);
  const seen = seenList(cfg.feed);
  // First run ever: just the newest post, not the whole back catalogue.
  const fresh = seen === null ? items.slice(0, 1)
      : items.filter(function (i) { return seen.indexOf(i.id) < 0; }).slice(0, 5);
  PENDING_SEEN[cfg.feed] = items.map(function (i) { return i.id; });
  if (!fresh.length) return kicker(cfg.name) + quiet('Nothing new since the last paper.');
  return kicker(cfg.name) + (fresh.map(function (i) {
    const by = i.author ? '<span style="color:#666">by ' + esc(i.author) + '</span>' : '';
    const body = i.content ? cleanHtml(i.content) : '<p>' + esc(stripTags(i.summary)) + '</p>';
    return '<h3 style="font-family:Georgia,serif;margin:14px 0 4px">' + link(i.link, i.title) + '</h3>' +
        '<p style="margin:0 0 8px">' + by + '</p><div style="font-size:16px;line-height:1.5">' + body + '</div>';
  }).join('<hr>'));
}

// ======================================================================= newsletters from Gmail
const PAPER_LABEL = 'Morning Paper';

function paperLabel() {
  // Made up front: Gmail searches that mention a label that doesn't exist can come back empty.
  return GmailApp.getUserLabelByName(PAPER_LABEL) || GmailApp.createLabel(PAPER_LABEL);
}

function emailSection(cfg) {
  paperLabel();
  // in:anywhere also looks in Trash: a filter that trashes emails mentioning "subscribe" catches
  // almost every newsletter. Used ones are moved out of Trash and kept under the label.
  const query = TEST_MODE.on
      ? 'in:anywhere (' + cfg.search + ') newer_than:2d'   // test: re-use recent ones, even if already in a paper
      : 'in:anywhere (' + cfg.search + ') newer_than:7d -label:' + PAPER_LABEL.toLowerCase().replace(/ /g, '-');
  const threads = GmailApp.search(query, 0, cfg.maxPerPaper || 5);
  if (!threads.length) return quiet('Nothing new today.');
  // Oldest first, so a series reads in order.
  threads.reverse();
  return threads.map(function (t) {
    PENDING_THREADS.push({ thread: t, archive: cfg.archive });
    const msgs = t.getMessages(), m = msgs[msgs.length - 1];
    const from = m.getFrom().replace(/\s*<[^>]*>\s*$/, '').replace(/"/g, '');
    if (cfg.asHeadlines) {
      const html = m.getBody();
      return story({ title: m.getSubject(), link: findPostLink(html), author: from,
        summary: openingLine(html, m.getSubject()), image: emailImage(html) });
    }
    let body = simplifyEmailHtml(m.getBody(), cfg.bigImages);
    // Gmail cuts off emails over ~100 KB. Once the paper is getting big, later issues show
    // their opening only; the full issue is kept under the label.
    if (body.length > NEWSLETTER_BUDGET) {
      const opening = shorten(stripTags(body.replace(/<\/p>/g, '</p> ')), 700);
      body = '<p>' + esc(opening) + '</p>' + quiet('Continued in Gmail under the "' + PAPER_LABEL + '" label.');
    }
    NEWSLETTER_BUDGET -= body.length;
    return '<div style="padding:4px 0 14px;border-bottom:1px solid #ddd">' + kicker(from) +
        '<p style="margin:0 0 8px;font-family:' + SERIF + ';font-size:22px;font-weight:bold;line-height:1.2">' +
        esc(m.getSubject()) + '</p>' +
        '<div style="font-family:' + SERIF + ';font-size:16px;line-height:1.55">' + body + '</div></div>';
  }).join('');
}

/**
 * The web address of the post a newsletter email is about. Substack emails link the post
 * several ways; prefer the plain web page, then Substack's own links to it.
 */
function findPostLink(html) {
  const hrefs = (String(html).match(/href="[^"]+"/gi) || []).map(function (h) {
    return unescapeHtml(h.slice(6, -1));
  });
  const prefs = [
    /^https?:\/\/[^\/]+\/p\/[^\/?#"]+/i,                         // https://name.substack.com/p/post-title
    /^https?:\/\/open\.substack\.com\/pub\/[^\/]+\/p\/[^?#"]+/i,  // open.substack.com/pub/name/p/post-title
    /^https?:\/\/substack\.com\/app-link\/post\?/i,                // opens the post in the Substack app
    /^https?:\/\/substack\.com\/redirect\//i,                      // Substack's tracked link
  ];
  for (let i = 0; i < prefs.length; i++) {
    for (let j = 0; j < hrefs.length; j++) {
      if (/unsubscribe|\/subscribe|\/comments?\b|action=|\/account/i.test(hrefs[j])) continue;
      const m = hrefs[j].match(prefs[i]);
      if (m) return i === 0 ? m[0] : hrefs[j];
    }
  }
  return '';
}

/** The post's main picture in a newsletter email (skips logos, avatars, icons and pixels). */
function emailImage(html) {
  const imgs = String(html).match(/<img\b[^>]*>/gi) || [];
  for (let i = 0; i < imgs.length; i++) {
    const tag = imgs[i];
    const src = unescapeHtml((tag.match(/\bsrc="([^"]+)"/i) || [])[1] || '');
    const w = parseInt((tag.match(/\bwidth="?(\d+)/i) || [])[1], 10);
    const cdnW = parseInt((src.match(/[\/,]w_(\d+)/) || [])[1], 10);  // Substack's image size in the address
    if (!/^https?:/.test(src) || /logo|avatar|icon|substack\.com\/img|redditstatic|pixel|open\?/i.test(src)) continue;
    if ((w && w >= 250) || (!w && cdnW >= 400)) return src;
  }
  return '';
}

/** First couple of sentences of a newsletter email, as a teaser under its headline. */
function openingLine(html, subject) {
  let text = stripTags(simplifyEmailHtml(html).replace(/<\/(p|h4|li|blockquote)>/g, ' '))
      .replace(/\s+/g, ' ').trim();
  if (subject && text.indexOf(subject) === 0) text = text.slice(subject.length).trim();
  text = text.replace(/^(read in app|view in browser|open in app|listen now)[^a-z0-9]*/i, '');
  return shorten(text, 260);
}

/** After sending: label (and archive) the newsletter emails that went into the paper. */
function fileNewsletterEmails() {
  if (!PENDING_THREADS.length) return;
  const label = paperLabel();
  PENDING_THREADS.forEach(function (p) {
    if (p.thread.isInTrash()) p.thread.moveToArchive();  // rescue it from Trash; it lives under the label now
    p.thread.addLabel(label);
    p.thread.markRead();
    if (p.archive) p.thread.moveToArchive();
  });
}

/**
 * Newsletter emails are huge nests of layout tables. Keep just the reading parts
 * (paragraphs, headings, quotes, lists, links, real images) so they fit a small screen.
 */
function simplifyEmailHtml(raw, bigImages) {
  let h = String(raw || '')
      .replace(/<(head|style|script|title|noscript)\b[\s\S]*?<\/\1>/gi, '')
      .replace(/<!--[\s\S]*?-->/g, '');
  // Drop the footer (unsubscribe, app badges...) if it's near the end.
  const foot = h.search(/unsubscribe/i);
  if (foot > h.length * 0.6) {
    const p = h.lastIndexOf('<p', foot);  // cut from the start of the paragraph it's in
    h = h.slice(0, p > 0 ? p : foot);
  }
  const KEEP = { p: 1, br: 1, h1: 1, h2: 1, h3: 1, h4: 1, a: 1, img: 1, blockquote: 1, ul: 1, ol: 1, li: 1,
    strong: 1, b: 1, em: 1, i: 1, hr: 1 };
  h = h.replace(/<\/?([a-zA-Z0-9]+)([^>]*)>/g, function (tag, name, attrs) {
    name = name.toLowerCase();
    if (!KEEP[name]) return name === 'div' || name === 'tr' || name === 'table' ? '\n' : '';
    if (tag.charAt(1) === '/') return '</' + name + '>';
    const attr = function (n) { const m = attrs.match(new RegExp('\\b' + n + '\\s*=\\s*"([^"]*)"', 'i')); return m ? m[1] : ''; };
    if (name === 'a') {
      const href = attr('href');
      return /^https?:/i.test(href) ? '<a href="' + href + '" style="color:#111">' : '<a>';
    }
    if (name === 'img') {
      const w = parseInt(attr('width'), 10), ht = parseInt(attr('height'), 10), src = attr('src');
      const min = bigImages ? 40 : 60;
      if (!/^https?:/i.test(src) || (w && w < min) || (ht && ht < min)) return '';  // icons, tracking pixels
      if (/redditstatic\.com|substack\.com\/img|logo|\/(static|icons?|avatars?|award|snoo)/i.test(src)) return '';  // site chrome, not content
      const video = /(v\.redd\.it|video|\.mp4|play)/i.test(src + ' ' + attr('alt'));
      const style = bigImages ? 'width:100%;max-width:100%;height:auto' : 'max-width:100%;height:auto';
      return (video ? '<span style="font-size:13px;color:#666">▶ video (still frame)</span><br>' : '') +
          '<img src="' + src + '" alt="" style="' + style + '">';
    }
    if (name === 'h1' || name === 'h2') return '<h4 style="font-family:Georgia,serif;margin:14px 0 4px">';
    return '<' + name + '>';
  });
  return h.replace(/<\/h[12]>/g, '</h4>')
      .replace(/<(p|li|h4|blockquote|strong|em|b|i|a)>\s*<\/\1>/g, '')
      .replace(/\n\s*\n+/g, '\n')
      .trim();
}

// ======================================================================= assemble
function buildPaper() {
  PROBLEMS.length = 0;
  PENDING_THREADS.length = 0;
  FRONT.length = 0;
  NEWSLETTER_BUDGET = 70000;
  EDITION.n = Number(PropertiesService.getScriptProperties().getProperty('edition') || 0) + 1;

  const groups = {};
  const add = function (name, html) { if (html) groups[name] = (groups[name] || '') + html; };

  const ear = safe('Weather', weather);
  const mixes = {};
  CONFIG.headlines.forEach(function (h) {
    const sec = h.section || h.name;
    if (h.mix) {
      const items = safe(h.name, function () { return headlineItems(h); });
      if (!mixes[sec]) { mixes[sec] = { lists: [], lead: false }; add(sec, '%%MIX:' + sec + '%%'); }
      if (items) mixes[sec].lists.push(items);
      mixes[sec].lead = mixes[sec].lead || !!h.lead;
    } else {
      add(sec, safe(h.name, function () { return headlines(h); }));
    }
  });
  Object.keys(mixes).forEach(function (sec) {
    groups[sec] = groups[sec].replace('%%MIX:' + sec + '%%', mixedStories(mixes[sec].lists, mixes[sec].lead));
  });
  add('Sports', safe('Oilers', nhl));
  CONFIG.reddit.forEach(function (r) { add('Reddit', safe('r/' + r.sub, function () { return redditSub(r); })); });
  if (CONFIG.emailNewsletters) add(CONFIG.emailNewsletters.title, safe('Newsletters', function () { return emailSection(CONFIG.emailNewsletters); }));
  CONFIG.newsletters.forEach(function (n) { add('Newsletters', safe(n.name, function () { return newsletter(n); })); });
  if (CONFIG.redditDigest) add(CONFIG.redditDigest.title, safe('Reddit digest', function () { return emailSection(CONFIG.redditDigest); }));

  const order = CONFIG.sections.concat(Object.keys(groups).filter(function (k) { return CONFIG.sections.indexOf(k) < 0; }));
  const body = order.filter(function (k) { return groups[k]; })
      .map(function (k) { return section(k, groups[k]); }).join('');

  let footer = '<p style="text-align:center;font-family:' + SERIF + ';font-size:16px;letter-spacing:2px;margin:34px 0 10px">— 30 —</p>';
  if (PROBLEMS.length) {
    footer += '<p style="color:#777;font-size:11px;font-family:' + SANS + ';border-top:1px solid #ddd;padding-top:6px">' +
        'Couldn\'t load today:<br>' + PROBLEMS.map(esc).join('<br>') + '</p>';
  }
  const masthead =
      '<p style="margin:0;text-align:center;font-family:' + SANS + ';font-size:10px;letter-spacing:2px;' +
      'text-transform:uppercase;color:#555">' + esc(CONFIG.weather.place) + ' · Yukon</p>' +
      '<p style="margin:4px 0 6px;text-align:center;font-family:\'Old English Text MT\',\'UnifrakturMaguntia\',' + SERIF +
      ';font-size:38px;font-weight:bold;line-height:1.05">' + esc(CONFIG.title) + '</p>' +
      '<table role="presentation" width="100%" cellpadding="0" cellspacing="0"><tr>' +
      '<td style="border-top:1px solid #111;border-bottom:3px double #111;padding:4px 0;font-family:' + SANS +
      ';font-size:10px;letter-spacing:1px;text-transform:uppercase">' +
      '<span style="float:left">Vol. 1 · No. ' + EDITION.n + ' </span>' +
      '<span style="float:right"> One edition</span>' +
      '<div style="text-align:center">' + esc(fmt(new Date(), 'EEEE, MMMM d, yyyy')) + '</div>' +
      '</td></tr></table>' + (ear || '');
  return '<!DOCTYPE html><html><head><meta charset="utf-8">' +
      '<meta name="viewport" content="width=device-width,initial-scale=1"></head>' +
      '<body style="margin:0;background:#ffffff"><div style="max-width:640px;margin:0 auto;padding:12px 14px;' +
      'background:#ffffff;color:#111;font-family:' + SERIF + ';font-size:15px;line-height:1.4">' +
      masthead + body + footer + '</div></body></html>';
}

function toText(page) {
  return unescapeHtml(page
      .replace(/<(style|script)\b[\s\S]*?<\/\1>/gi, '')
      .replace(/<br\s*\/?>|<\/p>|<\/h[1-4]>|<\/li>|<\/blockquote>|<hr>|<\/td>|<\/div>/gi, '\n')
      .replace(/<img [^>]*>/gi, '[image]\n')
      .replace(/<[^>]+>/g, ''))
      .replace(/\n{3,}/g, '\n\n').trim();
}

// ======================================================================= the Friday reader
// Thursday: the week's essays from your newsletters, ranked, in one email. Friday: the 7 you kept,
// as one PDF to print. The phone's Essays list gets them too, one for each day (v=essays).

function setupReader() {
  stopReader();
  const r = CONFIG.reader;
  ScriptApp.newTrigger('readerShortlist').timeBased().onWeekDay(ScriptApp.WeekDay[r.shortlistDay])
      .atHour(r.shortlistHour).inTimezone(TZ()).create();
  ScriptApp.newTrigger('readerPrint').timeBased().onWeekDay(ScriptApp.WeekDay[r.printDay])
      .atHour(r.printHour).inTimezone(TZ()).create();
  Logger.log('Shortlist every %s about %s:00, the print every %s about %s:00.', r.shortlistDay, r.shortlistHour, r.printDay, r.printHour);
  if (!readerUrl()) Logger.log('Deploy the web app first (see the top of this file), or the keep buttons have nowhere to go.');
}

function stopReader() {
  ScriptApp.getProjectTriggers()
      .filter(function (t) { return /^reader(Shortlist|Print)$/.test(t.getHandlerFunction()); })
      .forEach(function (t) { ScriptApp.deleteTrigger(t); });
}

function readerState() {
  try { return JSON.parse(PropertiesService.getScriptProperties().getProperty('reader') || '{}'); } catch (e) { return {}; }
}
function saveReaderState(st) { PropertiesService.getScriptProperties().setProperty('reader', JSON.stringify(st)); }

/** The web app's link, with the token if there is one. */
function readerUrl(params) {
  // The web app's /exec link. If Google ever hands back the wrong one, add a Script Property WEB_URL.
  const base = PropertiesService.getScriptProperties().getProperty('WEB_URL') || ScriptApp.getService().getUrl();
  if (!base) return '';
  const token = PropertiesService.getScriptProperties().getProperty('TOKEN');
  const q = Object.assign(token ? { token: token } : {}, params || {});
  return base + '?' + Object.keys(q).map(function (k) { return k + '=' + encodeURIComponent(q[k]); }).join('&');
}

const PAYWALL = /(this post is for paid subscribers|keep reading with a 7-day free trial|this post is for paying subscribers|upgrade to paid to read|subscribe to keep reading)/i;

/** The plain words of a newsletter email, without its header and footer. */
function essayText(html) {
  return stripTags(simplifyEmailHtml(html).replace(/<\/(p|h4|li|blockquote)>/g, ' ')).replace(/\s+/g, ' ').trim();
}

/** This week's essays in your newsletters, best first: [{id, t, a, url, words, lead}]. */
function readerCandidates(days) {
  const r = CONFIG.reader;
  const query = 'in:anywhere (' + CONFIG.emailNewsletters.search + ') newer_than:' + (days || 8) + 'd';
  const threads = GmailApp.search(query, 0, 200);
  const found = [], seen = {};
  threads.forEach(function (th) {
    const msgs = th.getMessages(), m = msgs[msgs.length - 1];
    const from = m.getFrom().replace(/\s*<[^>]*>\s*$/, '').replace(/"/g, '').trim();
    const subject = m.getSubject();
    if (/^substack$/i.test(from) || r.skipTitles.some(function (w) { return new RegExp('\\b' + w + '\\b', 'i').test(subject); })) return;
    const html = m.getBody();
    if (PAYWALL.test(html)) return;                                           // only the teaser came
    const words = essayText(html).split(' ').length;
    if (words < r.minWords || words > r.maxWords) return;
    const url = findPostLink(html);
    const key = url || subject;
    if (seen[key]) return;
    seen[key] = 1;
    found.push({ id: m.getId(), t: subject, a: from, url: url, words: words, lead: openingLine(html, subject) });
  });
  // Favourites first, then longer reads (up to about 25 minutes), then at most `perWriter` from each writer.
  const fav = function (e) {
    const who = e.a.toLowerCase();
    return (r.favourites || []).some(function (f) { return who.indexOf(f.toLowerCase()) >= 0; }) ? 1 : 0;
  };
  found.sort(function (x, y) { return fav(y) - fav(x) || Math.min(y.words, 6000) - Math.min(x.words, 6000); });
  const per = {}, out = [];
  found.forEach(function (e) {
    if ((per[e.a] = (per[e.a] || 0) + 1) <= r.perWriter && out.length < r.shortlist) out.push(e);
  });
  return out;
}

function minutes(words) { return Math.max(1, Math.round(words / 230)) + ' min'; }

/** Thursday: the shortlist email. */
function readerShortlist() {
  const r = CONFIG.reader;
  const items = readerCandidates(8);
  const week = fmt(new Date(), 'yyyy-MM-dd');
  saveReaderState({ week: week, items: items.map(function (e) { return { id: e.id, t: e.t.slice(0, 140), a: e.a.slice(0, 60), url: e.url.slice(0, 300), words: e.words }; }), kept: [] });
  const pick = readerUrl({ essay: 'pick' });
  const rows = items.map(function (e, i) {
    const keep = readerUrl({ essay: 'keep', id: e.id });
    return '<div style="padding:12px 0;border-bottom:1px solid #ddd">' +
        kicker((i + 1) + ' · ' + e.a + ' · ' + minutes(e.words)) +
        '<p style="margin:2px 0 6px;font-family:' + SERIF + ';font-size:20px;font-weight:bold;line-height:1.2">' +
        (e.url ? link(e.url, e.t) : esc(e.t)) + '</p>' +
        '<p style="margin:0 0 8px;font-family:' + SERIF + ';font-size:15px;line-height:1.45;color:#333">' + esc(e.lead) + '</p>' +
        (keep ? '<a href="' + keep + '" style="display:inline-block;border:1px solid #111;padding:4px 12px;color:#111;text-decoration:none;font-family:' + SANS + ';font-size:13px">keep</a>' : '') +
        '</div>';
  }).join('');
  const html = '<div style="max-width:640px;margin:0 auto;font-family:' + SERIF + ';color:#111">' +
      '<h1 style="font-size:30px;margin:0">' + esc(r.title) + '</h1>' +
      '<p style="font-family:' + SANS + ';font-size:13px;color:#555;margin:4px 0 16px">' + items.length + ' essays from this week. Keep ' + r.keep +
      '; they come back tomorrow as one PDF to print.' + (pick ? ' ' + link(pick, 'Pick them all on one page') + '.' : '') + '</p>' +
      (rows || quiet('No essays this week.')) + '</div>';
  const to = CONFIG.sendTo || Session.getEffectiveUser().getEmail();
  GmailApp.sendEmail(to, r.title + ': pick ' + r.keep + ' for next week', toText(html), { htmlBody: html, name: r.title });
}

/** The pick page: every essay with keep / kept, and how many so far. */
function readerPickPage(st, note) {
  const r = CONFIG.reader, kept = st.kept || [];
  const rows = (st.items || []).map(function (e) {
    const on = kept.indexOf(e.id) >= 0;
    return '<div style="display:flex;gap:12px;align-items:flex-start;padding:10px 0;border-bottom:1px solid #ddd">' +
        '<a href="' + readerUrl({ essay: 'keep', id: e.id }) + '" target="_top" style="flex:none;min-width:64px;text-align:center;border:1px solid #111;padding:6px 8px;text-decoration:none;' +
        (on ? 'background:#111;color:#fff' : 'color:#111') + '">' + (on ? 'kept' : 'keep') + '</a>' +
        '<div><div style="font-size:12px;color:#666;text-transform:uppercase;letter-spacing:.06em">' + esc(e.a) + ' · ' + minutes(e.words) + '</div>' +
        '<div style="font-size:18px;line-height:1.25">' + (e.url ? '<a href="' + e.url + '" target="_blank" style="color:#111">' + esc(e.t) + '</a>' : esc(e.t)) + '</div></div></div>';
  }).join('');
  const html = '<div style="max-width:640px;margin:0 auto;padding:20px;font-family:Georgia,serif;color:#111">' +
      '<h1 style="margin:0 0 4px">' + esc(r.title) + '</h1>' +
      '<p style="font-family:Arial,sans-serif;font-size:14px;margin:0 0 12px">' + (note ? esc(note) + ' · ' : '') + 'kept ' + kept.length + ' of ' + r.keep +
      (kept.length > r.keep ? ' (the first ' + r.keep + ' go in the print)' : '') + '</p>' + (rows || '<p>Nothing this week yet.</p>') + '</div>';
  return HtmlService.createHtmlOutput(html).setTitle(r.title).addMetaTag('viewport', 'width=device-width, initial-scale=1');
}

/** Web: ?essay=pick | ?essay=keep&id=… (keeps or un-keeps) | ?v=essays (the phone: this week's, by day). */
function readerGet(p) {
  const lock = LockService.getScriptLock();
  lock.waitLock(10000);
  try {
    const st = readerState();
    if (p.v === 'essays') {
      return ContentService.createTextOutput(JSON.stringify({ week: st.print || [] })).setMimeType(ContentService.MimeType.JSON);
    }
    let note = '';
    if (p.essay === 'keep' && p.id && (st.items || []).some(function (e) { return e.id === p.id; })) {
      st.kept = st.kept || [];
      const at = st.kept.indexOf(p.id);
      if (at >= 0) { st.kept.splice(at, 1); note = 'taken off'; } else { st.kept.push(p.id); note = 'kept'; }
      saveReaderState(st);
    }
    return readerPickPage(st, note);
  } finally {
    lock.releaseLock();
  }
}

/** Friday: the kept essays (filled up from the top of the list if fewer were kept) as one PDF. */
function readerPrint() {
  const r = CONFIG.reader, st = readerState();
  const items = st.items || [];
  if (!items.length) { Logger.log('No shortlist this week: run readerShortlist first.'); return; }
  const byId = {};
  items.forEach(function (e) { byId[e.id] = e; });
  const chosen = (st.kept || []).map(function (id) { return byId[id]; }).filter(Boolean).slice(0, r.keep);
  const filled = r.keep - chosen.length;
  items.forEach(function (e) { if (chosen.length < r.keep && chosen.indexOf(e) < 0) chosen.push(e); });
  // One a day, starting tomorrow.
  const start = new Date(); start.setHours(12, 0, 0, 0);
  const days = chosen.map(function (e, i) { return new Date(start.getTime() + (i + 1) * 86400000); });
  const pages = chosen.map(function (e, i) {
    let body = '';
    try {
      body = simplifyEmailHtml(GmailApp.getMessageById(e.id).getBody())
          .replace(/<img\b[^>]*>/gi, '')                                   // text only: kinder to the office printer
          .replace(/<a\b[^>]*>([\s\S]*?)<\/a>/gi, '$1')
          .replace(/^[\s\S]{0,400}?(read in app|view in browser|open in app)[^<]*/i, '');
    } catch (err) { body = '<p>(This one couldn\'t be read from Gmail: ' + esc(e.url) + ')</p>'; }
    return '<div class="essay"><div class="day">' + fmt(days[i], 'EEEE · MMMM d').toUpperCase() + '</div>' +
        '<h2>' + esc(e.t) + '</h2><div class="by">' + esc(e.a) + ' · ' + minutes(e.words) + (e.url ? ' · ' + esc(e.url.replace(/^https?:\/\//, '').replace(/[?#].*$/, '')) : '') + '</div>' +
        '<div class="body">' + body + '</div>' +
        '<div class="notes">Notes</div></div>';
  }).join('');
  const contents = chosen.map(function (e, i) {
    return '<tr><td>' + fmt(days[i], 'EEE') + '</td><td><b>' + esc(e.t) + '</b><br><span>' + esc(e.a) + ' · ' + minutes(e.words) + '</span></td></tr>';
  }).join('');
  const html = '<html><head><style>' +
      'body{font-family:Georgia,serif;color:#111;font-size:12pt;line-height:1.5;margin:0}' +
      '.cover{text-align:center;padding-top:120px}.cover h1{font-size:40pt;margin:0}.cover p{font-family:Arial,sans-serif;font-size:10pt;color:#555}' +
      'table{margin:40px auto;border-collapse:collapse;text-align:left;font-size:11pt}td{padding:8px 12px;border-bottom:1px solid #ccc;vertical-align:top}td span{color:#555;font-size:9pt}' +
      '.essay{page-break-before:always}.day{font-family:Arial,sans-serif;font-size:9pt;letter-spacing:2px;color:#555}' +
      'h2{font-size:22pt;line-height:1.15;margin:6px 0}.by{font-family:Arial,sans-serif;font-size:9pt;color:#555;margin-bottom:18px;border-bottom:1px solid #111;padding-bottom:10px}' +
      'h4{font-size:13pt}blockquote{margin:10px 24px;font-style:italic}.notes{page-break-inside:avoid;margin-top:30px;border-top:1px solid #111;height:160px;font-family:Arial,sans-serif;font-size:9pt;color:#555;padding-top:4px}' +
      '</style></head><body><div class="cover"><h1>' + esc(r.title) + '</h1><p>' + fmt(days[0], 'MMMM d') + ' to ' + fmt(days[days.length - 1], 'MMMM d, yyyy') +
      ' · one a day</p><table>' + contents + '</table>' + (filled > 0 ? '<p>' + filled + ' picked for you from the top of the list.</p>' : '') + '</div>' + pages + '</body></html>';
  const name = r.title + ' ' + fmt(days[0], 'yyyy-MM-dd') + '.pdf';
  const pdf = HtmlService.createHtmlOutput(html).getBlob().getAs(MimeType.PDF).setName(name);
  st.print = chosen.map(function (e, i) { return { d: fmt(days[i], 'yyyy-MM-dd'), t: e.t, a: e.a, url: e.url }; });
  saveReaderState(st);
  const to = CONFIG.sendTo || Session.getEffectiveUser().getEmail();
  GmailApp.sendEmail(to, r.title + ': this week\'s ' + chosen.length + ' to print',
      'This week\'s essays, one a day from tomorrow, are in the PDF. Print double-sided.\n\n' +
      chosen.map(function (e, i) { return fmt(days[i], 'EEE') + '  ' + e.t + ' (' + e.a + ')'; }).join('\n'),
      { attachments: [pdf], name: r.title });
}
