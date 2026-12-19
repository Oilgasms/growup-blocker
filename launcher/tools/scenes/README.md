# Sound scenes

The drawings for the Sounds tool, worked out in plain Java. They are in the app as `SceneArt.java`
(the used scenes only, with the still parts of rain and river cached) and printed by `SoundsActivity.Scene`.

- `Art.java` draws each scene as a brightness field (`b[]`, 1 = white, 0 = ink) and steps it one frame every 160 ms (`step()`).
- `Render.java` prints frames to PNG in a chosen style. The chosen style is **receipt**: black and white halftone, printed light with a slight wobble per line, like a thermal printer. Each scene sits on a receipt slip (see `preview-receipt.png`).

```bash
javac Art.java Render.java
mkdir -p out && java -Djava.awt.headless=true Render 0 160 receipt 40 out   # kind, grid, style, frames, folder
```

## The scenes (`kind`)

| kind | scene | method |
|---|---|---|
| 0 | fire, close up | `fireClose()` |
| 1 | rain on the window at night | `rain()` |
| 2 | ocean: a beach at dusk | `beach()` |
| 3 | river, side on, under the spruce | `stream()` |
| 4 | northern lights over a lake | `aurora()` |
| 5 | night train | `train()` |
| 6 | library (in place of the fan) | `library()` |

`fireplace()`, `ocean()`, `snow()`, `fan()`, `pipe()` and `river()` are earlier drafts that are no longer used. Delete them when porting.

## Still to do

1. ~~Port to the app~~: done. Frames are worked out on a background thread and printed to a bitmap.
   River and library now have their own synth sounds in place of snowstorm and fan.
2. **The mixer** (see `mixer-mockup.png`): each scene gets layers, each with an 8-step level. On a layer, ◂ ▸ sets its level and OK mutes it. There are named presets, and **drift** slowly moves the levels on its own.
   - fireplace: crackle, flames, embers, pops, chimney wind, rain on the roof
   - library: hearth, rain on the glass, wind in the eaves, quill, pages, clock, timbers, far bells
   - ocean: surf, foam on the sand, deep swell, wind, gulls
   - river: current, rapids, trickle, wind in the spruce, rain on the water
   - rain: light, heavy, drips, roof, far thunder, wind
   - night train: wheels, rail joints, the carriage, rain on the glass, far horn
   - northern lights: wind, ice on the lake, spruce creak, hush
3. **Real recordings:** CC0 only, from Freesound. The API key is a network secret for freesound.org, header `Authorization: Token …`, kept in the environment and never in the repo. Make seamless loops and keep the source, author and licence of each clip in a credits file.
