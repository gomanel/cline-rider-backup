#!/usr/bin/env bash
# Restaura tasks do Cline a partir de um backup (.zip gerado por cline-backup.sh).
#
# Estratégia de "apêndice por data":
#   - Mescla as linhas do banco do backup via INSERT OR IGNORE (a PK session_id
#     impede duplicatas; as datas ORIGINAIS são preservadas, então a UI do Cline
#     mostra as tasks restauradas intercaladas cronologicamente no histórico).
#   - Copia apenas as pastas de sessão que ainda não existem (nunca sobrescreve).
#   - Só faz INSERT: nada é atualizado ou apagado no banco vivo.
#
# Uso:
#   ./cline-restore.sh ~/cline-backups/cline-20261225-143000.zip
#   CLINE_DATA=/tmp/x ./cline-restore.sh <zip>   # sobrescreve o destino (teste)
set -euo pipefail

ZIP="${1:?Uso: $0 <arquivo-de-backup.zip>}"
[[ -f "$ZIP" ]] || { echo "ERRO: arquivo não encontrado: $ZIP"; exit 1; }

CLINE_DATA="${CLINE_DATA:-$HOME/.cline/data}"
LIVE_DB="$CLINE_DATA/db/sessions.db"
[[ -f "$LIVE_DB" ]] || { echo "ERRO: $LIVE_DB não encontrado."; exit 1; }

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
unzip -q "$ZIP" -d "$WORK"

BK_DB="$(find "$WORK" -maxdepth 2 -name 'sessions.db' | head -1)"
[[ -n "$BK_DB" ]] || { echo "ERRO: backup sem sessions.db."; exit 1; }

# Aviso de versão (informativo — o merge só é seguro com schema compatível)
if [[ -f "$WORK/manifest.json" ]]; then
  echo "Manifesto do backup:"
  sed 's/^/  /' "$WORK/manifest.json"
fi

BEFORE=$(sqlite3 "$LIVE_DB" "SELECT COUNT(*) FROM sessions;")

# 1) Merge dos registros de sessão (idempotente: rodar duas vezes não duplica)
#    .timeout 5000: aguarda lock do WAL se o Cline estiver ativo (evita "database is locked")
sqlite3 "$LIVE_DB" <<SQL
.timeout 5000
ATTACH '$BK_DB' AS bk;
INSERT OR IGNORE INTO main.sessions SELECT * FROM bk.sessions;
DETACH bk;
SQL

# 2) Copia pastas de sessão ausentes (transcrições/mensagens)
RESTORED_FOLDERS=0
if [[ -d "$WORK/sessions" ]]; then
  mkdir -p "$CLINE_DATA/sessions"
  for d in "$WORK/sessions"/*/; do
    id="$(basename "$d")"
    if [[ ! -d "$CLINE_DATA/sessions/$id" ]]; then
      cp -r "$d" "$CLINE_DATA/sessions/"
      RESTORED_FOLDERS=$((RESTORED_FOLDERS + 1))
    fi
  done
fi

# 3) Copia configs de tasks/workspaces ausentes (mesma política: nunca sobrescrever)
for sub in tasks workspaces; do
  if [[ -d "$WORK/$sub" ]]; then
    mkdir -p "$CLINE_DATA/$sub"
    (cd "$WORK/$sub" && find . -mindepth 1 -maxdepth 1 -type d | while read -r id; do
      [[ -d "$CLINE_DATA/$sub/$id" ]] || cp -r "$id" "$CLINE_DATA/$sub/"
    done)
  fi
done

AFTER=$(sqlite3 "$LIVE_DB" "SELECT COUNT(*) FROM sessions;")
echo "Tasks no banco — antes: $BEFORE | depois: $AFTER | apendadas: $((AFTER - BEFORE))"
echo "Pastas de sessão restauradas: $RESTORED_FOLDERS"
echo "Pronto. Reinicie o Rider (ou reabra a janela do Cline) para a UI recarregar o histórico."