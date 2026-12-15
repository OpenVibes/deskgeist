package com.openvibes.deskgeist

/** Where the user is. The chat is home; everything else is pushed on top of it. */
sealed interface Screen {
    data object Chat : Screen
    data object Models : Screen
    data object Connectors : Screen
    data object Trash : Screen
    data class Connector(val id: Long) : Screen
    /** `tab` is null for the list of settings pages, else "chats", "keys", "notifications", "account" or "about". */
    data class Settings(val tab: String?) : Screen
}

/** Sheets that open over the chat. */
enum class Sheet { ModelPicker, Apps, ChatSettings }
