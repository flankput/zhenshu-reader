@echo off
if exist "D:\dev\gradle-8.14.6\bin\gradle.bat" (
  call "D:\dev\gradle-8.14.6\bin\gradle.bat" -p "%~dp0." %*
  exit /b %ERRORLEVEL%
)
where gradle >nul 2>nul
if %ERRORLEVEL% equ 0 (
  gradle -p "%~dp0." %*
  exit /b %ERRORLEVEL%
)
echo Gradle 8.14.x not found. See android\README.md
exit /b 1
