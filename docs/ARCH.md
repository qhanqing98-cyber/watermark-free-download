# 架构导读

> 目标：先知道该改哪个文件，再动手。行号会漂，看类名和函数名。
>
> v1.3.0 起是多平台结构：**UI / 平台 / 下载**三层解耦，加新平台只动 `platform/` 与 `Platforms` 注册表。

## 分层

```
ui/           界面与流程编排（不认识任何平台细节）
  MainActivity      外壳：底部导航（解析/浏览/下载/设置）+ 四个常驻 Fragment（show/hide 保留状态）+ 分享意图分发
  HomeFragment      「解析」页：文本进 → Platforms → 逐条解析 → 列表 → 下载
  BrowserFragment   「浏览」页：首页常用网站 / 自定义网站 + 网页嗅探 + 底部一键下载 / 按标题勾选下载
  DownloadsFragment 「下载」页：当前队列 + 本轮下载记录（复制直链 / 清空记录 / 取消全部）
  SettingsFragment  「设置」页：检查更新 / 诊断模式与日志 / 清除浏览器数据 / 关于
  PostAdapter       一条作品一张卡片
  MediaAdapter      卡片内九宫格（保存中 / 已保存状态）
  DownloadTaskAdapter 下载页任务 / 记录卡片
  UpdateController  检查更新 → 弹窗 → 下载校验 → 调起安装（由 SettingsFragment 创建）
  ClipboardHelper   系统剪贴板读写薄封装
  BrowserSites      浏览器首页网站数据（内置 arrays.xml + 自定义 SharedPreferences JSON）
  SiteAdapter       浏览器首页网站网格适配器
  SettingsStore     应用设置（诊断模式开关，SharedPreferences）
  DownloadPermissions 下载前权限（存储 / 通知，解析页与浏览页共用）

platform/     平台接入层
  LinkResolver      接口：文本里有没有我的链接 + 短链跟随成 pageUrl
  PostParser        接口：ResolvedLink → MediaPost
  ParseEnv          宿主能力：WebView 容器 / 需要人工验证回调 / 进度回调
  Platforms         注册表 + resolveAll()（多链接、混合平台、去重）+ parseAll()
  douyin/           DouyinLinkResolver · DouyinWebParser（注入 hook）· DouyinDetail（JSON→模型）
  xhs/              XhsLinkResolver · XhsHtmlParser（纯 HTTP + WebView 兜底）· XhsNote（JSON→模型）
  wechat/           WechatLinkResolver · WechatParser（纯 HTTP）· WechatArticle（HTML→模型）
  weibo/            WeiboLinkResolver · WeiboParser（纯 HTTP，免 cookie）· WeiboStatus（JSON→模型）
  zhihu/            ZhihuLinkResolver · ZhihuParser（WebView 过 zse-ck 挑战）· ZhihuArticle（DOM 文本→模型）
  web/              WebSniffResolver（兜底，认领剩余链接）· WebSniffParser（隐藏 WebView 嗅探）· WebSniffer（采集器，浏览器共用）· WebSniff（URL 归类 / id）

model/        平台无关模型
  Platform          枚举：id / label / album（相册子目录）/ referer
  MediaItem         kind(IMAGE|VIDEO) + url + candidates + 尺寸
  MediaPost         platform + id + 标题 / 作者 / cover + items + rawJson
  MediaPost.isText  纯文本作品（知乎文章）：items 为空、正文在 desc

core/         基础设施
  Diag              三路日志（logcat / 环形缓冲 / 界面回调），阶段名大写
  Http              UA 常量（PC / mobile，**按平台取**）+ page / media 客户端 + getText / follow 公共请求
  PageJson          从 HTML 抠 `window.__INITIAL_STATE__`（括号配对 + 字符串状态机）
  Html              极简 HTML 工具：解实体 / 取属性（不引第三方解析库）
  Urls              从分享文案抠 URL
  AppInfo           当前安装包 versionName / versionCode
  WebViewUtil       evaluateJavascript 返回值反序列化 + WebView 安全销毁

download/
  Downloader        候选地址按序重试 + 实况 / HLS 调度；落盘交 GalleryWriter
  GalleryWriter     Content-Type 定扩展名 + 写 MediaStore（<album> 子目录）
  DownloadNaming    相册文件名规则（作者_作品id_序号）
  HlsDownloader     m3u8 → 最高码率变体 → 分片（AES-128 可解；fMP4/BYTERANGE 可拼）→ .ts 或 .mp4
  DownloadQueue     进程内下载队列（单例）：FIFO 一次一条、去重、取消、本轮计数；界面靠 Listener 同步状态
  DownloadService   前台服务（foregroundServiceType=dataSync）：通知栏「正在下载 x/y」+「取消下载」；队列空即停

update/
  Updater           检查更新：云服务器 update.json（首选）+ GitHub Releases（兜底）取版本号高者 → 下载 APK → 签名/版本号校验

App.kt        Coil ImageLoader：通过 Platform.refererForHost 注入平台 Referer
```

## 数据流

```
分享文案 ──Platforms.resolveAll──> List<ResolvedLink>(platform, id, pageUrl)
   │
   ▼
Platforms.parseAll 逐条：
   ├─ 抖音  DouyinWebParser：WebView(PC UA) 加载 /video/{id}
   │        → document-start 注入 HOOK_JS 劫持 XHR/fetch
   │        → 抖音自己算 a_bogus 发 detail 请求 → 捕获响应 → DouyinDetail.parse
   │        → 失败退 /note/{id}；验证页/8 秒无数据则展开网页，超时 30s→180s
   └─ 小红书 XhsHtmlParser：OkHttp(移动 UA) GET pageUrl（含 xsec_token）
            → PageJson.extractInitialState → XhsNote.parseState
            → 失败再用 WebView(移动 UA) 读 window.__INITIAL_STATE__ 兜底
   └─ 公众号 WechatParser：OkHttp(移动 UA) GET 文章页，按页面形态二选一
            A 图文文章：抠 js_content 区块 → <img> 的 data-src → /640 换 /0
            B 图片消息：抠 picture_page_info_list 数组 → 每项取 original_info 原图（弃 watermark_info）
            → WechatArticle.parse（无 WebView、无 cookie、无签名）
   └─ 知乎 ZhihuParser：WebView(PC UA) 加载 zhuanlan.zhihu.com/p/{id}
            → 403 zse-ck 挑战页由页面脚本自动放行 → evaluateJavascript 读 .Post-RichTextContainer.innerText
            → ZhihuArticle：标题 h1.Post-Title / 作者 .AuthorInfo-name / 正文全文 → items 为空，isText=true
   └─ 网页 WebSniffParser（兜底：前面平台都没认领的 http(s) 链接）：隐藏 WebView 打开页面
            → shouldInterceptRequest 记下 .m3u8 / .mp4 / .webm…（带页面 Referer）
            → 页面完成后 6s 收网（total 25s）→ MediaPost(items=VIDEO, hls 标记)
            → 下载时 m3u8 走 HlsDownloader 拼 .ts，直接文件走 Downloader.downloadOne
   └─ 微博 WeiboParser：GET m.weibo.cn/statuses/show?id={mblogid|mid}
            → 单条接口**免 cookie**；视频取 page_info.media_info.stream_url_hd
            → 图片取 pics[]（large → original → url 兼容顺序，未实测）
            → 万一要求登录态，再用访客票据换 cookie 重试（genvisitor → incarnate）
   │
   ▼
MediaPost ──> PostAdapter / MediaAdapter（Coil 预览，带 Referer）
   │
   ▼
Downloader ──> GalleryWriter ──> MediaStore：Pictures|Movies/<Platform.album>
```

## 平台差异（决定了为什么不能共用一条链路）

| | 抖音 | 小红书 | 公众号 | 微博 |
|---|---|---|---|---|
| 数据来源 | WebView 注入 hook，抓页面自己发的签名请求 | 页面 HTML 内嵌 `window.__INITIAL_STATE__`，纯 HTTP | 服务端渲染 HTML：图文取 `#js_content`，图集取 `picture_page_info_list` | `m.weibo.cn/statuses/show` 单条 JSON 接口 |
| UA | **PC**（移动 UA 拿不到 detail） | **移动端**（PC UA → 302 /login） | **任意正常 UA**（不带 → 「环境异常」） | 移动端 |
| 鉴权 | cookie + `a_bogus` 签名 | 分享链接里的 `xsec_token`（缺了就 404/sec） | 无 | **单条微博免 cookie**（列表/搜索才要登录） |
| 耗时 | 3–8 秒 | ~1 秒 | ~1 秒（HTML 4MB 量级） | ~1 秒 |
| 图片原图 | `url_list` 里的地址，参数原样保留 | `https://sns-img-bd.xhscdn.com/{fileId}` 重新拼 | 图文：`/640` → `/0`；图集：`original_info.cdn_url` | 路径段改写成 `/large/`（JSON 给的是 `mw2000`） |
| 视频 | `play_addr` 系，`download_addr` 带水印 | `media.stream.h264[].masterUrl`（已实测） | ❌ 不支持（腾讯视频 iframe） | `page_info.media_info.stream_url_hd`（带 Expires，需立即下载） |
| 实况 | — | `imageList[].livePhoto`（downloader 存 `_live`） | — | `live_photo_video_data[pid].usid` → 包装层（直连 .mov 403） |
| 人工验证 | 有（滑块），需展开网页 | 目前未见 | 无 | 无 |

**知乎**单独一列（v1.7.0，只出文本）：
- 数据来源：**必须 WebView**（纯 HTTP 全是 403 zse-ck 挑战页），页面放行后 `evaluateJavascript` 读 `.Post-RichTextContainer` 的 innerText
- 鉴权：**不用登录**（未登录桌面浏览器就能看全文）
- 产出：**没有媒体** → `items` 空、正文全文在 `desc`、`isText=true`；卡片显示 正文（默认收起 4 行）+「展开全文」+「复制全文」
- 耗时：5–15 秒（要等页面脚本解挑战 + DOM 渲染）
- 只认 `zhuanlan.zhihu.com/p/{id}`；回答页 / 个人主页不认

**通用网页视频**（v1.8.0，`platform/web/`，兜底）：
- 入口：`Platforms.resolveAll` 先让专属解析器认领 URL，剩下的才给 `Platform.WEB`
- 抓法：WebView `shouldInterceptRequest` + `onPageFinished` 的 JS 探针；只抓 m3u8 与 mp4 系，不抓 .ts 分片
- 下载：`MediaItem.hls` → `HlsDownloader` 拼 `.ts`（TS 分片）或 `.mp4`（fMP4）；`MediaItem.referer` = 页面地址（Downloader 优先用它）
- 已知抓不到：blob(MSE)、DRM、需要点播放才发请求的页面

## 关键设计取舍

1. **平台无关模型先行**：`MediaPost/MediaItem` 不含任何平台字段名，平台私有解析留在 `platform/<name>/` 的 JSON 映射文件里。
2. **两种解析引擎并存**：接口只有 `PostParser.parse()`，抖音用 WebView、小红书用 HTTP，UI 不关心。
3. **`ParseEnv` 而不是构造函数注入**：WebView 容器随界面生命周期变化，按次传入比持有更安全。
4. **候选地址列表**：`MediaItem.candidates` 让下载器自动重试（小红书 bd → qc → 页面 URL），比"多写几个 if"稳。
5. **原始数据入库到模型**：`MediaPost.rawJson` 供诊断面板「复制原始数据」，排查字段结构不用再改代码。

## 加新平台

见 `AGENTS.md`「加一个新平台（标准动作）」。一句话：加枚举 + 两个类 + 注册表两行 + manifest 域名，UI 不动。

## 入口速查

- 抖音换解析页面 / 超时 → `platform/douyin/DouyinWebParser.kt`
- 抖音去水印规则 → `platform/douyin/DouyinDetail.kt`
- 小红书取图 / 取视频 → `platform/xhs/XhsNote.kt`
- 小红书 HTTP 与兜底 → `platform/xhs/XhsHtmlParser.kt`
- 公众号取标题 / 图片 / 原图地址 → `platform/wechat/WechatArticle.kt`
- 平台分派 / 多链接 → `platform/Platforms.kt`
- 保存位置 / 扩展名 / 写相册 → `download/GalleryWriter.kt`
- 下载重试 / 实况 / HLS 调度 → `download/Downloader.kt`；文件名 → `download/DownloadNaming.kt`
- 界面 → `ui/MainActivity.kt`、`ui/PostAdapter.kt`、`ui/MediaAdapter.kt`、`ui/ClipboardHelper.kt`
- 检查更新 / 安装包校验 → `update/Updater.kt`（界面侧在 `ui/UpdateController.kt`）
