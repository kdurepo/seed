# S 노드 (PC) — 워치가 관리하는 코딩 에이전트 노드

워치(S 앱)가 **마스터 노드**이고, 폰과 PC는 워치에 등록되는 **작업 노드**예요. 워치에서 말하거나 "보내기"를 누르면 이 PC가 작업 폴더 안에서 파일을 읽고 고치고 명령을 실행해서 결과를 워치로 돌려줘요 (opencode 같은 코딩 에이전트).

```
워치 (마스터: 승인·지시·자비스 에이전트)
  │  Wear OS 메시지
폰 (작업 노드 + PC 중계, 포트 47800, 연결 코드로 AES-GCM 암호화)
  │  같은 Wi-Fi
PC (작업 노드: 코딩 에이전트, MCP, 화면 http://127.0.0.1:7801)
```

## 실행

1. 폰에 **S 노드** 앱을 설치하고 엽니다. 워치의 **기기 관리**(오른쪽 폰 버튼, 또는 설정 → 기기 관리 · 보내기)에 폰이 나타나면 **승인**합니다.
2. 폰 앱 → ⚙ 이 기기 설정 → **PC 연결 허용**을 켜면 주소(예: `192.168.0.12:47800`)와 연결 코드가 보여요.
3. PC에서 `s-node`(Windows는 `s-node.exe`)를 실행하면 브라우저에 화면이 열려요. ⚙ 설정에 폰 주소와 코드를 넣고 저장합니다.
4. 워치 기기 관리에 PC가 나타나면 **승인**합니다. AI 설정을 PC에서 따로 넣지 않으려면 PC 상세 화면에서 **워치 AI 설정 공유**를 켜세요.

설정 파일: `~/.s-node/config.json` (Windows는 `%USERPROFILE%\.s-node\config.json`). 기본 작업 폴더는 `~/s-workspace`.

## 에이전트 도구

| 도구 | 하는 일 |
| --- | --- |
| `list_dir`, `read_file`, `search` | 작업 폴더 탐색 |
| `write_file`, `edit_file` | 파일 만들기 · 정확한 문자열 치환 |
| `run_shell` | 빌드 · 테스트 · git (기본: 매번 이 PC 화면에서 허용/거절) |
| `open_url`, `system_info` | 브라우저 열기, PC 상태 |
| `mcp_<서버>__<도구>` | 설정한 MCP 서버의 모든 도구 |

모든 경로는 작업 폴더 안으로 제한돼요(심볼릭 링크 포함). 명령 실행 정책은 `ask`(기본) · `auto` · `deny`.

워치에서 바로 누르는 제어: 시스템, Git 상태, 화면 잠금, PC 알림, 링크 열기, 파일 목록.

## MCP 연결

설정 화면의 MCP 칸이나 `config.json`의 `mcpServers`에 넣어요. 로컬 명령(stdio)과 원격 URL(streamable HTTP) 모두 돼요.

```json
{
  "github": { "command": "npx", "args": ["-y", "@modelcontextprotocol/server-github"], "env": { "GITHUB_PERSONAL_ACCESS_TOKEN": "..." } },
  "files":  { "command": "npx", "args": ["-y", "@modelcontextprotocol/server-filesystem", "C:/dev"] },
  "remote": { "url": "https://example.com/mcp", "headers": { "Authorization": "Bearer ..." } }
}
```

## 화면 (봇 워크스페이스)

폰 앱과 같은 화면이에요. 채널 `✦ 자비스`(워치 마스터 에이전트에게 말하기), `# 작업 보드`(모든 노드 작업), 노드마다 봇 채널(그 노드에 바로 작업 보내기)이 있고, 작업은 진행 단계가 실시간으로 펼쳐지는 카드로 보여요. 🎙 버튼은 Chrome/Edge 음성 인식을 써요.

## 빌드

```
cd s-pc
go test ./...
GOOS=windows GOARCH=amd64 go build -trimpath -ldflags "-s -w" -o s-node.exe .
```

외부 의존성 없이 Go 표준 라이브러리만 써요. UI는 `web/hub/`에 있고 실행 파일에 포함돼요(폰·워치 APK도 같은 폴더를 씁니다).

## 보안 메모

- 승인과 차단은 워치에서만 해요. 폰은 연결 코드를 아는 PC만 중계하고, PC는 자기 ID로만 말할 수 있어요.
- PC 화면 서버는 127.0.0.1에만 열리고, 쓰기 요청은 페이지 토큰이 있어야 해요.
- 워치 AI 키 공유는 노드별로 켜는 선택 사항이에요. 끄면 해당 노드는 자기 설정을 써요.
