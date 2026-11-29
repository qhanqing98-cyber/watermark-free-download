# 抖音下载 v1.2.0 · 水印问题定位与修复

> **2026-11-29 更新**：所有者已在真机上实测图文链接，解析与保存均可用、无水印。本文档第二节「需要你做的一件事」与第五节「未验证」中的图文项已闭环，详细记录见 `docs/TESTING.md`。以下内容保留为当轮的原始记录。

## 一句话结论

**视频的水印问题已在技术上排除**（实测抽帧：`play_addr` 画面干净，`download_addr` 才带水印，而代码只用前者）。
**图文的水印做了针对性修复**（URL 参数 `watermark=1` 是带水印版；同时把取图顺序从 `download_url_list` 改为 `url_list`）——这一条**还没有真机实测**，需要你验证。

---

## 一、本轮做了什么

### 1. 用抽帧实测，确定了视频水印的真实规则

不再靠猜，直接把同一条视频的两个地址下载下来、抽出同一帧画面比对：

| 字段 | 抽帧结果 | 结论 |
|---|---|---|
| `video.play_addr` | 画面**完全干净** | ✅ 无水印 |
| `video.download_addr` | 左上角有「抖音 logo + 抖音号 360048944 + 昵称 苏坡（三角洲行动）」 | ❌ 带水印 |

抽帧对比图保存在 `research/` 同级的 `C:\Users\Public\dltc\tmp\f_play.png` 与 `f_dl.png`。

**当前代码的候选列表里只放 `play_addr` 系，从来没用过 `download_addr`**，所以视频这一侧本来就是干净的。

顺带排除了两个嫌疑：

- **下载时的 UA 不影响内容**：同一个 URL 用 PC UA / Android UA 各下 1MB，MD5 完全一致（`a5dcf6372af488fb222811faa894ffa5`）。只有「不带 Referer」才会 403。
- **`aweme/v1/play/?video_id=...` 老接口无效**：302 之后指向的文件和 `play_addr` 是**同一个文件**，换不出无水印版本。

### 2. 找到图文水印的可疑点并修复

在抓到的原始 JSON 里搜 `watermark` 字样，发现两类线索：

```
share_url: ...?video_id=xxx&line=0&ratio=540p&watermark=1&media_type=4...
download_addr.url_list[2]: ...?ratio=540p&watermark=1&...
```

**URL 带 `watermark=1` 参数的就是带水印版本**，这一点在同一个 JSON 里得到了交叉印证：
`video.download_addr.url_list` 的前两条是 CDN 直链（干净），**第三条**才是带 `watermark=1` 的。

同时按抖音一贯的产品逻辑（"展示用途不带水印、下载用途带水印"，视频侧已经证实），
图文作品里 `url_list` 是**网页展示图**、`download_url_list` 是 **App 内保存用图**，后者更可能预先叠加了平台水印。

而旧代码的取图顺序恰好是**反的**（优先 `download_url_list`）。本轮做了两处修改：

```kotlin
// 修改前：优先 download_url_list（App 保存用图）
var url = firstOf(img.optJSONArray("download_url_list"))
if (url.isNullOrBlank()) url = firstOf(img.optJSONArray("url_list"))

// 修改后：优先 url_list（网页展示图），并且都先过滤掉 watermark=1 的变体
val ul = pickClean(img.optJSONArray("url_list"))
val dl = pickClean(img.optJSONArray("download_url_list"))
val url = if (!ul.isNullOrBlank()) ul else dl
```

新增的 `pickClean()` 会遍历整个数组，**优先返回不带 `watermark=1` 的那条**，只有全带水印时才退回。

### 3. 人类检测（安全验证）不再需要手动开诊断模式

上一版必须手动打开「诊断模式」才能看到网页、完成滑块。这一版改成自动：

- 页面出现验证特征文案，**或**超过 8 秒还没取到数据 → 自动把网页视图展开
- 出现黄色提示条：「↓ 请在此完成安全验证」
- 等待时间自动从 30 秒**延长到 3 分钟**，留足操作时间
- 验证用的 Cookie 会 `flush()` 落盘，**通常验证一次后长期有效**

### 4. 新增「复制原始数据」按钮

诊断模式下多了一个按钮，一键把**捕获到的完整原始 JSON** 复制到剪贴板。
如果图文还有水印，把这个粘给我，我就能直接看到字段的真实结构，不用再猜。

---

## 二、需要你做的一件事

图文那条修改是**基于规律的推断，没有真机实测**——我尝试了 4 轮自动抓取（搜索页、推荐流滚动 22 轮、多关键词），
推荐流 50 个作品**全是视频**，始终没捞到一条图文样本。

所以请你**拿一条真实的图文链接试一下**：

- ✅ 干净了 → 收工
- ❌ 还有水印 → **把那条分享链接发我**（我本地能直接解析出完整字段，一次定位）
  或者用 App 里的「复制原始数据」把 JSON 粘给我

顺便确认一下：**水印具体长什么样？**（是"抖音 logo + 昵称 + 抖音号"那种平台水印，还是作者自己叠在画面上的字）
如果是作者自己加进图片里的，那属于画面内容，技术上无法去除。

---

## 三、文件与构建

### 交付物

| 路径 | 说明 |
|---|---|
| `D:\桌面\dypicture\DouyinDL-APK\抖音下载_v1.2.0.apk` | **装这个**，5.4 MB，v2 签名 |
| `D:\桌面\dypicture\DouyinDL\` | 源码 |
| `D:\桌面\dypicture\research\` | 验证脚本与抓取样本（含 `analyze.js` 字段分析工具） |

旧版已改名保留：`抖音下载_v1.1.0_有验证无提示版.apk`。**同一签名，可直接覆盖安装，不用卸载。**

### 构建命令（原地可用，路径含中文也没问题）

```bash
cd "/d/桌面/dypicture/DouyinDL"
export JAVA_HOME='C:\Users\Public\dltc\jdk\jdk-17.0.2'
export ANDROID_HOME='C:\Users\Public\dltc\sdk'
export ANDROID_SDK_ROOT='C:\Users\Public\dltc\sdk'
export GRADLE_USER_HOME='C:\Users\Public\dltc\gradle-home'
/c/Users/Public/dltc/gradle/gradle-8.7/bin/gradle.bat assembleRelease
```

产物：`app\build\outputs\apk\release\app-release.apk`

> 注意：`cd` 换目录后 apksigner/aapt2 用相对路径会找不到文件（Java 会把 `/d/` 解析成 `\d\`），
> 验签时保持在项目目录内、用相对路径即可。

---

## 四、本轮改动的文件

| 文件 | 改动 |
|---|---|
| `AwemeInfo.kt` | 新增 `pickClean()`；图片改为 `url_list` 优先；视频候选同样过滤 `watermark=1`；增加 IMG/VID 诊断输出 |
| `WebViewParser.kt` | 验证页自动识别 + 回调；超时可动态延长（30s → 180s）；`CookieManager.flush()`；修掉 WebView 未销毁的泄漏；JSBridge 回调切回主线程；暴露 `lastRawJson` |
| `MainActivity.kt` | 接验证回调（自动展开网页 + 提示）；新增「复制原始数据」 |
| `activity_main.xml` | 新增 `tvVerifyTip` 提示条与复制按钮，`webHost` 改为按权重占满剩余空间 |
| `strings.xml` | 新增验证提示与复制相关文案 |
| `build.gradle.kts` | versionCode 3 / versionName 1.2.0 |

---

## 五、已验证 / 未验证

**已验证**
- ✅ 视频 `play_addr` 无水印（抽帧实测，非推断）
- ✅ `download_addr` 带水印（抽帧实测）
- ✅ UA / Referer 对 CDN 返回内容的影响（MD5 比对）
- ✅ 老接口 `aweme/v1/play` 与 `play_addr` 指向同一文件
- ✅ APK 构建成功、v2 签名通过、新代码（`pickClean`、`watermark=1`、`tvVerifyTip`、`lastRawJson`）已确认打进 dex

**未验证**
- ⚠️ 图文 `url_list` 是否真的不带水印 —— 缺样本，靠规律推断
- ⚠️ 验证提示条的实际显示效果与 3 分钟等待是否够用
