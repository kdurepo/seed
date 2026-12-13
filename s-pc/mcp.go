package main

import (
	"bufio"
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"os"
	"os/exec"
	"regexp"
	"sort"
	"strings"
	"sync"
	"time"
)

// MCPConfig follows the common "mcpServers" layout: a local command (stdio) or a remote url (streamable HTTP).
type MCPConfig struct {
	Command  string            `json:"command,omitempty"`
	Args     []string          `json:"args,omitempty"`
	Env      map[string]string `json:"env,omitempty"`
	URL      string            `json:"url,omitempty"`
	Headers  map[string]string `json:"headers,omitempty"`
	Disabled bool              `json:"disabled,omitempty"`
}

type mcpTool struct {
	server, name, desc string
	schema             any
}

type mcpServer struct {
	name   string
	cfg    MCPConfig
	status string
	err    string
	tools  []mcpTool
	// stdio
	cmd  *exec.Cmd
	in   io.WriteCloser
	mu   sync.Mutex
	next int
	wait map[int]chan rpcResp
	// http
	session string
}

type rpcResp struct {
	Result json.RawMessage `json:"result"`
	Error  *struct {
		Code    int    `json:"code"`
		Message string `json:"message"`
	} `json:"error"`
	ID *int `json:"id"`
}

type MCPHub struct {
	mu      sync.Mutex
	servers map[string]*mcpServer
	byFn    map[string]mcpTool
}

func newMCPHub() *MCPHub {
	return &MCPHub{servers: map[string]*mcpServer{}, byFn: map[string]mcpTool{}}
}

var nonWord = regexp.MustCompile(`[^a-zA-Z0-9_-]+`)

func fnName(server, tool string) string {
	s := "mcp_" + strings.Trim(nonWord.ReplaceAllString(strings.ToLower(server), "_"), "_") + "__" + nonWord.ReplaceAllString(tool, "_")
	if len(s) > 64 {
		s = s[:64]
	}
	return s
}

// apply (re)starts servers to match the configuration.
func (h *MCPHub) apply(cfg map[string]MCPConfig, changed func()) {
	h.mu.Lock()
	old := h.servers
	h.servers = map[string]*mcpServer{}
	h.byFn = map[string]mcpTool{}
	h.mu.Unlock()
	for _, s := range old {
		s.close()
	}
	for name, c := range cfg {
		if c.Disabled {
			continue
		}
		s := &mcpServer{name: name, cfg: c, status: "starting", wait: map[int]chan rpcResp{}}
		h.mu.Lock()
		h.servers[name] = s
		h.mu.Unlock()
		go func() {
			err := s.start()
			h.mu.Lock()
			if err != nil {
				s.status, s.err = "error", err.Error()
			} else {
				s.status = "ready"
				for _, t := range s.tools {
					h.byFn[fnName(t.server, t.name)] = t
				}
			}
			h.mu.Unlock()
			changed()
		}()
	}
	changed()
}

func (h *MCPHub) names() []string {
	h.mu.Lock()
	defer h.mu.Unlock()
	out := []string{}
	for n, s := range h.servers {
		if s.status == "ready" {
			out = append(out, n)
		}
	}
	sort.Strings(out)
	return out
}

func (h *MCPHub) status() []M {
	h.mu.Lock()
	defer h.mu.Unlock()
	out := []M{}
	for n, s := range h.servers {
		out = append(out, M{"name": n, "status": s.status, "error": s.err, "tools": len(s.tools)})
	}
	sort.Slice(out, func(i, j int) bool { return str(out[i]["name"]) < str(out[j]["name"]) })
	return out
}

func (h *MCPHub) specs() []M {
	h.mu.Lock()
	defer h.mu.Unlock()
	var keys []string
	for k := range h.byFn {
		keys = append(keys, k)
	}
	sort.Strings(keys)
	out := []M{}
	for _, k := range keys {
		t := h.byFn[k]
		schema := t.schema
		if schema == nil {
			schema = M{"type": "object", "properties": M{}}
		}
		d := t.desc
		if len(d) > 900 {
			d = d[:900]
		}
		out = append(out, M{"type": "function", "function": M{"name": k, "description": "[MCP " + t.server + "] " + d, "parameters": schema}})
	}
	return out
}

func (h *MCPHub) call(ctx context.Context, fn string, args map[string]any) (M, error) {
	h.mu.Lock()
	t, ok := h.byFn[fn]
	s := h.servers[t.server]
	h.mu.Unlock()
	if !ok || s == nil {
		return nil, fmt.Errorf(T("mcp_no_tool"), fn)
	}
	if args == nil {
		args = map[string]any{}
	}
	raw, err := s.request(ctx, "tools/call", M{"name": t.name, "arguments": args})
	if err != nil {
		return nil, err
	}
	var res struct {
		Content []struct {
			Type string `json:"type"`
			Text string `json:"text"`
		} `json:"content"`
		IsError bool `json:"isError"`
	}
	json.Unmarshal(raw, &res)
	var sb strings.Builder
	for _, c := range res.Content {
		if c.Type == "text" {
			sb.WriteString(c.Text)
			sb.WriteString("\n")
		} else {
			sb.WriteString("[" + c.Type + "]\n")
		}
	}
	out := M{"text": tail(sb.String(), 14000)}
	if res.IsError {
		out["isError"] = true
	}
	return out, nil
}

func (s *mcpServer) start() error {
	ctx, cancel := context.WithTimeout(context.Background(), 40*time.Second)
	defer cancel()
	if s.cfg.URL == "" {
		if s.cfg.Command == "" {
			return errors.New(T("mcp_need_cmd"))
		}
		s.cmd = exec.Command(s.cfg.Command, s.cfg.Args...)
		s.cmd.Env = os.Environ()
		for k, v := range s.cfg.Env {
			s.cmd.Env = append(s.cmd.Env, k+"="+v)
		}
		in, err := s.cmd.StdinPipe()
		if err != nil {
			return err
		}
		out, err := s.cmd.StdoutPipe()
		if err != nil {
			return err
		}
		s.cmd.Stderr = io.Discard
		if err := s.cmd.Start(); err != nil {
			return err
		}
		s.in = in
		go s.readLoop(out)
	}
	if _, err := s.request(ctx, "initialize", M{"protocolVersion": "2025-06-18", "capabilities": M{}, "clientInfo": M{"name": "s-node", "version": "2.7"}}); err != nil {
		return err
	}
	s.notify("notifications/initialized")
	cursor := ""
	for page := 0; page < 10; page++ {
		params := M{}
		if cursor != "" {
			params["cursor"] = cursor
		}
		raw, err := s.request(ctx, "tools/list", params)
		if err != nil {
			return err
		}
		var lst struct {
			Tools []struct {
				Name        string `json:"name"`
				Description string `json:"description"`
				InputSchema any    `json:"inputSchema"`
			} `json:"tools"`
			NextCursor string `json:"nextCursor"`
		}
		json.Unmarshal(raw, &lst)
		for _, t := range lst.Tools {
			s.tools = append(s.tools, mcpTool{server: s.name, name: t.Name, desc: t.Description, schema: t.InputSchema})
		}
		if lst.NextCursor == "" {
			break
		}
		cursor = lst.NextCursor
	}
	return nil
}

func (s *mcpServer) readLoop(r io.Reader) {
	sc := bufio.NewScanner(r)
	sc.Buffer(make([]byte, 1<<20), 16<<20)
	for sc.Scan() {
		var resp rpcResp
		if json.Unmarshal(sc.Bytes(), &resp) != nil || resp.ID == nil {
			continue
		}
		s.mu.Lock()
		ch := s.wait[*resp.ID]
		delete(s.wait, *resp.ID)
		s.mu.Unlock()
		if ch != nil {
			ch <- resp
		}
	}
	s.mu.Lock()
	for id, ch := range s.wait {
		close(ch)
		delete(s.wait, id)
	}
	s.mu.Unlock()
}

func (s *mcpServer) notify(method string) {
	b, _ := json.Marshal(M{"jsonrpc": "2.0", "method": method})
	if s.cfg.URL != "" {
		req, _ := http.NewRequest("POST", s.cfg.URL, bytes.NewReader(b))
		s.headers(req)
		if r, err := httpClient.Do(req); err == nil {
			r.Body.Close()
		}
		return
	}
	s.mu.Lock()
	s.in.Write(append(b, '\n'))
	s.mu.Unlock()
}

func (s *mcpServer) headers(req *http.Request) {
	req.Header.Set("Content-Type", "application/json")
	req.Header.Set("Accept", "application/json, text/event-stream")
	req.Header.Set("MCP-Protocol-Version", "2025-06-18")
	if s.session != "" {
		req.Header.Set("Mcp-Session-Id", s.session)
	}
	for k, v := range s.cfg.Headers {
		req.Header.Set(k, v)
	}
}

func (s *mcpServer) request(ctx context.Context, method string, params M) (json.RawMessage, error) {
	s.mu.Lock()
	s.next++
	id := s.next
	s.mu.Unlock()
	b, _ := json.Marshal(M{"jsonrpc": "2.0", "id": id, "method": method, "params": params})
	var resp rpcResp
	if s.cfg.URL != "" {
		req, _ := http.NewRequestWithContext(ctx, "POST", s.cfg.URL, bytes.NewReader(b))
		s.headers(req)
		r, err := httpClient.Do(req)
		if err != nil {
			return nil, err
		}
		defer r.Body.Close()
		if sid := r.Header.Get("Mcp-Session-Id"); sid != "" {
			s.session = sid
		}
		if r.StatusCode/100 != 2 {
			return nil, fmt.Errorf("MCP HTTP %d", r.StatusCode)
		}
		data, _ := io.ReadAll(io.LimitReader(r.Body, 16<<20))
		if strings.HasPrefix(r.Header.Get("Content-Type"), "text/event-stream") {
			found := false
			for _, line := range strings.Split(string(data), "\n") {
				if !strings.HasPrefix(line, "data:") {
					continue
				}
				var x rpcResp
				if json.Unmarshal([]byte(strings.TrimSpace(line[5:])), &x) == nil && x.ID != nil && *x.ID == id {
					resp, found = x, true
				}
			}
			if !found {
				return nil, errors.New(T("mcp_no_reply"))
			}
		} else if err := json.Unmarshal(data, &resp); err != nil {
			return nil, err
		}
	} else {
		ch := make(chan rpcResp, 1)
		s.mu.Lock()
		s.wait[id] = ch
		_, err := s.in.Write(append(b, '\n'))
		s.mu.Unlock()
		if err != nil {
			return nil, err
		}
		select {
		case r, ok := <-ch:
			if !ok {
				return nil, errors.New(T("mcp_exited"))
			}
			resp = r
		case <-ctx.Done():
			s.mu.Lock()
			delete(s.wait, id)
			s.mu.Unlock()
			return nil, ctx.Err()
		case <-time.After(120 * time.Second):
			return nil, errors.New(T("mcp_timeout"))
		}
	}
	if resp.Error != nil {
		return nil, fmt.Errorf(T("mcp_error"), resp.Error.Code, resp.Error.Message)
	}
	return resp.Result, nil
}

func (s *mcpServer) close() {
	if s.cmd != nil && s.cmd.Process != nil {
		if s.in != nil {
			s.in.Close()
		}
		s.cmd.Process.Kill()
		s.cmd.Wait()
	}
}
