package bridge

import (
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

func TestSubscriptionQuotaOnRefresh(t *testing.T) {
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Subscription-Userinfo", "upload=10; download=20; total=200; expire=1800000000")
		w.Header().Set("ETag", "v1")
		if r.Header.Get("If-None-Match") == "v1" {
			w.WriteHeader(304)
			return
		}
		w.Write([]byte("proxies: [{type: socks5, name: Test, server: localhost, port: 1080}]"))
	}))
	defer server.Close()
	sub, ok := readProfile(Fetch(server.URL))
	if !ok || sub.Quota["total"] != 200 || sub.Quota["download"] != 20 {
		t.Fatal("missing quota")
	}
	cached := Update(server.URL, sub.ETag, sub.Digest)
	if !strings.Contains(cached, "unchanged") || !strings.Contains(cached, "1800000000") {
		t.Fatal("cached response lost metadata")
	}
}
