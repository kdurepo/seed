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
		return "", errors.New(T("base_format"))
	}
	host := u.Hostname()
	if u.Scheme != "https" && !(u.Scheme == "http" && (host == "localhost" || host == "127.0.0.1")) {
		return "", errors.New(T("base_https"))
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
		return nil, fmt.Errorf(T("ai_http"), resp.StatusCode)
	}
	var out struct {
		Choices []struct {
			Message M `json:"message"`
		} `json:"choices"`
	}
	if err := json.Unmarshal(data, &out); err != nil || len(out.Choices) == 0 {
		return nil, errors.New(T("ai_format"))
	}
	return out.Choices[0].Message, nil
}

func (n *Node) runTask(id, text, from string) {
	if id == "" {
		id = "p" + newID()
	}
	n.mu.Lock()
	if n.task != nil {
		n.mu.Unlock()
		n.progress(id, "error", T("busy_other"), text)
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
		n.progress(id, "error", T("no_ai"), text)
		return
	}
	n.progress(id, "start", text, text)
	answer, err := n.agentLoop(ctx, l, text, func(kind, t string) { n.progress(id, kind, t, text) })
	switch {
	case ctx.Err() == context.Canceled:
		n.progress(id, "stopped", T("stopped"), text)
	case err != nil:
		n.progress(id, "error", err.Error(), text)
	default:
		if strings.TrimSpace(answer) == "" {
			answer = T("done_default")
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
		{"role": "system", "content": fmt.Sprintf(T("pc_system"), n.cfg.Workspace, osName())},
		{"role": "user", "content": task},
	}
	specs := append(codingTools(), n.mcp.specs()...)
	n.mu.Lock()
	specs = append(specs, n.seedTools...)
	n.mu.Unlock()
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
	return T("round_limit"), nil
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
