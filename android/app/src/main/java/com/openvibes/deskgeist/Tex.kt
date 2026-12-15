package com.openvibes.deskgeist

/** Common LaTeX → readable Unicode text: super/subscripts, fractions, roots, Greek letters and operators. */
object Tex {
    private val sup = mapOf(
        '0' to '⁰', '1' to '¹', '2' to '²', '3' to '³', '4' to '⁴', '5' to '⁵', '6' to '⁶', '7' to '⁷', '8' to '⁸', '9' to '⁹',
        '+' to '⁺', '-' to '⁻', '−' to '⁻', '=' to '⁼', '(' to '⁽', ')' to '⁾', 'n' to 'ⁿ', 'i' to 'ⁱ',
        'a' to 'ᵃ', 'b' to 'ᵇ', 'c' to 'ᶜ', 'd' to 'ᵈ', 'e' to 'ᵉ', 'f' to 'ᶠ', 'g' to 'ᵍ', 'h' to 'ʰ', 'j' to 'ʲ', 'k' to 'ᵏ',
        'l' to 'ˡ', 'm' to 'ᵐ', 'o' to 'ᵒ', 'p' to 'ᵖ', 'r' to 'ʳ', 's' to 'ˢ', 't' to 'ᵗ', 'u' to 'ᵘ', 'v' to 'ᵛ', 'w' to 'ʷ',
        'x' to 'ˣ', 'y' to 'ʸ', 'z' to 'ᶻ',
    )
    private val sub = mapOf(
        '0' to '₀', '1' to '₁', '2' to '₂', '3' to '₃', '4' to '₄', '5' to '₅', '6' to '₆', '7' to '₇', '8' to '₈', '9' to '₉',
        '+' to '₊', '-' to '₋', '−' to '₋', '=' to '₌', '(' to '₍', ')' to '₎',
        'a' to 'ₐ', 'e' to 'ₑ', 'h' to 'ₕ', 'i' to 'ᵢ', 'j' to 'ⱼ', 'k' to 'ₖ', 'l' to 'ₗ', 'm' to 'ₘ', 'n' to 'ₙ', 'o' to 'ₒ',
        'p' to 'ₚ', 'r' to 'ᵣ', 's' to 'ₛ', 't' to 'ₜ', 'u' to 'ᵤ', 'v' to 'ᵥ', 'x' to 'ₓ',
    )

    private val symbols: Map<String, String> = buildMap {
        val greek = "alpha α beta β gamma γ delta δ epsilon ε varepsilon ε zeta ζ eta η theta θ vartheta ϑ iota ι kappa κ lambda λ mu μ nu ν xi ξ " +
            "pi π varpi ϖ rho ρ sigma σ varsigma ς tau τ upsilon υ phi φ varphi φ chi χ psi ψ omega ω " +
            "Gamma Γ Delta Δ Theta Θ Lambda Λ Xi Ξ Pi Π Sigma Σ Upsilon Υ Phi Φ Psi Ψ Omega Ω"
        greek.split(" ").chunked(2).forEach { put(it[0], it[1]) }
        val ops = "times × cdot · div ÷ pm ± mp ∓ leq ≤ le ≤ geq ≥ ge ≥ neq ≠ ne ≠ approx ≈ equiv ≡ sim ∼ propto ∝ ll ≪ gg ≫ " +
            "infty ∞ partial ∂ nabla ∇ sum ∑ prod ∏ int ∫ iint ∬ oint ∮ in ∈ notin ∉ subset ⊂ subseteq ⊆ supset ⊃ supseteq ⊇ cup ∪ cap ∩ " +
            "emptyset ∅ forall ∀ exists ∃ neg ¬ land ∧ lor ∨ to → rightarrow → leftarrow ← leftrightarrow ↔ Rightarrow ⇒ Leftarrow ⇐ " +
            "Leftrightarrow ⇔ implies ⟹ iff ⟺ mapsto ↦ uparrow ↑ downarrow ↓ ldots … dots … cdots ⋯ vdots ⋮ ddots ⋱ circ ∘ bullet • " +
            "star ⋆ ast ∗ angle ∠ perp ⊥ parallel ∥ degree ° prime ′ hbar ℏ ell ℓ Re ℜ Im ℑ aleph ℵ langle ⟨ rangle ⟩ lceil ⌈ rceil ⌉ lfloor ⌊ rfloor ⌋ " +
            "oplus ⊕ otimes ⊗ because ∵ therefore ∴ quad   qquad   "
        ops.split(" ").chunked(2).forEach { put(it[0], it[1]) }
        for (name in listOf("sin", "cos", "tan", "cot", "sec", "csc", "log", "ln", "exp", "lim", "max", "min", "det", "gcd", "arcsin", "arccos", "arctan", "sinh", "cosh", "tanh", "sup", "inf", "arg", "dim", "ker", "deg", "Pr", "mod")) put(name, name)
    }

    private val combining = mapOf("hat" to '̂', "bar" to '̄', "overline" to '̄', "vec" to '⃗', "tilde" to '̃', "dot" to '̇', "ddot" to '̈', "widehat" to '̂', "widetilde" to '̃')
    private val wrappers = setOf("text", "mathrm", "mathbf", "mathit", "mathcal", "mathbb", "mathsf", "mathtt", "textbf", "textit", "operatorname", "boldsymbol", "bm", "displaystyle", "textstyle", "limits", "mbox")
    private val dropped = setOf("left", "right", "big", "Big", "bigg", "Bigg", "bigl", "bigr", "displaystyle", "textstyle", "limits", "nolimits")

    fun convert(src: String): String = Parser(src).run().replace(Regex("[ \t]+"), " ").trim()

    private fun simple(s: String) = s.isNotEmpty() && s.all { it.isLetterOrDigit() || it == '.' || it == '′' }

    private fun script(s: String, table: Map<Char, Char>, mark: Char): String {
        val t = s.trim()
        if (t.isEmpty()) return ""
        if (t.all { it in table }) return t.map { table.getValue(it) }.joinToString("")
        return if (simple(t) && t.length == 1) "$mark$t" else "$mark($t)"
    }

    private class Parser(val s: String) {
        var i = 0

        fun run(): String {
            val sb = StringBuilder()
            while (i < s.length) item(sb)
            return sb.toString()
        }

        private fun group(): String {
            skipSpace()
            if (i >= s.length) return ""
            if (s[i] != '{') {
                if (s[i] == '\\') { val sb = StringBuilder(); item(sb); return sb.toString() }
                return s[i++].toString()
            }
            var depth = 0
            val start = i + 1
            while (i < s.length) {
                when (s[i]) { '{' -> depth++; '}' -> { depth--; if (depth == 0) break } }
                i++
            }
            val inner = s.substring(start, minOf(i, s.length))
            i++
            return Parser(inner).run().trim()
        }

        private fun skipSpace() { while (i < s.length && s[i] == ' ') i++ }

        private fun item(sb: StringBuilder) {
            val c = s[i]
            when {
                c == '\\' -> command(sb)
                c == '^' -> { i++; sb.append(script(group(), sup, '^')) }
                c == '_' -> { i++; sb.append(script(group(), sub, '_')) }
                c == '{' -> sb.append(group())
                c == '}' -> i++
                c == '~' -> { sb.append(' '); i++ }
                c == '-' && sb.isNotEmpty() && s.getOrNull(i + 1)?.let { it.isLetterOrDigit() || it == '\\' || it == '(' } == true -> { sb.append('−'); i++ }
                else -> { sb.append(c); i++ }
            }
        }

        private fun command(sb: StringBuilder) {
            i++
            if (i >= s.length) return
            val c = s[i]
            if (!c.isLetter()) {
                i++
                when (c) {
                    ',', ';', ':', '!', ' ' -> if (c != '!') sb.append(' ')
                    '\\' -> sb.append('\n')
                    '{', '}', '%', '$', '#', '&', '_' -> sb.append(c)
                    '|' -> sb.append('‖')
                    else -> sb.append(c)
                }
                return
            }
            val start = i
            while (i < s.length && s[i].isLetter()) i++
            val name = s.substring(start, i)
            when {
                name == "frac" || name == "dfrac" || name == "tfrac" -> {
                    val a = group(); val b = group()
                    sb.append(fractionText(a, b))
                }
                name == "sqrt" -> {
                    skipSpace()
                    var index = ""
                    if (i < s.length && s[i] == '[') {
                        val end = s.indexOf(']', i)
                        if (end > 0) { index = Parser(s.substring(i + 1, end)).run(); i = end + 1 }
                    }
                    val x = group()
                    val root = when (index) { "" , "2" -> "√"; "3" -> "∛"; "4" -> "∜"; else -> script(index, sup, '^') + "√" }
                    sb.append(root).append(if (simple(x)) x else "($x)")
                }
                name in combining -> {
                    val x = group()
                    sb.append(if (x.length == 1) x + combining.getValue(name) else "$x${combining.getValue(name)}")
                }
                name == "begin" || name == "end" -> group()
                name in dropped -> Unit
                name in wrappers -> sb.append(group())
                name in symbols -> {
                    sb.append(symbols.getValue(name))
                    if (symbols.getValue(name) == name && s.getOrNull(i)?.isLetterOrDigit() == true) sb.append(' ')
                }
                else -> sb.append(name)
            }
        }

        private fun fractionText(a: String, b: String): String {
            val x = if (simple(a)) a else "($a)"
            val y = if (simple(b)) b else "($b)"
            return "$x/$y"
        }
    }
}
