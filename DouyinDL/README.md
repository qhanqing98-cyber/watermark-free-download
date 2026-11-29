# 抖音下载 · Android App

把抖音里的**图文 / 视频无水印**内容存到手机相册。复制分享链接 → 打开 App → 解析 → 保存，全程不需要电脑。

---

## 一、安装

APK 位置：`抖音下载_v1.0.0.apk`（5.4 MB）

- **系统要求**：Android 8.0 (API 26) 及以上
- 把 APK 传到手机（微信文件传输助手 / 数据线 / 网盘都行），点击安装
- 首次安装需在系统里允许「安装未知来源应用」
- 应用名：**抖音下载**，包名 `com.pcxx.douyindl`

> 已用自签名证书签名（v2 方案），可直接安装。因为是自签名，部分手机管家会提示"未知开发者"，选择继续安装即可。

## 二、怎么用

**方式 A：复制链接（推荐）**

1. 在抖音里打开图文或视频 → 点「分享」→「复制链接」
2. 打开本 App，它启动时会**自动读取剪贴板**里的抖音链接
3. 点「开始解析」，几秒后看到九宫格图片预览
4. 点「全部保存到相册」，或点单张只存那一张

**方式 B：分享直达**

在抖音里点「分享」→「更多」→ 选择「抖音下载」，App 会自动打开并开始解析。

**保存位置**：手机相册的 `Pictures/抖音下载`（视频存到 `Movies/抖音下载`）

## 三、能解析什么

| 类型 | 结果 |
|---|---|
| 图文作品 | 全部原图，无抖音水印，九宫格预览，可单张或批量存 |
| 视频作品 | 无水印 MP4 直链，多档清晰度自动选最高 |
| 附带信息 | 标题、作者昵称、头像、封面 |

图文的图片本身就无水印（抖音的水印是客户端叠加的），视频取的是 Web 端播放地址，同样不带水印。

## 四、技术原理（关键点）

抖音在 2026 年已经封掉了绝大多数"纯请求"解析路径，本项目实测确认：

| 路径 | 结果 |
|---|---|
| `iesdouyin.com/share/video/{id}` 分享页 | ❌ 页面只回"抱歉出错了，请尝试在抖音内观看" |
| 页面内嵌 `_ROUTER_DATA` | ❌ 只剩页面配置，没有 `aweme_detail` 数据 |
| 老接口 `web/api/v2/aweme/iteminfo` | ❌ 返回 200 但空响应体 |
| `iesdouyin` detail 接口 | ❌ 403 blocked |
| 复制 detail URL 重放 | ❌ 200 但空体（`a_bogus` 签名与环境绑定） |
| **PC 详情页 `www.douyin.com/video/{id}`** | ✅ **完全可用** |

所以采用**真机 WebView 内拦截**方案，核心思路是"不自己造签名，让抖音自己算"：

```
用户粘贴链接
      ↓
① LinkParser        正则提取 URL → 短链 302 重定向 → 拿到 aweme_id
      ↓
② WebView 加载      https://www.douyin.com/video/{aweme_id}（PC UA）
      ↓
③ 注入 hook         抢在页面脚本前执行，劫持 XHR / fetch
      ↓
④ 页面自身请求      抖音 JS 算好 a_bogus 签名，调 /aweme/v1/web/aweme/detail/
      ↓
⑤ hook 捕获响应     通过 JSBridge 把 124KB 的 detail JSON 回传原生
      ↓
⑥ AwemeInfo.parse   抽取 images[].url_list / video.play_addr / bit_rate
      ↓
⑦ 展示 + 保存        Coil 预览（带 Referer），MediaStore 写入相册
```

**hook 注入走两条路互为备份**（`WebViewParser.kt`）：
1. `shouldInterceptRequest` 改写主文档 HTML，把 `<script>` 插到 `<head>` 最前面
2. `onPageStarted` / `onPageCommitVisible` / `onPageFinished` 三处 `evaluateJavascript`

**数据回传也是双通道**：`DYBridge.onData()` 优先，`console.log('DYHOOK::')` 兜底。

## 五、项目结构

```
DouyinDL/
├── settings.gradle.kts          依赖仓库（阿里云镜像加速）
├── build.gradle.kts             AGP 8.6.1 + Kotlin 1.9.24
├── gradle.properties            ⚠️ 含 android.overridePathCheck=true
├── local.properties             sdk.dir
├── keystore/douyindl.jks        签名证书（口令 douyindl2026）
└── app/src/main/
    ├── AndroidManifest.xml      权限 + 分享/链接入口
    ├── java/com/pcxx/douyindl/
    │   ├── App.kt               Application，配置 Coil 的 Referer
    │   ├── MainActivity.kt      界面与流程编排
    │   ├── LinkParser.kt        链接提取 + 短链重定向
    │   ├── WebViewParser.kt     ★ 核心：WebView 注入与拦截
    │   ├── AwemeInfo.kt         detail JSON 解析 + 去水印处理
    │   ├── Downloader.kt        MediaStore 写入相册
    │   └── ImageAdapter.kt      九宫格
    └── res/                     布局、主题、图标
```

## 六、重新构建

本机原本没有 Android 构建环境，已装好并迁到纯英文路径（用户目录含中文会让 AGP 直接拒绝构建）：

```
JDK 17      C:\Users\Public\dltc\jdk\jdk-17.0.2
Android SDK C:\Users\Public\dltc\sdk          (android-35 + build-tools 34.0.0)
Gradle 8.7  C:\Users\Public\dltc\gradle\gradle-8.7
依赖缓存    C:\Users\Public\dltc\gradle-home
```

构建命令：

```bash
cd /c/Users/Public/dltc/DouyinDL
export JAVA_HOME='C:\Users\Public\dltc\jdk\jdk-17.0.2'
export ANDROID_HOME='C:\Users\Public\dltc\sdk'
export GRADLE_USER_HOME='C:\Users\Public\dltc\gradle-home'
/c/Users/Public/dltc/gradle/gradle-8.7/bin/gradle.bat assembleRelease
```

产物：`app/build/outputs/apk/release/app-release.apk`

> 修改源码后，把工作区 `DouyinDL/` 同步到 `C:\Users\Public\dltc\DouyinDL` 再构建（纯英文路径）。

## 七、已知限制

1. **图文链路已真机实测通过**（2026-11-29 所有者确认：无水印、可正常保存）：图文与视频走同一个 detail 接口、同一套 hook，仅字段不同（`images` 数组）。v1.2.0 起取图顺序为 `url_list`（网页展示图）优先，并过滤掉 URL 带 `watermark=1` 的变体。若日后抖音改动导致图文又有水印，请反馈具体链接或「复制原始数据」的结果。
2. **依赖抖音网页端**：抖音调整 detail 接口或加强风控时可能需要更新 hook。切换 `www.douyin.com/note/{id}` 的兜底逻辑已内置。
3. **人类检测**：抖音偶尔会弹安全验证，此时会自动展开网页让你手动完成，等待时间延长到 3 分钟。验证一次后 Cookie 落盘，通常长期有效。
4. **首次解析稍慢**：要等 WebView 加载完 PC 页面（约 3-8 秒）。
5. **需要网络**：解析和下载都走网络，无离线能力。
6. 仅限个人学习与备份公开内容使用，请勿用于商业用途或传播他人作品。

---

## 八、v1.2.0 更新：水印问题

### 1. 视频：已用抽帧实测确认无水印

把同一条视频的两个地址各下载前 6MB、抽出同一帧画面比对：

| 字段 | 画面内容 |
|---|---|
| `video.play_addr` | **干净，无水印** |
| `video.download_addr` | 左上角带「抖音 logo + 抖音号 + 昵称」 |

代码的候选列表里**只放 `play_addr` 系**，从未使用 `download_addr`，所以视频这条链路本来就是干净的。

顺带实测排除的两个嫌疑：

- **下载时的 UA 不影响返回内容**：同一 URL 用 PC UA / Android UA 各下 1MB，MD5 完全一致。只有不带 Referer 才 403。
- **老接口 `aweme/v1/play/?video_id=...` 无效**：302 后指向的文件与 `play_addr` 是同一个文件。

### 2. 图文：修正取图顺序 + 过滤 watermark=1

在原始 JSON 中确认：**URL 带 `watermark=1` 参数即带水印版本**（`video.download_addr.url_list` 的第三条就是这个形式）。

按抖音一贯规律（展示用途不带水印、下载用途带水印），把图文取图顺序改为 `url_list` 优先：

```kotlin
val ul = pickClean(img.optJSONArray("url_list"))          // 网页展示图，优先
val dl = pickClean(img.optJSONArray("download_url_list")) // App 保存图，兜底
val url = if (!ul.isNullOrBlank()) ul else dl
```

`pickClean()` 会跳过带 `watermark=1` 的变体，全带水印时才退回。

### 3. 其他改进

- 遇到人类检测时**自动展开网页**并给出黄色提示条，等待时间从 30 秒延长到 **3 分钟**；验证用 Cookie 会落盘
- 新增「复制原始数据」按钮（诊断模式下），一键把捕获到的完整 JSON 复制到剪贴板，便于反馈字段结构
- 修掉一处 WebView 未销毁的泄漏；JSBridge 回调统一切回主线程

### 4. 构建路径已放开（可在 D 盘原地构建）

`android.overridePathCheck=true` 实测有效，**不必再同步到 C 盘英文路径**：

```bash
cd "/d/桌面/dypicture/DouyinDL"
export JAVA_HOME='C:\Users\Public\dltc\jdk\jdk-17.0.2'
export ANDROID_HOME='C:\Users\Public\dltc\sdk'
export ANDROID_SDK_ROOT='C:\Users\Public\dltc\sdk'
export GRADLE_USER_HOME='C:\Users\Public\dltc\gradle-home'
/c/Users/Public/dltc/gradle/gradle-8.7/bin/gradle.bat assembleRelease
```

> 验签时保持在项目目录内用相对路径。切到别的目录后 Java 会把 `/d/...` 解析成 `\d\...` 而报找不到文件。
