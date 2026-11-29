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
