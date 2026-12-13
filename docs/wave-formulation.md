# S 통합 파동·전도 방정식 (손목 ECG/PPG → 전신)

이 문서는 `s-wear-os` 브랜치(사용자 최신 코드: `PhysicsCore`, `AdaptivePINN`, `BodyDynamics`)와
`claude/project-thread-6j46ew` 브랜치(`KirchhoffNetwork`, `KirchhoffHelmholtz`, `BodyPINN`, `Reconstruction`, `PersonalModel`)를
하나의 수학 체계로 묶는 제안서입니다. 앱 코드는 바꾸지 않았습니다.

먼저 정직한 결론부터 적습니다.

* **"완벽한" 단일 파동 방정식은 없습니다.** 몸 안에는 물리적으로 다른 세 현상이 있고, 각각 다른 방정식이 정확합니다.
  1. 심장 안에서 퍼지는 **전기 활성파**(반응-확산, 진짜 파동).
  2. 몸통·팔다리로 퍼지는 **전위장**(준정적 포아송 방정식, 파동이 아니라 순간 전달).
  3. 동맥을 따라 가는 **맥파**(1차원 쌍곡형 방정식, 진짜 기계적 파동, 4–12 m/s).
* 세 방정식은 **키르히호프 전류 법칙(KCL)** 이라는 같은 보존 법칙에서 나오고, 시간 지연(PEP, PTT)으로 서로 결합됩니다. 이것이 "통합"의 정확한 의미입니다.
* 손목 신호 두 개(단일 리드 ECG, PPG)로 **식별 가능한 양은 소수**입니다(§7). 나머지는 사전분포(prior)가 정합니다. 수식이 정확해도 이 한계는 사라지지 않습니다.

---

## 0. 기호

| 기호 | 뜻 | 단위 |
|---|---|---|
| Ω, ∂Ω | 몸(조직) 영역, 피부 경계 | |
| σ(x) | 조직 전기전도도 | S/m |
| φ(x,t) | 전위 | V |
| **J**ᵢ | 심근 세포가 만드는 원천(impressed) 전류밀도 | A/m² |
| **p**(t) | 심장 등가 쌍극자 모멘트 | A·m |
| A(x,t), Q(x,t), P(x,t) | 동맥 단면적, 유량, 압력 (x = 혈관 축 좌표) | m², m³/s, Pa |
| c | 맥파 속도(PWV) | m/s |
| ρ, μ | 혈액 밀도(≈1050 kg/m³), 점도(≈3.5 mPa·s) | |

---

## 1. 출발점: 맥스웰 방정식 → 키르히호프 전류 법칙

전하 보존 ∇·**J**_total + ∂ρ_q/∂t = 0 과 **J** = σ**E** + **J**ᵢ, **E** = −∇φ − ∂**A**/∂t 에서 시작합니다.

### 1.1 준정적 근사가 성립하는 조건 (수치로 확인)

| 조건 | 생체 값 (근육, σ ≈ 0.3 S/m) | 판정 |
|---|---|---|
| 유도(자기) 효과: 표피 깊이 δ = √(2/(ωμ₀σ)) ≫ 몸 크기 | 100 Hz에서 δ ≈ 92 m, 1 kHz에서 ≈ 29 m | **성립**, 몸은 2 m 이하 |
| 전파 지연: 전자기 파장 ≫ 몸 크기 | 수 km 이상 | **성립** |
| 변위전류: ωε/σ ≪ 1 | 100 Hz에서 0.02–0.19 (ε_r 10⁶–10⁷), 1 kHz에서 ≈ 0.07 | **대체로 성립**, 이 항이 가장 큰 오차원 (Plonsey–Heppner 1967) |

그러면 ∂**A**/∂t 와 변위전류를 버리고 다음이 남습니다.

$$
\nabla\cdot\big(\sigma\nabla\varphi\big) = \nabla\cdot\mathbf J_i \qquad (x\in\Omega) \tag{1}
$$

**중요한 귀결:** 몸통·팔다리의 전위장은 **파동이 아닙니다.** 심장에서 손목까지 전위는 사실상 동시에(ns 이하) 나타납니다.
ECG 파형의 "파동성"은 전부 심장 안 원천 **J**ᵢ(t)의 시간 변화에서 옵니다. 그래서 몸 쪽에 실수(real) κ를 가진 Helmholtz
연산자 (∇² − κ²)를 쓰는 것은 물리 법칙이 아니라 **정규화(평활화) 선택**입니다(§5.1).

### 1.2 경계 조건 (정확한 것)

* 피부-공기 경계(공기는 절연체): σ ∂φ/∂n = 0 on ∂Ω. **정확**합니다(전극 아래 제외).
* 조직 경계면 S_k (예: 폐/근육/뼈): φ 연속, σ∂φ/∂n 연속.
* 전극(완전 전극 모델, CEM): 전극 l 위에서 φ + z_l σ ∂φ/∂n = U_l, ∫_{e_l} σ ∂φ/∂n dS = I_l.
  ECG 증폭기는 입력 임피던스가 커서 I_l ≈ 0 이므로 전극은 전위를 "읽기만" 합니다.
* 기준: ∫_{∂Ω} φ dS = 0 (또는 접지 노드 하나). 이것이 없으면 해가 상수만큼 정해지지 않습니다.

이 조건에서 (1)의 순방향 문제는 **해가 유일**합니다(상수 제외). 이것은 근사가 아니라 정리입니다.

### 1.3 심장 원천: 등가 쌍극자

심장 밖에서 보면 원천은 다중극 전개로 쓸 수 있고, 첫 항이 쌍극자입니다.

$$
\nabla\cdot\mathbf J_i \approx -\,\mathbf p(t)\cdot\nabla\delta(x-x_h) \tag{2}
$$

* 심장에서 손목까지 거리(≈ 0.5 m)가 심장 크기(≈ 0.1 m)보다 커서 사분극 이상의 항은 몇 % 수준입니다. **근사**입니다.
* 심장 안의 실제 활성파는 단일도메인(monodomain) 반응-확산 방정식
  χ(C_m ∂V_m/∂t + I_ion) = ∇·(σ_m ∇V_m) 이 정확한 모델이고, **p**(t) = ∫_heart −σ_i∇V_m dV 가 그 요약입니다.
  손목 한 리드로는 이 방정식의 해를 복원할 수 없으므로 앱은 **p**(t)까지만 다룹니다. 이것이 맞는 해상도입니다.

### 1.4 이산화 = 키르히호프 전류 법칙

(1)을 유한체적으로 나누면, 노드 i 에서 들어오고 나가는 전류의 합이 원천과 같다는 KCL이 됩니다.

$$
\sum_{j\sim i} g_{ij}\,(v_i - v_j) = s_i
\;\;\Longleftrightarrow\;\; \mathbf L\,\mathbf v = \mathbf D\,\mathbf p,
\qquad g_{ij} = \frac{\sigma_{ij}\,A_{ij}}{\ell_{ij}} \tag{3}
$$

* L은 가중 그래프 라플라시안이고, 피부 절연(σ∂φ/∂n = 0)은 "공기로 가는 간선이 없음"으로 **자동으로** 들어갑니다.
* Σᵢ sᵢ = 0 (쌍극자는 알짜 전류 0)이어야 L v = D p 가 풀립니다. 기준은 L + 11ᵀ/n 으로 고정합니다.
* 격자를 세밀하게 하면 (3)은 (1)로 수렴합니다. 22노드/10노드 그래프는 **덩어리(lumped) 근사**입니다.

**코드 대응**

| 수식 | 6j46ew 브랜치 | s-wear-os 브랜치 |
|---|---|---|
| (3) L, g = σA/ℓ | `KirchhoffNetwork` 생성자 (σ_torso .25, σ_limb .35) | `PhysicsCore.EDGES` (모든 g = 1) |
| D p (영합 쌍극자) | `KirchhoffNetwork.buildDipole` | 없음 (노드 0에 측정값을 직접 Dirichlet으로 고정) |
| 기준 고정 | `L + 11ᵀ/n` | 노드 9를 0으로 고정 |

---

## 2. Kirchhoff–Helmholtz 경계 적분 (정확히 어디서 성립하나)

### 2.1 정리

u가 영역 V 안에서 (∇² − κ²)u = 0 을 만족하면, G(x,y) = e^{−κr}/(4πr) 일 때

$$
u(x) = \oint_{\partial V}\Big[\,G(x,y)\,\frac{\partial u}{\partial n_y} - u(y)\,\frac{\partial G}{\partial n_y}(x,y)\Big]\,dS_y,\qquad x\in V \tag{4}
$$

* κ = 0 (라플라스): 균질 전도체의 전위에 대해 **정확**합니다.
* κ = −ik (복소, k = ω/c): 시간 조화 파동 방정식의 원래 Kirchhoff–Helmholtz 적분이며 **정확**합니다.
* κ 실수 > 0 (현재 맥파 장에 쓰는 κ = 2): 수학적으로는 맞지만 맥파의 지배 방정식이 아닙니다(§5.1).

### 2.2 몸에 맞는 형태: 절연 피부 + 불균질 조직 (Geselowitz 1967)

피부에서 ∂φ/∂n = 0 이므로 (4)의 첫 항(단층)은 사라지고, 조직 경계면마다 이중층 항이 생깁니다.

$$
\frac{\sigma_k^- + \sigma_k^+}{2}\,\varphi(x) = \sigma_0\,\varphi_\infty(x)
\;-\;\frac{1}{4\pi}\sum_k(\sigma_k^- - \sigma_k^+)\oint_{S_k}\varphi(y)\,
\frac{\partial}{\partial n_y}\frac{1}{|x-y|}\,dS_y, \qquad x\in S_k \tag{5}
$$

여기서 φ_∞(x) = **p**·(x − x_h)/(4πσ₀|x − x_h|³) 는 무한 균질 매질의 쌍극자 전위입니다.

* 이것이 **경계요소법(BEM)** 으로 ECG 순방향 문제를 푸는 표준식이고, 조직이 조각별로 균질하면 **정확**합니다.
* 오차는 (a) 피부 메쉬 구적, (b) 조직 경계 모델, (c) σ 값에서 옵니다. 6j46ew의 `solidAngle` 정규화는 (a)의 주항을 지우는 올바른 처리입니다.

**코드 대응과 제안**

* `KirchhoffHelmholtz.integral` 은 (4)를 그대로 구현합니다. 전기장에는 κ = 0 을 쓰고 있어 맞습니다.
* 다만 `Reconstruction`에서 피부의 `dudn`을 등가원천에서 계산해 넣고 있는데, 물리적으로 전기장은 **∂φ/∂n = 0 이 정답**입니다.
  절연 조건을 쓰면 (4)는 이중층 항만 남아 더 단순하고 더 정확해집니다. `BodyPINN`의 경계 손실이 이미 이 조건을 강제하므로 둘을 일치시키는 것이 좋습니다.

### 2.3 역문제의 근본 한계 (Helmholtz 1853)

Helmholtz 자신이 증명한 정리: **표면 전위를 완전히 알아도 내부 원천 분포는 유일하지 않습니다.**
원천을 "심장 한 점의 쌍극자 **p**(t)"로 제한할 때에만 유일해집니다. 그래서 앱의 역문제 변수는 **p**(t) 3개뿐이어야 하고,
"전신 전위"는 그 3개에서 순방향으로 계산되는 **결과**입니다. 이 구조는 6j46ew의 `KirchhoffNetwork.invert`가 이미 따르고 있습니다.

---

## 3. 단일 리드 ECG 역문제 (정확한 베이즈 형태)

순방향: v = Z D p, Z = (L + 11ᵀ/n)⁻¹. 시계 리드 ℓ (왼손목 − 오른손가락)의 측정은

$$
y(t) = \mathbf m^\top \mathbf v(t) + \varepsilon(t) = \mathbf a^\top \mathbf p(t) + \varepsilon(t),\qquad \mathbf a = (\mathbf m^\top \mathbf Z\mathbf D)^\top \in\mathbb R^3 \tag{6}
$$

사전분포 **p**(t) ~ N(**μ**_p(t), **Σ**_p) (PTB/PTB-XL VCG에서 학습, `VcgPrior`), 잡음 ε ~ N(0, s²)일 때 사후분포는 닫힌 형태입니다.

$$
\hat{\mathbf p} = \boldsymbol\mu_p + \frac{\boldsymbol\Sigma_p\mathbf a}{\mathbf a^\top\boldsymbol\Sigma_p\mathbf a + s^2}\,\big(y - \mathbf a^\top\boldsymbol\mu_p\big),
\qquad
\boldsymbol\Sigma_{\text{post}} = \boldsymbol\Sigma_p - \frac{\boldsymbol\Sigma_p\mathbf a\mathbf a^\top\boldsymbol\Sigma_p}{\mathbf a^\top\boldsymbol\Sigma_p\mathbf a + s^2} \tag{7}
$$

임의 노드/표면점 x의 전위와 신뢰도:

$$
\hat\varphi(x,t) = \mathbf z(x)^\top\hat{\mathbf p}(t),\qquad
\operatorname{Var}\varphi(x) = \mathbf z(x)^\top\boldsymbol\Sigma_{\text{post}}\,\mathbf z(x) \tag{8}
$$

* (7)은 선형-가우시안 가정 아래 **정확**합니다(근사가 아님). 6j46ew의 Tikhonov 해와 같은 식입니다.
* **랭크 1 갱신**입니다. 한 시각의 측정은 **p**의 한 방향(**Σ**_p **a**)만 줄입니다. 나머지 두 방향은 사전분포 그대로입니다.
  신뢰도 색이 리드 축과 평행한 부위에서만 높아지는 것은 버그가 아니라 이 수식의 정직한 결과입니다.

### 3.1 s-wear-os 의 `BodyDynamics.inverse` 에 대한 해석

현재 식은 (HᵀH + λKᵀK + μI)x = Hᵀy, K = L + (d − k²)I, k = 0.35, d = 0.20 입니다.

* d − k² = 0.0775 > 0 이므로 K는 양정치이고, 물리적으로는 **모든 노드에서 접지로 새는 션트 전도도 0.0775** 와 같습니다.
  몸에는 그런 누설 경로가 없으므로 이 항은 물리 법칙이 아니라 정규화입니다.
* 해가 측정값 y 한 개에 대해 **완전히 선형**입니다. 검산 결과 출력은 y × [0.99, 0.80, 0.55, 0.29, 0.23, 0.20, 0.15, 0.11, 0.11, 0.21] 로,
  "전신 분포"는 매 순간 **같은 공간 패턴에 스칼라 하나를 곱한 것**입니다(문서 끝 검산 참조).
* 제안: K를 순수 L(κ = 0)로 두고, 원천을 노드 0의 Dirichlet 값이 아니라 쌍극자 D p 로 바꾸면 (6)–(8)이 그대로 적용됩니다.

---

## 4. 동맥 맥파: 1차원 혈류 방정식 (진짜 파동)

### 4.1 비선형 1D 방정식 (Formaggia/Sherwin/Olufsen 계열)

각 동맥 분절 x ∈ [0, ℓ] 에서

$$
\frac{\partial A}{\partial t} + \frac{\partial Q}{\partial x} = 0 \qquad\text{(질량 보존)} \tag{9}
$$

$$
\frac{\partial Q}{\partial t} + \frac{\partial}{\partial x}\Big(\alpha\frac{Q^2}{A}\Big) + \frac{A}{\rho}\frac{\partial P}{\partial x} = -K_R\frac{Q}{A}
\qquad\text{(운동량)} \tag{10}
$$

$$
P = P_{\text{ext}} + \frac{\beta}{A_0}\big(\sqrt A - \sqrt{A_0}\big),\qquad \beta = \frac{\sqrt\pi\,E\,h}{1-\nu^2}\;\;(\nu = \tfrac12\Rightarrow \tfrac43\sqrt\pi E h)
\qquad\text{(관벽 법칙)} \tag{11}
$$

* 속도 단면 u ∝ 1 − (r/R)^γ 가정: α = (γ+2)/(γ+1), K_R = 2π(γ+2)μ/ρ. 포아죄유(γ=2)는 α = 4/3, K_R = 8πμ/ρ, 흔히 쓰는 γ=9는 α = 1.1, K_R = 22πμ/ρ.
* 국소 파속: c(A) = √(A/ρ · ∂P/∂A) = √(β√A / (2ρA₀)).
* A = A₀ 에서 **Moens–Korteweg** 식이 나옵니다:
  c₀² = 2Eh/(3ρr₀) (ν = ½), 얇은 벽·ν = 0 형태로는 c₀² = Eh/(2ρr₀).
* 특성변수 W± = u ± 4(c − c₀) 가 각각 ±(u ± c) 속도로 이동합니다. 쌍곡형이므로 **진짜 파동**이고, 반사·중첩이 생깁니다.

### 4.2 정확도

* 축대칭, 얇은 탄성벽, 단면 평균 속도 가정. 측정과 비교한 문헌(Alastruey 2011 실리콘 네트워크, Boileau 2015 벤치마크)에서
  압력 파형 오차 수 % 수준입니다. **좋은 근사이지 정확식은 아닙니다.**
* 벽의 점탄성(크리프), 큰 동맥의 Womersley 비정상 단면(대동맥 Womersley 수 ≈ 18), 근육 긴장에 따른 E 변화가 남은 오차입니다.

### 4.3 선형화 = 전신선(telegrapher) 방정식 = 감쇠 파동 방정식

작은 진폭에서 C' = A₀/(ρc₀²), L' = ρ/A₀, R' = 8πμ/A₀² 로 두면

$$
C'\,\partial_t P + \partial_x Q = 0,\qquad L'\,\partial_t Q + \partial_x P = -R' Q \tag{12}
$$

$$
\Longrightarrow\quad \frac{\partial^2 P}{\partial t^2} + \frac{R'}{L'}\frac{\partial P}{\partial t} = c_0^2\,\frac{\partial^2 P}{\partial x^2},\qquad c_0 = \frac{1}{\sqrt{L'C'}},\quad Z_0 = \sqrt{\frac{L'}{C'}} = \frac{\rho c_0}{A_0} \tag{13}
$$

주파수 영역(P = P̂(x)e^{iωt})에서는

$$
\frac{d^2\hat P}{dx^2} = \gamma(\omega)^2\,\hat P,\qquad \gamma^2 = (R' + i\omega L')\,i\omega C' \tag{14}
$$

**이것이 맥파에 대한 올바른 Helmholtz 방정식입니다.** 3차원 조직이 아니라 1차원 혈관 축 위에서, 실수가 아닌 **복소 파수** γ(ω)를 가집니다.

### 4.4 분기점 = 다시 KCL

분기점에서는 (a) 유량 보존 Q_parent = Σ Q_child (**혈류의 키르히호프 전류 법칙**), (b) 압력 연속(비선형에서는 전압력 P + ½ρu² 연속)입니다.
선형에서 반사계수는

$$
\Gamma = \frac{Y_0 - \sum_i Y_i}{Y_0 + \sum_i Y_i},\qquad Y = \frac{1}{Z_0} = \frac{A_0}{\rho c_0} \tag{15}
$$

### 4.5 말단 = Windkessel

말단 혈관상은 3요소 Windkessel (R₁, C, R₂):

$$
Q\Big(1 + \frac{R_1}{R_2}\Big) + C R_1\,\frac{dQ}{dt} = \frac{P}{R_2} + C\,\frac{dP}{dt},\qquad
Z_T(\omega) = R_1 + \frac{R_2}{1 + i\omega R_2 C} \tag{16}
$$

R₁ = Z₀ 로 두면 고주파(Z_T → R₁)에서 말단 반사가 0이 됩니다(정합). 저주파 반사는 R₂, C 가 정합니다.

### 4.6 손목까지의 닫힌 형태 전달함수 (앱에 바로 쓸 수 있는 식)

분절 길이 ℓ, 부하 임피던스 Z_L 일 때 입력 임피던스와 분절 끝/처음 압력비는 정확히

$$
Z_{in} = Z_0\,\frac{Z_L + Z_0\tanh\gamma\ell}{Z_0 + Z_L\tanh\gamma\ell},\qquad
\frac{\hat P(\ell)}{\hat P(0)} = \frac{1}{\cosh\gamma\ell + (Z_0/Z_L)\sinh\gamma\ell} \tag{17}
$$

대동맥 근부에서 손목까지 경로의 분절을 곱하면 H_wrist(ω) = Π_k P̂_k(ℓ_k)/P̂_k(0) 이 됩니다. 선형 트리에서 이것은 **정확**합니다.

* 반사가 없고(Z_L = Z₀) 감쇠가 없으면 H = e^{−iωℓ/c₀}, 즉 순수 지연 ℓ/c 로 줄어듭니다.
  현재 `Reconstruction`의 `delay = path / PWV` 가 바로 이 특수 경우입니다. (17)은 그 일반화로, 반사파(이중 맥박 절흔)와 진폭 증폭까지 냅니다.

### 4.7 대표 수치 (검산, 문헌 범위의 예시 값)

| 동맥 | 계산 c₀ (ν=½) | 문헌 PWV 범위 | Womersley 수 (1.2 Hz) | R'/L' (1/s) |
|---|---|---|---|---|
| 대동맥 (E 0.4 MPa, h/r 0.125) | 5.6 m/s | 4–8 m/s (나이 증가) | ≈ 18 | 0.2 |
| 요골 (E 1.2 MPa, h/r 0.25) | 13.8 m/s | 8–12 m/s | ≈ 2 | 14 |

큰 동맥은 감쇠가 작아 파동이 거의 무손실로 가고, 작은 동맥에서 점성 감쇠가 커집니다. E, h 는 개인차가 커서 이 표는 **예시**입니다.

**코드 대응**

| 수식 | 현재 코드 | 판정 |
|---|---|---|
| (9)–(11) | 없음 | 추가 제안 |
| (12)–(13) | s-wear-os `BodyDynamics.solve`: 저항만 있는 정상(steady) KCL 망, 입력은 사인파 | C', L' 이 없어 **지연·반사가 생기지 않음**. 파동이 아니라 순간 전류 분배 |
| (15) KCL 분기 | `BodyDynamics.solve` 의 노드 보존 (`maxConservationResidual`) | 맞음. 여기에 C', L' 만 추가하면 (12)의 이산형이 됨 |
| (17) 지연 | 6j46ew `Reconstruction`: `delay = (path_j − path_wrist)/PWV` | 무반사·무손실 특수해 |
| c = 1/PWV 학습 | 6j46ew `PersonalModel` 칼만 갱신 (PWV 사전 7 m/s, PEP 85 ± 25 ms) | 구조는 맞음. §6의 식별성 한계 주의 |

---

## 5. 지금 코드에서 바로잡을 수식 세 가지

### 5.1 3차원 조직 속 실수 κ Helmholtz 맥파 장

6j46ew `Reconstruction`은 맥파 표면장에 `KirchhoffHelmholtz(2.0, …)`(G = e^{−2r}/4πr)를 씁니다.
맥파는 조직을 통해 3차원으로 퍼지지 않고 **혈관을 따라** 갑니다. 실수 κ는 "거리에 따라 지수적으로 흐려지는 보간 커널"일 뿐입니다.

제안: 혈관 트리 노드 값은 (17)로 계산하고, 피부 표면장은 각 표면점을 **가장 가까운 혈관 분절에 투영**해 그 분절의 A(x,t)를 쓰는 방식(또는 κ = 0 평활화를 명시적으로 "보간"이라 부르기)으로 바꿉니다.

### 5.2 PINN 물리 잔차가 시간 정보를 갖지 않음 (s-wear-os `AdaptivePINN`)

현재 잔차는 노드 1–8에서 그래프 라플라스 Σ(y_i − y_j) = 0, 노드 0 = 측정, 노드 9 = 0 입니다.
이 경계값 문제의 해는 **유일한 조화 확장** y_i = h_i · y₀ 이고, 검산 결과 h = [1, 0.718, 0.436, 0.154, 0.077, 0.103, 0.051, 0.051, 0.051, 0] 입니다.

* 따라서 물리 잔차가 0인 PINN의 내부 노드 출력은 **측정 채널의 예측값에 고정 상수를 곱한 것**과 같습니다. PINN이 더해 주는 정보는 "다음 샘플 예측" 하나입니다.
* 영속(persistence) 기준선과 시간순 train/validation/test 분리는 과학적으로 아주 좋은 설계이고, 그대로 유지하기를 권합니다.
* 제안: 잔차를 (12)의 이산형(시간 미분 포함)으로 바꾸면 노드들이 서로 다른 지연·진폭을 가지게 되고, 학습 변수에 c₀, Windkessel, PEP 같은 **물리 파라미터**가 생깁니다(§6).

### 5.3 전기 역문제의 Dirichlet 원천

§3.1 참고. 측정 리드 값을 "노드 0의 전위"로 고정하면 리드가 두 점의 **전위차**라는 사실과 쌍극자 원천 구조가 사라집니다. (6)의 y = **a**ᵀ**p** 형태가 정확한 측정 모델입니다.

---

## 6. 통합 모델과 PINN 손실

### 6.1 결합 구조 (시간 순서)

```
심근 활성파 (반응-확산)            ← 손목으로 복원 불가, p(t)로 요약
   │  p(t)
   ▼
몸 전위  ∇·(σ∇φ) = ∇·J_i  (1)     ← 순간 전달, 경계 ∂φ/∂n = 0
   │  리드 y(t) = aᵀp(t)  (6)     ← 시계 ECG
   │
   │  전기-기계 지연 PEP (R 피크 → 대동맥판 열림)
   ▼
대동맥 근부 유입  Q_in(t − t_R − PEP)
   ▼
1D 동맥 트리 (9)–(16), 분기 KCL (15)
   ▼
손목 A(x_w, t)  →  PPG(t) = b₀ − b₁·(A(x_w,t) − A₀) + 잡음   ← 시계 PPG (베어-람베르트, 원시 광량은 혈액량과 반대 부호)
```

결합 방정식(맥파 도달 시간):

$$
\text{PAT} = t_{\text{PPG foot}} - t_R = \text{PEP} + \int_{\text{aortic root}}^{\text{wrist}} \frac{ds}{c(s)} \tag{18}
$$

### 6.2 하나의 PINN 손실 (제안)

학습 변수: 전위망 θ_φ, 혈류망 θ_A (또는 (12)의 노드 상태), 물리 파라미터 ψ = {p(t), c₀ 또는 β 배율, PEP, R₁, C, R₂, PPG 이득 b₀, b₁}.

$$
\begin{aligned}
\mathcal L =\;& \frac{1}{s^2}\sum_t\big(y(t) - \mathbf a^\top\mathbf p(t)\big)^2
&&\text{ECG 데이터 (6)}\\
+\;& \lambda_1\big\langle |\nabla\!\cdot(\sigma\nabla\varphi_\theta) - \nabla\!\cdot\mathbf J_i(\mathbf p)|^2\big\rangle_{\Omega}
+ \lambda_2\big\langle |\sigma\,\partial_n\varphi_\theta|^2\big\rangle_{\partial\Omega}
&&\text{(1), 절연 경계}\\
+\;& \lambda_3\big\langle |C'\partial_tP_\theta + \partial_xQ_\theta|^2 + |L'\partial_tQ_\theta + \partial_xP_\theta + R'Q_\theta|^2\big\rangle_{\text{tree}}
&&\text{(12) 또는 (9)–(11)}\\
+\;& \lambda_4\sum_{\text{junctions}}\Big|Q_p - \sum Q_c\Big|^2 + \lambda_5\sum_{\text{leaves}}\big|\text{(16) 잔차}\big|^2
&&\text{KCL 분기, Windkessel}\\
+\;& \frac{1}{s_{\text{ppg}}^2}\sum_t\big(\text{PPG}(t) - b_0 + b_1(A_\theta(x_w,t)-A_0)\big)^2
&&\text{PPG 데이터}\\
+\;& \frac{(\text{PAT}_{\text{obs}} - \text{PEP} - \int ds/c)^2}{s_{\text{pat}}^2}
+ \big\|\psi - \psi_{\text{prior}}\big\|^2_{\Sigma_\psi^{-1}}
&&\text{(18), 사전분포}
\end{aligned}
$$

* λ 들은 "가중치 조정"이 아니라 각 잔차의 **잡음 분산의 역수**로 두면 손실 전체가 음의 로그 사후확률이 되고, 신뢰도 표시가 수학적으로 일관됩니다.
* 온디바이스 계산량을 고려하면 전위 부분은 (7)의 닫힌 해가 이미 정확하므로 신경망이 필요 없습니다.
  PINN은 **혈류 트리의 비선형 부분과 파라미터 ψ 추정**에 쓰는 것이 가장 이득이 큽니다.

---

## 7. 손목 신호로 식별 가능한 것과 불가능한 것

| 양 | 식별성 | 근거 |
|---|---|---|
| 심박수, 박동 간격, HRV | **식별 가능**(정확) | R 피크, PPG 발 시점 |
| 쌍극자의 리드 방향 성분 **a**ᵀ**p**(t) | **식별 가능** | (6) 그대로 |
| 쌍극자의 나머지 2성분 | **불가능**, 사전분포 | (7) 랭크 1 |
| 쌍극자 절대 크기 vs 조직 전도도 σ | **불가능**(척도 모호성 y ∝ p/σ) | (1)이 σ 배율에 대해 불변 |
| 내부 원천 분포 | **불가능** | Helmholtz 1853 비유일성 |
| 전신 전위 φ(x,t) | **부분적**: z(x)가 리드 방향과 겹치는 만큼 | (8) |
| PAT = PEP + PTT 합 | **식별 가능** | (18) |
| PEP와 PWV 각각 | **불가능**(합만 보임). PEP 사전분포 또는 추가 센서 필요 | (18) 한 식에 두 미지수 |
| 상대 맥파 파형, 반사 시점 | **부분적**(반사 거리 × c 곱만) | (17) |
| 절대 혈압, 절대 유량 | **불가능**(PPG 이득 b₁ 미지) | 교정 커프 필요 |
| 호흡수 | **식별 가능** | 호흡성 진폭·기저선·RSA 변조 |
| 뇌파(EEG) | **불가능** | 손목 ECG의 머리 노드 값은 심장 전위의 투영. EEG는 μV, ECG는 mV |
| 정지 상태 전신 자세 | **불가능**(IMU 하나) | 기존 AGENTS.md 한계와 같음 |

**식별성을 늘릴 수 있는 현실적인 방법**

* PEP 분리: 손목 가속도계로 BCG(심탄도) 대동맥판 열림 시점을 잡으면 PEP를 직접 볼 수 있습니다(신호가 약해 박동 평균 필요).
* PWV 분리: 시계를 팔에서 다른 거리(예: 팔꿈치 근처 PPG)로 두 번 측정하면 ΔPAT/Δℓ = 1/c 로 PEP가 소거됩니다.
* 쌍극자 3성분: 손목-손가락 외에 손목-다리(무릎) 접촉 리드를 추가로 30초 측정하면 **a** 벡터가 하나 더 생겨 랭크가 2가 됩니다.

---

## 8. 요약표: 어디가 정확하고 어디가 근사인가

| 층 | 방정식 | 정확한 범위 | 근사·오차원 |
|---|---|---|---|
| 몸 전위 | (1) 포아송 + 절연 경계 | 준정적 조건 아래 사실상 정확 | 변위전류(≤ 0.2), σ 값, 조직 경계 |
| 이산 KCL | (3) | 격자 → 0 극한에서 (1) | 덩어리 그래프 해상도 |
| KH 적분 | (4), (5) | κ = 0 전위, 조각별 균질 조직 | 메쉬 구적, 닫힘 오차 |
| 단일 리드 역문제 | (7), (8) | 선형-가우시안 가정에서 정확 | 사전분포가 결과의 2/3 방향을 결정 |
| 심장 원천 | (2) 쌍극자 | 원거리 주항 | 사분극 이상 몇 % |
| 맥파 | (9)–(11) | 실험 대비 수 % | 점탄성, Womersley, E 개인차 |
| 선형 맥파 | (12)–(17) | 작은 진폭 트리에서 해석해 | 비선형(대동맥 근부) |
| 결합 | (18) | 정의식 | PEP 미지 |

---

## 부록 A. 검산 (이 문서 작성 시 실행)

```text
s-wear-os PhysicsCore.graph(x):   x · [1, 0.7179, 0.4359, 0.1538, 0.0769, 0.1026, 0.0513, 0.0513, 0.0513, 0]  (x에 대해 정확히 선형)
s-wear-os BodyDynamics.inverse:   y · [0.990, 0.803, 0.548, 0.291, 0.233, 0.201, 0.148, 0.110, 0.110, 0.212]
K = L + (0.20 − 0.35²) I 의 최소 고유값 = 0.0775  (양정치 → 누설 션트와 동치)
표피 깊이 (σ = 0.3 S/m):  100 Hz 92 m,  1 kHz 29 m
ωε/σ:  100 Hz, ε_r 10⁶ → 0.019;  ε_r 10⁷ → 0.185;  1 kHz, ε_r 4·10⁵ → 0.074
```

## 부록 B. 참고문헌

* Plonsey R, Heppner DB. Considerations of quasi-stationarity in electrophysiological systems. *Bull Math Biophys* 1967.
* Geselowitz DB. On bioelectric potentials in an inhomogeneous volume conductor. *Biophys J* 1967.
* Helmholtz H. Ueber einige Gesetze der Vertheilung elektrischer Ströme in körperlichen Leitern. *Ann Phys* 1853.
* Somersalo E, Cheney M, Isaacson D. Existence and uniqueness for electrode models for electric current computed tomography. *SIAM J Appl Math* 1992 (완전 전극 모델).
* Formaggia L, Lamponi D, Quarteroni A. One-dimensional models for blood flow in arteries. *J Eng Math* 2003.
* Sherwin SJ, Franke V, Peiró J, Parker K. One-dimensional modelling of a vascular network in space-time variables. *J Eng Math* 2003.
* Olufsen MS et al. Numerical simulation and experimental validation of blood flow in arteries with structured-tree outflow conditions. *Ann Biomed Eng* 2000.
* Alastruey J et al. Pulse wave propagation in a model human arterial network: assessment of 1-D visco-elastic simulations against in vitro measurements. *J Biomech* 2011.
* Boileau E et al. A benchmark study of numerical schemes for one-dimensional arterial blood flow modelling. *Int J Numer Meth Biomed Eng* 2015.
* Westerhof N, Lankhaar JW, Westerhof BE. The arterial Windkessel. *Med Biol Eng Comput* 2009.
* Raissi M, Perdikaris P, Karniadakis GE. Physics-informed neural networks. *J Comput Phys* 2019.
* Kissas G et al. Machine learning in cardiovascular flows modeling: predicting arterial blood pressure from non-invasive 4D flow MRI data using physics-informed neural networks. *Comput Methods Appl Mech Eng* 2020.
