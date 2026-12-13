<div align="center">

<img src="docs/assets/humite-logo.svg" width="116" height="116" alt="Humite" />

# Humite · 书林

**让好书相聚，让阅读归于自己**

Self-hosted NAS ebook & article library with 3D Ming Pavilion, dual-engine reader & private spaces

[![Version](https://img.shields.io/badge/Version-v1.2.1-D97706?style=flat-square)](https://github.com/johntao2004/Humite/releases)
[![GHCR](https://img.shields.io/badge/GHCR-humite-0EA5E9?style=flat-square&logo=docker&logoColor=white)](https://github.com/johntao2004/Humite/pkgs/container/humite)
[![CI](https://img.shields.io/github/actions/workflow/status/johntao2004/Humite/ci.yml?branch=main&style=flat-square&label=CI)](https://github.com/johntao2004/Humite/actions/workflows/ci.yml)
[![License](https://img.shields.io/badge/License-MIT-914832?style=flat-square)](LICENSE)

</div>

> 为什么叫「Humite · 书林」？  
> 英文 **Humite** 是一种呈暖琥珀色泽的天然矿晶；中文 **「书林」** 喻聚典成林、各得其所。它把存放在 NAS 里的 **EPUB**、**PDF** 与网页文章收拢成一座全家共享典藏、个人空间严格隔离的数字藏书阁。

---

## 核心功能

- **受控典藏**：支持 EPUB / PDF 入库、SHA-256 去重、Thema 分类与在线书目补全，改写原件前保留版本可回滚。
- **观文藏阁**：内置 Three.js 明代二层三维书楼，真实藏书 1:1 上架，支持漫游寻书与每日读书签。
- **沉浸阅读**：纸感双引擎阅读器、自定义字体、网页文章剪藏、多色划线批注与全馆知识图谱。
- **隐私隔离**：多成员权限共享书库；阅读进度、划线与笔记按账号隔离，支持端到端加密书库与 2FA。

---

## 快速部署

需要 **Docker** 与 **Docker Compose v2**。

```bash
git clone https://github.com/johntao2004/Humite.git humite
cd humite
bash docker/deploy.sh
```

启动后访问 **`http://localhost:8080/setup`** 创建首个 **Owner** 账号。

- **自动生成 `.env`**：首次运行 `bash docker/deploy.sh` 时会自动生成极简 `.env`（包含随机 `POSTGRES_PASSWORD`、端口和书库路径）；若手动启动，请在根目录新建 `.env` 设置 `POSTGRES_PASSWORD` 与 `HUMITE_LIBRARY_MAIN`，然后运行 `docker compose up -d`。
- **应用内一键升级**：默认不挂载 `docker.sock`；如需在设置页直接一键升级，运行 `bash docker/deploy.sh --self-update-proxy`（关闭执行 `--disable-self-update`）。
- **国内镜像与多目录**：可在 `.env` 中替换 `HUMITE_IMAGE` 为加速镜像源；多书库挂载见 [`compose.multi-root.example.yaml`](docker/compose.multi-root.example.yaml)。

---

## 观文藏阁

<table>
  <tr>
    <td width="50%" align="center">
      <img src="docs/assets/screenshots/ming-library-upper.png" width="100%" alt="二层回廊与盘龙藻井" />
      <br />
      <sub><b>二层回廊与盘龙藻井</b></sub>
    </td>
    <td width="50%" align="center">
      <img src="docs/assets/screenshots/ming-library-gate.png" width="100%" alt="宫门入阁 · 文华殿重檐庑殿" />
      <br />
      <sub><b>宫门入阁 · 文华殿重檐庑殿</b></sub>
    </td>
  </tr>
  <tr>
    <td width="50%" align="center">
      <img src="docs/assets/screenshots/ming-library-hall.png" width="100%" alt="殿堂书林 · 御座中厅与两翼书架" />
      <br />
      <sub><b>殿堂书林 · 御座中厅与两翼书架</b></sub>
    </td>
    <td width="50%" align="center">
      <img src="docs/assets/screenshots/ming-library-courtyard.png" width="100%" alt="山水御苑 · 金水玉桥与四时天色" />
      <br />
      <sub><b>山水御苑 · 金水玉桥与四时天色</b></sub>
    </td>
  </tr>
  <tr>
    <td width="50%" align="center">
      <img src="docs/assets/screenshots/ming-library-shelf.png" width="100%" alt="循架寻书 · 1:1 真实书目与一册近观" />
      <br />
      <sub><b>循架寻书 · 1:1 真实书目与一册近观</b></sub>
    </td>
    <td width="50%" align="center">
      <img src="docs/assets/screenshots/ming-library-reading-card.png" width="100%" alt="观文拾签 · 每日读书签与四时景致" />
      <br />
      <sub><b>观文拾签 · 每日读书签与四时景致</b></sub>
    </td>
  </tr>
</table>

---

## 阅读与编目

<table>
  <tr>
    <td width="50%" align="center">
      <img src="docs/assets/screenshots/humite-library-desktop.png" width="100%" alt="藏书楼 · 书架视图与多维筛选" />
      <br />
      <sub><b>藏书楼 · 书架视图与多维筛选</b></sub>
    </td>
    <td width="50%" align="center">
      <img src="docs/assets/screenshots/humite-reader.png" width="100%" alt="双栏纸感阅读器 · 多色划线与批注" />
      <br />
      <sub><b>双栏纸感阅读器 · 多色划线与批注</b></sub>
    </td>
  </tr>
  <tr>
    <td width="50%" align="center">
      <img src="docs/assets/screenshots/humite-knowledge-graph.png" width="100%" alt="全馆知识图谱 · 跨书概念溯源" />
      <br />
      <sub><b>全馆知识图谱 · 跨书概念溯源</b></sub>
    </td>
    <td width="50%" align="center">
      <img src="docs/assets/screenshots/humite-articles.png" width="100%" alt="文章馆藏 · 网页剪藏与合集归档" />
      <br />
      <sub><b>文章馆藏 · 网页剪藏与合集归档</b></sub>
    </td>
  </tr>
</table>

---

## 常用配置

`.env` 仅保留部署必需的少数基础设施变量；上传限制、保留周期、3D 书库开关、更新清单地址等运行时参数均已移至页面 **设置 → 高级设置** 中在线配置并持久化到数据库：

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `POSTGRES_PASSWORD` | **必填** | 数据库密码（`deploy.sh` 自动生成） |
| `HUMITE_LIBRARY_MAIN` | `./data/library` | 宿主机藏书目录 |
| `HUMITE_HTTP_PORT` | `8080` | Web 访问端口 |
| `HUMITE_COOKIE_SECURE` | `false` | 可选：仅经 HTTPS 反代访问时设为 `true` |
| `HUMITE_IMAGE` | `ghcr.io/johntao2004/humite:latest` | 可选：Docker 镜像地址（可替换为加速源） |

---

## 开源许可

[MIT License](LICENSE) · 随附字体署名见 [`FONT_SOURCES.md`](apps/web/public/fonts/FONT_SOURCES.md)
