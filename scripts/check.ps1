<#
  一键校验：设置工具链环境变量 -> assembleRelease -> 校验 APK 存在 / 未过期 / 签名有效。
  退出码 0 = 通过；非 0 = 失败（第几项失败会打印出来）。

  用法（在仓库任意位置）：
    pwsh -File scripts/check.ps1               # 构建 + 验签（默认，约 30-60 秒）
    pwsh -File scripts/check.ps1 -NoBuild      # 不构建，只校验现有 APK
    pwsh -File scripts/check.ps1 -Publish      # 额外复制到 DouyinDL-APK/抖音下载_v<versionName>.apk
#>
[CmdletBinding()]
param(
    [switch]$NoBuild,
    [switch]$Publish,
    [string]$JavaHome   = 'C:\Users\Public\dltc\jdk\jdk-17.0.2',
    [string]$AndroidSdk = 'C:\Users\Public\dltc\sdk',
    [string]$GradleHome = 'C:\Users\Public\dltc\gradle-home'
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$proj = Join-Path $root 'DouyinDL'
$gradle = 'C:\Users\Public\dltc\gradle\gradle-8.7\bin\gradle.bat'
$apk = Join-Path $proj 'app\build\outputs\apk\release\app-release.apk'
$step = 0
function Step($msg) { $script:step++; Write-Host "[$script:step] $msg" -ForegroundColor Cyan }
function Die($msg)  { Write-Host "[FAIL] $msg" -ForegroundColor Red; exit 1 }

# ---- 1. 工具链 ----
Step "检查工具链"
foreach ($p in @($JavaHome, $AndroidSdk, $GradleHome, $gradle, $proj)) {
    if (-not (Test-Path $p)) { Die "缺少路径: $p" }
}
$env:JAVA_HOME = $JavaHome
$env:ANDROID_HOME = $AndroidSdk
$env:ANDROID_SDK_ROOT = $AndroidSdk
$env:GRADLE_USER_HOME = $GradleHome
Write-Host "    JAVA_HOME=$JavaHome"

# ---- 2. 构建 ----
if ($NoBuild) {
    Step "跳过构建（-NoBuild）"
} else {
    Step "assembleRelease（首次约 2-5 分钟，之后增量 10-30 秒）"
    Push-Location $proj
    try {
        & $gradle assembleRelease --console=plain
        if ($LASTEXITCODE -ne 0) { Die "gradle assembleRelease 退出码 $LASTEXITCODE" }
    } finally { Pop-Location }
}

# ---- 3. 产物存在 ----
Step "校验产物"
if (-not (Test-Path $apk)) { Die "APK 不存在: $apk" }
$apkItem = Get-Item $apk
Write-Host ("    {0}  {1:N1} KB  {2:yyyy-MM-dd HH:mm}" -f $apkItem.Name, ($apkItem.Length / 1KB), $apkItem.LastWriteTime)

# ---- 4. 产物是否比源码新 ----
Step "源码/产物时间一致性"
$newestSrc = Get-ChildItem -Path (Join-Path $proj 'app\src') -Recurse -File |
    Sort-Object LastWriteTime -Descending | Select-Object -First 1
if ($newestSrc) {
    if ($newestSrc.LastWriteTime -gt $apkItem.LastWriteTime) {
        $msg = "APK 比源码旧（最新源码 $($newestSrc.Name) $($newestSrc.LastWriteTime)），这次改动没构建进去"
        if ($NoBuild) { Write-Host "    [WARN] $msg" -ForegroundColor Yellow } else { Die $msg }
    } else {
        Write-Host "    最新源码 $($newestSrc.Name) 早于 APK，OK"
    }
}

# ---- 5. 签名 ----
Step "验签（apksigner）"
$apksigner = Join-Path $AndroidSdk 'build-tools\34.0.0\apksigner.bat'
if (-not (Test-Path $apksigner)) { Die "找不到 apksigner: $apksigner" }
$out = & $apksigner verify --print-certs $apk 2>&1
if ($LASTEXITCODE -ne 0) { Die "apksigner verify 失败: $($out -join ' ')" }
($out | Select-String -Pattern 'Signer #1 certificate DN|SHA-256 digest') |
    ForEach-Object { Write-Host "    $($_.Line.Trim())" }

# ---- 6. 版本号 ----
Step "版本号"
$buildFile = Join-Path $proj 'app\build.gradle.kts'
$vc = (Select-String -Path $buildFile -Pattern 'versionCode\s*=\s*(\d+)').Matches[0].Groups[1].Value
$vn = (Select-String -Path $buildFile -Pattern 'versionName\s*=\s*"([^"]+)"').Matches[0].Groups[1].Value
Write-Host "    versionCode=$vc versionName=$vn"

# ---- 7. 可选：发布到交付目录 ----
if ($Publish) {
    Step "复制到 DouyinDL-APK"
    $dest = Join-Path $root "DouyinDL-APK\无水印下载_v$vn.apk"
    Copy-Item $apk $dest -Force
    Write-Host "    -> $dest"
}

Write-Host ""
Write-Host "== 通过 ==" -ForegroundColor Green
Write-Host "APK: $apk"
Write-Host "真机验收（改了解析/下载链路时必做）:"
Write-Host "  & '$AndroidSdk\platform-tools\adb.exe' install -r '$apk'"
Write-Host "  & '$AndroidSdk\platform-tools\adb.exe' logcat -s DYDL"
exit 0
