@echo off
rem Compiles and starts MarketLab. Needs a JDK, version 17 or newer.
setlocal
cd /d "%~dp0"

rem Look in JAVA_HOME, then on the PATH, then in the usual installation folders.
set "JDK="
if defined JAVA_HOME call :try "%JAVA_HOME%\bin"
for %%I in (javac.exe) do if not "%%~$PATH:I"=="" call :try "%%~dp$PATH:I."
for %%V in ("Eclipse Adoptium" "Java" "Microsoft" "Zulu" "Amazon Corretto") do (
  for /d %%D in ("%ProgramFiles%\%%~V\*") do call :try "%%~D\bin"
)
if not defined JDK (
  echo A JDK, version 17 or newer, wasn't found. Install one or set JAVA_HOME.
  goto failed
)

if exist build rmdir /s /q build
"%JDK%\javac" --release 17 -encoding UTF-8 -cp "lib/*" -sourcepath src -d build src/marketlab/Main.java
if errorlevel 1 goto failed
"%JDK%\java" -cp "build;lib/*" marketlab.Main
if errorlevel 1 goto failed
exit /b 0

:failed
pause
exit /b 1

rem Uses the folder if its compiler can build for Java 17.
:try
if defined JDK exit /b
if not exist "%~1\javac.exe" exit /b
"%~1\javac" --release 17 -version >nul 2>&1
if not errorlevel 1 set "JDK=%~1"
exit /b
