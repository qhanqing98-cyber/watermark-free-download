<#
  发布新版本到 GitHub Releases —— App 里的「检查更新」读的就是它。

  用法：
    pwsh -File scripts/release.ps1 -Notes "本次更新说明（会显示在 App 的更新弹窗里）"

  做的事：
    1) check.ps1 -Publish：构建 + 验签 + 复制 APK 到 DouyinDL-APK/无水印下载_v{versionName}.apk
    2) 生成 update.json（versionCode / versionName / url / size / notes）
    3) git push origin main
    4) 创建（或复用）GitHub Release v{versionName}，上传两个附件：
         watermark-free-download_v{versionName}.apk   （GitHub 附件名只能是 ASCII，实测中文会被抹掉）
         update.json                                  （App 用 releases/latest/download/update.json 这个稳定地址读）
    5) 不带 token 回读一次 releases/latest/download/update.json 核对

  前置：git 已配好 GitHub 凭据（脚本用 `git credential fill` 临时取，不落盘）。
  注意：先改 versionCode/versionName 再跑本脚本；同一版本重跑会覆盖同名附件。
#>
[CmdletBinding()]
param(
    [string]$Notes = '',
    [switch]$SkipBuild,
    [switch]$SkipPush
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$repo = 'qhanqing98-cyber/watermark-free-download'
$buildFile = Join-Path $root 'DouyinDL\app\build.gradle.kts'
$vc = [int](Select-String -Path $buildFile -Pattern 'versionCode\s*=\s*(\d+)').Matches[0].Groups[1].Value
$vn = (Select-String -Path $buildFile -Pattern 'versionName\s*=\s*"([^"]+)"').Matches[0].Groups[1].Value
$tag = "v$vn"
$apk = Join-Path $root "DouyinDL-APK\无水印下载_v$vn.apk"
$assetName = "watermark-free-download_v$vn.apk"

function Step($msg) { $script:step++; Write-Host "[$script:step] $msg" -ForegroundColor Cyan }
function Die($msg) { Write-Host "[FAIL] $msg" -ForegroundColor Red; exit 1 }
$script:step = 0

function Get-GitHubToken {
    $lines = ("protocol=https`nhost=github.com`n`n" | git credential fill) -split "`n"
    $tok = (($lines | Where-Object { $_ -like 'password=*' }) -replace '^password=', '').Trim()
    if (-not $tok) { Die '取不到 GitHub 凭据（git credential fill 为空）' }
    return $tok
}

# ---- 1. 构建 ----
if ($SkipBuild) {
    Step '跳过构建（-SkipBuild）'
} else {
    Step 'check.ps1 -Publish（构建 + 验签 + 复制到 DouyinDL-APK）'
    & pwsh -NoProfile -File (Join-Path $PSScriptRoot 'check.ps1') -Publish
    if ($LASTEXITCODE -ne 0) { Die 'check.ps1 失败' }
}
if (-not (Test-Path $apk)) { Die "找不到 APK: $apk" }
$size = (Get-Item $apk).Length

# ---- 2. 生成 update.json ----
Step "生成 update.json（versionCode=$vc versionName=$vn）"
if (-not $Notes) { $Notes = "v$vn" }
$apkUrl = "https://github.com/$repo/releases/download/$tag/$assetName"
$updateJson = [ordered]@{
    versionCode = $vc
    versionName = $vn
    url         = $apkUrl
    size        = $size
    notes       = $Notes
} | ConvertTo-Json
$jsonFile = Join-Path $env:TEMP "dydl_update_$vn.json"
[IO.File]::WriteAllText($jsonFile, $updateJson, (New-Object Text.UTF8Encoding($false)))
Write-Host $updateJson

# ---- 3. push ----
if ($SkipPush) {
    Step '跳过 git push（-SkipPush）'
} else {
    Step 'git push origin main'
    & git -C $root -c http.version=HTTP/1.1 push origin main
    if ($LASTEXITCODE -ne 0) { Die 'git push 失败' }
}

$token = Get-GitHubToken

# ---- 4. release ----
Step "GitHub Release $tag"
$relJson = & curl.exe -sS -m 60 -H "Authorization: Bearer $token" -H 'Accept: application/vnd.github+json' `
    -H 'User-Agent: dydl-release' "https://api.github.com/repos/$repo/releases/tags/$tag"
$rel = $relJson | ConvertFrom-Json
if ($rel.id) {
    Write-Host "    已存在 release id=$($rel.id)，复用"
} else {
    $bodyFile = Join-Path $env:TEMP "dydl_release_body_$vn.json"
    $relBody = [ordered]@{ tag_name = $tag; target_commitish = 'main'; name = $tag; body = $Notes; draft = $false; prerelease = $false } | ConvertTo-Json
    [IO.File]::WriteAllText($bodyFile, $relBody, (New-Object Text.UTF8Encoding($false)))
    $resp = & curl.exe -sS -m 120 -X POST -H "Authorization: Bearer $token" -H 'Accept: application/vnd.github+json' `
        -H 'User-Agent: dydl-release' -H 'Content-Type: application/json' --data-binary "@$bodyFile" `
        "https://api.github.com/repos/$repo/releases"
    $rel = $resp | ConvertFrom-Json
    if (-not $rel.id) { Die "创建 release 失败: $resp" }
    Write-Host "    已创建 release id=$($rel.id)"
}

# 删掉同名旧附件（同一版本重跑时覆盖）
$assets = (& curl.exe -sS -m 60 -H "Authorization: Bearer $token" -H 'User-Agent: dydl-release' `
    "https://api.github.com/repos/$repo/releases/$($rel.id)/assets") | ConvertFrom-Json
foreach ($a in @($assets)) {
    if ($a.id -and ($a.name -eq $assetName -or $a.name -eq 'update.json')) {
        & curl.exe -sS -m 60 -X DELETE -H "Authorization: Bearer $token" -H 'User-Agent: dydl-release' `
            "https://api.github.com/repos/$repo/releases/assets/$($a.id)" | Out-Null
        Write-Host "    删除旧附件 $($a.name)"
    }
}

function Upload-Asset([string]$file, [string]$name, [string]$contentType) {
    $u = "https://uploads.github.com/repos/$repo/releases/$($rel.id)/assets?name=$name"
    $r = & curl.exe -sS -m 900 -X POST -H "Authorization: Bearer $token" -H 'Accept: application/vnd.github+json' `
        -H 'User-Agent: dydl-release' -H "Content-Type: $contentType" --data-binary "@$file" $u
    $j = $r | ConvertFrom-Json
    if ($j.state -ne 'uploaded') { Die "上传 $name 失败: $r" }
    Write-Host "    已上传 $($j.name)  $($j.size) 字节"
}

Step '上传附件'
Upload-Asset $apk $assetName 'application/vnd.android.package-archive'
Upload-Asset $jsonFile 'update.json' 'application/json'

# ---- 5. 不带 token 回读（模拟 App 的请求） ----
Step '回读 releases/latest/download/update.json（不带 token）'
$latestUrl = "https://github.com/$repo/releases/latest/download/update.json"
$back = & curl.exe -sS -m 60 -L -H 'User-Agent: wushuiyin-update-check' $latestUrl
$bj = $back | ConvertFrom-Json -ErrorAction SilentlyContinue
if (-not $bj -or $bj.versionCode -ne $vc -or $bj.versionName -ne $vn) { Die "回读不一致: $back" }
Write-Host "    OK versionCode=$($bj.versionCode) versionName=$($bj.versionName) size=$($bj.size)"
Write-Host ''
Write-Host "== 发布完成 ==" -ForegroundColor Green
Write-Host "Release: https://github.com/$repo/releases/tag/$tag"
Write-Host "App 检查更新地址: $latestUrl"
