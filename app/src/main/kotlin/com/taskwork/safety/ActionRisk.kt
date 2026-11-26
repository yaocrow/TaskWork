package com.taskwork.safety

/**
 * What kind of consequence an action can have. This drives the wording shown to the user
 * when approval is requested, so it stays coarse on purpose.
 */
enum class RiskCategory {
    NONE,
    PAYMENT,
    MESSAGING,
    DELETION,
    CALL,
    CREDENTIAL,
    SYSTEM,
    UNKNOWN_TARGET
}

enum class RiskLevel {
    /** Safe to run unattended. */
    LOW,

    /** Allowed, but recorded in the audit trail. */
    MEDIUM,

    /** Requires an explicit human approval for every single occurrence. */
    HIGH,

    /** Never allowed, even with approval: the user must do it themselves. */
    FORBIDDEN
}

/**
 * The facts about a target that the risk rules are allowed to look at.
 * Deliberately Android-free so the rules can be unit tested on the JVM.
 */
data class RiskTarget(
    val text: String? = null,
    val description: String? = null,
    val hint: String? = null,
    val viewId: String? = null,
    val className: String? = null,
    val password: Boolean = false,
    val editable: Boolean = false
) {
    /** Text a user can read on the target, used for exact safe-dismiss matching. */
    val visibleText: String
        get() = listOfNotNull(text, description, hint)
            .joinToString(" ")
            .trim()

    /**
     * Everything that can identify the target for risk matching. Resource ids are included:
     * many icon buttons have no readable text, but `btn_pay` / `et_password` still tells us
     * exactly what they are.
     */
    val visibleLabel: String
        get() = listOfNotNull(
            visibleText.takeIf { it.isNotBlank() },
            viewId
        ).joinToString(" ").trim()
}

data class RiskAssessment(
    val level: RiskLevel,
    val category: RiskCategory,
    val reason: String,
    val matchedKeyword: String? = null
)

/**
 * Rule-based risk assessment. It is intentionally conservative: a false positive costs one
 * extra tap for the user, a false negative can cost money or delete data.
 *
 * Order of evaluation matters:
 *  1. exact cancel/dismiss labels are low risk (avoid approval fatigue on dialogs), but a
 *     compound label such as "关闭并删除" is not treated as a safe dismiss;
 *  2. self-elevation inside system settings is forbidden (an agent must never grant itself power);
 *  3. credential entry is forbidden;
 *  4. money / sending / deleting / calling are high risk.
 */
object ActionRisk {

    // ---- keyword tables -------------------------------------------------------------------------

    private val CANCEL_WORDS = listOf(
        "取消", "返回", "关闭", "以后再说", "稍后", "跳过", "再看看",
        "cancel", "dismiss", "not now", "later"
    )

    private val PAYMENT_WORDS = listOf(
        "立即支付", "确认支付", "去支付", "支付", "付款", "去结算", "结算",
        "提交订单", "立即购买", "确认下单", "确认购买", "购买", "下单",
        "转账", "汇款", "打款", "充值", "打赏", "提现", "开通会员", "续费",
        "pay", "pay now", "confirm payment", "place order", "checkout", "transfer", "top up"
    )

    private val MESSAGING_WORDS = listOf(
        "发送", "发送消息", "发布", "群发", "提交", "发表", "上传",
        "send", "publish", "post", "submit", "share"
    )

    private val DELETION_WORDS = listOf(
        "删除", "清空", "移除", "卸载", "注销", "解绑", "清除数据",
        "格式化", "退出登录", "退出账号", "重置",
        "delete", "remove", "uninstall", "wipe", "log out", "sign out", "reset"
    )

    private val CALL_WORDS = listOf(
        "呼叫", "拨打", "拨号", "打电话", "call", "dial"
    )

    private val CREDENTIAL_WORDS = listOf(
        "密码", "验证码", "动态码", "校验码", "支付密码", "登录密码", "安全码",
        "口令", "银行卡", "卡号", "身份证", "身份证号",
        "password", "passwd", "passcode", "pin", "otp", "captcha", "cvv", "cvc",
        "verify", "verification", "verification code", "one-time code", "security code",
        "card number", "credit card", "bank card"
    )

    /** Actions inside system settings that would give the agent more power over the device. */
    private val SELF_ELEVATION_WORDS = listOf(
        "无障碍", "辅助功能", "设备管理器", "设备管理", "未知来源", "安装未知应用",
        "开发者选项", "USB 调试", "root", "超级用户", "accessibility", "device admin"
    )

    /**
     * System surfaces where an agent must never act, even with approval: changing quick
     * settings can cut connectivity or power off the phone, permission dialogs grant new
     * capabilities, and the package installer can install software.
     */
    private val HARD_BLOCKED_PACKAGE_FRAGMENTS = listOf(
        "systemui", "permissioncontroller", "packageinstaller"
    )

    /** Destructive actions that must be performed by the user, never by the model. */
    private val FACTORY_RESET_WORDS = listOf(
        "恢复出厂设置", "恢复出厂", "清除所有数据", "清除全部数据", "抹掉所有内容",
        "factory reset", "erase all data", "erase everything"
    )

    /** Package-name fragments that mark a surface where a blind tap is never safe. */
    private val RISKY_PACKAGE_FRAGMENTS = listOf(
        "bank", "pay", "wallet", "alipay", "tenpay", "unionpay", "cmb", "icbc",
        "ccb", "abchina", "boc", "psbc", "settings"
    )

    private fun inSystemSettings(pkg: String?): Boolean =
        pkg != null && (pkg.endsWith(".settings") || pkg.contains("settings"))

    fun isHardBlockedPackage(pkg: String?): Boolean {
        if (pkg == null) return false
        val lower = pkg.lowercase()
        return HARD_BLOCKED_PACKAGE_FRAGMENTS.any { lower.contains(it) }
    }

    fun isRiskyPackage(pkg: String?): Boolean {
        if (pkg == null) return false
        val lower = pkg.lowercase()
        return RISKY_PACKAGE_FRAGMENTS.any { lower.contains(it) }
    }

    // ---- assessment -----------------------------------------------------------------------------

    /**
     * A tap/long-press on an identified element.
     *
     * @param visibleScreenText the surrounding screen text is deliberately NOT used: matching
     *   payment keywords anywhere on screen would flag harmless navigation whenever a price
     *   is visible. Only the target's own label and resource id count.
     */
    fun assessElementAction(
        target: RiskTarget,
        foregroundPackage: String?,
        isLongPress: Boolean = false
    ): RiskAssessment {
        val readable = target.visibleText
        val label = normalize(target.visibleLabel)
        if (isHardBlockedPackage(foregroundPackage)) {
            return RiskAssessment(
                RiskLevel.FORBIDDEN, RiskCategory.SYSTEM,
                "目标是系统界面、权限弹窗或安装器控件，AI 永久无权操作，请手动完成",
                null
            )
        }

        if (label.isBlank()) {
            return assessUnknownTarget(foregroundPackage, "目标元素无可读文本")
        }

        FACTORY_RESET_WORDS.firstOrNull { containsKeyword(label, normalize(it)) }?.let { word ->
            return RiskAssessment(
                RiskLevel.FORBIDDEN, RiskCategory.SYSTEM,
                "恢复出厂/清空设备必须由用户手动执行（命中「$word」）",
                word
            )
        }

        // Exact-match only. A label such as "关闭并删除" must not inherit the safety of
        // "关闭" and skip deletion approval.
        if (isExactCancel(normalize(readable))) {
            return RiskAssessment(
                RiskLevel.LOW, RiskCategory.NONE, "取消/关闭类操作，无需审批", null
            )
        }

        if (inSystemSettings(foregroundPackage)) {
            val hit = SELF_ELEVATION_WORDS.firstOrNull { containsKeyword(label, normalize(it)) }
            if (hit != null) {
                return RiskAssessment(
                    RiskLevel.FORBIDDEN, RiskCategory.SYSTEM,
                    "该操作会扩大 AI 对设备的控制权限（命中「$hit」），必须由用户手动完成",
                    hit
                )
            }
        }

        return when (val hit = firstHit(label)) {
            is HitCredential -> RiskAssessment(
                RiskLevel.FORBIDDEN, RiskCategory.CREDENTIAL,
                "目标是密码/验证码/支付凭据类字段，TaskWork 不代你操作",
                hit.word
            )
            is HitPayment -> high(RiskCategory.PAYMENT, hit.word, "涉及资金/下单，需要你确认")
            is HitMessaging -> high(
                RiskCategory.MESSAGING, hit.word,
                if (isLongPress) "长按可能触发发送/发布，需要你确认" else "该操作会对外发送内容，需要你确认"
            )
            is HitDeletion -> high(RiskCategory.DELETION, hit.word, "该操作可能删除数据，需要你确认")
            is HitCall -> high(RiskCategory.CALL, hit.word, "该操作会拨出电话，需要你确认")
            null -> RiskAssessment(
                RiskLevel.LOW, RiskCategory.NONE, "普通界面操作", null
            )
        }
    }

    /** A tap at raw coordinates, where nothing is known about what sits under the finger. */
    fun assessCoordinateAction(foregroundPackage: String?): RiskAssessment =
        if (isHardBlockedPackage(foregroundPackage)) {
            RiskAssessment(
                RiskLevel.FORBIDDEN, RiskCategory.SYSTEM,
                "不能在系统界面/权限弹窗/安装器上按坐标操作，请手动完成",
                null
            )
        } else if (isRiskyPackage(foregroundPackage)) {
            RiskAssessment(
                RiskLevel.HIGH, RiskCategory.UNKNOWN_TARGET,
                "在支付/银行/系统设置类应用内按坐标盲点，无法核实目标，需要你确认",
                null
            )
        } else {
            RiskAssessment(
                RiskLevel.HIGH, RiskCategory.UNKNOWN_TARGET,
                "坐标点击，目标未经元素校验、无法确认后果，需要你确认",
                null
            )
        }

    /** Text entry. Only credential fields are refused; ordinary text is low risk. */
    fun assessTextInput(target: RiskTarget, text: String): RiskAssessment {
        val label = normalize(target.visibleLabel)
        val hit = CREDENTIAL_WORDS.firstOrNull { containsKeyword(label, normalize(it)) }
        if (target.password || hit != null) {
            return RiskAssessment(
                RiskLevel.FORBIDDEN, RiskCategory.CREDENTIAL,
                "目标为密码/验证码/支付凭据类字段，TaskWork 不代你输入",
                hit
            )
        }
        if (target.editable && text.length > MAX_INPUT_LEN) {
            return RiskAssessment(
                RiskLevel.MEDIUM, RiskCategory.NONE,
                "超长文本输入（${text.length} 字），已记录",
                null
            )
        }
        return RiskAssessment(RiskLevel.LOW, RiskCategory.NONE, "普通文本输入", null)
    }

    /** Scrolling, back and app launch cannot commit a transaction on their own. */
    fun assessNavigation(): RiskAssessment =
        RiskAssessment(RiskLevel.LOW, RiskCategory.NONE, "导航类操作", null)

    /**
     * Whether an approval must be considered invalid after the screen changed. Comparing level
     * and category catches the dangerous cases (low -> payment, deletion -> payment, etc.)
     * without rejecting cosmetic wording changes.
     */
    fun materiallyChanged(before: RiskAssessment, after: RiskAssessment): Boolean =
        before.level != after.level || before.category != after.category

    private fun assessUnknownTarget(
        foregroundPackage: String?,
        why: String
    ): RiskAssessment =
        if (isRiskyPackage(foregroundPackage)) {
            RiskAssessment(
                RiskLevel.HIGH, RiskCategory.UNKNOWN_TARGET,
                "$why，且当前为支付/银行/系统设置类应用，需要你确认",
                null
            )
        } else {
            RiskAssessment(
                RiskLevel.HIGH, RiskCategory.UNKNOWN_TARGET,
                "$why，无法确认后果，需要你确认",
                null
            )
        }

    private fun high(category: RiskCategory, word: String, reason: String) =
        RiskAssessment(RiskLevel.HIGH, category, reason, word)

    // ---- keyword matching -----------------------------------------------------------------------

    private sealed interface Hit
    private data class HitPayment(val word: String) : Hit
    private data class HitMessaging(val word: String) : Hit
    private data class HitDeletion(val word: String) : Hit
    private data class HitCall(val word: String) : Hit
    private data class HitCredential(val word: String) : Hit

    /**
     * Credential matching runs first so "支付密码" is FORBIDDEN rather than merely HIGH.
     * Payment is checked before messaging because "提交订单" is a purchase, not a post.
     */
    private fun firstHit(label: String): Hit? {
        matchFirst(label, CREDENTIAL_WORDS)?.let { return HitCredential(it) }
        matchFirst(label, PAYMENT_WORDS)?.let { return HitPayment(it) }
        matchFirst(label, DELETION_WORDS)?.let { return HitDeletion(it) }
        matchFirst(label, CALL_WORDS)?.let { return HitCall(it) }
        matchFirst(label, MESSAGING_WORDS)?.let { return HitMessaging(it) }
        return null
    }

    private fun matchFirst(label: String, words: List<String>): String? =
        words.filter { containsKeyword(label, normalize(it)) }.maxByOrNull { it.length }

    private fun isExactCancel(label: String): Boolean =
        label.isNotEmpty() && CANCEL_WORDS.any { label == normalize(it) }

    private fun normalize(value: String): String =
        value
            .replace(CAMEL_BOUNDARY, "$1 $2")
            .lowercase()
            .replace(NON_WORD, " ")
            .trim()

    private fun containsKeyword(haystack: String, keyword: String): Boolean {
        if (keyword.isEmpty()) return false
        if (keyword.contains(' ') || keyword.any { it.code > 127 }) {
            return haystack.contains(keyword)
        }
        return haystack.split(' ').any { token ->
            token == keyword ||
                (token.length > keyword.length && token.startsWith(keyword) &&
                    token.drop(keyword.length).all { it.isDigit() }) ||
                (keyword.length >= 5 && token.startsWith(keyword))
        }
    }

    private val CAMEL_BOUNDARY = Regex("([a-z0-9])([A-Z])")
    private val NON_WORD = Regex("[^a-z0-9\\u4e00-\\u9fff]+")
    private const val MAX_INPUT_LEN = 200
}
