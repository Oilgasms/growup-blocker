#!/usr/bin/env python3
"""
The Morning Paper: one finite email a day instead of endless feeds.

Gathers weather, the Oilers, a capped number of Reddit posts, a few headlines and
new newsletter posts, builds one email, sends it, and stops. No "load more".

Uses only Python's standard library. Settings live in config.json next to this file.
Secrets come from environment variables (GitHub Actions secrets):
  MAIL_TO                                                - where the paper goes
  RESEND_API_KEY                                         - send through Resend (no 2-step login needed), or:
  SMTP_HOST, SMTP_PORT, SMTP_USER, SMTP_PASS             - send through any email account
  REDDIT_CLIENT_ID, REDDIT_CLIENT_SECRET                 - optional, only if Reddit blocks GitHub
Run with --dry-run to write paper.html without sending anything.
"""
import base64
import datetime as dt
import email.utils
import html
import json
import os
import random
import re
import smtplib
import sys
import traceback
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET
from email.mime.multipart import MIMEMultipart
from email.mime.text import MIMEText
from zoneinfo import ZoneInfo

HERE = os.path.dirname(os.path.abspath(__file__))
CONFIG = json.load(open(os.path.join(HERE, "config.json"), encoding="utf-8"))
TZ = ZoneInfo(CONFIG.get("timezone", "UTC"))
NOW = dt.datetime.now(TZ)
UA = "MorningPaper/1.0 (personal daily digest; github.com/Oilgasms/growup-blocker)"
problems = []  # sections that failed, listed quietly at the bottom


# ---------------------------------------------------------------- helpers
def fetch(url, headers=None, data=None, timeout=25):
    h = {"User-Agent": UA}
    h.update(headers or {})
    req = urllib.request.Request(url, headers=h, data=data)
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return r.read()


def fetch_json(url, **kw):
    return json.loads(fetch(url, **kw).decode("utf-8"))


def esc(s):
    return html.escape(str(s or ""), quote=True)


def section(title, body_html):
    return (f'<h2 style="font-family:Georgia,serif;font-size:20px;border-bottom:2px solid #222;'
            f'margin:28px 0 10px;padding-bottom:3px">{esc(title)}</h2>{body_html}')


def safe(name):
    """Decorator: if a section fails, the paper still goes out without it."""
    def wrap(fn):
        def inner(*a, **kw):
            try:
                return fn(*a, **kw)
            except Exception as e:  # noqa: BLE001 - we really do want to keep going
                traceback.print_exc()
                problems.append(f"{name}: {type(e).__name__}: {e}")
                return ""
        return inner
    return wrap


def clean_html(raw):
    """Trim newsletter HTML down to things an email app shows nicely."""
    raw = re.sub(r"(?is)<(script|style|iframe|svg|form|button|video|audio|noscript)\b.*?</\1>", "", raw)
    raw = re.sub(r"(?is)<(script|iframe|input|button|source)\b[^>]*>", "", raw)
    raw = re.sub(r'(?i)\son\w+="[^"]*"', "", raw)
    raw = re.sub(r"(?is)<a[^>]*>\s*(<span[^>]*>)?\s*Read more\s*(</span>)?\s*</a>", "", raw)
    raw = re.sub(r"(?i)<img ", '<img style="max-width:100%;height:auto" ', raw)
    return raw


# ---------------------------------------------------------------- weather
WMO = {0: "clear", 1: "mostly clear", 2: "partly cloudy", 3: "cloudy", 45: "foggy", 48: "icy fog",
       51: "light drizzle", 53: "drizzle", 55: "heavy drizzle", 56: "freezing drizzle", 57: "freezing drizzle",
       61: "light rain", 63: "rain", 65: "heavy rain", 66: "freezing rain", 67: "freezing rain",
       71: "light snow", 73: "snow", 75: "heavy snow", 77: "snow grains", 80: "showers", 81: "showers",
       82: "heavy showers", 85: "snow showers", 86: "heavy snow showers", 95: "thunderstorms",
       96: "thunderstorms with hail", 99: "thunderstorms with hail"}


@safe("Weather")
def weather():
    w = CONFIG["weather"]
    q = urllib.parse.urlencode({
        "latitude": w["latitude"], "longitude": w["longitude"], "timezone": CONFIG["timezone"],
        "current": "temperature_2m,apparent_temperature,weather_code,wind_speed_10m",
        "daily": "temperature_2m_max,temperature_2m_min,weather_code,precipitation_probability_max,"
                 "sunrise,sunset,daylight_duration",
        "forecast_days": 1,
    })
    d = fetch_json("https://api.open-meteo.com/v1/forecast?" + q)
    c, day = d["current"], d["daily"]
    hi, lo = round(day["temperature_2m_max"][0]), round(day["temperature_2m_min"][0])
    feels = round(c["apparent_temperature"])
    sky = WMO.get(day["weather_code"][0], "mixed")
    rise = day["sunrise"][0][-5:]
    sset = day["sunset"][0][-5:]
    light = day["daylight_duration"][0] / 3600
    pop = day["precipitation_probability_max"][0] or 0
    if hi >= -15 and pop < 50 and c["wind_speed_10m"] < 25:
        nudge = f"Decent day to get outside. Daylight runs {rise} to {sset}: use some of it."
    elif hi >= -25:
        nudge = "Rough out there, but a short walk at midday still counts."
    else:
        nudge = "Properly cold. Good day for a project indoors (not a screen)."
    body = (f'<p style="font-size:17px;margin:4px 0"><b>{esc(w["place"])}: {round(c["temperature_2m"])}°C now</b> '
            f'(feels like {feels}°C), {esc(sky)} today. High {hi}°, low {lo}°'
            f'{f", {pop}% chance of precipitation" if pop >= 20 else ""}.</p>'
            f'<p style="margin:4px 0">Sunrise {rise} · sunset {sset} · {light:.1f} h of daylight.</p>'
            f'<p style="margin:4px 0;font-style:italic">{esc(nudge)}</p>')
    return section("Weather", body)


# ---------------------------------------------------------------- hockey
def team_name(t):
    place = (t.get("placeName") or {}).get("default", "")
    common = (t.get("commonName") or {}).get("default", "")
    return (f"{place} {common}".strip()) or t.get("abbrev", "?")


@safe("Oilers")
def nhl():
    abbr = CONFIG["nhl_team"]
    sched = fetch_json(f"https://api-web.nhle.com/v1/club-schedule-season/{abbr}/now")
    games = sched.get("games", [])
    done = [g for g in games if g.get("gameState") in ("OFF", "FINAL")]
    upcoming = [g for g in games if g.get("gameState") in ("FUT", "PRE", "LIVE", "CRIT")]
    lines = []
    if done:
        g = done[-1]
        h, a = g["homeTeam"], g["awayTeam"]
        us, them = (h, a) if h.get("abbrev") == abbr else (a, h)
        won = us.get("score", 0) > them.get("score", 0)
        how = (g.get("gameOutcome") or {}).get("lastPeriodType", "")
        how = {"OT": " (OT)", "SO": " (shootout)"}.get(how, "")
        when = dt.datetime.fromisoformat(g["startTimeUTC"].replace("Z", "+00:00")).astimezone(TZ)
        lines.append(f'<p style="font-size:17px;margin:4px 0"><b>{"WIN" if won else "LOSS"}</b> '
                     f'{esc(team_name(us))} {us.get("score")}, {esc(team_name(them))} {them.get("score")}{how} '
                     f'<span style="color:#666">({when:%a %b %-d})</span></p>')
    if upcoming:
        g = upcoming[0]
        h, a = g["homeTeam"], g["awayTeam"]
        home = h.get("abbrev") == abbr
        opp = a if home else h
        when = dt.datetime.fromisoformat(g["startTimeUTC"].replace("Z", "+00:00")).astimezone(TZ)
        day = "Tonight" if when.date() == NOW.date() else f"{when:%A %b %-d}"
        lines.append(f'<p style="margin:4px 0">Next: {day} {"vs" if home else "at"} '
                     f'{esc(team_name(opp))}, {when:%-I:%M %p}.</p>')
    try:
        st = fetch_json("https://api-web.nhle.com/v1/standings/now")
        for t in st.get("standings", []):
            if (t.get("teamAbbrev") or {}).get("default") == abbr:
                rec = f'{t.get("wins")}-{t.get("losses")}-{t.get("otLosses")}'
                lines.append(f'<p style="margin:4px 0;color:#444">{rec}, {t.get("points")} pts · '
                             f'{ordinal(t.get("divisionSequence"))} in the {esc(t.get("divisionName"))}</p>')
    except Exception as e:  # standings are a bonus
        problems.append(f"Standings: {e}")
    return section("Oilers", "".join(lines) or "<p>No games found.</p>")


def ordinal(n):
    try:
        n = int(n)
    except (TypeError, ValueError):
        return str(n)
    suf = "th" if 10 <= n % 100 <= 20 else {1: "st", 2: "nd", 3: "rd"}.get(n % 10, "th")
    return f"{n}{suf}"


# ---------------------------------------------------------------- reddit
_reddit_token = None


def reddit_get(path):
    """Public JSON first; if Reddit refuses GitHub's servers, use app keys (if given)."""
    global _reddit_token
    if _reddit_token is None:
        try:
            return fetch_json("https://www.reddit.com" + path)
        except urllib.error.HTTPError as e:
            cid, secret = os.environ.get("REDDIT_CLIENT_ID"), os.environ.get("REDDIT_CLIENT_SECRET")
            if e.code not in (401, 403, 429) or not cid or not secret:
                raise
            auth = base64.b64encode(f"{cid}:{secret}".encode()).decode()
            tok = fetch_json("https://www.reddit.com/api/v1/access_token",
                             headers={"Authorization": f"Basic {auth}"},
                             data=b"grant_type=client_credentials")
            _reddit_token = tok["access_token"]
    return fetch_json("https://oauth.reddit.com" + path,
                      headers={"Authorization": f"bearer {_reddit_token}"})


def post_image(p):
    url = p.get("url_overridden_by_dest") or p.get("url") or ""
    if re.search(r"\.(jpe?g|png|gif|webp)(\?|$)", url, re.I):
        return url
    if p.get("is_gallery") and p.get("media_metadata"):
        first = next(iter(p["media_metadata"].values()))
        src = (first.get("s") or {}).get("u")
        if src:
            return html.unescape(src)
    imgs = (p.get("preview") or {}).get("images") or []
    if imgs and not p.get("is_video"):
        return html.unescape(imgs[0]["source"]["url"])
    return None


@safe("Reddit")
def reddit_sub(cfg):
    sub, want, ncom = cfg["sub"], cfg.get("posts", 5), cfg.get("comments", 0)
    data = reddit_get(f"/r/{sub}/top.json?t=day&limit={want * 3}&raw_json=1")
    out, n = [], 0
    for child in data["data"]["children"]:
        p = child["data"]
        if p.get("stickied") or p.get("is_video") or p.get("over_18"):
            continue
        url = p.get("url_overridden_by_dest") or ""
        if re.search(r"(youtube\.com|youtu\.be|streamable|v\.redd\.it|tiktok|clips?\.|streamja|gfycat)", url, re.I):
            continue  # no short-form video in this paper
        n += 1
        parts = [f'<p style="margin:16px 0 4px;font-size:16px"><b>{n}. {esc(p["title"])}</b> '
                 f'<span style="color:#666;font-size:13px">▲{p.get("score", 0):,} · '
                 f'{p.get("num_comments", 0):,} comments</span></p>']
        img = post_image(p)
        if img:
            parts.append(f'<img src="{esc(img)}" alt="" style="max-width:100%;height:auto;border:1px solid #ccc">')
        text = (p.get("selftext") or "").strip()
        if text:
            short = text if len(text) <= 700 else text[:700].rsplit(" ", 1)[0] + "…"
            parts.append(f'<p style="margin:4px 0;white-space:pre-wrap">{esc(short)}</p>')
        if ncom:
            try:
                thread = reddit_get(f"/comments/{p['id']}.json?limit={ncom + 2}&depth=1&sort=top&raw_json=1")
                coms = [c["data"] for c in thread[1]["data"]["children"]
                        if c.get("kind") == "t1" and not c["data"].get("stickied")][:ncom]
                for c in coms:
                    body = c.get("body", "")
                    body = body if len(body) <= 400 else body[:400].rsplit(" ", 1)[0] + "…"
                    parts.append(f'<p style="margin:4px 0 4px 14px;padding-left:8px;border-left:3px solid #ddd;'
                                 f'font-size:14px">{esc(body)} <span style="color:#888">— {esc(c.get("author"))}'
                                 f'</span></p>')
            except Exception as e:
                problems.append(f"r/{sub} comments: {e}")
        out.append("".join(parts))
        if n >= want:
            break
    note = f'<p style="color:#666;font-size:13px;margin:0">{esc(cfg["note"])}</p>' if cfg.get("note") else ""
    return section(f"r/{sub}: today's top {n}", note + "".join(out))


# ---------------------------------------------------------------- feeds
NS = {"content": "http://purl.org/rss/1.0/modules/content/", "dc": "http://purl.org/dc/elements/1.1/"}


def parse_feed(url):
    root = ET.fromstring(fetch(url))
    items = []
    for it in root.iter("item"):
        def t(tag):
            el = it.find(tag, NS)
            return (el.text or "").strip() if el is not None and el.text else ""
        when = None
        if t("pubDate"):
            try:
                when = email.utils.parsedate_to_datetime(t("pubDate"))
            except (TypeError, ValueError):
                pass
        items.append({"title": t("title"), "link": t("link"), "summary": t("description"),
                      "content": t("content:encoded"), "author": t("dc:creator"), "when": when})
    return items


@safe("Headlines")
def headlines(cfg):
    items = parse_feed(cfg["feed"])[: cfg.get("count", 5)]
    rows = []
    for i in items:
        summary = re.sub(r"<[^>]+>", "", html.unescape(i["summary"]))
        rows.append(f'<p style="margin:10px 0 2px"><b>{esc(i["title"])}</b></p>'
                    f'<p style="margin:0 0 6px;color:#333">{esc(summary)}</p>')
    return section(cfg["name"], "".join(rows))


@safe("Newsletters")
def newsletter(cfg):
    cutoff = NOW - dt.timedelta(hours=CONFIG.get("newsletter_lookback_hours", 26))
    fresh = [i for i in parse_feed(cfg["feed"]) if i["when"] and i["when"] >= cutoff]
    if not fresh:
        return section(cfg["name"], '<p style="color:#666">Nothing new today.</p>')
    parts = []
    for i in fresh:
        by = f' <span style="color:#666">by {esc(i["author"])}</span>' if i["author"] else ""
        body = clean_html(i["content"]) if i["content"] else f'<p>{esc(re.sub(r"<[^>]+>", "", i["summary"]))}</p>'
        parts.append(f'<h3 style="font-family:Georgia,serif;margin:14px 0 4px">{esc(i["title"])}</h3>'
                     f'<p style="margin:0 0 8px">{by}</p><div style="font-size:16px;line-height:1.5">{body}</div>')
    return section(cfg["name"], "<hr>".join(parts))


# ---------------------------------------------------------------- challenge
CHALLENGES = [
    "Cook something you've never made before.", "Call someone you haven't talked to in a month.",
    "Go for a walk with no phone. Notice three things you've never noticed.", "Read 20 pages of a real book.",
    "Fix one small thing in the house you've been ignoring.", "Write a letter (on paper) to someone.",
    "Do 50 pushups, spread through the day.", "Learn one card trick or one chord.",
    "Go somewhere in Whitehorse you've never been, even just a different trail.",
    "Make breakfast for someone else.", "Sit outside for 10 minutes. That's it.",
    "Clean out one drawer.", "Play a board game or cards tonight.", "Sharpen the knives. Then use them.",
    "Plan a weekend trip with no screens involved.", "Write down three things that went well yesterday.",
    "Go to bed 30 minutes early with a book.", "Teach someone something you know.",
    "Skate, ski, or snowshoe for an hour (season permitting).", "Bake bread. It takes all day; that's the point.",
    "Visit the library and take out one thing at random.", "Fix or build something with your hands.",
    "Have a meal with no screens anywhere in the room.", "Do a crossword or sudoku on paper.",
    "Get to know one neighbour a little better.", "Go to a local game, show, or event in person.",
    "Stretch for 15 minutes.", "Look at the stars tonight (or the northern lights, if you're lucky).",
]


def challenge():
    rnd = random.Random(NOW.strftime("%Y-%m-%d"))
    return section("Today's offline challenge", f'<p style="font-size:17px">{esc(rnd.choice(CHALLENGES))}</p>')


# ---------------------------------------------------------------- assemble
def build():
    parts = [weather(), nhl()]
    parts += [reddit_sub(r) for r in CONFIG.get("reddit", [])]
    parts += [headlines(h) for h in CONFIG.get("headlines", [])]
    parts += [newsletter(n) for n in CONFIG.get("newsletters", [])]
    parts.append(challenge())
    footer = ('<p style="text-align:center;font-family:Georgia,serif;font-size:20px;margin:36px 0 8px">'
              '<b>That\'s everything.</b></p><p style="text-align:center;margin:0 0 20px">Go outside.</p>')
    if problems:
        footer += ('<p style="color:#999;font-size:12px">Couldn\'t load today: '
                   + esc("; ".join(problems)) + "</p>")
    date = NOW.strftime("%A, %B %-d, %Y")
    return f"""<!DOCTYPE html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"></head>
<body style="margin:0;background:#f4f1ea">
<div style="max-width:640px;margin:0 auto;padding:14px;background:#fffdf8;color:#111;
font-family:Georgia,'Times New Roman',serif;font-size:15px;line-height:1.4">
<h1 style="text-align:center;font-size:30px;margin:6px 0 0;letter-spacing:1px">{esc(CONFIG["title"])}</h1>
<p style="text-align:center;margin:2px 0 6px;border-top:1px solid #111;border-bottom:3px double #111;
padding:3px 0;font-size:13px">{esc(date)} · One edition. No refills.</p>
{''.join(p for p in parts if p)}
{footer}
</div></body></html>"""


def to_text(page):
    t = re.sub(r"(?is)<(style|script)\b.*?</\1>", "", page)
    t = re.sub(r"(?i)<br\s*/?>|</p>|</h[1-3]>|<hr>", "\n", t)
    t = re.sub(r"(?i)<img [^>]*>", "[image]\n", t)
    t = html.unescape(re.sub(r"<[^>]+>", "", t))
    return re.sub(r"\n{3,}", "\n\n", t).strip()


def send(page):
    subject = f'{CONFIG["title"]}: {NOW:%a %b %-d}'
    to = os.environ["MAIL_TO"]
    if os.environ.get("RESEND_API_KEY"):
        # Resend's free tier: without your own domain it sends from onboarding@resend.dev,
        # and only to the address you signed up with. That's all this paper needs.
        body = json.dumps({"from": f'{CONFIG["title"]} <onboarding@resend.dev>', "to": [to],
                           "subject": subject, "html": page, "text": to_text(page)}).encode()
        res = fetch("https://api.resend.com/emails", data=body, headers={
            "Authorization": f'Bearer {os.environ["RESEND_API_KEY"]}', "Content-Type": "application/json"})
        print("Sent via Resend:", res.decode()[:200])
        return
    msg = MIMEMultipart("alternative")
    msg["Subject"] = subject
    msg["From"] = os.environ["SMTP_USER"]
    msg["To"] = to
    msg.attach(MIMEText(to_text(page), "plain", "utf-8"))
    msg.attach(MIMEText(page, "html", "utf-8"))
    host = os.environ.get("SMTP_HOST") or "smtp.gmail.com"
    port = int(os.environ.get("SMTP_PORT") or "465")
    if port == 465:
        s = smtplib.SMTP_SSL(host, port, timeout=60)
    else:
        s = smtplib.SMTP(host, port, timeout=60)
        s.starttls()
    with s:
        s.login(os.environ["SMTP_USER"], os.environ["SMTP_PASS"])
        s.send_message(msg)
    print("Sent.")


if __name__ == "__main__":
    page = build()
    out = os.path.join(os.getcwd(), "paper.html")
    open(out, "w", encoding="utf-8").write(page)
    print(f"Wrote {out} ({len(page):,} bytes). Problems: {problems or 'none'}")
    can_send = os.environ.get("MAIL_TO") and (os.environ.get("RESEND_API_KEY") or os.environ.get("SMTP_PASS"))
    if "--dry-run" in sys.argv or not can_send:
        print("Dry run: not sending. Text version:\n" + "-" * 60)
        print(to_text(page)[:6000])
    else:
        send(page)
