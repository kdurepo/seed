# Node-drawn watch screens

Every watch screen here is data, not code, drawn in the look of the S 2.x body-scan HUD: the live 3D body underneath, an edge tick ring, glowing arcs, bracketed chip and card, glass buttons, a speech bubble and the mic.

The renderer (`hubcore/src/main/java/app/s/hub/ui/`) knows only how each part is drawn. It holds no words, colours, sizes, places, angles or icons.

| File | What it holds |
| --- | --- |
| `theme.json` | colours, sizes (for a 450 px screen, scaled to the real one), unscaled numbers, text styles, named places (`slot`), arc geometry, colour levels and icon shapes |
| `text.ko.json` | every word, one file per language |
| `scenes/*.json` | a view (`view.watch`) and demo `data` for it; `body.now.json` is the built-in wearable skill |

Values in a view: `@text.key` reads the text node, `$.a.b` reads the data, a list is joined into one string, anything else is used as written.

Parts: `Ticks`, `Arc`, `Scan`, `Text`, `Chip`, `Button`, `Card` (value + unit with a meter or a wave, or a body line), `Dots`, `Bubble`.
`backdrop` names a layer only the host can draw; `Body3D` is the reconstructed body (BodyGLView on the watch, `Preview.body` off-device).

A missing token, word or value is reported in `Result.missing` and that part is skipped; nothing falls back to a default.

## Preview without a watch

`NodePreview` uses the real Reconstruction and body mesh for the backdrop, so it compiles with the app's plain-Java classes. `Txt` and `R` need small desktop stand-ins (read `strings.xml`); see the commands in the task notes, or reuse the ones that build `tools/Preview.java`.

```
java -Djava.awt.headless=true -Dstrings=src/main/res/values/strings.xml -Dmesh=src/main/assets/body_mh.bin \
     -cp <classes>:json.jar app.s.wear.NodePreview ../ui out src/main/res/raw/vcg_model.json 450 "WenQuanYi Zen Hei"
```

It writes one PNG per scene and `all-scenes.png`, and exits with code 2 if any node left something out.

## Not done yet

The watch app does not use this renderer yet. The next step is an Android `Painter` over `Canvas` (with `backdrop("Body3D")` meaning "let BodyGLView show through") and one view that calls `WatchRenderer.draw`, wired into the watch app once that work picks its next feature.
