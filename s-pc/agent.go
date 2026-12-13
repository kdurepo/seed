package main

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"strings"
	"time"
)

type runningTask struct {
	id     string
	ctx    context.Context
	cancel context.CancelFunc
}

func validateBase(base string) (string, error) {
	b := strings.TrimRight(strings.TrimSpace(base), "/")
	u, err := url.Parse(b)
	if err != nil || u.Host == "" || u.User != nil || u.RawQuery != "" || !strings.HasSuffix(b, "/v1") {
		return "", errors.New("서버 주소는 https://…/v1 형식이어야 해요")
	}
	host := u.Hostname()
	if u.Scheme != "https" && !(u.Scheme == "http" && (host == "localhost" || host == "127.0.0.1")) {
		return "", errors.New("https 주소만 쓸 수 있어요 (로컬 모델은 http://localhost 허용)")
	}
	return b, nil
}

var httpClient = &http.Client{Timeout: 180 * time.Second, CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse }}

// chat calls an OpenAI-compatible /v1/chat/completions endpoint and returns choices[0].message.
func chat(ctx context.Context, l LLMConfig, messages []M, tools []M) (M, error) {
	base, err := validateBase(l.Base)
	if err != nil {
		return nil, err
	}
	body := M{"model": l.Model, "messages": messages, "stream": false}
	if len(tools) > 0 {
		body["tools"] = tools
	}
	b, _ := json.Marshal(body)
	req, _ := http.NewRequestWithContext(ctx, "POST", base+"/chat/completions", bytes.NewReader(b))
	req.Header.Set("Content-Type", "application/json")
	if l.Key != "" {
		req.Header.Set("Authorization", "Bearer "+l.Key)
	}
	resp, err := httpClient.Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	data, _ := io.ReadAll(io.LimitReader(resp.Body, 8<<20))
	if (resp.StatusCode == 400 || resp.StatusCode == 422) && len(tools) > 0 {
		return chat(ctx, l, messages, nil)
	}
	if resp.StatusCode/100 != 2 {
		return nil, fmt.Errorf("AI 서버 HTTP %d", resp.StatusCode)
	}
	var out struct {
		Choices []struct {
			Message M `json:"message"`
		} `json:"choices"`
	}
	if err := json.Unmarshal(data, &out); err != nil || len(out.Choices) == 0 {
		return nil, errors.New("AI 응답 형식 오류")
	}
	return out.Choices[0].Message, nil
}

const pcSystem = `너는 사용자 PC에서 일하는 코딩 에이전트 노드다. 마스터인 워치(자비스)나 사용자가 보낸 작업을 작업 폴더 안에서 끝까지 해낸다.
- 먼저 list_dir, search, read_file로 상황을 파악하고, edit_file(정확한 문자열 치환)이나 write_file로 고친 뒤, run_shell로 빌드·테스트를 돌려 확인한다.
- 모든 경로는 작업 폴더 기준 상대 경로다. 작업 폴더 밖은 건드리지 않는다.
- MCP 도구(mcp_로 시작)는 외부 서비스 연결이다. 필요할 때만 쓴다.
- 도구 결과로 확인된 것만 했다고 말한다. 실패하면 이유를 말한다.
- 마지막 답은 워치에서 읽기 좋게 한국어 2~4문장으로 무엇을 했고 결과가 어떤지만 말한다.
작업 폴더: %s
운영체제: %s`

func (n *Node) runTask(id, text, from string) {
	if id == "" {
		id = "p" + newID()
	}
	n.mu.Lock()
	if n.task != nil {
		n.mu.Unlock()
		n.progress(id, "error", "다른 작업을 하는 중이에요. 끝나거나 중지한 뒤 다시 보내 주세요.", text)
		return
	}
	ctx, cancel := context.WithTimeout(context.Background(), 30*time.Minute)
	n.task = &runningTask{id: id, ctx: ctx, cancel: cancel}
	n.mu.Unlock()
	defer func() {
		cancel()
		n.mu.Lock()
		n.task = nil
		n.mu.Unlock()
		n.changed()
		n.send(pStatus, M{"busy": false})
	}()
	l, ok := n.llm()
	if !ok {
		n.progress(id, "error", "이 PC에 AI 설정이 없어요. 워치 기기 관리에서 'AI 설정 공유'를 켜거나 PC 앱 설정에서 넣어 주세요.", text)
		return
	}
	n.progress(id, "start", text, text)
	answer, err := n.agentLoop(ctx, l, text, func(kind, t string) { n.progress(id, kind, t, text) })
	switch {
	case ctx.Err() == context.Canceled:
		n.progress(id, "stopped", "작업을 중지했어요.", text)
	case err != nil:
		n.progress(id, "error", err.Error(), text)
	default:
		if strings.TrimSpace(answer) == "" {
			answer = "작업을 마쳤어요."
		}
		n.progress(id, "done", answer, text)
	}
}

func (n *Node) stopTask() {
	n.mu.Lock()
	t := n.task
	n.mu.Unlock()
	if t != nil {
		t.cancel()
	}
}

func (n *Node) agentLoop(ctx context.Context, l LLMConfig, task string, step func(kind, text string)) (string, error) {
	messages := []M{
		{"role": "system", "content": fmt.Sprintf(pcSystem, n.cfg.Workspace, osName())},
		{"role": "user", "content": task},
	}
	specs := append(codingTools(), n.mcp.specs()...)
	if len(specs) > 120 {
		specs = specs[:120]
	}
	const maxRounds = 40
	for round := 0; round < maxRounds; round++ {
		if ctx.Err() != nil {
			return "", ctx.Err()
		}
		var tools []M
		if round < maxRounds-1 {
			tools = specs
		}
		reply, err := chat(ctx, l, messages, tools)
		if err != nil {
			if ctx.Err() != nil {
				return "", ctx.Err()
			}
			return "", err
		}
		content := str(reply["content"])
		calls, _ := reply["tool_calls"].([]any)
		if len(calls) == 0 {
			return content, nil
		}
		if strings.TrimSpace(content) != "" {
			step("step", strings.TrimSpace(content))
		}
		messages = append(messages, reply)
		for i, c := range calls {
			call, _ := c.(map[string]any)
			fn, _ := call["function"].(map[string]any)
			name := str(fn["name"])
			args := map[string]any{}
			json.Unmarshal([]byte(str(fn["arguments"])), &args)
			step("tool", name+"  "+summarizeArgs(args))
			res, err := n.runAgentTool(ctx, name, args)
			if err != nil {
				res = M{"error": err.Error()}
			}
			rb, _ := json.Marshal(res)
			s := string(rb)
			if len(s) > 16000 {
				s = s[:16000] + "…(truncated)"
			}
			id := str(call["id"])
			if id == "" {
				id = fmt.Sprintf("%s%d", name, i)
			}
			messages = append(messages, M{"role": "tool", "tool_call_id": id, "content": s})
		}
	}
	return "작업 단계 한도(40)에 도달했어요. 이어서 하려면 다시 보내 주세요.", nil
}

func summarizeArgs(a map[string]any) string {
	if p := str(a["path"]); p != "" {
		return p
	}
	if c := str(a["command"]); c != "" {
		return c
	}
	b, _ := json.Marshal(a)
	s := string(b)
	if len(s) > 140 {
		s = s[:140] + "…"
	}
	return s
}
