package com.taskwork.agent

import com.taskwork.phone.model.ScreenSnapshot

/**
 * Detects a login / registration wall before the loop burns steps bouncing between the app
 * and the launcher.
 *
 * Tieba, Xiaohongshu and many other apps paint their login gate with custom views: the tree
 * may contain only one labelled "手机号注册" and one unlabelled clickable bar. The agent then
 * opens the app, taps the bar, lands on a credential page, presses back, and repeats until a
 * generic no-progress brake fires. That is technically safe but useless to the user.
 *
 * This detector is deliberately conservative: it needs either an explicit login+registration
 * pair, or a strong phrase such as "账号登录" / "手机号注册", on a page with few labels.
 */
object AuthWallDetector {

    private val LOGIN_WORDS = listOf(
        "登录", "登陆", "log in", "login", "sign in", "signin"
    )
    private val REGISTER_WORDS = listOf(
        "注册", "register", "sign up", "signup", "创建账号", "create account"
    )
    private val STRONG_PHRASES = listOf(
        "账号登录", "手机号注册", "登录/注册", "登录后", "请先登录", "请登录",
        "sign in to continue", "log in to continue", "登录以继续"
    )

    /**
     * @param task the user's original instruction. If the user explicitly asked to log in or
     *   register, a credential page is the destination, not a blocker.
     * @return a user-facing explanation when the current screen is a login wall; null otherwise.
     */
    fun detect(snapshot: ScreenSnapshot, task: String): String? {
        val pkg = snapshot.foregroundPackage ?: return null
        if (pkg == "com.taskwork" || pkg == "com.android.systemui") return null
        if (taskWantsAuth(task)) return null

        val labels = snapshot.flatNodes.mapNotNull { node ->
            val raw = node.text ?: node.description ?: node.hint ?: return@mapNotNull null
            raw.replace('\n', ' ').trim().takeIf { it.isNotEmpty() }
        }.distinct()
        if (labels.isEmpty()) return null

        val login = labels.filter { label -> LOGIN_WORDS.any { label.contains(it, ignoreCase = true) } }
        val register = labels.filter { label -> REGISTER_WORDS.any { label.contains(it, ignoreCase = true) } }
        val strong = labels.filter { label ->
            STRONG_PHRASES.any { label.contains(it, ignoreCase = true) }
        }

        val isWall = strong.isNotEmpty() ||
            (login.isNotEmpty() && register.isNotEmpty() && labels.size <= 24) ||
            (login.isNotEmpty() && labels.any { it.contains("验证码") } &&
                labels.any { it.contains("获取验证码") })
        if (!isWall) return null

        val evidence = (strong + login + register).distinct().take(3)
            .joinToString("、")
            .ifBlank { "登录 / 注册" }
        return "这个 App 停在登录或注册页（识别到：$evidence）。TaskWork 不会代你输入账号、密码或验证码；" +
            "请在这个页面手动登录，登录后点「重试」再继续。"
    }

    private fun taskWantsAuth(task: String): Boolean {
        val lower = task.lowercase()
        return listOf("登录", "登陆", "注册", "sign in", "login", "log in", "register", "sign up")
            .any { lower.contains(it) }
    }
}
