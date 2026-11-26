package com.taskwork.agent

import com.taskwork.phone.model.ScreenNode
import com.taskwork.phone.model.ScreenSnapshot
import com.taskwork.phone.vision.PrivacyMask

/**
 * Completion state of the questions visible on a Rain Classroom answer page.
 *
 * This is a local, read-only estimate: a question counts as answered only when it has at
 * least one visible answer field and none of those fields is blank, or when its visible
 * checkable option group has something selected. It never decides whether an answer is
 * *correct* and it never submits anything.
 */
data class HomeworkAudit(
    val totalQuestions: Int,
    val answeredQuestions: Int,
    val incompleteQuestionNumbers: List<Int>,
    val blankInputElementIds: List<Int>
) {
    val hasGaps: Boolean
        get() = incompleteQuestionNumbers.isNotEmpty() || blankInputElementIds.isNotEmpty()

    /** Compact one-liner for the task panel. */
    fun summary(): String = buildString {
        append("已填/已选 ").append(answeredQuestions).append("/").append(totalQuestions).append(" 题")
        if (incompleteQuestionNumbers.isNotEmpty()) {
            append(" · 待补 ").append(
                incompleteQuestionNumbers.joinToString("、") { "第${it}题" }
            )
        }
        if (blankInputElementIds.isNotEmpty()) {
            append(" · 空输入框 ").append(blankInputElementIds.size).append(" 个")
        }
    }
}

/**
 * App-agnostic gap check for ordinary homework pages outside Rain Classroom.
 *
 * Only visible, enabled, non-secret editable fields are counted. Search boxes, chat inputs
 * and login fields are filtered out by their hint/view-id label so a generic page does not
 * get mistaken for a worksheet.
 */
data class HomeworkFieldAudit(
    val fieldCount: Int,
    val filledFieldCount: Int,
    val blankElementIds: List<Int>,
    val blankQuestionNumbers: List<Int>
) {
    val hasGaps: Boolean
        get() = blankElementIds.isNotEmpty()

    fun summary(): String = buildString {
        append("输入框 ").append(fieldCount).append(" 个：已填 ").append(filledFieldCount)
        if (blankElementIds.isNotEmpty()) {
            append("，空白 ").append(blankElementIds.size).append(" 个")
        } else {
            append("，全部已填")
        }
    }

    /** Prompt block; the goal is to make the model fill gaps without rewriting answers. */
    fun promptBlock(): String = buildString {
        appendLine("—— 本地填空核对（通用页面，TaskWork 自动扫描）——")
        append("可填写输入框 ").append(fieldCount).append(" 个：已填 ")
            .append(filledFieldCount).append(" 个，空白 ")
            .append(blankElementIds.size).append(" 个。")
        appendLine()
        if (blankElementIds.isNotEmpty()) {
            append("空白输入框：#")
            append(blankElementIds.joinToString("、#"))
            appendLine()
            if (blankQuestionNumbers.isNotEmpty()) {
                appendLine("空白输入框属于：第 ${blankQuestionNumbers.joinToString("、")} 题。")
            }
            appendLine("补漏规则：只补空白输入框，不要覆盖已经填好的内容；先按题号确认答案再填写。")
        } else {
            appendLine("补漏规则：本页输入框都已填写，不要重复输入或覆盖；" +
                "滚动检查还有没有漏掉的题，确认后直接 finish。")
        }
        append("没有明确要求时不要点击提交、交卷或发送。")
    }
}

/**
 * Finds blank answer fields on a worksheet-like screen regardless of which app rendered it.
 *
 * The scan is intentionally conservative:
 *  - it only runs for tasks that are actually about answering or checking questions;
 *  - it ignores password boxes, verification codes and search/chat fields;
 *  - a single unlabelled editable field is not enough to call the screen a worksheet.
 */
object HomeworkGapScanner {

    private val TASK_SIGNALS = listOf(
        "答题", "做题", "作答", "填空", "填写", "简答", "选择题", "判断题", "写作业", "做作业",
        "完成作业", "检查作业", "查漏", "补漏", "补全", "核对", "试卷", "测验", "习题", "考试"
    )
    private val ENGLISH_TASK_SIGNAL = Regex("\\b(homework|quiz|exam)\\b", RegexOption.IGNORE_CASE)

    private val NON_ANSWER_FIELD = Regex(
        "(搜索|查找|检索|评论|留言|聊天|反馈|举报|昵称|手机号|邮箱|验证码|密码|" +
            "登录|账号|用户名|search|password|feedback|comment|chat|message)",
        RegexOption.IGNORE_CASE
    )
    private val QUESTION_PREFIX = Regex("^\\s*(?:第\\s*)?(\\d{1,3})\\s*(?:题|[.．、:：)）]\\s*(?!\\d))")
    private val PAREN_PREFIX = Regex("^\\s*[（(]\\s*(\\d{1,3})\\s*[)）]")

    fun inspect(snapshot: ScreenSnapshot, task: String): HomeworkFieldAudit? {
        val normalizedTask = task.lowercase()
        if (TASK_SIGNALS.none(normalizedTask::contains) &&
            !ENGLISH_TASK_SIGNAL.containsMatchIn(normalizedTask)
        ) {
            return null
        }

        val fields = snapshot.flatNodes
            .asSequence()
            .filter { node ->
                node.enabled && node.editable && !node.password &&
                    !PrivacyMask.isSensitiveNode(node) &&
                    !node.bounds.isEmpty &&
                    !node.bounds.intersect(snapshot.displayBounds).isEmpty &&
                    node.elementId > 0 &&
                    !isNonAnswerField(node)
            }
            .distinctBy { it.elementId }
            .sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
            .toList()
        if (fields.isEmpty()) return null

        val headings = questionHeadings(snapshot)
        if (fields.size == 1 && headings.isEmpty()) return null

        val blankFields = fields.filter { it.text.isNullOrBlank() || it.showingHint }
        val blankQuestions = blankFields.mapNotNull { field ->
            headings.lastOrNull { it.top <= field.bounds.centerY }?.number
                ?: headings.firstOrNull { it.top - field.bounds.centerY in 1..160 }?.number
        }.distinct().sorted()

        return HomeworkFieldAudit(
            fieldCount = fields.size,
            filledFieldCount = fields.size - blankFields.size,
            blankElementIds = blankFields.map { it.elementId },
            blankQuestionNumbers = blankQuestions
        )
    }

    private data class QuestionHeading(val top: Int, val number: Int)

    private fun questionHeadings(snapshot: ScreenSnapshot): List<QuestionHeading> {
        val headings = ArrayList<QuestionHeading>()
        for (node in snapshot.flatNodes) {
            if (PrivacyMask.isSensitiveNode(node)) continue
            if (node.bounds.isEmpty) continue
            if (node.bounds.intersect(snapshot.displayBounds).isEmpty) continue
            val raw = node.text ?: node.description ?: continue
            val firstLine = raw.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: continue
            val number = extractQuestionNumber(firstLine) ?: continue
            headings += QuestionHeading(node.bounds.top, number)
        }
        return headings.distinctBy { it.top to it.number }.sortedBy { it.top }
    }

    private fun extractQuestionNumber(text: String): Int? {
        QUESTION_PREFIX.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let {
            if (it in 1..120) return it
        }
        PAREN_PREFIX.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let {
            if (it in 1..120) return it
        }
        return null
    }

    private fun isNonAnswerField(node: ScreenNode): Boolean {
        val label = listOfNotNull(
            node.viewId,
            node.hint,
            node.text?.takeIf { node.showingHint },
            node.description
        ).joinToString(" ")
        return NON_ANSWER_FIELD.containsMatchIn(label)
    }
}
