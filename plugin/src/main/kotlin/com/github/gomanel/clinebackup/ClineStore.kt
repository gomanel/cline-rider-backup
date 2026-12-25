package com.github.gomanel.clinebackup

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.sql.DriverManager
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Lógica central de backup e restauração do histórico de tasks do Cline
 * (plugin JetBrains).
 *
 * Os dados vivem em `~/.cline/data`:
 *  - `db/sessions.db`   índice SQLite das tasks (o que a UI lista);
 *  - `sessions/<id>/`   transcrições (`<id>.json`, `<id>.messages.json`, compaction);
 *  - `tasks/`, `workspaces/`  configurações por task e estado de workspace.
 *
 * Princípios de design (mesmos dos scripts standalone em `../scripts/`):
 *  - backup usa `VACUUM INTO` (snapshot consistente; o IDE pode ficar aberto);
 *  - restauração só faz INSERT (`INSERT OR IGNORE` pela PK `session_id`),
 *    preservando as datas originais — a UI intercala as tasks restauradas
 *    cronologicamente no histórico atual;
 *  - nada é atualizado ou apagado no banco/dados vivos.
 */
class ClineStore(private val dataDir: Path = defaultDataDir()) {

    private val dbPath: Path get() = dataDir.resolve("db").resolve("sessions.db")
    private val sessionsDir: Path get() = dataDir.resolve("sessions")
    private val tasksDir: Path get() = dataDir.resolve("tasks")
    private val workspacesDir: Path get() = dataDir.resolve("workspaces")

    data class BackupInfo(
        val zipPath: Path,
        val sessionsInDb: Int,
        val sessionFolders: Int,
        val bytes: Long,
    )

    data class RestoreReport(
        val addedSessions: Int,
        val foldersCopied: Int,
        val before: Int,
        val after: Int,
    )

    /** Metadados de um backup (.zip) encontrado na pasta de backups. */
    data class BackupEntry(
        val zipPath: Path,
        val bytes: Long,
        /** `created_at` do `manifest.json` (ISO-8601); `null` se ilegível. */
        val createdAt: String?,
        /** `sessions_in_db` do manifest; `null` se ilegível. */
        val sessionsInDb: Int?,
    )

    companion object {
        /** Diretório de dados do Cline (override via env `CLINE_DATA` em testes). */
        fun defaultDataDir(): Path = Paths.get(
            System.getenv("CLINE_DATA")
                ?: Paths.get(System.getProperty("user.home"), ".cline", "data").toString()
        )

        /** Pasta de destino dos backups (override via env `CLINE_BACKUP_DIR`). */
        fun defaultBackupDir(): Path = Paths.get(
            System.getenv("CLINE_BACKUP_DIR")
                ?: Paths.get(System.getProperty("user.home"), "cline-backups").toString()
        )

        // Leitura tolerante do manifest.json (sem biblioteca de JSON: o formato
        // é nosso e sempre plano, então regex basta).
        private val MANIFEST_CREATED_AT = Regex("\"created_at\"\\s*:\\s*\"([^\"]+)\"")
        private val MANIFEST_SESSIONS = Regex("\"sessions_in_db\"\\s*:\\s*(\\d+)")
    }

    /**
     * Gera um backup consistente em [targetZip]: snapshot do banco via
     * `VACUUM INTO` + manifest + árvores `sessions/`, `tasks/`, `workspaces/`.
     */
    fun backupTo(targetZip: Path): BackupInfo {
        require(Files.isRegularFile(dbPath)) { "Banco do Cline não encontrado: $dbPath" }
        Files.createDirectories(targetZip.parent)

        val staging = Files.createTempDirectory("cline-backup")
        try {
            // 1) Cópia consistente do SQLite. VACUUM INTO cria um snapshot
            //    atômico mesmo se o Cline estiver escrevendo (WAL).
            val stagedDbDir = staging.resolve("sessions-db")
            Files.createDirectories(stagedDbDir)
            val stagedDb = stagedDbDir.resolve("sessions.db")
            connect(dbPath).use { conn ->
                conn.createStatement().use { st ->
                    st.execute("VACUUM INTO '${stagedDb.toString().replace("'", "''")}'")
                }
            }

            val sessionsInDb = countSessions(stagedDb)
            val sessionFolders = countSubdirectories(sessionsDir)

            // 2) Manifesto com metadados (mesmo formato dos scripts standalone).
            val manifest = buildString {
                append("{\n")
                append("  \"created_at\": \"").append(Instant.now()).append("\",\n")
                append("  \"sessions_in_db\": ").append(sessionsInDb).append(",\n")
                append("  \"session_folders\": ").append(sessionFolders).append(",\n")
                append("  \"hostname\": \"").append(System.getenv("HOSTNAME") ?: "desconhecido").append("\"\n")
                append("}")
            }

            // 3) Zip: manifest + banco staged + árvores de dados.
            ZipOutputStream(Files.newOutputStream(targetZip)).use { zip ->
                zip.writeEntry("manifest.json", manifest.toByteArray())
                zip.writeTree(staging, "")
                if (Files.isDirectory(sessionsDir)) zip.writeTree(sessionsDir, "sessions")
                if (Files.isDirectory(tasksDir)) zip.writeTree(tasksDir, "tasks")
                if (Files.isDirectory(workspacesDir)) zip.writeTree(workspacesDir, "workspaces")
            }

            return BackupInfo(targetZip, sessionsInDb, sessionFolders, Files.size(targetZip))
        } finally {
            staging.toFile().deleteRecursively()
        }
    }

    /**
     * Restaura tasks de um backup (.zip), apêndando ao histórico atual pela
     * data original. Idempotente: rodar duas vezes não duplica nada.
     */
    fun restoreFrom(zipPath: Path): RestoreReport {
        require(Files.isRegularFile(zipPath)) { "Backup não encontrado: $zipPath" }
        require(Files.isRegularFile(dbPath)) { "Banco do Cline não encontrado: $dbPath" }

        val staging = Files.createTempDirectory("cline-restore")
        try {
            ZipFile(zipPath.toFile()).use { it.extractTo(staging) }

            val backupDb = Files.walk(staging).use { walk ->
                walk.filter { Files.isRegularFile(it) && it.fileName.toString() == "sessions.db" }
                    .findFirst().orElse(null)
            } ?: error("O backup não contém sessions.db.")

            val before = countSessions(dbPath)

            // 1) Merge dos registros de sessão: INSERT OR IGNORE pela PK evita
            //    duplicatas e preserva started_at/updated_at originais.
            connect(dbPath).use { conn ->
                conn.createStatement().use { st ->
                    st.execute("ATTACH '${backupDb.toString().replace("'", "''")}' AS bk")
                    st.execute("INSERT OR IGNORE INTO main.sessions SELECT * FROM bk.sessions")
                    st.execute("DETACH bk")
                }
            }
            val after = countSessions(dbPath)

            // 2) Copia apenas pastas de sessão ausentes (nunca sobrescreve).
            var foldersCopied = 0
            val extractedSessions = staging.resolve("sessions")
            if (Files.isDirectory(extractedSessions)) {
                Files.createDirectories(sessionsDir)
                Files.list(extractedSessions).use { list ->
                    for (dir in list.filter { Files.isDirectory(it) }) {
                        val target = sessionsDir.resolve(dir.fileName.toString())
                        if (!Files.exists(target)) {
                            dir.toFile().copyRecursively(target.toFile())
                            foldersCopied++
                        }
                    }
                }
            }

            // 3) Mesma política (nunca sobrescrever) para tasks/ e workspaces/.
            copyMissingSubdirectories(staging.resolve("tasks"), tasksDir)
            copyMissingSubdirectories(staging.resolve("workspaces"), workspacesDir)

            return RestoreReport(after - before, foldersCopied, before, after)
        } finally {
            staging.toFile().deleteRecursively()
        }
    }

    /**
     * Lista os backups (.zip) de [backupDir], do mais recente para o mais
     * antigo (ordem do nome `cline-<timestamp>.zip`). Arquivos que não são
     * .zip são ignorados; zips corrompidos ainda aparecem na lista, apenas
     * sem os metadados do manifest.
     */
    fun listBackups(backupDir: Path = defaultBackupDir()): List<BackupEntry> =
        if (!Files.isDirectory(backupDir)) emptyList()
        else Files.list(backupDir).use { list ->
            list.filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".zip") }
                .map { it.toBackupEntry() }
                .toList()
                .sortedWith(compareByDescending<BackupEntry> { it.zipPath.fileName.toString() })
        }

    /**
     * Apaga um backup (.zip) da pasta de backups. Retorna `true` se o
     * arquivo foi removido (`false` se já não existia). Não toca nos dados
     * do Cline — só remove o zip.
     */
    fun deleteBackup(zipPath: Path): Boolean {
        require(zipPath.fileName.toString().endsWith(".zip")) {
            "Apenas backups .zip podem ser apagados: $zipPath"
        }
        return Files.deleteIfExists(zipPath)
    }

    // ---------- helpers ----------

    /**
     * Abre uma conexão com o banco SQLite do Cline.
     *
     * O registro explícito do driver é obrigatório dentro do IDE: o
     * `DriverManager` só descobre drivers via ServiceLoader no classloader
     * da plataforma, enquanto o jar do sqlite-jdbc é carregado pelo
     * classloader do plugin. Sem o `Class.forName`, a conexão falha com
     * "No suitable driver found for jdbc:sqlite:...".
     */
    private fun connect(db: Path): java.sql.Connection {
        Class.forName("org.sqlite.JDBC")
        return DriverManager.getConnection("jdbc:sqlite:$db")
    }

    private fun countSessions(db: Path): Int =
        connect(db).use { conn ->
            conn.createStatement().use { st ->
                st.executeQuery("SELECT COUNT(*) FROM sessions").use { rs ->
                    if (rs.next()) rs.getInt(1) else 0
                }
            }
        }

    private fun countSubdirectories(dir: Path): Int =
        if (Files.isDirectory(dir)) {
            Files.list(dir).use { list -> list.filter { Files.isDirectory(it) }.count().toInt() }
        } else {
            0
        }

    /** Lê tamanho + metadados do manifest de um zip de backup (tolerante a falhas). */
    private fun Path.toBackupEntry(): BackupEntry {
        val bytes = Files.size(this)
        var createdAt: String? = null
        var sessionsInDb: Int? = null
        try {
            ZipFile(this.toFile()).use { zf ->
                zf.getEntry("manifest.json")?.let { entry ->
                    val text = zf.getInputStream(entry).use { it.readBytes().toString(Charsets.UTF_8) }
                    createdAt = MANIFEST_CREATED_AT.find(text)?.groupValues?.get(1)
                    sessionsInDb = MANIFEST_SESSIONS.find(text)?.groupValues?.get(1)?.toInt()
                }
            }
        } catch (_: Exception) {
            // Zip corrompido/ilegível: ainda listamos com o que dá para saber.
        }
        return BackupEntry(this, bytes, createdAt, sessionsInDb)
    }

    /** Copia subdiretórios de [source] para [targetParent] que ainda não existem. */
    private fun copyMissingSubdirectories(source: Path, targetParent: Path) {
        if (!Files.isDirectory(source)) return
        Files.createDirectories(targetParent)
        Files.list(source).use { list ->
            for (dir in list.filter { Files.isDirectory(it) }) {
                val target = targetParent.resolve(dir.fileName.toString())
                if (!Files.exists(target)) dir.toFile().copyRecursively(target.toFile())
            }
        }
    }

    private fun ZipOutputStream.writeEntry(name: String, bytes: ByteArray) {
        putNextEntry(ZipEntry(name))
        write(bytes)
        closeEntry()
    }

    /** Adiciona ao zip todos os arquivos de [root], prefixando com [prefix]. */
    private fun ZipOutputStream.writeTree(root: Path, prefix: String) {
        Files.walk(root).use { walk ->
            for (path in walk.filter { Files.isRegularFile(it) }) {
                val relative = root.relativize(path).toString()
                val name = if (prefix.isEmpty()) relative else "$prefix/$relative"
                putNextEntry(ZipEntry(name))
                Files.newInputStream(path).use { input -> input.copyTo(this) }
                closeEntry()
            }
        }
    }

    /** Extrai o zip com proteção contra zip-slip (entradas fora do destino). */
    private fun ZipFile.extractTo(targetDir: Path) {
        val normalizedTarget = targetDir.toRealPath()
        for (entry in entries()) {
            val out = targetDir.resolve(entry.name).normalize()
            require(out.startsWith(normalizedTarget)) { "Entrada insegura no zip: ${entry.name}" }
            if (entry.isDirectory) {
                Files.createDirectories(out)
            } else {
                Files.createDirectories(out.parent)
                getInputStream(entry).use { input ->
                    Files.copy(input, out, StandardCopyOption.REPLACE_EXISTING)
                }
            }
        }
    }
}