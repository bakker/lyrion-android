# Branding

**Name:** LYRAA (say "lyra"; the second A is silent), suggested by the Lyrion community. The name
lives in one place, `app_name` in `app/src/main/res/values/strings.xml`; the launcher label, the
local player's default name and model name in LMS, and bug report subjects all read it from there.
The application ID is `io.github.bakker.lyraa` (`.debug` added for debug builds); the Kotlin
packages keep the `io.github.bakker.lyrion` namespace, which users never see.

**Icon:** a lyre, the instrument the name comes from, drawn in Lyrion's own colours: the logo's
pale green on its black tile. `tools/branding/lyre_icon.py` writes every icon drawable from one
drawing on the 108dp adaptive-icon grid:

| File | Used for |
|---|---|
| `ic_launcher_foreground.xml`, `ic_launcher_background.xml` | Adaptive launcher icon (all launcher shapes), splash screen |
| `ic_launcher_monochrome.xml` | Themed icons (Android 13+) |
| `ic_stat_lyraa.xml`, `media3_notification_small_icon.xml` | Status bar: local player and playback notifications |

Change the drawing in the script and run `python3 tools/branding/lyre_icon.py app/src/main/res`.

**Colours** come from Lyrion itself: the logo (lyrion.org) is `#E3FDC4` on black, and
lms-material's "Lyrion" colour uses `#E3FDC4` in its dark theme and `#589E81` in its light one.

| Role | Dark theme | Light theme |
|---|---|---|
| Primary | `#E3FDC4` | `#3B8166` |
| On primary | `#22360F` | `#FFFFFF` |
| Background | `#0D0F0A` | `#F7FAF6` |

The other Material 3 roles are the tonal palette for those seeds (material-color-utilities, tonal
spot). Light primary is one step darker than lms-material's `#589E81` because white text on
`#589E81` only reaches 3.2:1 contrast; `#3B8166` reaches 4.6:1 (WCAG AA). Settings › Appearance ›
"Use wallpaper colours" switches to Android's dynamic colours instead (Android 12+, off by default).
