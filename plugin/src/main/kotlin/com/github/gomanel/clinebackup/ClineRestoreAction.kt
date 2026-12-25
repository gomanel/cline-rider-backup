package com.github.gomanel.clinebackup

import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.fileChooser.FileChooser
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import java.nio.file.Paths

/**
 * Ação "Restore From Backup…" (menu Tools → Cline Backup):
 * mescla um backup (.zip) ao histórico atual via `INSERT OR IGNORE`,
 * preservando as datas originais (apêndice cronológico) e copiando apenas
 * pastas de sessão ausentes. Nunca sobrescreve nem apaga dados.
 */
class ClineRestoreAction : AnAction() {

    override fun actionPerformed(e: AnActionEvent) = restoreNow(e.project)

    /** Ponto de entrada reutilizável pela tool window (mesma lógica do menu). */
    fun restoreNow(project: Project?) {
        val descriptor = FileChooserDescriptorFactory.createSingleFileDescriptor("zip")
            .withTitle("Selecione o backup do Cline (.zip)")
            .withDescription("Backup gerado pelo cline-backup.sh ou por esta ação do plugin.")

        val zip = FileChooser.chooseFile(descriptor, project, null) ?: return

        val confirm = Messages.showYesNoDialog(
            project,
            "Restaurar a partir de:\n${zip.path}\n\n" +
                "As tasks serão APENDADAS ao histórico atual, preservando as datas " +
                "originais. Nada será apagado ou sobrescrito; tasks duplicadas são " +
                "ignoradas.\n\nContinuar?",
            "Restaurar backup do Cline",
            "Restaurar",
            "Cancelar",
            Messages.getQuestionIcon()
        )
        if (confirm != Messages.YES) return

        object : Task.Modal(project, "Restauração das tasks do Cline…", false) {
            private var report: ClineStore.RestoreReport? = null
            private var failure: Throwable? = null

            override fun run(indicator: ProgressIndicator) {
                try {
                    indicator.isIndeterminate = false
                    report = ClineStore().restoreFrom(Paths.get(zip.path))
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
                val r = report ?: return
                notifyInfo(
                    "Restauração concluída: ${r.addedSessions} tasks novas no banco " +
                        "(${r.before} → ${r.after}), ${r.foldersCopied} pastas de sessão copiadas.\n" +
                        "Reinicie o Rider (ou reabra a janela do Cline) para a UI " +
                        "recarregar o histórico."
                )
            }
        }.queue()
    }
}