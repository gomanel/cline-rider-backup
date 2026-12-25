package com.github.gomanel.clinebackup

import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType

/**
 * Helpers de notificação do plugin. O grupo "Cline Backup" é declarado em
 * `plugin.xml` (displayType BALLOON).
 */
internal fun notifyInfo(text: String) = notify(NotificationType.INFORMATION, text)

internal fun notifyError(error: Throwable) =
    notify(NotificationType.ERROR, error.message ?: error.javaClass.simpleName)

private fun notify(type: NotificationType, text: String) {
    NotificationGroupManager.getInstance()
        .getNotificationGroup("Cline Backup")
        .createNotification("Cline Backup", text, type)
        .notify(null)
}

/** Formata bytes de forma legível (ex.: "14.2 MB"). */
internal fun humanBytes(bytes: Long): String = when {
    bytes >= 1L shl 30 -> String.format("%.1f GB", bytes.toDouble() / (1L shl 30))
    bytes >= 1L shl 20 -> String.format("%.1f MB", bytes.toDouble() / (1L shl 20))
    bytes >= 1L shl 10 -> String.format("%.1f KB", bytes.toDouble() / (1L shl 10))
    else -> "$bytes B"
}