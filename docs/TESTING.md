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
