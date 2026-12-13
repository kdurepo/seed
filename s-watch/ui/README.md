# Node-drawn watch screens

Every watch screen here is data, not code. The renderer (`hubcore/src/main/java/app/s/hub/ui/`) knows only its drawing parts and the round-screen layout; it holds no words, colours or sizes.

| File | What it holds |
| --- | --- |
| `theme.json` | every colour, size and ratio (sizes are for a 450 px screen and scale to the real one) |
| `text.ko.json` | every word, one file per language |
| `scenes/*.json` | a view (`view.watch`) and demo `data` for it; `body.now.json` is the built-in wearable skill |

Values in a view: `@text.key` reads the text node, `$.a.b` reads the data, anything else is used as written.
Parts: `Core`, `Text`, `Chips`, `Body`, `Gauge`, `Note`, `Hold`, plus the screen's edge `ring`.
A missing token, word or value is reported in `Result.missing` and that part is skipped; nothing falls back to a default.

## Preview without a watch

```
cd s-watch
javac -encoding UTF-8 -cp json.jar -d /tmp/np hubcore/src/main/java/app/s/hub/ui/*.java tools/NodePreview.java
java -Djava.awt.headless=true -cp /tmp/np:json.jar NodePreview ui /tmp/np/out 450 "Noto Sans CJK KR"
```

It writes one PNG per scene and `all-scenes.png`, and exits with code 2 if any node left something out.

## Not done yet

The watch app does not use this renderer yet. The next step is a small Android `Painter` over `Canvas` and one view that calls `WatchRenderer.draw`, wired into the watch app (currently restarted from 2.7.2) once that work picks its next feature.
