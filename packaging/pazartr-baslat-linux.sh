#!/usr/bin/env bash
# PazarTR - Linux baslatici.   Calistirma:  bash pazartr-baslat-linux.sh
# Gereken tek sey: Java 21 (masaustu surumu):  sudo apt install openjdk-21-jre
# Docker veya PostgreSQL kurulumu GEREKMEZ (PostgreSQL 16 uygulamanin icinde gelir).
cd "$(dirname "$0")" || exit 1

JAVA=java
if [ -n "$JAVA_HOME" ] && [ -x "$JAVA_HOME/bin/java" ]; then JAVA="$JAVA_HOME/bin/java"; fi

if ! command -v "$JAVA" >/dev/null 2>&1; then
  echo "Java bulunamadi. PazarTR icin Java 21 gerekir:"
  echo "  Ubuntu / Mint / Debian:  sudo apt install openjdk-21-jre"
  echo "  Fedora:                  sudo dnf install java-21-openjdk"
  exit 1
fi
JV=$("$JAVA" -version 2>&1 | awk -F'"' '/version/ {print $2; exit}')
JM=${JV%%.*}
if [ -z "$JM" ] || [ "$JM" = "1" ] || [ "$JM" -lt 21 ] 2>/dev/null; then
  echo "Java surumu: $JV  (gereken: 21 veya daha yeni)."
  echo "  sudo apt install openjdk-21-jre   ve gerekirse:  sudo update-alternatives --config java"
  exit 1
fi
if [ "$(id -u)" = "0" ]; then
  echo "Lutfen root (sudo) OLMADAN calistirin: PostgreSQL guvenlik nedeniyle root ile calismaz."
  exit 1
fi
if [ ! -f PazarTR.jar ]; then
  echo "PazarTR.jar bulunamadi. Zip'i bir klasore tamamen cikarin ve bu betigi oradan calistirin."
  exit 1
fi
echo "PazarTR aciliyor... (ilk acilista 1-2 dakika surebilir; bu terminali kapatmayin)"
exec "$JAVA" -jar PazarTR.jar "$@"
