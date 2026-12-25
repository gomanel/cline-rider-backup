# cline-rider-backup

Backup e restauração do histórico de tasks do **Cline** (plugin JetBrains
para Rider/IntelliJ) no Linux.

O Cline guarda todo o histórico em `~/.cline/data/`:

| Caminho | Conteúdo |
|---|---|
| `db/sessions.db` | SQLite — índice das tasks que a UI lista (ordenado por data) |
| `sessions/<id>/` | Transcrições: `<id>.json`, `<id>.messages.json`, compaction |
| `tasks/`, `workspaces/` | Configurações por task e estado de workspace |

Este projeto oferece duas formas de backup:

1. **Scripts standalone** (`scripts/`) — prontos para uso, sem dependências
   além de `sqlite3`, `zip`/`unzip` e `bash`;
2. **Plugin JetBrains** (`plugin/`, em desenvolvimento) — ações no menu
   `Tools` do Rider para backup/restore com UI.

## Scripts

### Backup

```bash
./scripts/cline-backup.sh
```

- Faz cópia **consistente** do SQLite com `VACUUM INTO` a partir de uma
  conexão somente-leitura — funciona com o Rider **aberto**;
- Gera `~/cline-backups/cline-<timestamp>.zip` com banco, manifest
  (data, contagens, versão do plugin detectada) e as árvores `sessions/`,
  `tasks/`, `workspaces/`.

### Restore (apêndice por data)

```bash
./scripts/cline-restore.sh ~/cline-backups/cline-<timestamp>.zip
```

- Mescla as linhas do backup no banco vivo via `INSERT OR IGNORE` — a PK
  `session_id` impede duplicatas e as **datas originais são preservadas**,
  então a UI mostra as tasks restauradas intercaladas cronologicamente;
- Copia apenas pastas de sessão que ainda não existem (nunca sobrescreve);
- **Idempotente**: rodar duas vezes não duplica nada;
- Só faz `INSERT`: nada é atualizado ou apagado no banco vivo;
- Após restaurar, reinicie o Rider (ou reabra a janela do Cline).

### Variáveis de ambiente (teste/destinos alternativos)

```bash
CLINE_DATA=/caminho/alternativo ./scripts/cline-restore.sh <zip>
CLINE_BACKUP_DIR=/outro/destino ./scripts/cline-backup.sh
```

## Segurança

- O banco vivo nunca é movido, atualizado ou apagado pelos scripts;
- Restore exige apenas inserts — falhas no meio do caminho não corrompem
  o histórico existente;
- Backups são arquivos zip comuns: para restaurar "do zero", basta
  reexecutar o restore ou copiar `~/.cline/data` de volta.

## Requisitos

- Linux (testado em Bazzite)
- `bash`, `sqlite3` (>= 3.35, para `VACUUM INTO`), `zip`, `unzip`
- Plugin Cline 2.0.x (schema do banco `sessions.db` verificado na 2.0.11)

## Roadmap

- [x] Scripts standalone de backup/restore (validados)
- [x] Plugin JetBrains (Kotlin, IntelliJ Platform Gradle Plugin 2.x):
      ações `Tools → Cline Backup → Backup Tasks Now… / Restore From Backup…`
      (detalhes e build em [`plugin/README.md`](plugin/README.md))
- [ ] Plugin: ação `Manage Backups…` (listar/apagar backups)
- [ ] Exportação legível (JSON/markdown) do histórico

## Licença

MIT — ver [LICENSE](LICENSE).