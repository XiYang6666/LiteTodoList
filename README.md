# LiteTodoList

> [!TIP]
> **AI Slop 警告**
>
> 该项目包含大量未经审查的 AI 生成代码.

LiteTodoList 的 monorepo 包含以下模块。

| 模块          | 职责                                                                                     |
|---------------|------------------------------------------------------------------------------------------|
| `core`        | Kotlin Multiplatform 公共库，负责待办（`Todo`）、待办模板（`TodoTemplate`）、事件（`Event`）、重复设置、离线同步和日历快照计算。 |
| `server`      | Ktor Netty 服务端，负责鉴权、文件持久化、同步接口和电子日历快照接口。                    |
| `android-app` | Material 3 日程客户端，提供首页、待办、待办模板、事件和日历。                                |

存储、网络和时钟通过 `StateStore`、`SyncTransport` 和 `Clock` 注入。独立的 `LiteTodoList-Core` 示例仓库仍提供平台适配器示例。

## Android 客户端目录

`android-app/src/` 存放应用清单和源码。`MainActivity.kt` 位于应用的根包 `top.xiyang6666.lite_todo_list.android`，子包按职责组织。

| 子包 | 职责 |
|---|---|
| `agenda` | 日程查询、首页筛选和待办状态相关逻辑 |
| `calendar` | 日历日期范围、显示设置和周视图时间段计算 |
| `data` | 设备上的数据与设置持久化，以及同步网络请求 |
| `ui/agenda` | 应用页面入口、日程 ViewModel、首页筛选和同步设置界面 |
| `ui/calendar` | 日历页面、周时间轴和日历设置界面 |
| `ui/editor` | 待办、模板、事件和规则编辑界面 |
| `ui/components` | 共享表单、日期时间选择器、数字输入和菜单 |

`android-app/test/` 按对应子包存放单元测试，`android-app/res/` 存放图标、主题和其他 Android 资源。

## 构建和测试

Windows PowerShell

```powershell
.\kotlin.bat test -p jvm
.\kotlin.bat test -p android
.\kotlin.bat build -p android
```

macOS 和 Linux 使用 `bash ./kotlin`。通过项目工具链构建 iOS 目标需要 macOS 和 Xcode。

## 启动服务端

```powershell
$env:LITE_TODO_TOKEN = [guid]::NewGuid().ToString()
.\kotlin.bat run -m server
```

| 环境变量                      | 用途                          | 默认值                     |
|-------------------------------|-------------------------------|----------------------------|
| `LITE_TODO_TOKEN`             | 单账号启动配置的 Bearer Token | 必填                       |
| `LITE_TODO_ACCOUNT`           | Bearer Token 对应的账号 ID    | `local`                    |
| `LITE_TODO_HOST`              | 监听地址                      | `127.0.0.1`                |
| `LITE_TODO_PORT`              | 监听端口                      | `8080`                     |
| `LITE_TODO_STATE_FILE`        | JSON 状态文件                 | `.local/server-state.json` |
| `LITE_TODO_MAX_SNAPSHOT_DAYS` | 单次快照查询的最大天数        | `366`                      |

生产接入可向 `calendarServer` 注入账号解析函数。两个接口均要求 `Authorization: Bearer <token>`。

- `POST /sync/v1` 使用公共库的 `SyncRequest` 与 `SyncResponse`
  ，通过游标拉取服务端变更。客户端离线编辑会保存在本机。待办、待办模板、事件、分类和分类顺序尚未发送的变更会按记录合并，待办模板合并时保留完整修订历史。已发送的请求可用原操作
  ID 重试，版本冲突可由客户端选择保留本机版本或采用服务端版本。
- `GET /calendar/v1/snapshot?from=2026-12-01&to=2026-12-31&zone=Asia%2FShanghai` 返回事件实例以及查询范围内的待办（包括重复待办实例），供客户端和电子日历读取。起止日期都计入范围，跨度受 `LITE_TODO_MAX_SNAPSHOT_DAYS` 限制。省略 `zone`
  时使用账号默认时区，账号未设置时使用 UTC。

同步记录用 `RecordValue.Todo` 表示手动待办，`RecordValue.Event` 表示事件，`RecordValue.TodoTemplateHistory` 表示待办模板修订历史，`RecordValue.TodoOccurrence` 表示重复待办实例。事件规则的日内时段保存在 `TimeSlots.slots` 中。待办状态使用 `INCOMPLETE`（未完成）、`COMPLETED`（已完成）和 `SKIPPED`（已跳过）。

分类通过 `RecordValue.Category` 保存名称、色相（0～359）和创建时间，使用记录 UUID 作为分类 ID。账号的 `RecordValue.CategoryOrder` 在保留 UUID `ffffffff-ffff-ffff-ffff-ffffffffffff` 下单独保存手动顺序。未参与排序的分类按创建时间、UUID 追加。快照的 `categories` 按此顺序返回 ID、名称和色相，事件和待办通过 `categoryId` 关联分类。删除分类会保留历史记录中的引用，找不到分类时按未分类显示。

已有待办、模板、事件缺少 `categoryId` 时默认为未分类。旧客户端无法识别新增的分类同步记录，使用分类前请升级客户端和服务端。旧版同步消息和使用旧命名的 JSON 状态需要转换为新格式，项目未提供自动迁移。

## 用 Docker 部署服务端

在仓库根目录的 `.env` 文件中设置 `LITE_TODO_TOKEN`，也可以通过当前 shell 注入。首次部署时可用 `openssl rand -hex 32` 生成 Bearer Token，并为后续重启保留该值。

```sh
docker compose up -d --build
```

默认通过宿主机的 `127.0.0.1:8080` 访问。使用 `LITE_TODO_BIND_ADDRESS` 和 `LITE_TODO_PUBLISHED_PORT` 调整宿主机监听地址和端口。外部客户端可通过
HTTPS 反向代理连接，继续使用相同的 Bearer Token。

Compose 将状态文件 `/var/lib/litetodo/server-state.json` 存入 `server-data` 命名卷。重新构建镜像或重建容器时会继续使用该卷。
`LITE_TODO_ACCOUNT` 和 `LITE_TODO_MAX_SNAPSHOT_DAYS` 也可在 `.env` 中设置。

## 使用 Android 客户端

连接 Android 设备或启动模拟器后，运行 `kotlin.bat run -m android-app`。

| 页面 | 可用操作 |
| --- | --- |
| 首页 | 固定显示逾期待办、今日待办和今日事件。后续待办和其他日期的事件可分别设置范围。点「新建」可创建待办、待办模板或事件。 |
| 待办 | 默认显示未完成待办，可切换到「已完成」或「全部」。点标题查看详情，点行尾菜单编辑、删除、跳过本次或取消跳过。手动待办可定时发布，删除后可从页面菜单中的回收站还原。 |
| 模板 | 新建、编辑、停用或重新启用待办模板。每条发布规则可填写多个日内发布时间。 |
| 事件 | 新建、编辑或删除事件定义。每条事件规则可设为全天或包含多个日内时段，分时段事件使用其配置的时区。 |
| 日历 | 在周标题或时段说明区左右滑动可切换周，也可点「上周」「下周」。表格内横滑查看本周日期，竖滑查看时间，滑到边缘不会翻周。点周历时段或页面菜单中的「日历设置」，可更改每周起始日和自动或手动时间范围。月视图可点选日期，年视图可跳转年份或月份。 |

首页「本周」与周历共用每周起始日，默认周一。「本月」按自然月计算。「未来 7 天」和「未来 30 天」从今天起滚动计算，分别覆盖今天及其后的 6 天或 29 天。

代码中保存和还原待办使用 `saveTodo` 和 `restoreTodo`。查询手动待办使用 `publishedManualTodos` 和 `scheduledManualTodos`，查询重复待办实例使用 `publishedTodoOccurrences` 和 `scheduledTodoOccurrences`。

### 分类

待办、模板和事件共用一组分类，每项可选一个分类。在编辑器中点「＋」可新建并选中分类。修改模板分类只影响之后发布的待办。重复事件的所有时段沿用事件分类。

- 点分类按钮筛选，再点取消。可同时选中多个分类和「未分类」，不选时显示所有分类。待办的状态筛选会同时生效。各页面独立保留筛选条件，不随账号同步。
- 点分类栏右侧「＋」新建，长按分类按钮编辑名称和颜色。页面菜单中的「管理分类」支持拖动左侧手柄排序，也可从行尾菜单上移、下移或删除。删除分类会保留相关内容。
- 分类顺序在各页面共用，随账号同步。两台设备同时修改顺序时，可在「处理同步冲突」中比较两端顺序并选择保留哪个版本。

### 事件共享时间

在「事件」页打开右上角菜单 →「管理共享时间」，可新建、编辑、复制、归档和恢复日期范围、完整重复规则或单个时段。点击关联数量查看关联事件。修改共享内容会重新计算所有关联事件，包括历史日期。归档仅隐藏新建时的入口，原有关联仍然有效。

- 在事件规则里点「使用已有」，从共享库「关联使用」或「复制填入」。从已有事件选择时只复制当前值，之后独立编辑。时段列表支持同时使用手填时段和多个关联时段，时区由目标事件决定。
- 通过字段菜单将手填值保存到共享库。新建的共享记录立即独立保存，即使取消事件编辑也会保留。要单独调整当前事件，请先「解除关联并编辑」。
- 可从已有事件勾选部分字段复制规则，或通过当前规则菜单复制整条规则。间隔重复从目标规则的开始日期起算，共享同一个间隔规则的事件可能落在不同周。
- 共享记录通过 UUID 独立同步，内部只保存具体值。引用未同步或类型错误时，日历暂时跳过受影响的整条规则，事件定义仍可编辑。同步后重新解析，也可手动更换关联。

**格式变更**　事件日期范围、重复规则和每个时段使用 `FieldValue` 包装（`value` 或 `ref`）。旧格式事件、含旧事件的离线队列及服务端状态没有自动迁移。请配套升级客户端与服务端，并使用新格式数据。待办模板仍使用独立的具体值。

### 重复设置和截止时间

发布规则和事件规则都提供「重复设置」，可选「每天」「每周」或「高级条件」。高级条件中，同一条件组的条件必须全部满足（AND），任一条件组满足即可匹配（OR）。每条条件可选「包含」或「排除」。例如，在同一组包含周一、排除每月
1 日，就能匹配每月 1 日以外的周一。

代码中，发布规则（`TodoPublicationRule`）直接保存重复设置（`Recurrence`），事件规则（`EventRule`）可直接填写或引用完整的重复设置。重复设置包含条件组（`RecurrenceConditionGroup`），每个条件组包含若干条件（`RecurrenceCondition`）。条件用 `DateSelector` 匹配日期。

待办模板可以将截止时间设为发布后若干小时或分钟，也可以按日、周、月、年计算截止日期。按日期计算时，可选「当天结束」或「指定时刻」。保存前可按待办模板的时区预览接下来最多 5 次的发布时间和截止时间。如目标日期不存在或截止时间不晚于发布时间，预览会标注原因，本次待办不会生成。

当前模板数据使用 `deadlineRule`。只包含旧 `deadlineAfter` 字段的模板需要转换成新格式后才能读取。

### 同步设置

未配置服务端时，可以直接在本地使用。首次在「同步设置」中填写服务器地址和 Bearer Token
后，会同步已有的离线编辑。应用启动时和点击「同步」时会发起同步。默认使用账号时区，账号尚未设置时使用设备时区。

在 Android 模拟器连接同一台电脑上的服务端时，地址可用 `http://10.0.2.2:8080`。远程服务地址支持 HTTP 和 HTTPS。

Android 17 上，点击「同步」时允许应用访问本地网络。可用 `adb logcat -s LiteTodoSync` 查看 Android
端的连接结果，服务端会记录同步和快照请求的方法、路径和 HTTP 状态。

## 本地发布

```powershell
.\kotlin.bat publish mavenLocal
```

示例仓库从本机 Maven 仓库读取 `top.xiyang6666:lite-todo-list-core:0.1.0-SNAPSHOT`。在 monorepo 内新增模块时，可以在该模块的
`dependencies` 中使用 `//core`。
