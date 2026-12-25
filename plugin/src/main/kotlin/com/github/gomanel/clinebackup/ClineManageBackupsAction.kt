package com.github.gomanel.clinebackup

import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.Messages
import com.intellij.ui.components.JBLabel
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.FlowLayout
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel

/**
 * Ação "Manage Backups…" (menu Tools → Cline Backup):
 * lista os backups (.zip) de `~/cline-backups/` (mais recente primeiro)
 * com tamanho e metadados do manifest, e apaga os selecionados após
 * confirmação. Não toca nos dados do Cline — só remove arquivos .zip.
 */
class ClineManageBackupsAction : AnAction() {

    override fun actionPerformed(e: AnActionEvent) {
        ManageBackupsDialog(e.project).showAndGet()
    }
}

/** Diálogo modal: lista de backups + remoção dos selecionados. */
private class ManageBackupsDialog(private val project: Project?) : DialogWrapper(project) {

    private val panel = BackupListPanel()
    private val store = ClineStore()
    private val deleteButton = JButton("Apagar selecionados")

    init {
        title = "Backups do Cline"
        init()
        panel.refresh()
        panel.list.selectionModel.addListSelectionListener {
            deleteButton.isEnabled = panel.selectedEntries().isNotEmpty()
        }
        deleteButton.isEnabled = false
    }

    override fun createCenterPanel(): JComponent = JPanel(BorderLayout(0, 8)).apply {
        preferredSize = Dimension(680, 420)

        add(
            JBLabel(
                "<html>Backups em <b>${panel.backupDir}</b> — do mais recente para o mais antigo.<br/>" +
                    "Selecione um ou mais e clique em \"Apagar selecionados\". " +
                    "Apenas os arquivos .zip são removidos; os dados do Cline não são tocados.</html>"
            ),
            BorderLayout.NORTH
        )
        add(panel, BorderLayout.CENTER)
    }

    override fun createSouthPanel(): JComponent = JPanel(FlowLayout(FlowLayout.RIGHT)).apply {
        add(deleteButton.apply { addActionListener { deleteSelected() } })
        add(JButton("Fechar").apply { addActionListener { close(DialogWrapper.CANCEL_EXIT_CODE) } })
    }

    private fun deleteSelected() {
        val selected = panel.selectedEntries()
        if (selected.isEmpty()) return

        val preview = selected.take(5).joinToString("\n") { "  • ${it.zipPath}" } +
            if (selected.size > 5) "\n  … e mais ${selected.size - 5}" else ""
        val confirm = Messages.showYesNoDialog(
            project,
            "Apagar ${selected.size} backup(s)?\n\n$preview\n\n" +
                "Os arquivos .zip serão removidos permanentemente. " +
                "Os dados do Cline não são afetados.",
            "Apagar backups",
            "Apagar",
            "Cancelar",
            Messages.getWarningIcon()
        )
        if (confirm != Messages.YES) return

        val failures = mutableListOf<String>()
        for (entry in selected) {
            try {
                store.deleteBackup(entry.zipPath)
            } catch (t: Throwable) {
                failures += "${entry.zipPath.fileName}: ${t.message ?: t.javaClass.simpleName}"
            }
        }
        panel.refresh()
        if (failures.isEmpty()) {
            notifyInfo("${selected.size} backup(s) apagado(s) de ${panel.backupDir}.")
        } else {
            Messages.showErrorDialog(project, failures.joinToString("\n"), "Falha ao apagar")
        }
    }
}