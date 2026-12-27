# 无水印下载 · Android App

把**抖音 / 小红书 / 微信公众号 / 微博**里的图文、视频无水印内容存到手机相册；知乎专栏文章可提取标题 + 正文文本一键复制。复制分享链接 → 打开 App → 解析 → 保存，全程不需要电脑。

- 包名 `com.pcxx.douyindl`（沿用旧名，可覆盖安装旧版）
- 当前版本 **v2.3.0**（黑色青绿主题 + 底部功能栏 + 下载中心 + 嗅探标题展示）；安装包：`DouyinDL-APK/无水印下载_v2.3.0.apk`

---

## 一、怎么用

**方式 A：复制链接（推荐）**

1. 在抖音 / 小红书里打开作品 → 点「分享」→「复制链接」
2. 打开本 App，启动时会**自动读取剪贴板**
3. 点「开始解析」→ 有几条链接就出几张卡片（**支持一次粘贴多条，两个平台混着也行**）
4. 点卡片上的「全部保存到相册」，或点单张只存那一张

**方式 B：分享直达**：在抖音 / 小红书里「分享 → 更多」→ 选「无水印下载」，App 自动打开并解析。

**方式 C：App 内浏览网页嗅探**：底部功能栏切到「浏览」（或解析页点「浏览网页（嗅探视频）」）→ 首页有常用网站网格
（哔哩哔哩 / 腾讯视频 / 爱奇艺 / 优酷 / 芒果TV / 西瓜视频 / 微博 / 小红书 / 抖音 / 快手 / 知乎 / 搜狐视频），也可点
「＋ 添加网站」新建自己的站点（长按自定义站点可删除）→ 打开网页播放视频 → 底部显示「已嗅探 N 个视频」→ 点「一键下载」
把全部地址存到相册（点「已嗅探 N 个视频」可按视频标题勾选其中几条再下）。嗅探跨页面累计，可点「清空」重来；下载进度在
「下载」页与通知栏查看。

**底部功能栏**：解析（粘贴 / 分享解析下载）· 浏览（网页嗅探）· 下载（当前队列 + 本轮记录，可取消 / 复制直链 / 清空记录）·
设置（检查更新、诊断模式与日志、清除浏览器缓存与自定义网站、关于）。

**检查更新**：标题栏右上角「检查更新」→ 读 GitHub Releases 最新版本的 `update.json`（`qhanqing98-cyber/watermark-free-download`，地址 `releases/latest/download/update.json`，不走 API）
→ 有新版弹窗显示更新说明 →「立即更新」下载 APK → 校验包名 / 签名证书 / versionCode 后调起系统安装界面
（首次需在设置里允许「安装未知应用」，返回 App 会自动继续安装）。没新版会提示「已是最新版本」。
当前版本号显示在标题下方副标题末尾。

**保存位置**

| 平台 | 图片 | 视频 |
|---|---|---|
| 抖音 | `Pictures/抖音下载` | `Movies/抖音下载` |
| 小红书 | `Pictures/小红书下载` | `Movies/小红书下载` |
| 公众号 | `Pictures/公众号下载` | — |
| 微博 | `Pictures/微博下载` | `Movies/微博下载`（实况动态也在这里，名带 `_live`） |

知乎文章不出媒体：正文在卡片里直接显示（默认收起 4 行，点「展开全文」看全部），点「复制全文」把「标题 + 正文」复制到剪贴板。

## 二、支持情况

| 平台 | 图文 | 视频 | 实况照片 |
|---|---|---|---|
| 抖音 | ✅ | ✅ | — |
| 小红书 | ✅ 真机实测通过 | ✅ 真机实测通过 | ✅ 真机实测通过 |
| 微信公众号 | ✅ 图文文章 + ✅ 图片消息（图集，取原图，真机实测通过） | ❌ 暂不支持 | — |
| 微博 | ✅ 多图实测通过（原图改用 `/large/`） | ✅（视频字段已实测） | ✅ 实况照片（另存 `_live.mp4`） |
| 知乎 | ✅ 专栏文章（只出标题 + 正文文本，图片不提取） | — | — |
| 网页（通用） | — | ✅ 任意网页：隐藏 WebView 嗅探 m3u8 / mp4；也支持 App 内浏览网页后一键下载（尽力而为） | — |

解析出来的内容：标题、正文、作者昵称、头像、封面、全部原图 / 无水印视频直链。

## 三、技术原理（两个平台是两条完全不同的路）

**抖音：WebView 内拦截（纯 HTTP 已被封死）**

抖音 web 端 detail 接口要 `a_bogus` 签名，且签名与浏览器环境（UA / webid / verifyFp / cookie）绑定，
复制 URL 重放返回 200 空体。所以思路是「不自己造签名，让抖音自己算」：
WebView 以 PC UA 加载 `www.douyin.com/video/{id}` → document-start 注入 hook 劫持 XHR/fetch →
页面自己发签名请求 → hook 捕获响应 → 解析。失败退 `/note/{id}`；遇到滑块验证自动展开网页让用户操作。

**小红书：纯 HTTP（页面里就有数据）**

笔记页 HTML 内嵌 `window.__INITIAL_STATE__`，里面有完整 note。只要两个前提：
**移动端 UA**（PC UA 会被 302 到 `/login`）+ **保留分享链接里的 `xsec_token`**（去掉会 302 到 `/404/sec_…`）。
原图地址用 `https://sns-img-bd.xhscdn.com/{fileId}` 重新拼，比页面里的 `!h5_1080jpg` 压缩版大 3 倍。
不成功时再用 WebView 读 `__INITIAL_STATE__` 兜底。

**微信公众号：纯 HTTP（两种情况都支持）**

① **图文文章**：页面是服务端渲染好的 HTML，标题在 `var msg_title`、公众号名在 `var nickname`、
正文在 `<div id="js_content">`，图片真地址在 `data-src`（`src` 只是懒加载占位），
把图片 URL 末尾的尺寸段 `/640` 换成 `/0` 就是原图（1080→1280 宽）。

② **图片消息（图集）**：页面里没有 `js_content`，图片在 `picture_page_info_list` 里。
每个条目有三份地址，只取 `original_info`（原图、无水印）：
`cdn_url` 是展示图（比原图小 35%），`watermark_info` 带「公众号·xxx」水印，一律不用。

唯一前提是**必须带一个正常 UA**，不带会被判「环境异常」。
文章里的视频是腾讯视频 iframe，**当前不支持**。

**微博：纯 HTTP，连 cookie 都不用**

单条微博接口 `https://m.weibo.cn/statuses/show?id={mblogid|mid}` **不需要任何 cookie**
（列表 / 搜索接口才要登录，那条路不走）。视频地址在 `page_info.media_info.stream_url_hd`。
图片要注意：JSON 里的 `pics[].large.url` 其实指向 `mw2000`（2000×3056），
把路径段换成 `/large/` 才是原图（3681×5624）；实况照片的动态部分在
`live_photo_video_data[pid].usid`，直连 `.mov` 会 403，必须走 `video.weibo.com/media/play?livephoto=…` 包装层。

⚠️ **微博图片水印**：部分账号（如明星号）开启了平台水印，水印**烧在上传的原图里**，
`mw2000` 与 `/large/` 都带、`/original/` 与 `/large/` 是同一份文件，换任何地址都去不掉。
这是内容级水印，和抖音 `download_addr` 同类；不带水印的账号则取到的原图本身是干净的。

设计细节、平台差异对照表、加新平台的标准动作见 `docs/ARCH.md`；踩过的坑见 `docs/PITFALLS.md`。

## 四、项目结构

```
AGENTS.md            给 AI / 协作者的硬规则（改代码前先读）
docs/ARCH.md         架构导读：分层、数据流、平台差异
docs/PITFALLS.md     38 条已踩过的坑，每条带「怎么验证」
docs/TESTING.md      验证记录（含未验证清单）
scripts/check.ps1    一条命令：构建 + 产物校验 + 验签 + 版本号
scripts/release.ps1  发版：构建 → 生成 update.json → push → 建 GitHub Release → 上传 APK + update.json
research/            抓取探针（Playwright / Node），复现结论用
DouyinDL/            源码（Kotlin 单模块）
  app/src/main/java/com/pcxx/douyindl/
    ui/          MainActivity（底部导航外壳）· HomeFragment · BrowserFragment · DownloadsFragment · SettingsFragment · 各类 Adapter / 辅助
    platform/    Platforms（注册表）· douyin/ · xhs/ · wechat/ · weibo/ · zhihu/ · web/（WebSniffer 共用采集器）
    model/       Platform · MediaPost · MediaItem
    core/        Diag · Http · PageJson · Html · Urls · AppInfo · WebViewUtil
    download/    Downloader · GalleryWriter · DownloadNaming · HlsDownloader · DownloadQueue · DownloadService
    update/      Updater（GitHub Releases 检查更新 + 下载 + 签名校验）
DouyinDL-APK/        交付给手机的安装包
```

## 五、重新构建

本机工具链固定在纯英文路径（用户目录含中文会让 AGP 拒绝构建，项目里已用
`android.overridePathCheck=true` 放开）：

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

## 六、已知限制

1. **公众号文章里的视频不支持**：那是腾讯视频 iframe，需要另一套解析通道；图文部分正常。
2. **依赖平台网页端**：抖音改 detail 接口或加强风控、小红书改页面结构、公众号改模板时，需要更新对应的
   `platform/{douyin,xhs,wechat}` 解析代码。
3. **抖音首次解析稍慢**（3–8 秒）；小红书约 1 秒；公众号文章 HTML 有 4MB 量级，首次稍久。
4. **人类检测**：抖音偶尔弹安全验证，会自动展开网页并延长等待到 3 分钟；验证一次后 cookie 落盘。
5. **小红书实况照片**：导出的是「静态图 + 动态部分地址」，动态部分能否在相册里按实况播放未单独验证。
6. **微博水印**：账号若开启平台图片水印（明星号常见），水印已烧进原图，本工具无法去除；不带水印的账号不受影响。
7. **HLS 加密**：AES-128 可解；`SAMPLE-AES`（逐样本加密 / DRM）不支持——日志会写原因，保存会报失败；fMP4（`#EXT-X-MAP`）与 BYTERANGE 已支持。
8. **知乎只支持专栏文章**（`zhuanlan.zhihu.com/p/{id}`）：回答页 / 个人主页不认；只出文本，不提取文章里的图片；纯 HTTP 会被 zse-ck 挑战拦（403），走 WebView 自动过挑战。
9. 需要网络，无离线能力；仅限个人学习与备份公开内容，请勿用于商业用途或传播他人作品。
