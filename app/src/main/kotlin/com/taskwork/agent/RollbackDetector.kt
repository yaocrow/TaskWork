package com.taskwork.agent

import com.taskwork.phone.model.ScreenSnapshot

/**
 * Recognises actions that are hard or impossible to undo, so the run can record a rollback
 * marker *before* they happen.
 *
 * This is a UX aid, not a safety control: SafetyGate still decides whether the action may run.
 * Only element-addressed clicks are inspected — a coordinate tap gives us no label, and
 * guessing there would produce meaningless markers.
 */
object RollbackDetector {

    private val IRREVERSIBLE_WORDS = listOf(
        "提交", "发送", "发布", "上传", "支付", "付款", "下单", "购买", "结算",
        "删除", "清空", "注销", "退出登录", "解绑", "转账", "充值", "确认支付",
        "submit", "send", "publish", "delete", "pay", "checkout", "purchase", "transfer"
    )

    private const val MAX_LABEL_CHARS = 24

    /** Human-readable label when [action] targets an irreversible control, else null. */
    fun labelFor(snapshot: ScreenSnapshot, action: AgentAction): String? {
        val elementId = when (action) {
            is AgentAction.Click -> action.elementId
            is AgentAction.LongPress -> action.elementId
            else -> return null
        }
        val node = snapshot.element(elementId) ?: return null
        val label = sequenceOf(node.text, node.description, node.hint)
            .filterNotNull()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() }
            ?: return null
        if (!isIrreversible(label)) return null
        return label.take(MAX_LABEL_CHARS)
    }

    fun isIrreversible(label: String): Boolean {
        val lower = label.lowercase()
        return IRREVERSIBLE_WORDS.any { lower.contains(it) }
    }
}
