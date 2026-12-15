package com.openvibes.deskgeist

import org.junit.Assert.assertEquals
import org.junit.Test

class TexTest {
    private fun t(s: String) = Tex.convert(s)

    @Test fun powersAndSubscripts() {
        assertEquals("x²", t("x^2"))
        assertEquals("e^(iπ)", t("e^{i\\pi}"))
        assertEquals("a₁ + b₂", t("a_1 + b_{2}"))
        assertEquals("x²⁺ʸ", t("x^{2+y}"))
        assertEquals("x_q", t("x_{q}"))
    }

    @Test fun fractions() {
        assertEquals("1/2", t("\\frac{1}{2}"))
        assertEquals("(a+b)/c", t("\\frac{a+b}{c}"))
        assertEquals("(a+b)/(c−d)", t("\\frac{a+b}{c-d}"))
    }

    @Test fun roots() {
        assertEquals("√2", t("\\sqrt{2}"))
        assertEquals("√(x+1)", t("\\sqrt{x+1}"))
        assertEquals("∛8", t("\\sqrt[3]{8}"))
    }

    @Test fun greekAndOperators() {
        assertEquals("α + β ≤ γ × δ", t("\\alpha + \\beta \\leq \\gamma \\times \\delta"))
        assertEquals("∑ᵢ₌₀ⁿ xᵢ", t("\\sum_{i=0}^{n} x_i"))
        assertEquals("∞", t("\\infty"))
        assertEquals("sin x", t("\\sin x"))
    }

    @Test fun textAndSpacingCommands() {
        assertEquals("speed = d/t", t("\\text{speed} = \\frac{d}{t}"))
        assertEquals("a b", t("a\\,b"))
    }

    @Test fun plainTextIsUntouched() {
        assertEquals("hello world", t("hello world"))
    }
}
