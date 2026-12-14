// SPDX-License-Identifier: GPL-3.0-or-later
package bridge

import (
	"context"
	"encoding/json"
	"io"
	"net"
	"os"
	"strconv"
	"strings"
	"sync"
	"time"

	"github.com/metacubex/mihomo/adapter"
	"github.com/metacubex/mihomo/config"
	C "github.com/metacubex/mihomo/constant"
	"github.com/metacubex/mihomo/hub/executor"
	"github.com/metacubex/mihomo/listener/mixed"
	"github.com/metacubex/mihomo/log"
	"github.com/metacubex/mihomo/tunnel"
	"github.com/metacubex/mihomo/tunnel/statistic"
)

var mu sync.Mutex
var current io.Closer
var last *config.Config

const checkURL = "https://www.apple.com/library/test/success.html"

func readProfile(data string) (s subscription, ok bool) {
	err := json.Unmarshal([]byte(data), &s)
	return s, err == nil && len(s.Nodes) > 0 && len(s.Nodes) <= maxNodes && len(s.Names) == len(s.Nodes)
}

// SelectNode returns an index into the original node array. A negative index
// races real HTTPS checks, with bounded concurrency and no direct fallback.
func SelectNode(data string, index int) (result string) {
	defer protect(&result)
	s, ok := readProfile(data)
	if !ok || index >= len(s.Nodes) || index < -1 {
		return fail("节点信息已失效，请更新订阅。")
	}
	if index >= 0 {
		return encoded(map[string]int{"index": index})
	}
	ctx, cancel := context.WithTimeout(context.Background(), 12*time.Second)
	defer cancel()
	jobs := make(chan int, len(s.Nodes))
	for i := range s.Nodes {
		jobs <- i
	}
	close(jobs)
	answer := make(chan int, 1)
	var wg sync.WaitGroup
	for range min(len(s.Nodes), 6) {
		wg.Add(1)
		go func() {
			defer wg.Done()
			for i := range jobs {
				if ctx.Err() != nil {
					return
				}
				if reachable(ctx, s.Nodes[i]) {
					select {
					case answer <- i:
					default:
					}
					return
				}
			}
		}()
	}
	done := make(chan struct{})
	go func() { wg.Wait(); close(done) }()
	select {
	case i := <-answer:
		return encoded(map[string]int{"index": i})
	case <-done:
		select {
		case i := <-answer:
			return encoded(map[string]int{"index": i})
		default:
		}
	case <-ctx.Done():
	}
	return fail("自动检测未找到可用节点。请检查网络，或手动选择节点后再连接。")
}

func reachable(parent context.Context, n node) (ok bool) {
	defer func() {
		if recover() != nil {
			ok = false
		}
	}()
	p, err := adapter.ParseProxy(n)
	if err != nil {
		return false
	}
	defer p.Close()
	ctx, cancel := context.WithTimeout(parent, 4*time.Second)
	defer cancel()
	_, err = p.URLTest(ctx, checkURL, nil)
	return err == nil
}

func settings(n node, mode, fd int) *config.RawConfig {
	raw := config.DefaultRawConfig()
	raw.LogLevel = log.SILENT
	raw.Profile.StoreSelected = false
	raw.Profile.StoreFakeIP = false
	raw.IPv6 = false
	raw.Proxy = []node{n}
	rule := "MATCH," + n["name"].(string)
	switch mode {
	case 0:
		raw.Rule = []string{"DOMAIN,localhost,DIRECT", "DOMAIN-SUFFIX,local,DIRECT", "DOMAIN-SUFFIX,cn,DIRECT", "IP-CIDR,127.0.0.0/8,DIRECT,no-resolve", "IP-CIDR,10.0.0.0/8,DIRECT,no-resolve", "IP-CIDR,172.16.0.0/12,DIRECT,no-resolve", "IP-CIDR,192.168.0.0/16,DIRECT,no-resolve", "IP-CIDR,169.254.0.0/16,DIRECT,no-resolve", rule}
	case 1:
		raw.Rule = []string{rule}
	case 2:
		raw.Rule = []string{"MATCH,DIRECT"}
	}
	raw.Tun.AutoRoute = false
	raw.Tun.AutoDetectInterface = false
	raw.Tun.MTU = 1500
	raw.Tun.Stack = C.TunGvisor
	raw.DNS.FallbackFilter.GeoIP = false
	if fd > 0 {
		raw.DNS.Enable = true
		raw.DNS.EnhancedMode = C.DNSFakeIP
		raw.DNS.NameServer = []string{"https://223.5.5.5/dns-query", "https://1.1.1.1/dns-query"}
		raw.DNS.DefaultNameserver = []string{"223.5.5.5", "1.1.1.1"}
	}
	return raw
}

// Start attaches to a borrowed VPN descriptor on Android. A zero descriptor
// starts a loopback-only listener on a random port for WKWebsiteDataStore.
func Start(home, data string, index, mode, fd int) (result string) {
	mu.Lock()
	defer mu.Unlock()
	defer protect(&result)
	s, ok := readProfile(data)
	policy := index == -2 && len(s.Groups) > 0
	if policy {
		index = 0
	}
	if !ok || index < 0 || index >= len(s.Nodes) || mode < 0 || mode > 2 || fd < 0 {
		return fail("配置或节点无效，请重新选择。")
	}
	if os.MkdirAll(home, 0700) != nil {
		return fail("无法打开应用存储。")
	}
	stop()
	C.SetHomeDir(home)
	raw := settings(s.Nodes[index], mode, fd)
	if policy {
		raw = policyConfig(s, fd)
		raw.Mode = []tunnel.TunnelMode{tunnel.Rule, tunnel.Global, tunnel.Direct}[mode]
	}
	cfg, err := config.ParseRawConfig(raw)
	if err != nil {
		return fail("无法加载该节点，请更新订阅或更换节点。")
	}
	if policy {
		for id, item := range s.Picks {
			choose(cfg.Proxies[id], item)
		}
	}
	executor.ApplyConfig(cfg, true)
	last = cfg
	port := 0
	if fd > 0 {
		current, err = openTunnel(cfg, fd)
	} else {
		var l *mixed.Listener
		l, err = mixed.New("127.0.0.1:0", tunnel.Tunnel)
		if err == nil {
			current = l
			_, p, _ := net.SplitHostPort(l.Address())
			port, err = strconv.Atoi(p)
		}
	}
	if err != nil || current == nil {
		stop()
		code := "TUN-01"
		if err != nil {
			msg := err.Error()
			switch {
			case strings.Contains(msg, "permission denied"):
				code = "TUN-02 权限受限"
			case strings.Contains(msg, "bad file descriptor"):
				code = "TUN-03 接口已关闭"
			case strings.Contains(msg, "stack"):
				code = "TUN-04 协议栈初始化失败"
			case strings.Contains(msg, "android rules"):
				code = "TUN-05 应用规则初始化失败"
			}
		}
		return fail("系统网络接口启动失败（" + code + "）。请重新授权 VPN 后再试。")
	}
	return encoded(map[string]int{"port": port, "index": index})
}

func stop() {
	if current != nil {
		current.Close()
		current = nil
	}
	statistic.DefaultManager.Range(func(c statistic.Tracker) bool { c.Close(); return true })
	if last != nil {
		for _, p := range last.Providers {
			if c, ok := any(p).(io.Closer); ok {
				c.Close()
			}
		}
		for _, p := range last.Proxies {
			p.Close()
		}
		last = nil
	}
}
func Stop() { mu.Lock(); defer mu.Unlock(); stop() }
