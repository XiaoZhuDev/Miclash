package bridge

import (
	"context"
	"encoding/json"
	"fmt"
	"github.com/metacubex/mihomo/adapter"
	"github.com/metacubex/mihomo/config"
	C "github.com/metacubex/mihomo/constant"
	"github.com/metacubex/mihomo/tunnel"
	"github.com/metacubex/mihomo/tunnel/statistic"
	"net/netip"
	"regexp"
	"strings"
	"time"
)

type group struct {
	ID    string   `json:"id"`
	Name  string   `json:"name"`
	Kind  string   `json:"kind"`
	Items []string `json:"items"`
}
type yamlGroup struct {
	Name    string
	Type    string
	Proxies []string
	All     bool `yaml:"include-all"`
	Nodes   bool `yaml:"include-all-proxies"`
	Filter  string
	Exclude string `yaml:"exclude-filter"`
}

func (s *subscription) policies(input []yamlGroup, rules []string) {
	ids := map[string]string{"DIRECT": "DIRECT", "REJECT": "REJECT"}
	var all []string
	for i, name := range s.Names {
		id := fmt.Sprintf("P%d", i)
		all = append(all, id)
		if ids[name] == "" {
			ids[name] = id
		}
	}
	pending := map[string]yamlGroup{}
	var order []string
	for i, x := range input {
		if i >= 96 {
			break
		}
		if x.Name == "" || ids[x.Name] != "" || len(x.Name) > 400 {
			continue
		}
		switch x.Type {
		case "select", "url-test", "fallback", "load-balance":
		default:
			continue
		}
		id := fmt.Sprintf("G%d", i)
		ids[x.Name] = id
		pending[id] = x
		order = append(order, id)
	}
	built := map[string]group{}
	visiting := map[string]bool{}
	var expand func(string) bool
	expand = func(id string) bool {
		if id == "" || visiting[id] {
			return false
		}
		if !strings.HasPrefix(id, "G") {
			return true
		}
		if g, ok := built[id]; ok {
			return len(g.Items) > 0
		}
		visiting[id] = true
		x := pending[id]
		g := group{ID: id, Name: x.Name, Kind: x.Type}
		seen := map[string]bool{}
		add := func(v string) {
			if !seen[v] && expand(v) {
				g.Items = append(g.Items, v)
				seen[v] = true
			}
		}
		for _, n := range x.Proxies {
			add(ids[n])
		}
		if x.All || x.Nodes {
			incl, err := regexp.Compile(x.Filter)
			excl, e := regexp.Compile(x.Exclude)
			if err == nil && e == nil {
				for j, n := range s.Names {
					if incl.MatchString(n) && (x.Exclude == "" || !excl.MatchString(n)) {
						add(all[j])
					}
				}
			}
		}
		visiting[id] = false
		built[id] = g
		return len(g.Items) > 0
	}
	var valid []string
	for _, id := range order {
		if expand(id) {
			valid = append(valid, id)
		}
	}
	options := append(append([]string{}, valid...), "AUTO")
	options = append(options, all...)
	s.Groups = []group{{"MAIN", "默认出口", "select", options}, {"AUTO", "自动选择", "url-test", all}}
	for _, id := range valid {
		s.Groups = append(s.Groups, built[id])
	}
	for _, r := range rules {
		if len(s.Rules) >= 10000 {
			break
		}
		f := strings.Split(r, ",")
		for j := range f {
			f[j] = strings.TrimSpace(f[j])
		}
		if len(f) < 2 || len(f) > 4 {
			continue
		}
		k := strings.ToUpper(f[0])
		target := 1
		switch k {
		case "DOMAIN", "DOMAIN-SUFFIX", "DOMAIN-KEYWORD", "IP-CIDR", "IP-CIDR6":
			if len(f) < 3 || f[1] == "" || len(f[1]) > 253 {
				continue
			}
			if strings.HasPrefix(k, "IP-") {
				if _, e := netip.ParsePrefix(f[1]); e != nil {
					continue
				}
			}
			target = 2
		case "MATCH":
			if len(f) != 2 {
				continue
			}
		default:
			continue
		}
		dest := ids[f[target]]
		if dest == "" || strings.HasPrefix(dest, "G") && len(built[dest].Items) == 0 {
			continue
		}
		f[0] = k
		f[target] = dest
		end := target + 1
		if len(f) > end && f[end] == "no-resolve" && strings.HasPrefix(k, "IP-") {
			end++
		}
		s.Rules = append(s.Rules, strings.Join(f[:end], ","))
		if k == "MATCH" {
			break
		}
	}
}

// Upgrade imports the original flat profiles without making a network request.
func Upgrade(data string, index int) string {
	s, ok := readProfile(data)
	if !ok {
		return fail("订阅无法读取")
	}
	if len(s.Groups) == 0 {
		s.policies(nil, nil)
		if index >= 0 && index < len(s.Nodes) {
			s.Picks = map[string]string{"MAIN": fmt.Sprintf("P%d", index)}
		}
	}
	return encoded(s)
}
func policyConfig(s subscription, fd int) *config.RawConfig {
	raw := settings(s.Nodes[0], 0, fd)
	raw.Proxy = s.Nodes
	for _, g := range s.Groups {
		m := node{"name": g.ID, "type": g.Kind, "proxies": g.Items}
		if g.Kind != "select" {
			m["url"] = checkURL
			m["interval"] = 300
			m["lazy"] = true
			m["timeout"] = 4000
		}
		raw.ProxyGroup = append(raw.ProxyGroup, m)
	}
	raw.ProxyGroup = append(raw.ProxyGroup, node{"name": "GLOBAL", "type": "select", "proxies": []string{"MAIN"}})
	if len(s.Rules) > 0 {
		raw.Rule = append([]string{}, s.Rules...)
	} else {
		raw.Rule = raw.Rule[:len(raw.Rule)-1]
	}
	if len(raw.Rule) == 0 || !strings.HasPrefix(raw.Rule[len(raw.Rule)-1], "MATCH,") {
		raw.Rule = append(raw.Rule, "MATCH,MAIN")
	}
	manual := make([]string, 0, len(s.Overrides))
	for _, rule := range s.Overrides {
		parts := strings.Split(rule, ",")
		if len(parts) != 3 || parts[0] != "DOMAIN-SUFFIX" || len(parts[1]) > 253 || parts[1] == "" {
			continue
		}
		switch parts[2] {
		case "MAIN", "DIRECT", "REJECT":
			manual = append(manual, rule)
		}
	}
	raw.Rule = append(manual, raw.Rule...)
	return raw
}
func choose(p C.Proxy, member string) bool {
	if p == nil {
		return false
	}
	v, ok := p.Adapter().(interface{ Set(string) error })
	return ok && v.Set(member) == nil
}
func Pick(id, member string) bool {
	mu.Lock()
	defer mu.Unlock()
	return current != nil && choose(tunnel.Proxies()[id], member)
}
func ChangeMode(mode int) bool {
	mu.Lock()
	defer mu.Unlock()
	if current == nil || mode < 0 || mode > 2 {
		return false
	}
	tunnel.SetMode([]tunnel.TunnelMode{tunnel.Rule, tunnel.Global, tunnel.Direct}[mode])
	return true
}
func Metrics() string {
	mu.Lock()
	defer mu.Unlock()
	if current == nil {
		return "{}"
	}
	u, d := statistic.DefaultManager.Now()
	tu, td := statistic.DefaultManager.Total()
	now := map[string]string{}
	for k, p := range tunnel.Proxies() {
		if a, ok := p.Adapter().(interface{ Now() string }); ok {
			now[k] = a.Now()
		}
	}
	return encoded(node{"up": u, "down": d, "now": now, "totalUp": tu, "totalDown": td})
}
func Ping(data string) (ms int) {
	defer func() {
		if recover() != nil {
			ms = -1
		}
	}()
	var n node
	if json.Unmarshal([]byte(data), &n) != nil {
		return -1
	}
	p, e := adapter.ParseProxy(n)
	if e != nil {
		return -1
	}
	defer p.Close()
	ctx, cancel := context.WithTimeout(context.Background(), 4*time.Second)
	defer cancel()
	delay, e := p.URLTest(ctx, checkURL, nil)
	if e != nil {
		return -1
	}
	return max(1, int(delay))
}

func ImportText(text string) string { return parse([]byte(text)) }
func Connections() (out string) {
	defer protect(&out)
	records := make([]node, 0, 64)
	statistic.DefaultManager.Range(func(c statistic.Tracker) bool {
		t := c.Info()
		if t != nil && t.Metadata != nil {
			records = append(records, node{"id": c.ID(), "host": t.Metadata.RemoteAddress(), "rule": t.Rule, "chain": t.Chain, "up": t.UploadTotal.Load(), "down": t.DownloadTotal.Load(), "start": t.Start.Unix()})
		}
		return len(records) < 512
	})
	return encoded(records)
}
func CloseConnection(id string) bool {
	closed := false
	statistic.DefaultManager.Range(func(c statistic.Tracker) bool {
		if c.ID() == id || id == "*" {
			c.Close()
			closed = true
		}
		return !closed || id == "*"
	})
	return closed
}
