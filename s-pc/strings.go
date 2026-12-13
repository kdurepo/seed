package main

import "os"

// Every word the PC node shows or reports. Add a language by adding a table with the same keys and picking it in T.
var stringsKo = map[string]string{
	"port_busy":        "포트 %d를 열 수 없어요 (이미 실행 중일 수 있어요): %v",
	"log_start":        "S 노드 %q (%s) · 작업 폴더 %s",
	"log_ui":           "화면: %s · 설정 파일: %s",
	"bad_format":       "형식 오류",
	"mcp_no_tool":      "MCP 도구가 없어요: %s",
	"mcp_need_cmd":     "command 또는 url이 필요해요",
	"mcp_no_reply":     "MCP 응답 없음",
	"mcp_exited":       "MCP 서버가 종료됐어요",
	"mcp_timeout":      "MCP 시간 초과",
	"mcp_error":        "MCP 오류 %d: %s",
	"code_short":       "연결 코드가 너무 짧아요",
	"link_none":        "폰에 연결되어 있지 않아요",
	"link_need_cfg":    "설정에서 폰 주소와 연결 코드를 넣어 주세요",
	"link_closed":      "연결이 끊겼어요",
	"link_dial":        "폰(%s)에 연결할 수 없어요. 폰 앱의 PC 연결이 켜져 있고 같은 Wi-Fi인지 확인해 주세요",
	"link_dropped":     "폰이 연결을 끊었어요. 연결 코드가 맞는지 확인해 주세요",
	"link_bad_code":    "암호 해독 실패: 연결 코드가 달라요",
	"link_no_watch":    "폰이 워치를 찾지 못했어요",
	"seed_needs_watch": "기억·스킬 도구는 워치에 연결되고 승인된 뒤에 쓸 수 있어요",
	"seed_timeout":     "워치가 60초 안에 답하지 않았어요",
	"no_master":        "워치(마스터)에 연결되지 않았어요. 이 PC 채널에서는 혼자서도 작업할 수 있어요.",
	"tl_system_info":   "시스템",
	"td_system_info":   "PC 상태",
	"tl_git_status":    "Git 상태",
	"td_git_status":    "작업 폴더의 git 상태",
	"tl_lock_screen":   "화면 잠금",
	"td_lock_screen":   "PC 화면 잠그기",
	"tl_notify":        "PC 알림",
	"td_notify":        "PC 앱에 메시지 띄우기",
	"tl_open_url":      "링크 열기",
	"td_open_url":      "PC 브라우저로 링크 열기",
	"tl_list_dir":      "파일 목록",
	"td_list_dir":      "작업 폴더 파일 목록",
	"r_locked":         "PC 화면을 잠갔어요",
	"watch":            "워치",
	"r_notified":       "PC에 알림을 띄웠어요",
	"r_http_only":      "http(s) 링크만 열 수 있어요",
	"r_opened":         "링크를 열었어요",
	"r_too_big":        "파일이 너무 커요 (2MB 초과)",
	"r_old_empty":      "old가 비어 있어요",
	"r_old_count":      "old가 %d번 나와요. 정확히 한 번 나오는 부분을 주세요",
	"r_cmd_empty":      "command가 비어 있어요",
	"r_shell_denied":   "이 PC는 명령 실행을 막아 두었어요",
	"ask_waiting":      "PC에서 명령 실행 승인을 기다려요: ",
	"ask_title":        "작업이 명령 실행을 요청했어요",
	"r_not_allowed":    "사용자가 이 명령을 허용하지 않았어요",
	"r_unsupported":    "지원하지 않는 도구: %s",
	"r_outside":        "작업 폴더 밖의 경로는 쓸 수 없어요",
	"r_entries":        "%d개 항목",
	"r_timeout":        "시간 초과",
	"pc_system": `너는 사용자 PC에서 일하는 코딩 에이전트 노드다. 마스터인 워치(자비스)나 사용자가 보낸 작업을 작업 폴더 안에서 끝까지 해낸다.
- 먼저 list_dir, search, read_file로 상황을 파악하고, edit_file(정확한 문자열 치환)이나 write_file로 고친 뒤, run_shell로 빌드·테스트를 돌려 확인한다.
- 모든 경로는 작업 폴더 기준 상대 경로다. 작업 폴더 밖은 건드리지 않는다.
- MCP 도구(mcp_로 시작)는 외부 서비스 연결이다. 필요할 때만 쓴다.
- 도구 결과로 확인된 것만 했다고 말한다. 실패하면 이유를 말한다.
- 마지막 답은 워치에서 읽기 좋게 한국어 2~4문장으로 무엇을 했고 결과가 어떤지만 말한다.
작업 폴더: %s
운영체제: %s`,
	"base_format":  "서버 주소는 https://…/v1 형식이어야 해요",
	"base_https":   "https 주소만 쓸 수 있어요 (로컬 모델은 http://localhost 허용)",
	"ai_http":      "AI 서버 HTTP %d",
	"ai_format":    "AI 응답 형식 오류",
	"busy_other":   "다른 작업을 하는 중이에요. 끝나거나 중지한 뒤 다시 보내 주세요.",
	"no_ai":        "이 PC에 AI 설정이 없어요. 워치 기기 관리에서 'AI 설정 공유'를 켜거나 PC 앱 설정에서 넣어 주세요.",
	"stopped":      "작업을 중지했어요.",
	"done_default": "작업을 마쳤어요.",
	"round_limit":  "작업 단계 한도(40)에 도달했어요. 이어서 하려면 다시 보내 주세요.",
}

var tables = map[string]map[string]string{"ko": stringsKo}

// T returns the text for key in the language from S_LANG (default ko), falling back to Korean, then to the key.
func T(key string) string {
	if t, ok := tables[os.Getenv("S_LANG")]; ok {
		if s, ok := t[key]; ok {
			return s
		}
	}
	if s, ok := stringsKo[key]; ok {
		return s
	}
	return key
}
