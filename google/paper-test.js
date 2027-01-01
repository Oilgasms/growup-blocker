// Runs Paper.gs outside Google with small stand-ins for Google's services,
// so mistakes show up here instead of in the user's first real run.
// Real network calls via curl; nothing is emailed.
const fs = require('fs');
const vm = require('vm');
const { execFileSync } = require('child_process');
const { DOMParser } = require('@xmldom/xmldom');

const TZNAME = 'America/Whitehorse';
const PROPS = {};
const FILED = [];
const SAMPLE_EMAIL = `<html><head><style>.x{}</style><title>t</title></head><body><table><tr><td>
<img src="https://substackcdn.com/pixel.gif" width="1" height="1">
<h1>Matt Gurney: A test column</h1><p>First <a href="https://www.readtheline.ca/p/test">paragraph</a> of the issue.</p>
<img src="https://substackcdn.com/icon.png" width="18" height="18"><p></p>
<div><img src="https://substackcdn.com/image/fetch/w_1456,c_limit/real.jpg" width="1200" height="800"></div>
<blockquote><p>A quote.</p></blockquote>
${'<p>Filler paragraph so the footer sits near the end.</p>'.repeat(30)}
<p>You can <a href="https://substack.com/unsub">unsubscribe</a> any time.</p><p>© 2026 The Line</p>
</td></tr></table></body></html>`;
const REDDIT_EMAIL = `<html><body><table><tr><td>
<img src="https://www.redditstatic.com/emaildigest/logo.png" width="120" height="40">
<p><a href="https://click.redditmail.com/x">r/hockey</a></p><p><a href="https://click.redditmail.com/y">Oilers win in a shootout</a></p>
<img src="https://preview.redd.it/abc.jpg?width=140&s=123" width="140" height="140">
<p><a href="https://click.redditmail.com/z">Look at this save</a></p>
<img src="https://external-preview.redd.it/v.redd.it-thumb.jpg?s=9" alt="video thumbnail" width="140" height="140">
${'<p>more</p>'.repeat(20)}<p><a href="https://reddit.com/unsub">Unsubscribe</a></p></td></tr></table></body></html>`;
function fakeRedditThread() {
  const msg = { getFrom: () => 'Reddit <noreply@redditmail.com>', getSubject: () => '"Oilers win in a shootout"', getBody: () => REDDIT_EMAIL };
  return { getMessages: () => [msg], isInTrash: () => false, addLabel: () => {}, markRead: () => {}, moveToArchive: () => {} };
}
function fakeThread() {
  const msg = { getFrom: () => '"The Line" <readtheline@substack.com>', getSubject: () => 'A test column', getBody: () => SAMPLE_EMAIL };
  // This one sits in Trash (a "subscribe" filter put it there): it must be found and rescued.
  return { getMessages: () => [msg], isInTrash: () => !FILED.includes('archive'), addLabel: () => FILED.push('label'),
    markRead: () => {}, moveToArchive: () => FILED.push('archive') };
}

function formatDate(d, tz, pattern) {
  const get = (opts) => new Intl.DateTimeFormat('en-US', Object.assign({ timeZone: tz }, opts)).format(d);
  const tokens = {
    yyyy: () => get({ year: 'numeric' }),
    MMMM: () => get({ month: 'long' }), MMM: () => get({ month: 'short' }), MM: () => get({ month: '2-digit' }),
    EEEE: () => get({ weekday: 'long' }), EEE: () => get({ weekday: 'short' }),
    dd: () => get({ day: '2-digit' }), d: () => get({ day: 'numeric' }),
    h: () => get({ hour: 'numeric', hour12: true }).replace(/\s?[AP]M/, ''),
    mm: () => get({ minute: '2-digit' }).padStart(2, '0'),
    a: () => get({ hour: 'numeric', hour12: true }).slice(-2),
  };
  return pattern.replace(/yyyy|MMMM|MMM|MM|EEEE|EEE|dd|d|h|mm|a/g, (t) => tokens[t]());
}

// Mimics Apps Script's XmlService Element: getChild(name[, namespace]) matches the
// local name in no namespace (or the given namespace), like the real thing.
function wrap(el) {
  if (!el) return null;
  const kids = () => Array.from(el.childNodes).filter((n) => n.nodeType === 1);
  const match = (n, name, ns) => n.localName === name && (ns ? n.namespaceURI === ns.uri : !n.namespaceURI);
  return {
    getChild: (name, ns) => wrap(kids().find((n) => match(n, name, ns))),
    getChildren: (name, ns) => kids().filter((n) => match(n, name, ns)).map(wrap),
    getChildText: (name, ns) => { const c = kids().find((n) => match(n, name, ns)); return c ? c.textContent : null; },
    getText: () => el.textContent,
    getAttribute: (name) => (el.hasAttribute(name) ? { getValue: () => el.getAttribute(name) } : null),
  };
}

const ctx = {
  console,
  Logger: { log: (f, ...a) => { let i = 0; console.log(String(f).replace(/%s/g, () => a[i++])); } },
  Session: { getScriptTimeZone: () => TZNAME, getEffectiveUser: () => ({ getEmail: () => 'test@example.com' }) },
  Utilities: { formatDate, sleep: () => {}, base64Encode: (x) => Buffer.from(x).toString('base64'),
    base64Decode: (s) => Buffer.from(s, 'base64'),
    newBlob: (data) => { const b = Buffer.from(data); return { getBytes: () => b, getDataAsString: () => b.toString('utf8') }; },
    gzip: (blob) => { const z = require('zlib').gzipSync(blob.getBytes()); return { getBytes: () => z }; },
    ungzip: (blob) => { const u = require('zlib').gunzipSync(blob.getBytes()); return { getDataAsString: () => u.toString('utf8') }; } },
  PropertiesService: { getScriptProperties: () => ({ getProperty: (k) => (k in PROPS ? PROPS[k] : null), setProperty: (k, v) => { PROPS[k] = v; },
    setProperties: (o) => Object.assign(PROPS, o), deleteProperty: (k) => { delete PROPS[k]; } }) },
  HtmlService: { createHtmlOutput: (h) => { const o = { html: h, setTitle: () => o, addMetaTag: () => o }; return o; } },
  ContentService: { MimeType: { JSON: 'json' }, createTextOutput: (t) => ({ text: t, setMimeType() { return this; } }) },
  UrlFetchApp: {
    fetch(url, opts) {
      const args = ['-s', '-L', '--retry', '3', '--retry-all-errors', '--max-time', '30', '-w', '\n%{http_code}', url];
      for (const [k, v] of Object.entries((opts && opts.headers) || {})) args.unshift('-H', `${k}: ${v}`);
      const out = execFileSync('curl', args, { maxBuffer: 50 * 1024 * 1024 }).toString('utf8');
      const cut = out.lastIndexOf('\n');
      const body = out.slice(0, cut), code = Number(out.slice(cut + 1));
      return { getResponseCode: () => code, getContentText: () => body };
    },
  },
  GmailApp: {
    search: (q) => (/^in:anywhere /.test(q) && /-label:morning-paper/.test(q) && !FILED.length
        ? (/substack/.test(q) ? [fakeThread()] : /redditmail/.test(q) ? [fakeRedditThread()] : []) : []),
    getUserLabelByName: () => null, createLabel: (n) => ({ name: n }),
    // checkEmails() runs too, to make sure it doesn't crash
  },
  XmlService: {
    parse: (text) => { const doc = new DOMParser().parseFromString(text, 'text/xml'); return { getRootElement: () => wrap(doc.documentElement) }; },
    getNamespace: (prefix, uri) => ({ prefix, uri }),
  },
};
vm.createContext(ctx);
vm.runInContext(fs.readFileSync(__dirname + '/Paper.gs', 'utf8'), ctx);
vm.runInContext('previewPaper()', ctx);
const ed1 = vm.runInContext('toText(buildPaper())', ctx);
const nl = (ed1.split('Newsletters')[1] || '').split(/\nReddit\n/)[0];  // just the Newsletters section
const ed1html = vm.runInContext('buildPaper()', ctx);
if (!/href="https:\/\/www\.readtheline\.ca\/p\/test"[^>]*>A test column</.test(ed1html)) {
  console.error('Newsletter headline is not a link to the post'); process.exit(1);
}
if (!nl.includes('First paragraph of the issue')) { console.error('Newsletter teaser missing'); process.exit(1); }
if (nl.replace(/\s+/g, ' ').length > 600) { console.error('Whole newsletter printed, not a teaser'); process.exit(1); }
if (/unsubscribe/i.test(nl)) { console.error('Newsletter footer leaked into teaser'); process.exit(1); }
if (!/real\.jpg/.test(ed1html)) { console.error('Substack picture missing'); process.exit(1); }
console.log('Newsletter from Gmail: OK');
const front = ed1html.split('Front Page')[1].split('The North')[0];
if (!/>The New York Times</.test(front) || !/>CBC News</.test(front)) { console.error('Front page not mixed NYT + CBC'); process.exit(1); }
const pics = (front.match(/<img /g) || []).length;
if (pics < 3) { console.error('Too few front-page pictures: ' + pics); process.exit(1); }
console.log('Front page mix + ' + pics + ' pictures: OK');
const rd = vm.runInContext('simplifyEmailHtml(' + JSON.stringify(REDDIT_EMAIL) + ', true)', ctx);
if (!/preview\.redd\.it\/abc\.jpg[^>]*width:100%/.test(rd)) { console.error('Reddit picture not shown full width: ' + rd); process.exit(1); }
if (!/▶ video/.test(rd)) { console.error('Video not marked'); process.exit(1); }
if (/redditstatic/.test(rd)) { console.error('Reddit logo not removed'); process.exit(1); }
console.log('Reddit digest images: OK');
// Second edition after "sending": nothing may repeat.
vm.runInContext('commitSeen(); fileNewsletterEmails(); PROBLEMS.length = 0', ctx);
if (FILED.join() !== 'archive,label,archive') { console.error('Email not filed: ' + FILED); process.exit(1); }
const second = vm.runInContext('toText(buildPaper())', ctx);
if (!/Newsletters\s*\n\s*Nothing new today/.test(second)) { console.error('Newsletter post repeated in the next paper'); process.exit(1); }
console.log('Newsletter de-duplication: OK');
const first = vm.runInContext('toText(buildPaper())', ctx);  // rebuilt only to read the Yukon section of edition 1
if (/Regional News|Okanagan|Alberta teen/.test(first.split('Yukon News')[1].split('CBC North')[0])) {
  console.error('Regional stories leaked into Yukon News'); process.exit(1);
}
console.log('Yukon News filter: OK');
const problems = vm.runInContext('PROBLEMS', ctx);
const unexpected = problems.filter((p) => !/^r\//.test(p)); // Reddit may block CI servers; everything else must work
if (unexpected.length) { console.error('UNEXPECTED PROBLEMS:', unexpected); process.exit(1); }
vm.runInContext('checkEmails()', ctx);
// Test-paper mode must find newsletters already filed, and must not file anything.
const before = FILED.length;
ctx.GmailApp.search = (q) => (/newer_than:2d/.test(q) && !/-label/.test(q) && /substack/.test(q) ? [fakeThread()] : []);
ctx.GmailApp.sendEmail = () => {};
vm.runInContext('sendTestPaper()', ctx);
if (FILED.length !== before) { console.error('Test paper filed emails'); process.exit(1); }
if (vm.runInContext('TEST_MODE.on', ctx)) { console.error('Test mode left on'); process.exit(1); }
console.log('Test paper mode: OK');
console.log('Harness OK');
