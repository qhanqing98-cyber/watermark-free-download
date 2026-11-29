# 已踩过的坑

> 每条都写清「怎么验证」，能验证才算结论。新坑请追加，别改历史条目。
> 标注「实测」= 本机跑过、有证据；标注「推断」= 未验证的规律猜测。

## 1. 别再造「纯 HTTP 请求解析」——已被封死（实测，2026-09）

`iesdouyin.com/share/video/{id}` 只回「抱歉出错了」；`_ROUTER_DATA` 里没有 `aweme_detail`；
`web/api/v2/aweme/iteminfo` 返回 200 但空体；`iesdouyin` detail 接口 403 blocked。
唯一可用的是 **PC 详情页 `www.douyin.com/video/{id}` + 真机 WebView 内拦截**。

- 怎么验证：`research/probe_douyin*.js`（Playwright，需 `playwright-core` + 本地 chromium），逐个 URL 打印状态码与 body 长度；body 长度 0 就是被封。

## 2. 复制 detail URL 重放 → 200 但空体（实测）

`a_bogus` 签名与浏览器环境（UA / webid / verifyFp / cookie）强绑定，换环境即失效。

- 怎么验证：拿到一条有效的 detail URL，用 OkHttp / curl 原样重放，看 body 是否为 0 字节；再在同一个 WebView 里发，看是否有数据。

## 3. 改写主文档 HTML 会丢 `Set-Cookie`（实测，本项目的关键教训）

用 `shouldInterceptRequest` + 合成 `WebResourceResponse` 注入 `<script>`，响应头里没有 `Set-Cookie`，
页面拿不到风控 cookie → 签不出有效 `a_bogus` → detail 请求返回空体。**只作兜底通道**。

- 怎么验证：`adb logcat -s DYDL` 看 `[INIT] document-start 注入支持 = ?`；为 false 时看是否出现 `[FALLBACK] 走 HTML 改写通道` 且随后 `[FALLBACK]` 又退回、`[TIMEOUT] 未拿到 detail 数据`。

## 4. 图片 URL 改写 `tplv` 参数 → 403（实测）

`douyinpic` CDN 的 `x-signature` 是对完整路径签名的，把 `~tplv-xxx:q75.webp` 换成别的参数会签名失配。

- 怎么验证：取同一张图的两个变体 URL，改参数后直接 GET，对比 HTTP 状态；403 即证实。所以 `cleanImageUrl()` 故意什么都不做。

## 5. URL 带 `watermark=1` 就是带水印版本（实测）

同一个 JSON 里交叉印证：`video.download_addr.url_list` 前两条是干净直链，**第三条**带 `watermark=1`。

- 怎么验证：在 `research/detail_sample.json` 里 grep `watermark=1`，看它出现在哪个字段的第几项。

## 6. `video.download_addr` 带水印（实测，抽帧比对）

同一条视频两个地址各下前 6MB、抽同一帧：`play_addr` 画面干净，`download_addr` 左上角有「抖音 logo + 抖音号 + 昵称」。所以候选列表只放 `play_addr` 系。

- 怎么验证：`node research/probe_frames.js`（或手工 `ffmpeg -ss 1 -i a.mp4 -frames:v 1 f.png` 后看图）。**水印类结论一律要给抽帧证据，别靠肉眼扫一遍视频。**

## 7. UA 不影响返回内容，只有 Referer 影响（实测）

同一 URL 用 PC UA / Android UA 各下 1MB，MD5 完全一致；**不带 Referer 才 403**。

- 怎么验证：两次下载取 MD5 比对；再去掉 `Referer` 头看状态码。

## 8. 老接口 `aweme/v1/play/?video_id=...` 无效（实测）

302 之后指向的文件和 `play_addr` 是同一个文件，换不出无水印版本。

- 怎么验证：`curl -sIL` 看最终 Location，和 `play_addr` 比对。

## 9. `@JavascriptInterface` 回调在 JavaBridge 线程（实测，已修）

直接在那里改 `settled` / `lastDelivered` 会跨线程可见性问题，表现为偶发「数据到了但界面不动」。

- 怎么验证：在 `onData` 里打印 `Thread.currentThread().name`，应为 `JavaBridge`；改法必须是 `main.post { deliver(json) }`。

## 10. WebView 忘记销毁会泄漏（实测，已修）

解析异常路径上如果不 `stopLoading` + `removeView` + `destroy`，反复解析会累积 WebView 实例。

- 怎么验证：连续解析 5 次，看 `adb shell dumpsys meminfo com.pcxx.douyindl` 里 `WebView` 相关 PSS 是否单调上涨。

## 11. 中文路径 + AGP：删了 `overridePathCheck` 就构建不了（实测）

工作区是 `D:\桌面\dypicture`，用户目录含中文。`gradle.properties` 的 `android.overridePathCheck=true` 是硬需求（会有 experimental WARNING，属正常）。

- 怎么验证：临时注释掉后跑 `assembleRelease`，能看到 AGP 的路径检查报错。

## 12. 切目录后用 `/d/...` 路径会变 `\d\...`（实测）

Git Bash 风格路径在切到别的目录后被 Java 解析成 `\d\桌面\...`，apksigner / aapt2 报找不到文件。

- 怎么验证：`scripts/check.ps1` 全程用原生 Windows 路径（`D:\...`）并 `Push-Location` 到项目目录，不依赖 cwd 之外的相对路径。

## 13. 没有 gradle wrapper，环境变量必须显式设（实测）

仓库里没有 `gradlew`，`JAVA_HOME` 默认是空的 → 会用到系统里别的 JDK。

- 怎么验证：`scripts/check.ps1` 第 1 步会打印 `JAVA_HOME`；Gradle 8.7 的 `--version` 输出里 `JVM: 17.0.2`。

## 14. 抖音会弹「人类检测 / 安全验证」（实测）

出现滑块时若还不展开网页，用户只能看到一直转圈。已实现：识别 `VERIFY_KEYWORDS` 或超过 `REVEAL_AFTER_MS`(8s) 无数据 → 回调 `onNeedVerify` 展开 WebView + 黄条提示 + 超时延长到 180s + `CookieManager.flush()`。

- 怎么验证：`adb logcat -s DYDL` 里出现 `[VERIFY] 需要人工验证（…）`，且界面上 `webHost` 与 `tvVerifyTip` 可见。

## 15. 图文与视频走同一个接口，只有字段不同（实测）

两者都是 `/aweme/v1/web/aweme/detail/`，图文多一个 `images[]`、`aweme_type=68`。**图文 `url_list` 不带水印这一条已于 2026-11-29 由所有者真机实测确认**（v1.2.0 的取图顺序修正有效），记录见 `docs/TESTING.md`。

- 怎么验证：拿一条真实图文链接 → App 里开诊断模式「复制原始数据」→ 比对 `images[].url_list` 与 `download_url_list` 的实际下载结果；样本存 `research/` 前记得先看 `.gitignore`（`research/*.json` 不入库）。
