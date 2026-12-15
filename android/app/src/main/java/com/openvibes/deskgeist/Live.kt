package com.openvibes.deskgeist

import org.json.JSONObject

/** What the server tells everyone who is listening (`GET /stream`). The last four mean "fetch again". */
sealed interface LiveEvent {
    data class ChatChanged(val chat: ChatRow) : LiveEvent
    data class ChatDeleted(val id: Long) : LiveEvent
    data class PullChanged(val pull: Pull) : LiveEvent
    data class GpuChanged(val gpu: Gpu?) : LiveEvent
    data object Models : LiveEvent
    data object Connectors : LiveEvent
    data object Providers : LiveEvent
    data object SettingsChanged : LiveEvent
    data object Hello : LiveEvent

    companion object {
        fun parse(data: String): LiveEvent? = try {
            val o = JSONObject(data)
            when (o.str("type")) {
                "chat" -> ChatChanged(Parse.chatRow(o.getJSONObject("chat")))
                "chat.deleted" -> ChatDeleted(o.getLong("id"))
                "pull" -> PullChanged(Parse.pull(o.getJSONObject("pull")))
                "gpu" -> GpuChanged(Parse.gpu(o.obj("gpu")))
                "models" -> Models
                "connectors" -> Connectors
                "providers" -> Providers
                "settings" -> SettingsChanged
                "hello" -> Hello
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }
}
