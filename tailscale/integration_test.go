package tsbridge

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"os"
	"os/exec"
	"path/filepath"
	"regexp"
	"strings"
	"testing"
	"time"

	"tailscale.com/ipn/store/mem"
	"tailscale.com/net/netns"
	"tailscale.com/tailcfg"
	"tailscale.com/tsnet"
	"tailscale.com/tstest/integration"
	"tailscale.com/tstest/integration/testcontrol"
	"tailscale.com/types/logger"
)

// hostInterfaces formats this machine's interfaces the way the Android app does.
type hostInterfaces struct{}

func (hostInterfaces) Interfaces() string {
	ifs, _ := net.Interfaces()
	var b strings.Builder
	for _, i := range ifs {
		var flags []string
		if i.Flags&net.FlagUp != 0 {
			flags = append(flags, "up")
		}
		if i.Flags&net.FlagLoopback != 0 {
			flags = append(flags, "loopback")
		}
		if i.Flags&net.FlagMulticast != 0 {
			flags = append(flags, "multicast")
		}
		addrs, _ := i.Addrs()
		var as []string
		for _, a := range addrs {
			as = append(as, a.String())
		}
		fmt.Fprintf(&b, "%s %d %d %s %s\n", i.Name, i.Index, i.MTU, strings.Join(append(flags, "x"), ","), strings.Join(as, " "))
	}
	return b.String()
}

type testLogger struct{ t *testing.T }

func (l testLogger) Log(line string) { l.t.Log("node: " + line) }

// TestForwardThroughTailnet runs a private control server, a tailnet peer serving HTTP like
// LMS, and the bridge; then fetches from the peer through the bridge's 127.0.0.1 forwarder.
func TestForwardThroughTailnet(t *testing.T) {
	if testing.Short() {
		t.Skip("integration")
	}
	netns.SetEnabled(false)
	derpMap := integration.RunDERPAndSTUN(t, logger.Discard, "127.0.0.1")
	control := &testcontrol.Server{DERPMap: derpMap, DNSConfig: &tailcfg.DNSConfig{Proxied: true}, MagicDNSDomain: "tail-scale.ts.net"}
	control.HTTPTestServer = httptest.NewUnstartedServer(control)
	control.HTTPTestServer.Start()
	t.Cleanup(control.HTTPTestServer.Close)

	ctx, cancel := context.WithTimeout(context.Background(), 60*time.Second)
	defer cancel()

	lms := &tsnet.Server{Dir: t.TempDir(), ControlURL: control.HTTPTestServer.URL, Hostname: "lms", Store: new(mem.Store), Ephemeral: true, Logf: logger.Discard}
	t.Cleanup(func() { lms.Close() })
	st, err := lms.Up(ctx)
	if err != nil {
		t.Fatal(err)
	}
	lmsIP := st.TailscaleIPs[0]
	ln, err := lms.Listen("tcp", ":9000")
	if err != nil {
		t.Fatal(err)
	}
	go http.Serve(ln, http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		io.WriteString(w, "LMS here: "+r.URL.Path)
	}))

	SetInterfaceSource(hostInterfaces{})
	dir := filepath.Join(t.TempDir(), "ts")
	if err := Start(dir, "lyrion-phone", control.HTTPTestServer.URL, testLogger{t}); err != nil {
		t.Fatal(err)
	}
	t.Cleanup(Stop)

	var s status
	for {
		if err := json.Unmarshal([]byte(Status()), &s); err != nil {
			t.Fatal(err)
		}
		if s.State == "Running" {
			break
		}
		if ctx.Err() != nil {
			t.Fatalf("never reached Running; last status %+v", s)
		}
		if s.State == "NeedsLogin" && s.AuthURL != "" {
			// testcontrol completes the login when its auth URL is visited.
			if resp, err := http.Get(s.AuthURL); err == nil {
				resp.Body.Close()
			}
		}
		time.Sleep(200 * time.Millisecond)
	}
	if s.Self == nil || len(s.Self.IPs) == 0 {
		t.Fatalf("no self in status: %+v", s)
	}
	found := false
	for _, p := range s.Peers {
		if p.Name == "lms" {
			found = true
		}
	}
	if !found {
		t.Fatalf("peer lms not listed: %+v", s.Peers)
	}

	port, err := Forward(net.JoinHostPort(lmsIP.String(), "9000"))
	if err != nil {
		t.Fatal(err)
	}
	again, _ := Forward(net.JoinHostPort(lmsIP.String(), "9000"))
	if again != port {
		t.Fatalf("second Forward gave port %d, want %d", again, port)
	}
	var body []byte
	for {
		resp, err := http.Get(fmt.Sprintf("http://127.0.0.1:%d/material/", port))
		if err == nil {
			body, _ = io.ReadAll(resp.Body)
			resp.Body.Close()
			if len(body) > 0 {
				break
			}
		}
		if ctx.Err() != nil {
			t.Fatalf("no answer through forwarder: %v", err)
		}
		time.Sleep(300 * time.Millisecond)
	}
	if string(body) != "LMS here: /material/" {
		t.Fatalf("body = %q", body)
	}

	// Renaming the player renames the machine, as other tailnet members see it.
	if err := SetHostname("keuken"); err != nil {
		t.Fatal(err)
	}
	lmsLC, err := lms.LocalClient()
	if err != nil {
		t.Fatal(err)
	}
	for renamed := false; !renamed; {
		if ps, err := lmsLC.Status(ctx); err == nil {
			for _, p := range ps.Peer {
				renamed = renamed || p.HostName == "keuken"
			}
		}
		if ctx.Err() != nil {
			t.Fatal("peer never saw the new hostname")
		}
		if !renamed {
			time.Sleep(200 * time.Millisecond)
		}
	}

	// Logging out deletes the node's state.
	if err := Logout(dir); err != nil {
		t.Logf("logout: %v", err)
	}
	if _, err := os.Stat(dir); !os.IsNotExist(err) {
		t.Fatalf("state dir still exists: %v", err)
	}
}

// shippedTags reads the feature tags build-aar.sh builds the Android library with.
func shippedTags(t *testing.T) string {
	b, err := os.ReadFile("build-aar.sh")
	if err != nil {
		t.Fatal(err)
	}
	m := regexp.MustCompile(`(?s)TAGS="(.*?)"`).FindSubmatch(b)
	if m == nil {
		t.Fatal("no TAGS in build-aar.sh")
	}
	return strings.NewReplacer("\\\n", "", "\n", "").Replace(string(m[1]))
}

// TestShippedBuild repeats the forwarding check with the bridge built using the same feature
// tags as the Android library, so leaving out a feature the app needs fails here.
func TestShippedBuild(t *testing.T) {
	if testing.Short() {
		t.Skip("integration")
	}
	tags := shippedTags(t)
	bin := filepath.Join(t.TempDir(), "forwardprobe")
	build := exec.Command("go", "build", "-tags", tags, "-o", bin, "./internal/forwardprobe")
	if out, err := build.CombinedOutput(); err != nil {
		t.Fatalf("build with %s: %v\n%s", tags, err, out)
	}

	netns.SetEnabled(false)
	derpMap := integration.RunDERPAndSTUN(t, logger.Discard, "127.0.0.1")
	control := &testcontrol.Server{DERPMap: derpMap, DNSConfig: &tailcfg.DNSConfig{Proxied: true}, MagicDNSDomain: "tail-scale.ts.net"}
	control.HTTPTestServer = httptest.NewUnstartedServer(control)
	control.HTTPTestServer.Start()
	t.Cleanup(control.HTTPTestServer.Close)
	ctx, cancel := context.WithTimeout(context.Background(), 60*time.Second)
	defer cancel()

	lms := &tsnet.Server{Dir: t.TempDir(), ControlURL: control.HTTPTestServer.URL, Hostname: "lms2", Store: new(mem.Store), Ephemeral: true, Logf: logger.Discard}
	t.Cleanup(func() { lms.Close() })
	st, err := lms.Up(ctx)
	if err != nil {
		t.Fatal(err)
	}
	ln, err := lms.Listen("tcp", ":9000")
	if err != nil {
		t.Fatal(err)
	}
	go http.Serve(ln, http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		io.WriteString(w, "LMS here: "+r.URL.Path)
	}))

	var stdout, stderr bytes.Buffer
	probe := exec.CommandContext(ctx, bin, filepath.Join(t.TempDir(), "ts"), control.HTTPTestServer.URL,
		net.JoinHostPort(st.TailscaleIPs[0].String(), "9000"))
	probe.Stdout, probe.Stderr = &stdout, &stderr
	if err := probe.Run(); err != nil {
		t.Fatalf("probe: %v\n%s", err, stderr.String())
	}
	if got := stdout.String(); got != "LMS here: /probe" {
		t.Fatalf("probe printed %q\n%s", got, stderr.String())
	}
}
