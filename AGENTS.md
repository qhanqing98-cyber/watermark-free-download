# AGENTS.md

**多平台无水印下载** Android App（Kotlin 单模块，包名 `com.pcxx.douyindl`）。个人自用：手机复制分享链接 → 解析 → 存相册。目前支持 **抖音**（WebView 注入 hook 骗页面自己算签名）、**小红书**（纯 HTTP 读页面内嵌 JSON）、**微信公众号**（纯 HTTP 解析服务端渲染的 HTML，含图文文章与图片消息/图集）、**微博**（纯 HTTP 调单条 status 接口，免 cookie）、**知乎**（只支持专栏文章，WebView 过 zse-ck 挑战后读 DOM 取正文，只出文本不出媒体）、**通用网页**（兜底：任意网页链接 → 隐藏 WebView `shouldInterceptRequest` 嗅探 m3u8/mp4，m3u8 自己拼 .ts）。仓库根下 `research/` 是抓取探针，`DouyinDL/` 是源码，`DouyinDL-APK/` 是交付给手机的安装包。

## 改代码前先读

- `docs/PITFALLS.md`：38 条已踩过的坑（a_bogus、Set-Cookie、tplv 签名、`watermark=1`、小红书 UA / `xsec_token`、公众号 `/640`→`/0` 与图集三份地址、明文流量策略、微博 `/large/` 改写与实况包装层、检查更新的签名校验、知乎 zse-ck 挑战、通用网页嗅探与 HLS 拼片、SAMPLE-AES 不支持…），每条都写了「怎么验证」。
- `docs/ARCH.md`：分层结构、每个文件管什么、加新平台要改哪几处。
- `README.md`：对外说明与已支持平台。

## 构建与验证（照抄能跑，不要写"见文档"）

- 一条命令跑完全部：`pwsh -File scripts/check.ps1`（自动设环境变量 → `assembleRelease` → 校验 APK 存在、比源码新、v2 签名有效；增量约 30 秒，退出码 0 = 通过）
- 发布到交付目录：`pwsh -File scripts/check.ps1 -Publish`（复制成 `DouyinDL-APK/无水印下载_v<versionName>.apk`）
- 手敲等价命令（**无 gradle wrapper，没有 `./gradlew`**）：在 `DouyinDL/` 下先设 `JAVA_HOME=C:\Users\Public\dltc\jdk\jdk-17.0.2`、`ANDROID_HOME` 与 `ANDROID_SDK_ROOT=C:\Users\Public\dltc\sdk`、`GRADLE_USER_HOME=C:\Users\Public\dltc\gradle-home`，再跑 `C:\Users\Public\dltc\gradle\gradle-8.7\bin\gradle.bat assembleRelease`
- 单测：**当前零测试**。要补 `app/src/test/` 用例必须同时加 junit 依赖——先问所有者
- 纯逻辑验证（解析规则 / JSON 提取）：`node research/xhs_verify_kotlin_logic.js` 等探针，用真实页面样本跑等价算法
- 真机验收：`C:\Users\Public\dltc\sdk\platform-tools\adb.exe install -r <apk>`，抖音 / 小红书 / 公众号 / 微博 / 知乎各跑一条真实链接
- 运行时日志：`adb logcat -s DYDL`，或 App 内「诊断模式」面板（同一份 `Diag` 环形缓冲）。阶段名：`LINK`/`HTTP`/`INIT`/`INJECT`/`HOOK`/`PARSE`/`IMG`/`VID`/`RESULT`/`VERIFY`/`TIMEOUT`/`FALLBACK`/`PAGE`/`DL`/`UPDATE`/`ERROR`
- 构建产物：`DouyinDL/app/build/outputs/apk/release/app-release.apk`

## 硬约束（不许破坏）

- 依赖政策：不新增三方依赖；确需新增先问所有者（现有清单见 `app/build.gradle.kts`，注 `androidx.webkit` 是 document-start 注入的前提）
- 平台 / 版本边界：minSdk 26、compileSdk & targetSdk 35、build-tools 34.0.0、JDK 17、Kotlin 1.9.24、AGP 8.6.1、Gradle 8.7；升级 AGP / Gradle / webkit 前先问
- `DouyinDL/gradle.properties` 的 `android.overridePathCheck=true` 不能删：工作区路径含中文，删了 AGP 直接拒绝构建
- **UA 按平台取，不要统一**（`core/Http.kt`）：抖音详情页必须 PC UA；小红书笔记页必须**移动端 UA**，PC UA / 无 UA 会被 302 到 `/login`
- 小红书必须**保留 `xsec_token`**：`ResolvedLink.pageUrl` 原样使用短链跳转后的地址，去掉会 302 到 `/404/sec_…`
- 抖音注入时机：必须 `WebViewCompat.addDocumentStartJavaScript`（document-start）。**不得**改成「改写主文档 HTML」当主通道——合成 `WebResourceResponse` 会丢 `Set-Cookie`，签不出 `a_bogus`，detail 返回空体（`shouldInterceptRequest` 改写只作兜底）
- 去水印规则（抖音）：视频候选只放 `play_addr` 系，**永不使用 `download_addr`**；图片不许改写 URL 里的 `tplv` 参数（`x-signature` 对完整路径签名，改了必 403），只用 `pickClean()` 挑不带 `watermark=1` 的变体
- 去水印规则（小红书）：原图用 `https://sns-img-bd.xhscdn.com/{fileId}` 重新拼，**不许把 `!h5_1080jpg` 这类后缀从原 URL 上删掉**（会 403）
- 去水印规则（公众号·图文文章）：图片真地址在 `data-src`（`src` 是懒加载占位）；原图 = 把路径段 `/640` 换成 `/0`；
  只在 `id="js_content"` 到 `rich_media_area_extra` 之间找 `<img>`，并跳过非 `qpic.cn` 域名的小图
- 去水印规则（公众号·图片消息/图集）：没有 `js_content` 时走 `picture_page_info_list`（JS 对象字面量，**不是 JSON**，
  用 `Html.splitTopLevelObjects` 切条目）；每项**只能取 `original_info.cdn_url`**（`show_original: true` 时），
  `cdn_url` 只作兜底，**`watermark_info.cdn_url` 是带「公众号·xxx」水印版，永久禁用**；跳过 `is_qr_code: '1'`；
  地址里的 `\x26amp;` 要用 `Html.unescapeJs` 还原成 `&`
- 公众号**必须带正常 UA**（不带会被判「环境异常」，页面里没有 `js_content`）；这条链路没有 WebView 兜底，别加
- **网络明文策略**：`network_security_config.xml` 是 `cleartextTrafficPermitted="false"`，优先级高于 manifest 的
  `usesCleartextTraffic`。任何 http 地址在真机都会被拦，所以媒体 URL 一律过 `core/Urls.preferHttps()`；
  公众号图集原图、头像、小红书 `imageList[].url`、微博 `pics`/视频地址本身都是 http
- 去水印规则（微博）：只走**单条 status 接口** `m.weibo.cn/statuses/show?id={mblogid|mid}`（**免 cookie，实测**）；
  视频取 `page_info.media_info.stream_url_hd`（地址带 `Expires`，**解析完必须立即下载**）；
  图片：JSON 的 `pics[].large.url` 其实指向 `mw2000`，**必须把路径段改写成 `/large/`**（2000×3056 → 3681×5624），
  `mw2000`/`bmiddle`/`orj360` 留作候选；
  实况：`live_photo_video_data[pid].usid` → `video.weibo.com/media/play?livephoto=<encoded .mov>`，
  **直连 `.mov` 是 403**，映射没覆盖的图用 `live_photo[]` 富余条目按顺序补
- 微博水印：账号开启平台水印时**水印烧在上传原图里**（`mw2000` 与 `/large/` 都带，`/original/` 与 `/large/` 同一文件），
  换地址去不掉，**不要**为此改逻辑；只有不带水印的账号才是干净的
- 微博**不要**去抓列表 / 搜索接口（`container/getIndex`、`mymblog`）：它们要登录态，访客 cookie 也没用
- 所有媒体请求（Coil 预览、OkHttp 下载）必须带平台 `Referer`（`Platform.referer`），否则抖音 CDN 403
- `@JavascriptInterface` 回调必须先 `main.post {}` 切回主线程；WebView 用完必须 `stopLoading` + `removeView` + `destroy`
- 用户可见文案一律进 `res/values/strings.xml`，不在 Kotlin 里硬编码中文
- 发版：`versionCode` 必须 +1、`versionName` 与 `DouyinDL-APK/无水印下载_v{x}.apk` 文件名一致；签名口令见 `app/build.gradle.kts` 的 `signingConfigs`（不再复制进任何文档）
- 不改包名 / `applicationId` / 签名证书：换了签名老用户无法覆盖安装
- 不提交、也不手改 `app/build/`、`.gradle/`、`local.properties`、`research/*.json`、`research/*.html`

## 检查更新（update/Updater）

- 两个来源（`Updater.UPDATE_SOURCES` 按顺序请求，**都成功时比 versionCode 取更高的那个**，全部失败才抛错）：
  1. **自建云服务器（首选）**：`https://app.elis0.cloud:8443/releases/update.json`（`CLOUD_UPDATE_URL`，自己的主机，随时可发，不依赖 GitHub 连通性）
  2. **GitHub Releases（兜底）**：`https://github.com/qhanqing98-cyber/watermark-free-download/releases/latest/download/update.json`（最新 release 的 `update.json` 附件，**不用 `api.github.com`**：未登录 60 次/小时/IP，实测被共享出口打光过 → 403，且国内常不通）
- `update.json` 字段：`versionCode` / `versionName` / `url` / `size` / `notes`；有 `versionCode` 就先比它，没有才退回比 `versionName` 数字段
- 改更新源地址改 `update/Updater.kt` 的 `CLOUD_UPDATE_URL` / `UPDATE_SOURCES`；两个源写入 `update.json` 的格式必须一致（`parseUpdateJson` 同一套字段）
- 下载到 `getExternalFilesDir("apk")`，**必须先过 `verifyApk`**：包名一致 + 签名证书字节一致（API 28+ `GET_SIGNING_CERTIFICATES`，26/27 退 `GET_SIGNATURES`）+ versionCode 更高，任一不过直接丢弃
- 安装：`REQUEST_INSTALL_PACKAGES` 权限；`canRequestPackageInstalls()` 为 false 时跳 `ACTION_MANAGE_UNKNOWN_APP_SOURCES`，`onResume` 里回来接着装；FileProvider authority `${applicationId}.fileprovider`，`res/xml/file_paths.xml` 写 `external-files-path path="apk/"`
- 发新版本：改 `versionCode` +1 / `versionName` → commit → `pwsh -File scripts/release.ps1 -Notes "更新说明"`（内部：`check.ps1 -Publish` → 生成 update.json → `git push` → 建 release `v{versionName}` → 上传 `watermark-free-download_v{versionName}.apk` + `update.json` → 不带 token 回读核对）
- **GitHub 附件名只能是 ASCII**：中文名实测被抹成 `_v1.6.0.apk`，所以 APK 附件用 `watermark-free-download_v{ver}.apk`，`update.json` 固定名
- 诊断阶段名 `UPDATE`（检查 / 下载 / 校验 / 调起安装）

## 知乎（platform/zhihu/）

- 只支持**专栏文章** `https://zhuanlan.zhihu.com/p/{id}`；回答页 `www.zhihu.com/question/…/answer/…` 不认（没验过 DOM）
- **纯 HTTP 一律 403**（650 字节挑战页：`<meta id="zh-zse-ck">` + `static.zhihu.com/zse-ck/v4/…js`；换 UA / 全套浏览器头 / `api/v4/articles/{id}` / `m.zhihu.com/article/{id}` 都不行）→ **必须 WebView**（JS 开，UA_PC）
- **不用登录**：桌面浏览器未登录就能拿全文（页面显示「登录/注册」）——别为此加登录态逻辑
- 正文取值：`document.querySelector('.Post-RichTextContainer').innerText`；标题 `h1.Post-Title`；作者 `.AuthorInfo-name`（桌面浏览器实测）
- 403 时 `onPageFinished` 也会触发（只是挑战页）→ 取不到就隔 1.2s 再取，每 4 次 `reload()`；12s 还没拿到就 `onNeedVerify` 把网页露出来并把超时拉到 150s
- 知乎**只有文本**：`MediaPost.items` 为空、正文放 `desc`（`MediaPost.isText` = items 空且 desc 非空）；卡片走 `PostAdapter.bindText`：正文默认收起 4 行 + 「展开全文」+ 「复制全文」（标题 + 正文进剪贴板）
- `desc` 不是「摘要」是全文（上万字）；`headline` 用 `title`
- 不存文件（用户选的）：只有剪贴板

## 通用网页视频嗅探（platform/web + download/HlsDownloader）

- 兜底平台 `Platform.WEB("web","网页","网页下载", referer="")`。`Platforms.resolveAll` 里**平台专属解析器先认领 URL，剩下的 http(s) 链接**才进 `WebSniffResolver`——别把它放到普通循环里，否则抖音等链接会被吞
- 抓法（`WebSniffParser` / `WebSniffer`）：隐藏 WebView（UA_MOBILE）打开页面 → `shouldInterceptRequest` 记 URL（后台线程，用 ConcurrentHashMap）；`onPageFinished` 再 `evaluateJavascript` 问 `<video>/<source>` + `performance` 资源；页面完成后 6s 收网、总超时 25s。采集逻辑在 `WebSniffer`，与 App 内浏览页（`ui/BrowserFragment`）共用；浏览器底部「一键下载」把捕获地址打包成 `Platform.WEB` 的 `MediaPost` 交给 `DownloadQueue`；嗅探列表按视频标题（按 `<video>` 元素就近抓标题 > 页面标题 > 文件名 > 域名）展示，不直接给用户看链接；`PROBE_JS` 的 `fromNearby` 会过滤播放器控件文案（如「添加至稍后再看」「清屏」「连播」「倍速」等短句），并剥掉抖音精选卡片行首的「时长 点赞数」与行尾的「@作者 · 日期」，标题优先取带 `#` 话题或较长的描述行——别把过滤去掉，否则会退化成按钮文字
- 只有 `.m3u8`（`hls=true`）与 `.mp4/.m4v/.mov/.webm/.flv/.mkv` 算视频；`.ts` 分片、图片、`blob:`、`data:` 一律不抓
- Referer：`MediaItem.referer`（页面地址）。`Downloader.downloadOne` 用 `item.referer.ifBlank { platform.referer }`，空就不加该头
- 下载：`Downloader.download` 看到 `item.hls` → `downloadHls` → `HlsDownloader.fetchToTemp`（master 选最高 BANDWIDTH → 逐片 → AES-128 可解）→ 返回 `Output(file, ext, mime)`：TS 分片存 `.ts`/`video/mp2t`，**fMP4（`#EXT-X-MAP`）存 `.mp4`/`video/mp4`**；**`#EXT-X-BYTERANGE` 发 Range，回 200 就本地切片** → 删临时文件
- `HlsDownloader` 遇到 `SAMPLE-AES`（逐样本加密 / DRM）或 AES-128 缺 key URI → 返回 null（日志写明），**不要**硬解也**不要**假装成功；fMP4（`#EXT-X-MAP`）已支持，不再是「不支持」
- 剪贴板自动读取**没加**通用链接（只认已知平台域名），通用网页要手动粘贴
- 验证：`node research/web_sniff_probe.js`（kindOf 用例 + 公开 TS 测试流 master→变体→分片→0x47）

## 下载队列 / 后台（download/DownloadQueue + DownloadService）

- `DownloadQueue`（object）：`pending` 队列 + 一条 `runLoop` 工人协程，**一次只下一条**；`Task.key = "platform:postId#index"`（带平台前缀，避免跨平台同 id 冲突）；`enqueue` 去重（返回 0 → 界面 toast「正在下载中」）；`cancelAll` 清排队 + `DownloadCalls.cancelAll()` + `worker.cancel()`
- 界面不再自己起下载协程：`HomeFragment.startDownload → DownloadQueue.enqueue(...)`；`DownloadQueue` 支持多监听（`addListener/removeListener`），回调任务状态（RUNNING/DONE/FAILED/CANCELLED）→ 解析页九宫格 + 状态行，同时驱动下载页队列与 `history()`（本轮最多 50 条，仅内存）
- `DownloadService` 前台服务（`foregroundServiceType="dataSync"`，manifest 要 `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_DATA_SYNC` + `POST_NOTIFICATIONS`）：队列活跃时 `start`，通知栏进度 + `ACTION_CANCEL` → `cancelAll()`；队列空 `stop`；`refresh()` 刷新通知
- Android 13+ 首次下载请求 `POST_NOTIFICATIONS`（拒绝不影响下载，只是没通知）
- **不持久化**：进程被杀队列即丢，没有断点续传（别写成「支持后台续传」）

## 加一个新平台（标准动作）

1. `model/Platform.kt` 加枚举项（id / label / album / referer）
2. `platform/<name>/` 下写 `XxxLinkResolver`（[LinkResolver]）与 `XxxParser`（[PostParser]）
3. `platform/Platforms.kt` 的 `resolvers` / `parsers` 各加一行
4. `AndroidManifest.xml` 的 VIEW intent-filter 加域名
5. UI 层不动。优先考虑「纯 HTTP 能拿到数据吗」，拿不到再学抖音走 WebView 注入

## 别做

- 不自动 `git commit` / `git push`；改完只提醒「可以提交了」
- 不动用户数据：手机上已保存的 `Pictures|Movies/抖音下载|小红书下载|公众号下载|微博下载`、`C:\Users\Public\dltc\gradle-home`、`.gradle` 缓存
- 不一次改动跨 3 个以上源文件；一个假设一个改动（整体重构除外，需所有者明确同意）
- 不「顺手优化」没有测试覆盖的核心路径：抖音的注入 / 回传双通道、`DouyinDetail` / `XhsNote` 的去水印挑选逻辑
- 不在 App 里新增「抖音纯 HTTP 请求解析」的通路：已实测封死，见 `docs/PITFALLS.md` 第 1 条
- 产品 / 视觉取舍（App 名、按钮位置、九宫格列数、提示文案语气）先问所有者

## 验证回路（缺一项就算没做完）

- 能跑构建：`scripts/check.ps1` 退出码 0，且第 4 步「源码/产物时间一致性」没有 WARN
- 能看日志：行为变化必须在 `adb logcat -s DYDL` 里有对应 `[阶段]` 行，不写"应该能行"
- 能真机复现：解析 / 下载链路改动必须 `adb install -r` 后在真机跑真实链接——**改哪个平台就验哪个平台**（抖音、小红书、公众号、微博、知乎各一条；通用网页嗅探另找一条真实带视频的网页）
- 能量化：水印类结论要给「字段 + 抽帧或 MD5 比对」证据（做法见 `research/probe_frames.js`），不写"看起来干净了"
- 能回滚：一次一个假设、不跨多文件；大改动前提醒所有者先 commit 或开分支

## 完成标准

- `pwsh -File scripts/check.ps1` 退出码 0（含验签通过），APK 位于 `app/build/outputs/apk/release/app-release.apk`
- 改了解析 / 下载链路：真机跑通对应平台的一条真实链接、相册里能打开
- 验证记录写进 `docs/TESTING.md`：怎么验证的、验证到什么程度、谁在哪台机器上验的
- 没验证的部分明确列出（例：「微博账号自带水印无法去除」「公众号视频不支持」「小红书视频字段没留样本」「实况在相册里能否按实况播放未验」「未在 Android 9 以下复测」），不把推断写成事实
