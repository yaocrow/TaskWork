package com.taskwork.phone.actuator

/**
 * Matches a Chinese app brand to a package name through pinyin, without a per-app table.
 *
 * Users naturally say the brand ("学堂在线") while Android's launcher may show a different
 * label ("雨课堂"). Many packages still carry the brand's pinyin (`com.xuetangx.ykt`). This
 * resolver compares the transliterated query with each package segment by common-prefix
 * length and only accepts a unique best candidate. It is a launch-name hint, not automation:
 * once launched, every later step still uses the normal visible-screen loop.
 */
internal object PackagePinyinMatcher {

    /**
     * @param queryPinyin Latin transliteration of the requested name (letters only).
     * @param apps package name -> launcher label.
     * @return the unique package whose segment shares the longest prefix with the query.
     */
    fun find(queryPinyin: String, apps: Map<String, String>): String? {
        val query = normalize(queryPinyin)
        if (query.length < MIN_PREFIX) return null

        val scored = apps.keys.mapNotNull { pkg ->
            val best = pkg.split('.')
                .map(::normalize)
                .filter { it.length >= MIN_PREFIX }
                .maxOfOrNull { segment -> commonPrefixLength(query, segment) }
                ?: return@mapNotNull null
            if (best >= MIN_PREFIX) pkg to best else null
        }

        val max = scored.maxOfOrNull { it.second } ?: return null
        val top = scored.filter { it.second == max }
        return top.singleOrNull()?.first
    }

    private fun commonPrefixLength(a: String, b: String): Int {
        val limit = minOf(a.length, b.length)
        var i = 0
        while (i < limit && a[i] == b[i]) i++
        return i
    }

    private fun normalize(value: String): String =
        value.lowercase().replace(Regex("[^a-z]"), "")

    private const val MIN_PREFIX = 4
}
