package com.github.gomanel.clinebackup

import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBScrollPane
import java.awt.BorderLayout
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.swing.DefaultListModel
import javax.swing.JPanel
import javax.swing.ListCellRenderer
import javax.swing.ListSelectionModel

/**
 * Componente de lista compartilhado de backups: lista os .zip de
 * `~/cline-backups/` (mais recente primeiro) com metadados do manifest
 * e resumo no rodapé. Usado pelo diálogo "Manage Backups…", pelo seletor
 * de restauração e pela tool window.
 */
internal class BackupListPanel : JPanel(BorderLayout(0, 8)) {

    val backupDir: Path = ClineStore.defaultBackupDir()
    private val store = ClineStore()
    private val model = DefaultListModel<ClineStore.BackupEntry>()
    val list = JBList(model)
    private val summary = JBLabel()

    init {
        list.selectionModel.selectionMode = ListSelectionModel.MULTIPLE_INTERVAL_SELECTION
        list.cellRenderer = ListCellRenderer<ClineStore.BackupEntry> { _, value, _, isSelected, _ ->
            JBLabel(value?.let { formatEntry(it) } ?: "").apply {
                background = if (isSelected) list.selectionBackground else list.background
                foreground = if (isSelected) list.selectionForeground else list.foreground
            }
        }
        add(JBScrollPane(list), BorderLayout.CENTER)
        add(summary, BorderLayout.SOUTH)
    }

    fun setSelectionMode(mode: Int) {
        list.selectionModel.selectionMode = mode
    }

    /** Recarrega o diretório e retorna as entradas atuais. */
    fun refresh(): List<ClineStore.BackupEntry> {
        val entries = runCatching { store.listBackups(backupDir) }.getOrDefault(emptyList())
        model.clear()
        entries.forEach { model.addElement(it) }
        summary.text = when {
            entries.isEmpty() -> "Nenhum backup encontrado em $backupDir"
            else -> "${entries.size} backup(s) — ${humanBytes(entries.sumOf { it.bytes })} no total"
        }
        return entries
    }

    /**
     * Seleções atuais como [ClineStore.BackupEntry]. Lê do model por índice
     * porque `JBList.getSelectedValues()` na plataforma 2026.3 retorna
     * `Array<Any>` (override não genérico), o que quebraria a inferência.
     */
    fun selectedEntries(): List<ClineStore.BackupEntry> =
        (0 until model.size).filter { list.isSelectedIndex(it) }.map { model.getElementAt(it) }

    /** Linha: nome • tamanho • data local do manifest • nº de tasks. */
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