package com.github.gomanel.clinebackup

import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.Messages
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBScrollPane
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.FlowLayout
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.swing.DefaultListModel
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.ListCellRenderer
import javax.swing.ListSelectionModel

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

    private val backupDir: Path = ClineStore.defaultBackupDir()
    private val store = ClineStore()
    private val model = DefaultListModel<ClineStore.BackupEntry>()
    private val list = JBList(model)
    private val summary = JBLabel()
    private val deleteButton = JButton("Apagar selecionados")

    init {
        title = "Backups do Cline"
        init()
        refresh()
    }

    override fun createCenterPanel(): JComponent = JPanel(BorderLayout(0, 8)).apply {
        preferredSize = Dimension(680, 420)

        add(
            JBLabel(
                "<html>Backups em <b>$backupDir</b> — do mais recente para o mais antigo.<br/>" +
                    "Selecione um ou mais e clique em \"Apagar selecionados\". " +
                    "Apenas os arquivos .zip são removidos; os dados do Cline não são tocados.</html>"
            ),
            BorderLayout.NORTH
        )

        list.selectionModel.selectionMode = ListSelectionModel.MULTIPLE_INTERVAL_SELECTION
        list.cellRenderer = ListCellRenderer<ClineStore.BackupEntry> { _, value, _, isSelected, _ ->
            JBLabel(value?.let { formatEntry(it) } ?: "").apply {
                background = if (isSelected) list.selectionBackground else list.background
                foreground = if (isSelected) list.selectionForeground else list.foreground
            }
        }
        list.selectionModel.addListSelectionListener {
            deleteButton.isEnabled = selectedEntries().isNotEmpty()
        }
        add(JBScrollPane(list), BorderLayout.CENTER)
        add(summary, BorderLayout.SOUTH)
    }

    override fun createSouthPanel(): JComponent = JPanel(FlowLayout(FlowLayout.RIGHT)).apply {
        add(deleteButton.apply { addActionListener { deleteSelected() } })
        add(JButton("Fechar").apply { addActionListener { close(DialogWrapper.CANCEL_EXIT_CODE) } })
    }

    private fun refresh() {
        val entries = runCatching { store.listBackups(backupDir) }.getOrDefault(emptyList())
        model.clear()
        entries.forEach { model.addElement(it) }
        summary.text = when {
            entries.isEmpty() -> "Nenhum backup encontrado em $backupDir"
            else -> "${entries.size} backup(s) — ${humanBytes(entries.sumOf { it.bytes })} no total"
        }
        deleteButton.isEnabled = false
    }

    /**
     * Seleções atuais como [ClineStore.BackupEntry]. Lê do model por índice
     * porque `JBList.getSelectedValues()` na plataforma 2026.3 retorna
     * `Array<Any>` (override não genérico), o que quebraria a inferência.
     */
    private fun selectedEntries(): List<ClineStore.BackupEntry> =
        (0 until model.size).filter { list.isSelectedIndex(it) }.map { model.getElementAt(it) }

    private fun deleteSelected() {
        val selected = selectedEntries()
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
        refresh()
        if (failures.isEmpty()) {
            notifyInfo("${selected.size} backup(s) apagado(s) de $backupDir.")
        } else {
            Messages.showErrorDialog(project, failures.joinToString("\n"), "Falha ao apagar")
        }
    }

    /** Linha da lista: nome • tamanho • data local do manifest • nº de tasks. */
    private fun formatEntry(entry: ClineStore.BackupEntry): String {
        val date = entry.createdAt?.let { raw ->
            runCatching {
                Instant.parse(raw).atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"))
            }.getOrDefault(raw)
        } ?: "sem data"
        val tasks = entry.sessionsInDb?.let { "  •  $it tasks" } ?: ""
        return "${entry.zipPath.fileName}  •  ${humanBytes(entry.bytes)}  •  $date$tasks"
    }
}