# 源码目录（DouyinDL）

这个子目录只放 Android 源码。**文档统一在仓库根**，避免两份 README 内容漂移：

- 安装 / 使用 / 已支持平台 / 构建命令 → [`../README.md`](../README.md)
- 架构与加新平台的动作 → [`../docs/ARCH.md`](../docs/ARCH.md)
- 踩过的坑（每条带怎么验证） → [`../docs/PITFALLS.md`](../docs/PITFALLS.md)
- 验证记录 → [`../docs/TESTING.md`](../docs/TESTING.md)
- 改代码前的硬规则 → [`../AGENTS.md`](../AGENTS.md)

一条命令构建 + 校验：`pwsh -File ../scripts/check.ps1`
