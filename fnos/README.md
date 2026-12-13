# Humite · 飞牛 fnOS 应用打包目录

本目录存放 Humite 针对飞牛 **fnOS (`.fpk`)** 应用中心的独立打包与生命周期配置，与根目录通用的 Docker 部署配置（`compose.yaml`、`docker/`）互不耦合。

## 目录结构

```text
fnos/
├── manifest                      # 应用元数据清单
├── ICON.PNG                      # 64×64 应用图标
├── ICON_256.PNG                  # 256×256 高清图标
├── config/
│   ├── privilege                 # 最小权限运行策略 (run-as=package)
│   └── resource                  # 共享目录与 Docker Compose 项目声明
├── wizard/
│   └── install                   # 安装向导（端口、密码、镜像源）
├── cmd/
│   ├── install_callback          # 初始化极简 .env 与持久化目录
│   └── main                      # 生命周期脚本 (start / stop / status)
└── app/
    ├── docker/
    │   └── docker-compose.yaml   # fnOS 容器编排模板
    └── ui/
        ├── config                # 桌面 Web 入口配置
        └── images/               # 入口图标资源
```

## 本地打包

直接执行仓库内置脚本即可自动下载/调用 `fnpack`（v1.3.4）并在 `dist-fpk/` 生成带版本号的 `.fpk` 安装包：

```bash
bash scripts/build-fpk.sh
```

若已安装飞牛官方 CLI 工具 `fnpack` 并导入开发者证书，也可在仓库根目录执行：

```bash
fnpack build -d fnos
```

生成的 `.fpk` 安装包可通过 fnOS「应用中心 → 手动安装」导入运行。

> 说明：单文件上传限制、批量上传数、暂存保留时长、3D 虚拟书库开关与自定义更新清单等参数无需在安装时配置，安装完成后可在页面 **设置 → 高级设置** 中在线调整并持久化到数据库。
