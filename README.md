# LiteTodoList

LiteTodoList 是一款可离线使用的 Android 日程应用，支持待办、重复模板、事件、分类和日历。可选用自托管的 Ktor 服务端同步多台设备的数据。

> [!WARNING]
> 项目包含大量未经审查的 AI 生成代码。首版发布前，数据格式和同步协议可能变更，旧数据不会自动迁移。升级前请备份数据，并同步更新客户端和服务端。

## 运行 Android 客户端

连接 Android 设备或启动模拟器后，在仓库根目录运行以下 PowerShell 命令。macOS 和 Linux 将 `.\kotlin.bat` 替换为 `bash ./kotlin`。

```powershell
.\kotlin.bat run -m android-app
```

## 可选同步服务

本地开发时，在另一个 PowerShell 窗口生成并查看临时令牌，然后启动服务端。

```powershell
$env:LITE_TODO_TOKEN = [guid]::NewGuid().ToString()
$env:LITE_TODO_TOKEN
.\kotlin.bat run -m server
```

服务端默认监听 `127.0.0.1:8080`，数据保存在 `.local/server-state.json`。在客户端「同步设置」中填写服务器地址和上述令牌，点击「同步」即可上传已有的离线编辑。同一台电脑上的 Android 模拟器使用 `http://10.0.2.2:8080`。

### Docker 部署

在仓库根目录的 `.env` 中设置 `LITE_TODO_TOKEN`，重启时沿用同一令牌。

```sh
docker compose up -d --build
```

默认仅开放本机端口 `127.0.0.1:8080`，数据保存在 `server-data` 命名卷中。远程访问建议使用 HTTPS 反向代理。

## 构建与测试

```powershell
.\kotlin.bat test -p jvm
.\kotlin.bat test -p android
.\kotlin.bat build -p android
```
