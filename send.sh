#!/usr/bin/env bash
# Приложение-отправитель (игра «Жизнь» с замаскированной передачей).
#
#   ./send.sh            запустить
#   ./send.sh --build    пересобрать и запустить
#
# Переменные: PORT (8081), HOST (127.0.0.1), REALME_DATA (data/send), NO_BROWSER=1
set -euo pipefail
DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$DIR"
APP=sender
. ./common.sh

PORT="${PORT:-8081}"
# Страница нужна только на этом компьютере: телефон читает QR с экрана, а не по сети.
HOST="${HOST:-127.0.0.1}"
DATA="${REALME_DATA:-data/send}"

find_java
find_jar "${1:-}"
find_port

URL="http://localhost:$PORT/"
echo
echo "  ОТПРАВИТЕЛЬ (игра «Жизнь»): $URL"
echo "  Выберите папку или архив, QR вызывается в игре. Остановить: Ctrl+C"
echo
open_when_ready "$URL"
run_server
