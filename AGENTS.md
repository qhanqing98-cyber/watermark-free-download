# AGENTS.md

抖音图文 / 视频**无水印**下载 Android App（Kotlin 单模块，包名 `com.pcxx.douyindl`）。个人自用：手机复制分享链接 → App 内 WebView 注入 hook 让抖音自己算出 `a_bogus` 并发出 detail 请求 → 抓 JSON → 存相册。仓库根下 `research/` 是 Playwright 抓取探针，`DouyinDL/` 是源码，`DouyinDL-APK/` 是交付给手机的安装包。

## 改代码前先读

- `docs/PITFALLS.md`：已踩过的坑（a_bogus、Set-Cookie、tplv 签名、`watermark=1`…），每条都写了「怎么验证」。
- `docs/ARCH.md`：7 个源文件各自管什么、改哪里，先定位再动手。
- `README.md` / `overview.md`：对外说明与最近一轮改动记录（含「已验证 / 未验证」清单）。

## 构建与验证（照抄能跑，不要写"见文档"）

- 一条命令跑完全部：`pwsh -File scripts/check.ps1`（自动设环境变量 → `assembleRelease` → 校验 APK 存在、比源码新、v2 签名有效；增量约 30 秒，退出码 0 = 通过）
- 发布到交付目录：`pwsh -File scripts/check.ps1 -Publish`（复制成 `DouyinDL-APK/抖音下载_v<versionName>.apk`）
- 手敲等价命令（**无 gradle wrapper，没有 `./gradlew`**）：在 `DouyinDL/` 下先设 `JAVA_HOME=C:\Users\Public\dltc\jdk\jdk-17.0.2`、`ANDROID_HOME` 与 `ANDROID_SDK_ROOT=C:\Users\Public\dltc\sdk`、`GRADLE_USER_HOME=C:\Users\Public\dltc\gradle-home`，再跑 `C:\Users\Public\dltc\gradle\gradle-8.7\bin\gradle.bat assembleRelease`
- 单测：**当前零测试**。要补 `app/src/test/` 用例必须同时加 junit 依赖——先问所有者
- 真机验收：`C:\Users\Public\dltc\sdk\platform-tools\adb.exe install -r <apk>`，然后跑真实链接看效果
- 运行时日志：`adb logcat -s DYDL`，或 App 内「诊断模式」面板（同一份 `Diag` 环形缓冲）。异常标记：`[TIMEOUT]`、`[ERROR]`、`[PAGE_ERR]`、`[PARSE] JSON 结构不符`、`[FALLBACK]`
- 构建产物：`DouyinDL/app/build/outputs/apk/release/app-release.apk`

## 硬约束（不许破坏）

- 依赖政策：不新增三方依赖；确需新增先问所有者（现有清单见 `app/build.gradle.kts`，注 `androidx.webkit` 是 document-start 注入的前提）
- 平台 / 版本边界：minSdk 26、compileSdk & targetSdk 35、build-tools 34.0.0、JDK 17、Kotlin 1.9.24、AGP 8.6.1、Gradle 8.7；升级 AGP / Gradle / webkit 前先问（会动注入时机）
- `DouyinDL/gradle.properties` 的 `android.overridePathCheck=true` 不能删：工作区路径含中文，删了 AGP 直接拒绝构建
- 注入时机：hook 必须走 `WebViewCompat.addDocumentStartJavaScript`（document-start）。**不得**改成「改写主文档 HTML」当主通道——合成 `WebResourceResponse` 会丢 `Set-Cookie`，风控 cookie 拿不到就签不出 `a_bogus`，detail 返回空体（`shouldInterceptRequest` 改写只作兜底）
- 去水印规则：视频候选只放 `play_addr` 系（`play_addr` / `play_addr_h264` / `bit_rate[].play_addr`），**永不使用 `download_addr`**；图片不许改写 URL 里的 `tplv` 参数（`x-signature` 对完整路径签名，改了必 403），只用 `pickClean()` 挑不带 `watermark=1` 的变体
- 所有媒体请求（Coil 预览、OkHttp 下载）必须带 `Referer: https://www.douyin.com/`，否则 CDN 403
- `@JavascriptInterface` 回调必须先 `main.post {}` 切回主线程再改状态；WebView 用完必须 `stopLoading` + `removeView` + `destroy`
- 用户可见文案一律进 `res/values/strings.xml`，不在 Kotlin 里硬编码中文
- 发版：`versionCode` 必须 +1、`versionName` 与 `DouyinDL-APK/抖音下载_v{x}.apk` 文件名一致；签名口令见 `app/build.gradle.kts` 的 `signingConfigs`（不再复制进任何文档）
- 不改包名 / `applicationId` / 签名证书：换了签名老用户无法覆盖安装
- 不提交、也不手改 `app/build/`、`.gradle/`、`local.properties`、`research/*.json`

## 别做

- 不自动 `git commit` / `git push`；改完只提醒「可以提交了」
- 不动用户数据：手机上已保存的 `Pictures|Movies/抖音下载`、`C:\Users\Public\dltc\gradle-home`、`.gradle` 缓存
- 不一次改动跨 3 个以上源文件；一个假设一个改动
- 不「顺手优化」没有测试覆盖的核心路径：`WebViewParser` 的注入 / 回传双通道、`AwemeInfo` 的去水印挑选逻辑
- 不在 App 里新增「纯 HTTP 请求解析」的通路：已被实测封死，见 `docs/PITFALLS.md` 第 1 条
- 产品 / 视觉取舍（按钮位置、九宫格列数、提示文案语气）先问所有者

## 验证回路（缺一项就算没做完）

- 能跑构建：`scripts/check.ps1` 退出码 0，且第 4 步「源码/产物时间一致性」没有 WARN
- 能看日志：行为变化必须在 `adb logcat -s DYDL` 里有对应 `[阶段]` 行（`INIT`/`INJECT`/`HOOK`/`PARSE`/`IMG`/`VID`/`RESULT` 等，阶段常量见 `Diag.log` 调用点），不写"应该能行"
- 能真机复现：解析 / 下载链路改动必须 `adb install -r` 后在真机跑**一条图文 + 一条视频**真实链接
- 能量化：水印类结论要给「字段 + 抽帧或 MD5 比对」证据（做法见 `research/probe_frames.js`），不写"看起来干净了"
- 能回滚：一次一个假设、不跨多文件；大改动前提醒所有者先 commit 或开分支

## 完成标准

- `pwsh -File scripts/check.ps1` 退出码 0（含验签通过），APK 位于 `app/build/outputs/apk/release/app-release.apk`
- 改了解析 / 下载链路：真机一条图文 + 一条视频解析成功、相册里能打开
- 验证记录写进 `docs/TESTING.md`：怎么验证的、验证到什么程度、谁在哪台机器上验的
- 没验证的部分明确列出（例：「图文 `url_list` 无水印未实测」「未在 Android 9 以下复测」），不把推断写成事实
