@echo off
chcp 65001 >nul
setlocal
cd /d "%~dp0"
if not exist dist mkdir dist
set "CSC=C:\Windows\Microsoft.NET\Framework64\v4.0.30319\csc.exe"
set "WPF=C:\Windows\Microsoft.NET\Framework64\v4.0.30319\WPF"
"%CSC%" /nologo /target:winexe /optimize+ /platform:anycpu /utf8output ^
  /out:"dist\LoomWallSender.exe" ^
  /win32icon:"assets\app.ico" ^
  /lib:"%WPF%" ^
  /r:PresentationCore.dll ^
  /r:PresentationFramework.dll ^
  /r:WindowsBase.dll ^
  /r:System.Xaml.dll ^
  /r:System.Windows.Forms.dll ^
  /r:System.IO.Compression.dll ^
  /r:System.IO.Compression.FileSystem.dll ^
  /r:System.Runtime.Serialization.dll ^
  /r:System.Xml.dll ^
  "src\Program.cs" "src\Models.cs" "src\WeScanner.cs" "src\LanPusher.cs" "src\MainWindow.cs"
if errorlevel 1 exit /b 1
echo [OK] Built dist\LoomWallSender.exe
