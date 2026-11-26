package com.taskwork.agent

import com.taskwork.phone.model.ScreenNode
import com.taskwork.phone.model.ScreenSnapshot

/**
 * Purely local completion evidence for narrow, app-agnostic task shapes.
 *
 * These rules never approve from the model's claim alone: every confirmation reads the
 * accessibility tree that the model used for its `finish` decision. When the task shape is
 * not one of the supported, unambiguous cases the caller must fall back to the independent
 * model verifier. No package name, app label or fixed screen layout is consulted here.
 */
internal sealed interface LocalCompletionEvidence {
    data class Confirmed(val feedback: String, val rule: String) : LocalCompletionEvidence

    data object NotApplicable : LocalCompletionEvidence
}

internal object LocalCompletionRules {

    private enum class Kind { OPEN, CLOSE, NAVIGATE, CLICK, VIEW }

    /**
     * The final explicit action in the user's sentence. Earlier clauses are deliberately
     * ignored: a multi-step task is only locally approved on the state reached by its last
     * action, never on an earlier subgoal.
     */
    private data class OutcomeIntent(
        val kind: Kind,
        val target: String,
        val hasFollowUp: Boolean
    )

    /** True when the user sentence contains an explicit "confirm X is N". */
    fun hasNumericConfirmation(task: String): Boolean =
        parseNumericConfirmations(task).isNotEmpty()
    fun evaluate(
        task: String,
        finishMessage: String,
        observation: AgentObservation
    ): LocalCompletionEvidence {
        if (observation.secureWindow) return LocalCompletionEvidence.NotApplicable
        // "Scroll until X is visible" is the one shape where the final tree directly proves
        // the goal: if X is rendered, no extra model turn is needed to interpret the result.
        // Follow-up actions after X are deliberately excluded by parseRevealIntent.
        revealTargetEvidence(task, observation.snapshot)?.let { return it }
        // A numeric confirmation is only the final outcome when no later device action
        // follows it. "确认计数为 2，然后点击详情页" must not approve on the counter page:
        // the final page has not been reached yet, so fall through to the model verifier.
        if (numericConfirmationIsFinal(task)) {
            numericConfirmationEvidence(task, observation)?.let { return it }
        }
        val intent = parse(task) ?: return LocalCompletionEvidence.NotApplicable
        if (intent.hasFollowUp) return LocalCompletionEvidence.NotApplicable

        // A switch is checked before navigation/open because "打开蓝牙" and "打开蓝牙开关"
        // can both refer to a checkable row. If a matching switch exists, it is authoritative:
        // a wrong or ambiguous switch state must go to the model, never be reinterpreted as a
        // page-title match.
        val toggleCandidates = toggleCandidates(intent, observation.snapshot)
        if (toggleCandidates.isNotEmpty()) {
            if (toggleCandidates.size != 1) return LocalCompletionEvidence.NotApplicable
            val node = toggleCandidates.single()
            val wanted = intent.kind == Kind.OPEN
            if (node.checked != wanted) return LocalCompletionEvidence.NotApplicable
            val label = nodeLabel(node) ?: intent.target
            val state = if (wanted) "已开启" else "已关闭"
            return LocalCompletionEvidence.Confirmed(
                feedback = "开关「$label」当前$state，与任务要求一致；本地复核通过。",
                rule = "toggle"
            )
        }

        return when (intent.kind) {
            Kind.NAVIGATE -> destinationEvidence(intent.target, observation.snapshot)
            // A click is locally provable when a non-actionable heading on the final page
            // carries the requested label. The clicked row may remain in a split pane, but
            // a clickable node cannot itself serve as destination evidence because the
            // action may have changed a counter, toggle, or selection in place.
            Kind.CLICK -> clickDestinationEvidence(intent.target, observation.snapshot)
            Kind.VIEW -> visibleTargetEvidence(intent.target, observation.snapshot)
            // OPEN/CLOSE without any matching checkable row falls through to a title check,
            // which covers plain "打开设置" / "open Settings" without inventing a switch.
            Kind.OPEN, Kind.CLOSE -> destinationEvidence(intent.target, observation.snapshot)
        }
    }

    private data class NumericConfirmation(val label: String, val expected: Int)

    /**
     * "完成后确认页面上的列表点击次数为 2" is a read-only numeric confirmation. When the
     * final accessibility tree visibly renders that label with exactly the requested number,
     * no model needs to reinterpret the screen. The label must come from the user's own words
     * and the number must be adjacent to it, so an unrelated number elsewhere cannot approve.
     */
    /** Compact labels/values for a diagnostic; contains only confirmation phrases, no screen text. */
    fun numericConfirmationSummary(task: String): String =
        parseNumericConfirmations(task).joinToString("|") { "${it.label}=${it.expected}" }.take(200)

    /** Parsed confirmation labels; the loop uses them to decide the second-frame OCR fallback. */
    fun numericConfirmationLabels(task: String): List<String> =
        parseNumericConfirmations(task).map { it.label }

    /**
     * True when the last "confirm X is N" is not followed by another required device action.
     * "最后点击详情页" is an action, not a reporting clause, so it must not be treated as
     * final by [REPORT_CLAUSE]'s "最后" keyword.
     */
    private fun numericConfirmationIsFinal(task: String): Boolean {
        val last = (
            NUMERIC_CONFIRMATION.findAll(task).toList() +
                NUMERIC_ANSWER.findAll(task).toList()
            ).maxByOrNull { it.range.last } ?: return false
        val tail = task.substring(last.range.last + 1)
        return !ACTION_AFTER_NUMERIC.containsMatchIn(tail)
    }

    private fun numericConfirmationEvidence(
        task: String,
        observation: AgentObservation
    ): LocalCompletionEvidence? {
        val candidates = parseNumericConfirmations(task)
            .filter { normalizeTarget(it.label).length >= 2 }
        if (candidates.isEmpty()) return null
        val snapshot = observation.snapshot
        // The Compose counter label can remain one frame behind in the accessibility tree.
        // OCR of the freshly captured frame is independent evidence, so use both sources.
        val visibleText = snapshot.flatNodes
            .filter { node ->
                !node.bounds.isEmpty && !node.bounds.intersect(snapshot.displayBounds).isEmpty
            }
            .joinToString(" ") { nodeText(it) } + "\n" + observation.ocrText.orEmpty()
        if (visibleText.isBlank()) return null
        val compact = normalizeTarget(visibleText)
        // A task wrapper can contain more than one "confirm X is N" sentence. Any candidate
        // that is actually rendered with its requested number is valid evidence; a non-rendered
        // wrapper sentence must not shadow the user's real final check.
        candidates.forEach { parsed ->
            val label = normalizeTarget(parsed.label)
            val pattern = Regex(
                Regex.escape(label) + "[^0-9]{0,12}" + parsed.expected + "(?!\\d)"
            )
            if (pattern.containsMatchIn(compact)) {
                return LocalCompletionEvidence.Confirmed(
                    feedback = "当前页面显示「${parsed.label}」为 ${parsed.expected}；本地复核通过。",
                    rule = "numeric-confirmation"
                )
            }
        }
        return null
    }

    private fun parseNumericConfirmations(task: String): List<NumericConfirmation> =
        (NUMERIC_CONFIRMATION.findAll(task).toList() + NUMERIC_ANSWER.findAll(task).toList())
            .distinctBy { it.range.first to it.value }
            .mapNotNull { match ->
            var label = match.groupValues[1].trim()
                .trim('。', '，', '；', ';', ',', '.', '：', ':', '「', '」', '“', '”', '"', '\'')
            // A routed task often writes the screen statement first and then points back to it:
            // "读取页面上显示的列表点击次数计数，确认并汇报该次数是否为 2". Recover the
            // referent from the nearest counter phrase before the match instead of matching
            // the meaningless wrapper "该次数".
            if (label.contains("该次数") || label.contains("该数值") || label.startsWith("其") ||
                label.startsWith("它") || label.startsWith("以及它")
            ) {
                val before = task.take(match.range.first)
                val referent = QUOTED_COUNTER_REFERENT.findAll(before).lastOrNull()
                    ?.groupValues?.getOrNull(1)
                    ?: COUNTER_REFERENT.findAll(before).lastOrNull()
                        ?.groupValues?.getOrNull(1)
                    ?: GENERIC_COUNTER_REFERENT.findAll(before).lastOrNull()
                        ?.groupValues?.getOrNull(1)
                if (!referent.isNullOrBlank()) label = referent
            }
            label = label.replace(
                Regex("""^(?:当前)?(?:页面|屏幕|界面)?上?的?(?:显示(?:的)?|呈现(?:的)?|实际显示(?:的)?)?"""),
                ""
            ).trim()
            // A wrapper sentence may say "最终页面上的 X" or "当前屏幕上显示的 X".
            // Keep only the visible label itself; otherwise the wrapper prefix would
            // prevent a genuinely rendered counter from matching.
            label = label.replace(Regex("""^.*?(?:页面|屏幕|界面)上?的?"""), "").trim()
            label = label.replace(Regex("""^(?:按钮上?的?|控件上?的?)"""), "").trim()
            label = label.replace(Regex("""^(?:显示(?:的)?|读取(?:的)?|汇报(?:的)?)"""), "").trim()
            // A routed task often paraphrases "counter is 2" as "counter count is 2"
            // or "counter count whether is 2". Strip only trailing filler words so
            // the rendered label itself remains the match target.
            label = label.replace(Regex("""(?:是否|计数|数量|数值)+$"""), "").trim()
            label = label.trim('“', '”').trim()
            val expected = match.groupValues[2].toIntOrNull() ?: return@mapNotNull null
            if (label.length < 2) return@mapNotNull null
            NumericConfirmation(label, expected)
        }.distinctBy { it.label to it.expected }.toList()

    private fun toggleCandidates(
        intent: OutcomeIntent,
        snapshot: ScreenSnapshot
    ): List<ScreenNode> {
        if (intent.kind != Kind.OPEN && intent.kind != Kind.CLOSE) return emptyList()
        val target = normalizeTarget(intent.target)
        if (target.length < 2) return emptyList()
        val labels = snapshot.flatNodes.filter { node ->
            !node.checkable && !node.editable && nodeTextMatches(node, target)
        }
        return snapshot.flatNodes.filter { node ->
            if (!node.checkable || node.editable) return@filter false
            nodeTextMatches(node, target) || nearbyLabelMatches(node, labels)
        }
    }

    /** A real Android switch often has no text; its row title is a nearby non-checkable node. */
    private fun nearbyLabelMatches(switch: ScreenNode, labels: List<ScreenNode>): Boolean {
        val margin = 40
        val switchCenterY = (switch.bounds.top + switch.bounds.bottom) / 2
        return labels.any { label ->
            val labelCenterY = (label.bounds.top + label.bounds.bottom) / 2
            // Settings rows put the title on the left and the switch on the right, so the
            // two bounds often do not overlap horizontally. Vertical alignment is enough.
            kotlin.math.abs(labelCenterY - switchCenterY) <= margin
        }
    }

    private fun headingMatches(
        target: String,
        snapshot: ScreenSnapshot
    ): List<ScreenNode> {
        val normalized = normalizeTarget(target)
        if (normalized.length < 2) return emptyList()
        return snapshot.flatNodes.filter { node ->
            !node.editable && nodeText(node).isNotBlank() && isHeading(node, snapshot) &&
                run {
                    val text = normalizeTarget(nodeText(node))
                    text == normalized || text.contains(normalized) || normalized.contains(text)
                }
        }
    }

    private fun destinationEvidence(
        target: String,
        snapshot: ScreenSnapshot
    ): LocalCompletionEvidence {
        val match = headingMatches(target, snapshot).firstOrNull()
            ?: return LocalCompletionEvidence.NotApplicable
        return LocalCompletionEvidence.Confirmed(
            feedback = "当前页面标题「${nodeText(match)}」与任务目标「$target」一致；本地复核通过。",
            rule = "destination"
        )
    }

    /**
     * A click can be locally confirmed only when it arrived at a page carrying the
     * requested title and the heading itself is not an actionable control. If the only
     * matching heading is the clicked button/row that remains on screen, the action
     * happened in place and the title cannot prove a counter/toggle/selection change.
     * A split-pane Settings page may keep the clicked row visible while showing a real
     * non-actionable title on the right; that title is valid evidence.
     */
    private fun clickDestinationEvidence(
        target: String,
        snapshot: ScreenSnapshot
    ): LocalCompletionEvidence {
        val destination = headingMatches(target, snapshot)
            .firstOrNull { !isActionableTarget(it, snapshot) }
            ?: return LocalCompletionEvidence.NotApplicable
        return LocalCompletionEvidence.Confirmed(
            feedback = "当前页面标题「${nodeText(destination)}」与任务目标「$target」一致；本地复核通过。",
            rule = "destination"
        )
    }

    private fun isActionableTarget(node: ScreenNode, snapshot: ScreenSnapshot): Boolean {
        if (node.clickable || node.longClickable || node.checkable) return true
        val centerX = (node.bounds.left + node.bounds.right) / 2
        val centerY = (node.bounds.top + node.bounds.bottom) / 2
        return snapshot.flatNodes.any { candidate ->
            (candidate.clickable || candidate.longClickable || candidate.checkable) &&
                centerX >= candidate.bounds.left && centerX <= candidate.bounds.right &&
                centerY >= candidate.bounds.top && centerY <= candidate.bounds.bottom
        }
    }

    private fun visibleTargetEvidence(
        target: String,
        snapshot: ScreenSnapshot
    ): LocalCompletionEvidence {
        val normalized = normalizeTarget(target)
        if (normalized.length < 2) return LocalCompletionEvidence.NotApplicable
        // Editable nodes are excluded by SearchTargetMatcher, so a query typed into a
        // search box cannot be mistaken for a rendered result or page title.
        if (SearchTargetMatcher.count(snapshot, target) < 1) {
            return LocalCompletionEvidence.NotApplicable
        }
        return LocalCompletionEvidence.Confirmed(
            feedback = "当前页面已显示目标「$target」；本地复核通过。",
            rule = "visible-text"
        )
    }

    /**
     * Local proof for "scroll until target is visible". The target must be rendered in the
     * non-editable accessibility tree, and the task must not ask for a device action after
     * that target. "不要点击/不要输入" clauses and pure reporting clauses are not follow-ups.
     */
    private fun revealTargetEvidence(
        task: String,
        snapshot: ScreenSnapshot
    ): LocalCompletionEvidence? {
        val intent = parseRevealIntent(task) ?: return null
        if (SearchTargetMatcher.count(snapshot, intent.target) < 1) return null
        if (hasPositiveFollowUpAction(intent.afterTarget)) return null
        return LocalCompletionEvidence.Confirmed(
            feedback = "滑动后当前页面已显示目标「${intent.target}」；本地复核通过。",
            rule = "scroll-target"
        )
    }

    private data class RevealIntent(val target: String, val afterTarget: String)

    private fun parseRevealIntent(task: String): RevealIntent? {
        // A structured task often mentions scrolling before the real instruction, e.g.
        // "定位可滚动列表（滚动/滑动测试）…连续向下滑动，直到…". The nearest scroll verb
        // before each "until" is therefore the instruction that owns the stop condition.
        for (until in REVEAL_UNTIL.findAll(task)) {
            val scroll = SCROLL_VERB.findAll(task)
                .takeWhile { it.range.first < until.range.first }
                .lastOrNull() ?: continue
            if (until.range.first - scroll.range.last > MAX_REVEAL_GAP) continue
            val tail = revealTargetTail(task.substring(until.range.last + 1))
            val targetMatch = REVEAL_TARGET.find(tail) ?: continue
            val target = (targetMatch.groups[2]?.value ?: targetMatch.groups[3]?.value)
                ?.trim()
                ?.trim('。', '，', '；', ';', ',', '.', '！', '!', '？', '?', '「', '」', '“', '”', '"', '\'')
                ?: continue
            if (target.length < 2 || target in GENERIC_REVEAL_TARGETS) continue
            val afterTarget = followUpWindow(tail.substring(targetMatch.range.last + 1))
            return RevealIntent(target = target, afterTarget = afterTarget)
        }
        return null
    }

    /** Drops a condition header such as "满足停止条件之一：" before the target. */
    private fun revealTargetTail(tail: String): String {
        val clean = tail.trimStart('：', ':', ' ', '\t', '，', ',')
        val colon = clean.indexOfFirst { it == '：' || it == ':' }
        val lead = REVEAL_LEAD.find(clean)
        // Strip only a colon that precedes the target lead. A colon in a later section
        // such as "执行边界：" must not hide the target that is already at the start.
        if (colon < 0 || (lead != null && colon > lead.range.first)) return clean
        return clean.substring(colon + 1).trimStart('：', ':', ' ', '\t', '，', ',')
    }

    /** Only the first instruction window matters; later sections are constraints/reporting. */
    private fun followUpWindow(text: String): String {
        val section = FOLLOW_UP_SECTION.find(text)
        return if (section != null) text.substring(0, section.range.first) else text
    }

    private fun hasPositiveFollowUpAction(text: String): Boolean =
        text.split(CLAUSE_SPLIT).any { clause ->
            val clean = clause.trim()
            clean.isNotEmpty() &&
                !NEGATED_CLAUSE.containsMatchIn(clean) &&
                !REPORT_CLAUSE.containsMatchIn(clean) &&
                !REVEAL_BOTTOM_ALTERNATIVE.containsMatchIn(clean) &&
                FOLLOW_UP_DEVICE_ACTION.containsMatchIn(clean)
        }

    private fun parse(task: String): OutcomeIntent? {
        val clean = task.trim()
        if (clean.isEmpty()) return null
        val actions = actionMatches(clean)
        if (actions.isEmpty()) return null
        val last = actions.last()
        val verb = last.groupValues[1].lowercase()
        var tail = clean.substring(last.range.last + 1).trim()
        tail = tail.trimStart('：', ':', ' ', '\t', '，', ',')
        if (tail.isEmpty()) return null

        // Stop at the first explicit new clause. The tail after it is a follow-up action
        // that the current screen cannot prove yet; leave that to the model verifier.
        val clauseEnd = FOLLOW_UP_CUT.find(tail)
        val rawTarget = if (clauseEnd != null) tail.substring(0, clauseEnd.range.first) else tail
        val afterClause = if (clauseEnd != null) tail.substring(clauseEnd.range.first) else ""
        val hasFollowUp = afterClause.isNotBlank() &&
            (FOLLOW_UP_WORD.containsMatchIn(afterClause) ||
                RESULT_STATE_AFTER_TARGET.containsMatchIn(afterClause))
        val target = cleanTarget(rawTarget)
        if (target.length < 2) return null

        val kind = when {
            verb in CLOSE_VERBS -> Kind.CLOSE
            verb in OPEN_VERBS -> Kind.OPEN
            verb in VIEW_VERBS -> Kind.VIEW
            verb in CLICK_VERBS -> Kind.CLICK
            else -> Kind.NAVIGATE
        }
        return OutcomeIntent(kind, target, hasFollowUp)
    }

    /**
     * Verbs inside a quoted UI label belong to the label, not to the task instruction.
     * Without this filter, "点击「点击按钮」" would treat the inner "点击" as the final
     * action and extract the rest of the quoted label as a bogus target.
     */
    private fun actionMatches(task: String): List<MatchResult> {
        val quotedSpans = QUOTED_SPAN.findAll(task).map { it.range }.toList()
        return ACTION.findAll(task).filter { match ->
            quotedSpans.none { span ->
                match.range.first >= span.first && match.range.last <= span.last
            }
        }.toList()
    }

    private fun cleanTarget(raw: String): String {
        var value = raw.trim()
        // A quoted UI label is exact text, not a generic noun phrase. Preserve "按钮"
        // inside 「点击按钮」; stripping it would leave only the verb "点击" and make
        // the clicked control indistinguishable from a page title.
        val quotedLabel = (value.startsWith("「") && value.endsWith("」")) ||
            (value.startsWith("“") && value.endsWith("”")) ||
            (value.startsWith("\"") && value.endsWith("\"")) ||
            (value.startsWith("'") && value.endsWith("'"))
        value = value
            .trim('。', '，', '；', ';', ',', '.', '！', '!', '？', '?', '“', '”', '"', '「', '」')
        // "设置里的网络和互联网" describes a path; the screen evidence is the final page.
        listOf("里的", "中的", "内的", "下面的", "下方的", "inside ", "under ")
            .forEach { separator ->
                if (value.contains(separator, ignoreCase = true)) {
                    value = value.substringAfterLast(separator, value).trim()
                }
            }
        // Strip UI nouns that are not part of the row label. Quoted labels keep their text.
        if (!quotedLabel) {
            listOf("开关", "按钮", "选项", "标签", "页面", "界面", "页", "switch", "toggle", "button", "page", "screen")
                .forEach { suffix ->
                    if (value.endsWith(suffix, ignoreCase = true) && value.length > suffix.length + 1) {
                        value = value.dropLast(suffix.length).trim()
                    }
                }
        }
        return value.trim('。', '，', '；', ';', ',', '.', '！', '!', '？', '?')
    }

    private fun nodeText(node: ScreenNode): String =
        listOfNotNull(node.text, node.description, node.hint)
            .joinToString(" ")
            .trim()

    private fun nodeLabel(node: ScreenNode): String? =
        listOfNotNull(node.text, node.description, node.hint)
            .firstOrNull { it.isNotBlank() }
            ?.trim()

    private fun nodeTextMatches(node: ScreenNode, normalizedTarget: String): Boolean {
        val text = normalizeTarget(nodeText(node))
        if (text.isBlank()) return false
        return text == normalizedTarget ||
            (normalizedTarget.length >= 3 && text.contains(normalizedTarget)) ||
            (text.length >= 3 && normalizedTarget.contains(text))
    }

    /**
     * A title/heading is a non-editable node that is either explicitly marked as a heading,
     * carries a generic toolbar/title id, or sits in the top band of the screen. The band
     * check is geometry-based, not package- or app-specific.
     */
    private fun isHeading(node: ScreenNode, snapshot: ScreenSnapshot): Boolean {
        if (node.heading) return true
        val viewId = node.viewId.orEmpty().lowercase()
        if (viewId.contains("title") || viewId.contains("toolbar") ||
            viewId.contains("action_bar") || viewId.contains("header")
        ) {
            return true
        }
        val topBand = snapshot.displayBounds.top +
            (snapshot.displayBounds.height * 0.18f).toInt()
        return node.bounds.top <= topBand
    }

    private fun normalizeTarget(value: String): String =
        value.lowercase()
            .replace(Regex("[^a-z0-9\\u4e00-\\u9fa5]"), "")
            .trim()

    /** Explicit "确认/核对 X 为 N" with a visible numeric state; label captured before 为/是. */
    private val ACTION_AFTER_NUMERIC = Regex(
        "(?:[，,；;。\\n]|然后|接着|随后|之后|最后|再|并|并且|后)\\s*" +
            "(?:请|继续|立即)?\\s*" +
            "(?:打开|点击|点按|进入|返回|滑动|滚动|输入|填写|选择|关闭|开启|发送|提交|" +
            "查看|长按|双击|确认|检查|tap|click|open|enter|back|swipe|scroll|type|fill|" +
            "select|send|submit|confirm)",
        RegexOption.IGNORE_CASE
    )

    /** Explicit "确认/核对 X 为 N" with a visible numeric state; label captured before 为/是. */
    private val NUMERIC_CONFIRMATION = Regex(
        """(?:确认|核对|检查|查看|判断|校验|验证|确定)[^。；\n]{0,60}?(?:页面上?的?)?([^。；\n，,]{2,30}?)(?:为|是|等于|=|显示为|应为)\s*(\d{1,4})""",
        RegexOption.IGNORE_CASE
    )

    /** A routed conclusion can say "answer whether X is N" without a confirmation verb. */
    private val NUMERIC_ANSWER = Regex(
        """(?:明确回答|回答|说明|汇报|报告|确认|判断|读取|记录)[^。；\n]{0,40}?([^。；\n，,]{2,30}?)(?:是否)?(?:为|是|等于|显示为|应为)\s*(\d{1,4})""",
        RegexOption.IGNORE_CASE
    )

    /** Prefer an explicitly quoted counter name: “列表点击次数”. */
    private val QUOTED_COUNTER_REFERENT = Regex(
        """[“「『"]([^”」』"]{2,20}?(?:点击次数|次数|计数))[”」』"]"""
    )

    private val COUNTER_REFERENT = Regex(
        """([^。；\n，,]{2,30}?(?:点击次数|次数))"""
    )

    private val GENERIC_COUNTER_REFERENT = Regex(
        """([^。；\n，,]{2,30}?计数)"""
    )

    private val SCROLL_VERB = Regex(
        "(滑动|滚动|下滑|上滑|swipe|scroll)",
        RegexOption.IGNORE_CASE
    )

    private val REVEAL_UNTIL = Regex(
        "(直到|直至|until)",
        RegexOption.IGNORE_CASE
    )

    private val REVEAL_LEAD = Regex(
        "(看到|看见|找到|显示|出现|露出|see|find|show)",
        RegexOption.IGNORE_CASE
    )

    /**
     * Captures a target between an optional "see/find" lead and a visibility marker.
     * Quoted targets are preferred; an unquoted target must end at a marker such as
     * "可见/出现/或/为止". This deliberately does not accept a bare trailing noun.
     */
    private val REVEAL_TARGET = Regex(
        "^(看到|看见|找到|显示|出现|露出|see|find|show)?\\s*" +
            "(?:[「“\"']([^」”\"']{2,80})[」”\"']|" +
            "([^「」“”\"'，,。；;\\n]{2,80}?))" +
            "\\s*[，,、]?\\s*(?:出现在|显示在|在屏幕上|可见|出现|显示|" +
            "is visible|appears|on screen|visible|或|或者|or|为止|即可)",
        RegexOption.IGNORE_CASE
    )

    private val CLAUSE_SPLIT = Regex("[，,；;。\\n]")

    private val NEGATED_CLAUSE = Regex(
        "(不要|不需要|不得|禁止|无需|请勿|不进行|不做|不执行|未要求|" +
            "不打开|不点击|不输入|不滑动|不返回|不查看|别|" +
            "without|do not|don't|no )",
        RegexOption.IGNORE_CASE
    )

    private val REPORT_CLAUSE = Regex(
        "(报告|说明|汇报|finish|完成时|最后|report|describe|summarize|summary)",
        RegexOption.IGNORE_CASE
    )

    private val FOLLOW_UP_DEVICE_ACTION = Regex(
        "(点击|点开|输入|填写|发送|提交|购买|下单|支付|付款|删除|预约|导航|" +
            "关注|点赞|转发|分享|返回|选择|下载|播放|打开|启动|进入|长按|双击|" +
            "滑动|滚动|tap|click|type|fill|send|submit|buy|pay|delete|book|" +
            "navigate|follow|like|share|back|select|download|play|open|launch|" +
            "enter|long press|swipe|scroll)",
        RegexOption.IGNORE_CASE
    )

    /** "到达底部/无法继续" is an alternative stop condition, not an action after the target. */
    private val REVEAL_BOTTOM_ALTERNATIVE = Regex(
        "(或|或者|or)?.*(到达|到底|已到|无法继续|没有更多|不能继续|不能再|" +
            "列表底部|页面底部|bottom|end of (the )?list|end of (the )?page)",
        RegexOption.IGNORE_CASE
    )

    /** Later sections describe boundaries and required reporting, not follow-up actions. */
    private val FOLLOW_UP_SECTION = Regex(
        "(执行边界|边界|严格禁止|禁止|需要记录|报告|汇报|finish|" +
            "说明|注意|要求|约束|验收|全程|记录|计数|每执行|先记录|滑动前|" +
            "boundary|constraint|report|note|requirement)",
        RegexOption.IGNORE_CASE
    )

    private val GENERIC_REVEAL_TARGETS = setOf(
        "它", "这个", "那个", "这里", "那里", "列表", "条目", "内容",
        "页面", "屏幕", "底部", "item", "list", "content", "page", "screen", "bottom"
    )

    private const val MAX_REVEAL_GAP = 120

    private val ACTION = Regex(
        "(打开|开启|启用|关闭|关掉|停用|禁用|进入|点击|点开|前往|跳到|切换到|查看|显示|找到|定位到|选择|" +
            "open|turn\\s+on|turn\\s+off|enable|disable|go\\s+to|tap|click|enter|view|show|find)",
        RegexOption.IGNORE_CASE
    )

    private val QUOTED_SPAN = Regex(
        """「[^」]{1,80}」|“[^”]{1,80}”|"[^"]{1,80}"|'[^']{1,80}'"""
    )

    private val FOLLOW_UP_CUT = Regex(
        "(然后|接着|之后|随后|再|并且|并|同时|，|,|。|；|;|then|and\\s+then|after\\s+that|next)",
        RegexOption.IGNORE_CASE
    )

    private val FOLLOW_UP_WORD = Regex(
        "(打开|点击|点开|进入|输入|填写|发送|发消息|回复|提交|确认|购买|下单|支付|付款|删除|" +
            "预约|导航|关注|点赞|转发|分享|返回|后退|选择|下载|播放|" +
            "open|tap|click|enter|type|fill|send|submit|buy|pay|delete|book|navigate|follow|like|share|back|select|download|play)",
        RegexOption.IGNORE_CASE
    )

    /**
     * A click whose requested outcome is a measurable state change cannot be proved by a
     * page title alone. "点击按钮，使计数增加" must go to the model verifier even when the
     * button text sits in the top band and looks like a heading.
     */
    private val RESULT_STATE_AFTER_TARGET = Regex(
        "(计数|次数|数值|数量|用量|进度|增加|减少|变为|变成|当前值|得分|分数|余额|状态变化)",
        RegexOption.IGNORE_CASE
    )

    private val OPEN_VERBS = setOf("打开", "开启", "启用", "open", "turn on", "enable")
    private val CLOSE_VERBS = setOf("关闭", "关掉", "停用", "禁用", "turn off", "disable")
    private val VIEW_VERBS = setOf("查看", "显示", "找到", "定位到", "view", "show", "find")
    private val CLICK_VERBS = setOf("点击", "点开", "选择", "tap", "click", "select")
}

