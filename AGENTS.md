# LiteTodoList 开发约定

本文件适用于整个仓库，面向在本仓库工作的开发者和 AI 代理。

## 基本原则

- **不考虑向下兼容**：维护者宣布发布第一版前，可直接修改数据结构、序列化格式和同步协议，不写兼容分支或迁移代码。
- **README.md 默认不改**：仅在维护者明确要求时更新。长期约定写入本文件。
- **不提交敏感数据和产物**：`.env`、访问令牌、`.local/` 运行数据、`build/` 构建产物均不入库。测试使用独立的临时数据，不读写 `.local/`。
- **保持改动聚焦**：只做任务需要的修改，不顺带重构无关代码。

## 模块分工

| 模块 | 职责 | 放置规则 |
| --- | --- | --- |
| `core/` | Kotlin Multiplatform 公共库，支持 JVM、Android、iOS | 待办、模板、事件、重复规则放 `model`；同步协议、客户端状态、日历快照放 `sync`。存储、网络、时钟通过 `StateStore`、`SyncTransport`、`Clock` 注入，公共代码不直接依赖平台 API |
| `server/` | Ktor 服务端 | 鉴权、路由、同步处理、文件持久化 |
| `android-app/` | Compose 客户端 | 设备存储和网络放 `data`，日程筛选放 `agenda`，日历布局计算放 `calendar`，页面和编辑器放 `ui`，共享控件优先复用 `ui/components` |

修改同步协议时，必须同时检查三处：`core` 的请求与响应类型、服务端处理逻辑、Android 客户端的读写路径。

## Android 界面

- 图标使用 `res/drawable/` 下的矢量资源配合 Compose `Icon`，不用 Emoji 或文本符号代替。
- 沿用 Material 3 主题配色，不硬编码颜色。
- 独立图标按钮需提供中文 `contentDescription`。

## 测试

- 行为变更需在对应模块的 `test/` 下新增或更新测试。
- 日期和重复规则测试使用固定时间和显式时区，并覆盖跨日、区间起止等边界。
- 修改同步逻辑时，按改动范围验证离线编辑合并、重试和冲突处理。

## 验证

在仓库根目录执行。Windows PowerShell 使用 `.\kotlin.bat`，macOS 和 Linux 替换为 `bash ./kotlin`。

| 改动范围 | 验证命令 |
| --- | --- |
| 服务端 | `.\kotlin.bat test -p jvm` |
| Android 客户端 | `.\kotlin.bat test -p android`、`.\kotlin.bat build -p android` |
| 公共库或跨模块协议 | 以上三条全部执行 |
| 仅文档 | 核对文中路径、命令和引用是否有效 |

交付时说明实际执行了哪些检查；未能完成的验证需写明原因，不要声称未运行的检查已通过。

## Git 提交

- 每条提交消息末尾包含一行 `Co-authored-by: Codex <codex@openai.com>`，与正文（无正文时与标题）之间空一行。
- 用 `git commit --amend` 或 `git rebase` 改写历史时，确保每条提交中该署名恰好出现一次，并保留其他共同作者。
- 提交后执行 `git log -1 --format="%(trailers:key=Co-authored-by)"` 核对署名。
