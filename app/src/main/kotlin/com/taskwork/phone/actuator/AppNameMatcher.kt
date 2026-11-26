package com.taskwork.phone.actuator

/**
 * Pure resolver for "open app by name". Kept separate from [PhoneActuator] so the matching
 * rules (especially exact-name priority) are unit-testable without Android.
 *
 * Exact matches must win: a phone with both "微信" and "微信读书" should open "微信" when the
 * user asks for "微信", not refuse as ambiguous. Only genuinely ambiguous substring matches
 * (e.g. "QQ" matching several packages) are reported back to the model.
 */
internal object AppNameMatcher {

    sealed interface Result {
        data class Match(val packageName: String, val label: String) : Result
        data object NotFound : Result
        data class Ambiguous(val candidates: List<Pair<String, String>>) : Result
    }

    /** @param apps package name -> launcher label. */
    fun resolve(wantedRaw: String, apps: Map<String, String>): Result {
        val wanted = wantedRaw.trim()
        if (wanted.isEmpty()) return Result.NotFound

        // Launcher labels commonly contain spaces that users omit ("TaskWork 操控测试目标"
        // vs "TaskWork操控测试目标"). Ignore all whitespace for identity; keep a separate
        // raw comparison only for diagnostics.
        val normalizedWanted = normalizeName(wanted)
        val labelExact = apps.filterValues { normalizeName(it) == normalizedWanted }
        val packageExact = apps.filterKeys { normalizeName(it) == normalizedWanted }
        val aliasExact: Map<String, String> = if (labelExact.isEmpty() && packageExact.isEmpty()) {
            val aliases = aliasesFor(wanted)
            if (aliases.isEmpty()) emptyMap()
            else apps.filterValues { label ->
                aliases.any { alias -> normalizeName(label) == normalizeName(alias) }
            }
        } else {
            emptyMap()
        }
        val candidates = when {
            labelExact.isNotEmpty() -> labelExact
            packageExact.isNotEmpty() -> packageExact
            aliasExact.isNotEmpty() -> aliasExact
            else -> {
                val substringMatches = apps.filter { (pkg, label) ->
                    normalizeName(label).contains(normalizedWanted) ||
                        normalizeName(pkg).contains(normalizedWanted)
                }
                if (substringMatches.isNotEmpty()) {
                    substringMatches
                } else {
                    // A user often names a page/feature rather than the launcher label:
                    // "TaskWork操控测试目标" vs launcher "TaskWork Demo Target". Accept a
                    // unique launcher label whose first word is a prefix of the request.
                    // Exact/alias/substring matches above always win, and more than one
                    // prefix candidate is still reported as ambiguous.
                    val prefixMatches = apps.filter { (_, label) ->
                        val firstWord = normalizeName(label.trim().substringBefore(' '))
                        firstWord.length >= MIN_PREFIX_WORD_LENGTH &&
                            normalizedWanted.startsWith(firstWord)
                    }
                    if (prefixMatches.size > 1) {
                        return Result.Ambiguous(
                            prefixMatches.entries.take(MAX_REPORTED).map { it.key to it.value }
                        )
                    }
                    prefixMatches
                }
            }
        }

        return when (candidates.size) {
            0 -> Result.NotFound
            1 -> {
                val (pkg, label) = candidates.entries.first()
                Result.Match(pkg, label)
            }
            else -> Result.Ambiguous(
                candidates.entries.take(MAX_REPORTED).map { it.key to it.value }
            )
        }
    }

    private const val MAX_REPORTED = 6
    private const val MIN_PREFIX_WORD_LENGTH = 3

    /** Identity form for labels and user queries: case- and whitespace-insensitive. */
    private fun normalizeName(value: String): String =
        value.trim().replace(Regex("""\s+"""), "").lowercase()

    /**
     * Generic bilingual aliases for common system-level app names. They only apply when no
     * launcher label or package matches exactly, so they cannot override a real app name.
     * This is not per-app automation: the same table also lets a Chinese request open an
     * English-labelled system app (and the reverse).
     */
    private fun aliasesFor(wanted: String): List<String> {
        val normalized = normalizeName(wanted)
        return ALIAS_GROUPS.firstOrNull { group ->
            group.any { normalizeName(it) == normalized }
        }.orEmpty()
    }

    private val ALIAS_GROUPS = listOf(
        listOf("文件管理", "文件管理器", "文件", "files", "file manager", "documents", "documentsui"),
        listOf("设置", "系统设置", "settings"),
        listOf("图库", "相册", "照片", "gallery", "photos"),
        listOf("相机", "照相机", "camera"),
        listOf("时钟", "闹钟", "clock", "desk clock"),
        listOf("日历", "calendar"),
        listOf("计算器", "calculator"),
        listOf("浏览器", "browser", "chrome")
    )
}
