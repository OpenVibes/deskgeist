package com.openvibes.deskgeist

import org.json.JSONObject

/** JSON from the server → the classes in Model.kt. Unknown fields are ignored, missing ones get a calm default. */
object Parse {
    fun user(o: JSONObject) = User(o.long("id"), o.str("email"), o.str("name"))

    fun health(o: JSONObject) = Health(o.str("app"), o.str("version"), o.bool("ok"))

    fun gpu(o: JSONObject?): Gpu? = o?.let { Gpu(it.str("name"), it.long("total"), it.long("used"), it.intOrNull("util"), it.intOrNull("temp")) }

    fun engine(o: JSONObject?) = Engine(o?.bool("ok", true) ?: true, o?.strOrNull("version"), o?.strOrNull("error"))

    fun model(o: JSONObject) = ModelInfo(
        id = o.str("id"), provider = o.str("provider"), providerName = o.str("provider_name"), name = o.str("name", o.str("id")),
        family = o.str("family"), params = o.str("params"), quant = o.str("quant"), size = o.longOrNull("size"), maxCtx = o.intOrNull("max_ctx"),
        caps = o.strings("caps").toSet(),
        loaded = o.obj("loaded")?.let { Loaded(it.int("ctx"), it.long("size"), it.longOrNull("vram")) },
        fit = o.strOrNull("fit"), cloud = o.bool("cloud"), settings = o.obj("settings")?.toMap().orEmpty(),
        hidden = o.bool("hidden"), tint = o.str("tint", "#F1E9D6"),
    )

    fun models(o: JSONObject) = ModelList(o.list("models").map(::model), o.strOrNull("default_model"), engine(o.obj("engine")), gpu(o.obj("gpu")))

    fun modelDetail(o: JSONObject) = ModelDetail(model(o.getJSONObject("model")), o.obj("defaults")?.toMap().orEmpty(), o.str("license"), o.str("about"))

    fun catalog(o: JSONObject) = o.list("items").map {
        CatalogItem(it.str("name"), it.str("title", it.str("name")), it.str("blurb"), it.str("params"), it.longOrNull("size"), it.strings("caps").toSet(),
            it.bool("installed"), it.strOrNull("fit"), it.str("tint", "#F1E9D6"))
    }

    fun hfRepos(o: JSONObject) = o.list("items").map { HfRepo(it.str("repo"), it.long("downloads"), it.long("likes")) }
    fun hfFiles(o: JSONObject) = o.list("items").map { HfFile(it.str("quant"), it.longOrNull("size"), it.strOrNull("fit"), it.str("pull")) }

    fun pull(o: JSONObject) = Pull(o.opt("id").toString(), o.str("name"), o.str("status"), o.long("done"), o.long("total"), o.long("speed"), o.strOrNull("error"))
    fun pulls(o: JSONObject) = o.list("pulls").map(::pull)

    fun settings(o: JSONObject) = SettingsPage(
        o.obj("settings")?.toMap().orEmpty(), o.list("spec").map(::specItem), o.list("presets").map(::preset), o.strOrNull("default_model"),
    )

    private fun specItem(o: JSONObject) = SpecItem(
        key = o.str("key"), label = o.str("label"), group = o.str("group"), type = o.str("type"),
        min = o.double("min"), max = o.double("max"), step = o.double("step"),
        options = o.list("options").map { SpecOption(it.str("value"), it.str("label")) },
        unit = o.strOrNull("unit"), default = if (o.isNull("default")) null else o.get("default"), help = o.str("help"), localOnly = o.bool("local_only"),
    )

    fun preset(o: JSONObject) = Preset(o.long("id"), o.str("name"), o.obj("settings")?.toMap().orEmpty(), o.bool("builtin"))

    fun chatRow(o: JSONObject) = ChatRow(
        id = o.long("id"), title = o.str("title"), model = o.str("model"), pinned = o.bool("pinned"),
        createdAt = o.str("created_at"), updatedAt = o.str("updated_at"), snippet = o.str("snippet"),
        state = o.strOrNull("state"), trashed = !o.isNull("trashed_at"),
    )

    fun chatPage(o: JSONObject) = ChatPage(o.list("chats").map(::chatRow), o.bool("more"))

    fun context(o: JSONObject?) = o?.let { ChatContext(it.int("used"), it.int("limit"), it.int("dropped")) }

    fun chat(o: JSONObject) = Chat(
        row = chatRow(o), settings = o.obj("settings")?.toMap().orEmpty(),
        connectors = o.optJSONArray("connectors")?.let { a -> List(a.length()) { a.optLong(it) } },
        messages = o.list("messages").map(::message),
        run = o.obj("run")?.let { RunRef(it.str("id"), it.long("message_id"), it.str("state")) },
        context = context(o.obj("context")),
    )

    fun file(o: JSONObject) = FileRef(o.str("id"), o.str("name"), o.str("mime"), o.long("size"), o.str("kind"), o.str("url"))

    fun message(o: JSONObject) = Message(
        id = o.long("id"), chatId = o.long("chat_id"), parentId = o.longOrNull("parent_id"), role = o.str("role"), model = o.str("model"),
        parts = o.optJSONArray("parts")?.let { a -> List(a.length()) { part(a.getJSONObject(it)) } }.orEmpty(),
        files = o.list("files").map(::file), status = o.str("status", "done"), error = o.strOrNull("error"),
        stats = o.obj("stats")?.let(::stats), createdAt = o.str("created_at"),
        siblings = o.optJSONArray("siblings")?.let { a -> List(a.length()) { a.optLong(it) } }.orEmpty(),
    )

    private fun stats(o: JSONObject) = Stats(o.int("prompt_tokens"), o.int("tokens"), o.double("tps"), o.longOrNull("first_ms"), o.longOrNull("total_ms"), o.int("steps"), o.intOrNull("ctx"))

    fun part(o: JSONObject): Part = when (o.str("type")) {
        "text" -> Part.Text(o.str("text"))
        "thinking" -> Part.Thinking(o.str("text"), o.longOrNull("ms"))
        "notice" -> Part.Notice(o.str("text"))
        "tool" -> Part.Tool(
            id = o.str("id"), connector = o.obj("connector")?.let { ConnectorRef(it.long("id"), it.str("name"), it.str("color", "#9AA39C")) },
            name = o.str("name"), title = o.str("title", o.str("name")), args = o.obj("args") ?: JSONObject(), status = o.str("status"),
            result = o.strOrNull("result"), ms = o.longOrNull("ms"), images = o.strings("images"),
        )
        else -> Part.Unknown
    }

    fun send(o: JSONObject) = SendResult(chatRow(o.getJSONObject("chat")), o.str("run_id"), o.obj("user")?.let(::message), message(o.getJSONObject("message")))

    fun connector(o: JSONObject) = Connector(
        id = o.long("id"), name = o.str("name"), url = o.str("url"), color = o.str("color", "#9AA39C"), enabled = o.bool("enabled"), defaultOn = o.bool("default_on"),
        auth = o.str("auth", "none"), headerName = o.str("header_name"), hasKey = o.bool("has_key"), status = o.str("status"), error = o.strOrNull("error"),
        about = o.str("about"), tools = o.list("tools").map { ToolInfo(it.str("name"), it.str("title", it.str("name")), it.str("description"), it.bool("writes"), it.str("policy", "ask")) },
        tokens = o.int("tokens"), checkedAt = o.strOrNull("checked_at"),
    )

    fun connectors(o: JSONObject) = ConnectorList(
        o.list("connectors").map(::connector),
        o.list("catalog").map { CatalogApp(it.str("slug"), it.str("name"), it.str("about"), it.str("color", "#9AA39C"), it.str("url"), it.bool("found"), it.bool("connected"), it.str("key_prefix"), it.str("key_where")) },
    )

    fun provider(o: JSONObject) = Provider(
        o.opt("id").toString(), o.str("name"), o.str("base_url"), o.bool("has_key"), o.bool("enabled"),
        o.list("models").map { ProviderModel(it.str("id"), it.bool("on")) }, o.strOrNull("error"),
    )

    fun providers(o: JSONObject) = ProviderList(
        o.list("providers").map(::provider),
        o.list("templates").map { ProviderTemplate(it.str("slug"), it.str("name"), it.str("base_url"), it.str("key_where")) },
    )

    fun apiKey(o: JSONObject) = ApiKey(o.opt("id").toString(), o.str("name"), o.str("scope"), o.str("prefix"), o.strOrNull("last_used_at"))
    fun apiKeys(o: JSONObject) = o.list("keys").map(::apiKey)
}
