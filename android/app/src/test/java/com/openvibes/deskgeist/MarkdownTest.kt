package com.openvibes.deskgeist

import org.junit.Assert.*
import org.junit.Test

class MarkdownTest {
    @Test fun headingParagraphAndEmphasis() {
        val b = Markdown.parse("# Title\n\nSome **bold**, *italic*, ~~gone~~ and `code`.")
        assertEquals(2, b.size)
        assertEquals(1, (b[0] as Heading).level)
        val inl = (b[1] as Para).inl
        assertTrue(inl.any { it is Inline.Bold })
        assertTrue(inl.any { it is Inline.Italic })
        assertTrue(inl.any { it is Inline.Strike })
        assertEquals("code", (inl.first { it is Inline.Code } as Inline.Code).s)
    }

    @Test fun nestedAndNumberedLists() {
        val b = Markdown.parse("1. one\n2. two\n   - inner a\n   - inner b\n3. three")
        val l = b.single() as MdList
        assertTrue(l.ordered)
        assertEquals(3, l.items.size)
        val inner = l.items[1].blocks.filterIsInstance<MdList>().single()
        assertFalse(inner.ordered)
        assertEquals(2, inner.items.size)
    }

    @Test fun taskList() {
        val l = Markdown.parse("- [x] done\n- [ ] todo\n- plain").single() as MdList
        assertEquals(listOf(true, false, null), l.items.map { it.task })
    }

    @Test fun tableWithAlignment() {
        val t = Markdown.parse("| App | State | Up |\n|:---|:---:|---:|\n| Notes | live | 99.9% |\n| Film | **down** | 97% |").single() as MdTable
        assertEquals(3, t.header.size)
        assertEquals(listOf(Align.Start, Align.Center, Align.End), t.aligns)
        assertEquals(2, t.rows.size)
        assertTrue(t.rows[1][1].any { it is Inline.Bold })
    }

    @Test fun tableFromTheDemoServer() {
        val msg = Parse.chat(Samples.json("chat6.json").getJSONObject("chat")).messages.last()
        val blocks = Markdown.parse(msg.said)
        assertTrue(blocks.first() is Para)
        assertEquals(4, (blocks[1] as MdTable).rows.size)
    }

    @Test fun unclosedFenceWhileStreaming() {
        val c = Markdown.parse("Here:\n\n```python\ndef f(x):\n    return x").last() as CodeBlock
        assertEquals("python", c.lang)
        assertFalse(c.closed)
        assertEquals("def f(x):\n    return x", c.code)
        val done = Markdown.parse("```python\nprint(1)\n```\n\nafter")
        assertTrue((done[0] as CodeBlock).closed)
        assertEquals("print(1)", (done[0] as CodeBlock).code)
        assertTrue(done[1] is Para)
    }

    @Test fun quoteAndRule() {
        val b = Markdown.parse("> quoted\n> more\n\n---\n\nend")
        assertTrue(b[0] is Quote)
        assertTrue(b[1] is Rule)
        assertTrue(b[2] is Para)
    }

    @Test fun linksAndImagesBecomeLinks() {
        val inl = (Markdown.parse("See [the docs](https://example.com/a) and ![cat](https://example.com/c.png) or https://example.com/b.").single() as Para).inl
        val links = inl.filterIsInstance<Inline.Link>()
        assertEquals(listOf("https://example.com/a", "https://example.com/c.png", "https://example.com/b"), links.map { it.url })
    }

    @Test fun snakeCaseIsNotItalic() {
        val inl = (Markdown.parse("use snake_case_name here").single() as Para).inl
        assertEquals(listOf(Inline.Text("use snake_case_name here")), inl)
    }

    @Test fun pricesStayText() {
        val inl = (Markdown.parse("It costs \$6 and \$7 in total.").single() as Para).inl
        assertEquals(listOf<Inline>(Inline.Text("It costs \$6 and \$7 in total.")), inl)
    }

    @Test fun mathInlineAndBlock() {
        val inl = (Markdown.parse("Then \$x^2\$ and \\(a_1\\).").single() as Para).inl
        assertEquals(listOf("x²", "a₁"), inl.filterIsInstance<Inline.Math>().map { it.s })
        val b = Markdown.parse("\$\$\n\\frac{a}{b}\n\$\$").single()
        assertEquals("a/b", (b as MathBlock).text)
        assertEquals("π", (Markdown.parse("\\[\\pi\\]").single() as MathBlock).text)
    }

    @Test fun unchangedBlocksAreReusedWhileStreaming() {
        val first = Markdown.parse("# Title\n\nA paragraph.\n\nSecond par")
        val next = Markdown.update(first, "# Title\n\nA paragraph.\n\nSecond paragraph grows")
        assertSame(first[0], next[0])
        assertSame(first[1], next[1])
        assertNotSame(first[2], next[2])
        assertEquals("Second paragraph grows", ((next[2] as Para).inl.single() as Inline.Text).s)
    }

    @Test fun softBreaksAreKept() {
        val inl = (Markdown.parse("one\ntwo").single() as Para).inl
        assertEquals(listOf(Inline.Text("one"), Inline.Break, Inline.Text("two")), inl)
    }

    @Test fun highlightFindsKeywordsStringsAndComments() {
        val code = "def f(x):  # hi\n    return \"a\" + 12"
        val kinds = Highlight.spans(code, "python").map { it.kind to code.substring(it.start, it.end) }
        assertTrue(kinds.contains(Tok.Keyword to "def"))
        assertTrue(kinds.contains(Tok.Func to "f"))
        assertTrue(kinds.contains(Tok.Comment to "# hi"))
        assertTrue(kinds.contains(Tok.Str to "\"a\""))
        assertTrue(kinds.contains(Tok.Num to "12"))
        assertTrue(Highlight.spans("anything", "text").isEmpty())
    }
}
