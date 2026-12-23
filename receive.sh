#!/usr/bin/env bash
# Сторона приёма: получает чанки с телефона и склеивает архив.
#
#   ./receive.sh            запустить
#   ./receive.sh --build    пересобрать и запустить
#
# Переменные: PORT (8080), HOST (0.0.0.0), REALME_DATA (data/receive), NO_BROWSER=1
set -euo pipefail
DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$DIR"
. ./common.sh

PORT="${PORT:-8080}"
# Телефон приходит по сети, поэтому сервер слушает все адреса.
HOST="${HOST:-0.0.0.0}"
DATA="${REALME_DATA:-data/receive}"

find_java
find_jar "${1:-}"
find_port

URL="http://localhost:$PORT/#receive"
echo
echo "  ПРИЁМ: $URL"
echo "  Адрес сервера для приложения на телефоне (телефон должен быть в той же сети):"
ADDRESSES=$(lan_addresses)
if [ -n "$ADDRESSES" ]; then
  echo "$ADDRESSES" | while read -r ip; do echo "      $ip:$PORT"; done
else
  echo "      <IP этого компьютера>:$PORT"
fi
echo "  Остановить сервер: Ctrl+C"
echo
open_when_ready "$URL"
run_server
