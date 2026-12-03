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
