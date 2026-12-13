package main

import (
	"bufio"
	"context"
	"crypto/rand"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"log"
	"net"
	"os"
	"path/filepath"
	"runtime"
	"strings"
	"sync"
	"time"
)

const (
	pHello    = "/s/hub/hello"
	pWelcome  = "/s/hub/welcome"
	pTask     = "/s/hub/task"
	pCall     = "/s/hub/call"
	pStop     = "/s/hub/stop"
	pResult   = "/s/hub/result"
	pProgress = "/s/hub/progress"
	pStatus   = "/s/hub/status"
	pSay      = "/s/hub/say"
	pFeed     = "/s/hub/feed"
	pSeed     = "/s/hub/seed"        // node → watch: call an embedded Seed tool on the master
	pSeedRes  = "/s/hub/seed_result" // watch → node
)

type M = map[string]any

type Config struct {
	ID         string               `json:"id"`
	Name       string               `json:"name"`
	Phone      string               `json:"phone"`
	Code       string               `json:"code"`
	Workspace  string               `json:"workspace"`
	Shell      string               `json:"shell"` // ask | auto | deny
	MCPServers map[string]MCPConfig `json:"mcpServers"`
	LLM        LLMConfig            `json:"llm"`
}

type LLMConfig struct {
	Base  string `json:"base"`
	Model string `json:"model"`
	Key   string `json:"key"`
}

func (l LLMConfig) ready() bool { return l.Base != "" && l.Model != "" }

type Approval struct {
	ID     string `json:"id"`
	Title  string `json:"title"`
	Detail string `json:"detail"`
	ch     chan bool
}

// Node is the PC worker node: config, link to the phone gateway, master state from the watch, the bot feed, and the running task.
type Node struct {
	mu        sync.Mutex
	cfgPath   string
	cfg       Config
	status    string // offline | pending | approved | blocked
	linkErr   string
	shared    *LLMConfig
	master    json.RawMessage
	msgs      []M
	approvals []*Approval
	conn      net.Conn
	seal      *sealer
	wmu       sync.Mutex
	mcp       *MCPHub
	task      *runningTask
	subs      map[chan []byte]bool
	kick      chan bool
	seedTools []M // seed_* tools offered by the watch master (memory, skills, charts…)
	seedWaits map[string]chan M
}

func newID() string { b := make([]byte, 3); rand.Read(b); return hex.EncodeToString(b) }

func configDir() string {
	h, _ := os.UserHomeDir()
	return filepath.Join(h, ".s-node")
}

func loadNode(path string) *Node {
	n := &Node{cfgPath: path, status: "offline", subs: map[chan []byte]bool{}, kick: make(chan bool, 1), master: json.RawMessage(`{}`)}
	if b, err := os.ReadFile(path); err == nil {
		json.Unmarshal(b, &n.cfg)
	}
	if n.cfg.ID == "" {
		n.cfg.ID = "pc-" + newID()
	}
	if n.cfg.Name == "" {
		h, _ := os.Hostname()
		if h == "" {
			h = "PC"
		}
		n.cfg.Name = h
	}
	if n.cfg.Workspace == "" {
		home, _ := os.UserHomeDir()
		n.cfg.Workspace = filepath.Join(home, "s-workspace")
	}
	if n.cfg.Shell == "" {
		n.cfg.Shell = "ask"
	}
	if n.cfg.MCPServers == nil {
		n.cfg.MCPServers = map[string]MCPConfig{}
	}
	os.MkdirAll(n.cfg.Workspace, 0o755)
	n.saveConfig()
	n.mcp = newMCPHub()
	return n
}

func (n *Node) saveConfig() {
	os.MkdirAll(filepath.Dir(n.cfgPath), 0o700)
	b, _ := json.MarshalIndent(n.cfg, "", "  ")
	os.WriteFile(n.cfgPath, b, 0o600)
}

func (n *Node) llm() (LLMConfig, bool) {
	n.mu.Lock()
	defer n.mu.Unlock()
	if n.shared != nil && n.shared.ready() {
		return *n.shared, true
	}
	return n.cfg.LLM, n.cfg.LLM.ready()
}

// ---------- state for the UI ----------

func (n *Node) state() []byte {
	n.mu.Lock()
	llm := "none"
	if n.shared != nil && n.shared.ready() {
		llm = "shared"
	} else if n.cfg.LLM.ready() {
		llm = "local"
	}
	appr := []M{}
	for _, a := range n.approvals {
		appr = append(appr, M{"id": a.ID, "title": a.Title, "detail": a.Detail})
	}
	msgs := append([]M(nil), n.msgs...)
	self := M{"id": n.cfg.ID, "name": n.cfg.Name, "kind": "pc", "status": n.status, "llm": llm, "busy": n.task != nil,
		"base": n.cfg.LLM.Base, "model": n.cfg.LLM.Model, "workspace": n.cfg.Workspace, "linkError": n.linkErr}
	master := n.master
	n.mu.Unlock()
	b, _ := json.Marshal(M{"self": self, "master": master, "msgs": msgs, "approvals": appr, "mcp": n.mcp.status()})
	return b
}

func (n *Node) changed() {
	b := n.state()
	n.mu.Lock()
	for c := range n.subs {
		select {
		case c <- b:
		default:
		}
	}
	n.mu.Unlock()
}

func (n *Node) addMsgs(list []M) {
	n.mu.Lock()
	seen := map[string]bool{}
	for _, m := range n.msgs {
		seen[fmt.Sprint(m["id"])] = true
	}
	for _, m := range list {
		if id := fmt.Sprint(m["id"]); !seen[id] {
			seen[id] = true
			n.msgs = append(n.msgs, m)
		}
	}
	if len(n.msgs) > 300 {
		n.msgs = n.msgs[len(n.msgs)-300:]
	}
	n.mu.Unlock()
}

func (n *Node) local(ch, role, who, text string) {
	n.addMsgs([]M{{"id": "l" + newID() + fmt.Sprint(time.Now().UnixNano()), "ch": ch, "role": role, "who": who, "text": text, "ts": time.Now().UnixMilli()}})
	n.changed()
}

// ---------- link to the phone gateway ----------

func (n *Node) helloInfo() M {
	return M{"id": n.cfg.ID, "name": n.cfg.Name, "kind": "pc", "agent": true, "workspace": n.cfg.Workspace, "tools": directToolsForWatch(), "mcp": n.mcp.names(), "os": runtime.GOOS}
}

func (n *Node) send(path string, body M) error {
	n.wmu.Lock()
	defer n.wmu.Unlock()
	if n.conn == nil || n.seal == nil {
		return errors.New(T("link_none"))
	}
	if _, ok := body["from"]; !ok && path != pHello {
		body["from"] = n.cfg.ID
	}
	frame, _ := json.Marshal(M{"path": path, "body": body})
	n.conn.SetWriteDeadline(time.Now().Add(15 * time.Second))
	_, err := n.conn.Write([]byte(n.seal.seal(frame) + "\n"))
	return err
}

func (n *Node) reconnect() {
	select {
	case n.kick <- true:
	default:
	}
}

func (n *Node) linkLoop() {
	for {
		n.mu.Lock()
		addr, code := n.cfg.Phone, n.cfg.Code
		n.mu.Unlock()
		if addr == "" || code == "" {
			n.setLink("offline", T("link_need_cfg"))
			<-n.kick
			continue
		}
		if !strings.Contains(addr, ":") {
			addr += ":47800"
		}
		err := n.runLink(addr, code)
		n.setLink("offline", errText(err))
		select {
		case <-n.kick:
		case <-time.After(5 * time.Second):
		}
	}
}

func errText(err error) string {
	if err == nil {
		return T("link_closed")
	}
	return err.Error()
}

func (n *Node) setLink(status, e string) {
	n.mu.Lock()
	n.status, n.linkErr = status, e
	n.mu.Unlock()
	n.changed()
}

func (n *Node) runLink(addr, code string) error {
	s, err := newSealer(code)
	if err != nil {
		return err
	}
	c, err := net.DialTimeout("tcp", addr, 8*time.Second)
	if err != nil {
		return fmt.Errorf(T("link_dial"), addr)
	}
	n.wmu.Lock()
	n.conn, n.seal = c, s
	n.wmu.Unlock()
	defer func() { n.wmu.Lock(); n.conn = nil; n.wmu.Unlock(); c.Close() }()
	if err := n.send(pHello, M{"node": n.helloInfo()}); err != nil {
		return err
	}
	n.setLink("pending", "")
	done := make(chan bool)
	defer close(done)
	go func() {
		t := time.NewTicker(25 * time.Second)
		defer t.Stop()
		for {
			select {
			case <-done:
				return
			case <-t.C:
				n.send("ping", M{})
			}
		}
	}()
	r := bufio.NewReaderSize(c, 1<<20)
	gotFrame := false
	for {
		c.SetReadDeadline(time.Now().Add(70 * time.Second))
		line, err := r.ReadString('\n')
		if err != nil {
			if !gotFrame {
				return errors.New(T("link_dropped"))
			}
			return err
		}
		plain, err := s.open(line)
		if err != nil {
			return errors.New(T("link_bad_code"))
		}
		gotFrame = true
		var f struct {
			Path string          `json:"path"`
			Body json.RawMessage `json:"body"`
		}
		if json.Unmarshal(plain, &f) != nil {
			continue
		}
		n.onFrame(f.Path, f.Body)
	}
}

func (n *Node) onFrame(path string, raw json.RawMessage) {
	var body M
	json.Unmarshal(raw, &body)
	switch path {
	case "gateway", "pong":
		if w, _ := body["watch"].(string); w == "offline" {
			n.mu.Lock()
			n.linkErr = T("link_no_watch")
			n.mu.Unlock()
			n.changed()
		}
	case pWelcome:
		st, _ := body["status"].(string)
		n.mu.Lock()
		n.status = st
		n.linkErr = ""
		n.shared = nil
		if l, ok := body["llm"].(map[string]any); ok && st == "approved" {
			n.shared = &LLMConfig{Base: str(l["base"]), Model: str(l["model"]), Key: str(l["key"])}
		}
		if s, ok := body["state"]; ok {
			n.master, _ = json.Marshal(s)
		}
		n.seedTools = nil
		if list, ok := body["seedTools"].([]any); ok && st == "approved" {
			for _, t := range list {
				if m, ok := t.(map[string]any); ok {
					n.seedTools = append(n.seedTools, m)
				}
			}
		}
		n.mu.Unlock()
		n.addMsgs(toMsgs(body["msgs"]))
		if st == "blocked" {
			n.stopTask()
		}
		n.changed()
	case pFeed:
		n.mu.Lock()
		if s, ok := body["state"]; ok {
			n.master, _ = json.Marshal(s)
		}
		n.mu.Unlock()
		n.addMsgs(toMsgs(body["msgs"]))
		n.changed()
	case pCall:
		go func() {
			id := str(body["id"])
			args, _ := body["args"].(map[string]any)
			res, err := n.runDirect(str(body["tool"]), args)
			if err != nil {
				res = M{"error": err.Error()}
			}
			res["id"] = id
			n.send(pResult, res)
		}()
	case pTask:
		t, _ := body["task"].(map[string]any)
		go n.runTask(str(t["id"]), str(t["text"]), str(t["from"]))
	case pStop:
		n.stopTask()
	case pSeedRes:
		n.mu.Lock()
		ch := n.seedWaits[str(body["id"])]
		n.mu.Unlock()
		if ch != nil {
			select {
			case ch <- body:
			default:
			}
		}
	}
}

// seedCall runs a seed_* tool on the watch master and waits for the answer.
func (n *Node) seedCall(ctx context.Context, name string, args map[string]any) (M, error) {
	n.mu.Lock()
	ok := n.status == "approved"
	if n.seedWaits == nil {
		n.seedWaits = map[string]chan M{}
	}
	id := "s" + newID() + newID()
	ch := make(chan M, 1)
	n.seedWaits[id] = ch
	n.mu.Unlock()
	defer func() { n.mu.Lock(); delete(n.seedWaits, id); n.mu.Unlock() }()
	if !ok {
		return nil, fmt.Errorf("%s", T("seed_needs_watch"))
	}
	if args == nil {
		args = map[string]any{}
	}
	if err := n.send(pSeed, M{"id": id, "tool": name, "args": args}); err != nil {
		return nil, err
	}
	select {
	case r := <-ch:
		if e := str(r["error"]); e != "" {
			return M{"error": e}, nil
		}
		if res, ok := r["result"].(map[string]any); ok {
			return res, nil
		}
		return M{}, nil
	case <-time.After(60 * time.Second):
		return nil, fmt.Errorf("%s", T("seed_timeout"))
	case <-ctx.Done():
		return nil, ctx.Err()
	}
}

func toMsgs(v any) []M {
	arr, _ := v.([]any)
	out := []M{}
	for _, x := range arr {
		if m, ok := x.(map[string]any); ok {
			out = append(out, m)
		}
	}
	return out
}

func str(v any) string {
	if s, ok := v.(string); ok {
		return s
	}
	if v == nil {
		return ""
	}
	return fmt.Sprint(v)
}

// say: the person typed in the PC UI.
func (n *Node) say(ch, text string) {
	text = strings.TrimSpace(text)
	if text == "" {
		return
	}
	n.mu.Lock()
	st := n.status
	n.mu.Unlock()
	if st == "approved" {
		if err := n.send(pSay, M{"ch": ch, "text": text}); err == nil {
			return
		}
	}
	n.local(ch, "user", n.cfg.Name, text)
	if ch == "node:"+n.cfg.ID {
		go n.runTask("", text, n.cfg.Name)
		return
	}
	n.local(ch, "system", "S", T("no_master"))
}

func (n *Node) progress(task, kind, text, title string) {
	if len(text) > 3000 {
		text = text[:3000] + "…"
	}
	err := n.send(pProgress, M{"task": task, "kind": kind, "text": text, "title": title})
	n.mu.Lock()
	st := n.status
	n.mu.Unlock()
	if err != nil || st != "approved" {
		if kind == "done" || kind == "error" || kind == "stopped" || kind == "tool" {
			role := "node"
			if kind == "tool" {
				role = "system"
				text = "⚙ " + text
			}
			n.local("node:"+n.cfg.ID, role, n.cfg.Name, text)
		}
	}
	if kind == "ask" || kind == "start" || kind == "done" || kind == "error" || kind == "stopped" {
		n.changed()
	}
}

// approve asks the person at this PC; the watch cannot approve shell commands on the PC's behalf.
func (n *Node) approve(title, detail string) bool {
	a := &Approval{ID: newID(), Title: title, Detail: detail, ch: make(chan bool, 1)}
	n.mu.Lock()
	n.approvals = append(n.approvals, a)
	n.mu.Unlock()
	n.changed()
	defer func() {
		n.mu.Lock()
		for i, x := range n.approvals {
			if x == a {
				n.approvals = append(n.approvals[:i], n.approvals[i+1:]...)
				break
			}
		}
		n.mu.Unlock()
		n.changed()
	}()
	var stop <-chan struct{}
	n.mu.Lock()
	if n.task != nil {
		stop = n.task.ctx.Done()
	}
	n.mu.Unlock()
	select {
	case ok := <-a.ch:
		return ok
	case <-stop:
		return false
	case <-time.After(5 * time.Minute):
		return false
	}
}

func (n *Node) decide(id string, yes bool) {
	n.mu.Lock()
	defer n.mu.Unlock()
	for _, a := range n.approvals {
		if a.ID == id {
			select {
			case a.ch <- yes:
			default:
			}
		}
	}
}

func init() { log.SetFlags(log.Ltime) }
