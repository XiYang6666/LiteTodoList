# LiteTodoList

可离线使用的 Android 日程应用，支持待办、重复模板、事件、分类和日历，可选自托管 Ktor 服务端在多设备间同步。

> [!TIP]
> AI Slop 警告
> 
> 本项目大部分代码使用[溜溜梅](https://zh.wikipedia.org/wiki/%E5%A4%A7%E5%9E%8B%E8%AF%AD%E8%A8%80%E6%A8%A1%E5%9E%8B)生成.

## 快速开始

以下命令在仓库根目录的 PowerShell 中执行，macOS 和 Linux 将 `.\kotlin.bat` 替换为 `bash ./kotlin`。

```powershell
# 运行 Android 客户端（需连接设备或启动模拟器）
.\kotlin.bat run -m android-app

# 启动同步服务（另开窗口）
$env:LITE_TODO_TOKEN = [guid]::NewGuid().ToString(); $env:LITE_TODO_TOKEN
.\kotlin.bat run -m server
```

服务端默认监听 `127.0.0.1:8080`，数据存于 `.local/server-state.json`。在客户端「同步设置」中填写服务器地址和令牌即可同步，模拟器访问本机使用 `http://10.0.2.2:8080`。

## Docker 部署

在 `.env` 中设置 `LITE_TODO_TOKEN` 后执行 `docker compose up -d --build`。默认只绑定 `127.0.0.1:8080`，数据存于 `server-data` 卷，远程访问建议经 HTTPS 反向代理。

## 测试

```powershell
.\kotlin.bat test -p jvm
.\kotlin.bat test -p android
.\kotlin.bat build -p android
```

## 模型用量

下方卡片由 [codex-usage-card](https://github.com/XiYang6666/codex-usage-card) 生成，仅统计生成卡片的电脑上保留的本项目 Codex 会话。多人协作时，建议只在一台电脑上启用自动更新。

如需维护卡片，请准备好 Git、Python 3.9+ 和 uv，在本仓库根目录执行：

```powershell
uv tool install git+https://github.com/XiYang6666/codex-usage-card.git
codex-usage-card install
```

安装后，Git 的 `pre-commit` 钩子会在提交前刷新并暂存 `assets/codex-usage.svg`。重新克隆仓库后需再次运行 `codex-usage-card install`。只想查看本机统计时，运行 `codex-usage-card stats` 即可。

![本机 Codex 项目会话的模型用量统计](assets/codex-usage.svg)
