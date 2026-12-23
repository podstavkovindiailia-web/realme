# Общая часть send.sh и receive.sh, отдельно не запускается.

die() { echo "Ошибка: $*" >&2; exit 1; }

case "${1:-}" in
  "" | --build) ;;
  *) die "неизвестный параметр $1. Доступен только --build: пересобрать приложение перед запуском" ;;
esac

find_java() {
  JAVA="${JAVA_HOME:+$JAVA_HOME/bin/}java"
  command -v "$JAVA" >/dev/null || die "не найдена Java. Установите Java 21 или новее"
  local version
  version=$("$JAVA" -version 2>&1 | sed -n 's/.*version "\([0-9]*\).*/\1/p' | head -n 1)
  [ "${version:-0}" -ge 21 ] || die "нужна Java 21 или новее, найдена ${version:-неизвестная}"
}

# Готовый realme.jar рядом со скриптом важнее сборки: так сторону можно запустить без исходников.
find_jar() {
  JAR="$DIR/realme.jar"
  if [ -f "$JAR" ] && [ "${1:-}" != --build ]; then return; fi
  JAR="$DIR/server/target/realme.jar"
  if [ -f "$JAR" ] && [ "${1:-}" != --build ]; then return; fi
  [ -f "$DIR/pom.xml" ] || die "рядом со скриптом нет ни realme.jar, ни исходников"
  command -v mvn >/dev/null || die "для сборки нужен Maven. Либо положите готовый realme.jar рядом со скриптом"
  echo "Собираю приложение, первый раз это займёт несколько минут..."
  (cd "$DIR" && mvn -q -B -DskipTests package) || die "сборка не удалась"
}

# Открывает страницу, когда сервер начнёт отвечать. NO_BROWSER=1 отключает.
open_when_ready() {
  local url=$1 opener
  [ -z "${NO_BROWSER:-}" ] || return 0
  opener=$(command -v xdg-open || command -v open) || return 0
  (
    for _ in $(seq 60); do
      kill -0 $$ 2>/dev/null || exit
      if curl -sf -o /dev/null "http://localhost:$PORT/api/incoming"; then
        "$opener" "$url" >/dev/null 2>&1
        exit
      fi
      sleep 1
    done
  ) &
}

lan_addresses() {
  if [ "$(uname)" = Darwin ]; then
    ifconfig | awk '$1 == "inet" && $2 != "127.0.0.1" { print $2 }'
  else
    hostname -I 2>/dev/null | tr ' ' '\n' | grep -E '^[0-9]+(\.[0-9]+){3}$' || true
  fi
}

run_server() {
  exec "$JAVA" -jar "$JAR" --server.address="$HOST" --server.port="$PORT" --realme.data-dir="$DATA"
}
