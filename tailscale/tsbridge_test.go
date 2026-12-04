package tsbridge

import "testing"

func TestParseInterfaces(t *testing.T) {
	got, err := parseInterfaces("wlan0 30 1500 up,broadcast,multicast 192.168.1.20/24 fe80::1/64\nbad line\nlo 1 65536 up,loopback 127.0.0.1/8\n")
	if err != nil {
		t.Fatal(err)
	}
	if len(got) != 2 {
		t.Fatalf("got %d interfaces, want 2", len(got))
	}
	w := got[0]
	if w.Name != "wlan0" || w.Index != 30 || w.MTU != 1500 || !w.IsUp() || len(w.AltAddrs) != 2 {
		t.Fatalf("unexpected wlan0: %+v %v", w.Interface, w.AltAddrs)
	}
	if w.AltAddrs[0].String() != "192.168.1.20/24" {
		t.Fatalf("addr = %s", w.AltAddrs[0])
	}
	if !got[1].IsLoopback() {
		t.Fatal("lo should be loopback")
	}
}

func TestStatusWhenOff(t *testing.T) {
	if got := Status(); got != `{"state":"Off","peers":[]}` {
		t.Fatalf("Status() = %s", got)
	}
	if _, err := Forward("100.64.0.1:9000"); err == nil {
		t.Fatal("Forward should fail while stopped")
	}
}
