# plugin/ — Plugin JetBrains (em desenvolvimento)

Plugin para Rider/IntelliJ que expõe as funções de backup/restore do Cline
no menu `Tools → Cline`:

- **Backup Tasks Now…** — snapshot consistente do `sessions.db`
  (`VACUUM INTO`) + transcrições, em zip para `~/cline-backups/`;
- **Restore From Backup…** — merge idempotente por data original
  (`INSERT OR IGNORE` + cópia de pastas ausentes), com preview;
- **Manage Backups…** — listar/exportar/apagar backups.

A lógica de negócio será extraída de `../scripts/` para uma classe
`ClineStore` (Kotlin) única, reutilizável pelas ações e testável fora do IDE.

## Stack prevista

- Kotlin + IntelliJ Platform Gradle Plugin 2.x (alvo: Rider 2026.3)
- `org.xerial:sqlite-jdbc` para acesso ao banco
- JDK 21+ e Gradle instalados via Homebrew

O scaffold será criado quando a lógica dos scripts for validada no uso real.