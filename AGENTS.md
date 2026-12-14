# Humite 仓库协作与发布规范

## 版本发布强约束（每次推送新版本必须遵守）

1. **必须先更新版本号，禁止重复推送旧版本 Tag**：
   - 执行 `node scripts/bump-version.mjs <X.Y.Z>` 同步更新仓库内全部版本号：
     - `package.json`
     - `apps/web/package.json`
     - `apps/server/pom.xml`
     - `fnos/manifest`
     - `README.md` 版本徽章
     - `tests/e2e-2fa/lib/config.mjs` 默认 JAR 回退路径
2. **必须写清楚更新内容**：
   - 在 `CHANGELOG.md` 顶部补充对应 `## v<X.Y.Z> (YYYY-MM-DD)` 小节，写清新增功能、修复与优化内容。
   - GitHub Release 会自动提取 `CHANGELOG.md` 中对应版本的说明作为 Release Notes。
3. **必须在本地完成测试、检查与构建验证（CI 打包流水线不再重复跑测试）**：
   - 运行前端检查与测试：`pnpm arch:check && pnpm typecheck && pnpm lint && pnpm test && pnpm build`
   - 运行后端检查与测试：`./apps/server/mvnw -f apps/server/pom.xml checkstyle:check test`（需确保测试库或 Docker 环境可用）
   - 构建飞牛 `.fpk` 安装包：`bash scripts/build-fpk.sh`
4. **必须生成并发布 Docker 镜像与飞牛 `.fpk` 到 GitHub**：
   - 提交代码后创建带注释的 Git Tag（如 `git tag -a v<X.Y.Z> -m "Release Humite v<X.Y.Z>"`），再将 `main` 分支与 `v<X.Y.Z>` Tag 推送到 `origin`。
   - `.github/workflows/docker.yml` 只做纯粹的打包与发布：验证版本号与 `CHANGELOG.md`、通过 `--platform=$BUILDPLATFORM` 单次交叉编译构建并推送多架构 Docker 镜像（`ghcr.io/johntao2004/humite:<X.Y.Z>`、`v<X.Y.Z>`、`latest`）、构建飞牛 `humite-v<X.Y.Z>.fpk`，并将 `.fpk`、`updates.json` 及更新日志一起发布到 GitHub Release。
