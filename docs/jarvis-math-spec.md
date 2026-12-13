# 자비스 수학 원리 명세 (지식 노드)

자비스는 분야별 기능 코드를 갖지 않아요. 계산 방법은 모두 이 명세의 **지식 노드**(`s-watch/app/src/main/res/raw/knowledge.json`)에 데이터로 있고, 자비스가 요청마다 골라 씁니다.

## 동작 방식

1. 요청이 오면 관련 노드 상위 3개가 AI의 첫 메시지에 함께 들어가요 (한국어 조사를 떼고 찾음). 더 필요하면 `knowledge_search`로 찾아요.
2. 노드의 `compute` 줄을 `math_eval` 도구에 그대로 넘기고, `variables`에 센서·위치·영상 분석 값 같은 실제 값을 채워 계산해요.
3. 결과는 노드의 `valid`(적용 범위) 안에서만 단정해서 말하고, 벗어나면 정확도로 표시해요. 측정하지 않은 값은 지어내지 않아요.
4. 새로 알게 된 법칙은 `knowledge_add`로 같은 형식의 노드를 저장해요. 다음 요청부터 바로 쓰여요.

## 노드 형식

| 필드 | 뜻 |
|---|---|
| `id` | 고유 이름 |
| `name`, `category` | 이름과 분야 |
| `equation` | 사람이 읽는 수식 |
| `compute` | `math_eval`이 실행하는 계산식 목록 (`이름 = 식`) |
| `variables` | 입력 변수와 단위, 뜻 |
| `assumptions` | 가정 |
| `valid` | 적용 범위와 오차 |
| `outputs` | 결과 변수 |
| `use`, `keywords`, `tools` | 언제 쓰는지, 찾는 말, 함께 쓰는 도구 |

테스트(`MemoryToolsTest.knowledgeComputeLinesRun`)가 계산식이 있는 모든 노드를 표본 값으로 실행하고, 위성 해상도(줌 17, 북위 37.6도에서 0.473 m/px)와 망원동에서 서울시청까지 거리(약 6.1 km)를 기준값과 비교해요.

## 노드 목록

### Kirchhoff Current Law (`kirchhoff-current-law`)

- 분야: physics
- 수식: `sum(I_in) = sum(I_out)`
- 가정: negligible charge accumulation, lumped network
- 쓰임: body volume-conductor network, circuit analysis

### Ohm Law (`ohm-law`)

- 분야: physics
- 수식: `V = I * R`
- 가정: linear resistive medium

### Quasi-static Volume Conduction (`quasi-static-volume-conduction`)

- 분야: physics
- 수식: `div(sigma * grad(phi)) = -I_v`
- 가정: frequencies below ~1 kHz, capacitive and inductive effects negligible
- 쓰임: ECG and body surface potential, inverse problem from wrist ECG

### Kirchhoff-Helmholtz Boundary Integral (`kirchhoff-helmholtz-boundary-integral`)

- 분야: physics
- 수식: `phi(x) = integral_S (G * dphi/dn - phi * dG/dn) dS`
- 가정: homogeneous interior, known boundary values
- 쓰임: interior potential from surface nodes

### Physics Informed Neural Network (`physics-informed-neural-network`)

- 분야: learning_method
- 수식: ``

### Moens-Korteweg Pulse Wave Velocity (`moens-korteweg-pulse-wave-velocity`)

- 분야: physiology
- 수식: `PWV = sqrt(E * h / (rho * D))`
- 쓰임: arterial pulse wave, pulse transit time

### Pulse Arrival Time (`pulse-arrival-time`)

- 분야: physiology
- 수식: `PAT = PEP + PTT`
- 쓰임: ECG R-peak to PPG foot delay

### Heart Rate Variability (`heart-rate-variability`)

- 분야: physiology
- 수식: `RMSSD = sqrt(mean(diff(IBI)^2)); SDNN = std(IBI)`

### SpO2 Ratio of Ratios (`spo2-ratio-of-ratios`)

- 분야: physiology
- 수식: `R = (AC_red/DC_red)/(AC_ir/DC_ir); SpO2 = 110 - 25*R`
- 가정: uncalibrated generic curve

### Inverse Kinematics from Wrist IMU (`inverse-kinematics-from-wrist-imu`)

- 분야: motion
- 수식: `orientation = integrate(gyro) fused with gravity(accel)`

### Barometric Altitude (`barometric-altitude`)

- 분야: physics
- 수식: `h = 44330 * (1 - (p/p0)^(1/5.255))`

### Boolean Satisfiability (`boolean-satisfiability`)

- 분야: mathematics
- 수식: `find x in {0,1}^n with AND_j OR_i literal_ij = true`
- 쓰임: constraint problems, P vs NP research

### Least Squares (`least-squares`)

- 분야: mathematics
- 수식: `x = argmin ||A x - b||^2 = (A^T A + lambda I)^-1 A^T b`
- 쓰임: regularised inverse problems, curve fitting

### Fourier Transform (`fourier-transform`)

- 분야: mathematics
- 수식: `X(f) = sum_n x[n] * exp(-2*pi*i*f*n/N)`
- 쓰임: rhythm, respiration and tremor frequencies from sensor series

### Web Mercator ground resolution (`web-mercator-ground-resolution`)

- 분야: geodesy
- 수식: `m_per_px = C*cos(lat)/(512*2^zoom), C = 40075016.686 m`
- 계산식: `mpp = 40075016.686*cos(lat*pi/180)/(512*pow(2,zoom))`; `across_m = mpp*width_px`
- 가정: spherical Web Mercator (EPSG:3857), pixel ratio 1
- 적용 범위: |lat| < 85; error grows with latitude span inside the image
- 쓰임: how much ground a satellite view covers, sizes read from imagery

### Haversine great-circle distance (`haversine-distance`)

- 분야: geodesy
- 수식: `d = 2R asin( sqrt( sin^2(dphi/2) + cos phi1 cos phi2 sin^2(dlambda/2) ) ), R = 6371008.8 m`
- 계산식: `p1 = lat1*pi/180`; `p2 = lat2*pi/180`; `dp = (lat2-lat1)*pi/180`; `dl = (lon2-lon1)*pi/180`; `a = pow(sin(dp/2),2) + cos(p1)*cos(p2)*pow(sin(dl/2),2)`; `d_m = 2*6371008.8*asin(sqrt(a))`
- 가정: spherical Earth
- 적용 범위: error < 0.5 % against the ellipsoid
- 쓰임: distance to a place, radius of an area

### VARI visible vegetation index (`vari-vegetation-index`)

- 분야: remote sensing
- 수식: `VARI = (G - R) / (G + R - B)`
- 계산식: `vari = (G - R)/(G + R - B)`
- 가정: RGB only (no near-infrared), similar light across the image
- 적용 범위: VARI > ~0.1 suggests vegetation; weaker than NDVI, shadows and water confuse it
- 쓰임: green space share from satellite RGB, comparing two dates

### Relative change between two observations (`relative-change`)

- 분야: statistics
- 수식: `change = (x2 - x1) / x1, points = x2 - x1 (for shares)`
- 계산식: `change = (x2 - x1)/x1`; `points = x2 - x1`
- 가정: same method and area for both
- 적용 범위: x1 != 0; report shares as percentage points
- 쓰임: green space or building change, trend

### Solar elevation angle (`solar-elevation`)

- 분야: astronomy
- 수식: `sin(h) = sin(phi) sin(delta) + cos(phi) cos(delta) cos(H), delta = 23.44 deg * sin(360/365 * (284 + n)), H = 15 deg * (solar_time - 12)`
- 계산식: `delta = 23.44*pi/180*sin(2*pi*(284 + n)/365)`; `H = 15*pi/180*(solar_time - 12)`; `phi = lat*pi/180`; `h_deg = asin(sin(phi)*sin(delta) + cos(phi)*cos(delta)*cos(H))*180/pi`
- 가정: no refraction, circular orbit approximation
- 적용 범위: about 1 deg accuracy
- 쓰임: shadow length, daylight

### Object height from its shadow (`height-from-shadow`)

- 분야: remote sensing
- 수식: `H = L * tan(h)`
- 계산식: `H_m = L_m*tan(h_deg*pi/180)`
- 가정: flat ground, known capture time
- 적용 범위: h_deg > 10; capture time of mosaics is often unknown, so state the uncertainty
- 쓰임: checking OSM building heights from imagery

### Heart rate from PPG dominant frequency (`heart-rate-from-ppg`)

- 분야: physiology
- 수식: `HR = 60 * f_peak`
- 계산식: `hr_bpm = 60*f_peak`
- 가정: wrist still, rhythm close to regular
- 적용 범위: 40-200 bpm; motion artefacts dominate when the arm moves
- 쓰임: pulse from sensors_read
