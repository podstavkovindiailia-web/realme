# Общая часть send.sh и receive.sh, отдельно не запускается.

# Без UTF-8 Java не откроет jar в папке с кириллицей, например «Загрузки».
[ "$(locale charmap 2>/dev/null)" = UTF-8 ] || export LC_ALL=C.UTF-8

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

has_web_page() { grep -qa 'BOOT-INF/classes/static/index.html' "$1"; }

# $APP — sender или receiver. Готовый jar рядом со скриптом важнее сборки:
# так приложение можно запустить без исходников и без Maven.
find_jar() {
  if [ "${1:-}" != --build ]; then
    for JAR in "$APP.jar" "$APP/target/$APP.jar"; do
      if [ -f "$JAR" ] && has_web_page "$JAR"; then return; fi
    done
  fi
  JAR="$APP/target/$APP.jar"
  [ -f pom.xml ] || die "рядом со скриптом нет ни $APP.jar, ни исходников"
  command -v mvn >/dev/null || die "для сборки нужен Maven. Либо положите рядом со скриптом готовый $APP.jar"
  echo "Собираю приложение ($APP), первый раз это займёт несколько минут..."
  mvn -q -B -DskipTests -pl "$APP" -am package || die "сборка не удалась"
  has_web_page "$JAR" || die "в сборку не попала веб-страница, пришлите вывод: mvn -DskipTests -pl $APP -am package"
}

# Если порт занят другой программой, берёт следующий свободный: иначе в браузере откроется чужая страница.
find_port() {
  local wanted=$PORT
  while (exec 3<>"/dev/tcp/127.0.0.1/$PORT") 2>/dev/null; do
    PORT=$((PORT + 1))
    [ "$PORT" -lt $((wanted + 50)) ] || die "порты $wanted-$PORT заняты"
  done
  [ "$PORT" = "$wanted" ] || echo "Порт $wanted занят другой программой, запускаю на $PORT."
}

# Открывает страницу, когда сервер начнёт отвечать. NO_BROWSER=1 отключает.
open_when_ready() {
  local url=$1 opener
  [ -z "${NO_BROWSER:-}" ] || return 0
  opener=$(command -v xdg-open || command -v open) || return 0
  (
    for _ in $(seq 60); do
      kill -0 $$ 2>/dev/null || exit
      if curl -sf -o /dev/null "http://localhost:$PORT/"; then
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
