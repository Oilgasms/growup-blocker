# Grow Up

A tiny Android app that kicks you out of Reels in Messenger (and out of Facebook)
and shows a retro **GROW UP LOSER** error box instead.

## Install
1. Open the **Releases** page of this repo and download `GrowUp.apk`.
2. Open it on the phone and allow installing from this source if asked.
3. Open **Grow Up**, press **Turn blocker on/off**, and switch on **Grow Up blocker**.
4. Press **Test the popup** to check it works.

## Tuning
If it misses Reels (or fires on the wrong screen), tick **Inspector mode**, open a reel,
then come back to Grow Up and look at "Last Messenger screen". Add a word from there
to the lists and press **Save words**.

## Privacy
No internet permission. It only watches Facebook's apps and stores only its own settings and log on the phone.

## Building
GitHub builds it automatically on every push (see `.github/workflows/build.yml`).
Locally: `./build.sh` (needs Java 17+; downloads the Android SDK on first run).
`growup.keystore` is the signing key: keep it, or future builds won't install over old ones.

---

# Grow Up for Windows (hard Reddit block)

In the `windows` folder, and as `GrowUp-Windows.zip` on the Releases page.

- **Install:** extract the zip, double-click **`1 - Install.cmd`**, and say Yes to the admin prompt. Restart browsers.
- **What it does:** blocks Reddit with the hosts file and browser policies (Edge, Chrome, Brave, Firefox),
  switches off the browsers' own encrypted DNS so they can't go around it, and (on by default) sets the PC's
  DNS to Cloudflare for Families + forces SafeSearch to filter adult sites on any Wi-Fi.
- **Stays on:** a background task (as SYSTEM) puts anything removed back within 5 minutes.
- **Turning it off:** double-click **`Request unlock.cmd`**. 24 hours later everything is removed automatically.
  **`Cancel unlock.cmd`** stops it. **`Status.cmd`** shows what's going on.
- **Settings** (sites, adult filter on/off, delay) are at the top of `GrowUp.ps1`. Change them before installing,
  or edit and run Install again.

Browsers will say they're "managed by your organization": that's the block policy, nothing else.
An admin who knows Windows well can still take it apart by hand; the point is to stop impulse, not experts.
