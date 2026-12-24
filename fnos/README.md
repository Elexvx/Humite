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
│   ├── install_init              # 安装前纯参数校验（不创建目录）
│   ├── install_callback          # 安装后在 TRIM_PKGVAR 内幂等创建子目录
│   ├── upgrade_init              # 升级前参数校验（复用 install_init）
│   ├── upgrade_callback          # 升级后幂等补齐 TRIM_PKGVAR 子目录（复用 install_callback）
│   └── main                      # 状态检查脚本（start/stop 由应用中心托管）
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

> 安全与网络说明：容器统一复用飞牛系统 `trim-default` 外部网络（不新建自定义 Docker bridge，且全部服务使用 `com-elexvx-humite-*` 独立名称以避免共享网络 DNS 冲突）；Web 服务端口默认绑定 `0.0.0.0:${wizard_http_port:-8080}:8080`（仅 IPv4），默认关闭公网 IPv6 监听以避免 HTTP 端口直接暴露至公网，外网访问建议通过飞牛 FN Connect 或 HTTPS 反向代理转发。
>
> 参数说明：单文件上传限制、批量上传数、暂存保留时长、3D 虚拟书库开关与自定义更新清单等参数无需在安装时配置，安装完成后可在页面 **设置 → 高级设置** 中在线调整并持久化到数据库。
