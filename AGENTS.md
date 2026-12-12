# LiteTodoList 开发约定

本文件适用于整个仓库。

## 维护原则

- 在项目维护者明确宣布发布第一版前，统一不考虑向下兼容。可以直接调整数据结构、序列化格式和同步协议，无需为旧版本增加兼容分支或迁移代码。
- 默认不修改 README.md。仅在维护者明确要求时更新。长期开发约定记录在本文件中。
- 不提交 `.env`、访问令牌、`.local/` 中的运行数据或 `build/` 中的构建产物。测试使用独立的临时数据。

## Git 提交规范

- 每条提交消息末尾都要包含一行完整的 Codex 联合署名 `Co-authored-by: Codex <codex@openai.com>`。署名区与正文之间空一行，无正文时与标题之间空一行。
- 使用 `git commit --amend` 或 `git rebase` 改写历史时，确保每条提交中这行署名恰好出现一次，并保留其他共同作者的署名。
- 提交后用 `git log -1 --format="%(trailers:key=Co-authored-by)"` 核对最近一次提交的联合署名。

## 模块分工

- `core/` 是 Kotlin Multiplatform 公共库。待办、模板、事件和重复规则放在 `model`，同步协议、客户端状态和日历快照放在 `sync`。公共代码需支持 JVM、Android 和 iOS，通过 `StateStore`、`SyncTransport` 和 `Clock` 注入存储、网络和时钟。
- `server/` 是 Ktor 服务端，负责鉴权、路由、同步处理和文件持久化。修改同步协议时，同时检查 `core` 的请求与响应类型、服务端处理逻辑和 Android 客户端的读写路径。
- `android-app/` 是 Compose 客户端。设备存储和网络请求放在 `data`，日程筛选和日历布局计算分别放在 `agenda` 和 `calendar`。页面与编辑器放在 `ui`，共享控件优先复用 `ui/components` 中的实现。
- Android 界面优先使用 `res/drawable/` 下的矢量图标和 Compose `Icon`，避免用 Emoji 或文本符号模拟图标。沿用 Material 3 主题配色，为独立图标按钮提供中文无障碍说明。

## 测试与验证

行为变更在对应模块的 `test/` 下补充或更新测试。日期和重复规则测试使用固定时间和显式时区，覆盖相关的跨日或区间边界。修改同步逻辑时，按改动范围验证离线编辑合并、重试和冲突处理。

在仓库根目录使用项目自带的 Kotlin 脚本。Windows PowerShell 按下表执行，macOS 和 Linux 将 `.\kotlin.bat` 替换为 `bash ./kotlin`。

| 改动范围 | 验证命令 |
| --- | --- |
| 服务端 | `.\kotlin.bat test -p jvm` |
| Android 客户端 | `.\kotlin.bat test -p android` 和 `.\kotlin.bat build -p android` |
| 公共库或跨模块协议 | 执行以上三条命令 |

仅修改文档时，核对路径、命令和相关引用即可。交付时说明实际执行的检查，以及未能完成的验证和原因。
