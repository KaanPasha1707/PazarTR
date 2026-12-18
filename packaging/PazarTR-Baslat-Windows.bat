@echo off
rem PazarTR - Windows baslatici. Cift tiklayin.
rem Gereken tek sey: Java 21 (Eclipse Temurin JDK 21). Docker veya PostgreSQL kurulumu GEREKMEZ.
setlocal
cd /d "%~dp0"
title PazarTR

set "JAVA=java"
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "JAVA=%JAVA_HOME%\bin\java.exe"

"%JAVA%" -version 2> "%TEMP%\pazartr_java_version.txt"
if errorlevel 1 goto nojava
set "JV="
for /f "tokens=3" %%v in ('findstr /i "version" "%TEMP%\pazartr_java_version.txt"') do set "JV=%%~v"
set "JM=0"
for /f "delims=." %%m in ("%JV%") do set "JM=%%m"
if "%JM%"=="1" goto oldjava
if %JM% LSS 21 goto oldjava

if not exist "PazarTR.jar" (
  echo PazarTR.jar bulunamadi. Zip dosyasini bir klasore TAMAMEN cikarin ve bu dosyayi oradan calistirin.
  pause
  exit /b 1
)

rem javaw = konsol penceresi olmadan calisir
set "JAVAW=javaw"
if /i not "%JAVA%"=="java" set "JAVAW=%JAVA:java.exe=javaw.exe%"
echo PazarTR aciliyor... (ilk acilista 1-2 dakika surebilir)
rem Relative path on purpose: Java reads command-line arguments in the ANSI code page, so a folder
rem name with letters outside it (e.g. Turkish S-cedilla on an English Windows) would arrive as "?".
start "" "%JAVAW%" -jar PazarTR.jar
exit /b 0

:nojava
echo.
echo  Java bulunamadi.
echo  PazarTR icin Java 21 gerekir. Acilan sayfadan "JDK 21" (.msi) indirip kurun,
echo  kurulumdan sonra bu dosyaya tekrar cift tiklayin.
echo.
start "" "https://adoptium.net/temurin/releases/?version=21&os=windows&arch=x64&package=jdk"
pause
exit /b 1

:oldjava
echo.
echo  Bu bilgisayardaki Java surumu: %JV%   (gereken: 21 veya daha yeni)
echo  Acilan sayfadan "JDK 21" (.msi) indirip kurun, sonra tekrar deneyin.
echo.
start "" "https://adoptium.net/temurin/releases/?version=21&os=windows&arch=x64&package=jdk"
pause
exit /b 1
