package com.openvibes.deskgeist

enum class Tok { Plain, Comment, Str, Num, Keyword, Func }

data class Span(val kind: Tok, val start: Int, val end: Int)

/** A small highlighter, ported from highlight() in js/md.js: comments, strings, numbers, keywords and calls. */
object Highlight {
    private val keywords = (
        "abstract and as assert async await begin break case catch class const continue debugger def default defer del delete do done echo elif else end enum esac " +
            "except export extends false fi final finally fn for foreach from fun func function global go if impl implements import in include instanceof interface is " +
            "lambda let local loop match mod module mut namespace new nil none nonlocal not null or package pass private protected pub public raise readonly ref return " +
            "self select static struct super switch then this throw trait true try type typeof undefined union unless unsafe until use using val var virtual void " +
            "volatile when where while with yield SELECT FROM WHERE INSERT INTO VALUES UPDATE SET DELETE CREATE TABLE JOIN LEFT RIGHT INNER ON GROUP BY ORDER LIMIT " +
            "AND OR NOT NULL AS None True False"
        ).split(" ").toSet()

    private val hashLang = Regex("^(py|python|sh|bash|zsh|shell|ya?ml|toml|rb|ruby|r|dockerfile|makefile|conf|ini|perl)$", RegexOption.IGNORE_CASE)
    private val sqlLang = Regex("sql|lua|haskell|hs", RegexOption.IGNORE_CASE)
    private val plainLang = Regex("^(text|txt|plain|md|markdown|)$", RegexOption.IGNORE_CASE)

    private val cache = HashMap<String, Regex>()

    private fun regex(lang: String): Regex {
        val comment = when {
            hashLang.matches(lang) -> "#[^\\n]*"
            sqlLang.containsMatchIn(lang) -> "--[^\\n]*"
            else -> "//[^\\n]*|/\\*[\\s\\S]*?(?:\\*/|\\z)|<!--[\\s\\S]*?(?:-->|\\z)"
        }
        return cache.getOrPut(comment) {
            val string = "\"\"\"[\\s\\S]*?(?:\"\"\"|\\z)|'''[\\s\\S]*?(?:'''|\\z)|\"(?:\\\\.|[^\"\\\\\\n])*\"?|'(?:\\\\.|[^'\\\\\\n])*'?|`(?:\\\\.|[^`\\\\])*`?"
            val number = "\\b(0x[\\da-f]+|\\d[\\d_]*(?:\\.\\d+)?(?:e[+-]?\\d+)?)\\b"
            val ident = "([A-Za-z_$][\\w$]*)(?=(\\s*\\()?)"
            Regex("($comment)|($string)|$number|$ident", RegexOption.IGNORE_CASE)
        }
    }

    /** Spans of the code that are not plain text, in order. */
    fun spans(code: String, lang: String): List<Span> {
        if (plainLang.matches(lang)) return emptyList()
        val out = ArrayList<Span>()
        for (m in regex(lang).findAll(code)) {
            val g = m.groups
            val kind = when {
                g[1] != null -> Tok.Comment
                g[2] != null -> Tok.Str
                g[3] != null -> Tok.Num
                g[4]?.value in keywords -> Tok.Keyword
                g[5] != null && g[5]!!.value.isNotEmpty() -> Tok.Func
                else -> Tok.Plain
            }
            if (kind != Tok.Plain) out.add(Span(kind, m.range.first, m.range.last + 1))
        }
        return out
    }
}
