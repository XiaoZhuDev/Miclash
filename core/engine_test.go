package bridge

import (
	"encoding/base64"
	"encoding/json"
	"fmt"
	"github.com/metacubex/mihomo/config"
	C "github.com/metacubex/mihomo/constant"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"net/url"
	"strings"
	"sync/atomic"
	"testing"
	"time"
)

func TestSubscriptionFormats(t *testing.T) {
	uri := "trojan://sample-password@example.org:443?security=tls&sni=example.org#Test\n"
	for _, body := range []string{uri, base64.StdEncoding.EncodeToString([]byte(uri)),
		"proxies:\n - {type: socks5, name: '香港 01', server: example.org, port: 443}\n - {type: direct, name: Skip}\nexternal-controller: 0.0.0.0:9090\nrules: [MATCH,DIRECT]"} {
		data := parse([]byte(body))
		s, ok := readProfile(data)
		if !ok || len(s.Nodes) != 1 || strings.Contains(data, "9090") || strings.Contains(data, "MATCH") {
			t.Fatalf("parse failed: %s", data)
		}
	}
}

func TestMobileDNSAndTun(t *testing.T) {
	dir := t.TempDir()
	C.SetHomeDir(dir)
	s, ok := readProfile(parse([]byte("proxies: [{name: Test, type: socks5, server: 127.0.0.1, port: 1080}]")))
	if !ok {
		t.Fatal("fixture rejected")
	}
	for mode := 0; mode < 3; mode++ {
		raw := settings(s.Nodes[0], mode, 42)
		cfg, e := config.ParseRawConfig(raw)
		if e != nil {
			t.Fatal(e)
		}
		tun := cfg.General.Tun
		if tun.AutoRoute || tun.AutoDetectInterface || tun.MTU != 1500 || tun.Stack != C.TunGvisor || tun.Inet4Address[0].String() != "198.18.0.1/30" || !cfg.DNS.Enable || cfg.DNS.EnhancedMode != C.DNSFakeIP {
			t.Fatal("mobile configuration mismatched")
		}
		if cfg.General.AllowLan || cfg.General.MixedPort != 0 || cfg.General.Port != 0 || cfg.General.SocksPort != 0 {
			t.Fatal("unexpected public proxy")
		}
	}
}
func TestUpdate(t *testing.T) {
	svc := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Header.Get("If-None-Match") == `"v1"` {
			w.WriteHeader(304)
			return
		}
		w.Header().Set("ETag", `"v1"`)
		fmt.Fprintln(w, "proxies: [{type: socks5, name: One, server: localhost, port: 8080}]")
	}))
	defer svc.Close()
	s, ok := readProfile(Fetch(svc.URL))
	if !ok || s.Digest == "" || s.ETag == "" {
		t.Fatal("no validators")
	}
	for _, e := range []string{s.ETag, ""} {
		if Update(svc.URL, e, s.Digest) != `{"unchanged":true}` {
			t.Fatal("unnecessary reload")
		}
	}
}
func TestFailures(t *testing.T) {
	for _, body := range []string{"", "<html>denied</html>", "proxy-providers:\n  only: {url: https://example.org}", "proxies: [{type: unknown}]", "proxies: [{type: http, server: example.org, port: 1234, ca: /a}]", strings.Repeat("a", maxSize+1)} {
		if !strings.Contains(parse([]byte(body)), `"error"`) {
			t.Fatal("accepted bad input")
		}
	}
	s := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) { w.WriteHeader(403) }))
	defer s.Close()
	for _, link := range []string{s.URL + "/?token=secret", "file:///secret", "javascript:secret"} {
		r := Fetch(link)
		if !strings.Contains(r, "error") || strings.Contains(r, "secret") {
			t.Error("unsafe error")
		}
	}
	if !strings.Contains(SelectNode("{}", 0), "error") {
		t.Error("bad selection")
	}
}
func TestProxyFlow(t *testing.T) {
	var hits atomic.Int32
	dst := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) { fmt.Fprint(w, "via-local-endpoint") }))
	defer dst.Close()
	target, _ := url.Parse(dst.URL)
	// The upstream proxy is required to see a real authenticated CONNECT.
	up := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Method != "CONNECT" || r.Host != target.Host || r.Header.Get("Proxy-Authorization") != "Basic "+base64.StdEncoding.EncodeToString([]byte("alice:example")) {
			http.Error(w, "bad request", 403)
			return
		}
		remote, err := net.DialTimeout("tcp", r.Host, 2*time.Second)
		if err != nil {
			t.Error(err)
			return
		}
		local, _, err := w.(http.Hijacker).Hijack()
		if err != nil {
			remote.Close()
			t.Error(err)
			return
		}
		hits.Add(1)
		fmt.Fprint(local, "HTTP/1.1 200 Connection Established\r\n\r\n")
		go func() { defer remote.Close(); io.Copy(remote, local) }()
		defer local.Close()
		io.Copy(local, remote)
	}))
	defer up.Close()
	var alternate atomic.Int32
	other := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Host == target.Host {
			alternate.Add(1)
		}
		up.Config.Handler.ServeHTTP(w, r)
	}))
	defer other.Close()
	sub := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		fmt.Fprintf(w, "proxies:\n  - {name: Test, type: http, server: 127.0.0.1, port: %d, username: alice, password: example}\n  - {name: Alt, type: http, server: 127.0.0.1, port: %d, username: alice, password: example}\nproxy-groups:\n  - {name: Manual, type: select, proxies: [Test, Alt]}\n", up.Listener.Addr().(*net.TCPAddr).Port, other.Listener.Addr().(*net.TCPAddr).Port)
	}))
	defer sub.Close()
	data := Fetch(sub.URL)
	if s, ok := readProfile(data); !ok || s.Names[0] != "Test" {
		t.Fatal(data)
	}
	dir := t.TempDir()
	for _, mode := range []int{1, 0, 2, 1} {
		result := Start(dir, data, -2, mode, 0)
		var state struct{ Port int }
		json.Unmarshal([]byte(result), &state)
		if state.Port == 0 {
			t.Fatal(result)
		}
		if !Pick("MAIN", "P0") || Pick("MAIN", "MISSING") || !ChangeMode(mode) {
			t.Fatal("live switch failed", Metrics())
		}
		addr := fmt.Sprintf("127.0.0.1:%d", state.Port)
		proxy, _ := url.Parse("socks5://" + addr)
		tr := &http.Transport{Proxy: http.ProxyURL(proxy), DisableKeepAlives: true}
		client := http.Client{Transport: tr, Timeout: 5 * time.Second}
		if mode == 1 {
			if !Pick("MAIN", "G0") || !Pick("G0", "P1") {
				t.Fatal("nested switch failed")
			}
			prior := alternate.Load()
			otherResponse, e := client.Get(dst.URL)
			if e != nil {
				t.Fatal(e)
			}
			otherResponse.Body.Close()
			if alternate.Load() != prior+1 || !Pick("G0", "P0") {
				t.Fatal("wrong upstream", prior, alternate.Load(), Metrics())
			}
			if !ChangeMode(2) {
				t.Fatal("cannot switch to direct")
			}
			old := hits.Load()
			direct, e := client.Get(dst.URL)
			if e != nil {
				t.Fatal(e)
			}
			direct.Body.Close()
			if hits.Load() != old || !ChangeMode(1) {
				t.Fatal("live mode did not switch")
			}
		}
		before := hits.Load()
		res, e := client.Get(dst.URL)
		if e != nil {
			Stop()
			t.Fatal(e)
		}
		b, e := io.ReadAll(res.Body)
		res.Body.Close()
		Stop()
		if e != nil || string(b) != "via-local-endpoint" {
			t.Fatal("wrong response", e)
		}
		if (hits.Load() > before) != (mode == 1) {
			t.Fatalf("routing mismatch, mode %d", mode)
		}
		if c, e := net.DialTimeout("tcp", addr, 300*time.Millisecond); e == nil {
			c.Close()
			t.Fatal("listener still open")
		}
	}
}
func TestGroups(t *testing.T) {
	data := parse([]byte(`proxies:
 - {name: Tokyo, type: socks5, server: 127.0.0.1, port: 1080}
 - {name: Osaka, type: socks5, server: 127.0.0.1, port: 1081}
proxy-groups:
 - {name: Main, type: select, proxies: [Japan, Fallback, Balance, DIRECT]}
 - {name: Japan, type: url-test, include-all: true, filter: 'Tokyo|Osaka'}
 - {name: Fallback, type: fallback, proxies: [Tokyo, Osaka]}
 - {name: Balance, type: load-balance, proxies: [Tokyo, Osaka]}
 - {name: Loop, type: select, proxies: [Loop]}
rules:
 - DOMAIN-SUFFIX,example.org,Japan
 - RULE-SET,remote,DIRECT
 - MATCH,Main`))
	s, ok := readProfile(data)
	if !ok || len(s.Groups) != 6 || len(s.Groups[3].Items) != 2 || len(s.Rules) != 2 || s.Rules[1] != "MATCH,G0" {
		t.Fatal(data)
	}
	C.SetHomeDir(t.TempDir())
	s.Overrides = []string{"DOMAIN-SUFFIX,example.net,DIRECT", "MATCH,DIRECT", "DOMAIN-SUFFIX,example.org,FAKE"}
	raw := policyConfig(s, 42)
	if len(raw.Rule) != 3 || raw.Rule[0] != "DOMAIN-SUFFIX,example.net,DIRECT" {
		t.Fatal(raw.Rule)
	}
	cfg, e := config.ParseRawConfig(raw)
	if e != nil {
		t.Fatal(e)
	}
	if !choose(cfg.Proxies["G0"], "G2") || choose(cfg.Proxies["G0"], "P0") {
		t.Fatal("member validation")
	}
}
func BenchmarkImport500(b *testing.B) {
	var input strings.Builder
	input.WriteString("proxies:\n")
	for i := 0; i < 500; i++ {
		fmt.Fprintf(&input, " - {type: socks5, name: N%d, server: example.org, port: 1080}\n", i)
	}
	body := []byte(input.String())
	b.ResetTimer()
	for range b.N {
		if len(parse(body)) < 1000 {
			b.Fatal("parse")
		}
	}
}
