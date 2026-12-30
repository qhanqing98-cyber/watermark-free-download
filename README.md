# 无水印下载 · Android App

一个个人自用的多平台无水印下载工具：在手机上复制分享链接 → 回到 App 解析 → 一键保存到相册。  
支持 **抖音 / 小红书 / 微信公众号 / 微博** 的图文与视频，**知乎专栏**的标题与正文提取，以及**任意网页**的视频嗅探。

- 包名：`com.pcxx.douyindl`（沿用旧包名，可直接覆盖安装）
- 当前版本：**v2.3.4**
- 安装包：[DouyinDL-APK/无水印下载_v2.3.4.apk](DouyinDL-APK/无水印下载_v2.3.4.apk)
- 系统要求：Android 8.0+（minSdk 26）

---

## 功能特性

- **复制即解析**：启动自动读取剪贴板，支持一次粘贴多条链接、跨平台混合解析
- **分享直达**：在抖音 / 小红书里「分享 → 更多 → 无水印下载」直接解析
- **App 内浏览与嗅探**：内置小红书 / 抖音 / 哔哩哔哩入口（可自定义添加站点），自动嗅探页面里的 m3u8 / mp4，按视频标题勾选下载
- **底部四页签**：解析 · 浏览 · 下载 · 设置，切换时保留页面状态
- **下载队列**：单条串行下载、去重、取消全部、通知栏进度；下载页可查看本轮记录、复制直链
- **内置更新**：检查更新 → 展示更新说明 → 下载 APK → 校验包名 / 签名证书 / versionCode → 调起系统安装
- **黑色青绿主题**：Material 3 深色界面，统一视觉风格

---

## 支持平台

| 平台 | 图文 | 视频 | 实况照片 | 说明 |
|---|---|---|---|---|
| 抖音 | ✅ | ✅ | — | WebView 注入 hook，让页面自己计算 `a_bogus` 签名 |
| 小红书 | ✅ | ✅ | ✅ | 纯 HTTP 读页面内嵌 JSON，原图重新拼接 `xhscdn` 地址 |
| 微信公众号 | ✅ 图文文章 + ✅ 图片消息/图集 | ❌ | — | 纯 HTTP 解析服务端渲染 HTML，取原图 |
| 微博 | ✅ | ✅ | ✅ | 单条 status 接口，免 cookie；图片改写为 `/large/` |
| 知乎 | ✅ 专栏文章（仅标题 + 正文文本） | — | — | WebView 过 `zse-ck` 挑战后读 DOM |
| 通用网页 | — | ✅（尽力而为） | — | 隐藏 WebView 嗅探 m3u8 / mp4，m3u8 自动拼片 |

解析结果包含：标题、正文、作者昵称、头像、封面、全部原图 / 无水印视频直链。

---

## 使用方式

### 方式 A：复制链接（推荐）

1. 在抖音 / 小红书里打开作品 → 点「分享」→「复制链接」
2. 打开 App，自动读取剪贴板
3. 点「开始解析」→ 有几条链接就出几张卡片
4. 点「全部保存到相册」，或点单张只保存那一张

### 方式 B：分享直达

在抖音 / 小红书里「分享 → 更多」→ 选择「无水印下载」，App 自动打开并解析。

### 方式 C：App 内浏览网页嗅探

底部切到「浏览」→ 选择内置站点（小红书 / 抖音 / 哔哩哔哩）或点「＋ 添加网站」新建站点（长按自定义站点可删除）→ 打开网页播放视频 → 底部显示「已嗅探 N 个视频」→ 点「一键下载」或按标题勾选下载。

### 保存位置

| 平台 | 图片 | 视频 |
|---|---|---|
| 抖音 | `Pictures/抖音下载` | `Movies/抖音下载` |
| 小红书 | `Pictures/小红书下载` | `Movies/小红书下载` |
| 公众号 | `Pictures/公众号下载` | — |
| 微博 | `Pictures/微博下载` | `Movies/微博下载`（实况带 `_live` 后缀） |

知乎文章不保存媒体文件：卡片内直接展示正文（默认收起 4 行，可「展开全文」），点「复制全文」把标题 + 正文复制到剪贴板。

### 检查更新

设置页「检查更新」依次读取两个源的 `update.json`，取版本号更高的那个（任一源失败自动用另一个）：

1. 自建云服务器（首选）：`https://app.elis0.cloud:8443/releases/update.json`
2. GitHub Releases（兜底）：`qhanqing98-cyber/watermark-free-download`，`releases/latest/download/update.json`（不走 API）

流程：

- 有新版：弹窗显示更新说明与安装包大小 →「立即更新」下载 APK
- 下载完成：校验包名、签名证书、versionCode 后调起系统安装界面
- 首次安装需允许「安装未知应用」，授权返回 App 后自动继续安装
- 无新版：提示「已是最新版本」

---

## 技术原理

### 抖音：WebView 注入，让页面自己算签名

抖音 web 端 detail 接口需要 `a_bogus` 签名，且签名与浏览器环境（UA / webid / verifyFp / cookie）绑定，纯 HTTP 重放会返回空体。  
因此以 PC UA 加载 `www.douyin.com/video/{id}`，在 document-start 注入 hook 劫持 XHR / fetch，捕获页面自己发出的签名请求响应再解析。遇到滑块验证会自动展开网页让用户操作。

去水印规则：视频只取 `play_addr` 系，永不使用 `download_addr`；图片不修改 `tplv` 签名参数，只挑不带 `watermark=1` 的变体。

### 小红书：纯 HTTP 读取内嵌数据

笔记页 HTML 内嵌 `window.__INITIAL_STATE__`，完整 note 就在其中。两个前提：

- 必须使用**移动端 UA**（PC UA 会被 302 到 `/login`）
- 必须**保留 `xsec_token`**（去掉会 302 到 `/404/sec_…`）

原图用 `https://sns-img-bd.xhscdn.com/{fileId}` 重新拼接，比页面里的压缩版大 3 倍。失败时再用 WebView 读 `__INITIAL_STATE__` 兜底。

### 微信公众号：纯 HTTP 解析服务端 HTML

- **图文文章**：正文在 `#js_content`，图片真地址在 `data-src`，把路径段 `/640` 换成 `/0` 即原图
- **图片消息 / 图集**：解析 `picture_page_info_list`，只取 `original_info.cdn_url`；`watermark_info` 是带「公众号·xxx」水印的版本，永久禁用
- 必须携带正常 UA，否则会被判「环境异常」；文章内视频是腾讯视频 iframe，暂不支持

### 微博：单条 status 接口，免 cookie

调用 `https://m.weibo.cn/statuses/show?id={mblogid|mid}` 获取单条数据：

- 视频取 `page_info.media_info.stream_url_hd`（地址带 `Expires`，解析后需立即下载）
- 图片把路径段改写为 `/large/` 获取原图（JSON 给的 `large.url` 实际指向 `mw2000`）
- 实况照片通过 `video.weibo.com/media/play?livephoto=…` 包装层获取

⚠️ 部分账号开启了平台水印，水印已烧在上传的原图里，更换地址无法去除；不带水印的账号不受影响。

### 知乎：WebView 过挑战，只取文本

只支持专栏文章 `zhuanlan.zhihu.com/p/{id}`。纯 HTTP 会返回 403 挑战页，需用 WebView 加载并由页面脚本自动通过 `zse-ck` 挑战，再读取 `.Post-RichTextContainer` 的 `innerText`。无需登录，只输出标题与正文文本，不提取文章图片。

### 通用网页视频嗅探

兜底平台：平台专属解析器先认领 URL，剩余 http(s) 链接进入通用嗅探。隐藏 WebView 打开页面，通过 `shouldInterceptRequest` 记录请求，并在页面加载完成后用 JS 探针补充采集；只抓取 `.m3u8` 与 `.mp4 / .m4v / .mov / .webm / .flv / .mkv`。下载时 m3u8 走 HLS 合并（AES-128 可解，fMP4 / BYTERANGE 支持，`SAMPLE-AES` 不支持）。

---

## 项目结构

```
AGENTS.md            协作者 / AI 硬规则（改代码前先读）
README.md            项目说明（本文件）
docs/
  ARCH.md            架构导读：分层、数据流、平台差异
  PITFALLS.md        38 条已踩过的坑，每条带「怎么验证」
  TESTING.md         验证记录与未验证清单
scripts/
  check.ps1          构建 + 产物校验 + 验签 + 版本号
  release.ps1        发版：构建 → 生成 update.json → push → GitHub Release
research/            抓取探针（Playwright / Node），复现结论用
DouyinDL/            Android 源码（Kotlin 单模块）
  app/src/main/java/com/pcxx/douyindl/
    ui/              MainActivity（底部导航外壳）· HomeFragment · BrowserFragment · DownloadsFragment · SettingsFragment 等
    platform/        Platforms 注册表 · douyin / xhs / wechat / weibo / zhihu / web
    model/           Platform · MediaPost · MediaItem
    core/            Diag · Http · PageJson · Html · Urls · AppInfo · WebViewUtil
    download/        Downloader · GalleryWriter · DownloadNaming · HlsDownloader · DownloadQueue · DownloadService
    update/          Updater（检查更新 + 下载 + 签名校验）
DouyinDL-APK/        交付给手机的安装包
```

---

## 重新构建

本机工具链固定在纯英文路径（用户目录含中文会让 AGP 拒绝构建，项目已用 `android.overridePathCheck=true` 放开）：

```
JDK 17      C:\Users\Public\dltc\jdk\jdk-17.0.2
Android SDK C:\Users\Public\dltc\sdk          (android-35 + build-tools 34.0.0)
Gradle 8.7  C:\Users\Public\dltc\gradle\gradle-8.7
依赖缓存    C:\Users\Public\dltc\gradle-home
```

一条命令（推荐）：

```powershell
pwsh -File scripts/check.ps1            # 构建 + 校验 + 验签，退出码 0 = 通过
pwsh -File scripts/check.ps1 -Publish   # 额外复制到 DouyinDL-APK/无水印下载_v<版本>.apk
```

手敲等价命令（**没有 gradle wrapper**）：

```powershell
cd DouyinDL
$env:JAVA_HOME='C:\Users\Public\dltc\jdk\jdk-17.0.2'
$env:ANDROID_HOME='C:\Users\Public\dltc\sdk'
$env:GRADLE_USER_HOME='C:\Users\Public\dltc\gradle-home'
C:\Users\Public\dltc\gradle\gradle-8.7\bin\gradle.bat assembleRelease
```

产物：`DouyinDL/app/build/outputs/apk/release/app-release.apk`

---

## 已知限制

1. **公众号文章视频不支持**：腾讯视频 iframe 需要另一套解析通道，图文部分正常
2. **依赖平台网页端**：平台改接口或加强风控时，需要更新对应解析代码
3. **解析耗时**：抖音首次解析约 3–8 秒，小红书约 1 秒，公众号文章 HTML 约 4 MB 首次稍久
4. **人类检测**：抖音偶发滑块验证，会自动展开网页并延长等待至 3 分钟；验证一次后 cookie 落盘
5. **小红书实况照片**：导出为静态图 + 动态部分，相册内能否按实况播放未单独验证
6. **微博水印**：账号自带平台水印无法去除，不带水印的账号不受影响
7. **HLS 加密**：AES-128 可解；`SAMPLE-AES`（逐样本加密 / DRM）不支持，日志会写明原因
8. **知乎只支持专栏文章**：回答页 / 个人主页不认，仅输出文本，不提取图片
9. **需要网络**：无离线能力

---

## 免责声明

本项目仅用于个人学习与备份公开内容，请勿用于商业用途或传播他人作品。请遵守各平台用户协议及相关法律法规。
