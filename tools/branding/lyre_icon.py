#!/usr/bin/env python3
# This file is part of Lyrion-android. GPL-3.0-or-later; see LICENSE.
"""Writes LyrAMP's icon drawables from one lyre drawing on Android's 108x108 adaptive-icon grid:
launcher foreground and background, the monochrome (themed) icon and the 24dp notification icon.

    python3 tools/branding/lyre_icon.py app/src/main/res

See docs/branding.md for the colours and the reasoning.
"""
import re
import sys

GREEN = "#E3FDC4"  # Lyrion's logo green, lms-material's dark "Lyrion" colour
WHITE = "#FFFFFF"  # monochrome and notification icons: Android tints these itself

# Left arm from the sound box up to the curled horn tip; the right arm is its mirror image.
ARM = "M44.5,70 C35,64 29.5,54 32.5,45 C35,38 40,35.5 39,29.5 C38.4,26.2 35.2,24.6 32.6,26"
YOKE = "M35,35.5 L73,35.5"  # the crossbar, a little wider than the arms
BOWL = "M39.5,67 L68.5,67 C68.5,74.5 62.5,78.5 54,78.5 C45.5,78.5 39.5,74.5 39.5,67 Z"
STRING_TOP, STRING_BOTTOM = 35.5, 67
STRINGS = [45.5, 49.75, 54, 58.25, 62.5]
ARM_W, YOKE_W, STRING_W = 4.6, 4.2, 1.9

# Launcher: shrink around the centre so the whole lyre sits inside the 66dp safe zone, which
# every launcher mask (circle, squircle, rounded square) leaves visible.
LAUNCHER_GROUP = 'android:pivotX="54" android:pivotY="54" android:scaleX="0.84" android:scaleY="0.84" android:translateY="2"'
# Notification: the lyre spans about x 30-78, y 24-79; fit it in 24dp with fewer, thicker strings.
NOTIFICATION_GROUP = 'android:scaleX="0.38" android:scaleY="0.38" android:translateX="-8.52" android:translateY="-7.57"'

HEADER = """<?xml version="1.0" encoding="utf-8"?>
<!-- LyrAMP's lyre, written by tools/branding/lyre_icon.py; edit that, not this file. -->
"""


def mirror(path: str) -> str:
    """Mirrors an absolute path (commands followed by x,y pairs) around x = 54."""
    def flip(m):
        return f"{108 - float(m.group(1)):g},{m.group(2)}"
    return re.sub(r"(-?\d+\.?\d*),(-?\d+\.?\d*)", flip, path)


def stroke(d: str, color: str, width: float) -> str:
    return f"""        <path
            android:pathData="{d}"
            android:strokeColor="{color}"
            android:strokeWidth="{width:g}"
            android:strokeLineCap="round"
            android:strokeLineJoin="round" />"""


def lyre(color: str, strings, arm_w=ARM_W, yoke_w=YOKE_W, string_w=STRING_W) -> str:
    parts = [stroke(f"M{x:g},{STRING_TOP:g} L{x:g},{STRING_BOTTOM:g}", color, string_w) for x in strings]
    parts += [stroke(ARM, color, arm_w), stroke(mirror(ARM), color, arm_w), stroke(YOKE, color, yoke_w)]
    parts.append(f"""        <path
            android:pathData="{BOWL}"
            android:fillColor="{color}" />""")
    return "\n".join(parts)


def vector(size: int, viewport: int, group: str, body: str) -> str:
    return HEADER + f"""<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="{size}dp"
    android:height="{size}dp"
    android:viewportWidth="{viewport}"
    android:viewportHeight="{viewport}">
    <group {group}>
{body}
    </group>
</vector>
"""


BACKGROUND = HEADER + """<!-- Black with a slight lift towards the bottom, like the Lyrion logo's tile. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <path android:pathData="M0,0h108v108h-108z">
        <aapt:attr name="android:fillColor">
            <gradient
                android:type="linear"
                android:startX="54"
                android:startY="0"
                android:endX="54"
                android:endY="108"
                android:startColor="#FF000000"
                android:endColor="#FF1E1E1E" />
        </aapt:attr>
    </path>
</vector>
"""


def main(res: str) -> None:
    notification = vector(24, 24, NOTIFICATION_GROUP, lyre(WHITE, STRINGS[1:4], 5.2, 4.8, 2.8))
    files = {
        "ic_launcher_background.xml": BACKGROUND,
        "ic_launcher_foreground.xml": vector(108, 108, LAUNCHER_GROUP, lyre(GREEN, STRINGS)),
        "ic_launcher_monochrome.xml": vector(108, 108, LAUNCHER_GROUP, lyre(WHITE, STRINGS)),
        "ic_stat_lyramp.xml": notification,
        # Overrides Media3's default small icon in the playback notification.
        "media3_notification_small_icon.xml": notification,
    }
    for name, text in files.items():
        with open(f"{res}/drawable/{name}", "w") as f:
            f.write(text)


if __name__ == "__main__":
    main(sys.argv[1])
