package com.taskwork.agent

import com.taskwork.phone.TaskClickIntent
import com.taskwork.phone.actuator.ActionResult
import com.taskwork.phone.model.ScrollDirection
import com.taskwork.phone.model.ScreenNode

/**
 * A task-agnostic progress ledger derived from the user's own sentence.
 *
 * The model is good at reading one screen but weak at remembering which clause of a
 * multi-step request is already done. This class splits the request into ordered clauses,
 * tracks completion from observed actions and the current screen, and can rewrite a generic
 * scroll/swipe into the verification-capable [AgentAction.ScrollToText] when the current
 * subgoal names text that is not yet visible.
 *
 * It deliberately knows nothing about any app: clauses are inferred from ordinary Chinese /
 * English verbs, and every target comes from the user's words.
 */
class TaskPlan private constructor(
    private val clauses: MutableList<Clause>,
    /** Original user sentence, used only to recover the repeated target exactly as quoted. */
    private val taskText: String,
    /** Total clicks requested on the repeated target; 1 for an ordinary single-click task. */
    private val repeatTargetClicks: Int = 1
) {

    /**
     * The first matching click is already recorded as done. Grant only the remaining clicks,
     * so "click twice" allows exactly one more tap and "click 3 times" exactly two more before
     * the normal finish check resumes.
     */
    private var repeatClickBudget = (repeatTargetClicks - 1).coerceAtLeast(0)

    /** Successful click actions in this run; used to close a trailing confirmation clause. */
    private var acceptedRepeatClicks = 0

    enum class Kind { OPEN, CLICK, INPUT, SCROLL, SEARCH, OTHER }

    data class Clause(
        val index: Int,
        val text: String,
        val kind: Kind,
        val target: String?,
        val literal: String?,
        var done: Boolean = false
    )

    /** First clause the local ledger still considers unfinished. */
    fun nextClause(): Clause? = clauses.firstOrNull { !it.done }

    /**
     * True when the requested repeat count succeeded and every real clause is done. Pending
     * input, search, scroll or trailing click work still belongs to the user's request; only a
     * pure confirmation clause may remain because the verifier proves it from the final screen.
     */
    fun isReadyToVerifyAfterRepeat(): Boolean =
        repeatTargetClicks > 1 &&
            acceptedRepeatClicks >= repeatTargetClicks &&
            clauses.all { it.done || isVerificationOnly(it.text) }

    /** The visible label the user asked to click repeatedly, when one can be parsed. */
    fun repeatTargetLabel(): String? {
        val quoted = QUOTED_LABEL.findAll(taskText)
            .map { it.groupValues[1].trim() to it.range.first }
            .filter { it.first.isNotBlank() }
            .toList()
        val repeatAt = REPEAT_VERB.find(taskText)?.range?.first
        if (quoted.isNotEmpty() && repeatAt != null) {
            return quoted.minByOrNull { kotlin.math.abs(it.second - repeatAt) }?.first
        }
        return clauses.asSequence()
            .filter { it.kind == Kind.CLICK && !it.target.isNullOrBlank() }
            .mapNotNull { it.target }
            .firstOrNull { target ->
                target.length >= 2 && !REPEAT_TARGET_NOISE.containsMatchIn(target)
            }
    }

    /** Compact state for one diagnostic line; contains no screen text. */
    fun repeatDebugState(): String =
        "target=$repeatTargetClicks accepted=$acceptedRepeatClicks " +
            "clauses=" + clauses.joinToString(",") { "${it.kind}:${it.done}" }

    /** True when the user's whole request is just one "open app" goal. */
    fun isOnlyOpenRequest(): Boolean =
        clauses.size == 1 && clauses.single().kind == Kind.OPEN

    /**
     * Re-evaluate clauses against the current screen. This catches "item is already visible"
     * and "the field already contains the literal" without another model round.
     */
    fun refresh(observation: AgentObservation) {
        clauses.forEach { clause ->
            if (clause.done) return@forEach
            when (clause.kind) {
                Kind.INPUT -> {
                    val literal = clause.literal?.takeIf { it.isNotBlank() }
                    if (literal != null && observation.snapshot.flatNodes.any { node ->
                            node.editable &&
                                node.text?.toString()?.contains(literal, ignoreCase = true) == true
                        }
                    ) {
                        clause.done = true
                    }
                }

                Kind.SCROLL -> {
                    val target = clause.target?.takeIf { it.isNotBlank() }
                    if (target != null &&
                        TextTargetResolver.resolve(observation, target) != null
                    ) {
                        clause.done = true
                    }
                }

                else -> Unit
            }
        }
    }

    /**
     * Marks whichever pending clause this action actually advanced. Clauses may complete
     * out of order: a failed open_app is often recovered by tapping the launcher icon, and a
     * model may type the value before the click clause is formally marked. Rigid in-order
     * matching would leave a completed clause pending and cause the model to repeat the
     * same input/click until the loop detector stops the task.
     */
    fun onAction(action: AgentAction, result: ActionResult, observation: AgentObservation) {
        if (!result.success) return
        when (action) {
            is AgentAction.OpenApp -> markFirst(Kind.OPEN)

            is AgentAction.TapText, is AgentAction.Click,
            is AgentAction.LongPress, is AgentAction.Tap -> {
                if (launchedAnotherApp(action, result, observation)) {
                    markFirst(Kind.OPEN)
                } else {
                    markFirst(Kind.CLICK) { clause -> clickMatches(clause, action, observation) }
                    // A search screen's submit button is usually an icon or a row. If there
                    // is no click clause left, let a successful tap complete the search clause.
                    if (clauses.none { !it.done && it.kind == Kind.CLICK }) {
                        markFirst(Kind.SEARCH) { clause -> clickMatches(clause, action, observation) }
                    }
                }
                // A successful tap is a successful tap even when the foreground package
                // readback is momentarily noisy and looks like a launch. The explicit repeat
                // budget is about how many times the user's target was tapped, exactly like
                // ClickRepeatGuard; misclassifying one tap as an app launch must not shorten it.
                if (repeatTargetClicks > 1 &&
                    acceptedRepeatClicks < repeatTargetClicks &&
                    isRepeatTargetAction(action, observation)
                ) {
                    acceptedRepeatClicks++
                    if (acceptedRepeatClicks >= repeatTargetClicks) {
                        completeTrailingConfirmation()
                    }
                }
            }

            is AgentAction.InputText -> markInput(action.text)
            is AgentAction.InputTextAt -> markInput(action.text)

            is AgentAction.ScrollToText -> {
                val target = normalize(action.text)
                markFirst(Kind.SCROLL) { clause ->
                    clause.target.isNullOrBlank() || normalize(clause.target) == target
                }
            }

            is AgentAction.Scroll, is AgentAction.Swipe -> {
                // A plain gesture is not evidence for a named-text subgoal; [refresh] marks
                // that clause once the target actually appears.
                markFirst(Kind.SCROLL) { clause -> clause.target.isNullOrBlank() }
            }

            is AgentAction.PressEnter -> markFirst(Kind.SEARCH)

            else -> Unit
        }
    }

    private fun markInput(text: String) {
        markFirst(Kind.INPUT) { clause ->
            clause.literal.isNullOrBlank() ||
                normalize(clause.literal) == normalize(text)
        }
    }

    /**
     * A model often keeps filling an already-completed field when it is unsure whether the
     * current screen changed. Re-writing the same field can overwrite a correct value with
     * the app name or a summary. Only allow an input action while an INPUT clause is still
     * pending; otherwise this action is redundant and must be skipped.
     */
    fun isRedundantInput(action: AgentAction): Boolean {
        if (action !is AgentAction.InputText && action !is AgentAction.InputTextAt) return false
        if (clauses.any { !it.done && it.kind == Kind.INPUT }) return false
        return clauses.any { it.done && it.kind == Kind.INPUT }
    }

    /** Generic swipes are not allowed to carry the screen away while a field is pending. */
    fun isUnsafeSwipeWhileInputPending(action: AgentAction): Boolean =
        clauses.any { !it.done && it.kind == Kind.INPUT } &&
            (action is AgentAction.Scroll || action is AgentAction.Swipe)

    /**
     * A trailing "完成后确认.../检查..." clause is a verification instruction, not another tap.
     * Once all user-requested clicks have actually succeeded, close those clauses so the next
     * model turn finishes and the existing verifier checks the final screen. Without this, the
     * ledger kept the task open and the model could attempt an extra click after the budget was
     * already spent.
     */
    private fun completeTrailingConfirmation() {
        clauses.forEach { clause ->
            if (!clause.done && clause.kind == Kind.OTHER && isVerificationOnly(clause.text)) {
                clause.done = true
            }
        }
    }

    private fun markFirst(kind: Kind, predicate: (Clause) -> Boolean = { true }) {
        clauses.firstOrNull { !it.done && it.kind == kind && predicate(it) }?.done = true
    }

    private fun clickMatches(
        clause: Clause,
        action: AgentAction,
        observation: AgentObservation
    ): Boolean {
        val wanted = clause.target?.takeIf { it.isNotBlank() } ?: return true
        val label = actionLabel(action, observation)
            ?: return true // A click with no readable label cannot disprove the clause.
        return labelsMatch(wanted, label)
    }

    /** Label actually touched by a typed, id-based or coordinate action on this screen. */
    private fun actionLabel(action: AgentAction, observation: AgentObservation): String? {
        return when (action) {
            is AgentAction.TapText -> action.text.takeIf { it.isNotBlank() }
            is AgentAction.Click -> observation.snapshot.element(action.elementId)
                ?.let(::nodeLabel)
            is AgentAction.LongPress -> observation.snapshot.element(action.elementId)
                ?.let(::nodeLabel)
            is AgentAction.Tap -> observation.snapshot.flatNodes.asSequence()
                .filter { node ->
                    node.bounds.contains(action.x, action.y) &&
                        !nodeLabel(node).isNullOrBlank()
                }
                .minByOrNull { it.bounds.area }
                ?.let(::nodeLabel)
            else -> null
        }
    }

    private fun nodeLabel(node: ScreenNode): String? =
        listOfNotNull(node.text, node.description, node.hint)
            .firstOrNull { it.isNotBlank() }
            ?.replace('\n', ' ')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    /**
     * Labels are compared after whitespace/case normalization. A digit suffix must end at a
     * non-digit boundary so "列表条目 1" cannot also match "列表条目 10", while a node such
     * as "列表条目 1，点击次数 2" still matches the requested row.
     */
    private fun labelsMatch(wanted: String, label: String): Boolean {
        val target = normalize(wanted)
        val candidate = normalize(label)
        if (target.isEmpty() || candidate.isEmpty()) return false
        if (target == candidate) return true
        return containsLabel(candidate, target) || containsLabel(target, candidate)
    }

    private fun containsLabel(haystack: String, needle: String): Boolean {
        val at = haystack.indexOf(needle)
        if (at < 0) return false
        val after = haystack.getOrNull(at + needle.length)
        val before = haystack.getOrNull(at - 1)
        if (needle.last().isDigit() && after?.isDigit() == true) return false
        if (needle.first().isDigit() && before?.isDigit() == true) return false
        return true
    }

    /** A successful tap counts toward the repeat budget only when it hit the user's target. */
    private fun isRepeatTargetAction(action: AgentAction, observation: AgentObservation): Boolean {
        val target = repeatTargetLabel() ?: return false
        val label = actionLabel(action, observation) ?: return false
        return labelsMatch(target, label)
    }

    /**
     * A tap that moved the foreground from the launcher/system UI to a real app is the
     * manual equivalent of open_app. This is generic; no app name or package is hard-coded.
     */
    private fun launchedAnotherApp(
        action: AgentAction,
        result: ActionResult,
        observation: AgentObservation
    ): Boolean {
        if (action !is AgentAction.TapText && action !is AgentAction.Click &&
            action !is AgentAction.Tap && action !is AgentAction.LongPress
        ) {
            return false
        }
        val before = observation.snapshot.foregroundPackage
        val after = result.foregroundPackage ?: return false
        if (after == before) return false
        val lower = after.lowercase()
        if (lower.contains("launcher") || lower.contains("systemui") ||
            lower == "android" || lower.startsWith("com.android.settings")
        ) {
            return false
        }
        return true
    }

    /**
     * Rewrites actions that cannot satisfy the current clause.
     *
     * - A generic scroll/swipe while the current clause names text becomes a checked
     *   [AgentAction.ScrollToText], so it stops at the row instead of jumping past it.
     * - Text input is pinned to the literal the user quoted or wrote after 输入/填写.
     */
    fun guard(action: AgentAction, observation: AgentObservation): AgentAction {
        // Once the requested repeat count has actually succeeded and every real subgoal is
        // done, waiting or taking another look cannot improve the result. A pending search,
        // scroll, input or trailing click still belongs to the user's request and must keep the
        // run open; only pure confirmation wording is allowed to remain for the verifier.
        val repeatDone = isReadyToVerifyAfterRepeat()
        if (repeatDone && (action is AgentAction.Wait || action is AgentAction.Look)) {
            return AgentAction.Finish(
                thought = action.thought,
                message = "用户要求的重复点击已全部完成，提交最终页面复核。"
            )
        }
        // A repeated click after the budget is spent must finish even if the click clause
        // was not marked done (coordinate clicks and label variants can miss the match).
        if (repeatDone && (action is AgentAction.TapText || action is AgentAction.Click ||
                action is AgentAction.Tap || action is AgentAction.LongPress)
        ) {
            return AgentAction.Finish(
                thought = action.thought,
                message = "用户要求的重复点击已全部完成，不再点击。"
            )
        }
        // A model can decide the task is done after the first tap even though the user asked
        // for a repeat count. Finish carries no click, so the click guard cannot catch it.
        // While the repeat requirement is still short, turn a premature finish into the next
        // tap on the user's own target. The verifier remains the final authority.
        if (action is AgentAction.Finish &&
            repeatTargetClicks > 1 &&
            acceptedRepeatClicks < repeatTargetClicks
        ) {
            val clickTarget = clauses.firstOrNull { it.kind == Kind.CLICK }?.target
                ?.takeIf { it.isNotBlank() }
                ?.takeIf { TextTargetResolver.resolve(observation, it) != null }
            if (clickTarget != null) {
                return AgentAction.TapText(
                    thought = action.thought,
                    text = clickTarget
                )
            }
        }
        // An OPEN clause is satisfied by any successful launch, even when the requested
        // name is a page title and the launcher label differs. Never let the model pull
        // the same app forward again after that; the task either finishes or moves on.
        if (action is AgentAction.OpenApp &&
            clauses.none { !it.done && it.kind == Kind.OPEN }
        ) {
            val hasPending = clauses.any { !it.done }
            return if (!hasPending) {
                AgentAction.Finish(
                    thought = action.thought,
                    message = "目标 App 已打开，不再重复启动。"
                )
            } else {
                // Other sub-goals are still pending; wait instead of relaunching the app.
                AgentAction.Wait(thought = action.thought, ms = 200)
            }
        }
        // Once the only click clause is done, a repeated tap on the same control is not a
        // new subgoal. If the next clause is a named scroll, use that instead; if every
        // clause is already done, finish rather than clicking a second time.
        val next = nextClause()
        val clickLike = action is AgentAction.TapText ||
            action is AgentAction.Click ||
            action is AgentAction.Tap ||
            action is AgentAction.LongPress
        val hasPendingClick = clauses.any { !it.done && it.kind == Kind.CLICK }
        val hasDoneClick = clauses.any { it.done && it.kind == Kind.CLICK }
        if (clickLike && hasDoneClick && !hasPendingClick && repeatClickBudget == 0) {
            if (next == null) {
                return AgentAction.Finish(
                    thought = action.thought,
                    message = "用户要求的步骤都已完成，不再重复点击。"
                )
            }
            if (next.kind == Kind.SCROLL && !next.target.isNullOrBlank() &&
                TextTargetResolver.resolve(observation, next.target) == null
            ) {
                return AgentAction.ScrollToText(
                    thought = action.thought,
                    text = next.target,
                    direction = ScrollDirection.DOWN,
                    maxSwipes = 8
                )
            }
            if (next.kind == Kind.INPUT) {
                val editable = observation.snapshot.flatNodes.firstOrNull { node ->
                    node.editable && node.elementId > 0
                }
                if (editable != null) {
                    return AgentAction.Click(
                        thought = action.thought,
                        elementId = editable.elementId,
                        // Input focus is a visible click too: touch first, then fall back to the
                        // node's ACTION_CLICK inside PhoneActuator. Compose/WebView nodes can
                        // report success without moving real focus.
                        semantic = false
                    )
                }
            }
        } else if (clickLike && hasDoneClick && !hasPendingClick && repeatClickBudget > 0) {
            repeatClickBudget--
            return action
        }
        if (next == null) return action
        if (next.kind == Kind.SCROLL &&
            (action is AgentAction.Swipe || action is AgentAction.Scroll)
        ) {
            val target = next.target?.takeIf { it.isNotBlank() } ?: return action
            if (TextTargetResolver.resolve(observation, target) != null) return action
            val direction = when (action) {
                is AgentAction.Scroll -> if (action.direction == ScrollDirection.UP ||
                    action.direction == ScrollDirection.BACKWARD
                ) {
                    ScrollDirection.UP
                } else {
                    ScrollDirection.DOWN
                }

                is AgentAction.Swipe -> if (action.y2 < action.y1) {
                    ScrollDirection.DOWN
                } else {
                    ScrollDirection.UP
                }

                else -> ScrollDirection.DOWN
            }
            return AgentAction.ScrollToText(
                thought = action.thought,
                text = target,
                direction = direction,
                maxSwipes = 8
            )
        }
        if (next.kind == Kind.SCROLL && !next.target.isNullOrBlank() &&
            (action is AgentAction.InputText || action is AgentAction.InputTextAt)
        ) {
            val target = next.target
            if (TextTargetResolver.resolve(observation, target) == null) {
                val typed = when (action) {
                    is AgentAction.InputText -> action.text
                    is AgentAction.InputTextAt -> action.text
                    else -> ""
                }
                val repeatedCompletedInput = clauses.any { clause ->
                    clause.kind == Kind.INPUT && clause.done &&
                        !clause.literal.isNullOrBlank() &&
                        normalize(clause.literal) == normalize(typed)
                }
                if (repeatedCompletedInput) {
                    return AgentAction.ScrollToText(
                        thought = action.thought,
                        text = target,
                        direction = ScrollDirection.DOWN,
                        maxSwipes = 8
                    )
                }
            }
        }
        if (next.kind == Kind.INPUT && !next.literal.isNullOrBlank()) {
            return when (action) {
                is AgentAction.InputText ->
                    if (action.text == next.literal) action else action.copy(text = next.literal)
                is AgentAction.InputTextAt ->
                    if (action.text == next.literal) action else action.copy(text = next.literal)
                else -> action
            }
        }
        return action
    }

    private fun normalize(value: String): String =
        value.trim().replace(Regex("""\s+"""), "").lowercase()

    /** Compact progress block for the next model turn. */
    fun promptBlock(): String? {
        if (clauses.size < 2) return null
        return buildString {
            appendLine("—— 本地任务进度（按用户原话拆分；只作执行提醒，不改变任务）——")
            clauses.forEach { clause ->
                append(clause.index).append(". ")
                append(if (clause.done) "【已完成】" else "【待执行】")
                append(clause.text.take(90))
                if (!clause.done && clause == nextClause()) append("   ← 当前子目标")
                appendLine()
            }
            val next = nextClause()
            if (next != null) {
                appendLine("下一步只执行第 ${next.index} 项；前一项已完成时不要重复点击或重复填写同一个输入框。")
            } else {
                appendLine("所有子目标都已记录完成；请核对当前页面是否已满足最终要求，满足则 finish。")
            }
        }
    }

    companion object {

        private val QUOTED_LABEL = Regex("""[「“"']([^」”"']{1,40})[」”"']""")
        private val REPEAT_VERB = Regex("""(?:连续|反复|多次|重复|重新|再次?)\s*(?:点击|点按|单击|轻点)""")
        private val REPEAT_TARGET_NOISE = Regex("""次|点击|点按|它|这个|那个|该""")
        private val VERIFICATION_START = Regex(
            """^(?:完成后|最后|然后)?\s*(?:确认|核对|检查|报告|说明|总结|读取|查看|观察|统计)"""
        )

        private val VERIFICATION_FOLLOWED_BY_ACTION = Regex(
            """(?:然后|再|并|后)\s*(?:点击|点按|打开|启动|滚动|滑动|输入|填写|搜索|查找)"""
        )

        /** Read-only final report wording such as "把实际看到的次数作为结论返回". */
        private val REPORT_ONLY = Regex(
            """(?:作为|作为最终|返回|给出|得出)[^，,。；;]{0,12}(?:结论|结果|答案)"""
        )

        /**
         * "确认页面上的点击次数为 2" contains the word 点击 but is a read-only verification.
         * Classify it as OTHER before the generic click keyword would turn it into a pending
         * click target.
         */
        private fun isVerificationOnly(text: String): Boolean {
            val trimmed = text.trim()
            val isReadOnly = VERIFICATION_START.containsMatchIn(trimmed) ||
                REPORT_ONLY.containsMatchIn(trimmed)
            if (!isReadOnly) return false
            // "确认后点击..." still contains a real action; only pure read/report clauses close.
            return !VERIFICATION_FOLLOWED_BY_ACTION.containsMatchIn(trimmed)
        }

        private val CLAUSE_SPLIT = Regex(
            """[，,；;。]\s*|(?:然后|接着|之后|随后|最后)(?=[^\s])"""
        )

        private val OPEN_TARGET = Regex(
            """(?:打开|启动|运行)\s*(?:名为|名字叫)?[「“"']?(.+?)[」”"']?$"""
        )
        private val CLICK_TARGET = Regex(
            """(?:点击|点按|轻触|按下|选择)\s*(?:一下)?\s*[「“"']?(.+?)[」”"']?$"""
        )
        private val SCROLL_TARGET = Regex(
            """(?:滚动|滑动|滑|翻|scroll)\s*(?:到|至)?\s*[「“"']?(.+?)[」”"']?$"""
        )

        fun parse(task: String): TaskPlan {
            val parts = task.split(CLAUSE_SPLIT)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .map { raw ->
                    // Connectors can survive at the beginning of a clause; strip only when
                    // they are a standalone verb, never when part of a word like "再次".
                    raw.replace(Regex("""^(然后|接着|之后|随后|最后|再)\s*"""), "").trim()
                }
                .filter { it.isNotEmpty() }
            val clauses = parts.mapIndexed { index, text ->
                val kind = detectKind(text)
                Clause(
                    index = index + 1,
                    text = text,
                    kind = kind,
                    target = targetFor(kind, text),
                    literal = if (kind == Kind.INPUT) TaskKeywordGuard.extractInputLiteral(text) else null
                )
            }.toMutableList()
            return TaskPlan(clauses, task, TaskClickIntent.requestedRepeatClicks(task).coerceAtLeast(1))
        }

        private fun detectKind(text: String): Kind {
            val lower = text.lowercase()
            if (isVerificationOnly(text)) return Kind.OTHER
            return when {
                lower.contains("打开") || lower.contains("启动") ||
                    lower.contains("运行") || lower.startsWith("open") -> Kind.OPEN
                lower.contains("输入") || lower.contains("填写") ||
                    lower.contains("键入") || lower.contains("type") ||
                    lower.contains("fill") -> Kind.INPUT
                lower.contains("滚动") || lower.contains("滑动") ||
                    lower.contains("滑到") || lower.contains("翻到") ||
                    lower.contains("scroll") -> Kind.SCROLL
                lower.contains("搜索") || lower.contains("查找") ||
                    lower.contains("search") -> Kind.SEARCH
                lower.contains("点击") || lower.contains("点按") ||
                    lower.contains("轻触") || lower.contains("选择") ||
                    lower.contains("tap") || lower.contains("click") -> Kind.CLICK
                else -> Kind.OTHER
            }
        }

        private fun targetFor(kind: Kind, text: String): String? {
            val raw = when (kind) {
                Kind.OPEN -> OPEN_TARGET.find(text)?.groupValues?.getOrNull(1)
                Kind.CLICK -> CLICK_TARGET.find(text)?.groupValues?.getOrNull(1)
                Kind.SCROLL -> SCROLL_TARGET.find(text)?.groupValues?.getOrNull(1)
                Kind.INPUT -> TaskKeywordGuard.extractInputLiteral(text)
                Kind.SEARCH -> TaskKeywordGuard.extractKeyword(text)
                Kind.OTHER -> null
            } ?: return null
            return raw.trim()
                .trimEnd('。', '，', '；', ';', ',', '.')
                // Remove the count before unquoting: "「列表条目 1」两次" ends with the
                // count, so a trim on the raw string would never reach the closing quote.
                .replace(Regex("""(?:一次|一下|两下|两次|三下|三次)$"""), "")
                .trim('「', '」', '“', '”', '"', '\'')
                .trim()
                .takeIf { it.isNotBlank() }
        }
    }
}
