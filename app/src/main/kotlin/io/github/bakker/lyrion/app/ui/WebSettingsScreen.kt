/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.bakker.lyrion.app.ui

import android.annotation.SuppressLint
import android.webkit.HttpAuthHandler
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * LMS's own settings pages (Default skin) inside the app, signed in with the server login.
 * Back steps back through the pages first.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebSettingsScreen(state: UiState, vm: MainViewModel) {
    val page = state.webSettings ?: return
    val server = state.server
    var webView by remember { mutableStateOf<WebView?>(null) }
    var forbidden by remember(page.url) { mutableStateOf(false) }
    val back = {
        val view = webView
        if (!forbidden && view != null && view.canGoBack()) view.goBack() else vm.closeWebSettings()
    }
    BackHandler(onBack = back)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(page.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { TextButton(onClick = back) { Text("Back") } },
                actions = { TextButton(onClick = vm::closeWebSettings) { Text("Done") } },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            if (forbidden) {
                ForbiddenHelp(server?.host)
            } else {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        WebView(context).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            webViewClient = object : WebViewClient() {
                                override fun onReceivedHttpAuthRequest(
                                    view: WebView,
                                    handler: HttpAuthHandler,
                                    host: String?,
                                    realm: String?,
                                ) {
                                    val user = server?.username
                                    if (!user.isNullOrEmpty()) {
                                        handler.proceed(user, server.password.orEmpty())
                                    } else {
                                        handler.cancel()
                                    }
                                }

                                override fun onReceivedHttpError(
                                    view: WebView,
                                    request: WebResourceRequest,
                                    errorResponse: WebResourceResponse,
                                ) {
                                    if (request.isForMainFrame && errorResponse.statusCode == 403) forbidden = true
                                }

                                // Links stay inside this view; LMS's pages only link to themselves.
                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = false
                            }
                            loadUrl(page.url)
                            webView = this
                        }
                    },
                    onRelease = { it.destroy() },
                )
            }
        }
    }
}

@Composable
private fun ForbiddenHelp(host: String?) {
    Column(Modifier.padding(24.dp).verticalScroll(rememberScrollState())) {
        Text("LMS refused to show its settings (403)", style = MaterialTheme.typography.titleLarge)
        Text(
            "LMS only shows its settings pages to devices on its own network, unless a login is required. " +
                "Over Tailscale or another VPN the phone counts as outside, so ${host ?: "the server"} answers 403. " +
                "lms-material gets the same answer.",
            Modifier.padding(top = 12.dp),
        )
        Text("To use these pages away from home, do one of these once, from your home network:", Modifier.padding(top = 12.dp))
        Text(
            "• Turn on password protection: Server settings › Security › Password protection. " +
                "Then enter the same login in this app.\n" +
                "• Or switch off \"Protect settings pages\" on the same Security page.",
            Modifier.padding(top = 8.dp),
        )
        Text(
            "The player settings on the previous screen keep working over Tailscale either way.",
            Modifier.padding(top = 12.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
