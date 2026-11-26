package com.taskwork.data.prompts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptTemplateTest {

    @Test
    fun builtInTemplatesHaveUniqueIdsAndPrompts() {
        assertTrue(PromptTemplateCatalog.builtIn.size >= 8)
        assertEquals(
            PromptTemplateCatalog.builtIn.size,
            PromptTemplateCatalog.builtIn.map { it.id }.distinct().size
        )
        assertTrue(PromptTemplateCatalog.builtIn.all { it.title.isNotBlank() && it.prompt.isNotBlank() })
    }

    @Test
    fun codecRoundTripsCustomTemplates() {
        val custom = listOf(
            PromptTemplate("custom-1", "我的模板", "请总结下面内容", false),
            PromptTemplate("custom-2", "另一个", "请翻译下面内容", false)
        )
        val decoded = PromptTemplateCodec.decode(PromptTemplateCodec.encode(custom))
        assertEquals(custom, decoded)
    }

    @Test
    fun corruptJsonNeverCrashesOrLeaksBlankRows() {
        assertEquals(emptyList<PromptTemplate>(), PromptTemplateCodec.decode("{not json"))
        assertEquals(emptyList<PromptTemplate>(), PromptTemplateCodec.decode(null))
        val decoded = PromptTemplateCodec.decode(
            """[{"id":"custom-1","title":" ","prompt":"x"},{"id":"custom-2","title":"ok","prompt":""}]"""
        )
        assertEquals(emptyList<PromptTemplate>(), decoded)
    }

    @Test
    fun mergeKeepsBuiltInsFirstAndDropsBuiltInIdsFromStorage() {
        val custom = listOf(
            PromptTemplate("builtin-summary", "伪造内置", "不应出现", false),
            PromptTemplate("custom-1", "我的模板", "内容", false)
        )
        val merged = PromptTemplateCatalog.merge(custom)
        assertEquals(PromptTemplateCatalog.builtIn.size + 1, merged.size)
        assertTrue(merged.take(PromptTemplateCatalog.builtIn.size).all { it.builtIn })
        assertEquals("custom-1", merged.last().id)
    }

    @Test
    fun validationTrimsAndRejectsEmptyOrOversizedInput() {
        val valid = PromptTemplateRules.validate("  我的模板 ", "  内容  ")
        assertTrue(valid is PromptTemplateRules.Result.Valid)
        valid as PromptTemplateRules.Result.Valid
        assertEquals("我的模板", valid.title)
        assertEquals("内容", valid.prompt)

        assertTrue(
            PromptTemplateRules.validate("", "内容") is PromptTemplateRules.Result.Invalid
        )
        assertTrue(
            PromptTemplateRules.validate("标题", "  ") is PromptTemplateRules.Result.Invalid
        )
        assertTrue(
            PromptTemplateRules.validate("x".repeat(PromptTemplateRules.MAX_TITLE_CHARS + 1), "内容")
                is PromptTemplateRules.Result.Invalid
        )
        assertTrue(
            PromptTemplateRules.validate(
                "标题",
                "x".repeat(PromptTemplateRules.MAX_PROMPT_CHARS + 1)
            ) is PromptTemplateRules.Result.Invalid
        )
    }
}
