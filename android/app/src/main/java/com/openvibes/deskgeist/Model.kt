package com.openvibes.deskgeist

import org.json.JSONObject

/** Settings at one level: a missing key means "use the level below". */
typealias Settings = Map<String, Any?>

data class User(val id: Long, val email: String, val name: String)

data class Gpu(val name: String, val total: Long, val used: Long, val util: Int?, val temp: Int?)
data class Engine(val ok: Boolean, val version: String?, val error: String?)
data class Loaded(val ctx: Int, val size: Long, val vram: Long?)

data class ModelInfo(
    val id: String,
    val provider: String,
    val providerName: String,
    val name: String,
    val family: String,
    val params: String,
    val quant: String,
    val size: Long?,
    val maxCtx: Int?,
    val caps: Set<String>,
    val loaded: Loaded?,
    val fit: String?,
    val cloud: Boolean,
    val settings: Settings,
    val hidden: Boolean,
    val tint: String,
) {
    val canSee get() = "vision" in caps
    val canThink get() = "thinking" in caps
    val canUseTools get() = "tools" in caps
    val embeddingOnly get() = caps == setOf("embedding")
    val forChat get() = !hidden && !embeddingOnly
}

data class ModelList(val models: List<ModelInfo>, val defaultModel: String?, val engine: Engine, val gpu: Gpu?)
data class ModelDetail(val model: ModelInfo, val defaults: Settings, val license: String, val about: String)

data class CatalogItem(
    val name: String, val title: String, val blurb: String, val params: String, val size: Long?,
    val caps: Set<String>, val installed: Boolean, val fit: String?, val tint: String,
)
data class HfRepo(val repo: String, val downloads: Long, val likes: Long)
data class HfFile(val quant: String, val size: Long?, val fit: String?, val pull: String)
data class Pull(val id: String, val name: String, val status: String, val done: Long, val total: Long, val speed: Long, val error: String?) {
    val active get() = status == "queued" || status == "pulling"
}

data class SpecOption(val value: String, val label: String)
data class SpecItem(
    val key: String, val label: String, val group: String, val type: String,
    val min: Double?, val max: Double?, val step: Double?, val options: List<SpecOption>,
    val unit: String?, val default: Any?, val help: String, val localOnly: Boolean,
)
data class Preset(val id: Long, val name: String, val settings: Settings, val builtin: Boolean)
data class SettingsPage(val settings: Settings, val spec: List<SpecItem>, val presets: List<Preset>, val defaultModel: String?)

data class ChatRow(
    val id: Long, val title: String, val model: String, val pinned: Boolean,
    val createdAt: String, val updatedAt: String, val snippet: String, val state: String?, val trashed: Boolean,
) {
    val needsYou get() = state == "approval"
    val running get() = state == "running"
}
data class ChatContext(val used: Int, val limit: Int, val dropped: Int)
data class RunRef(val id: String, val messageId: Long, val state: String)
data class Chat(
    val row: ChatRow, val settings: Settings, val connectors: List<Long>?,
    val messages: List<Message>, val run: RunRef?, val context: ChatContext?,
)
data class ChatPage(val chats: List<ChatRow>, val more: Boolean)

data class FileRef(val id: String, val name: String, val mime: String, val size: Long, val kind: String, val url: String) {
    val isImage get() = kind == "image"
}
data class Stats(val promptTokens: Int, val tokens: Int, val tps: Double?, val firstMs: Long?, val totalMs: Long?, val steps: Int, val ctx: Int?)
data class ConnectorRef(val id: Long, val name: String, val color: String)

sealed interface Part {
    data class Text(val text: String) : Part
    data class Thinking(val text: String, val ms: Long?) : Part
    data class Notice(val text: String) : Part
    data class Tool(
        val id: String, val connector: ConnectorRef?, val name: String, val title: String,
        val args: JSONObject, val status: String, val result: String?, val ms: Long?, val images: List<String>,
    ) : Part
    data object Unknown : Part
}

data class Message(
    val id: Long, val chatId: Long, val parentId: Long?, val role: String, val model: String,
    val parts: List<Part>, val files: List<FileRef>, val status: String, val error: String?,
    val stats: Stats?, val createdAt: String, val siblings: List<Long>,
) {
    val isUser get() = role == "user"
    val running get() = status == "running"
    /** What the message says in words: its text parts, joined. */
    val said get() = parts.filterIsInstance<Part.Text>().joinToString("\n\n") { it.text }.trim()
}

data class SendResult(val chat: ChatRow, val runId: String, val user: Message?, val message: Message)

data class ToolInfo(val name: String, val title: String, val description: String, val writes: Boolean, val policy: String)
data class Connector(
    val id: Long, val name: String, val url: String, val color: String, val enabled: Boolean, val defaultOn: Boolean,
    val auth: String, val headerName: String, val hasKey: Boolean, val status: String, val error: String?,
    val about: String, val tools: List<ToolInfo>, val tokens: Int, val checkedAt: String?,
)
data class CatalogApp(
    val slug: String, val name: String, val about: String, val color: String, val url: String,
    val found: Boolean, val connected: Boolean, val keyPrefix: String, val keyWhere: String,
)
data class ConnectorList(val connectors: List<Connector>, val catalog: List<CatalogApp>)

data class ProviderModel(val id: String, val on: Boolean)
data class Provider(val id: String, val name: String, val baseUrl: String, val hasKey: Boolean, val enabled: Boolean, val models: List<ProviderModel>, val error: String?)
data class ProviderTemplate(val slug: String, val name: String, val baseUrl: String, val keyWhere: String)
data class ProviderList(val providers: List<Provider>, val templates: List<ProviderTemplate>)

data class ApiKey(val id: String, val name: String, val scope: String, val prefix: String, val lastUsedAt: String?)
data class NewKey(val key: ApiKey, val token: String)

data class Health(val app: String, val version: String, val ok: Boolean)
