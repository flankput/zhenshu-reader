@echo off
if exist "D:\dev\gradle-8.14.6\bin\gradle.bat" goto localGradle
where gradle >nul 2>nul
if not errorlevel 1 goto pathGradle
echo Gradle 8.14.x not found. See android\README.md
exit /b 1

:localGradle
call "D:\dev\gradle-8.14.6\bin\gradle.bat" -p "%~dp0." %*
exit /b %ERRORLEVEL%

:pathGradle
call gradle -p "%~dp0." %*
exit /b %ERRORLEVEL%
