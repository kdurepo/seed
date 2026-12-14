# AGENTS.md: handoff guide for AI coding agents

This file lets any AI agent (Claude, GPT, Gemini, Codex, …) continue work on this repo without the earlier chat.
Read it fully before you change anything. The user writes in Korean; reply in Korean.

## 1. What this is

**S / 자비스 (Jarvis)**: a Galaxy Watch (Wear OS) app that acts as the **master node** of a personal agent system.

- **Watch (master)**: sensors, the 3D body HUD, the voice assistant (Jarvis), node registration and approval, the seed memory ledger. It must work **alone**, with no phone or PC.
- **Phone (worker node)**: phone control tools (alarm, timer, flashlight, media, links). It also relays PC frames to the watch.
- **PC (worker node, Go)**: an opencode-like coding agent with a workspace, files, shell and MCP client, plus a small web UI.
- **seed_mcp port**: the 12 tools of the user's private repo `kdurepo/seed_mcp` (Node), ported to Java and running on the watch.

The repo root `README.md` describes the wider "Seed" ecosystem vision. `docs/images/*.svg` holds its diagrams, and `math/` holds notes.

## 1a. Memory (v3.0): the app is a dynamic Jarvis

- **Launch screen = a glowing point of light (Jarvis) + the AI settings gear. Nothing else.** Tap the light to talk, long-press to type.
- No feature screens are hard-coded. Jarvis (LLM, OpenAI-compatible endpoint) plans with **knowledge nodes** (JSON specs in `app/src/main/res/raw/knowledge.json`, plus learned ones in `files/knowledge.json`) and general tools, verifies, then **draws the screen with A2UI v0.9 messages** (tool `show_ui`).
- Renderer: Google **A2UI** (Apache-2.0), official Jetpack Compose renderer `androidx.a2ui.compose:*` + `androidx.compose.material3:material3-a2ui` (1.0.0-alpha03). Catalog `s://jarvis/catalog/v1` = basic catalog + `Chart` + `Body3D` (`app/src/main/kotlin/app/s/wear/JarvisCatalog.kt`). Renderer errors are returned to the LLM for self-correction; button events come back as `[ui] {...}` turns.
- Tools (`Jarvis.java`): show_ui, ui_catalog, knowledge_search/list/add, sensors_list/read (`memory/SensorHub`), open_body_hud (old `NativeActivity` 3D HUD + full sensor pipeline), web_search/web_fetch (`memory/Web`), math_eval/series_analyze (`memory/MathTool`), and all MasterHub tools (nodes, send_task, seed_* memory/skills/SAT/charts).
- Do **not** add per-domain feature classes (pinn.py-style). Add knowledge nodes or general tools instead (user's design rule).
- Kotlin is used only for the Compose/A2UI host (`app/src/main/kotlin`); engine code stays Java.

## 2. Layout

```
s-watch/                     Gradle multi-project (Java, Android, no Kotlin)
  settings.gradle            modules: app, phone, hubcore
  app/                       WATCH app (applicationId app.s.wear, minSdk 30)
    src/main/java/app/s/wear/
      NativeActivity.java    main screen + activity glue (sensor dialog, cards, voice, settings, body tap)
      NativeScreen.java      Canvas HUD overlay: arcs, layer chip, buttons, swipeable card bar, speech bubble
      BodyGLView.java        OpenGL ES 2.0 body: 2-bone skinning, field colours, scan wireframe, reconstruction front
      RenderMesh.java        loads assets/body_mh.bin (MakeHuman CC0 display mesh), maps it to physics vertices
      BodyModel.java         skeleton (22 joints, metres, +x = subject's left, +z anterior), capsule primitives
      BodyMesh.java          physics surface mesh built from the primitives (also KH boundary quadrature)
      KirchhoffNetwork.java  KCL volume-conductor network + regularised inverse (ECG lead -> node potentials)
      KirchhoffHelmholtz.java boundary integral for interior potentials
      Reconstruction.java    fuses ECG/PPG -> electric field, blood/pulse field, confidence; snapshot for UI and LLM
      VcgPrior.java          dataset-learned cardiac dipole prior (PTB/PTB-XL) in res/raw/vcg_model.json
      BodyPINN.java, AdaptivePINN.java, PhysicsCore.java   continually trained PINN with chronological split
      PersonalModel.java     per-user learned constants (resp rate, pulse arrival, leg amplitude …)
      PoseEstimator.java     whole-body pose from ONE wrist IMU (see section 4)
      BodyDynamics.java      circulation resistance network
      SensorMath.java        HRV, SpO2 ratio-of-ratios, node potentials (head "EEG" channel), MMG, ECG motion cues
      SensorPlan.java        core-sensor run plan (continuous trackers together, ECG on demand)
      SamsungBridge.java     reflection bridge to the Samsung Health Sensor SDK (AAR is private)
      MasterHub.java         master node: registration/approval, /s/hub/* messages, master tools, seed tools
      HubActivity.java, HubIcons.java   native device-management screen (Wear OS has NO WebView)
      ModelClient.java       OpenAI-compatible chat + tool specs for the voice assistant
      SeedVault.java         older encrypted memory vault (64-hex seed)
      Txt.java               string lookup from strings.xml for classes without a Context
      MainActivity.java, BuddyView.java, NodeService.java   legacy/secondary screens and the Wearable message service
    src/main/assets/body_mh.bin (+ .LICENSE.txt)   display mesh. Other files in assets/ are gitignored legacy web files.
    src/main/res/values/strings.xml   ALL user-visible text, plus the system prompts (jarvis_system, voice_system)
    src/test/java/app/s/wear/         JVM unit tests
  phone/                     PHONE node app (same applicationId app.s.wear, different versionName suffix -phone)
    src/main/java/app/s/node/  PhoneNode (agent + seed relay), PhoneTools, GatewayServer (PC <-> watch AES-GCM relay),
                               PhoneHubService, NodeKeeper, MainActivity
  hubcore/                   plain Java library shared by watch and phone (org.json compileOnly)
    src/main/java/app/s/hub/   Hub (protocol paths, framing, MAX_BYTES), Agent (tool loop), Llm, Gateway
    src/main/java/app/s/hub/seed/  seed_mcp port: Js, Crypt, Ledger, Sat, Rr, Compute, Chart, Tasks, Seed
    src/test/…                 HubCoreTest, SeedTest (+ resources/seed/ref_*.svg from the Node original)
  tools/
    Preview.java             off-device renderer (real Reconstruction + pose + mesh, Java2D HUD port) -> PNG stills
    mh_body.py               MakeHuman base.obj -> assets/body_mh.bin (decimate, retarget, 2-bone weights)
    README.md                how to run the preview
  build-private.sh           one-shot private build (installs SDK/Gradle, needs the Samsung AAR)
s-pc/                        PC worker node (Go, no cgo)
  main.go node.go agent.go tools.go mcp.go gateway.go strings.go web/   node_test.go
```

## 3. Protocol (watch <-> nodes)

- Wear OS `MessageClient`, paths under `/s/hub/` (constants in `hubcore/.../Hub.java`): register, approve, WELCOME, tasks, tools, status, `/s/hub/seed` (node -> watch tool call) and `/s/hub/seed_result` (reply).
- The PC talks to the phone's `GatewayServer` with AES-GCM framed messages, and the phone relays them to the watch.
- The watch **owns** the seed ledger. Phone and PC never keep their own copy; they call `seed_*` tools on the watch, which replies with `seed_result`.

## 4. Science pipeline (where each piece lives)

1. **Core sensors only** (user decision): PPG (green/IR/red), heart rate + IBI, accelerometer/gyro/pressure, ECG (30 s with a finger on the button).
   - Other Samsung trackers (EDA, skin temp, BIA, SpO2 SDK) were removed on purpose.
   - Everything else is derived by current/math principles ("가상 센서", but never labelled that way in the UI).
2. **ECG -> whole body**:
   - `KirchhoffNetwork.invert` turns the single wrist lead into node potentials, with posterior SD and confidence.
   - `KirchhoffHelmholtz` gives interior points; the PINN refines it.
   - `SensorMath.nodePotential(ecg, gain[HEAD])` is the **head potential (EEG card)**.
   - **Limit**: it follows heart-driven body potential, not brain rhythms, and the system prompt tells Jarvis to say so only if asked about brain waves.
3. **PPG**: pulse field, pulse arrival, respiration, HRV from IBI, SpO2 from the red/IR ratio of ratios (`110 − 25R`, uncalibrated).
4. **Pose** (`PoseEstimator`):
   - **Measured**: the left arm, by IMU inverse kinematics.
   - **Coupled**:
     - torso twist/lean and pelvis twist on reach;
     - hip hinge plus knees on forward/down reach;
     - extension plus heel raise on overhead reach;
     - head attention;
     - right arm as a damped pendulum;
     - COM balance;
     - a movement-energy bounce from gyro plus **ECG EMG and baseline wander** (`ecgCue`).
   - The left shoulder is compensated by the inverse trunk rotation, so the shown forearm keeps the measured world direction.
   - Gait (cadence, phase locked to arm swing), stairs/elevator (barometer), sit/stand/crouch (ZUPT vertical kinematics), and jumps are also detected.
   - **Hard limit**: with one wrist IMU, a still body is not observable; the torso and legs while standing still are priors.
5. **Display**:
   - `RenderMesh` holds about 4.5k vertices and 9k triangles of MakeHuman hm08 (CC0), retargeted to `BodyModel.REST` with 2-bone weights.
   - Each display vertex reads the field of its nearest physics vertex.
   - Layers: 0 = holo "나", 1 = electric (signed, with a reconstruction front sweeping from the wrist), 2 = pulse, 3 = confidence, 4 = PINN.
   - Tap the body: `NativeActivity.pick` focuses the nearest joint and says how that part is computed, with its confidence.

## 5. User's standing rules (do not break)

- **No hedging words on main screens**: no "추정", "추정치", "가상", "어림", "보정 안 됨" in UI text.
  - The only disclaimer is a one-time dialog at app start: `start_notice` = "이 앱은 의료용 앱이 아닙니다".
  - Keep the confidence arcs and colours.
- **Jarvis/LLM** (`jarvis_system`, `voice_system` in strings.xml):
  - Speaks values plainly and confidently, with numbers.
  - No hedging words.
  - **No medical diagnosis**.
  - Never claims a computed channel is directly measured.
- **No hard-coded strings**: every user-visible text goes into `res/values/strings.xml` (watch and phone) or `s-pc/strings.go`.
  - Plain classes use `Txt.s(R.string.x)`.
  - The seed port keeps the original tool output text on purpose, to stay byte-identical with Node.
- **Watch main screen**: keep the existing layout. Device management, control and send live in the management screen only.
- **Style**: sci-fi HUD.
  - Colours: navy `#061226`-ish background, neon cyan `#4fe3ff`, magenta accents.
  - Circular gauges, a holographic body with scan wireframe.
  - The realistic body replaced the earlier cute character face on purpose.
- **Licences**:
  - Only commercially usable assets and models.
  - MakeHuman CC0 is fine.
  - **SMPL, AMASS, IMUPoser, MobilePoser weights and code are non-commercial: do not embed them.** Reimplement principles instead.
- **Watch alone must work**: every feature, the seed tools included, must run with no phone or PC.

## 6. Private inputs (never commit)

Use the private bundle `/mnt/project-files/wearable-s18/private/` (or the bundle zip the user keeps):
- `samsung-health-sensor-api.aar`: Samsung Health Sensor SDK 1.4.1 (licence forbids redistribution). Copy it to `s-watch/app/libs/`; it is gitignored.
- `s-shared.keystore` + `s-shared.keystore.pass`: the shared signing key (alias `s`). All released APKs use this key, cert SHA-256 `20bc5cc44c6d836d52987dd7b60f3616…`. **Keep using it**, or users must uninstall before updating.
- `.gitignore` already blocks `*.aar`, `*.keystore`, `*.keystore.pass`, `*.jks`.

## 7. Build and test

Requirements (v3.0+): JDK 21, Android SDK platform 37.1 and build-tools 37.0.0 (A2UI/Compose need compileSdk 37.1), Gradle 9.9.4 with AGP 9.5.3 (built-in Kotlin 2.2.20 + Compose compiler plugin), Go ≥ 1.22.

```bash
cd s-watch
export ANDROID_HOME=$HOME/.local/android-sdk
export S_KEYSTORE=/path/to/s-shared.keystore
export S_KEYSTORE_PASS=$(cat /path/to/s-shared.keystore.pass)
cp /path/to/samsung-health-sensor-api.aar app/libs/
gradle --no-daemon -q :hubcore:test :app:testDebugUnitTest :app:assembleRelease :phone:assembleDebug
# watch release APK (R8, ~4 MB, shared key): app/build/outputs/apk/release/app-release.apk
# preview stills of the real MemoryActivity (Robolectric): add -Dpreview.out=/tmp/preview to the test run
# APKs: app/build/outputs/apk/debug/app-debug.apk (watch), phone/build/outputs/apk/debug/phone-debug.apk
# or run ./build-private.sh [samsung-sdk.zip] to install the SDK and Gradle and build everything

cd ../s-pc
go vet ./... && go test ./...
for t in windows/amd64 darwin/arm64 darwin/amd64 linux/amd64; do
  CGO_ENABLED=0 GOOS=${t%/*} GOARCH=${t#*/} go build -trimpath -ldflags "-s -w" -o out/${t%/*}-${t#*/}/s-node .
done   # add .exe for windows
```

- Without the AAR the watch app still builds; the Samsung trackers are simply unavailable.
- Tests:
  - `:hubcore:test` (13)
  - `:app:testDebugUnitTest` (about 42: SensorMath, PoseRefine, PersonalModel, Reconstruction, BodyPinn, VcgPrior, Core)
  - `go test` in s-pc
- The seed port is checked byte-for-byte against the Node original (hash vector and chart SVGs).
- Preview without a device: see `s-watch/tools/README.md`. Compile with `android.jar` and the generated `R.jar` on the classpath, and run from `s-watch/app` so `Txt` can read `strings.xml`.
- Display mesh rebuild: `python3 s-watch/tools/mh_body.py base.obj s-watch/app/src/main/assets/body_mh.bin 9000`. It needs `numpy` and `fast-simplification`; `base.obj` comes from makehumancommunity/makehuman `makehuman/data/3dobjs/base.obj`.
- Release outputs go to `/mnt/project-files/wearable-s18/<version-folder>/`. Bump `versionCode` and `versionName` in `app/build.gradle` and `phone/build.gradle` on every release.

## 8. Version history

| Version | Main change |
| --- | --- |
| 1.6–1.7 | predictive PINN with chronological split, head-node projection replaces fake EEG oscillator |
| 1.8 | Kirchhoff whole-body reconstruction, solid 3D body, new HUD |
| 1.9–2.1 | IMU whole-body motion, continual learning, PTB/PTB-XL dipole prior, KH+PINN fusion, swipeable card bar |
| 2.2–2.3 | character look, whole body follows arm, ZUPT sit/stand/crouch, jumps, gait |
| 2.4 | Jarvis master node on the watch, phone/PC worker nodes, bot workspace UI, MCP |
| 2.5 / 2.5.1 | cute companion UI, strings to resources; native hub screen (no WebView), crash fix |
| 2.6 | sci-fi HUD on watch/phone/PC, research-based pose refinements |
| (seed) | seed_mcp ported to Java (hubcore/seed), watch-owned ledger, phone/PC call through the watch |
| 2.7 | core sensors only + Kirchhoff/math channels (head potential/EEG, chest potential, MMG, HRV, SpO2), body tap, all strings in resources, no hedging labels, start notice |
| 2.7.1 | MakeHuman CC0 display mesh with scan wireframe, 2-bone skinning |
| 3.2-sessions | no hard-coded UI text or colours (strings.xml, colors.xml), stop button for listen/think/speak, Gauge and Stat components and richer Chart, persisted sessions (new, list, resume with screens, delete); release built without R8 after the 3.1 launch failure, plus crash-safe screen |
| 3.3-fast | one round trip for most answers: spoken text plus a fenced ```a2ui``` block in the same reply (Jarvis.parse), live sensors and top-3 knowledge nodes put in the first message, compact tool list, tools run in parallel (40 s cap, 6 rounds max); whole UI scaled to the real window from a 225 dp design (res/values/integers.xml), spoken answer shown above the cards |
| 3.3.1-fast | fix: answers were dropped because the UI callback compared askThread with the main thread (bug since 3.2); every tool call gets a result; empty spoken text falls back to a string. Note: the 3.1 launch crash was NoClassDefFoundError androidx.collection.ArraySet (play-services-base) after R8 |
| 3.4-stream | streamed replies (Llm.chatStream, SSE, max_tokens 1500) with sentence-by-sentence speech; only clean Korean text before any code/JSON is spoken (Jarvis.speakable); Jarvis.parse accepts any fence, bare JSON, one object per line, bare component lists, and adds missing createSurface/root; numbers in text fields coerced to strings (Stat value 72 used to fail validation and leave a text-only screen); prompt requires visual components; preview 06 renders a real-shaped model reply |
| 3.5-sdk | LLM calls through the official OpenAI Java SDK 4.41.0 (memory/SdkChat: native tool calls, SSE streaming, ChatCompletionAccumulator); tool calls written as text (<tool_call:start ...>, <tool_call>{json}</tool_call>, <function=x>, bare JSON) are run too; clean() strips tags/JSON from screen and speech; calmer backdrop and plain answer text; answer-only screens use the scrolling layout so the gear never covers text; release back on R8 (14 MB) with -keep androidx.collection (the real 3.1 crash cause), unshrunk backup APK also delivered |
| 4.0-design | rebuilt from the approved design canvas: launch (time, date, light, hint, gear), listening (green core, level bars, live words), work (plan list from tool calls, ticked on done), result; calmer palette (cyan info, amber stop/attention). OpenAI SDK removed again (Llm.chatStream), R8 off, abiFilters armeabi-v7a/arm64-v8a. New: Map3D A2UI component (MapLibre 11.13.5, Esri imagery + OpenFreeMap building heights as 3D extrusions, res/raw/map_style*.json), tools location_get (Fused Location + Geocoder) and map_analyze (MapSnapshotter JPEG to the same model as an image). Knowledge nodes now carry id, compute lines for math_eval, valid ranges and Korean keywords; spec in docs/jarvis-math-spec.md |
| 4.1-generic | no domain content built in: knowledge.json is empty (formulas are found on the web and saved with knowledge_add), map/imagery URLs removed (Map3D takes the tiles/buildings sources the model found; memory/MapStyle builds the style), map_analyze replaced by generic image_analyze (any https image, or a map view rendered from a found tile template); prompt has no domain examples; docs/jarvis-math-spec.md now describes the format and flow only |
| 4.2-mcp | MCP client (official io.modelcontextprotocol kotlin-sdk-client 0.8.4 + ktor-client-okhttp 3.2.3; 0.9+ needs Kotlin 2.4): menu → MCP 도구 (name, Streamable-HTTP URL, bearer token, stored in files/mcp_servers.json), tools listed as mcp_<server>_<tool> functions, McpTest against MockWebServer. knowledge_import(url) loads node packs; first pack s-watch/knowledge-packs/physics-sensing.json (KCL, volume-conductor dipole, Kirchhoff–Helmholtz, Kalman, inverse-variance fusion, complementary filter) with checked examples. App still ships no formulas. |
| 4.2.1-mcp | Scenario previews (MemoryPreviewTest.scenarios: MCP menu/panel against a MockWebServer MCP, KCL virtual sensor, Kirchhoff–Helmholtz, Kalman fusion, MCP tool request). Fixes: the plan view now replaces the previous screen while a new request runs; Stat/Gauge text shrinks to fit side by side; chart titles no longer upper-cased. |
| 4.2.2-round | Round-screen fit: the answer/screen scroll area fades content out from 82% of the radius (radial DstIn mask) instead of letting the rim cut it, side margins 30dp, bottom padding 64dp so the last row scrolls to the middle. |
| 4.2.3-plain | System prompt STYLE rule (user: no needless words like 가상): speak only the answer (result, number, unit, one reason if it matters); no method/tool/source/pack names, filler or preambles; plain noun labels on screen. |
| 4.3-text | Text mode switch in the menu (prefs "textMode"): tapping the light opens the input panel, answers are shown without TTS, hint reads 눌러서 입력하기. |
| 4.3.1-text | Fix: busy state stayed on after an answer when the streamed sentences finished speaking before the request ended (no utterance left to fire onDone); a watchdog ends Speaking once the request is done and TTS is silent. |
| 4.4-seed | App name Seed (string app_name), new vector logo (seed with the Jarvis light inside a HUD ring, green first leaf, palette colours), IconPreviewTest renders it. Package id unchanged (app.s.wear) so it installs over earlier builds. |
| 4.5-release | JarvisE2ETest: real activity + Jarvis loop against a scripted streaming OpenAI-compatible MockWebServer (tool call, text tool call, cut-off reply retried, broken screen corrected, screen-only reply, empty reply, HTTP 500, text mode, MCP tool, follow-up with history). Fixes found by it: createSurface for an existing surface failed from the 2nd question on (now replaced); cut-off/lost screens re-asked once (finish_reason passed through Llm); MAX_TOKENS 4000; no filler text when only a screen comes back; columns centred by default; web search URLs moved to resources. |
| 4.5.1-release | MemoryPreviewTest.domains: 11 domain screens (health/fitness/physics with Body3D, sleep, finance, weather, transit, home, study, cooking, news). Rows made only of Buttons are stacked as a centred Column (Jarvis.stackButtonRows, applied in show()); borderless buttons get a faint outline. |
| 3.1-hud | sci-fi HUD look for the dynamic UI: Jarvis core rings, bezel gauge backdrop, holographic MakeHuman wireframe for Body3D, HUD Card/Button/Text/Divider/Row in the A2UI catalog |
| 3.0-memory | launch screen is only Jarvis's light + AI settings; every screen generated at run time with A2UI; knowledge nodes as JSON; general tools (sensors, web, maths, memory, nodes, 3D body) |
| 2.7.2 | reach synergies (whole body follows the wrist), world-frame arm compensation, ECG EMG/wander motion cues, reconstruction front, card swipe hints |

The active PR is https://github.com/kdurepo/seed/pull/2. Its branch is `claude/project-thread-6j46ew` and its base is `claude/project-thread-egxnoj`.

## 9. Known limits

- One wrist IMU cannot observe a still torso or legs; those are physics and learned priors. Walking, sit/stand, crouch and jumps are detected.
- The head potential is volume-conducted cardiac potential, not neural EEG.
- SpO2 from the PPG ratio is uncalibrated.
- The ECG needs 30 s of finger contact and pauses the continuous trackers while it runs.
- Nothing has been tested on a real Galaxy Watch by the agent. Only JVM tests and the off-device preview have run.
- The Preview HUD is a Java2D port and can lag behind `NativeScreen`; for example, it lacks the card chevrons.

## 10. Open TODOs (suggested next steps)

- Real-device check of 2.7.2: frame rate with the 9k-triangle mesh plus wireframe on Wear OS GPUs, and the size of the pose gains.
- Optional per-user calibration screen: SpO2 offset and arm length.
- A commercially licensed or self-trained pose prior, for example a small model trained on own recordings or on CC-BY motion data, to replace hand-tuned synergies.
- The Preview tool should mirror the card chevrons and peek.
- The phone and PC UIs could get the same body view, read-only via the watch.
