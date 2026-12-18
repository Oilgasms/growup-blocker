"""Builds launcher/assets/bible/ from the public-domain World English Bible (npm "world-english-bible")
and the M'Cheyne plan table.  python3 make_bible.py <web json dir> <plan.json> <out dir>

Per book, <file>.gz, one line each:  C n (chapter) · P (paragraph) · S (stanza) · H\ttext (heading)
· n\ttext (prose, verse n) · n\t>text (a line of poetry, verse n).
books.txt: file<TAB>Name<TAB>chapters, in Bible order.  plan.txt: 365 days of "ref|ref|ref|ref"."""
import gzip, json, os, re, sys

ORDER = """genesis Genesis|exodus Exodus|leviticus Leviticus|numbers Numbers|deuteronomy Deuteronomy|joshua Joshua|judges Judges|ruth Ruth|1samuel 1 Samuel|2samuel 2 Samuel|1kings 1 Kings|2kings 2 Kings|1chronicles 1 Chronicles|2chronicles 2 Chronicles|ezra Ezra|nehemiah Nehemiah|esther Esther|job Job|psalms Psalm|proverbs Proverbs|ecclesiastes Ecclesiastes|songofsolomon Song of Songs|isaiah Isaiah|jeremiah Jeremiah|lamentations Lamentations|ezekiel Ezekiel|daniel Daniel|hosea Hosea|joel Joel|amos Amos|obadiah Obadiah|jonah Jonah|micah Micah|nahum Nahum|habakkuk Habakkuk|zephaniah Zephaniah|haggai Haggai|zechariah Zechariah|malachi Malachi|matthew Matthew|mark Mark|luke Luke|john John|acts Acts|romans Romans|1corinthians 1 Corinthians|2corinthians 2 Corinthians|galatians Galatians|ephesians Ephesians|philippians Philippians|colossians Colossians|1thessalonians 1 Thessalonians|2thessalonians 2 Thessalonians|1timothy 1 Timothy|2timothy 2 Timothy|titus Titus|philemon Philemon|hebrews Hebrews|james James|1peter 1 Peter|2peter 2 Peter|1john 1 John|2john 2 John|3john 3 John|jude Jude|revelation Revelation"""

src, plan, out = sys.argv[1:4]
os.makedirs(out, exist_ok=True)
books = [b.split(" ", 1) for b in ORDER.split("|")]
name_of = {}
idx = []
for f, name in books:
    lines, ch, last, heads = [], 0, None, []
    for o in json.load(open(os.path.join(src, f + ".json"))):
        t = o["type"]
        if "chapterNumber" in o and o["chapterNumber"] != ch:
            ch = o["chapterNumber"]
            lines.append("C %d" % ch)
        if t == "paragraph start": last = "P"
        elif t == "stanza start": last = "S"
        elif t == "header": heads.append("H\t" + re.sub(r"\s+", " ", o["value"]).strip())   # belongs to what follows
        elif t in ("paragraph text", "line text"):
            v = re.sub(r"\s+", " ", o["value"]).strip()
            if not v: continue
            lines += heads; heads = []
            if last: lines.append(last); last = None
            lines.append("%d\t%s%s" % (o["verseNumber"], ">" if t == "line text" else "", v))
    with gzip.open(os.path.join(out, f + ".gz"), "wt", encoding="utf-8", compresslevel=9) as g:
        g.write("\n".join(lines) + "\n")
    idx.append("%s\t%s\t%d" % (f, name, ch))
    key = re.sub(r"[^a-z0-9]", "", name.lower())
    name_of[key] = name
open(os.path.join(out, "books.txt"), "w").write("\n".join(idx) + "\n")

alias = {"1thes": "1 Thessalonians", "2thes": "2 Thessalonians", "songofsongs": "Song of Songs", "psalm": "Psalm"}
days = []
for d in json.load(open(plan))["plan"]:
    refs = []
    for r in d:
        m = re.fullmatch(r"(.+?) ?(\d+(?::\d+)?(?:-\d+(?::\d+)?)?)", r.strip())
        k = re.sub(r"[^a-z0-9]", "", m.group(1).lower())
        name = alias.get(k) or name_of[k]
        refs.append(name + " " + m.group(2))
    days.append("|".join(refs))
assert len(days) == 365
open(os.path.join(out, "plan.txt"), "w").write("\n".join(days) + "\n")
