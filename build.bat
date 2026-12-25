@echo off
cd /d "%~dp0"
rem Use the Java that comes with the Minecraft launcher if none is installed.
if defined JAVA_HOME goto build
where java >nul 2>nul && goto build
for %%D in ("%LOCALAPPDATA%\Packages\Microsoft.4297127D64EC6_8wekyb3d8bbwe\LocalCache\Local\runtime" "%APPDATA%\.minecraft\runtime" "%ProgramFiles(x86)%\Minecraft Launcher\runtime") do (
  if exist "%%~D\java-runtime-delta\windows-x64\java-runtime-delta\bin\java.exe" set "JAVA_HOME=%%~D\java-runtime-delta\windows-x64\java-runtime-delta"
)
if defined JAVA_HOME goto build
echo Java 21 was not found. Install it from https://adoptium.net and run this again.
pause
exit /b 1
:build
call gradlew.bat build > build-log.txt 2>&1
if errorlevel 1 (
  type build-log.txt
  echo.
  echo The build failed. Send build-log.txt to Claude.
  pause
  exit /b 1
)
echo Done! Your mod is in the build\libs folder.
start "" "build\libs"
pause
