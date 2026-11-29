# 无水印下载 · Android App

把**抖音 / 小红书**里的图文、视频无水印内容存到手机相册。复制分享链接 → 打开 App → 解析 → 保存，全程不需要电脑。

- 包名 `com.pcxx.douyindl`（沿用旧名，可覆盖安装旧版）
- 当前版本 **v1.3.0**（多平台重构）；安装包：`DouyinDL-APK/无水印下载_v1.3.0.apk`

---

## 一、怎么用

**方式 A：复制链接（推荐）**

1. 在抖音 / 小红书里打开作品 → 点「分享」→「复制链接」
2. 打开本 App，启动时会**自动读取剪贴板**
3. 点「开始解析」→ 有几条链接就出几张卡片（**支持一次粘贴多条，两个平台混着也行**）
4. 点卡片上的「全部保存到相册」，或点单张只存那一张

**方式 B：分享直达**：在抖音 / 小红书里「分享 → 更多」→ 选「无水印下载」，App 自动打开并解析。

**保存位置**

| 平台 | 图片 | 视频 |
|---|---|---|
| 抖音 | `Pictures/抖音下载` | `Movies/抖音下载` |
| 小红书 | `Pictures/小红书下载` | `Movies/小红书下载` |

## 二、支持情况

| 平台 | 图文 | 视频 | 实况照片 |
|---|---|---|---|
| 抖音 | ✅ | ✅ | — |
| 小红书 | ✅ 真机实测通过 | ⚠️ 已实现，**未实测**（缺样本） | ⚠️ 已实现，**未实测** |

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

设计细节、平台差异对照表、加新平台的标准动作见 `docs/ARCH.md`；踩过的坑见 `docs/PITFALLS.md`。

## 四、项目结构

```
AGENTS.md            给 AI / 协作者的硬规则（改代码前先读）
docs/ARCH.md         架构导读：分层、数据流、平台差异
docs/PITFALLS.md     19 条已踩过的坑，每条带「怎么验证」
docs/TESTING.md      验证记录（含未验证清单）
scripts/check.ps1    一条命令：构建 + 产物校验 + 验签 + 版本号
research/            抓取探针（Playwright / Node），复现结论用
DouyinDL/            源码（Kotlin 单模块）
  app/src/main/java/com/pcxx/douyindl/
    ui/          MainActivity · PostAdapter · MediaAdapter
    platform/    Platforms（注册表）· douyin/ · xhs/
    model/       Platform · MediaPost · MediaItem
    core/        Diag · Http · PageJson · Urls
    download/    Downloader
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

1. **小红书视频 / 实况照片未实测**：字段按公开结构实现（`video.media.stream.h264[].masterUrl`、
   `originVideoKey`、`livePhoto`），项目里还没有样本。给一条视频分享链接即可收口。
2. **依赖平台网页端**：抖音改 detail 接口或加强风控、小红书改页面结构时，需要更新对应的
   `platform/{douyin,xhs}` 解析代码。
3. **抖音首次解析稍慢**（3–8 秒）；小红书约 1 秒。
4. **人类检测**：抖音偶尔弹安全验证，会自动展开网页并延长等待到 3 分钟；验证一次后 cookie 落盘。
5. 需要网络，无离线能力；仅限个人学习与备份公开内容，请勿用于商业用途或传播他人作品。
