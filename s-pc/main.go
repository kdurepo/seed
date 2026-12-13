// S node for PC: a coding-agent worker node managed by the S master watch.
//
// It connects to the phone gateway (same Wi-Fi), registers with the watch, runs tasks the watch
// sends inside a workspace folder (files, shell, MCP servers), and serves the bot workspace UI
// on http://127.0.0.1:7801.
package main

import (
	"crypto/rand"
	"embed"
	"encoding/hex"
	"encoding/json"
	"flag"
	"fmt"
	"io"
	"io/fs"
	"log"
	"net"
	"net/http"
	"path/filepath"
	"strings"
	"time"
)

//go:embed web/hub
var webFS embed.FS

func main() {
	port := flag.Int("port", 7801, "local UI port")
	cfgPath := flag.String("config", filepath.Join(configDir(), "config.json"), "config file")
	noBrowser := flag.Bool("no-browser", false, "do not open the browser")
	flag.Parse()

	n := loadNode(*cfgPath)
	n.mcp.apply(n.cfg.MCPServers, n.changed)
	go n.linkLoop()

	tb := make([]byte, 16)
	rand.Read(tb)
	token := hex.EncodeToString(tb)
	addr := fmt.Sprintf("127.0.0.1:%d", *port)
	srv := &http.Server{Addr: addr, Handler: n.routes(token, *port), ReadHeaderTimeout: 10 * time.Second}
	ln, err := net.Listen("tcp", addr)
	if err != nil {
		log.Fatalf(T("port_busy"), *port, err)
	}
	url := "http://" + addr + "/"
	log.Printf(T("log_start"), n.cfg.Name, n.cfg.ID, n.cfg.Workspace)
	log.Printf(T("log_ui"), url, *cfgPath)
	if !*noBrowser {
		go func() { time.Sleep(400 * time.Millisecond); openBrowser(url) }()
	}
	log.Fatal(srv.Serve(ln))
}

func (n *Node) routes(token string, port int) http.Handler {
	sub, _ := fs.Sub(webFS, "web")
	static := http.FileServer(http.FS(sub))
	okHost := map[string]bool{fmt.Sprintf("127.0.0.1:%d", port): true, fmt.Sprintf("localhost:%d", port): true}
	mux := http.NewServeMux()
	mux.HandleFunc("/", func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path != "/" {
			static.ServeHTTP(w, r)
			return
		}
		b, _ := webFS.ReadFile("web/hub/app.html")
		page := strings.Replace(string(b), "<head>", `<head><base href="/hub/">`, 1)
		page = strings.Replace(page, "<script>", "<script>window.TOKEN="+jsonString(token)+";</script><script>", 1)
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		w.Header().Set("Cache-Control", "no-store")
		io.WriteString(w, page)
	})
	mux.HandleFunc("/api/state", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		w.Write(n.state())
	})
	mux.HandleFunc("/api/events", func(w http.ResponseWriter, r *http.Request) {
		fl, ok := w.(http.Flusher)
		if !ok {
			http.Error(w, "stream unsupported", 500)
			return
		}
		w.Header().Set("Content-Type", "text/event-stream")
		w.Header().Set("Cache-Control", "no-store")
		ch := make(chan []byte, 8)
		n.mu.Lock()
		n.subs[ch] = true
		n.mu.Unlock()
		defer func() { n.mu.Lock(); delete(n.subs, ch); n.mu.Unlock() }()
		fmt.Fprintf(w, "data: %s\n\n", n.state())
		fl.Flush()
		ping := time.NewTicker(20 * time.Second)
		defer ping.Stop()
		for {
			select {
			case <-r.Context().Done():
				return
			case b := <-ch:
				fmt.Fprintf(w, "data: %s\n\n", b)
				fl.Flush()
			case <-ping.C:
				io.WriteString(w, ": ping\n\n")
				fl.Flush()
			}
		}
	})
	mux.HandleFunc("/api/config", func(w http.ResponseWriter, r *http.Request) {
		if r.Method == "GET" {
			n.mu.Lock()
			c := n.cfg
			n.mu.Unlock()
			json.NewEncoder(w).Encode(M{"name": c.Name, "phone": c.Phone, "code": c.Code, "workspace": c.Workspace, "shell": c.Shell, "mcpServers": c.MCPServers})
			return
		}
		var in struct {
			Name       *string               `json:"name"`
			Phone      *string               `json:"phone"`
			Code       *string               `json:"code"`
			Workspace  *string               `json:"workspace"`
			Shell      *string               `json:"shell"`
			MCPServers *map[string]MCPConfig `json:"mcpServers"`
		}
		if err := json.NewDecoder(io.LimitReader(r.Body, 1<<20)).Decode(&in); err != nil {
			io.WriteString(w, T("bad_format"))
			return
		}
		n.mu.Lock()
		relink, remcp := false, false
		if in.Name != nil && strings.TrimSpace(*in.Name) != "" {
			n.cfg.Name = strings.TrimSpace(*in.Name)
			relink = true
		}
		if in.Phone != nil && *in.Phone != n.cfg.Phone {
			n.cfg.Phone, relink = strings.TrimSpace(*in.Phone), true
		}
		if in.Code != nil && *in.Code != n.cfg.Code {
			n.cfg.Code, relink = strings.TrimSpace(*in.Code), true
		}
		if in.Workspace != nil && strings.TrimSpace(*in.Workspace) != "" {
			if abs, err := filepath.Abs(strings.TrimSpace(*in.Workspace)); err == nil && abs != n.cfg.Workspace {
				n.cfg.Workspace, relink = abs, true
			}
		}
		if in.Shell != nil && (*in.Shell == "ask" || *in.Shell == "auto" || *in.Shell == "deny") {
			n.cfg.Shell = *in.Shell
		}
		if in.MCPServers != nil {
			n.cfg.MCPServers, remcp = *in.MCPServers, true
		}
		n.saveConfig()
		cfg := n.cfg
		n.mu.Unlock()
		if remcp {
			n.mcp.apply(cfg.MCPServers, func() { n.changed(); n.resendHello() })
		}
		if relink {
			n.wmu.Lock()
			if n.conn != nil {
				n.conn.Close()
			}
			n.wmu.Unlock()
			n.reconnect()
		}
		n.changed()
	})
	post := func(path string, h func(body map[string]any) string) {
		mux.HandleFunc(path, func(w http.ResponseWriter, r *http.Request) {
			if r.Method != "POST" {
				http.Error(w, "method", 405)
				return
			}
			var body map[string]any
			json.NewDecoder(io.LimitReader(r.Body, 1<<20)).Decode(&body)
			io.WriteString(w, h(body))
		})
	}
	post("/api/say", func(b map[string]any) string { n.say(str(b["ch"]), str(b["text"])); return "" })
	post("/api/stop", func(map[string]any) string { n.stopTask(); return "" })
	post("/api/decide", func(b map[string]any) string { y, _ := b["yes"].(bool); n.decide(str(b["id"]), y); return "" })
	post("/api/hello", func(map[string]any) string { n.reconnect(); return "" })
	post("/api/llm", func(b map[string]any) string {
		base := strings.TrimSpace(str(b["base"]))
		if base != "" {
			v, err := validateBase(base)
			if err != nil {
				return err.Error()
			}
			base = v
		}
		n.mu.Lock()
		n.cfg.LLM.Base, n.cfg.LLM.Model = base, strings.TrimSpace(str(b["model"]))
		if k := str(b["key"]); k != "" {
			n.cfg.LLM.Key = k
		}
		n.saveConfig()
		n.mu.Unlock()
		n.changed()
		return ""
	})
	// Guard: only this machine's browser, only this origin, and POSTs carry the page token.
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if !okHost[r.Host] {
			http.Error(w, "forbidden host", 403)
			return
		}
		if strings.HasPrefix(r.URL.Path, "/api/") && r.Method != "GET" && r.Header.Get("X-S-Token") != token {
			http.Error(w, "forbidden", 403)
			return
		}
		mux.ServeHTTP(w, r)
	})
}

func (n *Node) resendHello() { n.send(pHello, M{"node": n.helloInfo()}) }

func jsonString(s string) string { b, _ := json.Marshal(s); return string(b) }
