# GrowUp Launcher: design rules

A phone home screen printed like a thermal receipt, for an e-ink screen and a d-pad.

1. **One page, one job.** HOME is the time and people. NOW PLAYING and LISTEN are audio.
   TODAY is your daily practice, four lines: workout, bible, french, chess. Everything you check rather
   than practise (hockey, F1, films, to do) and the handy apps live in TOOLS on the APPS page.
2. **Ink on paper.** The launcher prints in black, with one grey for small print. Colour is kept
   for the few places it means something: unread (red) and drafts (blue) in Messages, routes and
   pins on maps, and the optional Thermo-Autochrome roll and raccoon.
3. **Still unless you act.** Things move when you press something: the raccoon walks to what
   you picked, folds print open. The flip clock turning once a minute is one exception; the desk
   phone's red MESSAGE WAITING lamp, blinking while voicemail waits, is the other.
4. **Same key, same meaning.**
   - OK goes in: it opens a page or app, or folds a line open (`▸` folds, `↗` leaves the launcher).
   - Hold updates a live line (hockey, F1, films), or deletes something you made (a to-do, a city).
     It never hides anything else.
   - Every page says what's above and below it: `↑ HOME` at the top, `TODAY ↓` at the bottom.
5. **Printed, not glowing.** Use receipt rules, dashed leaders and type. There are no app icons;
   the 8-bit raccoon is the one picture.
6. **One press.** Anything you do daily is one press from its page.
7. **Fits the screen.** HOME, NOW PLAYING and LISTEN are exactly one screen; only TODAY scrolls.

## Tools

The TOOLS on the APPS page (bible, passes, memo, chess, tuner) are small pages of their own, built on
`ToolActivity`: `← BACK`, a big title, a line under it, a heavy rule, then dotted-leader rows. OK opens or
plays, hold deletes what you made, BACK goes up one level. They work with no signal, except chess, which
reads chess.com. Moving pictures (the cassette's reels, the tuner's needle) move only while they're
recording, playing or listening, a few frames a second.

NatureBoy is a Yukon field guide in `assets/nature`: tracks, birds, knots and animal safety, all offline.
Track photos and bird calls come from Wikimedia Commons through `tools/nature/fetch.py`, in black and white,
with credits beside them; until a track has a photo, `Prints.java` draws it to scale.

French follows how people actually learn a language: sound before spelling, whole phrases rather than
lone words (nouns always with le or la), saying the answer out loud rather than picking it, spaced
repeats (1, 3, 7, 16, 35… days), and a little every day. The lessons are in `assets/french/lessons.txt`.
