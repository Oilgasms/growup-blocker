// Runs Code.gs outside Google with small stand-ins for Google's services,
// so mistakes show up here instead of in the user's first real run.
// Real network calls via curl; nothing is emailed.
const fs = require('fs');
const vm = require('vm');
const { execFileSync } = require('child_process');
const { DOMParser } = require('@xmldom/xmldom');

const TZNAME = 'America/Whitehorse';
const PROPS = {};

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
  };
}

const ctx = {
  console,
  Logger: { log: (f, ...a) => { let i = 0; console.log(String(f).replace(/%s/g, () => a[i++])); } },
  Session: { getScriptTimeZone: () => TZNAME, getEffectiveUser: () => ({ getEmail: () => 'test@example.com' }) },
  Utilities: { formatDate, base64Encode: (x) => Buffer.from(x).toString('base64') },
  PropertiesService: { getScriptProperties: () => ({ getProperty: (k) => PROPS[k] || null, setProperty: (k, v) => { PROPS[k] = v; } }) },
  UrlFetchApp: {
    fetch(url, opts) {
      const args = ['-s', '-L', '--max-time', '30', '-w', '\n%{http_code}', url];
      for (const [k, v] of Object.entries((opts && opts.headers) || {})) args.unshift('-H', `${k}: ${v}`);
      const out = execFileSync('curl', args, { maxBuffer: 50 * 1024 * 1024 }).toString('utf8');
      const cut = out.lastIndexOf('\n');
      const body = out.slice(0, cut), code = Number(out.slice(cut + 1));
      return { getResponseCode: () => code, getContentText: () => body };
    },
  },
  XmlService: {
    parse: (text) => { const doc = new DOMParser().parseFromString(text, 'text/xml'); return { getRootElement: () => wrap(doc.documentElement) }; },
    getNamespace: (prefix, uri) => ({ prefix, uri }),
  },
};
vm.createContext(ctx);
vm.runInContext(fs.readFileSync(__dirname + '/Code.gs', 'utf8'), ctx);
vm.runInContext('previewPaper()', ctx);
// Second edition after "sending": The Line's post must not repeat.
vm.runInContext('commitSeen(); PROBLEMS.length = 0', ctx);
const second = vm.runInContext('toText(buildPaper())', ctx);
if (!/Nothing new since the last paper/.test(second)) { console.error('Newsletter post repeated in the next paper'); process.exit(1); }
console.log('Newsletter de-duplication: OK');
const first = vm.runInContext('toText(buildPaper())', ctx);  // rebuilt only to read the Yukon section of edition 1
if (/Regional News|Okanagan|Alberta teen/.test(second.split('Yukon News')[1].split('The New York Times')[0])) {
  console.error('Regional stories leaked into Yukon News'); process.exit(1);
}
console.log('Yukon News filter: OK');
const problems = vm.runInContext('PROBLEMS', ctx);
const unexpected = problems.filter((p) => !/^r\//.test(p)); // Reddit may block CI servers; everything else must work
if (unexpected.length) { console.error('UNEXPECTED PROBLEMS:', unexpected); process.exit(1); }
console.log('Harness OK');
