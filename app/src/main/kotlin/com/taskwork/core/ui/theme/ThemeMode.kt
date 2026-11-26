package com.taskwork.core.ui.theme

/** User-selected appearance. SYSTEM follows the Android dark-mode setting. */
enum class ThemeMode(
    val label: String,
    val description: String
) {
    SYSTEM("系统", "跟随 Android 的深色设置自动切换"),
    LIGHT("浅色", "奶油纸与珊瑚色，适合白天使用"),
    DARK("深色", "深蓝夜色与柔和珊瑚，适合夜间使用");

    companion object {
        fun fromName(raw: String?): ThemeMode =
            entries.firstOrNull { it.name == raw } ?: SYSTEM
    }
}
