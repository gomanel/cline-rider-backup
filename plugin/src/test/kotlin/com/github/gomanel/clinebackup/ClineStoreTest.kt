package com.github.gomanel.clinebackup

import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.util.zip.ZipFile
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Testes unitários do [ClineStore]: cobre o ciclo completo
 * backup → wipe → restore → idempotência, usando um diretório temporário
 * que imita a estrutura de `~/.cline/data`. Nenhuma API do IntelliJ é
 * tocada aqui — é lógica pura JVM + SQLite.
 */
class ClineStoreTest {

    private lateinit var dataDir: Path
    private lateinit var backupDir: Path

    @BeforeTest
    fun setup() {
        dataDir = Files.createTempDirectory("cline-test-data")
        backupDir = Files.createTempDirectory("cline-test-backup")

        // Banco fake com o formato essencial do real (PK session_id + datas).
        val dbDir = dataDir.resolve("db")
        Files.createDirectories(dbDir)
        val db = dbDir.resolve("sessions.db")
        DriverManager.getConnection("jdbc:sqlite:$db").use { conn ->
            conn.createStatement().use { st ->
                st.execute(
                    """
                    CREATE TABLE sessions (
                        session_id TEXT PRIMARY KEY,
                        started_at TEXT NOT NULL,
                        updated_at TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                st.execute("INSERT INTO sessions VALUES ('aaa', '2026-01-01T10:00:00Z', '2026-01-01T10:05:00Z')")
                st.execute("INSERT INTO sessions VALUES ('bbb', '2026-02-02T11:00:00Z', '2026-02-02T11:05:00Z')")
            }
        }

        // Pastas de sessão com transcrições.
        val sessA = dataDir.resolve("sessions").resolve("aaa")
        Files.createDirectories(sessA)
        Files.writeString(sessA.resolve("aaa.json"), """{"task":"A"}""")
        val sessB = dataDir.resolve("sessions").resolve("bbb")
        Files.createDirectories(sessB)
        Files.writeString(sessB.resolve("bbb.json"), """{"task":"B"}""")
    }

    @AfterTest
    fun teardown() {
        dataDir.toFile().deleteRecursively()
        backupDir.toFile().deleteRecursively()
    }

    @Test
    fun backupGeraZipComBancoManifestoETranscricoes() {
        val zip = backupDir.resolve("cline-test.zip")
        val info = ClineStore(dataDir).backupTo(zip)

        assertTrue(Files.isRegularFile(zip))
        assertEquals(2, info.sessionsInDb)
        assertEquals(2, info.sessionFolders)
        assertTrue(info.bytes > 0)

        ZipFile(zip.toFile()).use { zf ->
            val entries = zf.entries().toList().map { it.name }
            assertTrue("manifest.json" in entries)
            assertTrue("sessions-db/sessions.db" in entries)
            assertTrue("sessions/aaa/aaa.json" in entries)
            assertTrue("sessions/bbb/bbb.json" in entries)
        }
    }

    @Test
    fun restoreAposWipeReinsereSessoesPreservandoDatasOriginais() {
        val zip = backupDir.resolve("cline-test.zip")
        ClineStore(dataDir).backupTo(zip)

        // Wipe: apaga todas as linhas e as pastas de sessão.
        val db = dataDir.resolve("db").resolve("sessions.db")
        DriverManager.getConnection("jdbc:sqlite:$db").use { conn ->
            conn.createStatement().use { it.execute("DELETE FROM sessions") }
        }
        dataDir.resolve("sessions").toFile().deleteRecursively()

        val report = ClineStore(dataDir).restoreFrom(zip)

        assertEquals(0, report.before)
        assertEquals(2, report.after)
        assertEquals(2, report.addedSessions)
        assertEquals(2, report.foldersCopied)

        // Datas originais preservadas (a UI intercala cronologicamente).
        DriverManager.getConnection("jdbc:sqlite:$db").use { conn ->
            conn.createStatement().use { st ->
                val rs = st.executeQuery("SELECT started_at FROM sessions WHERE session_id = 'aaa'")
                assertTrue(rs.next())
                assertEquals("2026-01-01T10:00:00Z", rs.getString(1))
            }
        }
        assertTrue(Files.isRegularFile(dataDir.resolve("sessions").resolve("aaa").resolve("aaa.json")))
        assertTrue(Files.isRegularFile(dataDir.resolve("sessions").resolve("bbb").resolve("bbb.json")))
    }

    @Test
    fun restoreEIdempotente() {
        val zip = backupDir.resolve("cline-test.zip")
        ClineStore(dataDir).backupTo(zip)

        // Tudo já existe no banco: nada deve ser adicionado.
        val first = ClineStore(dataDir).restoreFrom(zip)
        assertEquals(0, first.addedSessions)
        assertEquals(0, first.foldersCopied)

        val second = ClineStore(dataDir).restoreFrom(zip)
        assertEquals(0, second.addedSessions)
        assertEquals(0, second.foldersCopied)
        assertEquals(2, second.after)
    }

    @Test
    fun listBackupsOrdenaDoMaisRecenteEExtraiMetadadosDoManifest() {
        val store = ClineStore(dataDir)
        val antigo = backupDir.resolve("cline-20260101-000000.zip")
        val recente = backupDir.resolve("cline-20260202-000000.zip")
        store.backupTo(antigo)
        store.backupTo(recente)
        Files.writeString(backupDir.resolve("notas.txt"), "não é um backup")

        val list = store.listBackups(backupDir)

        // Só os zips, mais recente primeiro (ordem do nome).
        assertEquals(listOf(recente, antigo), list.map { it.zipPath })
        assertEquals(2, list[0].sessionsInDb)
        assertTrue(list[0].createdAt != null)
        assertTrue(list[0].bytes > 0)

        // Pasta inexistente: lista vazia, sem exceção.
        assertTrue(store.listBackups(backupDir.resolve("nao-existe")).isEmpty())
    }

    @Test
    fun deleteBackupRemoveApenasOsZips() {
        val store = ClineStore(dataDir)
        val zip = backupDir.resolve("cline-20260101-000000.zip")
        store.backupTo(zip)

        assertTrue(store.deleteBackup(zip))
        assertFalse(Files.exists(zip))
        // Já removido: no-op idempotente, sem exceção.
        assertFalse(store.deleteBackup(zip))
    }
}