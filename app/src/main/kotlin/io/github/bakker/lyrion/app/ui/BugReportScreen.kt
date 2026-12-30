/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.bakker.lyrion.app.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.app.ShareCompat
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import coil3.compose.AsyncImage
import io.github.bakker.lyrion.app.BuildConfig
import io.github.bakker.lyrion.app.R
import io.github.bakker.lyrion.core.diagnostics.BugReport
import io.github.bakker.lyrion.core.diagnostics.Redactor
import java.io.File
import kotlinx.coroutines.launch

/** What Report a bug can ask for. MainViewModel implements it; screenshot tests use a stand-in. */
interface BugReportUi {
    fun closeBugReport() = Unit
    fun buildReport(title: String, description: String, includeLog: Boolean): Pair<BugReport, Redactor>
    fun issueUrl(report: BugReport, redactor: Redactor): String
    fun reportSent() = Unit
    fun addScreenshots(uris: List<Uri>) = Unit
    fun removeScreenshot(file: File) = Unit
    /** False when the pictures could not be put in the gallery. */
    suspend fun saveScreenshotsToGallery(): Boolean = false
}

@Composable
fun BugReportScreen(state: UiState, ui: BugReportUi) {
    // Android's own photo picker: the app gets only the pictures the user taps, without a permission.
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(ReportScreenshots.MAX),
    ) { ui.addScreenshots(it) }
    BugReportContent(state, ui) {
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
}

@Composable
fun BugReportContent(state: UiState, ui: BugReportUi, pickScreenshots: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val appName = stringResource(R.string.app_name)
    val screenshots = state.reportScreenshots
    var title by rememberSaveable { mutableStateOf(if (state.reportCrash != null) "App crashed" else "") }
    var description by rememberSaveable { mutableStateOf("") }
    var includeLog by rememberSaveable { mutableStateOf(true) }
    var explainAttaching by remember { mutableStateOf(false) }
    val (report, redactor) = remember(title, description, includeLog, state.reportCrash, screenshots.size) {
        ui.buildReport(title, description, includeLog)
    }
    val preview = remember(report, redactor) { report.toMarkdown(redactor) }

    fun openIssue() {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, ui.issueUrl(report, redactor).toUri()))
            ui.reportSent()
        } catch (_: ActivityNotFoundException) {
            // No browser: the form stays open, for sharing.
        }
    }

    if (explainAttaching) {
        var saved by remember { mutableStateOf<Boolean?>(null) }
        AlertDialog(
            onDismissRequest = { explainAttaching = false },
            title = { Text(if (screenshots.size == 1) "Attach your screenshot on GitHub" else "Attach your screenshots on GitHub") },
            text = { AttachExplanation(screenshots.size, galleryFailed = saved == false) },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (saved == false) {
                            openIssue()
                        } else {
                            scope.launch {
                                // When saving fails the text changes first, so the user knows which pictures to pick.
                                saved = ui.saveScreenshotsToGallery()
                                if (saved == true) openIssue()
                            }
                        }
                    },
                ) { Text("Open GitHub") }
            },
            dismissButton = { TextButton(onClick = { explainAttaching = false }) { Text("Cancel") } },
        )
    }

    Scaffold(
        topBar = {
            AppTopBar(
                title = { Text("Report a bug") },
                navigationIcon = { TextButton(onClick = ui::closeBugReport) { Text("Back") } },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Reports go to the project's public GitHub page. Server addresses, user names, " +
                    "passwords and device IDs are removed. Check the preview before sending.",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Short summary") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("What happened, and what did you expect?") },
                minLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Screenshots", Modifier.weight(1f))
                TextButton(onClick = pickScreenshots, enabled = screenshots.size < ReportScreenshots.MAX) { Text("Add") }
            }
            if (screenshots.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                ) {
                    screenshots.forEachIndexed { i, file -> ScreenshotThumbnail(file, i + 1) { ui.removeScreenshot(file) } }
                }
                Text(
                    "Screenshots are sent as they are. Check that they show nothing private.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            state.reportMessage?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Include the app's recent log", Modifier.weight(1f))
                Switch(checked = includeLog, onCheckedChange = { includeLog = it })
            }
            Text("Preview", style = MaterialTheme.typography.titleMedium)
            Surface(
                tonalElevation = 2.dp,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
            ) {
                Text(
                    preview,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState()).padding(12.dp),
                )
            }
            Button(
                onClick = { if (screenshots.isEmpty()) openIssue() else explainAttaching = true },
                enabled = title.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Open as GitHub issue") }
            OutlinedButton(
                onClick = {
                    val share = ShareCompat.IntentBuilder(context)
                        .setType(if (screenshots.isEmpty()) "text/plain" else "image/jpeg")
                        .setSubject("[$appName] $title")
                        .setText(preview)
                        .setChooserTitle("Send report")
                    screenshots.forEach {
                        share.addStream(FileProvider.getUriForFile(context, "${context.packageName}.reports", it))
                    }
                    share.startChooser()
                    ui.reportSent()
                },
                enabled = title.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Share or e-mail instead") }
            Text(
                "Version ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
    }
}

/** Why there is one more step on GitHub's page, and what to pick there. */
@Composable
fun AttachExplanation(count: Int, galleryFailed: Boolean) {
    val them = if (count == 1) "it" else "them"
    Text(
        if (galleryFailed) {
            "LyrAMP couldn't copy ${if (count == 1) "the screenshot" else "the screenshots"} to your gallery. " +
                "On GitHub's page, tap the attach button below the text and pick the original${if (count == 1) "" else "s"}."
        } else {
            "GitHub only accepts pictures on its own page. LyrAMP saves $them as the newest in your gallery. " +
                "On GitHub's page, tap the attach button below the text and pick $them there, then submit the issue."
        },
    )
}

@Composable
private fun ScreenshotThumbnail(file: File, number: Int, onRemove: () -> Unit) {
    Box {
        AsyncImage(
            model = file,
            contentDescription = "Screenshot $number",
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(width = 90.dp, height = 160.dp).clip(MaterialTheme.shapes.medium),
        )
        FilledTonalIconButton(onClick = onRemove, modifier = Modifier.align(Alignment.TopEnd)) {
            Icon(LmsIcons.Delete, contentDescription = "Remove screenshot $number")
        }
    }
}
