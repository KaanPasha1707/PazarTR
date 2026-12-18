@echo off
rem PazarTR - otomatik testler (JUnit). Maven GEREKMEZ, yalnizca Java 21.
rem Testler kendi gecici PostgreSQL sunucularini acar; demo verisine dokunmaz. Sure: 1-2 dakika.
setlocal
cd /d "%~dp0"
chcp 65001 >nul
set "JAVA=java"
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "JAVA=%JAVA_HOME%\bin\java.exe"
"%JAVA%" -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -jar lib\junit-console.jar execute --disable-banner --details=tree --class-path "PazarTR.jar;lib\pazartr-tests.jar" --select-package tr.pazartr
echo.
if errorlevel 1 (echo  SONUC: bazi testler basarisiz - yukaridaki ciktiya bakin.) else (echo  SONUC: tum testler basarili.)
pause
