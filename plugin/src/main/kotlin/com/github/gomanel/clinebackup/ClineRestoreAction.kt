package com.github.gomanel.clinebackup

import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.Messages
import com.intellij.ui.components.JBLabel
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.nio.file.Path
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.ListSelectionModel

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
        val zip = BackupPickerDialog(project).showAndPick() ?: return

        val confirm = Messages.showYesNoDialog(
            project,
            "Restaurar a partir de:\n$zip\n\n" +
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
                    report = ClineStore().restoreFrom(zip)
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

/**
 * Diálogo "Restaurar a partir de backup": lista os .zip de `~/cline-backups/`
 * (mesmo formato do "Manage Backups…") para seleção única, em vez de navegar
 * pelas pastas do sistema. Duplo clique no item também confirma.
 */
private class BackupPickerDialog(private val project: Project?) : DialogWrapper(project) {

    private val panel = BackupListPanel()
    private val restoreButton = JButton("Restaurar")
    private var selectedZip: Path? = null

    init {
        title = "Restaurar a partir de backup"
        init()
        panel.setSelectionMode(ListSelectionModel.SINGLE_SELECTION)
        panel.refresh()
        panel.list.selectionModel.addListSelectionListener {
            restoreButton.isEnabled = panel.selectedEntries().size == 1
        }
        restoreButton.isEnabled = false
        panel.list.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                if (e.clickCount == 2) confirm()
            }
        })
    }

    override fun createCenterPanel(): JComponent = JPanel(BorderLayout(0, 8)).apply {
        preferredSize = Dimension(680, 420)
        add(
            JBLabel(
                "<html>Selecione um backup de <b>${panel.backupDir}</b> para restaurar.<br/>" +
                    "As tasks serão apendadas ao histórico atual (INSERT OR IGNORE), " +
                    "preservando as datas originais; nada é sobrescrito ou apagado.</html>"
            ),
            BorderLayout.NORTH
        )
        add(panel, BorderLayout.CENTER)
    }

    override fun createSouthPanel(): JComponent = JPanel(FlowLayout(FlowLayout.RIGHT)).apply {
        add(restoreButton.apply { addActionListener { confirm() } })
        add(JButton("Cancelar").apply { addActionListener { close(DialogWrapper.CANCEL_EXIT_CODE) } })
    }

    private fun confirm() {
        val entry = panel.selectedEntries().singleOrNull() ?: return
        selectedZip = entry.zipPath
        close(DialogWrapper.OK_EXIT_CODE)
    }

    /** Mostra o diálogo e retorna o zip escolhido, ou null se cancelado. */
    fun showAndPick(): Path? {
        showAndGet()
        return selectedZip
    }
}