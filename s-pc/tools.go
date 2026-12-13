package main

import (
	"bufio"
	"bytes"
	"context"
	"errors"
	"fmt"
	"io/fs"
	"net/url"
	"os"
	"os/exec"
	"path/filepath"
	"regexp"
	"runtime"
	"sort"
	"strings"
	"time"
)

func fnSpec(name, desc string, props M, required ...string) M {
	if required == nil {
		required = []string{}
	}
	return M{"type": "function", "function": M{"name": name, "description": desc, "parameters": M{"type": "object", "properties": props, "required": required}}}
}

func sp(desc string) M { return M{"type": "string", "description": desc} }

func codingTools() []M {
	return []M{
		fnSpec("list_dir", "List files in a workspace directory (relative path, '.' for root). Skips .git, node_modules, build outputs.", M{"path": sp("directory"), "depth": M{"type": "integer", "description": "1-4, default 2"}}),
		fnSpec("read_file", "Read a text file from the workspace. Optional 1-based line range.", M{"path": sp("file"), "from": M{"type": "integer"}, "to": M{"type": "integer"}}, "path"),
		fnSpec("write_file", "Create or overwrite a text file in the workspace.", M{"path": sp("file"), "content": sp("full file content")}, "path", "content"),
		fnSpec("edit_file", "Replace an exact, unique snippet in a file. old must match exactly once.", M{"path": sp("file"), "old": sp("exact existing text"), "new": sp("replacement")}, "path", "old", "new"),
		fnSpec("search", "Search workspace files with a regular expression. Returns path:line: text.", M{"pattern": sp("Go/RE2 regex"), "path": sp("subdirectory, default .")}, "pattern"),
		fnSpec("run_shell", "Run a shell command in the workspace (build, test, git, package manager). 120 s timeout. May need the person's approval on this PC.", M{"command": sp("command line"), "dir": sp("subdirectory, default .")}, "command"),
		fnSpec("open_url", "Open an http(s) link in the PC's default browser.", M{"url": sp("URL")}, "url"),
		fnSpec("system_info", "PC name, OS, CPU count, workspace and disk usage.", M{}),
	}
}

// Tools the watch can call directly for one-tap control (node_tool).
func directToolsForWatch() []M {
	return []M{
		{"name": "system_info", "label": T("tl_system_info"), "description": T("td_system_info")},
		{"name": "git_status", "label": T("tl_git_status"), "description": T("td_git_status")},
		{"name": "lock_screen", "label": T("tl_lock_screen"), "description": T("td_lock_screen")},
		{"name": "notify", "label": T("tl_notify"), "description": T("td_notify"), "parameters": M{"type": "object", "properties": M{"text": sp("text")}, "required": []string{"text"}}},
		{"name": "open_url", "label": T("tl_open_url"), "description": T("td_open_url"), "parameters": M{"type": "object", "properties": M{"url": sp("URL")}, "required": []string{"url"}}},
		{"name": "list_dir", "label": T("tl_list_dir"), "description": T("td_list_dir")},
	}
}

func osName() string { return runtime.GOOS + "/" + runtime.GOARCH }

func (n *Node) runAgentTool(ctx context.Context, name string, a map[string]any) (M, error) {
	if strings.HasPrefix(name, "mcp_") {
		return n.mcp.call(ctx, name, a)
	}
	if strings.HasPrefix(name, "seed_") {
		return n.seedCall(ctx, name, a)
	}
	switch name {
	case "list_dir", "read_file", "write_file", "edit_file", "search", "run_shell", "open_url", "system_info":
		return n.runDirect(name, a)
	}
	return nil, fmt.Errorf("unknown tool %s", name)
}

func (n *Node) runDirect(name string, a map[string]any) (M, error) {
	if a == nil {
		a = map[string]any{}
	}
	switch name {
	case "system_info":
		host, _ := os.Hostname()
		return M{"text": fmt.Sprintf("%s · %s · CPU %d", host, osName(), runtime.NumCPU()), "host": host, "os": osName(), "cpus": runtime.NumCPU(), "workspace": n.cfg.Workspace}, nil
	case "git_status":
		out, err := runCmd(context.Background(), n.cfg.Workspace, "git status --short --branch", 20*time.Second)
		if err != nil && out == "" {
			return nil, err
		}
		return M{"text": firstLines(out, 6), "output": out}, nil
	case "lock_screen":
		var c *exec.Cmd
		switch runtime.GOOS {
		case "windows":
			c = exec.Command("rundll32.exe", "user32.dll,LockWorkStation")
		case "darwin":
			c = exec.Command("pmset", "displaysleepnow")
		default:
			c = exec.Command("loginctl", "lock-session")
		}
		if err := c.Run(); err != nil {
			return nil, err
		}
		return M{"text": T("r_locked")}, nil
	case "notify":
		n.local("node:"+n.cfg.ID, "system", T("watch"), "🔔 "+str(a["text"]))
		return M{"text": T("r_notified")}, nil
	case "open_url":
		u, err := url.Parse(str(a["url"]))
		if err != nil || (u.Scheme != "https" && u.Scheme != "http") {
			return nil, errors.New(T("r_http_only"))
		}
		return M{"text": T("r_opened")}, openBrowser(u.String())
	case "list_dir":
		return n.listDir(str(a["path"]), intArg(a["depth"], 2))
	case "read_file":
		p, err := n.resolve(str(a["path"]))
		if err != nil {
			return nil, err
		}
		b, err := os.ReadFile(p)
		if err != nil {
			return nil, err
		}
		if len(b) > 2<<20 {
			return nil, errors.New(T("r_too_big"))
		}
		lines := strings.Split(string(b), "\n")
		from, to := intArg(a["from"], 1), intArg(a["to"], len(lines))
		if from < 1 {
			from = 1
		}
		if to > len(lines) {
			to = len(lines)
		}
		if to-from > 800 {
			to = from + 800
		}
		var sb strings.Builder
		for i := from; i <= to && i <= len(lines); i++ {
			fmt.Fprintf(&sb, "%d\t%s\n", i, lines[i-1])
		}
		return M{"path": str(a["path"]), "lines": len(lines), "content": sb.String()}, nil
	case "write_file":
		p, err := n.resolve(str(a["path"]))
		if err != nil {
			return nil, err
		}
		os.MkdirAll(filepath.Dir(p), 0o755)
		if err := os.WriteFile(p, []byte(str(a["content"])), 0o644); err != nil {
			return nil, err
		}
		return M{"ok": true, "bytes": len(str(a["content"]))}, nil
	case "edit_file":
		p, err := n.resolve(str(a["path"]))
		if err != nil {
			return nil, err
		}
		b, err := os.ReadFile(p)
		if err != nil {
			return nil, err
		}
		old, nw := str(a["old"]), str(a["new"])
		if old == "" {
			return nil, errors.New(T("r_old_empty"))
		}
		c := strings.Count(string(b), old)
		if c != 1 {
			return nil, fmt.Errorf(T("r_old_count"), c)
		}
		if err := os.WriteFile(p, []byte(strings.Replace(string(b), old, nw, 1)), 0o644); err != nil {
			return nil, err
		}
		return M{"ok": true}, nil
	case "search":
		return n.search(str(a["pattern"]), str(a["path"]))
	case "run_shell":
		cmd := strings.TrimSpace(str(a["command"]))
		if cmd == "" {
			return nil, errors.New(T("r_cmd_empty"))
		}
		dir, err := n.resolve(str(a["dir"]))
		if err != nil {
			return nil, err
		}
		switch n.cfg.Shell {
		case "deny":
			return nil, errors.New(T("r_shell_denied"))
		case "ask":
			n.mu.Lock()
			tid := ""
			if n.task != nil {
				tid = n.task.id
			}
			n.mu.Unlock()
			if tid != "" {
				n.progress(tid, "ask", T("ask_waiting")+cmd, "")
			}
			rel, _ := filepath.Rel(n.cfg.Workspace, dir)
			if !n.approve(T("ask_title"), cmd+"   ("+rel+")") {
				return nil, errors.New(T("r_not_allowed"))
			}
		}
		ctx := context.Background()
		n.mu.Lock()
		if n.task != nil {
			ctx = n.task.ctx
		}
		n.mu.Unlock()
		out, err := runCmd(ctx, dir, cmd, 120*time.Second)
		res := M{"output": tail(out, 12000)}
		if err != nil {
			res["exit"] = err.Error()
		} else {
			res["exit"] = 0
		}
		return res, nil
	}
	return nil, fmt.Errorf(T("r_unsupported"), name)
}

func intArg(v any, def int) int {
	if f, ok := v.(float64); ok {
		return int(f)
	}
	return def
}

// resolve keeps every path inside the workspace (symlinks included).
func (n *Node) resolve(rel string) (string, error) {
	root, err := filepath.Abs(n.cfg.Workspace)
	if err != nil {
		return "", err
	}
	if rr, err := filepath.EvalSymlinks(root); err == nil {
		root = rr
	}
	if rel == "" {
		rel = "."
	}
	var p string
	if filepath.IsAbs(rel) {
		p = filepath.Clean(rel)
	} else {
		p = filepath.Join(root, rel)
	}
	check := p
	for {
		if r, err := filepath.EvalSymlinks(check); err == nil {
			p = filepath.Join(r, strings.TrimPrefix(p, check))
			break
		}
		parent := filepath.Dir(check)
		if parent == check {
			break
		}
		check = parent
	}
	if p != root && !strings.HasPrefix(p, root+string(filepath.Separator)) {
		return "", errors.New(T("r_outside"))
	}
	return p, nil
}

var skipDirs = map[string]bool{".git": true, "node_modules": true, "build": true, ".gradle": true, "dist": true, "target": true, ".idea": true, "__pycache__": true, ".venv": true}

func (n *Node) listDir(rel string, depth int) (M, error) {
	if depth < 1 {
		depth = 1
	}
	if depth > 4 {
		depth = 4
	}
	root, err := n.resolve(rel)
	if err != nil {
		return nil, err
	}
	var out []string
	filepath.WalkDir(root, func(p string, d fs.DirEntry, err error) error {
		if err != nil || p == root {
			return nil
		}
		r, _ := filepath.Rel(root, p)
		if d.IsDir() && skipDirs[d.Name()] {
			return filepath.SkipDir
		}
		if strings.Count(r, string(filepath.Separator)) >= depth {
			if d.IsDir() {
				return filepath.SkipDir
			}
			return nil
		}
		if d.IsDir() {
			r += "/"
		}
		out = append(out, filepath.ToSlash(r))
		if len(out) > 400 {
			return errors.New("limit")
		}
		return nil
	})
	sort.Strings(out)
	return M{"path": rel, "entries": out, "text": fmt.Sprintf(T("r_entries"), len(out))}, nil
}

func (n *Node) search(pattern, rel string) (M, error) {
	re, err := regexp.Compile(pattern)
	if err != nil {
		return nil, err
	}
	root, err := n.resolve(rel)
	if err != nil {
		return nil, err
	}
	var hits []string
	filepath.WalkDir(root, func(p string, d fs.DirEntry, err error) error {
		if err != nil {
			return nil
		}
		if d.IsDir() {
			if skipDirs[d.Name()] {
				return filepath.SkipDir
			}
			return nil
		}
		if info, e := d.Info(); e != nil || info.Size() > 1<<20 {
			return nil
		}
		f, e := os.Open(p)
		if e != nil {
			return nil
		}
		defer f.Close()
		sc := bufio.NewScanner(f)
		sc.Buffer(make([]byte, 64*1024), 1<<20)
		ln := 0
		for sc.Scan() {
			ln++
			line := sc.Text()
			if strings.ContainsRune(line, 0) {
				return nil // binary
			}
			if re.MatchString(line) {
				r, _ := filepath.Rel(n.cfg.Workspace, p)
				if len(line) > 200 {
					line = line[:200]
				}
				hits = append(hits, fmt.Sprintf("%s:%d: %s", filepath.ToSlash(r), ln, strings.TrimSpace(line)))
				if len(hits) >= 200 {
					return errors.New("limit")
				}
			}
		}
		return nil
	})
	return M{"matches": hits, "count": len(hits)}, nil
}

func runCmd(ctx context.Context, dir, command string, timeout time.Duration) (string, error) {
	ctx, cancel := context.WithTimeout(ctx, timeout)
	defer cancel()
	var c *exec.Cmd
	if runtime.GOOS == "windows" {
		c = exec.CommandContext(ctx, "cmd", "/C", command)
	} else {
		c = exec.CommandContext(ctx, "sh", "-c", command)
	}
	c.Dir = dir
	var buf bytes.Buffer
	c.Stdout, c.Stderr = &buf, &buf
	err := c.Run()
	if ctx.Err() == context.DeadlineExceeded {
		err = errors.New(T("r_timeout"))
	}
	return buf.String(), err
}

func tail(s string, n int) string {
	if len(s) <= n {
		return s
	}
	return "…" + s[len(s)-n:]
}

func firstLines(s string, n int) string {
	l := strings.Split(strings.TrimSpace(s), "\n")
	if len(l) > n {
		l = append(l[:n], "…")
	}
	return strings.Join(l, "\n")
}

func openBrowser(u string) error {
	switch runtime.GOOS {
	case "windows":
		return exec.Command("rundll32", "url.dll,FileProtocolHandler", u).Start()
	case "darwin":
		return exec.Command("open", u).Start()
	default:
		return exec.Command("xdg-open", u).Start()
	}
}
