package com.openvibes.deskgeist

/** What the user types as a server address, made into a base URL (no trailing slash), or null when it is empty or can't work. */
fun cleanAddress(raw: String): String? {
    var s = raw.trim()
    if (s.isEmpty()) return null
    if (!Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://").containsMatchIn(s)) s = "http://$s"
    s = s.trimEnd('/')
    for (tail in listOf("/api/v1", "/app")) if (s.endsWith(tail)) s = s.removeSuffix(tail).trimEnd('/')
    val scheme = s.substringBefore("://").lowercase()
    val host = s.substringAfter("://").substringBefore('/')
    if ((scheme != "http" && scheme != "https") || host.isBlank() || host.startsWith(":") || host.any { it.isWhitespace() }) return null
    return s
}

/** The same address with Deskgeist's own port, for someone who left it out; null when a port or a path was given. */
fun withUsualPort(base: String): String? {
    val rest = base.substringAfter("://")
    val host = rest.substringBefore('/')
    if (!base.startsWith("http://", ignoreCase = true) || '/' in rest || Regex(":\\d+$").containsMatchIn(host)) return null
    return "$base:8920"
}
