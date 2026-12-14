// SPDX-License-Identifier: GPL-3.0-or-later
package bridge

import (
	"github.com/metacubex/mihomo/config"
	singtun "github.com/metacubex/mihomo/listener/sing_tun"
	"github.com/metacubex/mihomo/tunnel"
	"golang.org/x/sys/unix"
	"io"
)

func openTunnel(cfg *config.Config, fd int) (io.Closer, error) {
	// sing-tun owns its file. Keep the Android ParcelFileDescriptor separate.
	duplicate, err := unix.Dup(fd)
	if err != nil {
		return nil, err
	}
	unix.CloseOnExec(duplicate)
	opt := cfg.General.Tun
	opt.FileDescriptor = duplicate
	opt.Enable = true
	listener, err := singtun.New(opt, tunnel.Tunnel)
	if err != nil {
		return nil, err
	}
	return listener, nil
}
