package org.panboost.core.ui

/** 共享格式化工具：字节数与速率的人性化显示。 */

/** 字节数人性化（B/KB/MB/GB）。 */
fun fmtSize(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> "%.1fGB".format(bytes / 1024f / 1024f / 1024f)
    bytes >= 1024L * 1024 -> "%.1fMB".format(bytes / 1024f / 1024f)
    bytes >= 1024L -> "%dKB".format(bytes / 1024)
    else -> "${bytes}B"
}

/** 速率人性化（B/s → MB/s）。 */
fun fmtSpeed(bps: Long): String = when {
    bps >= 1024L * 1024 -> "%.1fMB/s".format(bps / 1024f / 1024f)
    bps >= 1024L -> "%dKB/s".format(bps / 1024)
    else -> "${bps}B/s"
}
