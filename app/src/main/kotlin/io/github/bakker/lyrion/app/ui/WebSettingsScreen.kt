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
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.webkit.HttpAuthHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.bakker.lyrion.core.rpc.WebSettings
import org.json.JSONObject

/** Where to go once the user has answered the "save changes?" question. */
private enum class Leave { Back, Close }

private const val SAVE_QUESTION = "Some settings were changed. Do you want to save them?"

/**
 * LMS's own settings pages inside the app, dressed the way lms-material dresses them: served
 * through the Material Skin plugin (phone layout and theme), with the app's colours, sliders,
 * collapsible sections and a save prompt added by assets/lms-settings-shell.js. Back steps back
 * through the pages first.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebSettingsScreen(state: UiState, vm: MainViewModel) {
    val page = state.webSettings ?: return
    // The address connections use: direct, or through the built-in Tailscale.
    val server = state.endpoint ?: state.server
    val colors = MaterialTheme.colorScheme
    val shellOptions = remember(colors, page, state.status?.version) {
        shellOptions(colors, if (page.isPlayer) "player" else "server", state.status?.version)
    }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var forbidden by remember(page.url) { mutableStateOf(false) }
    var loadError by remember(page.url) { mutableStateOf<String?>(null) }
    var askSave by remember(page.url) { mutableStateOf<Leave?>(null) }
    // Set while a save started from the question above is loading; done when it has.
    var afterSave by remember(page.url) { mutableStateOf<Pair<Leave, Boolean>?>(null) }

    fun leave(how: Leave, view: WebView? = webView) {
        if (how == Leave.Back && view != null && !forbidden && loadError == null && view.canGoBack()) {
            view.goBack()
        } else {
            vm.closeWebSettings()
        }
    }

    // Like lms-material: leaving a page with unsaved changes asks first.
    fun leaveAsking(how: Leave) {
        val view = webView
        if (view == null || forbidden || loadError != null) return leave(how, view)
        view.evaluateJavascript("window.lyrionModified === true && !!document.forms.settingsForm") { modified ->
            if (modified == "true") askSave = how else leave(how, view)
        }
    }

    BackHandler { leaveAsking(Leave.Back) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(page.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { TextButton(onClick = { leaveAsking(Leave.Back) }) { Text("Back") } },
                actions = { TextButton(onClick = { leaveAsking(Leave.Close) }) { Text("Done") } },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when {
                forbidden -> ForbiddenHelp(state.server?.host)
                loadError != null -> LoadError(loadError!!)
                else -> key(page.url) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { context ->
                            val shell = loadShell(context)
                            var clearHistory = false
                            WebView(context).apply {
                                setBackgroundColor(colors.background.toArgb())
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                // alert() and confirm() of LMS's pages (reset player, restart, save first?).
                                webChromeClient = WebChromeClient()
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
                                        if (!request.isForMainFrame) return
                                        val url = request.url.toString()
                                        when {
                                            errorResponse.statusCode == 403 -> forbidden = true
                                            // No Material Skin plugin on this server: use the Classic skin's pages.
                                            errorResponse.statusCode == 404 && WebSettings.isMaterial(url) &&
                                                url.startsWith(page.url.substringBefore('?')) -> {
                                                clearHistory = true
                                                view.post { view.loadUrl(page.fallbackUrl) }
                                            }
                                        }
                                    }

                                    override fun onReceivedError(
                                        view: WebView,
                                        request: WebResourceRequest,
                                        error: WebResourceError,
                                    ) {
                                        // ERROR_UNKNOWN is also what a cancelled load reports.
                                        if (request.isForMainFrame && error.errorCode != ERROR_UNKNOWN) {
                                            loadError = "${error.description} (${server?.host ?: "server"})"
                                        }
                                    }

                                    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                                        if (url != server?.baseUrl) view.alpha = 0f // no flash of the undressed page
                                    }

                                    override fun onPageFinished(view: WebView, url: String?) {
                                        // The tiny theme page reports the server's base address: nothing to dress.
                                        if (url == null || !url.startsWith("http") || url == server?.baseUrl) return
                                        if (clearHistory && !WebSettings.isMaterial(url)) {
                                            clearHistory = false
                                            view.clearHistory()
                                        }
                                        view.evaluateJavascript("$shell\n;window.lyrionSettingsShell($shellOptions);") {
                                            view.alpha = 1f
                                        }
                                        afterSave?.let { (how, couldGoBack) ->
                                            afterSave = null
                                            // The save added the page once more: step back past both.
                                            if (how == Leave.Back && couldGoBack && view.canGoBackOrForward(-2)) {
                                                view.goBackOrForward(-2)
                                            } else if (how == Leave.Back && couldGoBack) {
                                                view.goBack()
                                            } else {
                                                vm.closeWebSettings()
                                            }
                                        }
                                    }

                                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                        // LMS's pages stay here; links to anything else open in the browser.
                                        if (request.url.host == server?.host) return false
                                        try {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, request.url))
                                        } catch (_: ActivityNotFoundException) {
                                        }
                                        return true
                                    }
                                }
                                loadWithTheme(this, page.url, server?.baseUrl, isDark(colors))
                                webView = this
                            }
                        },
                        onRelease = { it.destroy() },
                    )
                }
            }
        }
    }

    askSave?.let { how ->
        AlertDialog(
            onDismissRequest = { askSave = null },
            text = { Text(SAVE_QUESTION) },
            confirmButton = {
                TextButton(onClick = {
                    askSave = null
                    val view = webView ?: return@TextButton vm.closeWebSettings()
                    afterSave = how to view.canGoBack()
                    view.evaluateJavascript("document.forms.settingsForm.submit();", null)
                }) { Text("Save") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { askSave = null }) { Text("Cancel") }
                    TextButton(onClick = {
                        askSave = null
                        leave(how)
                    }) { Text("Discard") }
                }
            },
        )
    }
}

private var shellScript: String? = null

private fun loadShell(context: Context): String =
    shellScript ?: context.assets.open("lms-settings-shell.js").bufferedReader().use { it.readText() }
        .also { shellScript = it }

private fun isDark(colors: ColorScheme) = colors.background.luminance() < 0.5f

/**
 * Opens [url] with lms-material's theme already chosen: the Material Skin reads it from the
 * server's local storage while the page loads, so it is set from a tiny page on the same origin first.
 */
private fun loadWithTheme(view: WebView, url: String, baseUrl: String?, dark: Boolean) {
    if (baseUrl == null) return view.loadUrl(url)
    val theme = JSONObject.quote(if (dark) "dark" else "light")
    val html = "<html><body><script>" +
        "try { localStorage.setItem('lms-material::theme', $theme); } catch (e) {}" +
        "location.replace(${JSONObject.quote(url)});" +
        "</script></body></html>"
    view.loadDataWithBaseURL(baseUrl, html, "text/html", "utf-8", null)
}

/** Options for lyrionSettingsShell(): the app's colours as lms-material's CSS variables, and the page kind. */
private fun shellOptions(colors: ColorScheme, page: String, lmsVersion: String?): String {
    fun css(c: Color): String {
        val argb = c.toArgb()
        return "rgba(${(argb shr 16) and 0xFF}, ${(argb shr 8) and 0xFF}, ${argb and 0xFF}, ${"%.3f".format(java.util.Locale.ROOT, c.alpha)})"
    }
    val vars = JSONObject()
        .put("--background-color", css(colors.background))
        .put("--primary-color", css(colors.surfaceContainer))
        .put("--accent-color", css(colors.primary))
        .put("--active-color", css(colors.primary))
        .put("--pq-current-color", css(colors.primary.copy(alpha = 0.2f)))
        .put("--inverted-text-color", css(colors.onPrimary))
        .put("--popup-background-color", css(colors.surfaceContainerHigh))
        .put("--list-hover-color", css(colors.onSurface.copy(alpha = 0.08f)))
        .put("--text-color", css(colors.onSurface))
        .put("--icon-color", css(colors.onSurfaceVariant))
        .put("--list-item-border-color", css(colors.outlineVariant))
        .put("--all-pad", "0px")
    val (major, minor) = lmsVersion.orEmpty().split('.').map { it.toIntOrNull() ?: 0 }.let {
        (it.getOrNull(0) ?: 0) to (it.getOrNull(1) ?: 0)
    }
    return JSONObject()
        .put("dark", isDark(colors))
        .put("page", page)
        .put("vars", vars)
        .put("lms9", major >= 9)
        .put("lms91", major > 9 || (major == 9 && minor >= 1))
        .put("saveQuestion", SAVE_QUESTION)
        .toString()
}

@Composable
private fun LoadError(message: String) {
    Column(Modifier.padding(24.dp)) {
        Text("Could not load the settings page", style = MaterialTheme.typography.titleLarge)
        Text(message, Modifier.padding(top = 12.dp))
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
