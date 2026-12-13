# 자비스 지식·수학 명세 (형식만, 내용은 실행 중에)

앱에는 분야별 공식이나 데이터 주소가 하나도 들어 있지 않아요. 신체, 위성, 날씨 같은 분야는 모두 예시일 뿐이고, 자비스가 요청마다 웹에서 공식과 출처를 찾아 계산하고, 다시 쓸 만한 것은 아래 형식으로 저장해요.

## 요청 하나에서 일어나는 일

1. 관련 있는 저장 노드가 있으면 첫 메시지에 함께 들어가요 (한국어 조사를 떼고 찾음).
2. 없으면 `web_search`, `web_fetch`로 공식, 공개 API, 지도·영상 타일 주소를 찾아요.
3. 실제 값은 `location_get`, `sensors_read`, `image_analyze`(아무 이미지나, 찾은 타일 주소로 그린 지도 화면), 웹 데이터에서 가져와요.
4. 계산은 `math_eval`이 해요. 식은 `이름 = 식` 줄의 목록이고, 변수에 실제 값을 넣어요.
5. 결과는 적용 범위 안에서만 단정하고, 벗어나면 정확도로 표시해요. 측정하지 않은 값은 지어내지 않아요.
6. 다시 쓸 만한 공식은 `knowledge_add`로 저장해요. 워치 안(`files/knowledge.json`)에 남아서 다음 요청부터 바로 쓰여요.

## 노드 형식

| 필드 | 뜻 |
|---|---|
| `name`, `category` | 이름과 분야 (필수) |
| `equation` | 사람이 읽는 수식 |
| `compute` | `math_eval`이 그대로 실행하는 줄 목록, 예: `["a = x*y", "b = sqrt(a)"]` |
| `variables` | 입력 변수와 단위, 뜻 |
| `assumptions` | 가정 |
| `valid` | 적용 범위와 오차 |
| `outputs` | 결과 변수 이름 |
| `keywords` | 한국어 검색어 |
| `source` | 찾은 출처 URL (저장하면 `ref`로 옮겨지고 `source`는 `learned`가 돼요) |
| `example` | 검증용 입력값(`variables`)과 기대값(`expect`) |

## `math_eval`이 아는 것

`+ - * / ^`, 괄호, `sin cos tan asin acos atan exp ln log log10 sqrt abs pow hypot min max floor ceil round`, 상수 `pi e`. 앞 줄에서 만든 이름은 뒷줄에서 바로 쓸 수 있어요.

## 지식 팩 (앱 밖에 두고 실행 중에 불러오기)

공식은 앱 코드에 넣지 않아요. 대신 노드 묶음을 JSON 파일(`[...]` 또는 `{"nodes":[...]}`)로 두고, 자비스에게 주소를 말하거나 입력하면 `knowledge_import`가 받아서 저장해요. 한 번 불러오면 워치에 남아요.

첫 팩: [`s-watch/knowledge-packs/physics-sensing.json`](../s-watch/knowledge-packs/physics-sensing.json)

| 노드 | 수식 | 가상 센서로 쓰는 법 |
|---|---|---|
| 키르히호프 전류 법칙 (KCL) | Σ I_k = 0, 연속체 ∇·J = 0 → ∇·(σ∇φ) = −I_v | 측정 못 한 가지 전류 = −(측정한 가지 합). 남는 값(residual)은 누설·측정 오차 |
| 부피 전도체 쌍극자 전위 | φ = p cosθ / (4πσr²) | 손목 전위에서 심장 쌍극자 한 성분 추정 |
| 키르히호프-헬름홀츠 적분 | p(r) = ∮ [G ∂p/∂n − p ∂G/∂n] dS, G = e^{−jkR}/(4πR) | 면(마이크 배열 등)에서 잰 값으로 안 잰 점의 장 재구성. k→0이면 체표면 전위 문제와 같은 꼴 |
| 1차 칼만 필터 | K = P⁻/(P⁻+R), x = x⁻ + K(z − x⁻) | 모델 + 측정으로 안 잰 상태와 불확실도 추정 |
| 역분산 가중 융합 | x̂ = Σ(z_i/σ_i²)/Σ(1/σ_i²) | 여러 센서를 하나의 더 정확한 값으로 |
| 상보 필터 | θ = α(θ + ω dt) + (1 − α) θ_acc | 자이로 + 가속도로 기울기 |

각 노드에는 `compute`(math_eval 줄), 변수와 단위, 가정, 적용 범위, 출처, 검증 예제가 있어요. `MemoryToolsTest.knowledgePackNodesStoreAndCompute`가 모든 노드의 예제를 계산해 기대값과 맞는지 확인해요.

팩을 더 만들 때는 같은 형식으로 파일을 추가하면 돼요. 앱 업데이트가 필요 없어요.

## MCP 도구

메뉴 → MCP 도구에서 서버 이름, 주소(Streamable HTTP, 예: `https://…/mcp`), 토큰(선택)을 넣으면 공식 MCP Kotlin SDK로 연결해서 `tools/list`의 도구를 `mcp_<서버>_<도구>` 이름으로 자비스에게 넘겨요. 자비스는 요청에 맞으면 그 도구를 부르고(`tools/call`), 결과를 화면 부품으로 보여 줘요. 토큰은 워치 앱 저장소에만 있고 화면이나 AI에게는 보내지 않아요. 예: 사용자의 Seed MCP 서버(`run`, `chart`, `compute`, `remember` …)를 그대로 붙일 수 있어요.

## 확인

`MemoryToolsTest.knowledgeStartsEmptyAndLearnedFormulasRun`이 앱에 내장 지식이 0개인지, 실행 중에 저장한 공식이 검색되고 계산되고 다시 켜도 남는지 확인해요. `mapStyleUsesOnlyGivenSources`는 지도가 자비스가 넘긴 주소만 쓰는지 확인해요.
