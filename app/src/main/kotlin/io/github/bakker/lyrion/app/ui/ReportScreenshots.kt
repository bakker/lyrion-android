/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.app.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import io.github.bakker.lyrion.app.AppLog
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The screenshots added to a bug report. Each one is copied into the app's cache as a fresh JPEG:
 * the picker's own address may not be passed on to another app, and the copy drops the metadata
 * (location, camera) the original may have.
 */
class ReportScreenshots(private val context: Context) {
    private val dir get() = File(context.cacheDir, DIR)

    /** Copies the picked picture, or returns null when it can't be read. */
    suspend fun import(uri: Uri): File? = withContext(Dispatchers.IO) {
        try {
            val bitmap = decode(uri) ?: return@withContext null
            dir.mkdirs()
            val file = File.createTempFile("lyramp-", ".jpg", dir)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            bitmap.recycle()
            file
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A cloud photo that can't be fetched, a damaged file, a provider that gives up...
            AppLog.w("BugReport", "Can't add the picture: ${e.javaClass.simpleName}")
            null
        }
    }

    private fun decode(uri: Uri): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetSampleSize(sampleSize(info.size.width, info.size.height))
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight) }
        return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }

    /**
     * Puts the pictures in the gallery as its newest, so they come first when GitHub's page asks
     * for a file. Returns false when that isn't possible (before Android 10 it needs a permission
     * that isn't worth asking for): the user then picks the originals.
     */
    suspend fun saveToGallery(files: List<File>): Boolean = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@withContext false
        files.isNotEmpty() && files.map { saveOne(it) }.all { it }
    }

    private fun saveOne(file: File): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val resolver = context.contentResolver
        var uri: Uri? = null
        return try {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/LyrAMP")
                put(MediaStore.Images.Media.DATE_TAKEN, System.currentTimeMillis())
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val target = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
            uri = target
            val out = resolver.openOutputStream(target) ?: error("no output")
            out.use { o -> file.inputStream().use { it.copyTo(o) } }
            resolver.update(target, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            true
        } catch (e: Exception) {
            AppLog.w("BugReport", "Can't save the screenshot to the gallery: ${e.javaClass.simpleName}")
            uri?.let { runCatching { resolver.delete(it, null, null) } }
            false
        }
    }

    /** Clears copies of earlier reports. Recent ones stay: a mail app may still be sending them. */
    fun deleteOld() {
        val limit = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)
        dir.listFiles()?.filter { it.lastModified() < limit }?.forEach { it.delete() }
    }

    companion object {
        /** Matches res/xml/report_paths.xml. */
        const val DIR = "bug-report"
        const val MAX = 4

        /** About a very large phone screen and a half: enough to read, and well below GitHub's 10 MB. */
        private const val MAX_PIXELS = 8_000_000L

        fun sampleSize(width: Int, height: Int): Int {
            var sample = 1
            while (width.toLong() * height / (sample.toLong() * sample) > MAX_PIXELS) sample *= 2
            return sample
        }
    }
}
