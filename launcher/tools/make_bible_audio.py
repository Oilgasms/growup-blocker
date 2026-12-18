#!/usr/bin/env python3
"""Builds assets/bible/audio.txt: for each book, the eBible.org folder and one MP3 per chapter.

The recording is Winfred W. Henson's reading of the World English Bible (public domain), at
https://ebible.org/eng-web/audio/. Its file names aren't regular (Genesis_Chapter_One, Psalms-Seventy One,
Proverbs-Chapter 001, a few duplicates marked "(1)"), so each folder is listed and every file matched
to its chapter by the number in its name. Lines: book<TAB>folder/<TAB>file|file|... (chapter order).
Uses curl (the site refuses Python's default downloader). Run from launcher/: python3 tools/make_bible_audio.py
"""
import re, subprocess, sys, urllib.parse as up

BASE = 'https://ebible.org/eng-web/audio/'
W = {'one': 1, 'two': 2, 'three': 3, 'four': 4, 'five': 5, 'six': 6, 'seven': 7, 'eight': 8, 'nine': 9, 'ten': 10,
     'eleven': 11, 'twelve': 12, 'thirteen': 13, 'fourteen': 14, 'fifteen': 15, 'sixteen': 16, 'seventeen': 17,
     'eighteen': 18, 'nineteen': 19, 'twenty': 20, 'thirty': 30, 'forty': 40, 'fourty': 40, 'fifty': 50,
     'sixty': 60, 'seventy': 70, 'eighty': 80, 'ninety': 90}


def get(url):
    return subprocess.run(['curl', '-sSL', '-m', '60', url], capture_output=True, text=True, check=True).stdout


def number(name):
    name = name.lower()
    m = re.search(r'chapter[ _]0*(\d+)\.mp3$', name)
    if m:
        return int(m.group(1))
    run = []
    for t in reversed([t for t in re.split(r'[^a-z]+', name.replace('.mp3', '')) if t]):
        if t in W or t in ('hundred', 'and'):
            run.insert(0, t)
        else:
            break
    if not run:
        return None
    n = 0
    for t in run:
        if t == 'hundred':
            n = (n or 1) * 100
        elif t != 'and':
            n += W[t]
    return n


def main():
    books = [l.rstrip('\n').split('\t') for l in open('assets/bible/books.txt') if l.strip()]
    folders = re.findall(r'href="(\d\d_[^"]+/)"', get(BASE))
    assert len(folders) == len(books) == 66, (len(folders), len(books))
    out = []
    for (key, name, chapters), folder in zip(books, folders):
        files = {}
        for f in re.findall(r'href="([^"]+\.mp3)"', get(BASE + folder), re.I):
            n = number(up.unquote(f))
            if n is None:
                sys.exit('no chapter number in ' + folder + f)
            if n not in files or '(1)' in up.unquote(files[n]):
                files[n] = f
        missing = [c for c in range(1, int(chapters) + 1) if c not in files]
        if missing:
            sys.exit(f'{name}: no recording of chapters {missing}')
        out.append(key + '\t' + folder + '\t' + '|'.join(files[c] for c in range(1, int(chapters) + 1)))
    open('assets/bible/audio.txt', 'w').write('\n'.join(out) + '\n')
    print(len(out), 'books,', sum(int(b[2]) for b in books), 'chapters')


if __name__ == '__main__':
    main()
