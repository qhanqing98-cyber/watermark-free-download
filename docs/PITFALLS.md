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

---

## 16. 小红书：PC UA 会被带到登录页，页面里没有笔记数据（实测，2026-11）

同一短链 `https://xhslink.cn/o/8ze4kOA2k0d`：

| UA | 结果 |
|---|---|
| Android Chrome（移动） | 200，HTML 80KB，`__INITIAL_STATE__` 里有完整 note（8 张图） |
| iOS Safari（移动） | 200，同上 |
| Windows Chrome（PC） | 200，但最终 URL 变成 `/login?redirectPath=…`，state 里只有 `login/feed/layout`，**没有 noteData** |
| 不带 UA（OkHttp 默认） | 同 PC |

- 怎么验证：`node research/xhs_probe_ua.js`，四种 UA 各跑一次打印 `note` 是否为 NULL。
- 代码位置：`core/Http.kt` 的 `UA_MOBILE` 与 `platform/xhs/XhsHtmlParser.kt` 的抓取头。

## 17. 小红书：`xsec_token` 是硬门槛，去掉就 404/sec（实测）

`/discovery/item/{id}?xsec_token=…` 能打开；把 query 去掉换成 `/explore/{id}`，会 302 到
`https://www.xiaohongshu.com/404/sec_xxxx?source=xhs_sec_server&ori…`，页面里没有 noteData。

- 怎么验证：`node research/xhs_probe_verify2.js` 最后一段（`[no-token /explore]` 打印 `note: NULL`）。
- 代码位置：`XhsLinkResolver.resolve()` 用短链 302 后的**完整 URL** 作为 `pageUrl`，不要重新拼。

## 18. 小红书：原图要用 fileId 重新拼，别删 `!` 后缀（实测）

`imageList[].url` 形如 `http://sns-webpic-qc.xhscdn.com/<时间戳>/<hash>/<fileId>!h5_1080jpg`。

| 做法 | 结果 |
|---|---|
| 原样用 `!h5_1080jpg` 地址 | 200，279KB，1080×1706（压缩版） |
| **把 `!…` 后缀删掉** | **403** |
| `https://sns-img-bd.xhscdn.com/{fileId}` | 200，**816KB**，1392×1876（= 笔记记录的原始宽高） |
| `https://sns-img-qc.xhscdn.com/{fileId}`、`https://ci.xiaohongshu.com/{fileId}` | 200，同尺寸同大小 |

图片下载**不需要 Referer**；8 张批量下载 8/8 成功、合计 2.74MB。原图本身无平台水印
（样本里画面上的「by WLOP / https://wlop.hotcom」是画师自己的署名，不是平台叠加的）。

- 怎么验证：`node research/xhs_probe_img.js`（各变体状态码 + JPEG 头里的宽高 + 字节数）、`node research/xhs_probe_verify2.js`（批量）。
- 代码位置：`platform/xhs/XhsNote.kt` 的 `HOST_ORIGIN` 与 candidates 顺序。

## 19. 小红书：短链有两个域名；视频 / 实况照片字段（已真机实测可用）

- 分享短链有 `xhslink.com` 与 `xhslink.cn` 两个域名（iOS 版 App 给的是 `.cn`），两个都要认，
  漏一个会「静默失败」（解析不出 id 而不是报错）。顺带：`xiaohongshu.com` 还有 `/explore/`、
  `/discovery/item/`、`/item/`、`/note/` 四种笔记路径。
- **视频笔记与实况照片已由所有者真机实测可用**（2026-11-29，见 `docs/TESTING.md`）：
  `XhsNote` 里取 `video.media.stream.h264[].masterUrl`（按 avgBitrate 降序）、
  `consumer.originVideoKey` 作为候选，`imageList[].livePhoto + stream.h264[0].masterUrl` 取动态部分。
  ⚠️ 但**没有留样本**：这两条链路的原始 JSON 未入库，日后失效要重新抓，别指望历史样本。
- 怎么验证：`node research/xhs_fetch.js <分享链接>` 打印 `hasVideo`、`video` 结构与 `livePhoto`。

---

## 20. 公众号：不带 UA 会被判「环境异常」（实测，2026-11）

同一条 `https://mp.weixin.qq.com/s/…`：

| UA | 结果 |
|---|---|
| Windows Chrome | 200，4.0MB HTML，`id="js_content"` 存在，24 张图 |
| Android Chrome | 200，同 |
| 微信内置 UA（MicroMessenger/8.0.47） | 200，同 |
| **不带 UA**（fetch 默认） | 200 但只有 18KB，**没有 js_content**，页面是「环境异常」提示 |

也就是说：公众号**不需要 cookie、不需要签名、不需要跟随短链**，但必须带一个像样的 UA。
代码里统一用 `Http.UA_MOBILE`。

- 怎么验证：`node research/wx_probe1.js`，四种 UA 各打印 `js_content` 是否存在与 `verify` 标记。

## 21. 公众号：图片在 `data-src`，原图要把路径段 `/640` 换成 `/0`（实测）

正文 `<img>` 长这样：

```html
<img data-src="https://mmbiz.qpic.cn/sz_mmbiz_jpg/xxx/640?wx_fmt=jpeg"
     data-ratio="1.4898148" data-w="1080" class="rich_pages wxw-img">
```

- `src` 是懒加载占位，**真地址只在 `data-src`**（正文里 24 张图全是 data-src，无 src）
- 地址末尾的 `/640` 是尺寸档位：
  | 做法 | 结果（同一张图） |
  |---|---|
  | 原样 `/640?wx_fmt=jpeg` | 1080×811，120KB |
  | **`/640` → `/0`** | **1280×961，158KB**（更大更清晰） |
  | 去掉 query | 同 `/640` |
- 批量实测：24/24 都能用 `/0` 取到，22/24 尺寸变大，合计 5.53MB
- 图片下载**不需要 Referer**
- 正文边界：从 `id="js_content"` 到 `rich_media_area_extra`。**别在整个页面里捞 `<img>`**——
  整页 34 个 img，正文只有 24 个，其余是二维码 / 头像；还要跳过非 `qpic.cn` 域名的表情小图
- `data-w` × `data-ratio` 可以算出原图高度，用来给下载器兜底

- 怎么验证：`node research/wx_probe_img.js`（变体对比）、`node research/wx_probe_batch.js`（24 张批量）、
  `node research/wx_verify_kotlin_logic.js`（复刻 Kotlin 逻辑跑同一份 HTML）
- 代码位置：`platform/wechat/WechatArticle.kt` 的 `toOriginal()` 与 `IMG_TAG` 循环

## 22. 公众号：视频暂不支持（未实现，不是推断的「已支持」）

公众号文章里的视频是 `mpvideo` / `v.qq.com` iframe（腾讯视频托管），需要另外一套解析与下载通道；
本次测试文章是纯图文（正文 `<iframe>` 数量 0）。**当前代码只处理图文，遇到视频文章只会拿到图片。**
要支持的话，先拿一条带视频的文章链接用探针把 iframe 结构打出来，再动手。

## 23. 公众号有两种页面形态：图文文章 vs 图片消息（图集），后者有三份图片地址（实测，2026-11）

> 2026-11-29 已真机验收通过：图集可解析、可下载、无水印（见 `docs/TESTING.md`）。

只看 `id="js_content"` 会把「图片消息」当成坏页面直接判失败（v1.4.0 的真实 bug）。

| 形态 | 判定 | 数据在哪 |
|---|---|---|
| 图文文章 | 有 `id="js_content"` | 正文 `<img data-src>`，原图 = `/640` → `/0` |
| **图片消息（图集）** | **没有** `js_content`，但有 `picture_page_info_list: [` | JS 对象字面量数组（`width: '2560' * 1`，键不带引号，**不是 JSON**） |

图集里每张图有 **三份** 地址，抽帧看图实测：

| 字段 | 实测（同一条目） | 结论 |
|---|---|---|
| `cdn_url` | 2560×5540 / 1.17MB | 展示图，无水印，但比原图小 35% |
| **`original_info.cdn_url`** | **3463×7495 / 1.66MB** | ✅ 原图，**无水印**（需 `show_original: true`） |
| `watermark_info.cdn_url` | 2560×5540 / 1.16MB | ❌ 右下角「公众号·木砚心」，**禁用** |

其他要点：
- 图集页标题只能从 `<meta property="og:title">` 取（没有 `var msg_title`）；公众号名在 `nick_name: '…'`，头像在 `round_head_img`
- 图集原图地址里有 JS 转义 + HTML 实体：`\x26amp;`，要还原成 `&` 才能下载
- 图集也有 `is_qr_code: '1'` 的二维码图，必须跳过
- 批量实测 4/4 原图可取（1.66 / 2.21 / 12.79 / 11.61 MB）

- 怎么验证：`node research/wx_probe_fail.js`（形态判定 + 变量探针）、
  `node research/wx_probe_album.js`（三份地址下载比对）、`node research/wx_verify_album_logic.js`（复刻 Kotlin 逻辑跑两种形态）
- 代码位置：`platform/wechat/WechatArticle.kt` 的 `parseContentImages()` / `parseAlbumImages()`

## 24. 公众号「图片消息」的正文条数被 `slice(0, 20)` 截断过（注意）

页面里既有 `cgiDataNew.picture_page_info_list`（完整）也有 `window.picture_page_info_list = (…).slice(0, 20)`
（展示用，最多 20 条）。解析要取**前者**（源码里第一次出现的 `picture_page_info_list: [`），
否则超过 20 张的图集会少图。当前实现取第一次出现的位置，符合要求。

## 25. Android 9+ 禁明文流量：`network_security_config` 会盖掉 manifest 的 `usesCleartextTraffic`（实测）

本项目 `res/xml/network_security_config.xml` 的 base-config 是 `cleartextTrafficPermitted="false"`，
**它比 manifest 里的 `android:usesCleartextTraffic="true"` 优先级更高**，所以 http 地址在真机上会被直接拦掉
（OkHttp 报 `CLEARTEXT communication to … not permitted`）。

踩到的具体地方：
- 公众号图集原图：`http://320.wxapp.tc.qq.com/320/20304/stodownload?…`（**http**）
- 公众号头像 `round_head_img`、小红书 `imageList[].url`（都是 http）

处理：统一用 `core/Urls.kt` 的 `preferHttps()` 把 http 升级成 https。
实测这些域名都支持 https（同一 URL 改协议后 200、内容一致：公众号原图 1.66MB image/jpg、头像 image/png）。

- 怎么验证：`node research/wx_probe_https.js`（同一地址 http / https 各下载一次比状态码与大小）
- 代码位置：`Urls.preferHttps`、`WechatArticle.https()`、`Downloader.download()` 的 attempts 升级

> 顺带说明为什么不能在 Node 探针阶段发现：Node 的 fetch 不执行 Android 的明文策略，
> 只有真机 / 模拟器才会拦。所以「探针通过」不能替代真机验证——这条就是例子。
> （2026-11-29 真机验收：图集下载成功，反证 `preferHttps()` 生效。）

## 26. 微博：单条 status 接口不需要 cookie，但列表 / 搜索接口要登录（实测，2026-11）

| 接口 | 无 cookie | 带访客 cookie |
|---|---|---|
| `GET https://m.weibo.cn/statuses/show?id={mblogid\|mid}` | ✅ `{"ok":1,"data":{…}}` | ✅ |
| `GET https://weibo.com/ajax/statuses/show?id=…` | ❌ `{"ok":-100,"url":"…/login.php"}` | ✅ |
| `GET https://m.weibo.cn/api/container/getIndex?containerid=102803` | ❌ `ok:-100` | ❌ 仍 `ok:-100` |
| `GET https://weibo.com/ajax/side/hotSearch` | ✅ 可用（只给热搜词，不给具体微博） | ✅ |
| `GET https://weibo.com/ajax/statuses/mymblog?uid=…` | ❌ 403 | ❌ 403 |

结论：**只要用户给的是具体微博链接，纯 HTTP 就够了**，不用登录、不用 cookie、不用 WebView。
抓时间线 / 搜索才需要登录态（访客 cookie 也不行），别往那个方向做。

- 怎么验证：`node research/wb_probe9.js`（同一 id 带/不带 cookie 各请求一次，看 `ok` 与长度）
- 代码位置：`platform/weibo/WeiboParser.kt` 的 `fetch()`

## 27. 微博：视频地址在 `page_info.media_info`，且是**带 Expires 的签名地址**（实测）

一条视频微博（人民日报）的实测结构：

```
page_info.type = 11
page_info.object_type = "video"
page_info.media_info.stream_url_hd = https://f.video.weibocdn.com/o0/xxx.mp4?label=mp4_hd&template=852x480.25.0&…&Expires=1796040923&ssig=…
page_info.media_info.stream_url    = 同目录的低清版本
```

- 优先 `stream_url_hd`，退 `stream_url`；`page_info.urls` 里还可能分档（`mp4_720p_mp4` 等），
  值既可能是字符串也可能是带 `url` 的对象
- ★ 地址带 `Expires` / `ssig`，**解析完立刻下载**，隔一段时间就失效
- 文本 `text` 里有 `<a>` 等标签，要剥标签 + 解实体（`Html.decode`）

- 怎么验证：`node research/wb_probe10.js`（打印 `page_info` / `media_info` 全字段）
- 代码位置：`platform/weibo/WeiboStatus.kt` 的 `videoOf()`

## 28. 微博：多图 `pics[]` 的字段顺序**未实测**（当前按兼容顺序兜底）

公开渠道拿不到多图样本（列表/搜索都要登录，热搜只给一条视频微博），所以图片字段没实测。
当前实现按 `large.url` → `original.url` → `largest` → `bmiddle` → `url` 的顺序取首选，
其余作为候选依次重试；同时兼容 `pic_infos`（以 pic_id 为键的对象表）、`mix_media_info.items[]`（图 + 视频混合）、
`retweeted_status`（本体没媒体时取转发内容）。

- 怎么验证：拿一条多图微博 → App 里解析 → 看 `[IMG] 微博：图片 N 张`，打开「复制原始数据」比对
  `pics[]` 实际有哪些字段；若首选分辨率不是原图，改 `itemFromPic()` 的 key 顺序即可
- 代码位置：`platform/weibo/WeiboStatus.kt` 的 `itemFromPic()`
- 逻辑自测：`node research/wb_verify_kotlin_logic.js`（真实视频样本 + 合成的多图/混合/转发样本）

## 29. 微博：`pics[].large.url` 其实不是原图；部分账号的水印烧在原图里（实测，2026-11-30）

同一条微博（鞠婧祎，9 图实况）同一张图的不同尺寸档位实测：

| 地址 | 尺寸 | 大小 | 水印 |
|---|---|---|---|
| JSON 里 `pics[].large.url`（实为 `mw2000`） | 2000×3056 | 1.3MB | ❌ 右下角「微博 @昵称」 |
| **把路径段换成 `/large/`** | **3681×5624** | **11.4MB** | ❌ 同样的水印 |
| `/original/` | 3681×5624 | 11.4MB | ❌ 与 `/large/` **字节完全相同** |

结论两条：
1. **原图要自己改写路径段**：`https://wx1.sinaimg.cn/mw2000/{pid}.jpg` → `https://wx1.sinaimg.cn/large/{pid}.jpg`。
   直接用 JSON 给的 `large.url` 会拿到 `mw2000`（少一半像素）。见 `WeiboStatus.toOriginalImage()`。
2. **这条微博的水印去不掉**：两个尺寸档位都带、`/original/` 与 `/large/` 是同一份文件 →
   说明水印是**上传时烧进原图**的（账号开了「图片水印」），不是 CDN 按尺寸叠加的。
   和抖音 `download_addr` 属于同一类「内容级水印」，换地址无效。

- 怎么验证：`node research/wb_probe_imgvar.js`（7 个档位逐个下载打印尺寸/大小），再肉眼比对 `research/wb_var_0.jpg`（mw2000）与 `research/wb_var_2.jpg`（original）
- 代码位置：`WeiboStatus.toOriginalImage()` + `itemFromPic()`

## 30. 微博实况（live photo）：用 `live_photo_video_data[pid].usid` 拼包装地址，直连 .mov 是 403（实测）

一条实况微博的结构（字段名和直觉不一样）：

```jsonc
"pics": [ { "pid": "0040jbad...02", "large": {...} }, ... ],   // 9 张
"live_photo_video_data": { "0040jbad...02": { "usid": "002OdgO8jx08CBeLygkv0h0411000FeK0k01",
                                              "usid_hd": "000zPkYRjx08CBeLE24o0h0411001FXi0k01" } }, // 7 个 pid
"live_photo": [ "https://video.weibo.com/media/play?livephoto=https%3A%2F%2Flivephoto.us.sinaimg.cn%2Fxxx.mov" ]  // 8 条
```

- **直连** `https://livephoto.us.sinaimg.cn/{usid}.mov` → **403**
- 必须走包装层：`https://video.weibo.com/media/play?livephoto=<URLEncoder(上面的 .mov 地址)>`
  → 200，`video/mp4` 或 `application/octet-stream`，内容是 `ftyp` 容器（155KB~401KB）
- `live_photo_video_data` 只覆盖 7/9 个 pid，且 `live_photo[]` 里的 usid 与映射表**完全不重合**；
  实现里把「没被映射用掉」的数组条目按顺序补给缺动态部分的图（实测补上后 9/9 都有实况）
- 只存静态帧就是「实况只有一帧」这个现象；现在 `MediaItem.liveUrl` 会被 `Downloader` 额外存成 `<名字>_live.mp4`

- 怎么验证：`node research/wb_probe_live3.js`（映射表逐个拼地址下载）、`node research/wb_verify_live_logic.js`（复刻 Kotlin 逻辑 + 实网抽查）
- 代码位置：`WeiboStatus.buildLiveMap()` / `leftoverLiveUrls()` / `liveWrapper()`，`Downloader.download()` 末尾的实况分支

## 31. 检查更新：GitHub API 有未登录配额；附件名只能 ASCII；安装包必须自己验签名

- 最初用 `GET https://api.github.com/repos/qhanqing98-cyber/watermark-free-download/releases/latest`：
  公开仓库确实免 token，但**未登录 60 次/小时/IP**——实测共享出口打光后直接 `403 rate limit exceeded`
  （`x-ratelimit-remaining: 0`），且 `api.github.com` 国内常不通。→ 改用 **release 附件稳定地址**：
  `https://github.com/qhanqing98-cyber/watermark-free-download/releases/latest/download/update.json`
  （302 到 objects.githubusercontent.com，OkHttp 自动跟随；无配额；`update.json` 由 `scripts/release.ps1` 每次发版上传）
- `update.json`：`{versionCode, versionName, url, size, notes}`；`hasUpdate` 优先比 `versionCode`，没有才比 `versionName` 数字段
- **GitHub 附件名只能 ASCII**：上传 `无水印下载_v1.6.0.apk` 被抹成 `_v1.6.0.apk`（中文整段消失），
  改叫 `watermark-free-download_v{ver}.apk` 才正常；`update.json` 是固定名
- 下载后**必须**校验再交给安装器：`getPackageArchiveInfo(path, GET_SIGNING_CERTIFICATES)` →
  `signingInfo.apkContentsSigners[0]` 与当前应用字节比对；API 28 以下没有 `signingInfo`，用 `GET_SIGNATURES` / `signatures`；
  同时 `longVersionCode`（<28 用 `versionCode`）必须比当前高、包名必须相同
- Android 8+ 装 APK：manifest 要 `REQUEST_INSTALL_PACKAGES`；`canRequestPackageInstalls()` 为 false 时
  直接 `ACTION_VIEW` 会静默失败 → 跳 `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES`（`package:xxx`），`onResume` 回来再装
- FileProvider 用 `androidx.core` 自带的（不用加依赖）；`authorities` 要写 `${applicationId}.fileprovider`
  （debug 带 `applicationIdSuffix=.debug`，不能写死包名）；`res/xml/file_paths.xml` 的 `<external-files-path path="apk/">`
  对应 `getExternalFilesDir(null)/apk`
- GitHub 国内可达性：电脑上（走本机代理 `127.0.0.1:7895`）实测 200；**手机端未验证**

- 怎么验证：`pwsh -File scripts/release.ps1 -Notes "..."`（发版 + 回读核对）、`node research/upd_verify.js`（版本比较用例 + 不带 token 读 update.json + 下载 APK 比对大小/PK 头）、`Get-FileHash` 比下载回来的 APK 与本地发布包 SHA-256
- 代码位置：`update/Updater.kt`、`MainActivity.checkUpdate() / downloadUpdate() / installApk()`、`AndroidManifest.xml` 的 provider、`scripts/release.ps1`

## 32. 知乎专栏文章：纯 HTTP 一律 403（zse-ck 挑战页，不是登录墙），只能 WebView 读 DOM

- 直连 `GET https://zhuanlan.zhihu.com/p/{id}` → **403**，响应只有 ~650 字节：
  `<meta id="zh-zse-ck" content="…">` + `<script src="https://static.zhihu.com/zse-ck/v4/{hash}.js">` 的挑战页
  （同时 `Set-Cookie: _xsrf=…`）。**不是登录墙**——桌面浏览器未登录（页面右上角「登录/注册」）就能看全文（实测 2026-12）
- 试过都不行（全部 403）：桌面 / 移动 / 微信 / 百度 / Googlebot UA、带全套浏览器头（Accept-Language / Referer / sec-ch-ua）、
  `www.zhihu.com/api/v4/articles/{id}?include=content`、`api.zhihu.com/articles/{id}`、`zhuanlan.zhihu.com/api/articles/{id}`、
  `m.zhihu.com/article/{id}`（301 回 www.zhihu.com 首页）
- 做法：**WebView（JS 开，UA_PC）加载文章页**，页面自己的 zse-ck 脚本算出 cookie 后放行 → 等 DOM 出现正文 →
  `evaluateJavascript` 的 `document.querySelector('.Post-RichTextContainer').innerText`（标题 `h1.Post-Title`，作者 `.AuthorInfo-name`）
- **403 时 `onPageFinished` 也会触发**（拿到的只是挑战页，此时取不到 `.Post-RichTextContainer`）→ 取不到就每 1.2s 再取、
  每 4 次 `reload()` 一次；12s 还没拿到就 `onNeedVerify` 把网页露出来、总超时拉到 150s（和抖音验证页一个套路）
- 知乎只有**文本**：`items` 空、全文放 `desc`，`MediaPost.isText`；卡片 `PostAdapter.bindText`（收起 4 行 / 展开 / 复制全文）
- 只认 `zhuanlan.zhihu.com/p/{id}`；`www.zhihu.com/question/{qid}/answer/{aid}` 回答页 DOM 不同，没验过 → 不认

- 怎么验证：`node research/zh_probe.js`（id 提取用例 + 实网 403 挑战页证据 + 本地正文样本段落数）、
  浏览器未登录打开文章页检查选择器（`.Post-RichTextContainer` / `h1.Post-Title` / `.AuthorInfo-name`）
- 代码位置：`platform/zhihu/ZhihuLinkResolver.kt` · `ZhihuParser.kt` · `ZhihuArticle.kt`，`ui/PostAdapter.kt` 的 `bindText`，`MainActivity.copyPostText()`

## 33. 通用网页视频嗅探：WebView `shouldInterceptRequest` 抓 m3u8 / mp4；m3u8 要自己拼分片

- 入口：`Platforms.resolveAll` 里平台专属解析器先认领 URL，**剩下的 http(s) 链接**才进 `Platform.WEB`
  （`WebSniffResolver` + `WebSniffParser`）——所以抖音 / 小红书 / 公众号 / 微博 / 知乎的链接不会被通用嗅探吞掉
- 抓法：隐藏 WebView（UA_MOBILE，JS / DOM storage 开）打开页面，`shouldInterceptRequest` 看每个请求的 URL（后台线程回调）：
  - `.m3u8`（含 query 里带 `.m3u8` 的）→ `hls=true`；`.mp4/.m4v/.mov/.webm/.flv/.mkv` → 直接文件
  - **`.ts` 分片、图片、js/css 一律不抓**（否则列表被分片刷满）
  - `blob:` / `data:` 抓不到（MSE 拼接），只有页面自己把真地址发出来才拿得到
  - `onPageFinished` 再 `evaluateJavascript` 问一遍 `<video>/<source>` 的 src + `performance` 资源清单做补充
- 等 6 秒收网（`SETTLE_AFTER_FINISH_MS`），总超时 25 秒；没拦到 → 返回 null（界面报解析失败）
- **Referer 要用页面的**：`MediaItem.referer`（Downloader 优先用它，空才用 `Platform.referer`）；
  `Platform.WEB.referer` 是空串，Downloader 空 Referer **就不加这个头**
- **m3u8 不是视频文件**：`Downloader.download` 里 `item.hls` → `HlsDownloader.fetchToTemp`：
  master 选 BANDWIDTH 最大变体 → 逐片下载 → 拼成 `.ts` 临时文件 → `saveToGallery(…, "<名字>.ts", "video/mp2t")` → 删临时文件
  - 支持 `#EXT-X-KEY:METHOD=AES-128`（URI + 可选 IV；没 IV 用分片序号 16 字节大端，按 RFC 8216），`AES/CBC/PKCS5Padding`
  - `SAMPLE-AES` / `#EXT-X-MAP`（fMP4）→ 直接失败（返回 null，日志写明）；**不要**假装成功
  - 分片相对地址按播放列表地址解析；统一过 `Urls.preferHttps`；上限 4000 片
- 已知抓不到：`blob:` / DRM / 页面还没开始播放（用户没点播放，嗅探窗口只有 6 秒）
- 验证：`node research/web_sniff_probe.js`（kindOf 8 条用例 + 公开 TS 测试流 master→变体→64 分片→下 2 片首字节 0x47）
- 代码位置：`platform/web/WebSniff.kt` · `WebSniffResolver.kt` · `WebSniffParser.kt`、`download/HlsDownloader.kt`、`Downloader.downloadHls()`、`Platforms.resolveAll()`

## 34. HLS 的「不支持的加密」怎么处理：SAMPLE-AES 做不了，fMP4（EXT-X-MAP）和 BYTERANGE 能做

- `METHOD=AES-128`：整片 AES-CBC → 能解（有 key URI；`IV` 缺省用分片序号 16 字节大端）
- `METHOD=SAMPLE-AES` / `SAMPLE-AES-CTR` / `SAMPLE-AES-CENC`：**逐样本加密**（TS 按 PES/NAL 分块、fMP4 是 CENC 盒子 + 密钥系统），
  不是整片 AES，没有密钥/解密器做不了；现实中基本等于 DRM（FairPlay / Widevine）→
  `HlsDownloader.parsePlaylist` 直接返回 null，Diag 写明「用 xxx 加密，暂不支持」，**不要硬解**
- `#EXT-X-MAP`（fMP4 分片）：**不是加密**，之前被误当不支持 → v1.9.0 已支持：
  先把初始化段写入（有 BYTERANGE 就带 Range 请求），再顺序拼各分片 → 输出 `.mp4`（`video/mp4`），**不是 `.ts`**
- `#EXT-X-BYTERANGE`：同一文件里切字节区间（Apple 的 fmp4 示例流就是 721B 的 moov + 100 个 byte-range 分片都指向 `main.mp4`）
  → 发 `Range: bytes=off-end`；服务器回 206 直接用；回 200（忽略 Range）就本地切 `data[off .. off+len)`
- 加密 + fMP4 同时出现也按逐片 AES-128 解（少见）
- 验证：`node research/hls_fmp4_probe.js`（Apple bipbop fmp4 流：最高码率变体 → EXT-X-MAP 721B → 100 片 →
  Range 206 → 初始化段第 4 字节起 `ftyp` → 拼起来含 `ftyp` / `moov` / `moof`），旧的 TS 流用 `node research/web_sniff_probe.js`
- 代码位置：`download/HlsDownloader.kt`（`parsePlaylist` / `pickVariant` / `bytes(range)` / `Output(ext, mime)`）、`Downloader.downloadHls` 用 `Output` 的 ext/mime

## 35. 下载失败时「半截」怎么处理：删隐藏行、删老系统文件、启动清 cacheDir、核对 Content-Length

- Android 10+（`saveViaMediaStore`）：先 `insert` 一行 `IS_PENDING=1`（相册看不见）→ 边下边写 → 成功才置 0；
  异常 `catch` → `resolver.delete(uri)`。**`openOutputStream(uri)` 返回 null 时以前直接 `return false` 会留一行 IS_PENDING=1 的孤儿** → v1.9.1 也删
- Android 9 及以下（`saveViaFile`）：直接写公共目录，失败后以前只 `return false`，**半截文件留盘** → v1.9.1 在 `catch` 里 `f?.delete()`
- HLS：写 `cacheDir/hls_*.ts|mp4`，任何分片失败 `out.delete()`；但 **App 被杀 / 崩溃时 `catch` 跑不到** →
  `App.onCreate` 后台清 `hls_*` 残留（Diag `[DL] 启动清理上次残留的 HLS 临时文件 N 个`）
- 「假成功」：有 `Content-Length` 时 OkHttp 会在提前 EOF 抛 `unexpected end of stream`；**chunked（没有 Content-Length）断流会被当正常结束** →
  v1.9.1 在 `saveViaMediaStore` / `saveViaFile` 拿 `copyTo` 返回的字节数和 `body.contentLength()` 比，不一致就删掉按失败；
  `HlsDownloader.bytes()` 的每个分片也核对（`declared > 0` 才比；OkHttp 透明解压 gzip 时 contentLength 是 -1 → 不核对）
- 怎么验证：代码审查 + `check.ps1` 退出码 0；**真机断网复现没做**（测法：下载中点飞行模式，看相册无残留、重新下载正常）
- 代码位置：`download/Downloader.kt`（`saveViaMediaStore` / `saveViaFile` / `saveToGallery(expectedLength)`）、`download/HlsDownloader.kt` `bytes()`、`App.kt` `onCreate()`

## 36. HLS 分片「stream was reset」：HTTP/2 的流被对端重置，换连接重试就好

- 日志 `[DL] HLS 分片异常: stream was reset: CANCEL`（v1.9.1 及以前一出错整单失败；v1.9.2 起是「第 N 次失败」）→
  OkHttp 的 `StreamResetException`：HTTP/2 单条 stream 被对端 / 中间设备 RST 掉了
- 常见原因：连接池里复用的 h2 连接已失效（NAT 超时 / 对端关流 / WiFi↔蜂窝切换）、CDN 对单连接限速、
  服务器要求退回 HTTP/1.1（`HTTP_1_1_REQUIRED`）。**和加密 / 嗅探无关**
- v1.9.2：`HlsDownloader.bytes()` / `get()` 每次请求 3 次重试——第 1 次用 `Http.media`；失败后
  `Http.media.connectionPool.evictAll()` 清连接池，第 2、3 次改走 `http11`
  （`Http.media.newBuilder().protocols(listOf(Protocol.HTTP_1_1)).build()`），间隔 400 / 800ms
- 日志：`HLS 分片第 1 次失败：stream was reset: …` → 重试成功就继续；`HLS 分片 3 次都失败：…` 才整单失败
- 怎么验证：`check.ps1` 退出码 0；**真机复现没做**（要一个会重置 h2 stream 的 CDN 才能复现）
- 代码位置：`download/HlsDownloader.kt` 的 `http11` / `get()` / `bytes()` / `bytesOnce()`

## 37. 连点导致重复下载 + 下载不能取消：占位要去重，取消要 Call.cancel()

- 重复下载的根因：`savePost` / `saveOne` 每次点击都 `lifecycleScope.launch` 一条新循环，**没有「这个条目正在下载」的标记** →
  同一条目被并发下两遍（MediaStore 出现两条同名）
- 修：`MainActivity.savingKeys`（key = `"post.id#index"`）在**主线程同步**占位（不是进协程才加，否则连点两次都看到空集合）；
  已占位的跳过；全在下载 → toast「正在下载中，请稍候…」；「全部保存」只下还没在下的条目
- 取消：OkHttp 的 `execute()` 阻塞，**协程 cancel 打断不了阻塞线程** → 必须 `Call.cancel()`
  （`DownloadCalls.execute()` 登记所有在飞的 call → `DownloadCalls.cancelAll()` 逐个 cancel，execute 立刻抛 IOException("Canceled")）；
  同时 `downloadJobs.forEach { it.cancel() }`，循环里 `ensureActive()` 退出；`Downloader.download` 用
  `coroutineContext[Job]?.isActive == false` 得到 `isCancelled` 传给 `HlsDownloader.fetchToTemp(..., isCancelled)`
  （每片 / 每次重试前检查 → HLS 临时文件走 `catch { out.delete() }`）
- 取消后：`finally` 清 `savingKeys`、收起「取消下载」按钮、状态改成「已取消下载（此前已保存 N 项）」；
  已经写了半截的东西由 v1.9.1 的清理逻辑删掉；取消后可重新点下载
- 取消按钮：`statusBox` 里的 `btnCancelDownload`，只有 `savingKeys` 非空（`updateDownloadingUi()`）才显示
- 怎么验证：`check.ps1` 退出码 0；真机没跑（没连设备）——测法：点「全部保存」立刻再点（应 toast「正在下载中」、相册只有一份）；
  下载中点「取消下载」→ 状态变「已取消下载」、相册无残留、再点能下
- 代码位置：`ui/MainActivity.kt` 的 `startDownload / savePost / saveOne / cancelDownloads / updateDownloadingUi`、
  `download/DownloadCalls.kt`、`download/Downloader.kt`（`isCancelled`）、`download/HlsDownloader.kt`（`fetchToTemp(..., isCancelled)`）、
  `res/layout/activity_main.xml` 的 `btnCancelDownload`

## 38. 后台下载任务队列：DownloadQueue 单工人协程 + DownloadService 前台服务（dataSync）

- `download/DownloadQueue.kt`（object，进程内单例）：`pending: ArrayDeque<Task>` + `running: Task?` + 一个 `runLoop` 工人协程
  （`CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)`；`Downloader.download` 内部自己 `withContext(IO)`）→ **一次只下一条**
- `Task(key = "postId#index", post, index, baseName, item, platform)`，`state: QUEUED / RUNNING / DONE / FAILED / CANCELLED`
- 入队去重：`enqueue()` 跳过已在排队/在下的 key，返回 0 → 界面 toast「正在下载中」；不同作品、不同条目可混着排
- 取消：`cancelAll()` → 等待中的直接标 CANCELLED；`DownloadCalls.cancelAll()` 打断 OkHttp；`worker?.cancel()` → `withContext` 抛 CE；
  `finally` 里把 running 标 CANCELLED 并 `cancelledInRound++`
- **后台**：队列非空时 `DownloadService.start()`（`ContextCompat.startForegroundService`）→ 通知栏（标题「正在下载」、
  文本 `DownloadQueue.statusText()` =「正在下载：已完成 x / 共 y 项」、动作「取消下载」= `ACTION_CANCEL` → `cancelAll()`）；
  队列空 → `stopService`；每次 `emitTask/emitQueue` 后 `DownloadService.refresh()` 刷新通知
- manifest：`FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_DATA_SYNC`（Android 14+ 必须）、`POST_NOTIFICATIONS`（13+ 运行时权限，
  拒绝也不崩，只是通知栏看不到）；`<service … android:foregroundServiceType="dataSync" />`；`exported="false"`
- ⚠️ 改 manifest 用整段替换时别把 `<activity android:exported="true">` 丢了（这次写脚本差点丢，已补回，构建后要对着 manifest 复查）
- **没做持久化**：进程被杀 → 队列清空，没有断点续传
- 怎么验证：`check.ps1` 退出码 0；真机没跑
- 代码位置：`download/DownloadQueue.kt`、`download/DownloadService.kt`、`MainActivity.queueListener / startDownload / cancelDownloads`、`AndroidManifest.xml`
