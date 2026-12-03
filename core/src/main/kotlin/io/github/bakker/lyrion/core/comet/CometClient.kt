/*
 * This file is part of Lyrion-android, a native Android client and player for Lyrion Music Server.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */

package io.github.bakker.lyrion.core.comet

import io.github.bakker.lyrion.core.model.ServerConfig
import io.github.bakker.lyrion.core.rpc.LmsException
import io.github.bakker.lyrion.core.rpc.await
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * LMS's Comet (Bayeux) interface at /cometd, used for live updates instead of polling.
 *
 * One [subscription] call does the whole dance: handshake for a client id, open the streaming
 * connection, then ask LMS to run a command and push its result again whenever it changes. The
 * returned flow fails with an [IOException] or [LmsException] when the connection drops; callers
 * retry (and may poll in between).
 */
class CometClient(
    private val config: ServerConfig,
    httpClient: OkHttpClient = OkHttpClient(),
    /** How long the stream may stay silent before it is treated as dead. Subscriptions should refresh faster. */
    streamTimeoutSeconds: Long = 75,
) {
    private val http = httpClient.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
    private val streamHttp = http.newBuilder().readTimeout(streamTimeoutSeconds, TimeUnit.SECONDS).build()
    private val nextId = AtomicInteger(1)

    /** One Bayeux message. [data] holds a command's result for subscription channels. */
    data class Message(
        val channel: String,
        val clientId: String? = null,
        val successful: Boolean? = null,
        val error: String? = null,
        val data: JsonElement? = null,
    )

    /**
     * Live results of [command] for [playerId] (null for server commands). The command should end
     * with "subscribe:<seconds>"; LMS then resends on every change and at least that often.
     * [channelName] names the response channel, for example "playerstatus/0004201234ab".
     */
    fun subscription(playerId: String?, command: List<String>, channelName: String): Flow<JsonObject> = channelFlow {
        val clientId = handshake()
        val responseChannel = "/$clientId/slim/$channelName"
        val connected = CompletableDeferred<Unit>()
        launch {
            stream(clientId).collect { m ->
                when {
                    m.channel == "/meta/connect" ->
                        if (m.successful == false) throw LmsException("Live connection refused: ${m.error}")
                        else connected.complete(Unit)
                    m.channel == "/slim/subscribe" && m.successful == false ->
                        throw LmsException("Live subscription refused: ${m.error}")
                    m.channel == responseChannel -> (m.data as? JsonObject)?.let { send(it) }
                }
            }
            throw IOException("Live update stream ended")
        }
        withTimeoutOrNull(CONNECT_TIMEOUT_MS) { connected.await() }
            ?: throw IOException("Live update stream did not start")
        subscribe(clientId, playerId, command, responseChannel)
    }

    /** Asks LMS for a client id. */
    suspend fun handshake(): String {
        val reply = post(
            http,
            buildJsonObject {
                put("channel", "/meta/handshake")
                put("id", nextId.getAndIncrement())
                put("version", "1.0")
                put("supportedConnectionTypes", buildJsonArray { add(JsonPrimitive("streaming")) })
            },
        )
        val first = reply.firstOrNull()
        if (first?.successful != true || first.clientId.isNullOrEmpty()) {
            throw LmsException("Live updates handshake failed: ${first?.error ?: "no answer"}")
        }
        return first.clientId
    }

    /**
     * The streaming connection: LMS keeps the response open and writes messages as they happen.
     * The first ones acknowledge /meta/connect and /meta/subscribe. Ends when the server closes it.
     */
    fun stream(clientId: String): Flow<Message> = flow {
        val body = buildJsonArray {
            add(
                buildJsonObject {
                    put("channel", "/meta/connect")
                    put("id", nextId.getAndIncrement())
                    put("clientId", clientId)
                    put("connectionType", "streaming")
                },
            )
            add(
                buildJsonObject {
                    put("channel", "/meta/subscribe")
                    put("id", nextId.getAndIncrement())
                    put("clientId", clientId)
                    put("subscription", "/$clientId/**")
                },
            )
        }
        val call = streamHttp.newCall(request(body))
        try {
            call.await().use { response ->
                checkStatus(response.code)
                val reader = response.body.charStream()
                val splitter = JsonArrayStream()
                val buffer = CharArray(8192)
                while (true) {
                    val count = runInterruptible(Dispatchers.IO) { reader.read(buffer) }
                    if (count < 0) break
                    for (array in splitter.feed(buffer, count)) {
                        parseMessages(array).forEach { emit(it) }
                    }
                }
            }
        } finally {
            call.cancel()
        }
    }

    /** Asks LMS to run [command] now and push its result to [responseChannel] whenever it changes. */
    suspend fun subscribe(clientId: String, playerId: String?, command: List<String>, responseChannel: String) {
        val reply = post(
            http,
            buildJsonObject {
                put("channel", "/slim/subscribe")
                put("id", nextId.getAndIncrement())
                put("clientId", clientId)
                put(
                    "data",
                    buildJsonObject {
                        put("response", responseChannel)
                        put(
                            "request",
                            buildJsonArray {
                                add(JsonPrimitive(playerId ?: ""))
                                add(buildJsonArray { command.forEach { add(JsonPrimitive(it)) } })
                            },
                        )
                    },
                )
            },
        )
        val error = reply.firstOrNull { it.successful == false }
        if (error != null) throw LmsException("Live subscription refused: ${error.error}")
    }

    private suspend fun post(client: OkHttpClient, message: JsonObject): List<Message> {
        val call = client.newCall(request(buildJsonArray { add(message) }))
        return withContext(Dispatchers.IO) {
            call.await().use { response ->
                checkStatus(response.code)
                parseMessages(response.body.string())
            }
        }
    }

    private fun request(body: JsonArray): Request {
        val builder = Request.Builder()
            .url(config.baseUrl + "cometd")
            .post(body.toString().toRequestBody(JSON))
        if (!config.username.isNullOrEmpty()) {
            builder.header("Authorization", Credentials.basic(config.username, config.password.orEmpty()))
        }
        return builder.build()
    }

    private fun checkStatus(code: Int) {
        if (code == 401) throw LmsException("Server requires a username and password", 401)
        if (code !in 200..299) throw LmsException("HTTP $code", code)
    }

    companion object {
        private val JSON = "application/json".toMediaType()
        private const val CONNECT_TIMEOUT_MS = 10_000L

        /** LMS response channels use the player id without separators. */
        fun channelId(playerId: String): String = playerId.filter { it.isLetterOrDigit() }

        fun parseMessages(text: String): List<Message> {
            val array = try {
                Json.parseToJsonElement(text) as? JsonArray
            } catch (e: Exception) {
                throw LmsException("Server sent an invalid live update", cause = e)
            } ?: return emptyList()
            return array.mapNotNull { element ->
                val o = element as? JsonObject ?: return@mapNotNull null
                Message(
                    channel = (o["channel"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
                    clientId = (o["clientId"] as? JsonPrimitive)?.contentOrNull,
                    successful = (o["successful"] as? JsonPrimitive)?.booleanOrNull,
                    error = (o["error"] as? JsonPrimitive)?.contentOrNull,
                    data = o["data"],
                )
            }
        }
    }
}
