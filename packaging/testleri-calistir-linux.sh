#!/usr/bin/env bash
# PazarTR - otomatik testler (JUnit).   Calistirma:  bash testleri-calistir-linux.sh
# Maven GEREKMEZ, yalnizca Java 21. Testler kendi gecici PostgreSQL sunucularini acar.
cd "$(dirname "$0")" || exit 1
JAVA=java
if [ -n "$JAVA_HOME" ] && [ -x "$JAVA_HOME/bin/java" ]; then JAVA="$JAVA_HOME/bin/java"; fi
"$JAVA" -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -jar lib/junit-console.jar execute --disable-banner \
  --details=tree --class-path "PazarTR.jar:lib/pazartr-tests.jar" --select-package tr.pazartr
status=$?
echo
if [ $status -eq 0 ]; then echo " SONUC: tum testler basarili."; else echo " SONUC: bazi testler basarisiz - ciktiya bakin."; fi
exit $status
