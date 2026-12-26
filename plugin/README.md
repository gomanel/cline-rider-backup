# plugin/ — Plugin JetBrains "Cline Backup"

Plugin para Rider/IntelliJ que expõe o backup/restore do histórico de tasks
do Cline no menu `Tools → Cline Backup`, espelhando a lógica dos scripts
standalone em `../scripts/`.

## Ações

- **Backup Tasks Now…** — snapshot consistente de
  `~/.cline/data/db/sessions.db` (`VACUUM INTO` a partir de conexão
  somente-leitura, funciona com o Rider aberto) + `manifest.json` + zip das
  árvores `sessions/`, `tasks/`, `workspaces/` para
  `~/cline-backups/cline-<timestamp>.zip`;
- **Restore From Backup…** — seletor de arquivo + confirmação; merge
  idempotente por data original (`INSERT OR IGNORE` preservando a PK
  `session_id` + cópia de pastas ausentes, nunca sobrescreve). Reinicie o
  Rider depois.

Ambas rodam como background tasks (`Task.Modal`) com notificações de
progresso/erro; falhas também vão para o log do IDE.

## Build

Requer JDK 21+ (o toolchain é resolvido automaticamente pelo foojay
resolver; o wrapper do Gradle já está no repositório).

```bash
cd plugin
./gradlew buildPlugin        # zip em build/distributions/
./gradlew test               # testes unitários (ClineStore, JUnit 5)
./gradlew runIde             # IDE sandbox com o plugin instalado
```

Instalação: Rider → `Settings → Plugins → ⚙ → Install Plugin from Disk…`
e escolha `build/distributions/cline-rider-backup-plugin-0.2.1.zip`.

## Stack

- Kotlin 2.5 + IntelliJ Platform Gradle Plugin 2.20.1 (alvo: 2026.3);
- `org.xerial:sqlite-jdbc` (mesma engine que o Cline usa);
- alvo de compilação `intellijIdea("2026.3")` — desde 2025.3 a JetBrains
  não publica mais o IC separadamente; o plugin só usa APIs de plataforma,
  portanto funciona no Rider e em qualquer IDE baseada em IntelliJ.

## Estrutura

- `src/main/kotlin/…/ClineStore.kt` — lógica pura de backup/restore
  (testável fora do IDE; respeita `CLINE_DATA` / `CLINE_BACKUP_DIR`);
- `ClineBackupAction.kt` / `ClineRestoreAction.kt` — ações da IDE;
- `Notifications.kt` — helpers de notificação e formatação de bytes;
- `src/test/kotlin/…/ClineStoreTest.kt` — testes com fixtures temporárias
  (backup → wipe → restore → idempotência).

## Roadmap

- [ ] `Manage Backups…` — listar/apagar zips em `~/cline-backups`.