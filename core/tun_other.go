//go:build !android

package bridge

import (
	"errors"
	"github.com/metacubex/mihomo/config"
	"io"
)

func openTunnel(*config.Config, int) (io.Closer, error) {
	return nil, errors.New("no VPN descriptor on this platform")
}
