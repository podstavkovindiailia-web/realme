#!/usr/bin/env bash
# Сторона отправки: сжимает папку и показывает QR.
#
#   ./send.sh            запустить
#   ./send.sh --build    пересобрать и запустить
#
# Переменные: PORT (8081), HOST (127.0.0.1), REALME_DATA (data/send), NO_BROWSER=1
set -euo pipefail
DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$DIR"
. ./common.sh

PORT="${PORT:-8081}"
# Страница нужна только на этом компьютере: телефон читает QR с экрана, а не по сети.
HOST="${HOST:-127.0.0.1}"
DATA="${REALME_DATA:-data/send}"

find_java
find_jar "${1:-}"
find_port

URL="http://localhost:$PORT/#send"
echo
echo "  ОТПРАВКА: $URL"
echo "  Выберите папку или архив: показ QR начнётся сам."
echo "  Остановить сервер: Ctrl+C"
echo
open_when_ready "$URL"
run_server
