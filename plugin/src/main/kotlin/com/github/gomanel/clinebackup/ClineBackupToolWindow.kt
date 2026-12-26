package com.github.gomanel.clinebackup

import com.intellij.ide.plugins.PluginManagerCore
import com.intellij.openapi.extensions.PluginId
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.components.JBLabel
import com.intellij.ui.content.ContentFactory
import com.intellij.util.ui.UIUtil
import java.awt.BorderLayout
import java.awt.Component
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import javax.swing.JButton
import javax.swing.JPanel
import javax.swing.SwingConstants
import javax.swing.border.EmptyBorder

/** Plugin ID (espelha o `<id>` do `plugin.xml`); usado para consultar a versão em runtime. */
private const val PLUGIN_ID = "com.github.gomanel.cline.rider.backup"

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
    private val toolbar = JPanel(FlowLayout(FlowLayout.LEFT, 6, 4)).apply {
        add(JButton("Backup agora…").apply { addActionListener { ClineBackupAction().backupNow(project) } })
        add(JButton("Restaurar…").apply { addActionListener { ClineRestoreAction().restoreNow(project) } })
        add(JButton("Atualizar").apply { addActionListener { panel.refresh() } })
        add(deleteButton.apply { addActionListener { deleteSelected() } })
    }

    /** Versão no rodapé: alinhada à direita, cinza discreto — confirma visualmente o build instalado. */
    private val versionLabel = JBLabel("Cline Backup ${pluginVersion()}").apply {
        horizontalAlignment = SwingConstants.RIGHT
        foreground = UIUtil.getContextHelpForeground()
        border = EmptyBorder(0, 8, 4, 8)
    }

    init {
        add(toolbar, BorderLayout.NORTH)

        panel.list.selectionModel.addListSelectionListener {
            deleteButton.isEnabled = panel.selectedEntries().isNotEmpty()
        }
        add(panel, BorderLayout.CENTER)

        // Versão no rodapé (SOUTH): a mesma versão exibida em Settings → Plugins.
        add(versionLabel, BorderLayout.SOUTH)

        // Atualiza ao mostrar o painel (abertura/retorno da tool window).
        addHierarchyListener { if (isShowing) panel.refresh() }
        panel.refresh()

        // Recarrega a lista quando um backup conclui (botão da tool window ou menu Tools).
        ClineBackupEvents.addBackupFinishedListener(project) { panel.refresh() }

        // Em tool window estreita o FlowLayout quebra os botões em várias linhas;
        // sem isso o BorderLayout aloca só uma linha e os extras ficam recortados.
        addComponentListener(object : ComponentAdapter() {
            override fun componentResized(e: ComponentEvent) = updateToolbarHeight()
        })
    }

    /** Altura preferida do toolbar conforme a largura atual (espelha a quebra do FlowLayout). */
    private fun updateToolbarHeight() {
        if (width <= 0) return
        val ins = toolbar.insets
        val maxwidth = width - ins.left - ins.right
        var x = ins.left
        var rowh = 0
        var rows = 1
        for (c in toolbar.components) {
            if (!c.isVisible) continue
            val d = c.preferredSize
            if (d.height > rowh) rowh = d.height
            if (x > ins.left && x + d.width + 6 > maxwidth) {
                x = ins.left
                rows++
                rowh = d.height
            }
            x += d.width + 6
        }
        val height = ins.top + ins.bottom + rows * rowh + (rows - 1) * 4
        if (toolbar.preferredSize.height != height) {
            toolbar.preferredSize = Dimension(toolbar.preferredSize.width, height)
            revalidate()
        }
    }

    /** Versão deste plugin conforme o descriptor carregado pelo IDE (a mesma que o Settings → Plugins mostra). */
    private fun pluginVersion(): String =
        PluginManagerCore.getPlugin(PluginId.getId(PLUGIN_ID))?.version ?: "desconhecida"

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