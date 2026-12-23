#!/usr/bin/env bash
# Сторона отправки: сжимает папку и показывает QR.
#
#   ./send.sh            запустить
#   ./send.sh --build    пересобрать и запустить
#
# Переменные: PORT (8081), HOST (127.0.0.1), REALME_DATA (data/send), NO_BROWSER=1
set -euo pipefail
DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
. "$DIR/common.sh"

PORT="${PORT:-8081}"
# Страница нужна только на этом компьютере: телефон читает QR с экрана, а не по сети.
HOST="${HOST:-127.0.0.1}"
DATA="${REALME_DATA:-$DIR/data/send}"

find_java
find_jar "${1:-}"

URL="http://localhost:$PORT/#send"
echo
echo "  ОТПРАВКА: $URL"
echo "  Выберите папку, нажмите «Начать показ» и наведите телефон на экран."
echo "  Остановить сервер: Ctrl+C"
echo
open_when_ready "$URL"
run_server
