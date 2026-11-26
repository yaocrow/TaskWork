package com.taskwork.core.artifact

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtifactDraftFactoryTest {

    @Test
    fun `single fenced code block becomes a source file`() {
        val message = """
            下面是一个可直接运行的示例：
            ```kotlin
            fun main() {
                println("hi")
            }
            ```
        """.trimIndent()

        val draft = ArtifactDraftFactory.fromMessage(message, "assistant")

        assertEquals("kt", draft.extension)
        assertEquals(ArtifactKind.CODE, draft.kind)
        assertTrue(draft.content.startsWith("fun main()"))
        assertTrue(draft.baseName.contains("示例"))
    }

    @Test
    fun `markdown table becomes escaped csv`() {
        val message = """
            # 库存表

            | 名称 | 数量 |
            | --- | ---: |
            | 苹果 | 3 |
            | 梨,大 | 5 |
        """.trimIndent()

        val draft = ArtifactDraftFactory.fromMessage(message, "assistant")

        assertEquals("csv", draft.extension)
        assertEquals(ArtifactKind.CSV, draft.kind)
        assertEquals("库存表", draft.baseName)
        assertEquals("名称,数量\n苹果,3\n\"梨,大\",5", draft.content)
    }

    @Test
    fun `plain report stays markdown`() {
        val message = "# 本周工作\n\n完成了文件产物库。"

        val draft = ArtifactDraftFactory.fromMessage(message, "assistant")

        assertEquals("md", draft.extension)
        assertEquals(ArtifactKind.MARKDOWN, draft.kind)
        assertEquals("本周工作", draft.baseName)
        assertEquals(message, draft.content)
    }

    @Test
    fun `whole json object becomes json`() {
        val message = """{"name":"TaskWork","version":0.45}"""

        val draft = ArtifactDraftFactory.fromMessage(message, "assistant")

        assertEquals("json", draft.extension)
        assertEquals(ArtifactKind.JSON, draft.kind)
        assertEquals("JSON 数据", draft.baseName)
        assertEquals(message, draft.content)
    }

    @Test
    fun `two fences keep the surrounding report as markdown`() {
        val message = """
            # 两个示例

            ```kotlin
            val a = 1
            ```

            ```json
            {"a": 1}
            ```
        """.trimIndent()

        val draft = ArtifactDraftFactory.fromMessage(message, "assistant")

        assertEquals("md", draft.extension)
        assertEquals(message, draft.content)
    }

    @Test
    fun `escaped pipe stays inside one csv cell`() {
        val message = """
            | 名称 | 说明 |
            | --- | --- |
            | A | a \| b |
        """.trimIndent()

        val draft = ArtifactDraftFactory.fromMessage(message, "assistant")

        assertEquals("csv", draft.extension)
        assertEquals("名称,说明\nA,a | b", draft.content)
    }
}
