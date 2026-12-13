#requires -Version 5.1
<#
.SYNOPSIS
    导出供 Gemini 桌面/网页版快速阅读分析的纯净项目包（ZIP + 单文件 Markdown 快照）。
.DESCRIPTION
    基于 git ls-files --cached --others --exclude-standard 收集已跟踪与未忽略的新增源码、测试、脚本、配置与文档，自动排除二进制安装包、锁文件与超大文件，
    在仓库根目录生成：
      1. zhenshu-gemini-bundle.zip
      2. zhenshu-gemini-context.md
#>

[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$zipPath = Join-Path $repoRoot 'zhenshu-gemini-bundle.zip'
$contextPath = Join-Path $repoRoot 'zhenshu-gemini-context.md'
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)

Push-Location $repoRoot
try {
    $branch = (git rev-parse --abbrev-ref HEAD 2>$null)
    if (-not $branch) { $branch = 'unknown' }
    $commitShort = (git rev-parse --short HEAD 2>$null)
    if (-not $commitShort) { $commitShort = 'uncommitted' }
    $commitSubject = (git log -1 --pretty=%s 2>$null)
    $exportTime = (Get-Date).ToString('yyyy-MM-dd HH:mm:ss zzz')

    # 读取当前 Android versionName / versionCode
    $gradleFile = Join-Path $repoRoot 'android\app\build.gradle.kts'
    $androidVersion = 'unknown'
    $androidCode = 'unknown'
    if (Test-Path $gradleFile) {
        $gradleText = [System.IO.File]::ReadAllText($gradleFile, $utf8NoBom)
        if ($gradleText -match 'versionName\s*=\s*"([^"]+)"') { $androidVersion = $Matches[1] }
        if ($gradleText -match 'versionCode\s*=\s*(\d+)') { $androidCode = $Matches[1] }
    }

    # 读取 Web 版本
    $pkgFile = Join-Path $repoRoot 'package.json'
    $webVersion = 'unknown'
    if (Test-Path $pkgFile) {
        $pkgText = [System.IO.File]::ReadAllText($pkgFile, $utf8NoBom)
        if ($pkgText -match '"version"\s*:\s*"([^"]+)"') { $webVersion = $Matches[1] }
    }

    # 收集已跟踪及未忽略的新增纯净文件（禁用八进制转义以便正确处理中文文件名）
    $prevOutEnc = [Console]::OutputEncoding
    [Console]::OutputEncoding = $utf8NoBom
    $tracked = git -c core.quotePath=false ls-files --cached --others --exclude-standard
    [Console]::OutputEncoding = $prevOutEnc
    $maxFileBytes = 2MB
    $bundleFiles = New-Object System.Collections.Generic.List[string]

    foreach ($rel in $tracked) {
        if ([string]::IsNullOrWhiteSpace($rel)) { continue }
        $norm = $rel.Replace('\', '/')
        if ($norm -eq 'pnpm-lock.yaml') { continue }
        if ($norm -match '^\.agents/') { continue }
        if ($norm -match '^docs/archive/') { continue }
        if ($norm -match '^android/tools/archive/') { continue }
        if ($norm -match '\.(apk|exe|zip|keystore|jks)$') { continue }
        if ($norm -match '^artifacts/(github-221|verification)/') { continue }

        $full = Join-Path $repoRoot $rel
        if (-not (Test-Path $full -PathType Leaf)) { continue }
        $len = (Get-Item $full).Length
        if ($len -gt $maxFileBytes) { continue }

        $bundleFiles.Add($norm)
    }

    $sortedFiles = $bundleFiles | Sort-Object -Unique

    # 动态选取最新 Android 设计与验收文档
    $designDocs = @(
        $sortedFiles |
        Where-Object { $_ -match '^docs/APP-(\d+(?:\.\d+)*)-ANDROID-DESIGN\.md$' } |
        Sort-Object -Descending -Property {
            if ($_ -match '^docs/APP-(\d+(?:\.\d+)*)-ANDROID-DESIGN\.md$') {
                $vStr = $Matches[1]
                if ($vStr -notmatch '\.') { $vStr = "$vStr.0" }
                [Version]$vStr
            }
        }
    )
    $verificationDocs = @(
        $sortedFiles |
        Where-Object { $_ -match '^docs/APP-(\d+(?:\.\d+)*)-ANDROID-VERIFICATION\.md$' } |
        Sort-Object -Descending -Property {
            if ($_ -match '^docs/APP-(\d+(?:\.\d+)*)-ANDROID-VERIFICATION\.md$') {
                $vStr = $Matches[1]
                if ($vStr -notmatch '\.') { $vStr = "$vStr.0" }
                [Version]$vStr
            }
        }
    )

    $reviewDocs = @(
        $sortedFiles |
        Where-Object { $_ -match '^docs/APP-(\d+(?:\.\d+)*)-ANDROID-REVIEW\.md$' } |
        Sort-Object -Descending -Property {
            if ($_ -match '^docs/APP-(\d+(?:\.\d+)*)-ANDROID-REVIEW\.md$') {
                $vStr = $Matches[1]
                if ($vStr -notmatch '\.') { $vStr = "$vStr.0" }
                [Version]$vStr
            }
        }
    )

    $latestDesignDoc = if ($designDocs.Count -gt 0) { $designDocs[0] } else { "docs/APP-$androidVersion-ANDROID-DESIGN.md" }
    $latestReviewDoc = if ($reviewDocs.Count -gt 0) { $reviewDocs[0] } else { $null }
    $latestVerificationDoc = if ($verificationDocs.Count -gt 0) { $verificationDocs[0] } else { "docs/APP-$androidVersion-ANDROID-VERIFICATION.md" }

    # 生成 GEMINI_GUIDE.md 内容
    $treeLines = $sortedFiles | ForEach-Object { "- $_" }
    $reviewLine = if ($latestReviewDoc) { "`n4. ``$latestReviewDoc`` — 最新代码审查、结构重构与 Lint 治理报告" } else { "" }
    $guideContent = @"
# 枕书（原名阅页）— Gemini 项目阅读指南

- **导出时间**：$exportTime
- **Git 分支 / 提交**：``$branch`` @ ``$commitShort``（$commitSubject）
- **Android 版本**：``$androidVersion``（``versionCode $androidCode``）
- **Web 原型版本**：``$webVersion``
- **包含文件数**：$($sortedFiles.Count) 个（已自动剔除 ``.git/``、``node_modules/``、``docs/archive/``、``android/tools/archive/``、构建产物、历史 APK/EXE、锁文件及 >2MB 文件）

## 建议阅读顺序
1. ``README.md`` — 项目总览与三端维护状态
2. ``$latestDesignDoc`` — Android 最新版设计与边界
3. ``$latestVerificationDoc`` — 最新真机/自动化验收状态与剩余待验证项$reviewLine
5. ``android/app/build.gradle.kts`` 与 ``android/app/src/main/kotlin/com/yueye/reader/`` — 原生安卓核心源码
6. ``src/`` 与 ``server/`` — Web 原型（历史参考）与电脑书库同步服务端（按需使用）

## 文件清单
$($treeLines -join "`n")
"@

    # 1. 生成 zhenshu-gemini-bundle.zip
    $stagingDir = Join-Path ([System.IO.Path]::GetTempPath()) ("zhenshu-gemini-stage-" + [Guid]::NewGuid().ToString('N'))
    [System.IO.Directory]::CreateDirectory($stagingDir) | Out-Null
    try {
        [System.IO.File]::WriteAllText((Join-Path $stagingDir 'GEMINI_GUIDE.md'), $guideContent, $utf8NoBom)

        foreach ($norm in $sortedFiles) {
            $src = Join-Path $repoRoot ($norm.Replace('/', '\'))
            $dst = Join-Path $stagingDir ($norm.Replace('/', '\'))
            $dstParent = Split-Path $dst -Parent
            if (-not (Test-Path $dstParent)) {
                [System.IO.Directory]::CreateDirectory($dstParent) | Out-Null
            }
            [System.IO.File]::Copy($src, $dst, $true)
        }

        if (Test-Path $zipPath) {
            Remove-Item $zipPath -Force
        }
        Add-Type -AssemblyName System.IO.Compression.FileSystem
        [System.IO.Compression.ZipFile]::CreateFromDirectory($stagingDir, $zipPath, [System.IO.Compression.CompressionLevel]::Optimal, $false)
    }
    finally {
        if (Test-Path $stagingDir) {
            Remove-Item $stagingDir -Recurse -Force -ErrorAction SilentlyContinue
        }
    }

    # 2. 生成单文件全景快照 zhenshu-gemini-context.md
    $sb = New-Object System.Text.StringBuilder
    [void]$sb.AppendLine("# 枕书（原名阅页）— 单文件全景代码快照")
    [void]$sb.AppendLine("")
    [void]$sb.AppendLine("- **导出时间**：$exportTime")
    [void]$sb.AppendLine("- **Git 分支 / 提交**：``$branch`` @ ``$commitShort``")
    [void]$sb.AppendLine("- **Android 源码版本**：``$androidVersion``（``versionCode $androidCode``）")
    [void]$sb.AppendLine("- **Web 原型版本**：``$webVersion``")
    [void]$sb.AppendLine("- **说明**：本文件包含核心文档、最新设计/验收记录及 Android 业务源码；完整测试与三端全部文件请见同目录 ``zhenshu-gemini-bundle.zip``。")
    [void]$sb.AppendLine("")
    [void]$sb.AppendLine("## 项目文件清单（$($sortedFiles.Count) 个）")
    [void]$sb.AppendLine("")
    foreach ($f in $sortedFiles) {
        [void]$sb.AppendLine("- $f")
    }
    [void]$sb.AppendLine("")

    $inlineTargets = New-Object System.Collections.Generic.List[string]
    $priorityDocs = New-Object System.Collections.Generic.List[string]
    foreach ($p in @('README.md', 'AGENTS.md', 'android/README.md', 'server/README.md', 'PRODUCT.md')) {
        $priorityDocs.Add($p)
    }
    foreach ($d in ($designDocs | Select-Object -First 2)) {
        if (-not $priorityDocs.Contains($d)) { $priorityDocs.Add($d) }
    }
    foreach ($r in ($reviewDocs | Select-Object -First 2)) {
        if (-not $priorityDocs.Contains($r)) { $priorityDocs.Add($r) }
    }
    foreach ($v in ($verificationDocs | Select-Object -First 2)) {
        if (-not $priorityDocs.Contains($v)) { $priorityDocs.Add($v) }
    }
    foreach ($p in @(
        'package.json',
        'server/go.mod',
        'android/app/build.gradle.kts',
        'android/app/src/main/AndroidManifest.xml',
        'android/app/src/main/assets/reading.js'
    )) {
        if (-not $priorityDocs.Contains($p)) { $priorityDocs.Add($p) }
    }
    foreach ($p in $priorityDocs) {
        if (($sortedFiles -contains $p) -and (-not $inlineTargets.Contains($p))) {
            $inlineTargets.Add($p)
        }
    }

    $kotlinSources = $sortedFiles | Where-Object { $_ -match '^android/app/src/main/kotlin/.*\.kt$' } | Sort-Object
    foreach ($kt in $kotlinSources) {
        $inlineTargets.Add($kt)
    }

    foreach ($rel in $inlineTargets) {
        $full = Join-Path $repoRoot ($rel.Replace('/', '\'))
        if (-not (Test-Path $full -PathType Leaf)) { continue }
        $ext = [System.IO.Path]::GetExtension($rel).TrimStart('.').ToLowerInvariant()
        $lang = switch ($ext) {
            'kt'     { 'kotlin' }
            'kts'    { 'kotlin' }
            'js'     { 'javascript' }
            'ts'     { 'typescript' }
            'tsx'    { 'tsx' }
            'json'   { 'json' }
            'xml'    { 'xml' }
            'md'     { 'markdown' }
            'go'     { 'go' }
            default  { 'text' }
        }
        $content = [System.IO.File]::ReadAllText($full, $utf8NoBom)
        [void]$sb.AppendLine("---")
        [void]$sb.AppendLine("")
        [void]$sb.AppendLine("### ``$rel``")
        [void]$sb.AppendLine("")
        [void]$sb.AppendLine("``````$lang")
        [void]$sb.AppendLine($content.TrimEnd("`r", "`n"))
        [void]$sb.AppendLine("``````")
        [void]$sb.AppendLine("")
    }

    [System.IO.File]::WriteAllText($contextPath, $sb.ToString(), $utf8NoBom)

    $zipInfo = Get-Item $zipPath
    $ctxInfo = Get-Item $contextPath
    $charCount = $sb.Length

    Write-Output "=== GEMINI BUNDLE EXPORTED ==="
    Write-Output ("ZIP:     {0} ({1} files + GEMINI_GUIDE.md, {2:N2} MB / {3:N0} bytes)" -f $zipInfo.FullName, $sortedFiles.Count, ($zipInfo.Length / 1MB), $zipInfo.Length)
    Write-Output ("CONTEXT: {0} ({1} inlined files, {2:N2} MB / {3:N0} bytes, ~{4:N0} chars)" -f $ctxInfo.FullName, $inlineTargets.Count, ($ctxInfo.Length / 1MB), $ctxInfo.Length, $charCount)
}
finally {
    Pop-Location
}
