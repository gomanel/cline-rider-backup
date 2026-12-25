package com.github.gomanel.clinebackup

import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Ação "Backup Tasks Now…" (menu Tools → Cline Backup):
 * snapshot consistente do `sessions.db` + transcrições em um zip sob
 * `~/cline-backups/`. Pode rodar com o IDE aberto.
 */
class ClineBackupAction : AnAction() {

    override fun actionPerformed(e: AnActionEvent) = backupNow(e.project)

    /** Ponto de entrada reutilizável pela tool window (mesma lógica do menu). */
    fun backupNow(project: Project?) {
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        val target = ClineStore.defaultBackupDir().resolve("cline-$stamp.zip")

        object : Task.Modal(project, "Backup das tasks do Cline…", false) {
            private var info: ClineStore.BackupInfo? = null
            private var failure: Throwable? = null

            override fun run(indicator: ProgressIndicator) {
                try {
                    indicator.isIndeterminate = false
                    info = ClineStore().backupTo(target)
                } catch (t: Throwable) {
                    failure = t
                }
            }

            override fun onSuccess() {
                val error = failure
                if (error != null) {
                    notifyError(error)
                    return
                }
                val result = info ?: return
                notifyInfo(
                    "Backup criado: ${result.zipPath}\n" +
                        "${result.sessionsInDb} tasks no banco, " +
                        "${result.sessionFolders} pastas de sessão, " +
                        "${humanBytes(result.bytes)}."
                )
                // Avisa UIs abertas (tool window) para recarregarem a lista.
                ClineBackupEvents.fireBackupFinished()
            }
        }.queue()
    }
}