#!/usr/bin/env python3
"""Fetches NatureBoy's photos and bird calls from Wikimedia Commons (see sources.txt).

    python3 fetch.py            # download what's missing, then rewrite the credits
    python3 fetch.py --find "Animal track" "Lynx"   # list photo and sound files on Wikipedia pages

GitHub runs it (.github/workflows/nature.yml) whenever sources.txt changes, and commits the results.

Photos are kept in colour, 960 px wide (a standard Wikimedia thumbnail size); the app prints them like an old field guide.
Recordings are trimmed to 30 seconds and faded out (needs ffmpeg). Only free licences are kept;
each file's author and licence go in CREDITS.txt next to it. Wikimedia rate-limits busy addresses:
the script waits and retries politely.
"""
import hashlib, io, json, os, re, subprocess, sys, time, urllib.parse, urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, "..", "..", "assets", "nature")
UA = {"User-Agent": "GrowUpLauncher-NatureBoy/1.0 (https://github.com/Oilgasms/growup-blocker) python-urllib"}
FREE = re.compile(r"^(CC0|Public domain|PD|CC BY(-SA)? [0-9.]+)", re.I)


def get(url, tries=4):
    for i in range(tries):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=60) as r:
                return r.read()
        except urllib.error.HTTPError as e:
            if e.code != 429 or i == tries - 1: raise
            wait = int(e.headers.get("Retry-After") or 0) or 20 * (i + 1)
            print("rate-limited, waiting %ds" % wait, flush=True)
            time.sleep(min(wait, 120))


def api(**q):
    q.update(format="json")
    return json.loads(get("https://commons.wikimedia.org/w/api.php?" + urllib.parse.urlencode(q)))


def original(name):
    n = name.replace(" ", "_")
    h = hashlib.md5(n.encode()).hexdigest()
    return "https://upload.wikimedia.org/wikipedia/commons/%s/%s/%s" % (h[0], h[:2], urllib.parse.quote(n))


def info(names):
    """Licence, author and thumbnail URL per file, 40 at a time."""
    out = {}
    for i in range(0, len(names), 40):
        chunk = names[i:i + 40]
        d = api(action="query", titles="|".join("File:" + n for n in chunk), prop="imageinfo",
                iiprop="url|extmetadata", iiurlwidth=960, iiextmetadatafilter="LicenseShortName|Artist")
        norm = {x["to"]: x["from"] for x in d["query"].get("normalized", [])}
        for p in d["query"]["pages"].values():
            ii = (p.get("imageinfo") or [{}])[0]
            m = ii.get("extmetadata", {})
            title = norm.get(p["title"], p["title"])[5:]
            out[title] = {
                "licence": m.get("LicenseShortName", {}).get("value", ""),
                "author": re.sub(r"<[^>]+>", "", m.get("Artist", {}).get("value", "")).strip(),
                "thumb": ii.get("thumburl") or ii.get("url"),
                "url": ii.get("url"),
                "width": min(960, ii.get("thumbwidth") or ii.get("width") or 0),
            }
        time.sleep(2)
    return out


def stale(path, width):
    """True for a photo saved before they were kept in colour and 960 px wide, so it is fetched again."""
    from PIL import Image
    im = Image.open(path)
    return im.mode == "L" or im.width < width - 8


def photo(data, dst):
    from PIL import Image, ImageOps
    im = Image.open(io.BytesIO(data))
    im = ImageOps.exif_transpose(im)
    if im.mode in ("RGBA", "LA", "P"):                               # diagrams: transparent means paper
        im = im.convert("RGBA")
        bg = Image.new("RGBA", im.size, (255, 255, 255, 255))
        im = Image.alpha_composite(bg, im)
    im = im.convert("RGB")                                         # in colour: the app prints it (Guide.java)
    if im.width > 960: im = im.resize((960, round(im.height * 960 / im.width)), Image.LANCZOS)
    im = ImageOps.autocontrast(im, cutoff=0.5, preserve_tone=True)
    im.save(dst, "JPEG", quality=80, optimize=True, progressive=True)


def audio(data, dst, ext):
    tmp = dst + ".src" + ext
    open(tmp, "wb").write(data)
    subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", tmp, "-t", "30", "-af", "afade=t=out:st=28:d=2",
                    "-ac", "1", "-c:a", "libvorbis", "-q:a", "3", dst], check=True)
    os.remove(tmp)


def search(words, n=12):
    for i in range(4):
        try:
            d = api(action="query", list="search", srnamespace=6, srlimit=n, srsearch=words)
        except Exception as e:
            print("search failed:", words, e); return []
        if "query" in d: break
        if (d.get("error") or {}).get("code") != "cirrussearch-too-busy-error" or i == 3:
            print("search failed:", words, (d.get("error") or {}).get("code")); return []
        time.sleep(15 * (i + 1))                                    # "search is too busy": wait, try again
    return [x["title"][5:] for x in d["query"]["search"] if re.search(r"\.(jpe?g|png|svg)$", x["title"], re.I)]


def main():
    rows = [l.rstrip("\n").split("|") for l in open(os.path.join(HERE, "sources.txt")) if l.strip() and not l.startswith("#")]
    rows = [[x.strip() for x in r] for r in rows]
    wanted = [(k, f, n) for k, f, *n in rows]
    meta = info(sorted({n[0] for k, f, n in wanted if k != "find"}))
    credits = {}
    for kind, fid, n in wanted:
        if kind == "find": continue
        name = n[0]
        m = meta.get(name, {})
        if not FREE.match(m.get("licence", "")):
            print("skip (licence %r): %s" % (m.get("licence"), name)); continue
        folder, id_ = fid.split("/")
        ext = ".jpg" if kind == "photo" else ".ogg"
        dst = os.path.join(ASSETS, folder, id_ + ext)
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        if not os.path.exists(dst) or (kind == "photo" and stale(dst, m.get("width", 0))):
            try:
                data = get(m["thumb"] if kind == "photo" else m["url"])
                (photo(data, dst) if kind == "photo" else audio(data, dst, os.path.splitext(name)[1]))
                print("got", fid, flush=True)
            except Exception as e:
                print("failed", fid, e); continue
            time.sleep(2)
        credits.setdefault(folder, []).append("%s%s|%s|%s|%s" % (id_, ext, name, m["author"] or "unknown", m["licence"]))
    head = "## file|Commons file|author|licence. From Wikimedia Commons: commons.wikimedia.org/wiki/File:<Commons file>\n"
    for folder, lines in credits.items():
        open(os.path.join(ASSETS, folder, "CREDITS.txt"), "w").write(head + "\n".join(sorted(lines)) + "\n")
    # find lines: search Commons for track photos to choose from
    review = os.path.join(HERE, "review")
    picks = []
    for kind, fid, words in wanted:
        if kind != "find" or os.path.exists(os.path.join(ASSETS, fid + ".jpg")): continue
        sci, common, what = (words + ["", "", ""])[:3]
        seen = []
        if what:                                                       # leaves, needles, cones, bark...
            qs = ['"%s" (%s)' % (sci, " OR ".join(what.split()))] + ["%s %s" % (common, w) for w in what.split()[:2]]
        else:
            qs = ['"%s" (track OR tracks OR footprint OR footprints)' % sci, "%s tracks snow" % common, "%s track mud" % common]
        for q in qs:
            for f in search(q):
                if f not in seen: seen.append(f)
            time.sleep(1)
        picks += [(fid, f) for f in seen[:8]]
    meta = info(sorted({f for _, f in picks})) if picks else {}
    if picks:
        os.makedirs(review, exist_ok=True)
        lines, count = [], {}
        for fid, f in picks:
            m = meta.get(f, {})
            if not FREE.match(m.get("licence", "")) or count.get(fid, 0) >= 4: continue
            name = fid.replace("/", "-") + "-%d.jpg" % (count.get(fid, 0) + 1)
            try:
                photo(get(m["thumb"]), os.path.join(review, name))
            except Exception as e:
                print("failed", name, e); continue
            count[fid] = count.get(fid, 0) + 1
            lines.append("%s|%s|%s|%s" % (name, f, m["author"] or "unknown", m["licence"]))
            time.sleep(2)
        open(os.path.join(review, "CANDIDATES.txt"), "w").write("\n".join(lines) + "\n")



def find(pages):
    for page in pages:
        d = json.loads(get("https://en.wikipedia.org/w/api.php?" + urllib.parse.urlencode(dict(action="parse", page=page, prop="images", format="json"))))
        files = [f for f in d["parse"]["images"] if re.search(r"\.(jpe?g|png|ogg|oga|mp3|wav|flac)$", f, re.I)]
        print("==", page); [print("  ", f.replace("_", " ")) for f in files]
        time.sleep(2)


if __name__ == "__main__":
    find(sys.argv[2:]) if sys.argv[1:2] == ["--find"] else main()
