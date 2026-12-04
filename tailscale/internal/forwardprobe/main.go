// This file is part of Lyrion-android. GPL-3.0-or-later; see the LICENSE file.

// Command forwardprobe drives the bridge the way the app does, so the integration test can run
// it built with the same feature tags as the shipped library: start, log in, forward, fetch.
package main

import (
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"os"
	"time"

	tsbridge "github.com/bakker/lyrion-android/tailscale"
)

type logger struct{}

func (logger) Log(line string) { fmt.Fprintln(os.Stderr, "node:", line) }

func main() {
	dir, controlURL, target := os.Args[1], os.Args[2], os.Args[3]
	if err := tsbridge.Start(dir, "lyrion-probe", controlURL, logger{}); err != nil {
		fail(err)
	}
	deadline := time.Now().Add(45 * time.Second)
	for {
		var st struct{ State, AuthURL string }
		json.Unmarshal([]byte(tsbridge.Status()), &st)
		if st.State == "Running" {
			break
		}
		if st.State == "NeedsLogin" && st.AuthURL != "" {
			if r, err := http.Get(st.AuthURL); err == nil {
				r.Body.Close()
			}
		}
		if time.Now().After(deadline) {
			fail(fmt.Errorf("never reached Running: %s", tsbridge.Status()))
		}
		time.Sleep(200 * time.Millisecond)
	}
	tsbridge.NetworkChanged("")
	port, err := tsbridge.Forward(target)
	if err != nil {
		fail(err)
	}
	for {
		r, err := http.Get(fmt.Sprintf("http://127.0.0.1:%d/probe", port))
		if err == nil {
			b, _ := io.ReadAll(r.Body)
			r.Body.Close()
			if len(b) > 0 {
				fmt.Print(string(b))
				tsbridge.Stop()
				return
			}
		}
		if time.Now().After(deadline) {
			fail(fmt.Errorf("no answer through forwarder: %v", err))
		}
		time.Sleep(300 * time.Millisecond)
	}
}

func fail(err error) {
	fmt.Fprintln(os.Stderr, err)
	os.Exit(1)
}
