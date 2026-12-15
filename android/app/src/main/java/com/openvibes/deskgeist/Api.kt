package com.openvibes.deskgeist

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import okio.source
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class ApiException(val code: Int, message: String) : IOException(message) {
    val signedOut get() = code == 401
}

/** The Deskgeist REST API (CONTRACT.md) with a bearer token. Errors carry a sentence the user can read. */
class Api(val base: String, private val token: String?, private val onSignedOut: () -> Unit = {}) {

    private fun url(path: String) = "$base/api/v1$path"
    private fun q(v: Any) = URLEncoder.encode(v.toString(), "UTF-8")

    /** A file or picture url from the server (they come as "/api/v1/files/…") as a full address. */
    fun absolute(path: String) = if (path.startsWith("/")) base + path else path
    fun authHeader(): String? = token?.let { "Bearer $it" }

    private fun request(path: String, method: String, body: JSONObject?): Request {
        val b = Request.Builder().url(url(path)).header("Accept", "application/json")
        token?.let { b.header("Authorization", "Bearer $it") }
        val rb = when {
            body != null -> body.toString().toRequestBody(JSON)
            method == "GET" || method == "DELETE" -> null
            else -> ByteArray(0).toRequestBody(JSON)
        }
        return b.method(method, rb).build()
    }

    private fun fail(r: Response, path: String): Nothing {
        val text = r.body?.string().orEmpty()
        val detail = try { JSONObject(text).opt("detail") } catch (_: Exception) { null }
        val words = when (detail) {
            is String -> detail
            is JSONArray -> detail.optJSONObject(0)?.optString("msg")?.takeIf { it.isNotBlank() } ?: "The server refused that."
            else -> "Something went wrong (${r.code})."
        }
        if (r.code == 401 && !path.startsWith("/auth/")) onSignedOut()
        throw ApiException(r.code, words)
    }

    private suspend fun text(path: String, method: String = "GET", body: JSONObject? = null, client: OkHttpClient = http): String =
        withContext(Dispatchers.IO) {
            try {
                client.newCall(request(path, method, body)).execute().use { r ->
                    if (!r.isSuccessful) fail(r, path)
                    r.body?.string().orEmpty()
                }
            } catch (e: ApiException) {
                throw e
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                throw ApiException(0, "Can't reach Deskgeist. Is your server on and connected?")
            }
        }

    private suspend fun call(path: String, method: String = "GET", body: JSONObject? = null, client: OkHttpClient = http): JSONObject {
        val t = text(path, method, body, client)
        return if (t.isBlank()) JSONObject() else try { JSONObject(t) } catch (_: org.json.JSONException) {
            throw ApiException(0, "That address answered, but not like a Deskgeist server.")
        }
    }

    private fun obj(vararg pairs: Pair<String, Any?>) = JSONObject().also { o -> pairs.forEach { (k, v) -> o.put(k, v ?: JSONObject.NULL) } }

    // ---------------------------------------------------------------- accounts

    suspend fun health() = Parse.health(call("/health", client = quick))
    suspend fun hasOwner(): Boolean = call("/auth/state", client = quick).bool("has_owner")

    suspend fun login(email: String, password: String, device: String): Pair<String, User> {
        val o = call("/auth/login", "POST", obj("email" to email, "password" to password, "device" to device))
        return o.getString("token") to Parse.user(o.getJSONObject("user"))
    }

    suspend fun register(email: String, password: String, name: String, device: String): Pair<String, User> {
        val o = call("/auth/register", "POST", obj("email" to email, "password" to password, "name" to name, "device" to device))
        return o.getString("token") to Parse.user(o.getJSONObject("user"))
    }

    suspend fun logout() { call("/auth/logout", "POST") }
    suspend fun signOutEverywhere() { call("/auth/signout-all", "POST") }
    suspend fun me() = Parse.user(call("/auth/me").getJSONObject("user"))
    suspend fun rename(name: String) = Parse.user(call("/auth/me", "PATCH", obj("name" to name)).getJSONObject("user"))
    suspend fun changePassword(current: String, new: String) { call("/auth/password", "POST", obj("current" to current, "new" to new)) }

    suspend fun keys() = Parse.apiKeys(call("/keys"))
    suspend fun createKey(name: String, scope: String): NewKey {
        val o = call("/keys", "POST", obj("name" to name, "scope" to scope))
        return NewKey(Parse.apiKey(o.getJSONObject("key")), o.getString("token"))
    }
    suspend fun deleteKey(id: String) { call("/keys/$id", "DELETE") }

    // ---------------------------------------------------------------- models

    suspend fun models() = Parse.models(call("/models"))
    suspend fun modelDetail(id: String) = Parse.modelDetail(call("/models/detail?id=${q(id)}"))
    suspend fun loadModel(id: String) { call("/models/load", "POST", obj("id" to id), client = slow) }
    suspend fun unloadModel(id: String) { call("/models/unload", "POST", obj("id" to id)) }
    suspend fun putModelSettings(id: String, settings: Settings) { call("/models/settings", "PUT", obj("id" to id, "settings" to settings.toJson())) }
    suspend fun setDefaultModel(id: String) { call("/models/default", "POST", obj("id" to id)) }
    suspend fun deleteModel(id: String) { call("/models?id=${q(id)}", "DELETE") }
    suspend fun catalog() = Parse.catalog(call("/models/catalog"))
    suspend fun searchHf(query: String) = Parse.hfRepos(call("/models/search?q=${q(query)}", client = slow))
    suspend fun hfFiles(repo: String) = Parse.hfFiles(call("/models/search/files?repo=${q(repo)}", client = slow))
    suspend fun pull(name: String) { call("/models/pull", "POST", obj("name" to name)) }
    suspend fun pulls() = Parse.pulls(call("/pulls"))
    suspend fun cancelPull(id: String) { call("/pulls/$id/cancel", "POST") }
    suspend fun deletePull(id: String) { call("/pulls/$id", "DELETE") }

    // ---------------------------------------------------------------- settings

    suspend fun settings() = Parse.settings(call("/settings"))
    suspend fun putSettings(settings: Settings) { call("/settings", "PUT", obj("settings" to settings.toJson())) }
    suspend fun createPreset(name: String, settings: Settings) { call("/presets", "POST", obj("name" to name, "settings" to settings.toJson())) }
    suspend fun deletePreset(id: Long) { call("/presets/$id", "DELETE") }

    // ---------------------------------------------------------------- chats

    suspend fun chats(query: String = "", trash: Boolean = false, before: String? = null): ChatPage {
        val p = StringBuilder("/chats?q=${q(query)}")
        if (trash) p.append("&trash=1")
        if (before != null) p.append("&before=${q(before)}")
        return Parse.chatPage(call(p.toString()))
    }

    suspend fun chat(id: Long) = Parse.chat(call("/chats/$id").getJSONObject("chat"))

    suspend fun send(
        text: String, files: List<String>, chatId: Long? = null, model: String? = null, settings: Settings? = null,
        connectors: List<Long>? = null, editOf: Long? = null,
    ): SendResult {
        val b = obj("text" to text)
        if (files.isNotEmpty()) b.put("files", JSONArray(files))
        if (chatId != null) b.put("chat_id", chatId)
        if (model != null) b.put("model", model)
        if (settings != null) b.put("settings", settings.toJson())
        if (connectors != null) b.put("connectors", JSONArray(connectors))
        if (editOf != null) b.put("edit_of", editOf)
        return Parse.send(call("/chats/send", "POST", b, client = slow))
    }

    suspend fun regenerate(chatId: Long, messageId: Long, model: String?) =
        Parse.send(call("/chats/$chatId/regenerate", "POST", obj("message_id" to messageId, "model" to model), client = slow))

    suspend fun branch(chatId: Long, messageId: Long) = Parse.chat(call("/chats/$chatId/branch", "POST", obj("message_id" to messageId)).getJSONObject("chat"))

    suspend fun patchChat(id: Long, patch: JSONObject) = Parse.chatRow(call("/chats/$id", "PATCH", patch).getJSONObject("chat"))
    suspend fun deleteChat(id: Long, forever: Boolean = false) { call("/chats/$id" + if (forever) "?forever=1" else "", "DELETE") }
    suspend fun restoreChat(id: Long) { call("/chats/$id/restore", "POST") }
    suspend fun exportChat(id: Long): String = text("/chats/$id/export")

    /** Uploads a picked file; `progress` gets 0f..1f as the bytes go out. */
    suspend fun upload(resolver: ContentResolver, uri: Uri, progress: (Float) -> Unit): FileRef = withContext(Dispatchers.IO) {
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) to (if (c.isNull(1)) -1L else c.getLong(1)) else null
        }
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        val size = name?.second ?: -1L
        val part = object : RequestBody() {
            override fun contentType(): MediaType? = mime.toMediaTypeOrNull()
            override fun contentLength() = size
            override fun writeTo(sink: BufferedSink) {
                val input = resolver.openInputStream(uri) ?: throw IOException("Can't read that file.")
                input.source().use { src ->
                    var sent = 0L
                    while (true) {
                        val n = src.read(sink.buffer, 64 * 1024)
                        if (n < 0) break
                        sent += n
                        sink.flush()
                        if (size > 0) progress((sent.toFloat() / size).coerceAtMost(1f))
                    }
                }
            }
        }
        val body = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("file", name?.first ?: "file", part).build()
        val req = Request.Builder().url(url("/files")).header("Accept", "application/json").also { b -> token?.let { b.header("Authorization", "Bearer $it") } }.post(body).build()
        try {
            http.newBuilder().writeTimeout(120, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS).build().newCall(req).execute().use { r ->
                if (!r.isSuccessful) fail(r, "/files")
                Parse.file(JSONObject(r.body!!.string()).getJSONObject("file"))
            }
        } catch (e: ApiException) {
            throw e
        } catch (e: IOException) {
            throw ApiException(0, "Can't reach Deskgeist. Is your server on and connected?")
        }
    }

    /** A picture or file the server holds. Needs the token, so it can't be handed to a plain image loader. */
    suspend fun bytes(path: String, maxBytes: Long = 12L shl 20): ByteArray = withContext(Dispatchers.IO) {
        // The token goes to the user's own server only: a picture address from a tool could point anywhere.
        if (!path.startsWith("/") || path.startsWith("//")) throw ApiException(0, "That picture isn't on your server.")
        val req = Request.Builder().url(absolute(path)).also { b -> token?.let { b.header("Authorization", "Bearer $it") } }.build()
        try {
            http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) fail(r, path)
                val body = r.body ?: throw IOException("empty")
                if (body.contentLength() > maxBytes) throw ApiException(0, "That picture is too large to show here.")
                body.bytes()
            }
        } catch (e: ApiException) {
            throw e
        } catch (e: IOException) {
            throw ApiException(0, "Can't reach Deskgeist. Is your server on and connected?")
        }
    }

    // ---------------------------------------------------------------- runs

    suspend fun stopRun(id: String) { call("/runs/$id/stop", "POST") }
    suspend fun decide(runId: String, callId: String, decision: String) { call("/runs/$runId/tool", "POST", obj("call_id" to callId, "decision" to decision)) }

    /** The events of a run. A fresh connection starts with a snapshot. Ends when the server closes it; throws if the network fails. */
    fun runEvents(runId: String): Flow<RunEvent> = events("/runs/$runId/stream") { Run.parse(it) }
    fun liveEvents(): Flow<LiveEvent> = events("/stream") { LiveEvent.parse(it) }

    private fun <T : Any> events(path: String, parse: (String) -> T?): Flow<T> = channelFlow {
        val call: Call = streaming.newCall(request(path, "GET", null).newBuilder().header("Accept", "text/event-stream").build())
        val watcher = launch {
            try { awaitCancellation() } finally { call.cancel() }
        }
        try {
            call.execute().use { r ->
                if (!r.isSuccessful) fail(r, path)
                val source = r.body?.source() ?: return@use
                val sse = SseParser()
                while (true) {
                    val line = source.readUtf8Line() ?: break
                    sse.line(line)?.let(parse)?.let { send(it) }
                }
            }
        } catch (e: ApiException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            if (watcher.isCancelled) throw CancellationException("closed") else throw ApiException(0, "Lost the connection to Deskgeist.")
        } finally {
            watcher.cancel()
        }
    }.flowOn(Dispatchers.IO)

    // ---------------------------------------------------------------- connectors and providers

    suspend fun connectors() = Parse.connectors(call("/connectors"))

    suspend fun addConnector(name: String, url: String, key: String?, auth: String, headerName: String?, color: String?): Connector =
        Parse.connector(call("/connectors", "POST", obj("name" to name, "url" to url, "key" to key, "auth" to auth, "header_name" to headerName, "color" to color), client = slow).getJSONObject("connector"))

    suspend fun patchConnector(id: Long, patch: JSONObject) = Parse.connector(call("/connectors/$id", "PATCH", patch, client = slow).getJSONObject("connector"))
    suspend fun setPolicies(id: Long, policies: Map<String, String>) =
        Parse.connector(call("/connectors/$id/tools", "PATCH", obj("policies" to policies.toJson())).getJSONObject("connector"))
    suspend fun refreshConnector(id: Long) = Parse.connector(call("/connectors/$id/refresh", "POST", client = slow).getJSONObject("connector"))
    suspend fun deleteConnector(id: Long) { call("/connectors/$id", "DELETE") }

    suspend fun providers() = Parse.providers(call("/providers"))
    suspend fun addProvider(name: String, baseUrl: String, key: String): Provider =
        Parse.provider(call("/providers", "POST", obj("name" to name, "base_url" to baseUrl, "key" to key), client = slow).getJSONObject("provider"))
    suspend fun patchProvider(id: String, patch: JSONObject) { call("/providers/$id", "PATCH", patch) }
    suspend fun refreshProvider(id: String) { call("/providers/$id/refresh", "POST", client = slow) }
    suspend fun deleteProvider(id: String) { call("/providers/$id", "DELETE") }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
        val http: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
        private val quick = http.newBuilder().readTimeout(8, TimeUnit.SECONDS).build()
        private val slow = http.newBuilder().readTimeout(120, TimeUnit.SECONDS).build()
        /** The live stream pings every 20 s; a run can think silently for a while, then a new connection starts with a snapshot. */
        private val streaming = http.newBuilder().readTimeout(75, TimeUnit.SECONDS).retryOnConnectionFailure(false).build()

        fun device(model: String) = "Android · ${model.ifBlank { "phone" }}"
    }
}
