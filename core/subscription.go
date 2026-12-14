// SPDX-License-Identifier: GPL-3.0-or-later
// Package bridge is the small, shared native API for the Android and iOS apps.
package bridge

import (
	"bytes"
	"context"
	"crypto/sha256"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"runtime/debug"
	"strconv"
	"strings"
	"time"
	"unicode"

	"github.com/metacubex/mihomo/adapter"
	"github.com/metacubex/mihomo/common/convert"
	"github.com/metacubex/mihomo/log"
	"go.yaml.in/yaml/v3"
)

const maxSize = 4 << 20
const maxNodes = 1024

type node = map[string]any
type subscription struct {
	Quota     map[string]int64  `json:"quota,omitempty"`
	Overrides []string          `json:"userRules,omitempty"`
	ETag      string            `json:"etag,omitempty"`
	Digest    string            `json:"digest,omitempty"`
	Groups    []group           `json:"groups"`
	Rules     []string          `json:"rules,omitempty"`
	Picks     map[string]string `json:"picks,omitempty"`
	Names     []string          `json:"names"`
	Nodes     []node            `json:"nodes"`
	Format    string            `json:"format"`
	Skipped   int               `json:"skipped"`
}

func init() {
	debug.SetMemoryLimit(48 << 20)
	log.SetLevel(log.SILENT)
}
func encoded(v any) string {
	b, e := json.Marshal(v)
	if e != nil {
		return `{"error":"订阅内容无法解析"}`
	}
	return string(b)
}
func fail(s string) string { return encoded(map[string]string{"error": s}) }
func protect(result *string) {
	if recover() != nil {
		*result = fail("无法使用此配置，请更新订阅或更换节点。")
	}
}

// Fetch downloads only from a URL supplied by the user. Error strings must
// never contain the request URL, response body, credentials or parser logs.
func Fetch(link string) string { return Update(link, "", "") }
func Update(link, etag, digest string) (result string) {
	defer protect(&result)
	u, e := url.Parse(strings.TrimSpace(link))
	if e != nil || (u.Scheme != "https" && u.Scheme != "http") || u.Hostname() == "" || u.User != nil || len(link) > 16384 {
		return fail("请输入完整的 HTTPS 或 HTTP 订阅地址。")
	}
	ctx, cancel := context.WithTimeout(context.Background(), 25*time.Second)
	defer cancel()
	req, e := http.NewRequestWithContext(ctx, "GET", u.String(), nil)
	if e != nil {
		return fail("订阅地址格式不正确。")
	}
	req.Header.Set("User-Agent", "clash.meta/1.19.34")
	if etag != "" && digest != "" {
		req.Header.Set("If-None-Match", etag)
	}
	client := http.Client{CheckRedirect: func(r *http.Request, via []*http.Request) error {
		if len(via) > 4 || r.URL.User != nil || (r.URL.Scheme != "https" && via[len(via)-1].URL.Scheme == "https") {
			return errors.New("redirect")
		}
		return nil
	}}
	resp, e := client.Do(req)
	if e != nil {
		return fail("无法下载订阅，请检查网络、证书和链接。")
	}
	defer resp.Body.Close()
	quota := map[string]int64{}
	for _, field := range strings.Split(resp.Header.Get("Subscription-Userinfo"), ";") {
		k, v, ok := strings.Cut(strings.TrimSpace(field), "=")
		if !ok {
			continue
		}
		switch k {
		case "upload", "download", "total", "expire":
			if n, e := strconv.ParseInt(strings.TrimSpace(v), 10, 64); e == nil && n >= 0 {
				quota[k] = n
			}
		}
	}
	unchanged := map[string]any{"unchanged": true}
	if len(quota) > 0 {
		unchanged["quota"] = quota
	}
	if resp.StatusCode == 304 && etag != "" && digest != "" {
		return encoded(unchanged)
	}
	if resp.StatusCode < 200 || resp.StatusCode >= 300 {
		return fail(fmt.Sprintf("订阅服务返回 HTTP %d，请检查链接是否有效。", resp.StatusCode))
	}
	body, e := io.ReadAll(io.LimitReader(resp.Body, maxSize+1))
	if e != nil {
		return fail("下载中断，请稍后重试。")
	}
	hash := fmt.Sprintf("%x", sha256.Sum256(body))
	if hash == digest {
		return encoded(unchanged)
	}
	return parseBody(body, resp.Header.Get("ETag"), hash, quota)
}

func parse(body []byte) string { return parseBody(body, "", "", nil) }
func parseBody(body []byte, etag, digest string, quota map[string]int64) (result string) {
	defer protect(&result)
	if len(body) > maxSize {
		return fail("订阅文件超过 4 MB。")
	}
	body = bytes.TrimSpace(bytes.TrimPrefix(body, []byte{0xef, 0xbb, 0xbf}))
	if len(body) == 0 {
		return fail("订阅内容为空。")
	}
	var doc struct {
		Groups  []yamlGroup `yaml:"proxy-groups"`
		Rules   []string    `yaml:"rules"`
		Proxies []node      `yaml:"proxies"`
	}
	sub := subscription{Format: "Clash YAML", ETag: etag, Digest: digest, Quota: quota}
	if bytes.Contains(body, []byte("proxies")) {
		_ = yaml.Unmarshal(body, &doc)
	}
	if len(doc.Proxies) == 0 {
		if bytes.Contains(body, []byte("proxy-providers:")) {
			return fail("订阅仅引用了外部节点列表，请选择包含节点的 Clash 或通用订阅。")
		}
		sub.Format = "通用订阅"
		doc.Proxies, _ = convert.ConvertsV2Ray(body)
	}
	if len(doc.Proxies) > maxNodes {
		return fail("单份订阅最多支持 1024 个节点。")
	}
	for _, raw := range doc.Proxies {
		name, ok := normalize(raw, len(sub.Nodes))
		if !ok {
			sub.Skipped++
			continue
		}
		sub.Names = append(sub.Names, name)
		sub.Nodes = append(sub.Nodes, raw)
	}
	if len(sub.Nodes) == 0 {
		return fail("未识别到可用节点。请检查链接是否返回 Clash 或通用订阅。")
	}
	sub.policies(doc.Groups, doc.Rules)
	return encoded(sub)
}

// Never apply a remote document as the core's config. Only supported outbound
// nodes cross this boundary. Local listeners, providers, file paths, routing,
// scripts and the external controller are always under app control.
func normalize(n node, i int) (name string, ok bool) {
	defer func() {
		if recover() != nil {
			ok = false
		}
	}()
	kind, _ := n["type"].(string)
	kind = strings.ToLower(kind)
	switch kind {
	case "ss", "ssr", "vmess", "vless", "trojan", "hysteria", "hysteria2", "tuic", "http", "socks5", "wireguard", "anytls", "mieru", "snell":
	default:
		return "", false
	}
	host, _ := n["server"].(string)
	if strings.TrimSpace(host) == "" || len(host) > 512 || !safeOptions(n, 0) {
		return "", false
	}
	name, _ = n["name"].(string)
	name = strings.TrimSpace(strings.Map(func(r rune) rune {
		if unicode.IsControl(r) || unicode.Is(unicode.Cf, r) {
			return -1
		}
		return r
	}, name))
	if name == "" {
		name = fmt.Sprintf("节点 %d", i+1)
	}
	if runes := []rune(name); len(runes) > 100 {
		name = string(runes[:100])
	}
	n["type"] = kind
	n["name"] = fmt.Sprintf("P%d", i)
	for _, k := range []string{"dialer-proxy", "interface-name", "routing-mark", "ip-version", "provider-name", "smux-opts"} {
		delete(n, k)
	}
	p, e := adapter.ParseProxy(n)
	if e != nil {
		return "", false
	}
	p.Close()
	return name, true
}
func safeOptions(value any, depth int) bool {
	if depth > 12 {
		return false
	}
	switch v := value.(type) {
	case map[string]any:
		for k, x := range v {
			switch strings.ToLower(k) {
			case "ca", "ca-str", "certificate", "private-key-file", "client-cert", "client-key", "ca-file", "certificate-file", "client-certificate", "client-private-key", "ech-opts-file", "hosts-file", "external-controller":
				return false
			}
			if !safeOptions(x, depth+1) {
				return false
			}
		}
	case []any:
		for _, x := range v {
			if !safeOptions(x, depth+1) {
				return false
			}
		}
	case string:
		return len(v) < 128*1024
	case int, uint64, int64, bool, float64, nil:
	default:
		return false
	}
	return true
}
