@echo off
chcp 65001 >nul
setlocal

set "SCRIPT_DIR=%~dp0"
set "BIN=%SCRIPT_DIR%yueye-server.exe"
if not exist "%BIN%" set "BIN=%SCRIPT_DIR%..\artifacts\yueye-server-windows-amd64.exe"

if not exist "%BIN%" (
  echo [错误] 未找到 yueye-server.exe，请先在 server 目录执行: go build -o yueye-server.exe ./cmd/yueye-server
  pause
  exit /b 1
)

if "%YUEYE_LIBRARY_DIR%"=="" (
  if not exist "%SCRIPT_DIR%config.json" (
    echo [提示] 首次使用请先初始化管理员账号并指定书库目录，例如:
    echo   "%BIN%" init-admin --username admin --password 你的密码 --library "D:\YueyeBooks" --config "%SCRIPT_DIR%config.json"
    echo.
    pause
    exit /b 1
  )
)

echo 正在启动枕书（Zhenshu）本机个人书库同步服务...
"%BIN%" serve --config "%SCRIPT_DIR%config.json"
pause
