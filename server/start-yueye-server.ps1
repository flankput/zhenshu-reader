param(
    [string]$LibraryDir = "",
    [string]$Listen = "",
    [string]$ConfigPath = (Join-Path $PSScriptRoot "config.json")
)

$ErrorActionPreference = "Stop"

$bin = Join-Path $PSScriptRoot "yueye-server.exe"
if (-not (Test-Path $bin)) {
    $fallback = Join-Path (Split-Path $PSScriptRoot -Parent) "artifacts\yueye-server-windows-amd64.exe"
    if (Test-Path $fallback) {
        $bin = $fallback
    } else {
        Write-Error "未找到 yueye-server.exe，请先执行 go build -o yueye-server.exe ./cmd/yueye-server"
        exit 1
    }
}

$argsList = @("serve", "--config", $ConfigPath)
if ($Listen -ne "") {
    $argsList += @("--listen", $Listen)
}
if ($LibraryDir -ne "") {
    $argsList += @("--library", $LibraryDir)
}

& $bin @argsList
exit $LASTEXITCODE
