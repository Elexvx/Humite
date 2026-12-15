# 更新日志 / Changelog

本文件记录 Humite 每个正式版本的更新内容。所有版本号遵循 [SemVer](https://semver.org/) 规范。

## v1.3.1 (2026-12-16)

### 飞牛 fnOS 商店上架适配 (fnOS Store & Signing)
- **统一注册包名 `com.elexvx.humite`**：将 [fnos/manifest](fnos/manifest)、[fnos/app/ui/config](fnos/app/ui/config) 与 [fnos/config/resource](fnos/config/resource) 中的应用标识、桌面入口 ID 与共享目录授权统一对齐为 `com.elexvx.humite`，并补充 `distributor=elexvx`。
- **支持正式签名打包**：更新 [scripts/build-fpk.sh](scripts/build-fpk.sh) 按 `manifest` 中的 `appname` 动态读取产物并生成 `humite-v<version>.fpk`，结合本地及 GitHub Secrets 开发者证书产出可直接提交飞牛应用中心审核的正式签名 `.fpk` 安装包。

## v1.3.0 (2026-12-15)

### 优化与性能 (Improvements & Performance)
- **文章摘要预计算与规范化索引（`V15` 迁移）**：新增 `V15__article_excerpt_and_normalized_term_indexes.sql`，在 `articles` 表持久化预计算摘要并建立可见性索引，同时为 `series` 与 `tags` 添加基于 NFKC 规范化的函数索引，大幅减少列表页全量 HTML 拉取与重复词条查询开销。
- **发现页布局一致性修复**：统一「发现」页（`/discover`）中「推荐」、「书单」与「文章合集」三个标签页的区块垂直间距（`DISCOVER_SECTION_STACK_SX`），消除切换标签页时标题与空状态卡片间距不一致的问题。
- **多进程扫描与架构解耦**：通过 PostgreSQL 咨询锁防止 `api` 与 `worker` 重复扫描书库（并在 `compose.yaml` 默认关闭 `api` 侧重复目录监听）；完成前后端模块边界重构，新增 `ArchitectureFitnessTest` 与前端 `pnpm arch:check` 架构适应度门禁（零循环依赖、零跨层反转、共享契约校验）。

### 安全加固 (Security)
- **登录限流与加密/网络校验收口**：强化登录失败限流按账号与 IP 分桶防护，防止随机用户名洪泛驱逐真实账号限流状态；统一主密钥加解密工具（`MasterKeyTextCipher`）与公网出站地址校验（`PublicNetworkAddressValidator`），并在 `docker/compose.socket-proxy.yaml` 明确单租户/可信运维边界提示。

## v1.2.2 (2026-12-14)

### 构建与发布加速 (Build & Release Optimization)
- **打包流水线与测试解耦**：移除 [docker.yml](.github/workflows/docker.yml) 中的 `verify-web` 与 `verify-server` 测试任务，仅在 `v*` 标签推送及手动触发时执行纯打包与发布（多架构 Docker 镜像 + 飞牛 `.fpk` + Release）；所有测试统一在本地提交前执行。
- **单次原生交叉编译多架构镜像**：在 [humite.Dockerfile](docker/humite.Dockerfile) 的 `web-build` 与 `server-build` 阶段启用 `--platform=$BUILDPLATFORM`，避免在 QEMU 模拟的 `linux/arm64` 环境下重复编译前端产物与 Spring Boot JAR，大幅缩短镜像构建耗时。
- **适配 Node.js 26 官方镜像**：由于 Node.js 26 移除了内置 `corepack`，改为在 Docker 构建中读取 `package.json` 的 `packageManager` 字段直接通过 `npm install -g` 安装对应版本 `pnpm`。

## v1.2.1 (2026-12-14)

### 工程与运行时升级 (Tooling & Runtime)
- **Node.js 升级至 v26（最新稳定 LTS）**：将工程 `engines.node`、Docker 构建基础镜像（`node:26-bookworm-slim`）、`@types/node`（`26.6.12`）与 GitHub Actions 构建环境统一升级至 Node.js 26。
- **GitHub Actions 运行时升级**：将 `actions/checkout`（`v7`）、`actions/setup-node`（`v7`）、`actions/setup-java`（`v6`）、`pnpm/action-setup`（`v6`）、`actions/upload-artifact`（`v7`）与 `actions/download-artifact`（`v8`）升级至原生支持 Node 24 运行时的最新版本，消除 CI 弃用告警。

## v1.2.0 (2026-12-14)

### 新增功能 (Features)
- **多格式电子书与漫画支持**：在原有 `EPUB`、`PDF` 基础上新增支持 `MOBI`、`AZW`、`AZW3`、`KFX`、`FB2`、`TXT`、`CBZ`、`DJVU`，提供对应格式解析器与文本/漫画阅读视图。
- **书库导入导出与目录监听 (`Library Transfer`)**：新增基于 ZIP 归档的整库/筛选导出（支持按分类、格式与书名目录组织）与流式/分片导入，记录导入导出任务历史（`library_transfer_jobs`），并新增 NAS 书库目录监听自动入库（`LibraryRootWatchService`）。
- **发现页智能推荐专题**：新增发现页自动整理推荐（规则归类专题 + 按需触发 AI 智能策划书架），支持专题详情页浏览。
- **运行时高级设置 (`Advanced Settings`)**：将单文件上传大小限制、批量上传数、暂存保留时长、回收站/版本保留天数、3D 虚拟书库开关与自定义更新清单地址持久化到数据库，可在「设置 → 高级设置」在线调整，不再依赖繁琐的 `.env` 环境变量。
- **飞牛 fnOS (`.fpk`) 打包支持**：新增 `fnos/` 应用包工程配置（含安装向导、共享存储挂载、Docker Compose 编排与桌面入口）及自动化 `.fpk` 打包流程。

### 改进与优化 (Improvements)
- **数据库与性能**：新增 `V14` 数据库迁移，补充外键与高频反向查询索引，提升大书库查询性能。
- **部署与安全加固**：精简 `compose.yaml` 与 `README.md`，内置镜像版本写入 `/app/VERSION`，整合 AI/文章/用户/编目控制器入口，并强化外部链接 SSRF/DNS 校验。
- **发布自动化**：每次版本发布均校验版本号一致性，自动构建多架构 Docker 镜像（`linux/amd64`、`linux/arm64`）与飞牛 fnOS `.fpk` 安装包，并随附更新日志发布至 GitHub Release。

## v1.1.2 (2026-12-07)

- 将构建版本号写入镜像 `/app/VERSION` 并剥离继承的环境变量覆盖，修复应用内版本识别问题。

## v1.1.1 (2026-12-07)

- 将当前发布合并进静态 `updates.json` 更新清单，并清理前端测试中的 jsdom 定时器。

## v1.1.0 (2026-12-07)

- 新增无密钥 NAS 更新检查、基于 Docker Socket Proxy 的应用内一键自升级，以及前端构建产物体积瘦身。

## v1.0.0 (2026-11-23)

- 首个正式版本发布：支持 EPUB/PDF 典藏管理、Three.js 明代二层三维「观文藏阁」、纸感双引擎阅读器、网页文章剪藏、个人笔记/划线隔离、加密书库与登录 2FA。
