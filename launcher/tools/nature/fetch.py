#!/usr/bin/env python3
"""Fetches NatureBoy's photos and bird calls from Wikimedia Commons (see sources.txt).

    python3 fetch.py            # download what's missing, then rewrite the credits
    python3 fetch.py --find "Animal track" "Lynx"   # list photo and sound files on Wikipedia pages

Photos become black and white, 720 px wide, contrast stretched, for the e-ink screen.
Recordings are trimmed to 30 seconds and faded out (needs ffmpeg). Only free licences are kept;
each file's author and licence go in CREDITS.txt next to it. Wikimedia rate-limits busy addresses:
the script waits and retries politely.
"""
import hashlib, io, json, os, re, subprocess, sys, time, urllib.parse, urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, "..", "..", "assets", "nature")
UA = {"User-Agent": "growup-launcher-build/1.0 (personal app; one-off asset fetch)"}
FREE = re.compile(r"^(CC0|Public domain|PD|CC BY(-SA)? [0-9.]+)", re.I)


def get(url, tries=6):
    for i in range(tries):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=60) as r:
                return r.read()
        except urllib.error.HTTPError as e:
            if e.code != 429 or i == tries - 1: raise
            time.sleep(60 * (i + 1))


def api(**q):
    q.update(format="json")
    return json.loads(get("https://en.wikipedia.org/w/api.php?" + urllib.parse.urlencode(q)))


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
                iiprop="url|extmetadata", iiurlwidth=720, iiextmetadatafilter="LicenseShortName|Artist")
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
            }
        time.sleep(2)
    return out


def photo(data, dst):
    from PIL import Image, ImageOps
    im = Image.open(io.BytesIO(data))
    im = ImageOps.exif_transpose(im).convert("L")
    if im.width > 720: im = im.resize((720, round(im.height * 720 / im.width)), Image.LANCZOS)
    im = ImageOps.autocontrast(im, cutoff=1)
    im.save(dst, "JPEG", quality=82, optimize=True)


def audio(data, dst, ext):
    tmp = dst + ".src" + ext
    open(tmp, "wb").write(data)
    subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", tmp, "-t", "30", "-af", "afade=t=out:st=28:d=2",
                    "-ac", "1", "-c:a", "libvorbis", "-q:a", "3", dst], check=True)
    os.remove(tmp)


def main():
    rows = [l.split("|") for l in open(os.path.join(HERE, "sources.txt")) if l.strip() and not l.startswith("#")]
    rows = [[x.strip() for x in r] for r in rows]
    meta = info([r[2] for r in rows])
    credits = {"photo": [], "audio": []}
    for kind, id_, name in rows:
        m = meta.get(name, {})
        if not FREE.match(m.get("licence", "")):
            print("skip (licence %r): %s" % (m.get("licence"), name)); continue
        folder = os.path.join(ASSETS, "tracks" if kind == "photo" else "birds")
        os.makedirs(folder, exist_ok=True)
        dst = os.path.join(folder, id_ + (".jpg" if kind == "photo" else ".ogg"))
        if not os.path.exists(dst):
            data = get(m["thumb"] if kind == "photo" else m["url"])
            (photo(data, dst) if kind == "photo" else audio(data, dst, os.path.splitext(name)[1]))
            print("got", id_)
            time.sleep(5)
        credits[kind].append("%s|%s|%s|%s" % (id_, name, m["author"] or "unknown", m["licence"]))
    head = "## id|Commons file|author|licence. From Wikimedia Commons (commons.wikimedia.org/wiki/File:<file>).\n"
    for kind, lines in credits.items():
        if lines:
            open(os.path.join(ASSETS, "tracks" if kind == "photo" else "birds", "CREDITS.txt"), "w").write(head + "\n".join(lines) + "\n")


def find(pages):
    for page in pages:
        d = api(action="parse", page=page, prop="images")
        files = [f for f in d["parse"]["images"] if re.search(r"\.(jpe?g|png|ogg|oga|mp3|wav|flac)$", f, re.I)]
        print("==", page); [print("  ", f.replace("_", " ")) for f in files]
        time.sleep(2)


if __name__ == "__main__":
    find(sys.argv[2:]) if sys.argv[1:2] == ["--find"] else main()
