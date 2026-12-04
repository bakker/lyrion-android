// This file is part of Lyrion-android. GPL-3.0-or-later; see the LICENSE file.

package tsbridge

import "tailscale.com/net/netmon"

func setDefaultInterface(name string) { netmon.UpdateLastKnownDefaultRouteInterface(name) }
