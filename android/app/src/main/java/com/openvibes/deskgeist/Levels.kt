package com.openvibes.deskgeist

/** Where a setting's value comes from when it isn't set at this level. */
data class Below(val value: Any?, val from: String)

/** Order: chat → model → your defaults → the model's own → the spec's default (CONTRACT, Settings). */
class Levels(
    private val spec: List<SpecItem>,
    private val defaults: Settings,
    private val model: ModelInfo? = null,
    private val modelOwn: Settings = emptyMap(),
) {
    private fun standard(key: String): Below {
        val d = spec.firstOrNull { it.key == key }?.default
        return Below(d, if (d == null) "" else "standard")
    }

    private fun fromOwn(key: String): Below? = modelOwn[key]?.let { Below(it, "the model's own") }
    private fun fromDefaults(key: String): Below? = defaults[key]?.let { Below(it, "your default") }

    /** For a single chat. */
    fun belowChat(key: String): Below =
        model?.settings?.get(key)?.let { Below(it, "from ${model.name}") } ?: fromDefaults(key) ?: fromOwn(key) ?: standard(key)

    /** For a model's own overrides. */
    fun belowModel(key: String): Below = fromDefaults(key) ?: fromOwn(key) ?: standard(key)

    /** For the defaults of every chat. */
    fun belowDefaults(key: String): Below {
        val d = spec.firstOrNull { it.key == key }?.default
        return Below(d, if (d == null) "the model decides" else "standard")
    }

    /** What really applies in a chat: its own value, else whatever is below. */
    fun effective(key: String, chat: Settings): Any? = chat[key] ?: belowChat(key).value

    companion object {
        fun show(s: SpecItem, v: Any?): String = when {
            v == null || v == "" -> "automatic"
            s.type == "bool" -> if (v == true) "on" else "off"
            s.key == "ctx" -> Fmt.tokens((v as? Number)?.toInt())
            s.type == "enum" -> s.options.firstOrNull { it.value == v }?.label ?: v.toString()
            v is List<*> -> v.joinToString(", ")
            v is Number && s.type == "int" -> v.toLong().toString()
            else -> v.toString()
        }
    }
}
