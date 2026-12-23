#!/usr/bin/env bash
# Приложение-приёмник: принимает чанки с телефона и склеивает архив.
#
#   ./receive.sh            запустить
#   ./receive.sh --build    пересобрать и запустить
#
# Переменные: PORT (8080), HOST (0.0.0.0), REALME_DATA (data/receive), NO_BROWSER=1
set -euo pipefail
DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$DIR"
APP=receiver
. ./common.sh

PORT="${PORT:-8080}"
# Телефон приходит по сети, поэтому сервер слушает все адреса.
HOST="${HOST:-0.0.0.0}"
DATA="${REALME_DATA:-data/receive}"

find_java
find_jar "${1:-}"
find_port

URL="http://localhost:$PORT/"
echo
echo "  ПРИЁМНИК: $URL"
echo "  Адрес сервера для приложения на телефоне (та же сеть):"
ADDRESSES=$(lan_addresses)
if [ -n "$ADDRESSES" ]; then
  echo "$ADDRESSES" | while read -r ip; do echo "      $ip:$PORT"; done
else
  echo "      <IP этого компьютера>:$PORT"
fi
echo "  Остановить: Ctrl+C"
echo
open_when_ready "$URL"
run_server
