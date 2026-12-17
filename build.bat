@echo off
setlocal
cd /d "%~dp0"
if not defined JAVA_HOME goto :jdk
if not exist "%JAVA_HOME%\bin\javac.exe" goto :jdk
"%JAVA_HOME%\bin\javac.exe" -version 2>&1 | findstr /b /c:"javac 21" >nul
if errorlevel 1 goto :jdk
set "PATH=%JAVA_HOME%\bin;%PATH%"
call "%~dp0mvnw.cmd" --no-transfer-progress clean verify
if errorlevel 1 exit /b 1
echo Built target\SystemPulse.jar and target\lib
exit /b 0
:jdk
echo Set JAVA_HOME to a Windows x64 JDK 21 directory.
exit /b 2
