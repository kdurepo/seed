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
| `source` | 찾은 출처 URL |

## `math_eval`이 아는 것

`+ - * / ^`, 괄호, `sin cos tan asin acos atan exp ln log log10 sqrt abs pow hypot min max floor ceil round`, 상수 `pi e`. 앞 줄에서 만든 이름은 뒷줄에서 바로 쓸 수 있어요.

## 확인

`MemoryToolsTest.knowledgeStartsEmptyAndLearnedFormulasRun`이 앱에 내장 지식이 0개인지, 실행 중에 저장한 공식이 검색되고 계산되고 다시 켜도 남는지 확인해요. `mapStyleUsesOnlyGivenSources`는 지도가 자비스가 넘긴 주소만 쓰는지 확인해요.
