@echo off
setlocal
cd /d "%~dp0"
call build.bat
if errorlevel 1 exit /b 1
if not exist "%JAVA_HOME%\bin\jpackage.exe" goto :jdk
if not exist "%JAVA_HOME%\bin\jlink.exe" goto :jdk
if not exist "target\lib\javafx-graphics-21.0.13-win.jar" goto :jdk
mkdir target\input\lib || exit /b 1
copy /y "target\SystemPulse.jar" "target\input\" >nul || exit /b 1
copy /y "target\lib\*.jar" "target\input\lib\" >nul || exit /b 1
xcopy "packaging\sensors" "target\input\sensors\" /E /I /Y >nul || exit /b 1
if not exist "target\input\sensors\SystemPulse.Sensors.exe" exit /b 1
copy /y "THIRD-PARTY.md" "target\input\" >nul || exit /b 1
copy /y "packaging\README.md" "target\input\" >nul || exit /b 1
mkdir target\input\legal || exit /b 1
copy /y "packaging\legal\*" "target\input\legal\" >nul || exit /b 1

"%JAVA_HOME%\bin\jlink.exe" --module-path "%JAVA_HOME%\jmods" ^
 --add-modules java.se,jdk.unsupported,jdk.crypto.ec,jdk.localedata,jdk.charsets,jdk.zipfs,jdk.management,jdk.accessibility,jdk.crypto.mscapi ^
 --no-header-files --no-man-pages --compress=zip-6 --output target\runtime
if errorlevel 1 exit /b 1
"%JAVA_HOME%\bin\jpackage.exe" --type app-image --name SystemPulse --app-version 1.3.1 ^
 --dest target\image --input target\input --runtime-image target\runtime ^
 --main-jar SystemPulse.jar --main-class io.systempulse.app.Launcher ^
 --icon packaging\SystemPulse.ico --vendor SystemPulse ^
 --java-options "-Dfile.encoding=UTF-8" --java-options "-Dprism.lcdtext=false" --java-options "-XX:MaxRAMPercentage=50"
if errorlevel 1 exit /b 1
if not exist "target\image\SystemPulse\SystemPulse.exe" exit /b 1
copy /y "packaging\README.md" "target\image\SystemPulse\" >nul || exit /b 1
copy /y "THIRD-PARTY.md" "target\image\SystemPulse\" >nul || exit /b 1
xcopy "docs" "target\image\SystemPulse\docs\" /E /I /Y >nul || exit /b 1
echo Portable app target\image\SystemPulse\SystemPulse.exe
if /I "%~1"=="image" exit /b 0

where candle.exe >nul 2>nul || goto :wix
where light.exe >nul 2>nul || goto :wix
"%JAVA_HOME%\bin\jpackage.exe" --type exe --name SystemPulse --app-version 1.3.1 ^
 --vendor SystemPulse --app-image target\image\SystemPulse --dest target\installer ^
 --win-per-user-install --win-menu --win-menu-group SystemPulse --win-shortcut ^
 --win-upgrade-uuid 9b4918b0-a6c9-44ad-84ad-93753907ab37 --icon packaging\SystemPulse.ico
if errorlevel 1 exit /b 1
move /y "target\installer\SystemPulse-1.3.1.exe" "target\installer\SystemPulse-Setup.exe" >nul || exit /b 1
echo Created target\installer\SystemPulse-Setup.exe
exit /b 0
:wix
echo App image is ready. Add WiX Toolset 3.14.1 bin to PATH for the installer.
exit /b 3
:jdk
echo Windows x64 JDK 21 with jlink, jpackage and Windows JavaFX required.
exit /b 2
