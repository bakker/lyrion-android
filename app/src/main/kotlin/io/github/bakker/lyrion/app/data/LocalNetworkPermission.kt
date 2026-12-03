/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * Android 17 (API 37) blocks local network traffic, including the UDP broadcast that LMS discovery
 * uses, for apps that target it unless the user grants this runtime permission ("Nearby devices").
 * Without it every discovery send fails with EPERM.
 */
object LocalNetworkPermission {
    const val NAME = "android.permission.ACCESS_LOCAL_NETWORK"
    private const val ENFORCED_FROM_SDK = 37

    fun isMissing(context: Context): Boolean =
        Build.VERSION.SDK_INT >= ENFORCED_FROM_SDK &&
            context.checkSelfPermission(NAME) != PackageManager.PERMISSION_GRANTED
}
