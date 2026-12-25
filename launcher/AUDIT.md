# Launcher audit and idea list

A running record for the optimising passes: what was checked, what was fixed, and what's worth doing next.
Each pass adds to the top of the log and works down the idea list.

## Pass 1 · 25 Dec 2026

### How it was checked
- **Every screen opened in a simulator** (Robolectric): all 36 screens are opened with no data, walked with the
  D-pad and keys, paused and resumed, OK pressed, backed out and closed. No crashes.
- **The computer page**: every tab opened in a real browser against an empty phone. No script errors.
- **Read by hand**: alarms and the ring screen, backups, the Wi-Fi server (size limits, timeouts, the login
  lock-out), background audio and what keeps the phone awake, the SMS send path, notification handling, Android 14
  rules (PendingIntent flags, broadcast receivers, foreground-service types), and what refreshes at midnight.
  All sound, apart from the alarm problem below.

### Fixed
- **Alarms could fail after a night-time restart.** Android sometimes restarts overnight (an update). Until the
  PIN was entered, the launcher couldn't read its own alarm list, so alarms weren't set again and the ring screen
  couldn't open. The clock's settings now live in the phone's device storage, which can be read before unlocking.
  The old file is moved over the first time.
- **An alarm could ring silent.** If the chosen alarm sound was missing or unreadable, there was no sound at all.
  It now falls back to the default alarm, then the ringtone, then the notification sound, then plain beeps on the
  alarm channel.
- Backups include the clock's settings from their new place, and alarms are set again straight after a restore.
- (Earlier today) diary pictures: look-ups go one at a time, and failed ones are retried in 30 minutes instead
  of a week.

### Added
- **Aurora knock.** On a dark night with Kp 3 or more and a sky at least half clear (or a Kp 5 storm whatever
  the cloud): a red line on HOME and on the night clock, plus one quiet notification a night. It's checked about
  hourly in the background and needs no network in daylight. Nothing in summer, when the nights aren't dark.
  Setup ticks: `aurora` (the line) and `auroraknock` (the notification).
- **Birthdays on HOME.** This week's, from contacts (up to 3): "BIRTHDAY · MOM · TURNS 65 · TODAY", today's in
  red. OK opens the person, ready to call or text. Setup tick: `birthdays`.
- **Morning slip.** Stopping an alarm between 3 and 11 am prints the day: weather, daylight, today's calendar,
  birthdays, the to-do list. START THE DAY or Back closes it. Snooze and timers are unchanged. Setup tick:
  `morningslip`.
- **On this day.** Under the date on TODAY: "A YEAR AGO TODAY · WATCHED PADDINGTON 2 ★★★★½", taken from the
  diary 1 to 5 years back (or a month back while the diary is young). Setup tick: `onthisday`.
- The TODAY date line says MERRY CHRISTMAS, LAST DAY OF THE YEAR and HAPPY NEW YEAR on the day.

### Not verified on the phone yet
- The aurora thresholds (Kp 3, 50% cloud) are a first guess for Whitehorse; adjust them to taste.
- Birthdays depend on how the contacts app stores dates; the common formats are handled and tested.
- The morning slip has only been seen in the simulator, not after a real alarm.

### Known and not fixed
- The app's signing key (`growup.keystore`) and its password are in this public repo. Anyone could sign an
  update that installs over this one. Fixing it means a new key and a one-time reinstall, so it's the user's call.

## Idea list (ranked)

Ranked by how much each one would improve the day against how much work it is. ✓ = done.

1. **Your 2026, printed** (timely: before 1 Jan). A year-end receipt on the computer DIARY: films (count, top
   rated, most rewatched), books finished, the most-played song of each month, French minutes, workouts, Bible
   streak. Printable.
2. **Evening slip / close the day.** At bedtime or when the phone goes on the charger after 21:00: tomorrow's
   first alarm, the overnight low, tomorrow's first event, what's left on the list ("carry over?").
3. **Game-day line.** "OILERS TONIGHT · 7:00 · vs CGY" on HOME on game days; the score when it's over.
4. **Powder day.** "12 CM NEW AT SIMA" on HOME when Mount Sima reports fresh snow and the hill is open.
5. **Streak keeper.** One evening nudge if a streak (Bible, French, workout) would break tonight; quiet otherwise.
6. **Plug in the car** (if wanted): on evenings when the low is −20° or colder, a line on HOME.
7. **Weekly receipt.** Sunday evening on the computer: the week in films, books, songs, workouts, French.
8. **Quick capture.** A hold on a key from anywhere on HOME to dictate a to-do or a note.
9. **Reading pace.** "At this pace you finish DUNE on 9 Jan" on the book line.
10. Done this pass: ✓ morning slip, ✓ aurora knock, ✓ birthdays, ✓ on this day, ✓ holiday lines.
