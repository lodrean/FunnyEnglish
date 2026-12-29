#!/usr/bin/env bash
# init-env.sh — идемпотентный префлайт среды (bd FunnyEnglish-qje, Harness M2).
# Одна команда: проверяет JDK 21, поднимает PostgreSQL и докладывает готовность
# к гейтам из memory.md §3. Повторный запуск даёт тот же результат (Модуль 6 курса
# Harness_ru: инициализация как фаза). Не меняет код и не трогает WIP.
#
# Использование: bash scripts/init-env.sh
set -uo pipefail

fail=0

ok()   { echo "OK: $*"; }
die() { # сообщение в формате WHAT/WHY/FIX (Harness_ru Модуль 9)
  echo "FAIL: $1"
  echo "WHY:  $2"
  echo "FIX:  $3"
  echo
  fail=1
}

# 1. JDK 21 (CI: Set up JDK 21; локальная версия нигде не зафиксирована)
if java -version 2>&1 | grep -q 'version "21\.'; then
  ok "JDK 21 ($(java -version 2>&1 | head -1 | sed 's/^openjdk version //'))"
else
  die "JDK 21 не найден" \
      "backend и composeApp собираются на toolchain 21 — другая мажорная версия ломает сборку" \
      "установите Temurin 21 (https://adoptium.net) и убедитесь, что 'java -version' показывает 21.x"
fi

# 2. Docker доступен
if docker info >/dev/null 2>&1; then
  ok "Docker доступен"
else
  die "Docker недоступен" \
      "PostgreSQL для :backend:test поднимается через docker compose (docker-compose.yml, сервис postgres:16-alpine)" \
      "запустите Docker Desktop и повторите"
fi

# 3. PostgreSQL: подъём + ожидание готовности (идемпотентно)
if [ "$fail" -eq 0 ]; then
  if docker compose up -d postgres >/dev/null 2>&1; then
    CID="$(docker compose ps -q postgres)"
    ready=0
    for _ in $(seq 1 30); do
      if [ -n "$CID" ] && docker exec "$CID" pg_isready -U postgres >/dev/null 2>&1; then
        ready=1; break
      fi
      sleep 1
    done
    if [ "$ready" -eq 1 ]; then
      ok "PostgreSQL готов на 5432 (контейнер $(docker compose ps --format '{{.Name}}' postgres | head -1))"
    else
      die "PostgreSQL не отвечает на pg_isready за 30 с" \
          ":backend:test требует PostgreSQL на 5432 (memory.md §3 «Backend»)" \
          "docker compose logs postgres — обычно ошибка инициализации тома; чистый старт: docker compose down && docker compose up -d postgres"
    fi
  else
    die "docker compose up postgres завершился с ошибкой" \
        "сервис postgres описан в docker-compose.yml; compose-файл мог быть изменён" \
        "запустите 'docker compose up -d postgres' вручную и прочитайте вывод ошибки"
  fi
fi

# 4. Итог + точные команды гейта (копипаста)
if [ "$fail" -eq 1 ]; then
  echo "ENV NOT READY — устраните FAIL выше и перезапустите"
  exit 1
fi

echo
echo "ENV READY. Гейты (memory.md §3):"
echo "  ./gradlew :backend:test"
echo "  ./gradlew :composeApp:desktopTest :composeApp:detekt :composeApp:compileKotlinWasmJs --no-configuration-cache"
