package com.michat.automator.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyMatcherTest {

    private fun fuzzy(msg: String, vararg t: String) = t.any { ReplyMatcher.matches(msg, it, MatchMode.FUZZY) }
    private fun contains(msg: String, vararg t: String) = t.any { ReplyMatcher.matches(msg, it, MatchMode.CONTAINS) }
    private fun exact(msg: String, vararg t: String) = t.any { ReplyMatcher.matches(msg, it, MatchMode.EXACT) }

    @Test fun `kasus user - di mna cocok sama dimana`() {
        assertTrue(fuzzy("di mna?", "dmn", "dmna", "dimana"))
        assertTrue(fuzzy("kamu di mna kak", "dimana"))
        assertTrue(fuzzy("dmna", "dimana"))
        assertTrue(fuzzy("dimanaa??", "dimana"))
        assertTrue(fuzzy("Di mana?", "dimana"))
    }

    @Test fun `fleksibel tidak nyasar`() {
        assertFalse(fuzzy("admin dong", "dimana"))
        assertFalse(fuzzy("lagu apa", "lagi"))
        assertFalse(fuzzy("wah keren", "wa"))
        assertFalse(fuzzy("ok", "p"))
    }

    @Test fun `variasi ketikan lain`() {
        assertTrue(fuzzy("lg ap", "lagi apa"))
        assertTrue(fuzzy("brpa kak", "berapa"))
        assertTrue(fuzzy("nomer wa dong", "nomor"))
        assertTrue(fuzzy("salken ya", "salken"))
        assertTrue(fuzzy("pppp", "p"))
    }

    @Test fun `mode ada katanya`() {
        assertTrue(contains("lagi dimana", "dimana"))
        assertFalse(contains("di mna", "dimana"))
        assertFalse(contains("wah", "wa"))
    }

    @Test fun `mode persis`() {
        assertTrue(exact("P", "p"))
        assertTrue(exact("pp", "p"))
        assertFalse(exact("p kak", "p"))
    }
}
