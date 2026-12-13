# S — Wear OS and paired Android node
The existing APK uses the local bundled UI and HTTPS /v1 model endpoint. Both devices must install the SAME signed APK, same application ID app.s.wear, and be paired through Wear OS / Google Play services. On the watch, settings phone icon requests the phone battery/status via MessageClient. The phone service only permits status and echo, not unrestricted OS commands. MessageClient is transient and may use Bluetooth or Wi-Fi; not a general P2P mesh. Reinstalling an independently generated debug APK may require uninstalling the old APK; export encrypted memory first.

Samsung Health Sensor SDK 1.4.1: obtain the licensed AAR from https://developer.samsung.com/health/sensor/overview.html and put it in app/libs/samsung-health-sensor-api.aar in your private Codespace (do not commit or redistribute). Build with Gradle 8.9, JDK 17, Android SDK 35: gradle assembleDebug. Before building, unpack assets.json using the Python step from the Actions workflow. Use Samsung developer mode only for developer testing; partner approval and package/signature registration are needed before distribution. See https://developer.samsung.com/health/sensor/process.html. Official SDK wrapper enumerates supported trackers, starts only selected tracker on explicit consent, records raw fields where available, and reports SDK errors. Hardware verification still required. No actual SDK binary included in public source.

Mini-apps are safe text/metric views, not unrestricted generated software. Agent batch uses bounded SAT in one runtime, not distributed computing. Real EMG, full-body current/flow, and physiological accuracy are not established by wrist readings or PINN graph residual. SDK samples are sent to configured model only as approved summary. PINN currently uses normalized imported pairs; no clinical interpretation. Full Hermes, arbitrary phone automation, P2P routing, MPC/MCP orchestration, reward token and release signing remain out of scope for this build.


## 1.8 — Kirchhoff whole-body reconstruction and solid 3D body

The launcher screen now renders a lit, skinned **solid 3D body** (OpenGL ES 2.0, ~8k vertices, capsule/ellipsoid anatomy) instead of line drawings. Reconstructed fields are painted on the skin per vertex and fade to neutral grey where the posterior confidence is low.

Pipeline (`Reconstruction.java`):

1. **KCL virtual sensors** (`KirchhoffNetwork.java`). The body is a volume-conductor network (tissue conductance σA/L per segment). The watch ECG is the lead `v(left wrist) − v(right finger)`. A cardiac current dipole is estimated with a Bayesian Tikhonov inverse, `p̂ = (AᵀA/σₙ² + P⁻¹)⁻¹Aᵀy/σₙ²`, `A = M (L + 11ᵀ/n)⁻¹ D`. Every node potential is a virtual sensor with a posterior standard deviation; Kirchhoff's current law holds to ~1e‑15 at every node. A Poiseuille (r⁴) KCL flow network plus pulse-wave delays (PWV prior 7 m/s) turns the wrist PPG into virtual pulse sensors at all arterial nodes.
2. **Kirchhoff–Helmholtz surface reconstruction** (`KirchhoffHelmholtz.java`). Fields obey `(∇² − κ²)u = 0` in source-free tissue (κ = 0 for ECG potentials, κ = 2 m⁻¹ for the pulse map). Equivalent sources outside the skin (and around the heart) are solved by Tikhonov regularisation; the Gaussian posterior gives a confidence value for every surface vertex.
3. **Kirchhoff–Helmholtz integral** `u(x) = ∮[G ∂u/∂n − u ∂G/∂n] dS` pushes the reconstructed skin data back to interior probes (brain centre, liver, abdomen). The result is compared with the direct equivalent-source value as a consistency check (about 2% in tests). On a sphere the integral reproduces the exact field to within 1%.
4. **Whole-body pose** (`PoseEstimator.java`). Wrist gravity → forearm elevation → Gauss–Newton Tikhonov IK for shoulder/elbow; cadence/phase from acceleration autocorrelation drive a gait prior for legs and the right arm.

What the data can and cannot determine (shown in the app, not hidden): one ECG lead observes one projection of the dipole (~30% of its prior variance), so the left arm/right hand are well constrained and the legs/torso mostly come from the prior. The pulse map shows relative timing and amplitude, not absolute pressure or flow. A single wrist IMU cannot see arm heading, torso lean or resting leg posture. Those parts get low confidence values.

Layers (top-left button or voice `body_view`): whole-body, pulse field, ECG potential field, confidence map, PINN. Settings → *합성 데모 입력* feeds clearly labelled synthetic ECG/PPG so the pipeline can be seen without the Samsung SDK.

### Whole-body motion and continual personal learning (1.8, update)

- Pose uses accelerometer, gyroscope and the game rotation vector. The left arm follows the full 3D forearm direction (4-angle Tikhonov IK). The rest of the body responds by mechanics and learned priors: the torso counter-leans to keep the centre of mass over the feet (Dempster masses), breathing moves the chest/shoulders, the head turns to the watch when it is raised, walking/running drives legs, pelvis twist and the right arm, and a posture model blends standing/sitting.
- `PersonalModel` learns continuously on the device from every raw sample (RLS AR(4) predictor per channel), plus Bayesian updates of pulse-wave velocity from ECG→PPG pulse arrival time, ECG noise, arm-swing amplitude, posture (self-labelled logistic regression), torso heading and respiration. The state is saved in app storage and restored on start.
- Confidence rises only where learning reduces real uncertainty (e.g. PWV timing error in the pulse map, gait amplitude, arm heading). The pre-ejection period and the two unobserved ECG dipole directions put a floor on it; the app shows that instead of letting confidence run to 100%.

### Body PINN (1.8.2)

`BodyPINN` is a physics-informed network u_θ(x,y,z) (MLP 3‑24‑24‑1) trained continually on the watch with Adam. Its loss combines the KCL virtual sensors (weighted by posterior precision), the Laplace residual in source-free tissue (heart region excluded) and the insulated-skin Neumann condition ∂u/∂n = 0. That last condition is physics the equivalent-source fit does not impose. The PINN field is fused with the Kirchhoff–Helmholtz field by precision weighting in information form, so an untrained PINN adds nothing. Its quality comes from its own data and physics residuals. Weights persist with the personal model. Layer 5 shows the PINN field alone; the whole-body layer shows the fused field.

### Whole-body movement detection from the wrist (2.3)

`PoseEstimator` now detects movements of the whole body, not just the arm, from the wrist IMU:

- **Vertical motion.** The specific force is rotated into the gravity-aligned frame with the game rotation vector, a_up = (R(q)a)_z − |g|. If there is no rotation vector, a slow gravity direction is used instead. It is integrated twice. A zero-velocity update (|a| ≈ g with no rotation ⇒ v = 0) removes drift. The height reference is re-zeroed while the arm is raised, because arm moves change wrist height too.
- **Sit-down, stand-up and crouch.** A drop or rise of more than 0.22 m within 2 s, with the forearm hanging and the body at rest again afterwards, is read as sitting down or standing up. These events also self-label the posture model. The squat depth follows the wrist height.
- **Jump.** Free fall (|a| < 3.5 m/s²) followed by an impact. The character tucks its legs in the air and absorbs the landing.
- **Turning.** ω·ĝ, the gyro projected on the vertical, integrated while the arm hangs still (or while walking), turns the whole body. The heading slowly returns to face the viewer.
- **Walking.** Recognised from the last 3.5 s, so detection now takes about 3 s instead of about 7. Pelvis bob, roll and rotation follow the stride.

### Whole-body motion that you can see (2.1)

On the watch only the measured left arm moved visibly. The other joints moved by 0.01–0.03 rad, the legs were hidden behind the card bar, an undecided posture classifier rendered a half squat, and the pose refreshed only 2–3 times per second. Now:

- measured: the left arm IK runs at up to 20 Hz and is smoothed every frame
- coupled to the arm: the torso twists and leans with a reach (plus COM moment balance), the head follows the moving hand or looks at the watch, and the right arm is a damped pendulum driven by the torso
- prior (not measured): breathing at the learned rate, postural sway, weight shifts between the legs, idle glances
- posture uses hysteresis, so P(sit) near 0.5 shows standing, not a half squat
- the camera frames the whole body above the card bar

### Character (2.0)

The 3D body is now a character: an enlarged head with procedurally painted hair, eyes that blink, blush, and a mouth that smiles or moves while it talks. The head is enlarged only in the vertex shader; the physics mesh stays anatomical. Technical labels are replaced by plain words (나, 심장, 맥박, 숨, 또렷함, AI 예측). Each card has a short line the character says when you flip to it, and tapping the character makes it greet you. The bottom button is a microphone.

### Sensor card bar (1.9)

The HUD keeps only the confidence arc, the layer chip with its colour bar, and the controls. Status and debug lines are gone. Below the body, a card bar shows one sensor at a time: whole-body reconstruction, ECG (with dataset QRS axis), PPG (with pulse-wave velocity), virtual sensors, posture, respiration, PINN, personal learning, and then every live raw channel. Swipe left or right, or tap, to flip cards. Each reconstruction card also switches the 3D body to its layer. The sensors and phone buttons moved to the left and right edges.

### Dataset-learned heart-vector prior (1.8.3)

The directions of the cardiac dipole that the single watch lead cannot see used to come from a fixed textbook axis. They now come from a conditional Gaussian model trained on public data: PhysioNet PTB Diagnostic ECG Database (549 records, 290 patients, measured Frank VCG, ODC-BY 1.0) blended with PTB-XL (21,789 records, VCG from the Kors matrix, CC BY 4.0). Given the averaged lead-I beat from the watch, it predicts the full 3-D heart-vector loop and its posterior SD, and its QRS-peak covariance becomes the prior shape of the KCL inverse (`VcgPrior`, `res/raw/vcg_model.json`).

Held-out validation on 60 PTB patients never used in training, against their measured Frank VCG:

| | QRS axis error | relative RMSE | corr x / y / z |
|---|---|---|---|
| textbook prior (before) | 37.2° | 0.78 | 0.92 / 0.35 / 0.02 |
| dataset model, all patients | 24.8° | 0.69 | 0.91 / 0.48 / 0.69 |
| dataset model, healthy controls | 17.9° | 0.53 | 0.96 / 0.67 / 0.84 |

The front-back (z) component is still the weakest: lead I carries little of it, so its confidence stays lower in the 3D view.


## 2.4–2.5 — 자비스 마스터 노드 (워치) + 폰·PC 작업 노드

워치의 기존 화면은 그대로이고, 오른쪽 폰 버튼(또는 설정 → **기기 관리 · 보내기**)이 기기 관리 화면을 엽니다.

- **관리**: 폰·PC가 연결을 요청하면 승인/차단, 노드별 상태(연결, 작업 중, 배터리, 작업 폴더, MCP), 삭제, "워치 AI 설정 공유" 토글, AI 키 암호화 저장(Android Keystore, 선택)
- **제어**: 노드가 알려 준 도구를 한 번 눌러 실행 (폰: 손전등, 폰 찾기, 재생/정지, 볼륨, 알람, 타이머, 링크, 알림, 전화 화면 / PC: 시스템, Git 상태, 화면 잠금, 알림, 링크, 파일 목록)
- **보내기**: 🎙로 말하고 자비스나 특정 노드를 골라 보냅니다. 노드는 자기 에이전트로 작업하고 진행 단계를 워치로 보내요. 중지 버튼으로 멈출 수 있어요.
- **자비스**: 메인 화면 마이크로 말할 때도 승인된 노드가 있으면 `list_nodes`, `send_task`, `node_tool`, `task_status`, `stop_task` 도구가 추가돼서 "PC에서 테스트 돌려줘", "폰 손전등 켜줘"처럼 말로 시킬 수 있어요.

모듈: `hubcore`(공통 프로토콜 `/s/hub/*`, 에이전트 루프, 폰↔PC 암호화), `app`(워치), `phone`(폰 노드 앱, 같은 applicationId·서명), PC 노드는 `../s-pc`(Go). 관리·봇 화면 HTML은 `../s-pc/web/hub/`.

Wear OS 메시지는 패키지 이름과 **서명 키가 같아야** 오가요. 워치 APK와 폰 APK를 같은 키스토어로 빌드하세요 (`S_KEYSTORE`, `S_KEYSTORE_PASS` 환경 변수, alias `s`). 예전 디버그 키로 설치한 워치 앱은 한 번 지우고 설치해야 할 수 있어요(지우기 전에 기억 백업).

한계: 워치의 마스터 로직(MasterHub)은 기기에서 아직 검증 전이고, 폰 노드 앱이 백그라운드일 때 알람·링크처럼 화면을 여는 동작은 Android 정책상 "탭해서 실행" 알림으로 바뀌어요. 문자·통화 발신처럼 대신 보내는 동작은 넣지 않았어요.

### 2.5 — 캐릭터 동반자 화면

- 자비스(민트, 별 안테나), PC(라벤더, 헤드셋), 폰(살구색, 새싹), 워치(하늘색) 캐릭터를 SVG로 그렸어요(`s-pc/web/hub/buddy.js`). 표정 7가지: 기본, 기쁨, 말하기, 생각, 듣기, 시무룩, 잠. 듣는 중·일하는 중·연결 없음 같은 상태에 따라 표정이 바뀌어요.
- 폰·PC 화면은 캐릭터가 말풍선으로 최근 답을 보여 주고, 대화는 말풍선, 마이크는 둥근 오브 버튼이에요. 워치 관리 창도 같은 캐릭터와 선 아이콘을 써요. 이모지 문자는 쓰지 않아요.
- 화면 문구는 문자열 리소스로 옮겼어요: HTML은 `web/hub/strings.js`, 안드로이드는 `res/values/strings.xml`(워치 허브·폰 노드), PC는 `s-pc/strings.go`. 미리보기용 예시 데이터는 `web/hub/demo.js`에만 있어요. 워치 메인 화면(기존 코드)의 문구는 손대지 않았어요.

### 2.5.1 — 워치 관리 화면 튕김 수정
갤럭시 워치(Wear OS)에는 WebView가 없어서, 2.4–2.5의 관리 화면(폰 버튼 / 설정 → 기기 관리)이 열리자마자 앱이 종료됐습니다.
관리 화면을 네이티브 뷰(`HubActivity`, 캐릭터 `BuddyView`, 아이콘 `HubIcons`)로 다시 만들었고, 화면을 여는 데 실패해도 앱이 꺼지지 않고 안내 문구만 보이도록 했습니다.

## 2.7 — seed 내장, 핵심 센서 + 전류 원리 채널, 몸 탭

- **seed 내장**: `kdurepo/seed_mcp`의 12개 도구(암호화 기억 원장, 스킬, 작업 그래프, 차트, SAT 계산·검증, 백업·복구)를 `hubcore/.../seed`에 자바로 옮겼다. 워치(마스터)가 원장을 가지고 있어 워치 혼자서도 동작하고, 폰·PC는 `/s/hub/seed`로 워치의 같은 도구를 부른다. 차트 SVG와 해시는 원본 Node 구현과 바이트 단위로 같다(`SeedTest`).
- **센서는 핵심만**: 맥파(PPG), 심박·박동 간격(IBI), 가속도, 심전도(ECG, 30초 버튼 측정). 설정 → 삼성 센서 → "핵심 센서 측정"이 연속 센서를 같이 켜고 ECG를 차례로 안내한다.
- **전류·수학 원리 채널** (`SensorMath`): 키르히호프 몸 네트워크 이득 × ECG로 머리 전위(EEG 채널)·가슴 전위(µV), 가속도 고역 RMS로 근육 진동(MMG), IBI로 HRV(RMSSD·SDNN·pNN50·SD1/SD2), 적색/적외선 맥파 비율로 산소포화도.
- **실제 인체 메쉬**: 화면의 몸은 MakeHuman hm08 기본 인체(CC0)를 9000 삼각형으로 줄여 우리 골격(`BodyModel.REST`)에 맞춘 것이다(`tools/mh_body.py` → `assets/body_mh.bin`). 두 뼈 가중치 스키닝으로 관절이 자연스럽게 굽고, 표면 위에 스캔 와이어프레임을 겹쳐 그린다. 물리 계산은 그대로 `BodyMesh`에서 하고, 표시 정점은 가장 가까운 물리 정점의 값을 받아 색을 칠한다.
- **몸 탭**: 3D 몸을 누르면 가장 가까운 관절 부위로 확대하고, 그 부위를 어떻게 계산하는지와 확신도를 말풍선으로 보여 준다.
- **문구**: 코드 안 한국어 문자열을 모두 `strings.xml`로 옮겼다(`Txt`). 화면에서 추정 표기를 없애고, 앱 시작 때 "이 앱은 의료용 앱이 아닙니다" 안내를 한 번 띄운다. 자비스는 수치를 또렷하게 말하되 의학적 진단은 하지 않는다.

## 2.6 — HUD 화면과 자세 추정 근거

### 화면
- 워치: 남색 배경과 격자, 시안·마젠타 링, 바깥 눈금 링, 홀로그램처럼 보이는 몸(레이어 "나"), 오른쪽 아래 심박 게이지, 네온 파형 카드, 맨 위 "BODY SCAN · 추정치 · 의료기기 아님" 표시. 캐릭터 얼굴은 그대로 둡니다.
- 폰·PC: 같은 남색·네온 톤, 모서리 브래킷 말풍선, 격자 배경.
- 미리보기는 `tools/Preview.java`가 같은 공식(GLSL 배경·홀로그램 셰이딩, HUD 레이아웃)으로 그립니다.

### 자세 추정에 반영한 연구
| 근거 | 반영 내용 |
|---|---|
| ArmPoser (arXiv 2609.08806): 착용 방향을 4가지(180° 뒤집힘)로 학습시키지 않으면 오차가 14.9% 늘어남 | 걷는 동안 팔이 내려가 있다는 사실로 시계 착용 방향(+x 축 부호)을 스스로 학습 (`PoseEstimator.learnWear`) |
| MobilePoser (arXiv 2504.12492), IMUPoser (arXiv 2304.12518): 손목 하나로는 전신이 크게 불확정, 떨림을 줄이는 매끄러움 항·물리 보정 사용 | IK 각도에 one-euro 필터(속도에 따라 차단 주파수가 바뀜) |
| 보행 중 팔과 반대쪽 다리는 함께 앞으로 나감 | 걸음 위상을 위상고정루프로 추적하고, 실제 측정한 팔 흔들림 위상으로 보정 |
| 삼성 워치 기압계 (상대 정확도 수십 cm) | 오르내리는 속도로 계단·엘리베이터 구분, 계단에서는 무릎을 더 들고 상체를 앞으로 기울임 |
| 심박 (Samsung Health Sensor SDK `HEART_RATE_CONTINUOUS`, 1 Hz) | 걷기와 달리기 구분에만 사용, 관절을 직접 움직이지는 않음 |

### 한계
- 손목 하나로 측정되는 것은 그 팔뿐입니다. 다리·반대 팔·몸통은 걸음 주기, 중심 균형, 학습된 습관에서 나온 **추정**이고, 화면의 "또렷함" 레이어가 부위별 신뢰도를 보여 줍니다.
- 연구에서도 손목 단독 위치 오차는 약 25 cm(MobilePoser), 팔만 봐도 손목 오차 9–12 cm(ArmPoser) 수준입니다.
- 피부 온도·EDA·BIA·SpO2는 몸 상태 카드에는 쓰지만 자세에는 쓰지 않습니다(자세 정보가 없음). On-demand 측정은 한 번에 하나씩, 약 30초, 연속 트래커와 겹치지 않게 해야 합니다.
- 의료기기가 아니며 진단에 쓰면 안 됩니다.
