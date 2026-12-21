@echo off
set VERSION=8.9
set DIST=%USERPROFILE%\.gradle\wrapper\dists\gradle-%VERSION%-bin\local
set GRADLE=%DIST%\gradle-%VERSION%\bin\gradle.bat
if not exist "%GRADLE%" (
  if not exist "%DIST%" mkdir "%DIST%"
  powershell -NoProfile -Command "Invoke-WebRequest 'https://services.gradle.org/distributions/gradle-%VERSION%-bin.zip' -OutFile '%DIST%\gradle.zip'; Expand-Archive -LiteralPath '%DIST%\gradle.zip' -DestinationPath '%DIST%' -Force"
)
call "%GRADLE%" %*
