package com.taskwork.core.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedTextRulesTest {

    @Test
    fun ignoresBlankAndRemovesNulCharacters() {
        assertNull(SharedTextRules.clean(null))
        assertNull(SharedTextRules.clean("  \n "))
        assertEquals("hello", SharedTextRules.clean("\u0000 hello "))
    }

    @Test
    fun normalizesLineEndingsAndCapsLongInput() {
        assertEquals("a\nb", SharedTextRules.clean("a\r\nb"))
        val cleaned = SharedTextRules.clean("x".repeat(SharedTextRules.MAX_CHARS + 50))!!
        assertTrue(cleaned.length <= SharedTextRules.MAX_CHARS)
        assertTrue(cleaned.endsWith("已截断）"))
    }

    @Test
    fun mergePreservesExistingDraftAndAvoidsExactTailDuplicate() {
        assertEquals("shared", SharedTextRules.mergeDraft("  ", "shared"))
        assertEquals("draft\n\nshared", SharedTextRules.mergeDraft("draft", "shared"))
        assertEquals("draft\n\nshared", SharedTextRules.mergeDraft("draft\n\nshared", "shared"))
    }
}
