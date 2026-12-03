/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import io.github.bakker.lyrion.app.BuildConfig
import io.github.bakker.lyrion.core.diagnostics.EnvironmentInfo
import io.github.bakker.lyrion.core.model.ServerStatus

object EnvironmentCollector {
    fun collect(context: Context, status: ServerStatus?): EnvironmentInfo = EnvironmentInfo(
        appVersion = BuildConfig.VERSION_NAME,
        buildType = when {
            BuildConfig.DEBUG -> "debug"
            BuildConfig.IS_PRERELEASE -> "beta"
            else -> "release"
        },
        androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        device = "${Build.MANUFACTURER} ${Build.MODEL}",
        serverVersion = status?.version,
        playerModels = status?.players.orEmpty().mapNotNull { it.modelName ?: it.model }.distinct(),
        connection = connectionType(context),
        build = buildIdentity(),
    )

    /** CI run and a link to the exact commit, so a report can be traced to its build. */
    private fun buildIdentity(): String? {
        val commit = BuildConfig.GIT_COMMIT
        if (commit.isEmpty()) return "local build"
        val run = BuildConfig.CI_RUN_NUMBER.takeIf { it.isNotEmpty() }?.let { "CI run #$it, " }.orEmpty()
        return "${run}commit [${commit.take(7)}](https://github.com/${BuildConfig.ISSUE_REPO}/commit/$commit)"
    }

    private fun connectionType(context: Context): String? {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return "offline"
        return buildList {
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) add("Wi-Fi")
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) add("mobile data")
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) add("Ethernet")
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) add("VPN")
        }.joinToString(" + ").ifEmpty { "other" }
    }
}
