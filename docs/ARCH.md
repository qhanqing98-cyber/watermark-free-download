# 架构导读

> 目标：先知道该改哪个文件，再动手。行号会漂，看类名和函数名。

## 数据流（一条链接的一生）

```
分享文案 ──LinkParser.resolveAwemeId──> aweme_id
   │
   ▼
WebViewParser.parse(awemeId)
   ├─ 加载 https://www.douyin.com/video/{id}（PC UA）
   ├─ addDocumentStartJavaScript(HOOK_JS)：劫持 XHR / fetch
   ├─ 抖音页面自己算 a_bogus，请求 /aweme/v1/web/aweme/detail/
   ├─ hook 捕获响应 → DYBridge.onData()（主） / console.log('DYHOOK::')（兜底）
   ├─ 拿不到就退到 /note/{id}（图文）
   └─ 超时 / 识别到验证页 → onNeedVerify 回调，把 WebView 露出来给用户过滑块
   │
   ▼
AwemeInfo.parse(json) ──> AwemeInfo(images[], videoUrl, ...)
   │
   ▼
MainActivity.render() ──> ImageAdapter（Coil 预览，带 Referer）
   │
   ▼
Downloader.download() ──> MediaStore（Android 10+）/ 公共目录 + MediaScanner（≤9）
```

## 文件职责

| 文件 | 管什么 | 什么时候改 |
|---|---|---|
| `WebViewParser.kt` | ★ 核心。注入脚本 `HOOK_JS`、`PROBE_JS`、验证页识别 `VERIFY_KEYWORDS`、三档超时（30s / 8s 露出 / 180s）、双注入通道、双回传通道 | 抖音改接口路径、加风控、要抓别的请求 |
| `AwemeInfo.kt` | detail JSON → 模型。`parse()` 兼容 `aweme_detail` / `aweme_details[0]`；`pickClean()` 挑不带 `watermark=1` 的变体；`cleanImageUrl()` 故意什么都不做 | 水印 / 字段结构变化（先抓 `research/detail_sample.json` 对照） |
| `LinkParser.kt` | 正则抠 URL、短链 302 跟随、多种 id 模式（`/video/`、`/note/`、`modal_id`、`aweme_id`） | 抖音换分享链接格式 |
| `MainActivity.kt` | 流程编排、剪贴板 / `ACTION_SEND` / `ACTION_VIEW` 入口、诊断面板渲染、`ensureStorage` 权限 | 交互流程、状态文案 |
| `ImageAdapter.kt` | 九宫格，含「保存中 / 已保存」角标 | 预览卡片样式 |
| `Downloader.kt` | OkHttp 下载 + Referer，写 MediaStore 或公共目录，`ALBUM = "抖音下载"` | 保存路径 / 命名 / 格式 |
| `App.kt` | Coil `ImageLoaderFactory`，统一加 `Referer` + PC UA | 预览图 403 |
| `Diag.kt` | 全局日志：logcat（TAG `DYDL`）+ 8000 字符环形缓冲 + 界面 sink | 想加诊断阶段时（记得用大写阶段名） |

资源：`res/layout/activity_main.xml`（含隐藏的 `webHost`、`tvVerifyTip`、诊断区）、`res/values/strings.xml`（**所有**用户可见文案）。

## 关键设计取舍（为什么是现在这样）

1. **不自己造签名**：`a_bogus` 与 UA / webid / verifyFp / cookie 强绑定，复制 URL 重放返回 200 空体。让页面自己算，我们只旁观。
2. **document-start 注入**：必须早于页面任何脚本；`androidx.webkit` 的 `addDocumentStartJavaScript` 等价于 Playwright 的 `addInitScript`。
3. **不改写主文档 HTML**：合成 `WebResourceResponse` 会丢掉 `Set-Cookie` 等响应头 → 页面拿不到风控 cookie → 签不出有效签名。只在 `WebViewFeature.isFeatureSupported` 为 false 时才退化走这条路（`docStartSupported`）。
4. **双通道回传**：`DYBridge.onData()` 优先，`console.log('DYHOOK::')` 兜底；两条都断才判定失败。
5. **验证页自动露出**：识别到 `VERIFY_KEYWORDS` 或 8 秒无数据 → 展开 WebView + 黄条提示 + 等待延长到 180 秒；`CookieManager.flush()` 让验证长期有效。
6. **日志先于调试器**：没有单测、没有调试器可用，所以每个阶段都 `Diag.log`，靠 logcat 复现。

## 入口速查

- 想换解析目标页面 → `WebViewParser.parse()`
- 想改抓取的接口 → `HOOK_JS` 里的 `isDetail()`
- 想改超时 / 重试 → `PER_LOAD_TIMEOUT_MS`、`REVEAL_AFTER_MS`、`VERIFY_TIMEOUT_MS`
- 想去水印规则 → `AwemeInfo.parseDetail()` 里的 `play_addr` / `pickClean` 两段
- 想改保存位置 → `Downloader.ALBUM` 与 `saveViaMediaStore()`
