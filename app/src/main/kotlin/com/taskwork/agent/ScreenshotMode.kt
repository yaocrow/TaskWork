package com.taskwork.agent

/**
 * How screenshots are attached to the model request.
 *
 * A full-screen JPEG is by far the most expensive part of one agent step on a phone: it costs
 * an encode, an uplink of tens to hundreds of KB and hundreds of image tokens, every round.
 * The accessibility tree already carries the same text in most apps, so shipping a picture on
 * every step mainly adds latency.
 *
 * [ON_DEMAND] therefore keeps the first observation visual (the screen after a launch is the
 * one the model cannot know from history), auto-attaches a picture whenever the tree looks
 * image-like, and lets the model ask for one explicitly with the `look` tool. [ALWAYS] restores
 * the old per-step behaviour, [OFF] never produces or uploads an image.
 *
 * Persisted by name, so the enum names are covered by the R8 keep rules.
 */
enum class ScreenshotMode {
    OFF,
    ON_DEMAND,
    ALWAYS;

    /** Whether a screenshot is allowed to leave the device at all. */
    val allowsUpload: Boolean get() = this != OFF

    val displayName: String get() = when (this) {
        OFF -> "关闭"
        ON_DEMAND -> "按需"
        ALWAYS -> "每步"
    }

    companion object {
        /** Default stays privacy-first: nothing is uploaded until the user opts in. */
        val DEFAULT = OFF

        fun fromName(raw: String?): ScreenshotMode =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: DEFAULT
    }
}
