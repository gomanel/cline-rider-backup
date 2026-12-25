package com.github.gomanel.clinebackup

import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.util.Disposer
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Sinal interno do plugin: disparado sempre que um backup conclui com
 * sucesso, independentemente de ter sido iniciado pelo menu Tools ou pelo
 * botão da tool window, para que UIs abertas (a lista da tool window) se
 * atualizem sem precisar reabrir o painel.
 */
object ClineBackupEvents {

    private val LOG = Logger.getInstance(ClineBackupEvents::class.java)
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    /** Registra [listener]; ele é removido automaticamente quando [disposable] for disposed. */
    fun addBackupFinishedListener(disposable: Disposable, listener: () -> Unit) {
        listeners.add(listener)
        Disposer.register(disposable, Disposable { listeners.remove(listener) })
    }

    /** Notifica os listeners na EDT que um novo backup foi criado. */
    fun fireBackupFinished() {
        val app = ApplicationManager.getApplication() ?: return
        LOG.info("Backup concluído — notificando ${listeners.size} listener(s) de UI.")
        if (app.isDispatchThread) listeners.forEach { it() }
        else app.invokeLater { listeners.forEach { it() } }
    }
}