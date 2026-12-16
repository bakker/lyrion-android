/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.rpc

import io.github.bakker.lyrion.core.model.Player
import io.github.bakker.lyrion.core.model.ServerConfig
import io.github.bakker.lyrion.core.model.ServerStatus
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/** Thrown when the server answers but the request failed (HTTP error, bad JSON, auth). */
class LmsException(message: String, val httpCode: Int? = null, cause: Throwable? = null) :
    IOException(message, cause)

/**
 * Minimal client for LMS's JSON-RPC endpoint (/jsonrpc.js).
 *
 * Every LMS CLI command can be sent through [request]; typed helpers wrap the common ones.
 */
class LmsClient(
    val config: ServerConfig,
    httpClient: OkHttpClient = OkHttpClient(),
) {
    private val http = httpClient.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
    private val nextId = java.util.concurrent.atomic.AtomicInteger(1)

    /**
     * Sends one command. [playerId] is the player's MAC-style id, or null/empty for server commands.
     * Returns the "result" object of the answer.
     */
    /**
     * The virtual library the library lists are narrowed to (lms-material's "Change library"), or
     * null for All tracks; see [VirtualLibraries.withLibrary].
     */
    @Volatile
    var libraryId: String? = null

    suspend fun request(playerId: String?, vararg command: Any): JsonObject {
        val words = VirtualLibraries.withLibrary(command.map { it.toString() }, libraryId)
        val body = buildJsonObject {
            put("id", nextId.getAndIncrement())
            put("method", "slim.request")
            put(
                "params",
                buildJsonArray {
                    add(JsonPrimitive(playerId ?: ""))
                    add(buildJsonArray { words.forEach { add(JsonPrimitive(it)) } })
                },
            )
        }
        val requestBuilder = Request.Builder()
            .url(config.baseUrl + "jsonrpc.js")
            .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
        if (!config.username.isNullOrEmpty()) {
            requestBuilder.header(
                "Authorization",
                Credentials.basic(config.username, config.password.orEmpty()),
            )
        }
        val call = http.newCall(requestBuilder.build())
        // The headers arrive asynchronously, but reading the body blocks, so it must never run on
        // the caller's thread (on Android that is often the main thread: NetworkOnMainThreadException).
        return withContext(Dispatchers.IO) {
            val text = call.await().use { response ->
                if (response.code == 401) throw LmsException("Server requires a username and password", 401)
                if (!response.isSuccessful) throw LmsException("HTTP ${response.code}", response.code)
                response.body.string()
            }
            val root = try {
                Json.parseToJsonElement(text).jsonObject
            } catch (e: Exception) {
                throw LmsException("Server sent an invalid answer", cause = e)
            }
            root["result"] as? JsonObject ?: JsonObject(emptyMap())
        }
    }

    /** A plain HTTP GET of [path] on the server (e.g. updateinfo.json), as text. */
    suspend fun getText(path: String): String {
        val builder = Request.Builder().url(config.baseUrl + path.removePrefix("/"))
        if (!config.username.isNullOrEmpty()) {
            builder.header("Authorization", Credentials.basic(config.username, config.password.orEmpty()))
        }
        val call = http.newCall(builder.build())
        return withContext(Dispatchers.IO) {
            call.await().use { response ->
                if (!response.isSuccessful) throw LmsException("HTTP ${response.code}", response.code)
                response.body.string()
            }
        }
    }

    /** Server version, library totals and all known players. */
    suspend fun serverStatus(maxPlayers: Int = 999): ServerStatus =
        parseServerStatus(request(null, "serverstatus", 0, maxPlayers))

    companion object {
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()

        fun parseServerStatus(result: JsonObject): ServerStatus {
            val players = (result["players_loop"] as? JsonArray).orEmpty().map { it.jsonObject }.map { p ->
                Player(
                    id = p.string("playerid").orEmpty(),
                    name = p.string("name") ?: p.string("playerid").orEmpty(),
                    model = p.string("model"),
                    modelName = p.string("modelname"),
                    isConnected = p.flag("connected"),
                    isPoweredOn = p.flag("power"),
                    isPlaying = p.flag("isplaying"),
                    canPowerOff = p.flag("canpoweroff"),
                    firmware = p.string("firmware"),
                )
            }
            return ServerStatus(
                version = result.string("version").orEmpty(),
                players = players,
                totalAlbums = result.number("info total albums"),
                totalArtists = result.number("info total artists"),
                totalSongs = result.number("info total songs"),
                lastScan = result.string("lastscan")?.toDoubleOrNull()?.toLong(),
            )
        }

        private fun JsonObject.string(key: String): String? =
            (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

        private fun JsonObject.number(key: String): Int? =
            (this[key] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.toInt()

        /** LMS sends booleans as 0/1 numbers or "0"/"1" strings depending on the command. */
        private fun JsonObject.flag(key: String): Boolean = when (val v = string(key)) {
            null -> false
            else -> v == "1" || v.equals("true", ignoreCase = true)
        }
    }
}

internal suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    enqueue(
        object : Callback {
            override fun onResponse(call: Call, response: Response) = cont.resume(response) { _, _, _ -> response.close() }
            override fun onFailure(call: Call, e: IOException) = cont.resumeWithException(e)
        },
    )
    cont.invokeOnCancellation { cancel() }
}
