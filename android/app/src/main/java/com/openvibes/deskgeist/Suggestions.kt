package com.openvibes.deskgeist

/** The four ideas under the desk, from the connected apps (same texts and logic as ideas() in js/pages/chat.js). */
object Suggestions {
    private fun re(p: String) = Regex(p, RegexOption.IGNORE_CASE)

    private val ideas = listOf(
        re("webyard") to "Which of my apps are down?",
        re("smart ?mail") to "What needs a reply from me today?",
        re("paperloft|notes") to "What did I write in my notes this week?",
        re("smartshop|shop") to "What's the cheapest option on my shopping boards?",
        re("smart ?lab") to "How did my last runs go?",
        re("printify") to "What's waiting at the printer?",
        re("reelwell") to "Which films did I add last?",
        re("idlebeat") to "Which coding agents are waiting for me?",
        re("tasteful") to "Sum up my taste in web design.",
        re("appyard") to "Which of my apps got a new version lately?",
    )
    private val plain = listOf("Explain a context window like I'm ten", "Write a shell script that finds my biggest files", "Help me plan a quiet weekend")

    fun ideas(usableAppNames: List<String>): List<String> {
        val mine = ideas.filter { (r, _) -> usableAppNames.any { r.containsMatchIn(it) } }.map { it.second }
        return (mine + plain).take(4)
    }
}
