package com.taskwork.agent

/**
 * Provider-neutral, validated model decision. Both the JSON compatibility protocol and native
 * Tool Calling must produce this type before PhoneAgent can plan or execute anything.
 *
 * Observation-dependent checks (element existence, safety, current foreground app) intentionally
 * stay outside this value. This class owns only invariants that can be checked from the reply.
 */
class ActionSpec private constructor(
    val actions: List<AgentAction>,
    /** Optional model-authored plan for the steps after this reply. Never a device action. */
    val plan: TaskExecutionPlan? = null
) {
    val finish: AgentAction.Finish? = actions.lastOrNull() as? AgentAction.Finish
    val executable: List<AgentAction> = if (finish == null) actions else actions.dropLast(1)
    val notes: List<AgentAction.NoteAnswer> = executable.filterIsInstance<AgentAction.NoteAnswer>()
    val deviceActions: List<AgentAction> = executable.filterNot { it is AgentAction.NoteAnswer }
    val lookOnly: Boolean = actions.size == 1 && actions[0] is AgentAction.Look
    val onlyFinish: Boolean = actions.size == 1 && finish != null

    /** finish cannot claim success in the same reply as an action whose result is not observed. */
    val hasUnverifiedActionsBeforeFinish: Boolean = finish != null && deviceActions.any { action ->
        action is AgentAction.Click || action is AgentAction.LongPress ||
            action is AgentAction.Scroll || action is AgentAction.ScrollToText ||
            action is AgentAction.Tap ||
            action is AgentAction.TapText || action is AgentAction.LongPressCoord ||
            action is AgentAction.Swipe ||
            action is AgentAction.InputTextAt || action is AgentAction.PressEnter ||
            action.switchesPage()
    }

    /** A whole-page transition invalidates every following target except a trailing wait. */
    val pageSwitchIndex: Int = deviceActions.indexOfFirst { it.switchesPage() }
    val hasInvalidPageSwitchSequence: Boolean = pageSwitchIndex >= 0 &&
        deviceActions.drop(pageSwitchIndex + 1).any { it !is AgentAction.Wait }

    companion object {
        const val MAX_ACTIONS = 5

        /** Keeps the public parser-specific exception types while sharing every invariant. */
        fun of(
            actions: List<AgentAction>,
            error: (String) -> IllegalArgumentException,
            plan: TaskExecutionPlan? = null
        ): ActionSpec {
            if (actions.isEmpty()) throw error("动作列表不能为空")
            if (actions.size > MAX_ACTIONS) {
                throw error("一次最多 $MAX_ACTIONS 个动作，超过上限：收到 ${actions.size} 个")
            }
            val finishIndex = actions.indexOfFirst { it is AgentAction.Finish }
            if (finishIndex >= 0 && finishIndex != actions.lastIndex) {
                throw error("finish 只能放在最后一个动作")
            }
            if (actions.size > 1 && actions.any { it is AgentAction.Look }) {
                throw error("look 必须单独使用，不能和其他动作放在同一批")
            }
            return ActionSpec(actions.toList(), plan)
        }
    }
}

/** Actions that replace the whole visible page and therefore need a fresh observation. */
internal fun AgentAction.switchesPage(): Boolean = when (this) {
    is AgentAction.OpenApp, is AgentAction.Back, is AgentAction.SystemNav -> true
    else -> false
}
