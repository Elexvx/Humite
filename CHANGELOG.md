# 更新日志 / Changelog

本文件记录 Humite 每个正式版本的更新内容。所有版本号遵循 [SemVer](https://semver.org/) 规范。

## v1.0.0 (2026-12-16)

### Elexvx 组织首个正式版本发布 (Initial Elexvx Release)
- **组织迁入与全链路基线对齐**：项目正式归属 `Elexvx` 组织（`https://github.com/elexvx/Humite`），容器镜像、更新检查默认源（`ghcr.io/elexvx/humite`）、Docker Compose 编排、发布清单脚本及飞牛 fnOS 应用标识（`com.elexvx.humite`、`distributor=elexvx`）全面对齐，并清理历史测试性发布记录，以 `v1.0.0` 作为全新发布基线。
- **受控典藏与多格式支持**：支持 `EPUB`、`PDF`、`MOBI`、`AZW`、`AZW3`、`KFX`、`FB2`、`TXT`、`CBZ`、`DJVU` 电子书/漫画及网页文章剪藏，具备 SHA-256 去重、Thema 分类、在线书目补全、全库导入导出、NAS 目录监听及咨询锁防并发扫描。
- **观文藏阁三维书楼**：内置 Three.js 明代二层三维藏书楼，真实藏书 1:1 上架，支持漫游寻书与每日读书签。
- **沉浸阅读与知识图谱**：纸感双引擎阅读器、自定义字体、多色划线批注、AI 辅助编目与全馆知识图谱。
- **隐私隔离与安全加固**：多成员权限共享书库与账号隔离笔记，支持端到端加密书库、登录 2FA、分桶限流防护及主密钥文本加密存储。
- **部署与飞牛 fnOS 商店适配**：提供单次交叉编译的多架构 Docker 镜像（`linux/amd64`、`linux/arm64`）、应用内一键升级及正式签名的飞牛 fnOS `.fpk` 安装包。
