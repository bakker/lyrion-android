#!/usr/bin/env python3
# This file is part of Lyrion-android. GPL-3.0-or-later; see LICENSE.
"""Writes LmsIcons.kt: the icons lms-material shows, taken from the same sources it uses, so
LyrAMP's icons match it one for one.

    python3 tools/icons/lms_material_icons.py /path/to/lms-material \\
        app/src/main/kotlin/io/github/bakker/lyrion/app/ui/LmsIcons.kt

lms-material (https://github.com/CDrummond/lms-material, MIT licence) draws two kinds of icon:
  * "icon:" names are Google's Material Icons font (Apache-2.0); this script reads the matching
    24px SVG from https://github.com/google/material-design-icons.
  * "svg:" names are lms-material's own SVGs in MaterialSkin/HTML/material/html/images (MIT,
    many of them based on Material Design Icons by Pictogrammers, Apache-2.0).
Both licences allow the paths to be copied into this GPL-3.0 app; LmsIcons.kt keeps the notices.

To add an icon: find the name lms-material uses for that spot (grep its js/ for the screen),
add it to ICONS below, run the script and use LmsIcons.<Name>.
"""
import re
import sys
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path

GOOGLE = "https://raw.githubusercontent.com/google/material-design-icons/master/src/{}/materialicons/24px.svg"

# Kotlin name -> ("svg", lms-material image name) or ("icon", Google category/name).
ICONS = {
    # My Music categories and section headers (lms-material js/browse-resp.js, browse-functions.js)
    "Artist": ("svg", "artist"),
    "AlbumArtist": ("svg", "role-albumartist"),
    "ArtistPopular": ("svg", "artistpopular"),
    "ArtistNew": ("svg", "artistnew"),
    "ArtistRecent": ("svg", "artistrecent"),
    "Release": ("svg", "release"),
    "DiceRelease": ("svg", "dice-release"),
    "AlbumMulti": ("svg", "album-multi"),
    "ClassicalWork": ("svg", "classical-work"),
    "PopularAlbum": ("svg", "popularalbum"),
    "List": ("icon", "action/list"),
    # Top of Browse: Radio, Favorites, Apps, Extras (js/browse-page.js initItems)
    "RadioTower": ("svg", "radio-tower"),
    "Favorite": ("icon", "action/favorite"),
    "FavoriteBorder": ("icon", "action/favorite_border"),
    "Apps": ("icon", "navigation/apps"),
    "Extension": ("icon", "action/extension"),
    "FolderFavorite": ("svg", "folder-favorite"),
    # Drawer: Manage players and Information (js/navdrawer.js), Information page buttons (js/information.js)
    "PlayerManager": ("svg", "player-manager"),
    "InfoOutline": ("icon", "action/info_outline"),
    "Update": ("svg", "update"),
    "Restart": ("svg", "restart"),
    # My Music from the server's browse modes (js/browse-resp.js parseBrowseModes, icon-mapping.js)
    "RoleAuthor": ("svg", "role-author"),
    "RoleLabel": ("svg", "role-label"),
    "RoleComposer": ("svg", "role-composer"),
    "RoleConductor": ("svg", "role-conductor"),
    "RoleBand": ("svg", "role-band"),
    "LocalLibrary": ("icon", "maps/local_library"),
    "UpdatedMusic": ("svg", "updated-music"),
    "Album": ("icon", "av/album"),
    # A track's menu (js/actions.js)
    "PlayCircleOutline": ("icon", "av/play_circle_outline"),
    "PlayNext": ("svg", "playnext"),
    "PlaylistPlay": ("icon", "av/playlist_play"),
    "AddCircleOutline": ("icon", "content/add_circle_outline"),
    "ReleaseEp": ("svg", "release-ep"),
    "ReleaseSingle": ("svg", "release-single"),
    "ReleaseLive": ("svg", "release-live"),
    "ReleaseBoxset": ("svg", "release-boxset"),
    "ReleaseBestof": ("svg", "release-bestof"),
    "ReleaseSoundtrack": ("svg", "release-soundtrack"),
    "Genre": ("svg", "genre"),
    "DateRange": ("icon", "action/date_range"),
    "FolderPlaylist": ("svg", "folder-playlist"),
    "Folder": ("icon", "file/folder"),
    "Computer": ("icon", "hardware/computer"),
    "ArrowUpward": ("icon", "navigation/arrow_upward"),
    "ArrowDownward": ("icon", "navigation/arrow_downward"),
    "Refresh": ("icon", "navigation/refresh"),
    # Bottom navigation, inactive tabs, and the mini player's other-view button (js/constants.js)
    "LibraryMusicOutline": ("svg", "library-music-outline"),
    "MusicNoteOutline": ("svg", "music-note-outline"),
    "QueueMusicOutline": ("svg", "queue_music_outline"),
    # Repeat and shuffle states, clear queue (js/nowplaying-page.js, js/queue-page.js)
    "RepeatOff": ("svg", "repeat-off"),
    "AllInclusive": ("icon", "places/all_inclusive"),
    "ShuffleOff": ("svg", "shuffle-off"),
    "ShuffleAlbums": ("svg", "shuffle-albums"),
    "QueueClear": ("svg", "queue-clear"),
    # The queue's menu (js/actions.js)
    "CurrentTrack": ("svg", "current-track"),
    "AddStream": ("svg", "add-stream"),
    "SwapHoriz": ("icon", "action/swap_horiz"),
    "Sort": ("icon", "content/sort"),
    "RemoveDuplicates": ("svg", "remove-duplicates"),
    "TextSearch": ("svg", "text-search"),
    "VolumeDown": ("icon", "av/volume_down"),
    # Drawer settings (js/navdrawer.js)
    "AppSettings": ("svg", "app-settings"),
    "UiSettings": ("svg", "ui-settings"),
    "PlayerSettings": ("svg", "player-settings"),
    "ServerSettings": ("svg", "server-settings"),
    # Cover badges: multi-disc and grouped (e.g. classical works) albums, top left (js/browse-page.js)
    "GroupMulti": ("svg", "group-multi"),
    # Service emblems, top right (html/misc/emblems.json; LmsIconMapping.kt has the colours)
    "Spotify": ("svg", "spotify"),
    "Qobuz": ("svg", "qobuz"),
    "Tidal": ("svg", "tidal"),
    "Deezer": ("svg", "deezer"),
    "Bandcamp": ("svg", "bandcamp"),
    "BbcSounds": ("svg", "bbc-sounds"),
    "Pandora": ("svg", "pandora"),
    "Youtube": ("svg", "youtube"),
    "YoutubeMusic": ("svg", "youtube-music"),
    "RadioParadise": ("svg", "radioparadise"),
    "IBroadcast": ("svg", "ibroadcast"),
    "Twitch": ("svg", "twitch"),
    # Player icons by model (html/misc/player-icons.json)
    "Speaker": ("icon", "hardware/speaker"),
    "Radio": ("icon", "av/radio"),
    "CallToAction": ("icon", "av/call_to_action"),
    "TouchApp": ("icon", "action/touch_app"),
    "SpeakerGroup": ("icon", "hardware/speaker_group"),
    "Bluetooth": ("icon", "device/bluetooth"),
    "Android": ("icon", "action/android"),
    "Boom": ("svg", "boom"),
    "Transporter": ("svg", "transporter"),
    "Receiver": ("svg", "recevier"),  # sic: lms-material's file name
    "Amplifier": ("svg", "amplifier"),
    "RaspberryPi": ("svg", "raspberry-pi"),
    "Airplay": ("svg", "airplay"),
    "GoogleChrome": ("svg", "google-chrome"),
    "Dlna": ("svg", "dlna"),
    "Windows": ("svg", "windows"),
    "Linux": ("svg", "linux"),
    "Fedora": ("svg", "fedora"),
    "Ubuntu": ("svg", "ubuntu"),
    "RedHat": ("svg", "redhat"),
    "Suse": ("svg", "suse"),
    "ArchLinux": ("svg", "archlinux"),
    "Apple": ("svg", "apple"),
    "SqueezeliteAndroid": ("svg", "squeezelite-android"),
    "Wiim": ("svg", "wiim"),
    "Osmium": ("svg", "osmium"),
    "Alexa": ("svg", "alexa"),
    "Stream": ("svg", "stream"),
    "Eversolo": ("svg", "eversolo"),
    "HqPlayer": ("svg", "hqplayer"),
    "Platin": ("svg", "platin"),
    # Random Mix (js/browse-functions.js, randommix-dialog.js, browse-resp.js, actions.js "nrm")
    "DiceMultiple": ("svg", "dice-multiple"),
    "DicePlus": ("svg", "dice-plus"),
    "RandomTracks": ("svg", "random-tracks"),
    "RandomReleases": ("svg", "random-releases"),
    "RandomArtists": ("svg", "random-artists"),
    "RandomYear": ("svg", "random-year"),
    "RandomWorks": ("svg", "random-works"),
    # Add to playlist (js/actions.js "addto-playlist")
    "PlaylistAdd": ("icon", "av/playlist_add"),
    # Advanced search (js/actions.js "adv-search")
    "DatabaseSearch": ("svg", "database-search"),
    # Pin to / un-pin from home screen, rename (js/actions.js "pin", "unpin", "rename")
    "Pin": ("svg", "pin"),
    "Unpin": ("svg", "unpin"),
    "Edit": ("icon", "image/edit"),
    # Virtual libraries: Change library, Save as virtual library, remove in the chooser
    # (js/actions.js "vlib", "save-vlib"; js/choice-dialog.js canremove)
    "VirtualLibrary": ("svg", "virtual-library"),
    "LibraryAdd": ("icon", "av/library_add"),
    "Delete": ("icon", "action/delete"),
    # Home button and shortcut (js/browse-page.js, js/navdrawer.js)
    "Home": ("icon", "action/home"),
    # Now Playing: rating stars, and skipping within a track (js/nowplaying-page.js)
    "Star": ("icon", "toggle/star"),
    "StarHalf": ("icon", "toggle/star_half"),
    "StarBorder": ("icon", "toggle/star_border"),
    # The menu of a track, and picking several (js/actions.js, js/browse-page.js)
    "Stars": ("icon", "action/stars"),
    "CheckBox": ("icon", "toggle/check_box"),
    "CheckBoxOutline": ("icon", "toggle/check_box_outline_blank"),
    "ContentCopy": ("icon", "content/content_copy"),
    "RemoveCircleOutline": ("icon", "content/remove_circle_outline"),
    "Cancel": ("icon", "navigation/cancel"),
    "InvertSelect": ("svg", "invert-select"),
    "PlayShuffle": ("svg", "play-shuffle"),
    "Expand": ("svg", "expand"),
    # The menus of an artist, playlist and queue entry (js/actions.js)
    "AddFavorite": ("svg", "add-favorite"),
    "RemoveFavorite": ("svg", "remove-favorite"),
    "DeleteOutline": ("icon", "action/delete_outline"),
    "PlayCircleFilled": ("icon", "av/play_circle_filled"),
    "FormatIndentIncrease": ("icon", "editor/format_indent_increase"),
    "ArrowUpward": ("icon", "navigation/arrow_upward"),
    "ArrowDownward": ("icon", "navigation/arrow_downward"),
    "More": ("svg", "more"),
    "Rewind5": ("svg", "rewind-5"),
    "Rewind10": ("svg", "rewind-10"),
    "Rewind15": ("svg", "rewind-15"),
    "Rewind30": ("svg", "rewind-30"),
    "FastForward5": ("svg", "fast-forward-5"),
    "FastForward10": ("svg", "fast-forward-10"),
    "FastForward15": ("svg", "fast-forward-15"),
    "FastForward30": ("svg", "fast-forward-30"),
    # Interface settings: browse modes, Save as default, Revert to default (js/ui-settings.js)
    "Settings": ("icon", "action/settings"),
    "SaveAlt": ("icon", "content/save_alt"),
    "SettingsBackupRestore": ("icon", "action/settings_backup_restore"),
    # Screensaver (js/screensaver.js)
    "Alarm": ("icon", "action/alarm"),
}

NUM = r"-?(?:\d+\.?\d*|\.\d+)(?:e-?\d+)?"


def tag(el):
    return el.tag.split("}")[-1]


def parse_matrix(tr):
    """An SVG matrix() without rotation or skew, as (scaleX, scaleY, translateX, translateY)."""
    m = re.fullmatch(rf"matrix\(({NUM})[ ,]+({NUM})[ ,]+({NUM})[ ,]+({NUM})[ ,]+({NUM})[ ,]+({NUM})\)", tr.strip())
    if not m or float(m.group(2)) != 0 or float(m.group(3)) != 0:
        raise SystemExit(f"unsupported transform {tr}")
    a, _, _, d, e, f = (float(x) for x in m.groups())
    return a, d, e, f


def compose(outer, inner):
    if outer is None:
        return inner
    if inner is None:
        return outer
    a, d, e, f = outer
    a2, d2, e2, f2 = inner
    return a * a2, d * d2, a * e2 + e, d * f2 + f


def style_of(el, inherited):
    s = dict(inherited)
    for key in ("fill", "stroke", "stroke-width", "stroke-linecap", "fill-rule"):
        if key in el.attrib:
            s[key] = el.attrib[key]
    if "transform" in el.attrib:
        s["transform"] = compose(inherited.get("transform"), parse_matrix(el.attrib["transform"]))
    return s


def layers(el, inherited, out):
    """Flattens the drawing into (path data, style) pairs; only what lms-material's icons use."""
    s = style_of(el, inherited)
    t = tag(el)
    if t == "path":
        out.append((el.attrib["d"], s))
    elif t == "circle":
        cx, cy, r = (float(el.attrib[k]) for k in ("cx", "cy", "r"))
        out.append((f"M{cx - r:g},{cy:g}a{r:g},{r:g} 0 1,0 {2 * r:g},0a{r:g},{r:g} 0 1,0 {-2 * r:g},0z", s))
    elif t == "ellipse":
        cx, cy, rx, ry = (float(el.attrib[k]) for k in ("cx", "cy", "rx", "ry"))
        out.append((f"M{cx - rx:g},{cy:g}a{rx:g},{ry:g} 0 1,0 {2 * rx:g},0a{rx:g},{ry:g} 0 1,0 {-2 * rx:g},0z", s))
    elif t == "rect":
        if s.get("fill") != "none":
            if "rx" in el.attrib or "ry" in el.attrib:
                raise SystemExit(f"unsupported rounded rect in {el.attrib}")
            x, y, w, h = (float(el.attrib.get(k, 0)) for k in ("x", "y", "width", "height"))
            out.append((f"M{x:g},{y:g}h{w:g}v{h:g}h{-w:g}z", s))
    elif t == "polygon":
        points = el.attrib["points"].replace(",", " ").split()
        pairs = [f"{x},{y}" for x, y in zip(points[::2], points[1::2])]
        out.append(("M" + "L".join(pairs) + "z", s))
    elif t in ("svg", "g"):
        for child in el:
            layers(child, s, out)
    elif t not in ("metadata", "title", "defs", "desc"):
        raise SystemExit(f"unsupported element <{t}>")


def kotlin_layer(d, s):
    d = re.sub(r"\s+", " ", d.strip())
    if d.replace(" ", "") in ("M0 0h24v24H0z", "M0 0h24v24H0V0z", "M0,0h24v24H0V0z", "M0,0h24v24H0z"):
        return None  # Google's invisible bounding box
    fill = s.get("fill", "#000") != "none"
    stroke = s.get("stroke", "none") not in ("none",)
    if not fill and not stroke:
        return None
    args = [f'"{d}"']
    if not fill:
        args.append("fill = false")
    if stroke:
        args.append(f"stroke = {float(s.get('stroke-width', '1')):g}f")
        if s.get("stroke-linecap") == "round":
            args.append("roundCap = true")
    if s.get("fill-rule") == "evenodd":
        args.append("evenOdd = true")
    tr = s.get("transform")
    if tr:
        a, dd, e, f = tr
        args.append(f"transform = floatArrayOf({a:g}f, {dd:g}f, {e:g}f, {f:g}f)")
    return "p(" + ", ".join(args) + ")"


def load(kind, name, lms):
    if kind == "svg":
        text = (lms / "MaterialSkin/HTML/material/html/images" / f"{name}.svg").read_text()
    else:
        with urllib.request.urlopen(GOOGLE.format(name)) as r:
            text = r.read().decode()
    root = ET.fromstring(text)
    vb = root.attrib.get("viewBox")
    start = {}
    if vb:
        x, y, w, h = (float(v) for v in vb.replace(",", " ").split())
        if x or y:
            # e.g. Google's newer 0 -960 960 960 drawings: move them into the viewport.
            start["transform"] = (1.0, 1.0, -x, -y)
    else:
        w, h = float(root.attrib.get("width", 24)), float(root.attrib.get("height", 24))
    out = []
    layers(root, start, out)
    parts = [k for k in (kotlin_layer(d, s) for d, s in out) if k]
    return w, h, parts


def main(lms_dir, target):
    lms = Path(lms_dir)
    body = []
    for kname, (kind, name) in ICONS.items():
        w, h, parts = load(kind, name, lms)
        src = f"lms-material {name}.svg" if kind == "svg" else f"Material Icons {name.split('/')[-1]}"
        joined = ",\n        ".join(parts)
        body.append(f"    /** {src} */\n    val {kname} = icon(\"{kname}\", {w:g}f, {h:g}f,\n        {joined},\n    )\n")
    Path(target).write_text(HEADER + "\n".join(body) + FOOTER)


HEADER = '''/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

// Written by tools/icons/lms_material_icons.py; edit that, not this file.

package io.github.bakker.lyrion.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * The icons lms-material shows, for the same places, so LyrAMP looks like it (Bart's rule).
 *
 * Sources and licences:
 *  - "lms-material x.svg": Craig Drummond's lms-material, MIT licence,
 *    Copyright (c) 2017 Craig Drummond <craig.p.drummond@gmail.com>. Many of those drawings are
 *    based on Material Design Icons by Pictogrammers (Apache-2.0).
 *  - "Material Icons x": Google's Material Icons, Apache-2.0, the font lms-material uses.
 */
object LmsIcons {
'''

FOOTER = '''
    private class Layer(
        val path: String,
        val fill: Boolean = true,
        val stroke: Float = 0f,
        val roundCap: Boolean = false,
        val evenOdd: Boolean = false,
        /** scaleX, scaleY, translateX, translateY, from an SVG matrix(). */
        val transform: FloatArray? = null,
    )

    private fun p(
        path: String,
        fill: Boolean = true,
        stroke: Float = 0f,
        roundCap: Boolean = false,
        evenOdd: Boolean = false,
        transform: FloatArray? = null,
    ) = Layer(path, fill, stroke, roundCap, evenOdd, transform)

    private fun icon(name: String, width: Float, height: Float, vararg layers: Layer): ImageVector {
        val builder = ImageVector.Builder(name, 24.dp, 24.dp, width, height)
        for (layer in layers) {
            val t = layer.transform
            if (t != null) builder.addGroup(scaleX = t[0], scaleY = t[1], translationX = t[2], translationY = t[3])
            builder.addPath(
                PathParser().parsePathString(layer.path).toNodes(),
                pathFillType = if (layer.evenOdd) PathFillType.EvenOdd else PathFillType.NonZero,
                fill = if (layer.fill) SolidColor(Color.Black) else null,
                stroke = if (layer.stroke > 0f) SolidColor(Color.Black) else null,
                strokeLineWidth = layer.stroke,
                strokeLineCap = if (layer.roundCap) StrokeCap.Round else StrokeCap.Butt,
            )
            if (t != null) builder.clearGroup()
        }
        return builder.build()
    }
}
'''

if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2])
