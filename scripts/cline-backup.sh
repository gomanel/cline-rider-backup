#!/usr/bin/env bash
# Backup das tasks/histórico do Cline (plugin JetBrains) para ~/cline-backups/.
#
# Faz cópia CONSISTENTE do SQLite (sessions.db) mesmo com o Rider aberto,
# usando `VACUUM INTO` a partir de uma conexão somente-leitura, e empacota
# junto as transcrições (sessions/), configs por task (tasks/) e workspaces.
#
# Uso:
#   ./cline-backup.sh                 # backup padrão
#   CLINE_DATA=/tmp/x ./cline-backup.sh   # sobrescreve a origem (teste)
set -euo pipefail

CLINE_DATA="${CLINE_DATA:-$HOME/.cline/data}"
BACKUP_DIR="${CLINE_BACKUP_DIR:-$HOME/cline-backups}"
TS="$(date +%Y%m%d-%H%M%S)"
STAGE="$BACKUP_DIR/.stage-$TS"
ZIP="$BACKUP_DIR/cline-$TS.zip"

[[ -f "$CLINE_DATA/db/sessions.db" ]] || { echo "ERRO: $CLINE_DATA/db/sessions.db não encontrado."; exit 1; }
mkdir -p "$BACKUP_DIR" "$STAGE/sessions-db"

# 1) Cópia consistente do banco (leitura somente + snapshot atômico via VACUUM INTO)
#    .timeout: aguarda lock do WAL se o Cline estiver ativo (evita "database is locked")
sqlite3 "file:$CLINE_DATA/db/sessions.db?mode=ro" ".timeout 5000" "VACUUM INTO '$STAGE/sessions-db/sessions.db'"

# 2) Manifesto com metadados (data, contagens, versão do plugin Cline detectada)
SESSIONS_DB_COUNT=$(sqlite3 "file:$STAGE/sessions-db/sessions.db?mode=ro" "SELECT COUNT(*) FROM sessions;")
SESSION_FOLDERS=$(find "$CLINE_DATA/sessions" -maxdepth 1 -mindepth 1 -type d 2>/dev/null | wc -l)
CLINE_VER=$(ls "$HOME"/.local/share/JetBrains/*/cline/lib/cline-*.jar 2>/dev/null \
  | sed -E 's/.*cline-([0-9.]+)\.jar/\1/' | sort -V | tail -1 || echo "desconhecida")

cat > "$STAGE/manifest.json" <<EOF
{
  "created_at": "$(date -Is)",
  "cline_plugin_version": "$CLINE_VER",
  "sessions_in_db": $SESSIONS_DB_COUNT,
  "session_folders": $SESSION_FOLDERS,
  "hostname": "$(hostname)"
}
EOF

# 3) Empacota banco + manifest + árvores de dados preservando estrutura
(cd "$STAGE" && zip -qr "$ZIP" manifest.json sessions-db)
if [[ -d "$CLINE_DATA/sessions" ]]; then
  (cd "$CLINE_DATA" && zip -qr "$ZIP" sessions)
fi
[[ -d "$CLINE_DATA/tasks" ]]     && (cd "$CLINE_DATA" && zip -qr "$ZIP" tasks)
[[ -d "$CLINE_DATA/workspaces" ]] && (cd "$CLINE_DATA" && zip -qr "$ZIP" workspaces)

rm -rf "$STAGE"

echo "Backup criado: $ZIP"
echo "  tasks no banco: $SESSIONS_DB_COUNT | pastas de sessão: $SESSION_FOLDERS | Cline: $CLINE_VER"
echo "  tamanho: $(du -h "$ZIP" | cut -f1)"