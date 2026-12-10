# LiteTodoList

LiteTodoList 的 monorepo 包含以下模块。

| 模块 | 职责 |
| --- | --- |
| `core` | Kotlin Multiplatform 公共库，负责 Todo、Event、重复规则、离线同步协议和快照计算。 |
| `server` | Ktor Netty 服务端，负责鉴权、文件持久化、同步接口和电子日历快照接口。 |
| `android-app` | Material 3 日程客户端，支持单次待办、本地保存和多设备同步。 |

存储、网络和时钟通过 `StateStore`、`SyncTransport` 和 `Clock` 注入。独立的 `LiteTodoList-Core` 示例仓库仍提供平台适配器示例。

## 构建和测试

Windows PowerShell

```powershell
.\kotlin.bat test -p jvm
.\kotlin.bat build -p android
```

macOS 和 Linux 使用 `bash ./kotlin`。通过项目工具链构建 iOS 目标需要 macOS 和 Xcode。

## 启动服务端

```powershell
$env:LITE_TODO_TOKEN = [guid]::NewGuid().ToString()
.\kotlin.bat run -m server
```

| 环境变量 | 用途 | 默认值 |
| --- | --- | --- |
| `LITE_TODO_TOKEN` | 单账号启动配置的 Bearer Token | 必填 |
| `LITE_TODO_ACCOUNT` | Token 对应的账号 ID | `local` |
| `LITE_TODO_HOST` | 监听地址 | `127.0.0.1` |
| `LITE_TODO_PORT` | 监听端口 | `8080` |
| `LITE_TODO_STATE_FILE` | JSON 状态文件 | `.local/server-state.json` |
| `LITE_TODO_MAX_SNAPSHOT_DAYS` | 单次快照查询的最大天数 | `366` |

生产接入可向 `calendarServer` 注入账号解析函数。两个接口均要求 `Authorization: Bearer <token>`。

- `POST /sync/v1` 使用公共库的 `SyncRequest` 与 `SyncResponse`。
- `GET /calendar/v1/snapshot?from=2026-12-01&to=2026-12-31&zone=Asia%2FShanghai` 返回展开后的 Event 和 Todo。起止日期都计入范围，省略 `zone` 时使用账号默认时区。

## 用 Docker 部署服务端

在仓库根目录的 `.env` 文件中设置 `LITE_TODO_TOKEN`，也可以通过当前 shell 注入。首次部署时可用 `openssl rand -hex 32` 生成 Token，并为后续重启保留该值。

```sh
docker compose up -d --build
```

默认通过宿主机的 `127.0.0.1:8080` 访问。使用 `LITE_TODO_BIND_ADDRESS` 和 `LITE_TODO_PUBLISHED_PORT` 调整宿主机监听地址和端口。外部客户端可通过 HTTPS 反向代理连接，继续使用相同的 Bearer Token。

Compose 将状态文件 `/var/lib/litetodo/server-state.json` 存入 `server-data` 命名卷。重新构建镜像或重建容器时会继续使用该卷。`LITE_TODO_ACCOUNT` 和 `LITE_TODO_MAX_SNAPSHOT_DAYS` 也可在 `.env` 中设置。

## 使用 Android 客户端

连接 Android 设备或启动模拟器后，运行 `kotlin.bat run -m android-app`。应用按天显示 Event 和已发布的 Todo，可新建单次 Todo、勾选完成，并在今天查看逾期的单次待办和最近 30 天的重复待办。

未配置服务端时，可以直接在本地使用。首次在「设置」中填写服务器地址和 Bearer Token 后，会同步已有的离线编辑。应用启动时和点击「同步」时会发起同步。默认使用账号时区，账号尚未设置时使用设备时区。

在 Android 模拟器连接同一台电脑上的服务端时，地址可用 `http://10.0.2.2:8080`。远程服务地址使用 HTTPS。

Android 17 上，点击「同步」时允许应用访问本地网络。可用 `adb logcat -s LiteTodoSync` 查看 Android 端的连接结果，服务端会记录同步和快照请求的方法、路径和 HTTP 状态。

## 本地发布

```powershell
.\kotlin.bat publish mavenLocal
```

示例仓库从本机 Maven 仓库读取 `top.xiyang6666:lite-todo-list-core:0.1.0-SNAPSHOT`。在 monorepo 内新增模块时，可以在该模块的 `dependencies` 中使用 `//core`。
