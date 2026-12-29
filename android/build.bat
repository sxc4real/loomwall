@echo off
chcp 65001 >nul
setlocal
cd /d "%~dp0"
if not exist dist mkdir dist

if not defined GRADLE_BIN set "GRADLE_BIN=gradle"
if not defined ANDROID_SDK_ROOT if defined ANDROID_HOME set "ANDROID_SDK_ROOT=%ANDROID_HOME%"

if /i "%~1"=="release" goto :do_release

echo [FAST] Building incremental Debug APK (keep daemon)...
call "%GRADLE_BIN%" assembleDebug
if errorlevel 1 exit /b 1
copy /y "app\build\outputs\apk\debug\app-debug.apk" "dist\LoomWall-dev.apk" >nul
echo [OK] Built dist\LoomWall-dev.apk
exit /b 0

:do_release
echo [RELEASE] Building minified R8 APK...
call "%GRADLE_BIN%" assembleRelease --no-daemon
if errorlevel 1 exit /b 1
set "VER=release"
for /f "tokens=2 delims==" %%a in ('findstr /c:"versionName" app\build.gradle.kts') do set "VER=%%a"
set "VER=%VER: =%"
set "VER=%VER:"=%"
copy /y "app\build\outputs\apk\release\app-release.apk" "dist\LoomWall-%VER%.apk" >nul
echo [OK] Built dist\LoomWall-%VER%.apk
exit /b 0
