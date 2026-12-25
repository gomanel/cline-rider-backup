package com.github.gomanel.clinebackup

import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.content.ContentFactory
import java.awt.BorderLayout
import java.awt.FlowLayout
import javax.swing.JButton
import javax.swing.JPanel

/**
 * Tool window "Cline Backup" (barra lateral direita): lista os backups
 * (.zip) de `~/cline-backups/` com metadados do manifest e oferece
 * atalhos para as ações do menu Tools → Cline Backup.
 */
class ClineBackupToolWindowFactory : ToolWindowFactory {

    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val content = ContentFactory.getInstance().createContent(BackupToolWindowPanel(project), "Backups", false)
        toolWindow.contentManager.addContent(content)
    }
}

/** Painel: toolbar de ações + lista de backups compartilhada + resumo no rodapé. */
private class BackupToolWindowPanel(private val project: Project) : JPanel(BorderLayout(0, 8)) {

    private val panel = BackupListPanel()
    private val store = ClineStore()
    private val deleteButton = JButton("Apagar selecionados")

    init {
        add(
            JPanel(FlowLayout(FlowLayout.LEFT, 6, 0)).apply {
                add(JButton("Backup agora…").apply { addActionListener { ClineBackupAction().backupNow(project) } })
                add(JButton("Restaurar…").apply { addActionListener { ClineRestoreAction().restoreNow(project) } })
                add(JButton("Atualizar").apply { addActionListener { panel.refresh() } })
                add(deleteButton.apply { addActionListener { deleteSelected() } })
            },
            BorderLayout.NORTH
        )

        panel.list.selectionModel.addListSelectionListener {
            deleteButton.isEnabled = panel.selectedEntries().isNotEmpty()
        }
        add(panel, BorderLayout.CENTER)

        // Atualiza ao mostrar o painel (abertura/retorno da tool window).
        addHierarchyListener { if (isShowing) panel.refresh() }
        panel.refresh()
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