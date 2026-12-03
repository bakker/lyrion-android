/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * Ported from Squeeze Client (de.maniac103.squeezeclient.service.localplayer),
 * Copyright (c) 2025 Danny Baumann, GPL-3.0-or-later. Changes: package name only.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.localplayer

import android.media.AudioTrack
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioOutput
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.media3.exoplayer.audio.AudioTrackAudioOutput
import androidx.media3.exoplayer.audio.AudioTrackAudioOutputProvider
import androidx.media3.exoplayer.audio.ForwardingAudioOutputProvider

@OptIn(UnstableApi::class)
class LocalPlayerAudioOutputProvider(provider: AudioTrackAudioOutputProvider) :
    ForwardingAudioOutputProvider(provider) {
    var latestAudioTrack: AudioTrack? = null
        private set

    override fun getAudioOutput(config: AudioOutputProvider.OutputConfig): AudioOutput {
        val output = super.getAudioOutput(config)
        latestAudioTrack = (output as? AudioTrackAudioOutput)?.audioTrack
        return output
    }
}
