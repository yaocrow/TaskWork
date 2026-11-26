package com.taskwork.phone.model

/**
 * Small read-only snapshot of device state that helps the model reason without spending an
 * extra model round or guessing from the status bar. It never includes identifiers or content.
 */
data class DeviceContext(
    val localTime: String,
    val batteryPercent: Int? = null,
    val charging: Boolean? = null,
    val screenLocked: Boolean? = null
) {
    fun promptBlock(): String = buildString {
        append("本地设备状态：")
        append(localTime)
        batteryPercent?.let { append("，电量 ").append(it).append('%') }
        charging?.let { append(if (it) "，正在充电" else "，未充电") }
        screenLocked?.let { locked ->
            if (locked) {
                append("，锁屏中（不要猜测密码/图案；需要用户先解锁）")
            } else {
                append("，未锁屏")
            }
        }
    }
}