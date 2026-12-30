# 验证记录

> 每次交付追加一节，格式固定：**改了什么 → 怎么验的 → 验到什么程度 → 没验的部分**。
> 「没验的部分」必须写，不许把推断写成事实。

## 模板

```
## vX.Y.Z · YYYY-MM-DD · 谁

改动：<一句话 + 涉及文件>
脚本验证：`pwsh -File scripts/check.ps1` 退出码 0（versionCode=N versionName=X.Y.Z，签名 SHA-256 前 8 位 xxxxxxxx）
真机验证：<设备型号 / Android 版本>；图文 1 条 ✅ / 视频 1 条 ✅；保存到相册可打开 ✅
日志证据：`adb logcat -s DYDL` 关键行 <贴 3-5 行>
未验证：<明确列出>
```

---

## v1.2.0 · 2026-09-14 · 上一轮

改动：图文取图顺序 `download_url_list` → `url_list` 优先；新增 `pickClean()` 过滤 `watermark=1`；验证页自动露出 + 超时延长到 180s；新增「复制原始数据」。

脚本验证：当时无 `check.ps1`，手工 `gradle assembleRelease` 成功、`apksigner verify` 通过、新符号已确认在 dex 内。

真机验证：**未做真机解析验收**。

已验证（实测）：
- `video.play_addr` 无水印 / `download_addr` 带水印 —— 抽帧比对
- UA 不影响 CDN 返回内容（MD5 一致），只有 Referer 影响（403）
- 老接口 `aweme/v1/play` 与 `play_addr` 指向同一文件
- APK 构建、v2 签名通过

未验证（**2026-11-29 已闭环，见下一节**）：
- ⚠️ 图文 `url_list` 是否真的不带水印（缺图文样本，靠规律推断）
- ⚠️ 验证提示条的实际显示效果；180s 等待是否够用
- ⚠️ Android 9 及以下的 `saveViaFile` 路径（无设备）

---

## 文档体系建立 · 2026-11-29 · lead

改动：新增 `AGENTS.md`（根，硬规则）、`docs/ARCH.md`、`docs/PITFALLS.md`、`docs/TESTING.md`、`scripts/check.ps1`、`.gitignore`；`git init`。

脚本验证：`pwsh -File scripts/check.ps1` 退出码 0 —— `BUILD SUCCESSFUL in 30s`（2 tasks executed / 47 up-to-date），APK 5,514.7 KB，`versionCode=3 versionName=1.2.0`，`apksigner` 验签通过（cert DN `CN=DouyinDL, OU=PCXX, O=PCXX, L=Jilin, ST=Jilin, C=CN`），第 4 步时间一致性检查通过。
另跑 `check.ps1 -NoBuild -Publish` 退出码 0，第 7 步把 APK 复制成 `DouyinDL-APK/抖音下载_v1.2.0.apk`（字节数与构建产物一致，5,647,102 B）。

`.gitignore` 抽查（`git check-ignore -v`）：`app/build/…/app-release.apk`、`DouyinDL/local.properties`、`research/detail_sample.json`、`DouyinDL/.gradle/gc.properties` 均被忽略；`DouyinDL-APK/*.apk`、`DouyinDL/keystore/douyindl.jks`、`docs/*.md` 未被忽略（故意）。`git init -b main` 后 `git status -uall` 共 49 个待入库文件，**未 add、未 commit**。

真机验证：**本轮未涉及代码改动，未做真机验收**。

未验证：
- ⚠️ `check.ps1` 的「APK 比源码旧」与验签失败两条失败分支未构造用例实证（只走了成功路径）
- ⚠️ 图文 `url_list` 无水印仍未真机确认（沿用 v1.2.0 的待办）

---

## 图文链路真机确认 · 2026-11-29 · 所有者实测

改动：无代码改动，仅补验证记录与文档。

真机验证：**所有者在真机上实测图文链接，解析与保存均可用、无平台水印**（原话「真机试过了，可以用」）。

结论：v1.2.0 把图文取图顺序改为 `url_list` 优先 + `pickClean()` 过滤 `watermark=1` 的改动，由「推断」升级为「真机实测通过」。`docs/PITFALLS.md` 第 15 条的推断项随之闭环；`README.md` / `DouyinDL/README.md` 的已知限制第 1 条已同步改写。

未验证：
- ⚠️ 具体设备型号与 Android 版本未记录（只确认「能用」，未记录机型）
- ⚠️ 单条图文样本通过 ≠ 覆盖所有图文形态（长图 / 九图以上 / 混合视频的图文作品未单独验证）
- ⚠️ Android 9 及以下的 `saveViaFile` 路径仍未在设备上跑过

---

## v1.3.0 多平台重构 · 2026-11-29 · lead

改动：整体分层重构，新增小红书支持。新增 `core/`、`model/`、`platform/`（含 `douyin/`、`xhs/`）、`download/`、`ui/`；
抖音逻辑从 `WebViewParser.kt` / `AwemeInfo.kt` / `LinkParser.kt` 搬入对应目录（行为未改）；
小红书走纯 HTTP + WebView 兜底；UI 改为多作品卡片列表（支持一次粘贴多条、混合平台）。
`versionCode 3 → 4`，`versionName 1.2.0 → 1.3.0`。

脚本验证：
- `pwsh -File scripts/check.ps1` 退出码 0 —— `BUILD SUCCESSFUL in 2m 11s`，APK 生成、`apksigner` 验签通过、
  `versionCode=4 versionName=1.3.0`、源码/产物时间一致性检查通过
- `pwsh -File scripts/check.ps1 -Publish` 退出码 0，产物复制为 `DouyinDL-APK/无水印下载_v1.3.0.apk`（5,531.1 KB）
- APK 内容抽查：`aapt2 dump badging` 显示 `versionCode=4 / versionName=1.3.0 / application-label='无水印下载' /
  launchable-activity=com.pcxx.douyindl.ui.MainActivity`；dex 里确认存在 `platform/xhs/XhsNote`、
  `platform/xhs/XhsHtmlParser`、`platform/douyin/DouyinWebParser`、`platform/Platforms`、`ui/PostAdapter`
- **算法等价验证**：把 Kotlin 的 `PageJson.extractInitialState` / `sanitizeUndefined` 与 `XhsNote` 的
  字段映射逐行复刻到 `research/xhs_verify_kotlin_logic.js`，喂两条真实链接的完整 HTML，结果为：
  `6a210edc…` → 作者 Amphitrite、2 图；`6a1f97d7…` → 作者 墨线生画社、8 图；
  每张原图均生成 `https://sns-img-bd.xhscdn.com/{fileId}` + 3 个候选，与探针实测结果一致

真机验证：**未做**（本轮无设备）。小红书链路的网络行为已用 Node 探针在真机网络环境下实测过
（见 `docs/PITFALLS.md` 16–19），但 **Kotlin 侧运行结果、多作品 UI、分平台相册目录都还没有真机确认**。

未验证：
- ⚠️ 小红书 Kotlin 解析与下载的真机结果（探针等价 ≠ 真机通过）
- ⚠️ 小红书视频笔记 / 实况照片（缺样本，代码已按公开结构实现）
- ⚠️ 一次粘贴多条链接的列表 UI 与滚动状态
- ⚠️ 抖音侧重构后是否与 v1.2.0 行为一致（代码逻辑照搬，但未真机回归）
- ⚠️ Android 9 及以下的 `saveViaFile` 路径

---

## v1.3.0 真机验收 · 2026-11-29 · 所有者实测

真机验证（所有者在真机上跑 v1.3.0 安装包，原话「验证过了」）：

| 项 | 结果 |
|---|---|
| 小红书图文（本次两条测试链接） | ✅ 解析成功、保存成功 |
| **图片水印** | ✅ **存下来的图干净、无平台水印** |
| 小红书视频笔记 | ✅ 解析与下载可用 |
| 小红书实况照片（live photo） | ✅ 可用 |
| 一次粘贴多条链接的多作品列表 UI | ✅ 可用 |
| 抖音侧重构后回归 | ✅ 正常（与 v1.2.0 行为一致） |

结论：v1.3.0 的分层重构与小红书链路由「算法等价验证」升级为 **真机实测通过**。
`README.md` 的支持情况表、`docs/PITFALLS.md` 第 19 条已同步改写。

未验证 / 未记录：
- ⚠️ 设备型号与 Android 版本未记录（只确认「能用」）
- ⚠️ 小红书视频 / 实况的**字段结构没有留样本**：链接与原始 JSON 未入库，
  日后若失效需要重新抓（建议下次随手上传一条到 `research/`）
- ⚠️ 实况照片当前实现是「图片 + 动态部分地址」，导出的动态部分未单独验证能否在相册里按实况播放
- ⚠️ Android 9 及以下的 `saveViaFile` 路径仍未在设备上跑过
- ⚠️ 抖音图文的 `url_list` 结论沿用 2026-11-29 早先的真机确认，本轮未重复验证

---

## v1.4.0 新增微信公众号 · 2026-11-29 · lead

改动：新增平台 `Platform.WECHAT` 与 `platform/wechat/`（`WechatLinkResolver` · `WechatParser` · `WechatArticle`），
新增 `core/Html.kt`（解实体 / 取属性，未新增第三方依赖）；注册表 + manifest 域名 + 剪贴板自动识别加公众号。
`versionCode 4 → 5`，`versionName 1.3.0 → 1.4.0`。

脚本验证：
- `pwsh -File scripts/check.ps1` 退出码 0 —— `BUILD SUCCESSFUL in 58s`，`apksigner` 验签通过、`versionCode=5 versionName=1.4.0`
- `check.ps1 -NoBuild -Publish` 退出码 0 → `DouyinDL-APK/无水印下载_v1.4.0.apk`（5,674,886 B）
- **算法等价验证**：`research/wx_verify_kotlin_logic.js` 逐行复刻 Kotlin 的 `Html.decode` / `Html.attr` /
  `WechatArticle.parse`，喂测试文章的真实 HTML（4.0MB）：标题「二次元插画作品分享 Vol.164」、
  公众号「ACG榜单日推」、正文 24 张图、全部转成 `/0` 原图地址、扩展名提示正确（png/jpg）
- **网络行为实测**（Node 探针）：
  - UA 矩阵：PC / Android / 微信内置 UA 都能拿到 `js_content`；**不带 UA → 18KB「环境异常」页，无 js_content**
  - 图片变体：`/640` 1080×811/120KB → `/0` 1280×961/158KB；24/24 可取，22/24 尺寸变大，合计 5.53MB；不需要 Referer
  - 该文章正文无 `<iframe>` / `mpvideo` 元素（纯图文）

真机验证：**未做**（本轮无设备）。

未验证：
- ⚠️ 公众号链路在真机 App 内的结果（Kotlin 侧等价验证 ≠ 真机通过）
- ⚠️ 公众号文章里的**视频不支持**（腾讯视频 iframe，未实现）
- ⚠️ 长链接形态 `mp.weixin.qq.com/s?__biz=…&sn=…` 未实测（只测了 `/s/{token}` 短链形态）
- ⚠️ 需要「关注才能看」/ 需要登录的文章没测（预期失败，代码会打 `PARSE` 日志）
- ⚠️ 4MB 量级 HTML 在低端机上的解析耗时未测

---

## v1.4.1 修复公众号「图片消息」解析 · 2026-11-29 · lead

**v1.4.0 的真机 bug（用户实测暴露）**：`https://mp.weixin.qq.com/s/dgFimNaDO5x7HX5mPyS7Cg`
报 `[PARSE] 公众号：页面里没有 js_content`。原因：v1.4.0 只处理「图文文章」形态，
而这条是公众号「**图片消息（图集）**」——页面里没有 `js_content`，图片在 `picture_page_info_list` 里。
2.9MB 的页面被判成坏页面。已修。

改动：
- `core/Html.kt`：新增 `splitTopLevelObjects()`（切 JS 对象字面量数组）与 `unescapeJs()`（`\x26amp;` → `&`）
- `platform/wechat/WechatArticle.kt`：解析分两条路——有 `js_content` 走图文正文；否则走
  `picture_page_info_list`。图集每项取 `original_info.cdn_url`（原图），`cdn_url` 作兜底，
  **`watermark_info.cdn_url` 永久禁用**（带「公众号·xxx」水印）；跳过 `is_qr_code: '1'`；
  公众号名兜底 `nick_name`、头像 `round_head_img`
- `versionCode 5 → 6`，`versionName 1.4.0 → 1.4.1`

网络行为实测（Node 探针，2026-11-29）：
- 图集页：4 个条目，`cdn_url` 2560×5540/1.17MB（无水印但小）→ `original_info` **3463×7495/1.66MB**
  → `watermark_info` 2560×5540/1.16MB（**右下角「公众号·木砚心」水印，抽帧看图确认**）
- 4/4 原图下载成功（1.66 / 2.21 / 12.79 / 11.61 MB）；不需要 Referer
- 图集原图地址里的 `\x26amp;` 必须还原成 `&` 才能下载
- 图文文章（`二次元插画作品分享 Vol.164`）解析结果与 v1.4.0 一致（24 张），未回归

脚本验证：
- `pwsh -File scripts/check.ps1` 退出码 0 —— `BUILD SUCCESSFUL in 20s`、验签通过、`versionCode=6 versionName=1.4.1`
- `check.ps1 -NoBuild -Publish` 退出码 0 → `DouyinDL-APK/无水印下载_v1.4.1.apk`（5,676,618 B）
- **算法等价验证**：`research/wx_verify_album_logic.js` 逐行复刻新版 Kotlin，跑两份真实 HTML：
  - `wx_fail.html` → 判定 `picture_message`，标题「荆棘鸟·暖暖」、作者「木砚心」、4 张全选 `original_info`、水印版全部排除
  - `wx_pc-chrome.html` → 判定 `article`，标题「二次元插画作品分享 Vol.164」、作者「ACG榜单日推」、24 张

未验证：
- ⚠️ **真机结果未验**（本轮无设备）——这条正是 v1.4.0 出事的地方，务必真机复测
- ⚠️ 公众号图集里的视频 / 实况（`live_photo.format_info`）未处理
- ⚠️ 超过 20 张的图集未实测（代码取源码里第一次出现的完整数组，理论上不受 `slice(0,20)` 限制）
- ⚠️ 公众号文章视频仍不支持

### v1.4.1 追加修复：http 媒体地址会被明文流量策略拦掉

自查时发现（**Node 探针发现不了，只有真机会拦**）：`network_security_config.xml` 是
`cleartextTrafficPermitted="false"`，优先级高于 manifest 的 `usesCleartextTraffic`；
而公众号图集原图是 `http://320.wxapp.tc.qq.com/…`，头像与小红书 `imageList[].url` 也是 http。

修复：
- `core/Urls.kt` 新增 `preferHttps()`（实测这些域名 https 可用：原图 1.66MB image/jpg、头像 image/png，与 http 一致）
- `WechatArticle` 把所有对外输出的 URL（原图 / 候选 / 封面 / 头像）过一遍 `preferHttps`
- `Downloader.download()` 对 attempts 统一升级 http→https，兜住其它平台

验证：`node research/wx_probe_https.js`（同地址 http/https 对比）；`check.ps1 -Publish` 退出码 0，
重新生成 `无水印下载_v1.4.1.apk`（5,544.1 KB，`versionCode=6`）。

### v1.4.1 真机验收 · 2026-11-29 · 所有者实测

真机验证：**公众号「图片消息（图集）」解析与下载成功，图片无水印**（原话「可下载且无水印」）。

结论：
- 图集解析链路（`picture_page_info_list` → `original_info.cdn_url`）**真机通过**
- 顺带确认 **http→https 升级在真机生效**——图集原图地址本身是 `http://320.wxapp.tc.qq.com/…`，
  如果没升级会被 `cleartextTrafficPermitted="false"` 拦掉、下载必失败；既然下载成功，说明 `Urls.preferHttps()` 起了作用
- v1.4.0 那个「页面里没有 js_content」的失败已闭环

仍未验证：
- ⚠️ 设备型号与 Android 版本未记录
- ⚠️ 图集里的视频 / 实况照片（`live_photo.format_info`）未处理
- ⚠️ 超过 20 张的图集未实测（代码取源码里第一次出现的完整数组，理论上不受展示层 `slice(0, 20)` 限制）
- ⚠️ 公众号文章内嵌视频仍不支持
- ⚠️ 需要关注 / 登录才能看的文章未测

---

## v1.5.0 新增微博 · 2026-11-30 · lead

改动：新增平台 `Platform.WEIBO` 与 `platform/weibo/`
（`WeiboLinkResolver` · `WeiboParser` · `WeiboStatus`，另含 `WeiboVisitor` 访客票据兜底）；
注册表 + manifest 域名（weibo.com / m.weibo.cn / weibo.cn / t.cn）+ 剪贴板识别加微博。
`versionCode 6 → 7`，`versionName 1.4.1 → 1.5.0`。

网络行为实测（Node 探针）：
- **单条接口免 cookie**：`GET m.weibo.cn/statuses/show?id={mblogid 或 mid}` 两种 id 形式都返回 `{"ok":1,"data":…}`
  （同一请求不带任何 cookie 也能拿到 8.6KB 完整 JSON）
- 对照：`weibo.com/ajax/statuses/show` 无 cookie → `ok:-100`；`container/getIndex`（时间线/热搜/搜索）
  即使带访客 cookie 也 `ok:-100`；`mymblog` 403。所以**只做单条微博**，不碰列表接口
- 访客票据流程可用：`genvisitor` 拿到 tid → `visitor?a=incarnate` 换到 SUB/SVB/SUBP/SRT/SRF（仅作兜底）
- 视频字段实测（人民日报一条视频微博）：`page_info.object_type=video`，
  `page_info.media_info.stream_url_hd` = `https://f.video.weibocdn.com/o0/xxx.mp4?label=mp4_hd&…&Expires=1796040923&ssig=…`
  （**带过期时间，解析后必须立即下载**）

脚本验证：
- `pwsh -File scripts/check.ps1` 退出码 0 —— `BUILD SUCCESSFUL in 1m 10s`、验签通过、`versionCode=7 versionName=1.5.0`
  （首次编译报了 2 个 Kotlin 错误：`withContext` 缺 return、`toPost` 少 raw 参数，已修）
- `check.ps1 -NoBuild -Publish` 退出码 0 → `DouyinDL-APK/无水印下载_v1.5.0.apk`（5,681,074 B）
- APK dex 抽查含 `platform/weibo/*`、`WeiboVisitor`、`mix_media_info`
- **算法等价验证**：`research/wb_verify_kotlin_logic.js` 逐行复刻 `WeiboStatus` 跑 4 组输入
  - 真实样本（人民日报视频微博）→ 作者「人民日报」、1 个 VIDEO、描述剥干净、http 头像升 https ✅
  - 合成样本 1（多图 `large/original/url` 混排）→ 首选 `large`、候选含 `original`+`orj360`、`.gif` 扩展名正确 ✅
  - 合成样本 2（`mix_media_info` 图+视频）→ 1 IMAGE + 1 VIDEO ✅
  - 合成样本 3（本体无媒体、仅转发有图）→ 退回 `retweeted_status` 取到 1 张 ✅

真机验证：**未做**（本轮无设备、也没拿到多图样本）。

未验证：
- ⚠️ **多图微博 `pics[]` 的真实字段结构**：用户表示手上没有样本，当前按
  `large → original → url` 兼容顺序实现，**未实测**。拿到多图链接后需核对首选是否原图
- ⚠️ 微博真机解析 / 下载结果（含视频 `Expires` 是否够用）
- ⚠️ `t.cn` 短链跳转未实测（代码按 302 跟随实现）
- ⚠️ 长文微博（`isLongText`）正文会被截断，只影响描述文案，不影响媒体
- ⚠️ 微博视频是否有平台水印未做抽帧比对（样本视频未下载验证）

---

## v1.5.1 微博真机反馈修复：原图档位 + 实况动态 · 2026-11-30 · lead

真机反馈（用户实测 `https://weibo.com/3669102477/5368534952577898`）：
「**有水印没有去掉，live 只有一帧**」。两个问题性质不同，分别处理。

### 1. 实况只有一帧 → 已修

该微博是**实况照片（live photo）**微博：9 张图，动态部分在 `live_photo_video_data[pid].usid`。
之前只存了静态 jpg，所以「只有一帧」。

- 直连 `https://livephoto.us.sinaimg.cn/{usid}.mov` → **403**
- 必须走包装层 `https://video.weibo.com/media/play?livephoto=<URLEncoder(.mov 地址)>` → 200（`video/mp4` 或 `octet-stream`，`ftyp` 容器，155–401KB）
- `live_photo_video_data` 只覆盖 7/9 个 pid，`live_photo[]` 有 8 条且 usid 与映射不重合 →
  实现用「没被映射用掉的数组条目按顺序补给缺动态部分的图」，实测 9/9 都有实况

改动：`WeiboStatus.buildLiveMap()` / `leftoverLiveUrls()` / `liveWrapper()` ；
`MediaItem.liveUrl` 由 `Downloader` 额外存成 `<名字>_live.mp4`（小红书实况同一条路也生效）。

### 2. 有水印 → 原图取错了（已修）+ 该账号水印是烧进文件的（无法去除）

同一张图 7 个档位实测：

| 地址 | 尺寸 | 大小 | 水印 |
|---|---|---|---|
| JSON 的 `pics[].large.url`（实为 `mw2000`，之前用的） | 2000×3056 | 1.3MB | 右下角「微博 @鞠婧祎」 |
| 路径段改写成 `/large/`（现在用的） | **3681×5624** | **11.4MB** | 同样的水印 |
| `/original/` | 3681×5624 | 11.4MB | 与 `/large/` **字节完全相同** |

结论：**分辨率修好了（2000→3681 宽，1.3MB→11.4MB），但水印去不掉**——
两个档位都带、`/original/` 与 `/large/` 是同一份文件，说明是该账号开启「图片水印」后
**烧进上传原图**的内容级水印（与抖音 `download_addr` 同类）。换地址、换参数都无效。
不带水印的账号取到的原图本身是干净的。

### 脚本验证

- `pwsh -File scripts/check.ps1` 退出码 0 —— `BUILD SUCCESSFUL in 29s`、验签通过、`versionCode=8 versionName=1.5.1`
- `check.ps1 -NoBuild -Publish` 退出码 0 → `无水印下载_v1.5.1.apk`
- `node research/wb_verify_live_logic.js`（复刻新 Kotlin 逻辑 + 实网抽查）：
  9 张图全部改写为 `/large/`、9/9 都带实况；抽查原图 200（11.39MB / 3681×5624、1.34MB / 2316×3088），
  实况 3 条抽查均 200（`ftyp` 容器）
- `node research/wb_probe_imgvar.js`（7 档位尺寸/大小对比）、`node research/wb_probe_live3.js`（usid → 包装地址）
- 抽帧看图：`research/wb_var_0.jpg`（mw2000）与 `research/wb_var_2.jpg`（original）人工比对，水印位置内容一致

### 未验证

- ⚠️ **真机结果**（本轮修复后未上真机）
- ⚠️ 实况 `_live.mp4` 在相册里能否按「实况」播放（Android 相册对 .mp4 实况的识别取决于机型）
- ⚠️ 实况动态部分本身是否带水印（ffmpeg 无法解码 H.264，抽帧失败，没能求证）
- ⚠️ 第 8 条 `live_photo[]` 与 pid 的对应关系是「按顺序补」，可能存在错位（本单 9/9 补上了，但顺序未证实）

## v1.6.0 / v1.6.1 新增「检查更新」（GitHub Releases）· 2026-12-23 · lead

### 做了什么

- 标题栏右上角「检查更新」按钮（副标题末尾显示当前版本号 `· v1.6.x`）。
- `update/Updater.kt`：`GET https://github.com/qhanqing98-cyber/watermark-free-download/releases/latest/download/update.json`
  → `hasUpdate`（优先比 `versionCode`）→ 有新版弹窗（版本号 + notes + 包大小 + 当前版本）→「立即更新」
  → 下载到 `getExternalFilesDir(null)/apk/` → `verifyApk`（包名 / 签名证书字节 / versionCode 更高）→ FileProvider 调起系统安装。
- 未授权「安装未知应用」时跳 `ACTION_MANAGE_UNKNOWN_APP_SOURCES`，`onResume` 回来自动接着装。
- 新增 `scripts/release.ps1 -Notes "..."`：`check.ps1 -Publish` → 生成 `update.json` → `git push` →
  建/复用 release `v{versionName}` → 上传 `watermark-free-download_v{versionName}.apk` + `update.json` → 不带 token 回读核对。
- manifest：`REQUEST_INSTALL_PACKAGES` + `androidx.core.content.FileProvider`（`${applicationId}.fileprovider`）+ `res/xml/file_paths.xml`。
- 版本：v1.6.0（versionCode 9，功能）→ v1.6.1（versionCode 10，**只改版本号**，给真机走一遍更新链路用）。

### 验证（本机，未上真机）

- `pwsh -File scripts/check.ps1` 退出码 0；apksigner 通过；`versionCode=10 versionName=1.6.1`；`versionCode=9 versionName=1.6.0`
- `aapt dump badging`：v1.6.0 → code 9 / 1.6.0，v1.6.1 → code 10 / 1.6.1；
  `aapt dump xmltree` 看到 `REQUEST_INSTALL_PACKAGES`、`androidx.core.content.FileProvider`、`authorities=com.pcxx.douyindl.fileprovider`
- GitHub：仓库 `qhanqing98-cyber/watermark-free-download`（public）推到了 `main`，创建了 release `v1.6.0`、`v1.6.1`，
  每个 release 有附件 `watermark-free-download_v{ver}.apk` + `update.json`
- `node research/upd_verify.js`（复刻 Kotlin 的 `parseUpdateJson` / `hasUpdate` / `isNewer`，实网、**不带 token**、UA=`wushuiyin-update-check`）：
  - `releases/latest/download/update.json` → **200**，`application/octet-stream`，`versionCode=10 versionName=1.6.1`
  - 从它里面的 `url` 下载 APK → **200**，`application/vnd.android.package-archive`，5703502 字节 = `size`，`PK` 头 ✓
  - 下载回来的 APK SHA-256 与本地 `DouyinDL-APK/无水印下载_v1.6.1.apk` **完全一致**（`C797299E…62A277A`）
  - `isNewer` 7 条用例全过；`hasUpdate(最新 10, 当前 9 / 1.6.0)` = true；`hasUpdate(最新 10, 当前 10 / 1.6.1)` = false
- 踩坑记录见 `docs/PITFALLS.md` 第 31 条（api.github.com 403 配额 → 改 update.json；GitHub 附件中文名被抹 → 用 ASCII 名）

### 未验证

- ⚠️ **真机全流程**：`adb devices` 为空，手机未连；1.6.0 / 1.6.1 都没在手机上装过
- ⚠️ 手机网络能否直连 `github.com`（本机是走本机代理 `127.0.0.1:7895` 访问的；手机若走同一代理/网络另说）
- ⚠️ 弹窗 → 下载进度 → FileProvider 调起安装界面 → 允许未知来源 → 覆盖安装 的实际表现
- ⚠️ Android 8 / 9（API 26–28）分支：`GET_SIGNATURES` / `versionCode: Int` 没跑过
- 建议验证路径：装 `无水印下载_v1.6.0.apk` → 点右上角「检查更新」→ 应弹「发现新版本 v1.6.1」（说明文字就是 notes）
  →「立即更新」→ 授权 → 安装 → 打开后副标题应显示 `· v1.6.1` → 再点「检查更新」应提示「已是最新版本 v1.6.1」

## v1.7.0 新增「知乎专栏文章」平台（只出文本）· 2026-12-23 · lead

### 做了什么

- 新增平台枚举 `ZHIHU("zhihu", "知乎", "知乎下载", "https://www.zhihu.com/")`，`platform/zhihu/` 三个文件：
  - `ZhihuLinkResolver`：只认 `https://zhuanlan.zhihu.com/p/{id}`（含不带 scheme / 带 `share_code` `utm_psn` 参数的分享文案），
    也支持无 scheme 的裸域名；`question/…/answer/…` 回答页不认
  - `ZhihuParser`：**WebView（JS 开，UA_PC）** 加载文章页 → 等 DOM 出现 `.Post-RichTextContainer` →
    `evaluateJavascript` 读 `innerText`（标题 `h1.Post-Title`、作者 `.AuthorInfo-name`）→ 取不到就 1.2s 后重取、每 4 次 reload、
    12s 还没拿到就 `onNeedVerify` 把网页露出来、总超时拉到 150s；成功 / 超时后 `stopLoading` + `removeView` + `destroy`
  - `ZhihuArticle`：JSON → `MediaPost(id, title, desc=正文全文, author, items=空)`
- `MediaPost.isText`（items 空且 desc 非空）；`PostAdapter` 拆出 `bindText` / `bindMedia`：
  知乎卡片显示 作者 / 标题 / 正文（默认收起 4 行，点「展开全文」看全部）/「复制全文」按钮（标题 + 正文进剪贴板，toast 字数）
- 卡片 meta 文案 `知乎 · 文章`；副标题与输入框提示加上「知乎」；剪贴板自动识别加 `zhuanlan.zhihu.com`；
  manifest VIEW intent-filter 加 `zhuanlan.zhihu.com`、`www.zhihu.com`
- 版本 `versionCode 11 / versionName 1.7.0`；APK：`无水印下载_v1.7.0.apk`

### 验证（本机，未上真机）

- `pwsh -File scripts/check.ps1 -Publish` 退出码 0；验签通过；`versionCode=11 versionName=1.7.0`
- `node research/zh_probe.js`：
  - 分享文案 → id `2117264340617381184`；3 条不该匹配的（回答页 / 个人主页 / 非数字 id）都不匹配
  - 实网 `GET https://zhuanlan.zhihu.com/p/2117264340617381184`（桌面 UA）→ **403**、584–650 字节、`zh-zse-ck=true`、`含正文=false`
  - 本地正文样本：12937 字符 / 392 段
- 浏览器**未登录**打开文章页，用选择器取到：标题 `h1.Post-Title`、作者 `.AuthorInfo-name`、正文 `.Post-RichTextContainer`（全文，
  含「一、…十、」十节）——证明「不用登录，但纯 HTTP 过不了挑战」
- 试过的纯 HTTP 路全部 403（PITFALLS #32）：桌面 / 移动 / 微信 / 百度 / Googlebot UA、全套浏览器头、
  `www.zhihu.com/api/v4/articles/{id}?include=content`、`api.zhihu.com/articles/{id}`、`zhuanlan.zhihu.com/api/articles/{id}`、
  `m.zhihu.com/article/{id}`（301 回 www.zhihu.com 首页）

### 未验证

- ⚠️ **真机全流程**：`adb devices` 为空，手机没连；v1.7.0 没在真机上跑过
- ⚠️ WebView 里 zse-ck 挑战能不能**自动**放行（浏览器能；WebView 的 UA_PC / 指纹是否被区别对待未知）
- ⚠️ WebView 里 `.Post-RichTextContainer` 的 `innerText` 是否和桌面一致（比如空行数量、是否夹带「展开」按钮文案）
- ⚠️ 回答页（`www.zhihu.com/question/…/answer/…`）DOM 不同，没做也不认
- ⚠️ 文章内图片不提取（用户选的「只要文本」）

## v1.8.0 新增「通用网页视频嗅探」（任意网页链接 → WebView 拦截 m3u8 / mp4）· 2026-12-23 · lead

### 做了什么

- 新平台 `WEB("web", "网页", "网页下载", "")`，`platform/web/` 三个文件：
  - `WebSniffResolver`：兜底，前面平台都没认领的 http(s) 链接都接；id = URL 哈希
  - `WebSniff`：`kindOf(url)` 归类 `hls` / `file` / null（`.m3u8` → hls；`.mp4/.m4v/.mov/.webm/.flv/.mkv` → file；`.ts`、图片、`blob:`、`data:` → null）
  - `WebSniffParser`：隐藏 WebView（UA_MOBILE）打开页面 → `shouldInterceptRequest` 记下视频地址（带该请求的 Referer，没有就页面地址）
    → `onPageFinished` 再 `evaluateJavascript` 问 `<video>/<source>` 与 `performance` 资源清单 → 页面完成后 6 秒收网 / 总超时 25 秒
    → `MediaPost(items= VIDEO 列表, title=页面标题, author=host)`；没拦到就 null
- `Platforms.resolveAll` 改成：平台专属解析器先认领 URL，**剩下的** http(s) 链接才给通用嗅探（专属链接不会被吞）
- `MediaItem` 加 `referer`（单条目 Referer）与 `hls`；`Downloader` 的 `downloadOne` 按 `item.referer` 优先、空才用 `Platform.referer`
- `download/HlsDownloader.kt`：m3u8 → master 选最高 BANDWIDTH 变体 → 逐片下载 → 拼 `.ts` 临时文件 →
  `Downloader.downloadHls()` 存 `Movies/网页下载/<名字>.ts`（`video/mp2t`）→ 删临时文件；
  支持 `#EXT-X-KEY:METHOD=AES-128`（URI + IV，缺省用序号当 IV）；`SAMPLE-AES` / `#EXT-X-MAP` 直接失败
- 副标题 / 输入框提示加上网页链接；版本 `versionCode 12 / versionName 1.8.0`；APK `无水印下载_v1.8.0.apk`

### 验证（本机，未上真机）

- `pwsh -File scripts/check.ps1 -Publish` 退出码 0；验签通过；`versionCode=12 versionName=1.8.0`
- `node research/web_sniff_probe.js`：
  - `kindOf` 8 条用例全过（mp4 / M3U8 大写 / webm / ts / jpg / query 里带 m3u8 / blob: / data:）
  - 公开 TS 型 HLS 测试流 `test-streams.mux.dev/x36xhzz/x36xhzz.m3u8`：master 200 → 选最高码率变体（BANDWIDTH 6221600）
    → 变体 200、64 个分片、无加密 → 下 2 个分片首字节都是 `0x47`（MPEG-TS 同步字节），顺序拼接可成 .ts
- 未做：AES-128 分片的真实样本没找到，**解密分支只有代码没有实网验证**

### 真机反馈

- 2026-12-23 所有者：「有用」——真机实测通用网页嗅探可用。
  未记录：具体站点 / 机型 / 是 m3u8 拼片还是 mp4 直链。

### 未验证

- ✅ 真机实测可用（所有者 2026-12-23 反馈「有用」）；没记录站点 / 机型，也没区分走的是 m3u8 拼片还是 mp4 直链
- ⚠️ 上面这条真机反馈解除了原先「真机没跑过」的疑问；但 m3u8 → .ts 拼片、.ts 播放器兼容仍未单独确认
- ⚠️ HLS 拼出来的 `.ts` 在系统相册 / 自带播放器能否直接播（`.ts` 相册可能不给缩略图）
- ⚠️ AES-128 解密分支没真实样本
- ⚠️ 很多站点的播放器要用户点一下「播放」才开始请求 → 6 秒嗅探窗口可能啥都拦不到（会报解析失败）
- ⚠️ 页面不是视频（普通文章）也会进通用嗅探 → 15 秒左右报解析失败（正常）
- ⚠️ 剪贴板自动读取**没有**加通用链接（只认已知平台域名）——通用链接要手动粘贴

## v1.9.0 HLS 补强：fMP4（EXT-X-MAP）+ BYTERANGE 支持；SAMPLE-AES 明确报不支持 · 2026-12-23 · lead

### 做了什么

- `HlsDownloader` 重写解析：`parsePlaylist` 状态机同时处理 `#EXT-X-KEY`(AES-128) / `#EXT-X-MAP` / `#EXT-X-BYTERANGE`，
  返回 `Plan(init, segs)`；`fetchToTemp` 返回 `Output(file, ext, mime)`：
  - TS 分片 → `.ts` / `video/mp2t`（同 v1.8.0）
  - **fMP4 分片（有 `#EXT-X-MAP`）→ 先写初始化段，再拼分片 → `.mp4` / `video/mp4`**（以前是直接失败）
  - **`#EXT-X-BYTERANGE`** → 请求带 `Range`；服务器回 206 直接用，回 200 整文件则在本地切 `[off, off+len)`
  - `METHOD=SAMPLE-AES / SAMPLE-AES-CTR / SAMPLE-AES-CENC` → 返回 null，Diag 写「用 xxx 加密（逐样本 / 多为 DRM），暂不支持」；
    AES-128 缺 key URI 同样返回 null
- `Downloader.downloadHls` 用 `Output.ext / mime` 存相册（不再写死 .ts）
- 版本 `versionCode 13 / versionName 1.9.0`；APK `无水印下载_v1.9.0.apk`

### 验证（本机，未上真机）

- `pwsh -File scripts/check.ps1 -Publish` 退出码 0；验签通过；`versionCode=13 versionName=1.9.0`
- `node research/hls_fmp4_probe.js`（Apple 公开 fMP4 示例流 `img_bipbop_adv_example_fmp4`）：
  - master → 最高码率变体 `v9/prog_index.m3u8` → 解析到 `EXT-X-MAP URI=main.mp4 BYTERANGE=721@0`、100 个 BYTERANGE 分片
  - Range 请求：初始化段 HTTP 206 / 721B / 第 4 字节起 `ftyp`；分片 1 = 5874288B（206）；分片 2 = 5863101B（206）
  - init + 分片1 + 分片2 拼接 = 11738110B，含 `ftyp` / `moov` / `moof` ✓
- 旧 TS 流回归：`node research/web_sniff_probe.js` 仍然通过（64 片 / 0x47）

### 未验证

- ⚠️ **真机没跑**（v1.9.0 未装）；fMP4 拼出来的 `.mp4` 能否在相册直接播 / 缩略图是否正常
- ⚠️ 服务器忽略 Range 回 200 的本地切片分支只有代码，没有实网样本
- ⚠️ AES-128 真实加密流仍然没有样本（只有代码）
- ⚠️ SAMPLE-AES / DRM 流：按设计**不支持**，只会日志里写原因、界面「保存失败 1 项」（未读界面提示）

## v1.9.1 下载失败的「半截」清理 + Content-Length 核对 · 2026-12-23 · lead

### 做了什么（补 4 个洞）

- `saveViaMediaStore`：`openOutputStream` 返回 null → 也 `delete(uri)`（不再留 IS_PENDING=1 孤儿行）
- `saveViaFile`（Android 9 及以下）：失败 `catch` → `f?.delete()`（不再留半截文件）
- `App.onCreate`：后台清 `cacheDir/hls_*` 残留（HLS 下载被杀 / 崩溃留下的临时文件）；清到会写 `[DL] 启动清理…`
- 长度核对：`saveToGallery(..., expectedLength)`，`copyTo` 的字节数必须 == `body.contentLength()`（>0 时），
  不等就删掉按失败；`HlsDownloader.bytes()` 每个分片同样核对
- 版本 `versionCode 14 / versionName 1.9.1`；APK `无水印下载_v1.9.1.apk`

### 验证（本机，未上真机）

- `pwsh -File scripts/check.ps1 -Publish` 退出码 0；验签通过；`versionCode=14 versionName=1.9.1`

### 未验证

- ⚠️ 真机断网复现没做（下载中开飞行模式 → 相册是否无残留、重试是否正常）
- ⚠️ 「Content-Length 不符」分支没有真实样本（只有代码）
- ⚠️ Android 9 及以下的 `saveViaFile` 路径没跑
- ⚠️ 启动清 cacheDir 的日志没在真机 logcat 核对

## v1.9.2 HLS 分片「stream was reset」重试 · 2026-12-23 · lead

### 做了什么

- 用户真机日志：`[DL] HLS 分片异常: stream was reset`（OkHttp `StreamResetException`，HTTP/2 流被重置）
- `HlsDownloader` 的 `bytes()` / `get()` 加 3 次重试：第 1 次照旧 `Http.media`，失败 `connectionPool.evictAll()`，
  第 2、3 次走 `http11` 客户端（只 HTTP/1.1），间隔 400 / 800ms；日志区分「第 N 次失败」与「3 次都失败」
- 版本 `versionCode 15 / versionName 1.9.2`；APK `无水印下载_v1.9.2.apk`

### 验证

- `pwsh -File scripts/check.ps1 -Publish` 退出码 0；验签通过；`versionCode=15 versionName=1.9.2`
- 未做真机复现（需要会重置 h2 stream 的 CDN 才能复现）

### 未验证

- ⚠️ 真机复现没做：重试能否救回来、HTTP/1.1 降级是否被该 CDN 接受，要等用户装 v1.9.2 后再试同一条链接
- ⚠️ 只覆盖了 HLS 分片 / 播放列表；普通单文件下载仍是一次失败即换候选（没有同 URL 重试）——用户没遇到，未改

## v1.10.0 下载去重（连点不重复）+ 取消下载 · 2026-12-23 · lead

### 做了什么

- 用户反馈：① 同一条目连点会重复下载；② 下载中不能取消
- 去重：`MainActivity.savingKeys`（`"post.id#index"`）在主线程同步占位；`startDownload(post, indexes)` 按未占位的条目起任务，
  空 → toast「正在下载中，请稍候…」；「全部保存」与点单个都走它（旧的 `savePost`/`saveOne` 里的循环删掉）
- 取消：新增 `download/DownloadCalls.kt`（登记在飞 OkHttp Call，`cancelAll()` 一次性 cancel）+ `downloadJobs` 统一 `job.cancel()`；
  `Downloader.download` 与 `HlsDownloader.fetchToTemp(..., isCancelled)` 在候选 / 分片 / 重试前检查取消；
  `statusBox` 加 `btnCancelDownload`（「取消下载」，有下载时才显示）；取消后状态「已取消下载（此前已保存 N 项）」
- strings：`btn_cancel_download` / `toast_download_busy` / `status_download_cancelled`
- 版本 `versionCode 16 / versionName 1.10.0`；APK `无水印下载_v1.10.0.apk`

### 验证

- `pwsh -File scripts/check.ps1 -Publish` 退出码 0；验签通过；`versionCode=16 versionName=1.10.0`
- 真机没跑（`adb devices` 空）

### 未验证

- ⚠️ 真机：连点是否真的只下一份；点「取消下载」是否立刻停（OkHttp cancel 应让 `execute` 立刻抛）；相册无半截残留
- ⚠️ 取消 HLS 下载时临时文件是否删干净
- ⚠️ 「取消下载」按钮只在 `savingKeys` 非空时显示——解析中（非下载）不显示，未验证不影响布局

## v1.11.0 后台下载任务队列（DownloadQueue + 前台服务通知） · 2026-12-23 · lead

### 做了什么

- 新增 `download/DownloadQueue.kt`：进程内单例队列，**一次下一条**（FIFO），`enqueue` 去重、`cancelAll` 取消、`statusText/summaryText` 文案
- 新增 `download/DownloadService.kt`：队列活跃期间的前台服务（`dataSync`），通知栏进度 + 「取消下载」动作
- `MainActivity`：删掉自己的 `savingKeys / downloadJobs / startDownload 循环`，改走 `DownloadQueue`；
  `queueListener` 把任务状态同步到九宫格 / 状态行 / 「取消下载」按钮；Android 13+ 首次下载请求通知权限
- manifest：`FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_DATA_SYNC` / `POST_NOTIFICATIONS` + `<service … foregroundServiceType="dataSync">`
- strings：`status_download_progress` / `status_download_done` / `notif_channel_name` / `notif_channel_desc` / `notif_download_title`
- 版本 `versionCode 17 / versionName 1.11.0`；APK `无水印下载_v1.11.0.apk`

### 验证

- `pwsh -File scripts/check.ps1 -Publish` 退出码 0；验签通过；`versionCode=17 versionName=1.11.0`

### 未验证（真机没连）

- ⚠️ 前台服务能否起来（Android 14+ 需要 `dataSync` 类型 + 权限，已声明；真机没跑）；通知栏进度是否刷新；通知栏「取消下载」是否生效
- ⚠️ 切后台 / 锁屏后下载是否继续（前台服务的目的）；Android 13+ 拒绝通知权限时是否仍能下（预期：能下但无通知）
- ⚠️ 连点 / 不同作品混排入队的实际顺序；取消后状态文案
- ⚠️ 进程被杀 → 队列清空（**没做持久化**）；没做断点续传

## 工作区分层重构 + 冗余清理（仍为 v1.11.0） · 2026-12-27 · lead

### 做了什么

- 清理：删除过时的 `overview.md`；`DouyinDL-APK/` 只留当前版 `无水印下载_v1.11.0.apk`；
  `research/` 删除未被文档引用的临时探针与本地大样本，保留 docs 引用的验证脚本及运行所需样本
- 拆分 `MainActivity`：更新流程 → `ui/UpdateController.kt`，剪贴板 → `ui/ClipboardHelper.kt`，
  版本信息 → `core/AppInfo.kt`；剪贴板自动识别改走 `Platforms.looksLikeSupported()`（UI 不再硬编码平台域名）
- 平台知识收口：Coil Referer 映射从 `App.kt` 移到 `Platform.refererForHost()`；
  公共 HTTP 抓取 / 短链跟随下沉到 `Http.getText()` / `Http.follow()`；
  WebView 销毁与 JS 返回值反序列化下沉到 `core/WebViewUtil.kt`
- 拆分 `Downloader`：相册写入与 MIME/扩展名判断 → `download/GalleryWriter.kt`，命名规则 → `download/DownloadNaming.kt`
- 修复跨平台同 id 冲突：`DownloadQueue.Task.key` 与 `PostAdapter` 卡片状态 key 都加平台前缀
- 删除未使用代码：`Platform.ofId`、`Platforms.resolverFor`、`DownloadCalls.activeCount`、
  `DownloadQueue.queuedCount/runningTask`、`PostAdapter.indexOf`

### 验证

- `pwsh -File scripts/check.ps1` 退出码 0；验签通过；`versionCode=17 versionName=1.11.0`；源码/产物时间一致
- 保留的本地等价逻辑脚本全部通过（exit 0）：`xhs_verify_kotlin_logic.js`、`wx_verify_kotlin_logic.js`、
  `wx_verify_album_logic.js`、`wb_verify_kotlin_logic.js`、`wb_verify_live_logic.js`

### 未验证（真机没连）

- ⚠️ 真机回归：抖音 / 小红书 / 公众号 / 微博 / 知乎各一条链接的解析与下载（本轮只做结构与等价逻辑验证，未改解析/去水印规则）
- ⚠️ 检查更新弹窗、下载、安装权限返回流程（代码从 MainActivity 搬迁，逻辑未改）
- ⚠️ 剪贴板自动识别边界（改为 `LinkResolver.matches` 聚合后覆盖域名与原先基本一致）

## v2.0.0 版本号升级 · 2026-12-27 · lead

- `versionCode 17 → 18`、`versionName 1.11.0 → 2.0.0`
- `pwsh -File scripts/check.ps1 -Publish` 退出码 0；验签通过；交付包 `DouyinDL-APK/无水印下载_v2.0.0.apk`；旧的 `无水印下载_v1.11.0.apk` 已移除
- 真机未连，未做安装/覆盖升级验证

## App 内网页浏览 + 一键嗅探下载（v2.0.0 重新构建） · 2026-12-27 · lead

### 做了什么

- 新增 `ui/BrowserActivity`（`activity_browser.xml`）：可见 WebView + 地址栏 / 后退 / 前进 / 刷新；
  底部「已嗅探 N 个视频」→「一键下载」全部入队，点数量可弹窗勾选部分条目下载
- 抽出 `platform/web/WebSniffer`：`shouldInterceptRequest` 主通道 + 页面探针兜底的采集逻辑，
  由隐藏解析器 `WebSniffParser` 与浏览器模式共用（不复制两份规则）
- `WebSniff.idOf` 统一通用网页作品 id；新增 `ui/DownloadPermissions` 统一主界面与浏览器的存储 / 通知权限
- 主界面输入卡片新增「浏览网页（嗅探视频）」入口；浏览器不覆盖 `DownloadQueue.listener`，下载进度仍由主界面 / 通知栏展示

### 验证

- `pwsh -File scripts/check.ps1 -Publish` 退出码 0；验签通过；`versionCode=18 versionName=2.0.0`；
  交付包 `DouyinDL-APK/无水印下载_v2.0.0.apk`（已覆盖为含浏览器模式的新构建）

### 未验证（真机没连）

- ⚠️ 浏览器模式真机实测：打开页面、播放触发嗅探、底部计数刷新、一键下载 / 勾选下载落相册
- ⚠️ 只嗅探 m3u8 / mp4 等直链，`blob:`（MSE）与 DRM 仍抓不到（与隐藏嗅探一致）
- ⚠️ 浏览器内嗅探结果跨页面累计，需手动点「清空」；未做按页自动清空

## v2.1.0 发版（App 内浏览网页 + 嗅探） · 2026-12-27 · lead

- `versionCode 18 → 19`、`versionName 2.0.0 → 2.1.0`
- `pwsh -File scripts/check.ps1 -Publish` 退出码 0；验签通过；交付包 `DouyinDL-APK/无水印下载_v2.1.0.apk`；旧的 `无水印下载_v2.0.0.apk` 已移除
- 已提交并推送 main，创建 GitHub Release `v2.1.0`，上传 APK 与 `update.json` 并回读核对
- 真机未连，浏览器模式实际嗅探 / 下载未做真机验证

## v2.2.0 界面优化 + 浏览器常用网站 / 自定义网站 · 2026-12-27 · lead

### 做了什么

- 主界面视觉优化：渐变圆角标题栏（`bg_header`）、页面底色 `surface_bg`、输入卡片 / 作品卡片统一圆角 + 阴影 + 白底、
  「浏览网页（嗅探视频）」改为描边主按钮、图片序号 / 已存角标圆角化
- 浏览器新增首页（`homePanel`）：12 个内置主流视频 / 内容网站网格（名称与地址在 `arrays.xml`），
  支持「＋ 添加网站」新建自定义站点（名称 + 网址，SharedPreferences JSON 持久化），长按自定义站点确认删除；
  顶部新增「首页」按钮，系统返回在首页时退出、页面内先回退网页历史
- 浏览器底部嗅探栏改为圆角浮层卡片；地址栏补协议逻辑统一到 `BrowserSites.normalizeUrl`

### 验证

- `pwsh -File scripts/check.ps1 -Publish` 退出码 0；验签通过；`versionCode=20 versionName=2.2.0`；
  交付包 `DouyinDL-APK/无水印下载_v2.2.0.apk`（旧 `v2.1.0` 本地包已移除；GitHub Release v2.1.0 不受影响）

### 未验证（真机没连）

- ⚠️ 真机界面观感 / 浏览器首页点击、添加、长按删除、自定义站点持久化未实测
- ⚠️ 内置站点在 WebView 移动 UA 下的可用性未逐个验证（部分站点可能要求登录或 App 内打开）

## v2.3.0 黑色青绿主题 + 底部功能栏 + 正式化扩展 · 2026-12-27 · lead

### 做了什么

- 主题改为黑色 + 青绿色（`colors.xml` / `themes.xml` 用 `Theme.Material3.Dark.NoActionBar`，`bg #0A0F0E`、`brand #14D6B4`），
  全部布局 / 卡片 / 输入框 / 角标适配深色
- 主界面改为底部导航四页签：解析 / 浏览 / 下载 / 设置；`MainActivity` 变外壳，四个常驻 Fragment（show/hide 保留状态），
  分享 / 点击链接（`singleTop` + `onNewIntent`）直接进解析页
- 新增「下载」页：队列进度 + 本轮记录（最多 50 条，仅内存），支持取消全部、复制直链、清空记录；
  `DownloadQueue` 改为多监听 + 历史记录
- 新增「设置」页：检查更新、诊断模式开关（持久化到 `SettingsStore`）、日志显示 / 清空 / 复制、清除浏览器缓存与自定义网站、关于
- 浏览页嗅探列表改为展示视频标题（页面标题 > 文件名 > 域名 > 网页视频），不再给用户看链接；底部嗅探栏 / 首页 / 自定义网站保留
- `BrowserActivity` / `activity_browser.xml` 已移除，逻辑迁入 `BrowserFragment` / `fragment_browser.xml`

### 验证

- `pwsh -File scripts/check.ps1 -Publish` 退出码 0；验签通过；`versionCode=21 versionName=2.3.0`；
  交付包 `DouyinDL-APK/无水印下载_v2.3.0.apk`（旧 `v2.2.0` 本地包已移除）
- 已提交推送 main 并发布 GitHub Release `v2.3.0`，上传 APK 与 `update.json` 并回读核对

### 未验证（真机没连）

- ⚠️ 真机观感 / 底部导航切换 / 各页签状态保留未实测
- ⚠️ 浏览器嗅探标题取值（页面标题 / 文件名 / 域名）与勾选下载未真机实测
- ⚠️ 下载页任务状态刷新、取消全部、复制直链未真机实测
- ⚠️ 设置页检查更新、诊断日志、清除浏览器数据未真机实测

## v2.3.1 嗅探标题区分优化 · 2026-12-27 · lead

### 问题
- 抖音精选等站点 `document.title` 是站点通用名，3 条嗅探记录标题完全相同，无法区分

### 改动
- `WebSniffer` 标题来源升级：按每个 `<video>/<source>` 元素就近抓标题（作者 + 描述 / 常见标题选择器 / og:title），
  网络请求捕获时记录当时的标题快照；页面加载后每 2s 重新探测，滑动切换视频时标题跟着更新
- 仍无法区分的同标题条目自动追加画质 / 序号后缀（如 `· 720P #1`、`· 视频2`）
- 通用网页解析出的作品标题也优先用视频标题

### 验证
- `pwsh -File scripts/check.ps1 -Publish` 退出码 0；验签通过；`versionCode=22 versionName=2.3.1`
- Node 校验 `PROBE_JS` 语法，并用模拟抖音 DOM（通用 document.title + 作者/描述浮层）验证能提取出
  `@空心探影 重生东北少将旅长张廷枢，开局就是皇姑屯事件！...` 与 per-video 标题
- 已提交推送并发布 GitHub Release `v2.3.1`

### 未验证（真机没连）
- ⚠️ 抖音精选真实 DOM 的标题选择器 / 就近文本过滤效果未真机验证；若站点结构差异较大，可能仍走兜底标题 + 后缀区分

## v2.3.2 桌面图标黑青配色 + 内置网站精简 · 2026-12-30 · lead

### 改动
- 启动图标改为黑色底（`#0A0F0E`）+ 青绿色「下载箭头入托盘」：
  `drawable/ic_launcher_background.xml` 由抖音红改为主题黑，`drawable/ic_launcher_foreground.xml`
  重画为青绿 U 形托盘（`#14D6B4`）+ 浅青绿下载箭头（`#7CF5E1`），适配自适应图标安全区
- 浏览页内置网站精简为 3 个：小红书 / 抖音 / 哔哩哔哩（`res/values/arrays.xml`，名称与地址一一对应）
- 版本号 `versionCode 22 → 23`、`versionName 2.3.1 → 2.3.2`；README 同步

### 验证
- `pwsh -File scripts/check.ps1 -Publish` 退出码 0；验签通过；`versionCode=23 versionName=2.3.2`；
  交付包 `DouyinDL-APK/无水印下载_v2.3.2.apk`（旧 `v2.3.1` 本地包已移除）

### 未验证（真机没连）
- ⚠️ 启动图标在桌面 / 圆形图标 / 各厂商启动器下的实际观感未真机查看（仅确认矢量路径在自适应安全区内）
- ⚠️ 浏览页内置 3 个站点在 App 内 WebView 的加载与嗅探未真机复测

## v2.3.3 检查更新加入自建云服务器源 · 2026-12-30 · lead

### 改动
- `update/Updater.kt`：新增 `CLOUD_UPDATE_URL = https://app.elis0.cloud:8443/releases/update.json` 作为**首选**源，
  GitHub Releases 保留为兜底（`UPDATE_SOURCES` 按序请求）；两个源都成功时**比 versionCode 取更高者**，
  全部失败才抛最后一次异常；每个源的结果 / 失败原因写 `UPDATE` 阶段日志
- `ui/UpdateController.kt`：日志文案「最新 release」→「最新版本」
- `research/upd_verify.js`：改为双源探测 + 取 versionCode 最高者，再下载其 APK 校验大小 / PK 头
- 文档同步：`AGENTS.md`（更新源两处说明）、`README.md`、`docs/ARCH.md`；版本号 `versionCode 23 → 24`、`versionName 2.3.2 → 2.3.3`

### 验证
- `node research/upd_verify.js`：两个源均 200，云源 `versionCode=23 versionName=2.3.2`、
  其 APK `app-2.3.2.apk` 200 / 5809751 字节 / PK 头 true，大小与 `size` 一致
- `pwsh -File scripts/check.ps1 -Publish` 退出码 0；验签通过；`versionCode=24 versionName=2.3.3`；
  交付包 `DouyinDL-APK/无水印下载_v2.3.3.apk`（旧 `v2.3.2` 本地包已移除）

### 未验证（真机没连）
- ⚠️ 真机「检查更新」走云源 / 云源不可用回退 GitHub 两条路径未实测（仅用 Node 探针模拟同样的请求与字段解析）
- ⚠️ 云源当前仍是 v2.3.2（`versionCode=23`），v2.3.3 发布到 GitHub 后由「取更高者」逻辑发现；
  云服务器侧的 `update.json` / APK 更新由云服务器窗口负责，未在本轮执行

## v2.3.4 嗅探标题过滤播放器按钮文案 · 2026-12-30 · lead

### 问题
- 真机在抖音页嗅探出的标题是「添加至稍后再看」（同标题被加后缀成「· 视频1」「· 视频2」），
  原因是 `WebSniffer.PROBE_JS` 的 `fromNearby` 把播放器控件文字当成了描述行

### 改动
- `WebSniffer.PROBE_JS`：
  - 新增 `NOISE` / `isNoise`：短句命中「稍后再看 / 添加至 / 清屏 / 连播 / 倍速 / 全屏 / 弹幕 / 不感兴趣 / 作者声明 / 打开APP …」等控件或导航词整行丢弃
  - 新增 `stripMeta`：剥掉抖音精选卡片行首的「时长 点赞数」与行尾的「@作者 · 日期」
  - `fromNearby` 改为收集候选行后优先取带 `#` 话题的、其次长度 ≥ 8 的，避免短按钮句抢先；祖先层数 7 → 8、单行上限 120 → 160
  - `fromSelectors` 结果同样过 `isNoise`
- 新增 `research/web_title_probe.js`：从 `WebSniffer.kt` 提取 `PROBE_JS`，用模拟 DOM 跑 3 条用例
- `AGENTS.md` 通用网页嗅探一节同步标题来源与过滤规则；版本号 `versionCode 24 → 25`、`versionName 2.3.3 → 2.3.4`；README 同步

### 验证
- `node research/web_title_probe.js`（需 `NODE_PATH` 指向含 `playwright-core` 的目录）：
  A 控件噪音 + 真实描述 → 取到描述 PASS；B 两张卡片各自标题且剥掉元信息 PASS；C 只有控件 → 不返回按钮文案 PASS
- `pwsh -File scripts/check.ps1 -Publish` 退出码 0；验签通过；`versionCode=25 versionName=2.3.4`；
  交付包 `DouyinDL-APK/无水印下载_v2.3.4.apk`（旧 `v2.3.3` 本地包已移除）
- 用 Playwright（PC UA）抓了 `www.douyin.com/jingxuan` 真实卡片结构，确认标题行形如
  `12:33 2820 <标题> @作者 · 1天前`，控件含 `稍后再看`

### 未验证（真机没连）
- ⚠️ 真机在抖音 App 内浏览页嗅探的实际标题未复测（本轮按真实卡片结构 + 模拟 DOM 验证）
- ⚠️ 云服务器侧 `update.json` / APK 仍为 v2.3.2，需云服务器窗口同步
