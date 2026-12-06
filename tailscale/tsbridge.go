// This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
//
// This program is free software: you can redistribute it and/or modify it under the terms of the
// GNU General Public License as published by the Free Software Foundation, either version 3 of the
// License, or (at your option) any later version. See the LICENSE file for details.

// Package tsbridge runs an optional, app-private Tailscale node inside the Lyrion app.
//
// It uses tsnet: a complete Tailscale node with its own userspace network stack. It does not use
// Android's VpnService, so it never takes the phone's VPN slot and runs next to the official
// Tailscale app (or any other VPN). Only connections the app makes through [Forward] use it.
//
// The API is kept to types gomobile can bind (strings, ints, errors, interfaces).
package tsbridge

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net"
	"net/netip"
	"os"
	"strconv"
	"strings"
	"sync"
	"time"

	"tailscale.com/client/local"
	"tailscale.com/ipn"
	"tailscale.com/net/netmon"
	"tailscale.com/tsnet"

	// DNS without /etc/resolv.conf, as on Android.
	_ "tailscale.com/feature/androiddns"
)

// Logger receives the node's log lines; the app feeds them to its own log for bug reports.
type Logger interface {
	Log(line string)
}

// InterfaceSource lists the phone's network interfaces, one per line:
//
//	name index mtu flags addr/prefix [addr/prefix ...]
//
// where flags is a comma-separated subset of up, loopback, multicast, p2p, broadcast.
// Android denies apps the netlink socket Go's net.Interfaces needs, so the app supplies the
// list from Java's NetworkInterface, as the official Tailscale app does. The app leaves out VPN
// interfaces (such as the official Tailscale app's tun0) so they are never used as endpoints.
type InterfaceSource interface {
	Interfaces() string
}

var (
	mu       sync.Mutex
	srv      *tsnet.Server
	forwards = map[string]net.Listener{}
)

// SetInterfaceSource registers the interface lister. Call it once, before [Start].
func SetInterfaceSource(src InterfaceSource) {
	netmon.RegisterInterfaceGetter(func() ([]netmon.Interface, error) {
		return parseInterfaces(src.Interfaces())
	})
}

// Start brings the node up in the background; it returns at once. State is kept in dir, so a
// signed-in node stays signed in. controlURL is empty for Tailscale, or a Headscale URL.
// When the node needs a login, [Status] reports an authUrl to open in a browser.
func Start(dir, hostname, controlURL string, logger Logger) error {
	mu.Lock()
	defer mu.Unlock()
	if srv != nil {
		return nil
	}
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return err
	}
	logf := func(format string, args ...any) {
		if logger != nil {
			logger.Log(fmt.Sprintf(format, args...))
		}
	}
	s := &tsnet.Server{
		Dir:        dir,
		Hostname:   hostname,
		ControlURL: controlURL,
		UserLogf:   logf,
		// The node's own verbose log is dropped; UserLogf carries what matters.
		Logf: func(string, ...any) {},
	}
	if err := s.Start(); err != nil {
		return err
	}
	srv = s
	return nil
}

// Stop shuts the node down and closes every forwarder. The login is kept on disk.
func Stop() {
	mu.Lock()
	defer mu.Unlock()
	stopLocked()
}

func stopLocked() {
	for k, l := range forwards {
		l.Close()
		delete(forwards, k)
	}
	if srv != nil {
		srv.Close()
		srv = nil
	}
}

// Logout signs the node out of the tailnet, stops it and deletes its state in dir.
func Logout(dir string) error {
	mu.Lock()
	defer mu.Unlock()
	var err error
	if srv != nil {
		if lc, e := srv.LocalClient(); e == nil {
			ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
			err = lc.Logout(ctx)
			cancel()
		}
	}
	stopLocked()
	if e := os.RemoveAll(dir); e != nil && err == nil {
		err = e
	}
	return err
}

// Login asks for a fresh interactive login, for a node whose key expired or was signed out.
func Login() error {
	lc, err := localClient()
	if err != nil {
		return err
	}
	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	return lc.StartLoginInteractive(ctx)
}

// SetHostname renames the running node in the tailnet, e.g. after the player was renamed.
// The next [Start] uses its own hostname argument, so the app passes the new name there too.
// A machine renamed by hand in the admin console keeps that name: control then ignores this.
func SetHostname(hostname string) error {
	lc, err := localClient()
	if err != nil {
		return err
	}
	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	_, err = lc.EditPrefs(ctx, &ipn.MaskedPrefs{
		Prefs:       ipn.Prefs{Hostname: hostname},
		HostnameSet: true,
	})
	return err
}

type peer struct {
	Name    string   `json:"name"`
	DNSName string   `json:"dnsName"`
	IPs     []string `json:"ips"`
	OS      string   `json:"os"`
	Online  bool     `json:"online"`
}

type status struct {
	State   string `json:"state"`
	AuthURL string `json:"authUrl,omitempty"`
	Self    *peer  `json:"self,omitempty"`
	Tailnet string `json:"tailnet,omitempty"`
	Peers   []peer `json:"peers"`
	Error   string `json:"error,omitempty"`
}

// Status reports the node as JSON: state (NoState, NeedsLogin, NeedsMachineAuth, Starting,
// Running, Stopped, or Off when not started), authUrl while a login is needed, this node and its
// peers (for picking the server).
func Status() string {
	st := status{State: "Off", Peers: []peer{}}
	lc, err := localClient()
	if err == nil {
		ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		s, e := lc.Status(ctx)
		cancel()
		if e != nil {
			st.State = "Starting"
			st.Error = e.Error()
		} else {
			st.State = s.BackendState
			st.AuthURL = s.AuthURL
			if s.CurrentTailnet != nil {
				st.Tailnet = s.CurrentTailnet.Name
			}
			if s.Self != nil {
				p := toPeer(s.Self.HostName, s.Self.DNSName, s.Self.TailscaleIPs, s.Self.OS, s.Self.Online)
				st.Self = &p
			}
			for _, ps := range s.Peer {
				st.Peers = append(st.Peers, toPeer(ps.HostName, ps.DNSName, ps.TailscaleIPs, ps.OS, ps.Online))
			}
		}
	}
	b, _ := json.Marshal(st)
	return string(b)
}

func toPeer(host, dns string, ips []netip.Addr, os string, online bool) peer {
	p := peer{Name: host, DNSName: strings.TrimSuffix(dns, "."), OS: os, Online: online, IPs: []string{}}
	for _, ip := range ips {
		p.IPs = append(p.IPs, ip.String())
	}
	return p
}

// Forward makes target ("host:port" on the tailnet) reachable at 127.0.0.1 on the returned port,
// so every part of the app (HTTP, CometD, SlimProto, audio stream, WebView) can use it unchanged.
// The same target gets the same port while the node runs.
func Forward(target string) (int, error) {
	mu.Lock()
	defer mu.Unlock()
	if srv == nil {
		return 0, errors.New("Tailscale is not running")
	}
	if l, ok := forwards[target]; ok {
		return l.Addr().(*net.TCPAddr).Port, nil
	}
	if _, _, err := net.SplitHostPort(target); err != nil {
		return 0, err
	}
	l, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		return 0, err
	}
	forwards[target] = l
	go serve(srv, l, target)
	return l.Addr().(*net.TCPAddr).Port, nil
}

func serve(s *tsnet.Server, l net.Listener, target string) {
	for {
		c, err := l.Accept()
		if err != nil {
			return
		}
		go func() {
			defer c.Close()
			ctx, cancel := context.WithTimeout(context.Background(), 20*time.Second)
			r, err := s.Dial(ctx, "tcp", target)
			cancel()
			if err != nil {
				return
			}
			defer r.Close()
			pipe(c, r)
		}()
	}
}

// pipe copies both ways, passing on half-closes so HTTP/1.0 streams end cleanly.
func pipe(a, b net.Conn) {
	done := make(chan struct{}, 2)
	cp := func(dst, src net.Conn) {
		io.Copy(dst, src)
		if cw, ok := dst.(interface{ CloseWrite() error }); ok {
			cw.CloseWrite()
		} else {
			dst.Close()
		}
		done <- struct{}{}
	}
	go cp(a, b)
	go cp(b, a)
	<-done
	<-done
}

func localClient() (*local.Client, error) {
	mu.Lock()
	s := srv
	mu.Unlock()
	if s == nil {
		return nil, errors.New("Tailscale is not running")
	}
	return s.LocalClient()
}

// parseInterfaces reads the format described at [InterfaceSource].
func parseInterfaces(text string) ([]netmon.Interface, error) {
	var out []netmon.Interface
	for _, line := range strings.Split(text, "\n") {
		f := strings.Fields(line)
		if len(f) < 4 {
			continue
		}
		index, err1 := strconv.Atoi(f[1])
		mtu, err2 := strconv.Atoi(f[2])
		if err1 != nil || err2 != nil {
			continue
		}
		var flags net.Flags
		for _, fl := range strings.Split(f[3], ",") {
			switch fl {
			case "up":
				flags |= net.FlagUp | net.FlagRunning
			case "loopback":
				flags |= net.FlagLoopback
			case "multicast":
				flags |= net.FlagMulticast
			case "p2p":
				flags |= net.FlagPointToPoint
			case "broadcast":
				flags |= net.FlagBroadcast
			}
		}
		addrs := []net.Addr{}
		for _, a := range f[4:] {
			if _, ipnet, err := net.ParseCIDR(a); err == nil {
				ip, _, _ := net.ParseCIDR(a)
				addrs = append(addrs, &net.IPNet{IP: ip, Mask: ipnet.Mask})
			}
		}
		out = append(out, netmon.Interface{
			Interface: &net.Interface{Index: index, MTU: mtu, Name: f[0], Flags: flags},
			AltAddrs:  addrs,
		})
	}
	return out, nil
}

// NetworkChanged tells the node the phone's network changed (Wi-Fi to mobile data, a VPN going
// up or down). defaultInterface is the new default network's interface name, or "" when there is
// none. Android gives apps no netlink events, so without this the node would not notice.
func NetworkChanged(defaultInterface string) {
	setDefaultInterface(defaultInterface)
	mu.Lock()
	s := srv
	mu.Unlock()
	if s == nil {
		return
	}
	if nm, ok := s.Sys().NetMon.GetOK(); ok {
		nm.InjectEvent()
	}
}
