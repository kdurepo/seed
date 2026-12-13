package main

import (
	"bufio"
	"encoding/json"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"sync/atomic"
	"testing"
	"time"
)

// Frame sealed by the Java phone side (app.s.hub.Gateway) with code TEST-CODE-0001.
const javaFrame = "MJV65+5tJeJVismfCDsn4k4ewBJr3wcVnk4Vb7MGQGerh5GApOkjAVixDsTQj0iwEmzmW+FNsgupdz7n19eeaZ4kpzDcfMz1AIFL5q4cmOgZvA=="

func TestOpensJavaFrame(t *testing.T) {
	s, err := newSealer("test code 0001")
	if err != nil {
		t.Fatal(err)
	}
	plain, err := s.open(javaFrame)
	if err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(string(plain), `"approved"`) {
		t.Fatalf("unexpected %s", plain)
	}
	wrong, _ := newSealer("TEST-CODE-0002")
	if _, err := wrong.open(javaFrame); err == nil {
		t.Fatal("wrong code must fail")
	}
}

func TestResolveStaysInWorkspace(t *testing.T) {
	ws := t.TempDir()
	n := &Node{cfg: Config{Workspace: ws}}
	if _, err := n.resolve("../outside.txt"); err == nil {
		t.Fatal("escaped workspace")
	}
	if _, err := n.resolve("/etc/passwd"); err == nil {
		t.Fatal("absolute path outside workspace allowed")
	}
	os.Symlink(os.TempDir(), filepath.Join(ws, "link"))
	if _, err := n.resolve("link/x"); err == nil {
		t.Fatal("symlink escape allowed")
	}
	if p, err := n.resolve("src/a.go"); err != nil || !strings.HasSuffix(p, filepath.Join("src", "a.go")) {
		t.Fatal(p, err)
	}
}

// End to end: fake phone gateway + fake OpenAI-compatible server. The watch approves, shares the AI
// config and sends a coding task; the PC agent writes a file, runs a command and reports done.
func TestTaskOverGateway(t *testing.T) {
	var round int32
	llm := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		body, _ := io.ReadAll(r.Body)
		if !strings.Contains(string(body), "write_file") {
			t.Errorf("tools missing from request")
		}
		call := func(name, args string) string {
			return `{"choices":[{"message":{"role":"assistant","content":"","tool_calls":[{"id":"c","type":"function","function":{"name":"` + name + `","arguments":` + jsonString(args) + `}}]}}]}`
		}
		switch atomic.AddInt32(&round, 1) {
		case 1:
			io.WriteString(w, call("write_file", `{"path":"notes/hello.txt","content":"안녕 자비스"}`))
		case 2:
			io.WriteString(w, call("run_shell", `{"command":"cat notes/hello.txt"}`))
		default:
			if !strings.Contains(string(body), "안녕 자비스") {
				t.Errorf("shell output not fed back: %s", body)
			}
			io.WriteString(w, `{"choices":[{"message":{"role":"assistant","content":"hello.txt를 만들고 내용을 확인했어요."}}]}`)
		}
	}))
	defer llm.Close()

	ln, _ := net.Listen("tcp", "127.0.0.1:0")
	defer ln.Close()
	code := "ABCD-EFGH-JKMN"
	dir := t.TempDir()
	n := loadNode(filepath.Join(dir, "config.json"))
	n.cfg.Phone, n.cfg.Code, n.cfg.Workspace, n.cfg.Shell = ln.Addr().String(), code, filepath.Join(dir, "ws"), "auto"
	os.MkdirAll(n.cfg.Workspace, 0o755)
	go n.linkLoop()

	c, err := ln.Accept()
	if err != nil {
		t.Fatal(err)
	}
	defer c.Close()
	s, _ := newSealer(code)
	r := bufio.NewReader(c)
	read := func() (string, M) {
		c.SetReadDeadline(time.Now().Add(10 * time.Second))
		line, err := r.ReadString('\n')
		if err != nil {
			t.Fatal(err)
		}
		p, err := s.open(line)
		if err != nil {
			t.Fatal(err)
		}
		var f struct {
			Path string `json:"path"`
			Body M      `json:"body"`
		}
		json.Unmarshal(p, &f)
		return f.Path, f.Body
	}
	write := func(path string, body M) {
		b, _ := json.Marshal(M{"path": path, "body": body})
		c.Write([]byte(s.seal(b) + "\n"))
	}
	path, hello := read()
	if path != pHello || hello["node"].(map[string]any)["kind"] != "pc" {
		t.Fatalf("expected hello, got %s %v", path, hello)
	}
	write(pWelcome, M{"to": n.cfg.ID, "status": "approved", "llm": M{"base": llm.URL + "/v1", "model": "m", "key": "k"}})
	write(pTask, M{"to": n.cfg.ID, "task": M{"id": "t1", "text": "notes/hello.txt 만들어줘", "from": "워치"}})
	var kinds []string
	for {
		path, body := read()
		if path != pProgress {
			continue
		}
		kinds = append(kinds, str(body["kind"]))
		if body["kind"] == "done" || body["kind"] == "error" {
			if body["kind"] != "done" {
				t.Fatalf("task failed: %v", body)
			}
			break
		}
	}
	b, err := os.ReadFile(filepath.Join(n.cfg.Workspace, "notes", "hello.txt"))
	if err != nil || string(b) != "안녕 자비스" {
		t.Fatal("file not written", err)
	}
	if strings.Join(kinds, ",") != "start,tool,tool,done" {
		t.Fatalf("progress kinds %v", kinds)
	}
}

func TestGoFrameForJava(t *testing.T) {
	s, _ := newSealer("TEST-CODE-0001")
	f := s.seal([]byte("from-go"))
	if p, err := s.open(f); err != nil || string(p) != "from-go" {
		t.Fatal(err)
	}
	if os.Getenv("PRINT_VECTOR") != "" {
		t.Log(f)
	}
}
