package com.taskwork.data.prompts

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * One reusable chat instruction. Built-in templates are shipped with the app and cannot be
 * edited; custom templates live in DataStore and can be changed or removed by the user.
 *
 * Only custom entries are serialized. `builtIn` is derived by [PromptTemplateCatalog] so an
 * old backup cannot turn a built-in template into an editable one.
 */
@Serializable
data class PromptTemplate(
    val id: String,
    val title: String,
    val prompt: String,
    val builtIn: Boolean = false
)

object PromptTemplateCatalog {

    val builtIn: List<PromptTemplate> = listOf(
        PromptTemplate(
            id = "builtin-summary",
            title = "总结要点",
            prompt = "请把下面的内容总结成 5 条以内的要点：先给一句话结论，再列关键细节。" +
                "只使用原文已有的事实，不要编造，也不要重复原文。\n\n",
            builtIn = true
        ),
        PromptTemplate(
            id = "builtin-explain",
            title = "从零讲清楚",
            prompt = "请把下面的概念从零讲清楚：先用一句话定义，再给一个生活化例子，" +
                "然后说明它和相近概念的区别，最后列出 3 个常见误区。\n\n",
            builtIn = true
        ),
        PromptTemplate(
            id = "builtin-code-review",
            title = "代码审查",
            prompt = "请审查下面的代码：按严重程度列出问题，指出具体函数或行，" +
                "说明触发条件和影响，并给出修改后的关键代码。不要只评论代码风格。\n\n",
            builtIn = true
        ),
        PromptTemplate(
            id = "builtin-translate",
            title = "翻译成中文",
            prompt = "请把下面的内容翻译成自然、准确的中文。保留代码、命令、专有名词、" +
                "数字和单位不变；原文有歧义时在译文后用一行说明。\n\n",
            builtIn = true
        ),
        PromptTemplate(
            id = "builtin-weekly",
            title = "整理周报",
            prompt = "请把下面的零散记录整理成一份周报，分成四块：本周完成、关键进展、" +
                "风险或阻塞、下周计划。语气简洁，能量化的地方保留数字。\n\n",
            builtIn = true
        ),
        PromptTemplate(
            id = "builtin-plan",
            title = "制定 7 天计划",
            prompt = "请为下面的目标制定一个 7 天可执行计划：每天只安排 1 个主要任务，" +
                "写清预计时长、完成标准和检查方式。计划要现实，不要把一天排满。\n\n",
            builtIn = true
        ),
        PromptTemplate(
            id = "builtin-minutes",
            title = "整理会议纪要",
            prompt = "请把下面的会议记录整理成纪要，分成：结论、待办事项（负责人和截止时间）、" +
                "风险、待确认问题。原文没有的信息标注“未明确”，不要替人补全。\n\n",
            builtIn = true
        ),
        PromptTemplate(
            id = "builtin-polish",
            title = "润色文字",
            prompt = "请润色下面的文字：保持原意和事实不变，去掉空话、重复和生硬表达，" +
                "调整段落顺序让逻辑更顺，最后只输出一版可直接使用的终稿。\n\n",
            builtIn = true
        ),
        PromptTemplate(
            id = "builtin-compare",
            title = "对比方案",
            prompt = "请对比下面的方案：从成本、收益、风险和维护难度四个维度做一张表，" +
                "再给出推荐及理由。信息不足的地方明确写出假设，不要凭感觉打分。\n\n",
            builtIn = true
        ),
        PromptTemplate(
            id = "builtin-quiz",
            title = "出题自测",
            prompt = "请根据下面的内容出 5 道自测题，覆盖核心概念，难度从易到难。" +
                "先只给题目，再在最后统一给答案和简要解析。\n\n",
            builtIn = true
        )
    )

    /** Built-ins first, then custom entries in the order the user saved them. */
    fun merge(custom: List<PromptTemplate>): List<PromptTemplate> {
        val builtInIds = builtIn.mapTo(HashSet()) { it.id }
        return builtIn + custom
            .asSequence()
            .filter { it.id !in builtInIds && it.title.isNotBlank() && it.prompt.isNotBlank() }
            .distinctBy { it.id }
            .toList()
    }

    fun isBuiltIn(id: String): Boolean = builtIn.any { it.id == id }
}

object PromptTemplateCodec {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    /** Corrupt or empty DataStore content must never take down the chat screen. */
    fun decode(raw: String?): List<PromptTemplate> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<PromptTemplate>>(raw)
        }.getOrDefault(emptyList()).filter {
            it.id.isNotBlank() && it.title.isNotBlank() && it.prompt.isNotBlank()
        }
    }

    fun encode(templates: List<PromptTemplate>): String =
        json.encodeToString(templates)
}

object PromptTemplateRules {

    const val MAX_TITLE_CHARS = 30
    const val MAX_PROMPT_CHARS = 4_000
    const val MAX_CUSTOM_TEMPLATES = 50

    sealed interface Result {
        data class Valid(val title: String, val prompt: String) : Result
        data class Invalid(val message: String) : Result
    }

    /**
     * Normalizes input and applies the limits shared by the add and edit paths. Title
     * uniqueness is checked by the repository because it needs the current list.
     */
    fun validate(title: String, prompt: String, maxPromptChars: Int = MAX_PROMPT_CHARS): Result {
        val cleanTitle = title.trim()
        val cleanPrompt = prompt.trim()
        if (cleanTitle.isBlank()) return Result.Invalid("请填写模板名称")
        if (cleanPrompt.isBlank()) return Result.Invalid("请填写模板内容")
        if (cleanTitle.length > MAX_TITLE_CHARS) {
            return Result.Invalid("模板名称最多 $MAX_TITLE_CHARS 个字")
        }
        if (cleanPrompt.length > maxPromptChars) {
            return Result.Invalid("模板内容最多 $maxPromptChars 个字")
        }
        return Result.Valid(cleanTitle, cleanPrompt)
    }
}
