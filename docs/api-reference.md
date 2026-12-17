# 北冥官网 API 总文档

版本：1.2

本文档是当前仓库唯一保留的总 API 文档。当前后端是模块化单体，唯一后端 Maven 入口是 `backend/pom.xml`，本地联调默认入口是 `http://127.0.0.1:8135`，所有业务路径保持 `/api/v1/**` 原样。历史独立服务入口、历史端口和旧微服务目录不作为当前调用入口。

## 公共约定

所有 HTTP 接口使用 `/api/v1` 作为版本前缀。公开接口可以不带认证。需要登录的接口使用 `Authorization: Bearer <token>`。后台接口额外校验基础角色和业务权限点。运维接口额外校验细粒度能力点、风险等级、二次确认和审批状态。

成功响应统一为：

```json
{
  "code": 0,
  "message": "success",
  "data": {}
}
```

错误响应统一为：

```json
{
  "code": 40001,
  "message": "invalid request",
  "data": null,
  "errors": [
    {
      "field": "username",
      "reason": "username is required"
    }
  ],
  "requestId": "req_202606150001"
}
```

分页请求统一使用 `page` 和 `pageSize`。`page` 从 `1` 开始，`pageSize` 默认 `20`，未特殊声明时最大 `100`。分页响应统一放在 `data.items`、`data.page`、`data.pageSize` 和 `data.total`。

基础角色固定为 `OWNER`、`ADMIN`、`HELPER`、`USER`。运维能力点包括 `NODE_READ`、`NODE_WRITE`、`CONTAINER_OPERATE`、`VM_OPERATE`、`FILE_MANAGE`、`TERMINAL_ACCESS`、`HIGH_RISK_APPROVE`。基础角色不自动等于全部运维能力。

通用错误码范围：`40000-40999` 为请求错误，`41000-41999` 为认证与会话错误，`42000-42999` 为权限与风险控制错误，`43000-43999` 为资源不存在、状态冲突和幂等冲突，`44000-44999` 为限流和风控错误，`45000-45999` 为上传、文件和资源分发错误，`46000-46999` 为跨模块调用和外部依赖错误，`50000-59999` 为服务端错误。

PostgreSQL 是正式持久化数据库。所有涉及新增、更新、状态流转、审计、幂等或请求日志的自动化测试，必须使用 `SpringBootTest` 的 `RANDOM_PORT` 通过真实 HTTP 请求进入后端，不允许用 MockMvc 替代真实链路。每个成功写接口必须覆盖请求接收、后端处理请求、数据库写入、后端处理数据和响应返回，随后使用独立 SQL 查询 PostgreSQL 验证模块业务表、`app_audit_logs`、`app_idempotency_records` 和 `app_request_logs`，并在测试日志输出 `SQL evidence`。H2 只允许用于轻量单测，不作为正式数据库验收证据。

后续所有数据库开发、数据库结构调整、持久化适配和正式验收都必须使用真实容器链路。容器链路至少包含 `beiming-backend` 和 `beiming-postgres`，本地使用 Docker Desktop WSL，服务器使用同等容器环境。不得只用本机进程、H2、MockMvc 或未容器化数据库作为完成依据。涉及 PostgreSQL 迁移、业务表写入、主读切换、审计、幂等、请求日志或状态流转时，必须先确认容器后端和容器 PostgreSQL 均为 healthy，再通过 `http://127.0.0.1:8135` 或服务器对应统一后端入口验证。

公共请求日志表记录 `requestId`、HTTP 方法、路径、操作者、来源 IP、响应码、结果和失败原因。公共审计表记录操作者、角色、权限点、来源 IP、请求编号、目标对象、操作、风险等级、原因、参数摘要、前后状态、结果和失败原因。公共幂等表记录操作者、作用域、幂等键、请求指纹、响应码和响应体。写接口中业务表写入、审计写入、幂等记录和请求日志必须同事务提交；审计或幂等写入失败必须阻断对应写操作。幂等键同一操作者、同一作用域、同一请求指纹返回原结果；同键不同指纹返回 `409/43002`，模块有更细错误码时以模块章节为准。

## 模块清单

| 模块 | 路径前缀 | 当前承载 | 路由数 |
| --- | --- | --- | ---: |
| `api-gateway` | `/api/v1/**`，管理接口为 `/api/v1/gateway/**` | `backend:8135` | 8 |
| `business-core` | `/api/v1/business-core` | `backend:8135` | 3 |
| `admission-core` | `/api/v1/admission-core` | `backend:8135` | 2 |
| `engagement-core` | `/api/v1/engagement-core` | `backend:8135` | 3 |
| `ops-core` | `/api/v1/ops-core` | `backend:8135` | 5 |
| `portal-core` | `/api/v1/portal-core` | `backend:8135` | 5 |
| `unified-backend` | `/api/v1/unified-backend` | `backend:8135` | 5 |
| `auth` | `/api/v1/auth` | `business-core` | 20 |
| `profile` | `/api/v1/profile` | `business-core` | 16 |
| `notification` | `/api/v1/notifications` | `business-core` | 19 |
| `content` | `/api/v1/content` | `business-core` | 55 |
| `server-status` | `/api/v1/server-status` | `business-core` | 25 |
| `resource` | `/api/v1/resources` | `business-core` | 29 |
| `admin` | `/api/v1/admin` | `business-core` | 10 |
| `follows` | `/api/v1/follows` | `business-core` | 5 |
| `onboarding` | `/api/v1/onboarding` | `admission-core` | 15 |
| `exam` | `/api/v1/exams` | `admission-core` | 28 |
| `whitelist` | `/api/v1/whitelist` | `admission-core` | 20 |
| `attendance` | `/api/v1/attendance` | `admission-core` | 21 |
| `community` | `/api/v1/community` | `engagement-core` | 64 |
| `activity` | `/api/v1/activity` | `engagement-core` | 41 |
| `calendar` | `/api/v1/calendar` | `engagement-core` | 21 |
| `changelog` | `/api/v1/changelog` | `engagement-core` | 23 |
| `ops-control` | `/api/v1/ops-control` | `ops-core` | 31 |
| `cloudreve-sync` | `/api/v1/cloudreve-sync` | `ops-core` | 16 |
| `backup-recovery` | `/api/v1/backup-recovery` | `ops-core` | 25 |
| `alerting` | `/api/v1/alerting` | `ops-core` | 24 |
| `plugin-integration` | `/api/v1/plugin-integration` | `ops-core` | 38 |
| `cross-platform-notification` | `/api/v1/cross-platform-notification` | `ops-core` | 36 |
| `ops-image-market` | `/api/v1/ops-image-market` | `ops-core` | 49 |
| `guide` | `/api/v1/guides` | `portal-core` | 46 |
| `material` | `/api/v1/materials` | `portal-core` | 33 |
| `online-map` | `/api/v1/online-map` | `portal-core` | 34 |

当前代码中共挂载 32 个控制器入口和 765 个映射方法。`api-gateway` 在统一后端内保留 `/api/v1/gateway/**` 管理接口，同时通过 `/api/v1/**` 兼容代理入口承接历史网关行为；它不是独立服务入口，旧 `api-gateway:8125` 只作为回滚追溯引用。

当前 Flyway 迁移位于 `backend/src/main/resources/db/migration`，已覆盖 PostgreSQL 公共基础表以及 `auth`、`profile`、`notification`、`content`、`server-status`、`resource`、`admin`、`onboarding`、`exam`、`whitelist`、`attendance`、`community`、`activity`、`calendar` 和 `changelog`。`ops-core`、`portal-core` 及其下属扩展模块当前已有统一后端路由、契约测试、生产边界测试和请求数据库流测试，但正式 PostgreSQL 迁移尚未进入本表范围；后续落库必须继续按模块顺序补齐本总 API 文档、自动化测试、Flyway 迁移和真实容器验收。

## 业务边界

`auth` 负责登录、注册、当前用户、会话、邀请码、角色权限和 Minecraft 绑定。其他模块不得自行实现登录逻辑。

登录入口为 `POST /api/v1/auth/login`，前端联调时仍通过统一后端基地址访问。

`auth` PostgreSQL 持久化验收覆盖用户、会话、角色、权限、邀请码、邀请码使用记录、Minecraft 绑定、密码重置凭证、审计、幂等和请求日志。注册、登录、退出、用户修改、角色权限修改、邀请码创建、邀请码禁用、会话撤销、密码修改、密码重置确认、Minecraft 绑定和解绑等写接口成功后，测试必须通过独立 SQL 查询验证对应 `auth_*` 业务表以及 `app_audit_logs`、`app_idempotency_records` 和 `app_request_logs`。密码不得以明文入库，邀请码原始码不得以可复用明文入库，session token 不得以可直接使用的明文入库。`auth` 对外字段、路径、响应格式、认证方式、错误码和权限语义不得因为 PostgreSQL 落地而改变。

`profile` 负责成员公开档案、成员组、成员状态、Minecraft 身份和公开展示字段。

`notification` 负责站内通知、未读数、已读状态、通知归档和通知模板。

`content` 负责公告、文章、页面内容、摄影作品、成员作品、服务器进度、专题和 SEO 配置。

`server-status` 只负责玩家可见的 Minecraft 服务器状态、线路、在线人数、延迟和历史快照，不执行启停或终端命令。

`resource` 负责玩家资源下载、资源分类、版本、Cloudreve 分享链接、下载权限和资源状态。它不负责后台服务器文件管理。

`admin` 负责后台聚合入口、待办队列、运营配置、数据看板和审计索引，不吞掉业务模块职责。

`onboarding` 负责新玩家入服流程状态。`exam` 负责题库、试卷、答题、自动判分和人工阅卷。`whitelist` 负责白名单申请、补充、撤回、审核和移除。`attendance` 负责考勤积分、积分流水、榜单和月度任务。

`community` 负责板块、帖子、评论、点赞、收藏、投票、举报、工单和处罚。`activity` 负责活动发布、报名、签到、结果和奖励。`calendar` 负责日程、维护窗口和工程节点。`changelog` 负责版本更新、插件变更、规则调整和维护记录。

`ops-control` 负责服务器与资源运维控制面，包括节点、资产、容器、虚拟机、Minecraft 实例、文件、日志、终端、监控、备份和高风险审批。真实服务器操作必须交给外部节点执行器。

`cloudreve-sync` 负责 Cloudreve provider、目录同步、文件快照、分享解析和失效降级。`backup-recovery` 负责备份域、策略、任务、备份点、校验、恢复演练和恢复申请。`alerting` 负责告警规则、事件、静默和订阅。`plugin-integration` 负责插件源、实例、事件、命令和同步任务。`cross-platform-notification` 负责外部渠道控制面和模拟投递。`ops-image-market` 负责镜像仓库、镜像版本和拉取任务。

`guide` 负责指南、规则、指令和外部交流入口。`material` 负责素材投稿、展示、精选、审核和授权。`online-map` 负责在线地图 provider、世界、图层、marker、区域、嵌入配置和健康快照。

### 管理后台免审直发（2026-12-16 定）

`ADMIN` / `OWNER` 本身就握有发布权，管理后台写入口创建的内容不再绕一圈审核。各模块创建后的初始状态固定为：

| 模块 | 创建入口 | `ADMIN`/`OWNER` 创建后的初始状态 | 之后 |
| --- | --- | --- | --- |
| `content` | `POST /admin/items` | `APPROVED`（无 `publishedAt`，未公开） | `publish` 一步公开并写 `publishedAt`（仍受 `visibility` 与可见窗口约束） |
| `guide` | `POST /admin/articles` | `APPROVED` | `publish` 一步公开并写 `publishedAt`；`SERVER_RULE` 发布时按规则切 `current` |
| `resource` | `POST /admin/items` | `APPROVED` | 无版本不能上线；加版本后 `publish` 一步公开 |
| `activity` | `POST /admin/events` | `APPROVED` | `publish` 一步进 `REGISTRATION_OPEN` 并写 `publishedAt` |
| `calendar` | `POST /admin/events` | `APPROVED` | `publish` 一步进 `PUBLISHED` |
| `changelog` | `POST /admin/releases` | `APPROVED` | `publish` 一步进 `PUBLISHED` |
| `material` | `POST /me/submissions` | `APPROVED` 并写 `publishedAt`（即公开） | 该模块没有独立发布步，`APPROVED` 即可见；仍需 `license` 与全部附件 `SAFE`，否则回对应校验错误 |

- **免审 ≠ 免发布。** 除 `material` 外，管理员创建后仍是「已通过·待发布」：`publish` 是单独一步，走既有状态机、审计与通知，管理员自己点一次就上线，不再出现「自己提交→自己审批」的空转。
- **审核段只服务于投稿。** `HELPER` 创建的内容仍按各模块状态机走 `DRAFT → PENDING_REVIEW → APPROVED`；普通用户投稿（`guide /me/articles`、`material /me/submissions`）仍需审核，不变。
- **封堵 `HELPER` 自审。** `activity`、`calendar`、`changelog` 的 `approve` / `reject` / `request-changes`（以及 `calendar` 的 `approve` 目标状态）对「创建者 == 当前 `HELPER`」返回 `403/42001`；`ADMIN` / `OWNER` 审 `HELPER` 投稿照常。`material` 的 `PATCH /admin/items/{materialId}/approve` / `reject` / `request-changes` 同口径：`HELPER` 审自己投递的素材返回 `403/42001`（2026-12-17 补，此前漏封，容器实测 `helper` 自投自审能 200 通过）。
- 存量 `DRAFT` 数据经 `submit-review` / `approve` 处理照旧可用；`content` 的 `publish` 另外允许 `DRAFT`、`REJECTED`、`NEEDS_CHANGES` 直接发布（管理员直接行使发布权，不必先补审核）。
- **「已通过·待发布」可归档、可删除。** `APPROVED` 且未发布（`content`/`guide` 看 `publishedAt` 为空；`resource`/`calendar`/`changelog` 看是否尚未 `publish`）不是线上内容：这几个模块的 `archive` / `delete` 允许集合都含 `APPROVED`，已发布的下线（`OFFLINE`）才进入归档/删除。否则管理员免审建出来的条目会变成「建了就删不掉」。`activity` 的 `archive` / `delete` 原本就只限 `ADMIN`/`OWNER`、无前置状态限制，`APPROVED` 可直接归档或删除。
- `content` 与 `guide` 的版本恢复仍把内容恢复成 `DRAFT`（恢复是回滚编辑而非发布），但 `content` 可用 `publish` 一步重新上线。
- `community` 帖子不适用本条：帖子按机器三级判定（违规词直接拒、可疑词进人工审核），不按角色分叉；`community` 投票 `POST /admin/polls` 建 `DRAFT` 再 `/open` 是「开始投票」不是审核。
- `ops-control` 高风险审批与 `backup-recovery` 恢复申请要求非创建者审批，方向相反，不适用本条。
- **可选字段为空不得 500（2026-12-17 补）**：`guide` 的 `visibleFrom` / `visibleUntil` 是可选字段，不填表示立即可见、不过期；`isPublicVisible` 判空后放行，不再 `Instant.parse(null)` 抛 NPE → 公开详情 500。`resource` 的 `bootstrap()` 从库读回后把 `idSeq` 推到已有 `ver-<n>` 最大编号之后（此前重启恒 1000，重启后首个 `createVersion` 生成 `ver-1001`，其下载入口 `entry-ver-1001` 撞 `resource_download_entries` 唯一键 → 整个建版本请求 500）。**字段类型/必填校验不得 500（同批）**：`material` 的请求体里字段类型不对或必填缺失必须返回 `400`，不允许 `ClassCastException` / `NullPointerException` / `NumberFormatException` 冒成 `500/51700`：`POST /me/upload-sessions` 缺 `kind` 或 `kind=null` 回 `400/40001 invalid kind`；`expectedMimeTypes` 含 `null` 或非字符串元素回 `400/43712 invalid mime`；`expectedFileNames` 含非字符串元素回 `400/43712 invalid file name`；`maxFileSizeBytes` 非数字回 `400/40001`（`invalid number`）；`PATCH /me/upload-sessions/{id}/complete` 的 `files` 含非对象元素回 `400/43712`、`fileSizeBytes` 非数字回 `400/43712`；`POST /admin/categories` 的 `sortOrder` 非数字回 `400/40001`。未预期异常回 `500/51700` 时必须写 ERROR 日志（含 requestId 与堆栈）。

- **兜底 `@ExceptionHandler(Exception.class)` 必须写日志（2026-12-17 定，全模块）**：每个业务模块各有独立 `@RestControllerAdvice`，兜底分支把未捕获异常包成该模块统一错误码（`50000` auth / `51300` notification / `53000` attendance / `54800` calendar / `54900` changelog / `51900` guide / `51700` material / `51200` profile / `51500` server-status / `51600` resource / `51800` onboarding / `54000` community / `54600` activity / `51250` api-gateway / `55300` cloudreve-sync / `55400` backup-recovery / `55500` alerting / `55600` online-map / `55700` plugin-integration / `55800` cross-platform-notification / `55900` ops-image-market）。**该分支必须 `log.error` 带 requestId + 方法 + URI + 完整堆栈**，不允许只 `return 500`。理由：兜底吞异常不记日志 = 每个缺陷都是同一个无痕错误码，线上只能靠猜（2026-11-25 resource `51600`、2026-12-05 guide `51900`、2026-12-17 material `51700` 三次都因此多绕一大圈）。此条由 `ExceptionHandlerLoggingGuardTest` 源码扫描守门：仓库内任何兜底处理器缺 error/warn 调用即测试失败。

## api-gateway 模块接口（统一后端内挂载）

网关自身管理接口位于 `/api/v1/gateway/**`，与业务路径一起由 `backend:8135` 进程内承载：`GET /health`（匿名探活）、`GET /admin/ops/summary`、`GET /admin/routes`、`GET /admin/routes/{routeId}`、`GET /admin/upstreams`、`POST /admin/upstreams/{serviceKey}/health-refresh`、`GET /admin/request-logs`、`GET /admin/runtime-topology`，管理接口要求 `HELPER`/`ADMIN`/`OWNER` 任一角色。

**鉴权：本进程会话优先，回环 HTTP 兜底（2026-12-17 定）**。`Authorization: Bearer <token>` 先经 `cn.beiming.core.AuthSessionResolver` 在本进程解析（与 `admin`/`guide`/`ops-control` 同一契约）：有效会话直接映射为 `GatewayAuthContext`（`roles` 取会话角色，`permissions` 取显式权限），不发起任何 HTTP；无效 token 回 `401/41001`。仅当本进程没有可用的 `AuthSessionResolver` bean（网关独立部署的切片上下文）时，才保留原先「HTTP 转发到 AUTH 路由的 `/api/v1/auth/session/verify`」的回环校验。统一后端只有一个进程、没有 8130 监听，原来的回环在容器里必得 `502/46000 auth verification unavailable`——那是本次修掉的缺陷。

- 无 `Authorization` 头：`401/41000`；非 `Bearer ` 前缀：`401/41003`。角色不含允许集合：`403/42001`。
- 硬编码桩 token（`owner-token` 等）只在 `api-gateway.auth.local-stub-tokens-enabled=true` 时启用，默认关闭；容器部署不设。
- 代理业务路由（`/api/v1/**` 非网关管理路径）的身份透传同理：本进程解析成功则写 `X-Beiming-Actor-*` 与内部签名头，解析失败则不带身份头转发，由下游模块自己判 `401`。
- 验收口径：带真实登录会话（`POST /api/v1/auth/login` 返回的 `ses_*`）访问 `GET /api/v1/gateway/admin/routes` 与 `/api/v1/gateway/admin/upstreams` 必须 `200/code:0`；`ADMIN` 用户可读；`USER` 会话 `403/42001`；不带 token `401/41000`。

## auth 模块接口

`auth` 由 `business-core` 承载，路径前缀为 `/api/v1/auth`，负责登录、注册、当前用户、会话、邀请码、角色权限和 Minecraft 绑定，共 28 个路由。除 `POST /register`、`POST /login`、`POST /email/code`、`POST /password-reset/request` 和 `POST /password-reset/confirm` 外，其余接口都要求 `Authorization: Bearer <token>` 或可信网关身份头。前台自身接口（`/me`、`/me/sessions`、`/me/password`、`/me/minecraft-binding`、`/me/invitations`、`/me/invitations/{invitationId}/usage-records`）要求已登录；后台读取接口（`GET /admin/users`、`GET /admin/users/{userId}`、`GET /admin/invitations`、`GET /admin/invitations/{invitationId}/usage-records`）要求 `ADMIN` 或 `OWNER`；`PATCH /admin/users/{userId}`、`POST /admin/invitations` 和 `PATCH /admin/invitations/{invitationId}/disable` 要求 `ADMIN` 或 `OWNER`；`PUT /admin/users/{userId}/roles` 只允许 `OWNER`。其他模块不得自行实现登录逻辑，只能通过 `auth` 的正式接口或后端入口提供的认证上下文取得当前用户、角色、能力点和 Minecraft 绑定快照。

**账号展示 ID（`publicId`，2026-12-02 定）**

- 每个账号除了内部主键 `user_id`（`usr_<uuid>`），还有一个对外展示 ID：**农历年干支 + 4 位序号**，2026 年正月初一（2 月 17 日）之后第一个注册的账号是 `丙午-0001`，同一农历年内按 `created_at` 递增。
- 年份按**农历年**算，以春节（农历正月初一）为界：`2026-02-16` 注册的账号仍属乙巳年，`2026-02-17` 起才是丙午年。春节日期表在 `LunarYear`（1980–2099，已与 2020–2028 的已知春节逐条核对），迁移 `V26` 与 `scripts/backfill-public-id.sql` 用同一张表、同一套算式。
- 干支按甲子表公式推（天干 = `(年-4) mod 10`，地支 = `(年-4) mod 12`），**不得写死「2026=丙午」**。
- 序号由 `auth_public_id_counters` 原子自增分配（一个前缀一行）；纯内存模式退回 max+1，靠 `uq_auth_users_public_id` 兜底。
- `scripts/backfill-public-id.sql` 可重复执行（删唯一索引 → 按农历年整表重算 → 重建索引），结果幂等，用于手工修号。
- `user_id` 是外键与各种快照的锚点，**不随展示 ID 变化**；所有接口的 `id`/`userId` 仍是 `usr_<uuid>`，`publicId` 只供展示与复制。
- `GET /me`、登录响应里的 `user` 都要带 `publicId`；`auth_users.public_id` 有唯一索引，写库层兜住并发重号。

基础角色固定为 `OWNER`、`ADMIN`、`HELPER`、`USER`，运维能力点固定为 `NODE_READ`、`NODE_WRITE`、`CONTAINER_OPERATE`、`VM_OPERATE`、`FILE_MANAGE`、`TERMINAL_ACCESS`、`HIGH_RISK_APPROVE`。基础角色不自动等于全部运维能力，能力点必须单独授予。用户状态包括 `PENDING_PROFILE`、`ACTIVE`、`DISABLED`、`BANNED` 和 `DELETED`，注册成功后为 `PENDING_PROFILE`；只有 `ACTIVE` 用户能正常登录和操作，`DISABLED` 和 `BANNED` 用户被拒绝，`DELETED` 为终态。邀请码类型包括 `PLAYER` 和 `ADMIN`，`ADMIN` 类型邀请码只能由 `OWNER` 创建；邀请码状态包括 `ACTIVE`、`DISABLED`、`EXPIRED` 和 `EXHAUSTED`。

字段校验规则固定为：`username` 匹配 `[A-Za-z0-9_]{3,32}`；`displayName` 长度 2 到 24；`password` 长度 6 到 128，且必须包含至少两类字符（大写字母、小写字母、数字、符号中任取两类），不得命中常见弱口令表。校验不通过统一返回 `400/40001`，并在 `errors` 中给出 `field` 和 `reason`。

注册接口为 `POST /register`，请求字段为 `invitationCode`、`username`、`password`、`displayName`，可选 `idempotencyKey`，成功返回 `201` 和会话载荷。登录接口为 `POST /login`，请求字段为 `username`、`password`，可选 `idempotencyKey`，成功返回 `200` 和会话载荷。会话载荷字段包括 `accessToken`、`tokenType`（固定 `Bearer`）、`expiresAt` 和 `user`。`user` 字段包括 `id`、`username`、`displayName`、`roles`、`permissions`、`status`、`minecraftBinding`、`createdAt`、`updatedAt` 和 `lastLoginAt`；`minecraftBinding` 为对象时含 `minecraftId`、`minecraftUuid`、`verifiedAt` 和 `source`，未绑定时为 `null`。会话默认有效期 2 小时，`accessToken` 前缀为 `ses_`，会话标识前缀为 `ssn_`。

当前用户接口包括 `GET /me`、`POST /me/email/code`、`POST /me/email/verify`、`PATCH /me/profile`、`GET /session/verify`、`POST /logout`、`GET /me/sessions`、`DELETE /me/sessions/{sessionId}`、`POST /me/password`、`PUT /me/minecraft-binding` 和 `DELETE /me/minecraft-binding`。`GET /session/verify` 返回 `valid`、`expiresAt` 和 `user`。`GET /me/sessions` 返回会话列表，每项含 `id`、`current`、`createdAt`、`lastSeenAt` 和 `expiresAt`。`DELETE /me/sessions/{sessionId}` 请求字段为 `reason`，成功记录 `AUTH_SESSION_REVOKED`；撤销当前会话或已失效会话返回 `401/41106`。`POST /me/password` 请求字段为 `currentPassword`、`newPassword`、`reason`，新密码与原密码相同时返回 `409/43001`，原密码错误返回 `401/41105`，成功记录 `AUTH_PASSWORD_CHANGED` 并撤销除当前会话外的全部会话。`PUT /me/minecraft-binding` 请求字段为 `minecraftId`、`minecraftUuid`、`verificationCode`，成功记录 `AUTH_MINECRAFT_BOUND`；已绑定返回 `409/43116`，身份被其他账号占用返回 `409/43115`，绑定快照写库失败返回 `500/50900`（此时内存状态回滚，不会出现「接口成功但库里没写」）。`DELETE /me/minecraft-binding` 请求字段为 `reason`，未绑定返回 `404/43102`，成功记录 `AUTH_MINECRAFT_UNBOUND`。

密码重置接口为 `POST /password-reset/request` 和 `POST /password-reset/confirm`。请求接口请求字段为 `username`，无论用户是否存在都返回成功语义，避免账号枚举，并记录 `AUTH_PASSWORD_RESET_REQUESTED`。确认接口请求字段为 `resetToken` 和 `newPassword`，令牌无效或过期返回 `401/41104` 并记录 `AUTH_PASSWORD_RESET_FAILED`，成功记录 `AUTH_PASSWORD_RESET_CONFIRMED`。重置请求和注册、登录一样受尝试次数限制，超限返回 `429/44102`。

### 邮箱验证码与自助改昵称

注册前发码走 `POST /email/code`，**不要求登录**，请求字段只有 `email`，成功返回 `{"sent": true}`。邮箱已被其他账号占用返回 `409/43118`，邮件通道未配置返回 `503/43121`（不会假装已发出），60 秒冷却内重复请求返回 `429/43122`，投递失败返回 `502/43123` 并作废本次验证码。

登录后换绑或补绑走 `POST /me/email/code`，要求 `Authorization`，请求字段 `email`，成功返回空数据，错误码同上。

**发码限流与客户端地址口径（2026-12-17 定）**：`POST /email/code` 按客户端地址计数，10 分钟窗口内最多 10 次，超限返回 `429/44103`（计数在字段校验之后、通道/占用/冷却判定之前）；`POST /me/email/code` 按登录用户计数，同样 10 分钟 10 次。客户端地址的取法：仅当 TCP 对端是回环或私有网段（本机反代/容器网）时才采信 `X-Forwarded-For`，且取**最后一个**非空项（由反代追加的那个），不取第一个（客户端可伪造）；否则一律用 TCP 对端地址 `remoteAddr`。前端 `StaticFileServer` 代理 `/api/**` 时把连接对端地址追加到 `X-Forwarded-For`。

`POST /me/email/verify` 若目标邮箱已被其他账号占用，返回 `409/43118`，不消费验证码。注册接口的校验顺序：先字段校验 → 用户名/显示名/邮箱占用 → 邀请码（`404/43101`、`403/42101`、`409/43112`、`409/43113`、`409/43114`）→ 最后才消费邮箱验证码；邀请码错不会烧掉验证码。验证码只存进程内存（有效期 10 分钟、冷却 60 秒、同一邮箱最多 5 次尝试），服务重启后需重新获取。

`POST /me/email/verify` 提交 `email` 与 6 位数字 `code`，成功把邮箱写入当前账号、置 `emailVerified=true`，返回更新后的用户快照并记录 `AUTH_EMAIL_VERIFIED`。没有待验证码返回 `400/43124`，已过期返回 `400/43125`，尝试次数用尽返回 `429/43126`，验证码错误返回 `400/43127`（错误一次计数加一）。只有邮箱地址真正变化时才会把既有 `emailVerified` 重置为 false；QQ 账号没有验证通道，恒为 false。

`PATCH /me/profile` 是登录用户自助改显示名，请求字段 `displayName`（去首尾空格后 1–24 字）与可选 `reason`，成功返回用户快照并记录 `AUTH_SELF_PROFILE_UPDATED`（审计含 reason 与前后值）。显示名与其他账号重名返回 `409/43111`，字段缺失或超长返回 `400/40001`；与当前名称相同时幂等返回快照、不写审计。该接口只接受 `displayName`，角色、状态、邮箱、绑定关系都不能从这里改。

后台用户接口包括 `GET /admin/users`、`GET /admin/users/{userId}`、`PATCH /admin/users/{userId}` 和 `PUT /admin/users/{userId}/roles`。列表支持 `page`、`pageSize`、`keyword`、`status`、`role` 和 `sort`，`sort` 非法返回 `400/40003`。`PATCH /admin/users/{userId}` 请求字段必须有 `reason`，可选 `displayName` 和 `status`，成功记录 `AUTH_USER_UPDATED`；修改 `OWNER` 账号返回 `403/42100`，状态冲突返回 `409/43116`，用户不存在返回 `404/43100`。`PUT /admin/users/{userId}/roles` 请求字段为 `roles`、可选 `permissions` 和必须有 `reason`，`roles` 为空返回 `400/40001`，角色或能力点非法返回 `400/40001`，非 `OWNER` 调用返回 `403/42001`，成功记录 `AUTH_ROLE_PERMISSION_UPDATED` 并返回更新后的用户快照。

后台邀请码接口包括 `GET /admin/invitations`、`POST /admin/invitations`、`PATCH /admin/invitations/{invitationId}/disable` 和 `GET /admin/invitations/{invitationId}/usage-records`。列表支持 `page`、`pageSize`、`type`、`status` 和 `createdBy`。`POST /admin/invitations` 请求字段为 `type` 和 `reason`，可选 `boundRoles`、`boundPermissions`、`maxUses`（1 到 1000）、`expiresAt` 和 `idempotencyKey`，`expiresAt` 必须是将来时间；创建 `ADMIN` 类型邀请码但调用者非 `OWNER` 返回 `403/42102`，授予 `OWNER` 角色或超出调用者自身能力返回 `403/42103`，成功返回 `201`，响应字段为 `invitation` 和 `rawCode`，并记录 `AUTH_INVITATION_CREATED`；`rawCode` 只在创建时返回一次，后续查询只返回 `codePrefix`。邀请码对象字段包括 `id`、`codePrefix`、`type`、`status`、`boundRoles`、`boundPermissions`、`maxUses`、`usedCount`、`expiresAt`、`createdBy`、`createdAt` 和 `disabledAt`。`PATCH /admin/invitations/{invitationId}/disable` 请求字段为 `reason`，成功记录 `AUTH_INVITATION_DISABLED`；已禁用、已过期或已耗尽返回 `409/43112`、`409/43113` 或 `409/43114`。使用记录接口支持 `page` 和 `pageSize`，返回该邀请码的核销记录。

用户侧邀请码接口为 `GET /me/invitations` 和 `GET /me/invitations/{invitationId}/usage-records`，均要求已登录，只允许读取 `createdBy` 为当前用户的邀请码。归属不符与「邀请码不存在」统一返回 `404/43101`（不区分两者，避免按 id 枚举别人是否发过码），连 `OWNER` 也不放行，管理面请走后台接口。`GET /me/invitations` 支持 `page` 和 `pageSize`，按 `createdAt` 倒序返回分页结构（`items`、`page`、`pageSize`、`total`）；每项字段为 `id`、`code`（明文，仅本人可见，早期缺少 `code_value` 的老码为 `null`）、`codePrefix`、`type`、`status`（`ACTIVE`/`DISABLED`/`EXPIRED`/`EXHAUSTED`）、`maxUses`、`usedCount`、`remainingUses`、`createdAt`、`expiresAt`、`disabledAt` 和 `usedBy`（数组，元素为 `publicId`、`registeredAt`，未使用为空数组）。`GET /me/invitations/{invitationId}/usage-records` 同样支持 `page` 和 `pageSize`，每项字段为 `publicId`（被邀请人展示 ID）、`registeredAt` 和 `status`；记录来源是 `auth_invitation_usage_records` 关联 `auth_users`，因此后端重启后仍可读。当前用户没有邀请码时返回空 `items` 数组与 `total: 0`，不返回错误。

**明文码的唯一出口是 `/me/invitations`（2026-12-15 定）**：`GET /admin/invitations` 的每项**不含 `code`**，只有 `codePrefix`，这是故意的——后台列表按「谁都能看见全部码」展示，给明文等于让任何有后台访问权的人随时拷走所有人发出的码。因此**不得**在 `invitationSummary` 里补 `code` 字段。后台页面若需要复制某张码，按这条路径取：用 `GET /me/invitations` 找到同一 `id` 的项、读它的 `code`。因为 `/me` 只返回 `createdBy` 为当前用户的码，所以「能复制到的」严格等于「自己发出的」——别人发的码在后台仍然只能看到前缀。`code` 为 `null`（早期缺 `code_value` 的老码）时不提供复制，只显示前缀。创建接口 `POST /admin/invitations` 仍只在成功响应里回一次 `rawCode`，那是新码的第一次也是唯一一次「免费送达」，前端必须当场给出可复制的呈现，不能让管理员从一行提示文字里手动选中。

幂等作用域固定为 `auth.register`（操作者为 `anonymous`）和 `auth.login`（操作者为 `anonymous`），后台写接口使用调用者身份加模块内作用域。同一操作者、同一作用域、同一幂等键和同一请求指纹必须返回原响应；同键不同指纹返回 `409/43002`。注册接口的幂等重放必须只保留一条 `auth_users` 记录。

错误码保持现有语义：字段校验失败 `400/40001`，分页非法 `400/40002`，排序非法 `400/40003`，未登录 `401/41000`，会话无效 `401/41001`，会话过期 `401/41002`，token 格式错误 `401/41003`，用户名或密码错误 `401/41100`，账号已禁用 `401/41101`，账号已封禁 `401/41102`，会话已撤销 `401/41103`，重置令牌无效 `401/41104`，原密码错误 `401/41105`，会话不可操作 `401/41106`，角色不足 `403/42001`，不能修改 `OWNER` `403/42100`，不允许注册 `OWNER` `403/42101`，`ADMIN` 邀请码需 `OWNER` `403/42102`，不能授予超出范围的权限 `403/42103`，新旧密码相同 `409/43001`，幂等冲突 `409/43002`，用户不存在 `404/43100`，邀请码不存在 `404/43101`，Minecraft 绑定不存在 `404/43102`，用户名已存在 `409/43110`，显示名已存在 `409/43111`，邀请码已禁用 `409/43112`，邀请码已过期 `409/43113`，邀请码已耗尽 `409/43114`，Minecraft 身份已被绑定 `409/43115`，用户状态冲突 `409/43116`，登录尝试过多 `429/44100`，注册尝试过多 `429/44101`，重置尝试过多 `429/44102`，发码过于频繁 `429/44103`，模块内部错误 `500/51100`。

PostgreSQL 是 `auth` 正式持久化验收依据。成功写接口必须经 `SpringBootTest` 的 `RANDOM_PORT` 通过真实 HTTP 请求进入后端，覆盖请求接收、认证上下文解析、业务校验、内存响应模型更新、PostgreSQL 写入和响应返回。每个成功写接口必须用独立 SQL 查询验证 `auth_users`、`auth_sessions`、`auth_invitations`、`auth_invitation_usage_records`、`auth_minecraft_bindings` 或 `auth_password_reset_tokens` 对应业务表，以及 `app_audit_logs`、`app_request_logs`；带 `idempotencyKey` 的接口还必须验证 `app_idempotency_records`。业务表写入、审计、幂等记录和请求日志必须在同一事务内提交，并在测试日志输出 `SQL evidence`。当前 `AuthRequestDatabaseFlowIntegrationTest` 已覆盖注册、登录、登出和注册幂等重放四类链路。

审计动作固定为 `AUTH_REGISTER_SUCCESS`、`AUTH_LOGIN_SUCCESS`、`AUTH_LOGOUT_SUCCESS`、`AUTH_LOGIN_RISK_BLOCKED`、`AUTH_SESSION_REVOKED`、`AUTH_PASSWORD_CHANGED`、`AUTH_PASSWORD_RESET_REQUESTED`、`AUTH_PASSWORD_RESET_CONFIRMED`、`AUTH_PASSWORD_RESET_FAILED`、`AUTH_MINECRAFT_BOUND`、`AUTH_MINECRAFT_UNBOUND`、`AUTH_USER_UPDATED`、`AUTH_ROLE_PERMISSION_UPDATED`、`AUTH_INVITATION_CREATED`、`AUTH_INVITATION_DISABLED`、`AUTH_ADMIN_INVITATION_USED` 和 `AUTH_AUDIT_COMPENSATION_RECORDED`。审计记录不得泄露 `Authorization`、Cookie、原始 token、邀请码明文或密码；审计写入失败必须阻断对应写操作并返回 `500/51100`。

### 两步验证（TOTP）

密码通过后再验一次 6 位动态码。**未启用 MFA 的用户登录响应一个字节都不变**——这是硬约束，避免所有登录测试与登录页跟着抖动。

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/api/v1/auth/mfa/status` | 登录 | `{enabled, pendingSetup, recoveryCodesRemaining}`。 |
| POST | `/api/v1/auth/mfa/setup` | 登录 | 生成（或复用未确认的）密钥，返回 `{secret, otpauthUri}`；不会自动启用。 |
| POST | `/api/v1/auth/mfa/enable` | 登录 | 请求 `{code}`；校验通过后启用，返回 `{enabled:true, recoveryCodes:[10 个一次性码]}`。 |
| POST | `/api/v1/auth/mfa/disable` | 登录 | 请求 `{password, code}`，`code` 可以是 TOTP 或恢复码；关闭后删除密钥。 |
| POST | `/api/v1/auth/login/mfa` | 匿名 | 请求 `{mfaTicket, code}`；`code` 可为 TOTP 或恢复码，返回与登录成功完全相同的 `{accessToken, tokenType, expiresAt, user}`。 |

登录两段：已启用 MFA 的用户在 `POST /auth/login` 密码通过后，返回 `{mfaRequired:true, mfaTicket}`（HTTP 200，无 accessToken）。`mfaTicket` 5 分钟有效、一次性；过期或未知返回 401/41011。动态码错误返回 401/41010；对未启用用户调用 enable 返回 409/43120；已启用再 enable 返回 409/43121。

存储：`auth_mfa(user_id, secret, enabled, recovery_codes, created_at, confirmed_at)`，密钥与恢复码随用户一起读写；`mfaTicket` 与失败的动态码尝试放内存（5 分钟窗口，重启后重新登录即可）。恢复码只在启用时明文返回一次，之后只保留数量。

## profile 模块接口

`profile` 由 `business-core` 承载，路径前缀为 `/api/v1/profile`，负责成员公开档案、成员组、成员状态、Minecraft 身份快照、成员里程碑和作品快照。公开读取接口不要求登录；当前用户接口要求 `Authorization: Bearer <token>` 或可信网关身份头；后台读取接口要求 `HELPER`、`ADMIN` 或 `OWNER`；后台写接口要求 `ADMIN` 或 `OWNER`；审计读取接口要求 `ADMIN` 或 `OWNER`。`profile` 只能使用认证上下文、可信网关头和 auth 用户快照字段，不得直接读取 auth 数据库表。

成员状态包括 `PENDING_ACTIVATION`、`ACTIVE`、`INACTIVE`、`SUSPENDED`、`REMOVED` 和 `ARCHIVED`。公开列表和公开详情只展示 `visibility=PUBLIC` 且状态为 `ACTIVE`、`INACTIVE` 或 `SUSPENDED` 的成员。可见性包括 `PUBLIC` 和 `PRIVATE`。状态流转规则为：`PENDING_ACTIVATION` 可转 `ACTIVE`、`REMOVED`、`ARCHIVED`；`ACTIVE` 可转 `INACTIVE`、`SUSPENDED`、`REMOVED`、`ARCHIVED`；`INACTIVE` 可转 `ACTIVE`、`SUSPENDED`、`REMOVED`、`ARCHIVED`；`SUSPENDED` 可转 `ACTIVE`、`INACTIVE`、`REMOVED`、`ARCHIVED`；`REMOVED` 只能转 `ARCHIVED`；`ARCHIVED` 为终态。

公开成员接口包括 `GET /members`、`GET /members/{memberId}` 和 `GET /groups`。`GET /groups` 返回成员组筛选清单，字段为 `groupId`、`name`、`description`、`color`、`sortOrder` 和 `memberCount`，供成员名录页渲染「按组筛选」标签；`memberCount` 只数 `visibility=PUBLIC` 的档案，与 `GET /members` 的可见性口径一致（否则标签人数点进去对不上）。该接口不返回 `archived`、`createdAt`、`updatedAt`、`archivedAt` 等管理端字段，也不要求登录。`GET /members` 的 `groupId` 参数取值即来自这份清单。`GET /members` 支持 `page`、`pageSize`、`keyword`、`groupId`、`status` 和 `sort`，`sort` 可为 `joinedAt_desc`、`joinedAt_asc`、`updatedAt_desc` 和 `displayName_asc`，响应字段包括 `memberId`、`displayName`、`avatarUrl`、`minecraftId`、`minecraftUuid`、`skinUrl`、`group`、`status`、`joinedAt`、`bio` 摘要、`featuredWorkCount`、`milestoneCount` 和 `updatedAt`。`GET /members/{memberId}` 额外返回完整 `bio`、公开 `milestones`、公开 `workSnapshots`、`activitySummary`、`contributionSummary`、`createdAt`、`playingNow` 和 `canMessage`。**`canMessage`（2026-12-14 新增）**是布尔，表示「当前访问者能否给这名成员发私信」，服务端判定三个条件缺一不可：访问者带有效会话、该成员确实有账号、且不是访问者自己；匿名访问或未登录一律 `false`。前端只按这个布尔决定是否渲染「发私信」按钮，**不得自行拼规则**（本接口不接受 `Authorization` 时也正常返回，只是 `canMessage=false`；`userId` 仍然不下发）。刻意不因目标是 `PENDING_PROFILE` 而返回 `false`——那种账号真实存在、能收私信。成员不存在返回 `404/43200`，非公开档案返回 `409/43213`。

当前用户接口包括 `GET /me` 和 `PATCH /me`。`GET /me` 返回当前登录用户的成员档案，不返回 `adminNote`。`PATCH /me` 允许修改 `avatarUrl`、`skinUrl`、`bio` 和 `visibility`，必须带 `reason`，成功返回更新后的当前用户档案；禁止修改 `status`、`groupId`、`joinedAt`、`adminNote`、`userId`、`minecraftId`、`minecraftUuid` 和 `displayNameSnapshot`。已移除或已归档成员自助修改返回 `409/43212`。成功写入必须记录 `PROFILE_SELF_UPDATED` 审计。

后台成员接口包括 `GET /admin/members`、`GET /admin/members/{memberId}`、`POST /admin/members/activate`、`PATCH /admin/members/{memberId}`、`PATCH /admin/members/{memberId}/status`、`PUT /admin/members/{memberId}/milestones`、`PUT /admin/members/{memberId}/work-snapshots` 和 `GET /admin/members/{memberId}/audit-logs`。后台成员列表支持 `page`、`pageSize`、`keyword`、`groupId`、`status`、`visibility` 和 `sort`，`sort` 可为 `createdAt_desc`、`updatedAt_desc`、`joinedAt_desc` 和 `displayName_asc`。后台成员详情返回 `memberId`、`userId`、`displayNameSnapshot`、`authUserStatusSnapshot`、`authRolesSnapshot`、头像、Minecraft 快照、成员组、状态、可见性、加入时间、公开简介、`adminNote`、里程碑、作品快照和时间字段。

`POST /admin/members/activate` 请求字段包括 `userId`、`groupId`、`avatarUrl`、`skinUrl`、`visibility`、`joinedAt`、`bio`、`reason` 和 `idempotencyKey`，成功返回 `201` 和后台成员详情，并记录 `PROFILE_MEMBER_ACTIVATED`。用户已有成员档案返回 `409/43210`，成员组不存在返回 `404/43201`，Minecraft 身份冲突返回 `409/43211`，auth 用户状态不允许激活返回 `409/43215`，`userId` 在 auth 侧查不到返回 `404/43204`。**建档取数口径（2026-12-16 修）**：`activate` 与白名单放行触发的建档都从 auth 的只读账号快照（`core.AuthUserSnapshotLookup`，auth 实现、profile 消费；切片测试未装配 auth 时回落内存桩）取 `displayName`、`roles`、auth `status` 与 Minecraft 绑定，写入 `profile_members`。**不得用 `userId` 拼 `Usr <uuid>` 占位名、不得按 `userId` 编造 Minecraft UUID**——此前 targetUser 只有内存桩，真实 userId 落到 defaultTarget，表现为每个真实玩家审核通过后公开名录与个人档案都是占位名和假 MC 身份。auth 查不到该 `userId` 一律 `404/43204`，不得凭空造人。`PATCH /admin/members/{memberId}` 允许修改 `displayNameSnapshot`、`avatarUrl`、`minecraftId`、`minecraftUuid`、`skinUrl`、`groupId`、`joinedAt`、`bio`、`visibility` 和 `adminNote`，必须带 `reason`，成功记录 `PROFILE_MEMBER_UPDATED`。`PATCH /admin/members/{memberId}/status` 请求字段为 `status` 和 `reason`，成功记录 `PROFILE_MEMBER_STATUS_CHANGED`。

`PUT /admin/members/{memberId}/milestones` 请求字段为 `items` 和 `reason`，`items` 最多 50 条，字段包括 `id`、`type`、`title`、`description`、`happenedAt`、`publicVisible` 和 `sortOrder`，成功替换该成员全部里程碑并记录 `PROFILE_MEMBER_MILESTONES_REPLACED`。里程碑类型包括 `JOINED`、`PROJECT`、`EVENT`、`AWARD`、`MANAGEMENT` 和 `OTHER`。`PUT /admin/members/{memberId}/work-snapshots` 请求字段为 `items` 和 `reason`，`items` 最多 30 条，字段包括 `id`、`type`、`title`、`summary`、`coverUrl`、`sourceModule`、`sourceId`、`publicVisible` 和 `sortOrder`，成功替换该成员全部作品快照并记录 `PROFILE_MEMBER_WORKS_REPLACED`。作品类型包括 `BUILD`、`REDSTONE`、`FARM`、`ARTICLE`、`IMAGE`、`VIDEO` 和 `OTHER`。

成员组接口包括 `GET /admin/groups`、`POST /admin/groups`、`PATCH /admin/groups/{groupId}` 和 `PATCH /admin/groups/{groupId}/archive`。`GET /admin/groups` 支持 `includeArchived`。成员组字段包括 `id`、`name`、`description`、`color`、`sortOrder`、`archived`、`createdAt`、`updatedAt` 和 `archivedAt`。`POST /admin/groups` 请求字段包括 `name`、`description`、`color`、`sortOrder`、`reason` 和 `idempotencyKey`，成功返回 `201` 并记录 `PROFILE_GROUP_CREATED`。`PATCH /admin/groups/{groupId}` 允许修改 `name`、`description`、`color` 和 `sortOrder`，必须带 `reason`，成功记录 `PROFILE_GROUP_UPDATED`。`PATCH /admin/groups/{groupId}/archive` 必须带 `reason`，成功记录 `PROFILE_GROUP_ARCHIVED`；仍被非归档成员使用的成员组不能归档，返回 `409/43214`。

写接口幂等使用请求体内 `idempotencyKey`。同一操作者、同一作用域、同一幂等键和同一请求指纹必须返回原响应；同键不同指纹返回 `409/43002`。当前必须覆盖成员组创建的幂等重放和冲突；成员激活、成员修改、状态修改、成员组修改、成员组归档、里程碑替换和作品快照替换按同一规则落库。请求字段顺序不同但语义相同时应视为同一指纹。

审计接口为 `GET /admin/members/{memberId}/audit-logs`，支持 `page` 和 `pageSize`。审计字段至少包括 `id`、`requestId`、`actorUserId`、`actorRole`、`actorPermissions`、`sourceIp`、`targetType`、`targetId`、`action`、`riskLevel`、`reason`、`paramsSummary`、`beforeState`、`afterState`、`result`、`failureReason` 和 `createdAt`。审计记录不得泄露 `Authorization`、Cookie、原始 token 或敏感请求体。审计写入失败必须阻断对应写操作并返回 `500/51201`。

### 游玩记录（play-sessions）

游玩记录**只读**：数据由游戏服插件写进 `play_sessions`，官网这一侧一条也不生产 —— 没有任何接口能让用户伪造「我今天玩了 8 小时」。

`GET /me/play-sessions` 要求登录（`Authorization` 或可信网关身份头），支持 `page`（从 1 起，默认 1）与 `pageSize`（1–100，默认 20，超出按边界截断）。响应字段：

- `summary.totalSeconds`、`summary.sessionCount`、`summary.lastPlayedAt`（ISO-8601，可空）；
- `summary.playingNow`：`null` 表示此刻不在线；在线时为 `{ serverName, playerName, joinedAt }`，同一台服最多一条（`ux_play_sessions_open` 保证）；
- `sessions[]`：`sessionId`、`serverName`、`playerName`、`joinedAt`、`leftAt`（`null` = 尚未下线）、`durationSeconds`（`null` = 尚未结束，**不许按「当前时间」伪造一个数**）；
- `page`、`pageSize`、`total`。

没有记录返回空数组与零值汇总，**不返回 404** —— 新玩家第一眼看到「还没有记录」比看到红字报错合理。分页参数越界按边界钳制（`page < 1` 取 1，`pageSize` 收进 1–100），**不报 400**：只读列表钳制比让前端处理错误有用；未登录返回 `401/41000`。

`POST /internal/play-sessions/events` 是插件专用上报接口，**不挂在公网 API 上**：

- 头 `X-Beiming-Node-Key` 必须等于 `beiming.internal.play-session-key`；缺失或不匹配返回 `401/41007`。
- 请求字段：`event`（`JOIN` / `LEAVE`）、`serverName`、`playerName`、`minecraftId`、`occurredAt`（ISO-8601，可空，缺省取服务端时间）。
- 身份归属：按 `minecraftId` 查 `auth_minecraft_bindings` 得到 `user_id`。查不到绑定返回 `202` **忽略**，不返回 404 —— 让插件对未绑定玩家反复重试没有意义，只会刷告警。
- `JOIN` 幂等：同一 `user_id + serverName` 已存在 `left_at IS NULL` 的记录时不再新建（部分唯一索引 `ux_play_sessions_open` 兜底），返回 `202`。
- `LEAVE` 幂等：取该 `user_id + serverName` 最新一条未结束记录写入 `left_at` 与 `duration_seconds`；没有未结束记录返回 `202`。
- 成功一律 `202`，不返回资源体。字段非法返回 `400/40001`。

**认证上下文（2026-12-13 补齐）**：`server-status` 的后台接口原先只认测试桩令牌（`owner-token` / `admin-token` / `helper-token` / `user-token` / `disabled-token`），真实登录签发的会话令牌一律返回 `401/41001 invalid session`，导致后台线路和采集源无法通过正式登录录入。现按 `content`、`resource` 的既有范式改为**桩令牌优先、真实会话兜底**：认不出测试桩后调用 `core.AuthSessionResolver` 解析请求头里的真实会话，用解析出的 `role` 作为角色（`permissions` 为空时按角色下发默认能力），解析失败仍返回 `401/41001`。桩令牌必须继续优先生效，否则既有契约测试的 `owner-token` 等断言全部失效。

错误码保持现有语义：字段校验失败返回 `400/40001`，分页非法返回 `400/40002`，未登录返回 `401/41000`，会话无效返回 `401/41001`，token 格式错误返回 `401/41003`，内部上报密钥缺失或错误返回 `401/41007`，角色不足返回 `403/42001`，普通冲突返回 `409/43001`，幂等冲突返回 `409/43002`，成员不存在返回 `404/43200`，成员组不存在返回 `404/43201`，Minecraft 身份冲突返回 `409/43211`，终态成员状态冲突返回 `409/43212`，档案不可公开展示返回 `409/43213`，成员组使用中返回 `409/43214`，auth 用户状态不允许激活返回 `409/43215`，认证依赖不可用、超时或结构不兼容分别返回 `502/46200`、`504/46201` 和 `502/46202`，模块内部错误返回 `500/51200`。

PostgreSQL 是 `profile` 正式持久化验收依据。成功写接口必须经 `SpringBootTest` 的 `RANDOM_PORT` 通过真实 HTTP 请求进入后端，覆盖请求接收、认证上下文解析、业务校验、内存响应模型更新、PostgreSQL 写入和响应返回。每个成功写接口必须用独立 SQL 查询验证 `profile_members`、`profile_member_groups`、`profile_member_milestones` 或 `profile_member_work_snapshots` 对应业务表，以及 `app_audit_logs` 和 `app_request_logs`；带 `idempotencyKey` 的接口还必须验证 `app_idempotency_records`。业务表写入、审计、幂等记录和请求日志必须在同一事务内提交，并在测试日志输出 `SQL evidence`。

## 用户信息模块接口（头像上传与联系方式）

本节定义个人中心「用户信息」这一块的三组能力：**头像真上传**、**QQ 号与 QQ 邮箱绑定**、**Minecraft 绑定入口**。三者共同服务于同一个目标——让用户在个人档案页自助完善资料，而不是只能填一个外部图片地址。

### 边界与既有事实（不得自行改动）

`PUT /api/v1/auth/me/minecraft-binding` 与 `DELETE /api/v1/auth/me/minecraft-binding` **已实现并跑通全链路**，本轮不重写其业务逻辑，只在 `ProfilePage` 补 UI 入口。其真实契约以本节下方「Minecraft 绑定」为准，覆盖 `auth` 章节里较早的写法：

- 主路径请求字段为 `minecraftName` 和 `minecraftPlatform`（`LITTLESKIN`、`MOJANG`、`OFFLINE`），UUID 由服务端按平台解析，客户端**不得**自行提交 UUID。
- 兼容路径：同时传 `minecraftId`（`[A-Za-z0-9_]{3,16}`）和 `minecraftUuid`（32 位小写 hex）时走 `MANUAL_VERIFICATION`，仅供管理员手工写入，普通前端不调用。
- 解析不到身份返回 **`400/43102`**（不是 `409`）。已绑定返回 `409/43116`，身份被他人占用返回 `409/43115`。
- **这是「认领」，不是「验证」**。三个平台的公开接口只能证明「这个名字存在、对应某个 UUID」，不能证明「操作者拥有它」。归属核验挂在「考核通过后申请邀请码」那个人工审核环节，由管理员比对 QQ 群昵称完成。个人中心这条自助链路不得对外宣称具有所有权证明能力。

### 零、没有成员档案的账号（2026-11-30 新增）

成员档案 `profile_members` 只在白名单考核通过后建立。注册用户在考核前是 `PENDING_PROFILE`、没有成员档案，但个人档案页对他同样必须可用——**头像和联系方式属于账号，不属于成员身份**。

- **`GET /api/v1/profile/me` 对无档案账号返回 200 和「账号视图」**：`memberId`、`group`、`milestones`、`joinedAt` 为 `null`/空，`status` 为 `PENDING_PROFILE`，`avatarUrl` 取账号头像。此前这里回 `43200 profile not found`，个人档案页整页失败；联系方式保存其实已写库，却因随后刷新档案抛错而被前端报成「保存失败」。
- **头像上传/删除对无档案账号落账号级**：文件仍存同一目录、同样只按魔术字节判型、文件名同样带时间戳；地址写入 `auth_users.avatar_url`（`V23__add_avatar_url_to_auth_users.sql`）。**不建成员档案、不改白名单状态**——建档仍然只由考核通过触发。
- 建档后若成员档案没有头像，读取时回落到 `auth_users.avatar_url`，不会因为建档把头像弄丢。

### 一、头像上传

`profile_members` 已有 `avatar_url` 列，`PATCH /api/v1/profile/me` 已能接收 `avatarUrl` 字符串。本节新增一个**上传端点**，让用户不必自己找图床：

**`POST /api/v1/profile/me/avatar`**

- 请求：`multipart/form-data`，字段名 `file`，可选 `reason`（默认「用户更换头像」）。
- 要求已登录；对 `REMOVED` / `ARCHIVED` 成员返回 `409/43212`。
- 校验：单文件最大 **2 MB**；格式按**魔术字节**判定，只放行 PNG、JPEG、WebP、GIF 四种，**不信声明的 `Content-Type`**。放 svg/html 进来等于给站内多开一个可执行脚本的 XSS 面。
- 校验不通过返回 `400/40001`，`errors` 中给出 `field=file` 与 `reason`。
- 成功返回 `200`，响应体为更新后的当前用户档案（与 `PATCH /me` 同构），其中 `avatarUrl` 为**可直接访问的站内地址**。
- 存储：写入服务端配置的头像目录，文件名形如 `av-<userId>-<epochMillis>.<ext>`。**文件名必须带时间戳**——浏览器会缓存图片 URL，固定文件名换图后前端仍显示旧图，用户会以为没换成功。
- 落库：`profile_members.avatar_url` 写入站内相对路径 `/api/v1/profile/avatars/<文件名>`；同时记录 `PROFILE_AVATAR_UPLOADED` 审计。
- **读取必须免鉴权**：`GET /api/v1/profile/avatars/{fileName}` 返回图片字节，`Content-Type` 按扩展名给出，`Cache-Control: public, max-age=31536000, immutable`（文件名带时间戳，内容不可变）。理由是 `<img src>` 不经过 fetch/XHR，**带不上 `Authorization` 头**——本仓现有鉴权不支持 `access_token` 查询参数，若给头像读取加鉴权，页面上所有头像都会图裂。
- 文件名必须做**白名单校验**（只允许 `[A-Za-z0-9._-]`，且必须以 `av-` 开头），防止路径穿越。

**前端交互口径（2026-12-02 定）**

- **头像图片本身就是点击热区**：点图与点「换头像 / 上传头像」打开同一个文件选择器。只给按钮绑点击、图不可点，是这页之前的手感问题。
- **类型与大小不常驻页面**。用户要先看到限制、再决定选什么文件，所以提示在「点开选择器那一刻」出现，而不是长期挂在头像下面占一行灰字。
- 选择器用 `accept="image/png,image/jpeg,image/gif,image/webp"` 先把类型筛掉；页内提示文案与后端口径一致（PNG / JPG / GIF / WebP，≤ 2 MB）。
- 真正的把关仍在服务端：魔术字节判型 + 2 MB 上限，前端只做提前拦截，不替代服务端校验。

**`DELETE /api/v1/profile/me/avatar`**

- 请求字段 `reason`。把 `avatar_url` 置空，成功返回更新后的档案，记录 `PROFILE_AVATAR_REMOVED`。未设置头像返回 `404/43216`。
- 磁盘旧文件不删（与北冥云盘一致：小文件留给将来统一 GC，避免误删被引用的对象）。

### 二、QQ 号与 QQ 邮箱绑定

新增两张联系方式的列，落在 `auth_users` 上（联系方式属于账号，不属于成员档案；成员档案可能不存在或已归档）：

| 列 | 类型 | 说明 |
|---|---|---|
| `qq_number` | `text`，可空 | QQ 号，5–12 位纯数字 |
| `qq_verified` | `boolean not null default false` | **恒为 `false`**，见下方说明 |
| `email` | `text`，可空 | QQ 邮箱地址，必须匹配 `<qq号>@qq.com` 的形态 |
| `email_verified` | `boolean not null default false` | 本阶段不提供验证流程，恒为 `false` |

唯一约束：`email` 在非空时全局唯一（`CREATE UNIQUE INDEX ... WHERE email IS NOT NULL`）；`qq_number` 同理。

**`PATCH /api/v1/auth/me/contacts`**

- 要求已登录。请求字段：`qqNumber`、`email`、`reason`，**三个都可选但至少要给一个**，未出现的字段不修改。
- 校验：
  - `qqNumber` 必须匹配 `^[0-9]{5,12}$`，不通过返回 `400/40001`。
  - `email` 必须匹配 `^[1-9][0-9]{4,11}@qq\.com$`（本阶段只接受 QQ 邮箱），不通过返回 `400/40001`。
  - 同时传 `qqNumber` 与 `email` 时，两者的 QQ 号部分**必须一致**，否则返回 `409/43117`（`qq and email mismatch`）。
  - `email` 被其他账号占用返回 `409/43118`；`qqNumber` 被其他账号占用返回 `409/43119`。
- 成功返回 `200`，响应为当前用户快照，新增字段：
  - `qqNumber`：字符串或 `null`
  - `qqVerified`：布尔，**本阶段恒为 `false`**
  - `email`：字符串或 `null`
  - `emailVerified`：布尔，**本阶段恒为 `false`**
- 记录审计 `AUTH_CONTACTS_UPDATED`。

**`DELETE /api/v1/auth/me/contacts`**

- 请求字段 `reason` 与 `resetting`：
  - `resetting=qq` 清空 `qq_number` 与 `qq_verified`
  - `resetting=email` 清空 `email` 与 `email_verified`
- 指定的那一项没有设置时返回 `404/43120`（`contact not set`）。`resetting` 缺失或取值非法返回 `400/40001`。成功记录 `AUTH_CONTACTS_CLEARED`。

**为什么 `qqVerified` 恒为 `false`**：腾讯没有开放「验证某个 QQ 号属于谁」的接口。不伪造验证状态是本模块的硬约束——界面上必须如实显示「未验证」，**不得**用绿色对勾或「已绑定」话术掩盖。这一条与 Minecraft 绑定的定位同源：宁可显示「已记录，未验证」，也不要把认领包装成证明。

**为什么 `emailVerified` 恒为 `false`**：本阶段没有发信通道（仓库零 SMTP 依赖、`compose.local.env` 无邮件配置）。没有实际发出并回收验证码就置 `true`，是纯造假。等 SMTP 接入后再补验证流程，届时本列才开始有意义。

### 三、持久化必须闭环到读

本节三个能力都新增了库表列或磁盘文件，**必须遵守与 activity / calendar 相同的要求**：

- `auth_users` 新增的四列必须在 `AuthPostgresPersistence.loadUsers()` 的 `SELECT` 里读回并填进 `UserAccount`，否则重启后联系方式静默消失（这是本项目已复发六次的「假持久化」）。
- `NoopAuthPostgresPersistence.loadUsers()` 返回空列表表示内存模式，不受影响。
- 头像没有新表，走既有 `profile_members.avatar_url`，其读回已由 `ProfilePersistence.loadMembers()` 覆盖；但**磁盘文件与数据库必须同源**——读回的是 URL，文件丢了就是图裂，因此上传失败必须整体回滚、不得只写库不落盘或只落盘不写库。
- 断言看**内存态**，不要走 HTTP：HTTP 会被内存响应模型冒充成持久化。

### 错误码汇总（本节新增）

| 码 | HTTP | 语义 |
|---|---|---|
| `43216` | 404 | 未设置头像，无法删除 |
| `43217` | 404 | 头像文件不存在或文件名未通过白名单 |
| `43117` | 409 | QQ 号与邮箱前缀不一致 |
| `43118` | 409 | 邮箱已被其他账号占用 |
| `43119` | 409 | QQ 号已被其他账号占用 |
| `43120` | 404 | 联系方式未设置，无法清除 |

现有错误码保持不变：字段校验失败 `400/40001`，未登录 `401/41000`，终态成员状态冲突 `409/43212`，Minecraft 身份解析失败 `400/43102`。

**`43102` 的文案陷阱**：这个码已被三个场景复用——「MC 绑定接口里解析不到昵称」「`DELETE /me/minecraft-binding` 时用户本来就没绑定」「本节 `DELETE /me/contacts` 清空一个本来就没设置的项（实际用的是 `43120`，勿混）」。前端若按 code 查一张通用翻译表，会出现「尚未绑定 Minecraft 账号」出现在注册页这种串味。**任何展示 `43102` 的地方，文案必须结合当前所在场景写中性表述**，不要复用同一句话。

## notification 模块接口

`notification` 由 `business-core` 承载，路径前缀为 `/api/v1/notifications`，负责站内通知、未读数、已读状态、归档、通知模板、通知审计和运维摘要。当前用户接口要求 `Authorization: Bearer <token>` 或可信网关身份头；后台读取接口要求 `HELPER`、`ADMIN` 或 `OWNER`；后台写接口要求 `ADMIN` 或 `OWNER`；审计读取和运维摘要要求 `ADMIN` 或 `OWNER`。`notification` 只能使用认证上下文、可信网关头和 auth 目标用户快照，不得直接读取 auth、profile 或其他模块数据库。

状态值固定为 Recipient status `UNREAD`、`READ`、`ARCHIVED`，Delivery status `DELIVERED`、`FAILED`，Template status `ENABLED`、`DISABLED`，Channel `IN_APP`，Risk level `LOW`、`MEDIUM`、`HIGH`。旧内存态兼容筛选可继续识别历史 `PENDING`、`CANCELED` 和 `CRITICAL`，但 PostgreSQL 正式验收只接受前述固定值。通知类型包括 `SYSTEM`、`AUDIT`、`WHITELIST`、`EXAM`、`CONTENT`、`RESOURCE`、`ATTENDANCE`、`COMMUNITY`、`ACTIVITY` 和 `OPS`。

当前用户接口包括 `GET /me`、`GET /me/unread-count`、`GET /me/{notificationId}`、`PATCH /me/{notificationId}/read`、`PATCH /me/read-all` 和 `PATCH /me/{notificationId}/archive`。`GET /me` 支持 `page`、`pageSize`、`status`、`type`、`sourceModule`、`includeExpired` 和 `sort`，`sort` 可为 `createdAt_desc`、`createdAt_asc` 和 `readAt_desc`，默认不返回已归档通知和已过期通知。当前用户列表和详情字段包括 `notificationId`、`recipientUserId`、`recipientDisplayNameSnapshot`、`title`、`body`、`type`、`sourceModule`、`sourceId`、`riskLevel`、`actionUrl`、`status`、`deliveryStatus`、`failureReason`、`createdBy`、`createdAt`、`readAt`、`archivedAt` 和 `expiresAt`。`GET /me/unread-count` 返回 `unreadCount`。`PATCH /me/{notificationId}/read` 将本人收件人状态从 `UNREAD` 转为 `READ` 并写入 `readAt`；重复读取保持幂等返回当前 `READ` 状态；已归档通知读取返回 `409/43311`。`PATCH /me/read-all` 请求字段可带 `type` 和 `sourceModule`，批量把本人未过期、未读、未归档通知转为 `READ`，返回 `updatedCount`。`PATCH /me/{notificationId}/archive` 请求字段可带 `reason`，将本人收件人状态转为 `ARCHIVED` 并写入 `archivedAt`，重复归档返回当前归档状态。

后台消息接口包括 `GET /admin/messages`、`GET /admin/messages/{notificationId}`、`POST /admin/messages`、`POST /admin/messages/from-template` 和 `GET /admin/messages/{notificationId}/audit-logs`。`GET /admin/messages` 支持 `page`、`pageSize`、`keyword`、`type`、`sourceModule`、`recipientUserId`、`deliveryStatus`、`createdBy` 和 `sort`，`sort` 可为 `createdAt_desc`、`createdAt_asc` 和 `recipientTotal_desc`。后台消息字段包括当前用户消息字段、`channels`、`templateId`、`templateCode`、`templateVersion`、`variables`、`recipientTotal`、`deliveredTotal`、`failedTotal`、`recipients` 和 `expiresAt`，`recipients` 内字段包括 `recipientUserId`、`recipientDisplayNameSnapshot`、`status`、`deliveryStatus`、`failureReason`、`readAt`、`archivedAt` 和 `deliveredAt`。`POST /admin/messages` 请求字段包括 `recipientUserIds`、`title`、`body`、`type`、`channels`、`sourceModule`、`sourceId`、`riskLevel`、`actionUrl`、`expiresAt`、`reason` 和 `idempotencyKey`，成功返回 `201` 和后台消息详情，并记录 `NOTIFICATION_MESSAGE_CREATED` 审计。`POST /admin/messages/from-template` 请求字段包括 `templateCode`、`recipientUserIds`、`variables`、`channels`、`sourceModule`、`sourceId`、`riskLevel`、`actionUrl`、`expiresAt`、`reason` 和 `idempotencyKey`，必须基于启用模板渲染标题和正文，成功返回 `201` 和后台消息详情，并记录同一消息创建审计。

模板接口包括 `GET /admin/templates`、`GET /admin/templates/{templateId}`、`POST /admin/templates/preview`、`POST /admin/templates`、`PATCH /admin/templates/{templateId}`、`PATCH /admin/templates/{templateId}/disable` 和 `PATCH /admin/templates/{templateId}/enable`。模板列表支持 `page`、`pageSize`、`keyword`、`status`、`type` 和 `sort`，`sort` 可为 `updatedAt_desc`、`createdAt_desc` 和 `code_asc`。模板字段包括 `templateId`、`code`、`name`、`titleTemplate`、`bodyTemplate`、`variableDefinitions`、`type`、`channels`、`status`、`version`、`createdBy`、`createdAt`、`updatedBy`、`updatedAt` 和 `disabledAt`。`variableDefinitions` 字段包括 `name`、`required`、`description` 和 `example`。`POST /admin/templates/preview` 请求字段为 `templateCode` 和 `variables`，仅返回渲染预览，不创建消息。`POST /admin/templates` 请求字段包括 `code`、`name`、`titleTemplate`、`bodyTemplate`、`variableDefinitions`、`type`、`channels`、`reason` 和 `idempotencyKey`，成功返回 `201` 并记录 `NOTIFICATION_TEMPLATE_CREATED`。`PATCH /admin/templates/{templateId}` 可修改 `code`、`name`、`titleTemplate`、`bodyTemplate`、`variableDefinitions`、`type` 和 `channels`，必须带 `reason`，成功后 `version` 加一并记录 `NOTIFICATION_TEMPLATE_UPDATED`。禁用和启用接口必须带 `reason`，分别记录 `NOTIFICATION_TEMPLATE_DISABLED` 和 `NOTIFICATION_TEMPLATE_ENABLED`。

通知状态流转规则为：收件人 `UNREAD` 可转 `READ` 或 `ARCHIVED`；`READ` 可转 `ARCHIVED`；`ARCHIVED` 为终态，重复归档只返回当前状态。模板 `ENABLED` 可转 `DISABLED`，`DISABLED` 可转 `ENABLED`，启用前必须重新校验模板变量定义和渲染占位符。消息创建时每个收件人默认 `UNREAD`，站内投递成功为 `DELIVERED`，目标用户不存在、不可用或投递写入失败时不得伪造成功。

写接口幂等使用请求体内 `idempotencyKey`。`POST /admin/messages` 使用作用域 `notification.message.create`，`POST /admin/messages/from-template` 使用作用域 `notification.message.from-template`，`POST /admin/templates` 使用作用域 `notification.template.create`。同一操作者、同一作用域、同一幂等键和同一请求指纹必须返回原响应；同键不同指纹返回 `409/43002`；幂等记录过期时间为 24 小时。请求字段顺序不同但语义相同时应视为同一指纹。消息创建和模板创建必须在业务表、审计、幂等和请求日志同事务成功后才返回成功。

审计接口 `GET /admin/messages/{notificationId}/audit-logs` 支持 `page` 和 `pageSize`。审计字段至少包括 `id`、`requestId`、`actorUserId`、`actorRole`、`actorPermissions`、`sourceIp`、`targetType`、`targetId`、`action`、`riskLevel`、`reason`、`paramsSummary`、`beforeState`、`afterState`、`result`、`failureReason` 和 `createdAt`。审计记录不得泄露 `Authorization`、Cookie、原始 token、`idempotencyKey` 或通知正文敏感内容。审计写入失败必须阻断对应写操作并返回 `500/51301`。请求日志写入失败不得假装成功。

运维摘要接口为 `GET /admin/ops/summary`，返回 `service`、`storageMode`、`authMode`、`messagesTotal`、`templatesTotal`、`auditsTotal`、`recipientsTotal`、`unreadTotal`、`archivedTotal`、`deliveredTotal`、`failedTotal`、`pendingExternalDeliveries`、`idempotencyRecordsTotal`、`idempotencyRetentionHours`、`auditCompletenessMode`、`lastAuditAt` 和 `warnings`。摘要不得暴露 token、通知正文、模板正文、幂等键或真实外部凭据。

错误码保持现有语义：字段校验失败返回 `400/40001`，分页非法返回 `400/40002`，排序非法返回 `400/40003`，未登录返回 `401/41000`，会话无效返回 `401/41001`，token 格式错误返回 `401/41003`，角色不足返回 `403/42001`，普通冲突返回 `409/43001`，幂等冲突返回 `409/43002`，消息或通知不存在返回 `404/43300`，模板不存在返回 `404/43301`，收件人不存在返回 `404/43310`，通知过期或归档读取冲突返回 `409/43311`，模板禁用返回 `409/43312`，模板变量非法返回 `400/43313`，模板渲染失败返回 `400/43314`，收件用户不存在或不可用返回 `404/43315`，收件人集合非法返回 `400/43316`，模板代码冲突返回 `409/43317`，认证依赖不可用、超时或结构不兼容分别返回 `502/46300`、`504/46301` 和 `502/46302`，模块内部错误返回 `500/51300`，审计失败返回 `500/51301`，投递写入失败返回 `500/51302`。

失败降级规则为：认证上下文不可用、超时或结构不兼容时按认证依赖错误返回，不允许使用伪造用户继续写入；目标用户快照不可用时消息创建失败，不写消息、不写收件人、不写幂等成功记录；模板预览失败不创建消息；外部渠道当前不存在真实发送，`IN_APP` 之外的渠道必须被拒绝；读取接口只能返回当前用户可见数据，不能通过请求参数越权读取其他用户收件箱。

PostgreSQL 是 `notification` 正式持久化验收依据。新增、更新、状态流转、审计、幂等或请求日志相关自动化测试必须使用 `SpringBootTest` 的 `RANDOM_PORT` 和 Testcontainers PostgreSQL，通过真实 HTTP 请求进入后端，不允许用 MockMvc 替代真实链路。成功写接口必须覆盖 `POST /admin/messages`、`POST /admin/messages` 幂等重放、`POST /admin/messages` 同键不同指纹冲突、`POST /admin/messages/from-template`、`PATCH /me/{notificationId}/read`、`PATCH /me/read-all`、`PATCH /me/{notificationId}/archive`、`POST /admin/templates`、`POST /admin/templates` 幂等重放、`POST /admin/templates` 同键不同指纹冲突、`PATCH /admin/templates/{templateId}`、`PATCH /admin/templates/{templateId}/disable` 和 `PATCH /admin/templates/{templateId}/enable`。每个成功写接口后必须使用独立 SQL 查询验证 `notification_messages`、`notification_recipients`、`notification_templates`、`app_audit_logs` 和 `app_request_logs`；带 `idempotencyKey` 的接口还必须验证 `app_idempotency_records`；测试日志必须输出 `SQL evidence`。`notification_messages`、`notification_recipients`、`notification_templates`、`app_audit_logs`、`app_idempotency_records` 和 `app_request_logs` 必须在同一事务内提交，审计失败、幂等写入失败或请求日志写入失败都必须回滚业务写入。

#### 在线玩家名单（server-status）

`GET /api/v1/server-status/instances/{instanceId}` 增加两个字段：

- `players`：在线玩家数组（`{name, uuid?}`），当前恒为 `[]`。
- `playersSupported`：当前恒为 `false`。

原因：名字来自 Minecraft SLP 响应里的 `players.sample`，而仓库里还没有真实采集端（`node-daemon` 未接入，花蝉定「统计插件之后装」）。接口先按最终形状返回，前端据此显示「该采集源不提供名单」，不拿人数伪造名单。采集端接入后只需在快照落库时写入 sample，字段形状不变。

## 站内私信（/messages）

登录成员之间的一对一私信。不做群聊、不做附件、不做实时推送（前端 5 秒轮询，页面隐藏时暂停）。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/v1/messages/conversations` | 我的会话列表，按最后消息时间倒序；含对方摘要、最后一条、未读数、我是否屏蔽了对方。对方摘要字段为 `peerUserId` 与 `peerDisplayName`（后者 2026-12-14 新增，后端按 `AccountDisplayNameLookup` 查档案显示名，查不到为 `null`）。公开成员名录**不下发 `userId`**（隐私契约），所以前端无法自行把 `usr_` 翻成人名，名字必须由本接口给。 |
| POST | `/api/v1/messages/conversations` | `{targetUserId}` 或 `{memberId}`（二者至少给一个，**`targetUserId` 优先**），找到或新建与某人的会话，返回 `{conversationId, created}`。同一对成员只有一个会话（幂等）。**目标必须真实存在**：只给 `memberId` 时后端经 `MemberAccountHolder` 翻成 `userId`，翻不到返回 `404/49401 member not found`；两种入参最终都要回查账号，查不到返回 `404/49401 target user not found`，**不允许把未知字符串当 `userId` 直接建会话**（2026-12-14：此前无此校验，传 `mem_xxx` 也能 200 并造出双方都不存在的脏会话，已复现并清库）。自己给自己建会话返回 `400/40001 cannot message yourself`。刻意**不**拒绝 `PENDING_PROFILE` 账号（未建档但真实存在，管理员联络新用户要走这条路）。 |
| GET | `/api/v1/messages/conversations/{id}/messages` | 消息分页（`page`/`pageSize`，默认 1/50，上限 100），按时间正序。 |
| POST | `/api/v1/messages/conversations/{id}/messages` | `{body}`，1–2000 字。发送后更新会话 `last_message_at`。 |
| POST | `/api/v1/messages/conversations/{id}/read` | 把我这一侧的 `last_read_at` 推到当前时间，未读数归零。 |
| POST | `/api/v1/messages/conversations/{id}/block` | `{blocked:true|false}`，我屏蔽对方。 |
| GET | `/api/v1/messages/unread-count` | `{count}`，所有会话未读之和。 |

规则：
- 必须登录（401/41001）；不能给自己发（400/40001）；不是会话参与方（403/42001）；对方已被我屏蔽时我不能再发（409/49501）；我被对方屏蔽时我发不出去（409/49502）。
- 删除只是把 `deleted_at` 写上，消息本人视图隐藏，不物理删除、不做撤回。
- 会话与消息落 `dm_conversations` / `dm_participants` / `dm_messages`，重启读回。
- 防滥用（每日首条限 5 个新人）尚未实现，等社区关注关系接通后再补，不在接口里假装有。

## 关注关系（/follows）

登录成员之间的单向关注。`/api/v1/follows` 由统一后端的 `follows` 模块承载；关注者是当前登录账号，被关注者是公开成员编号（`mem_*`）。只做出方向和粉丝方向各一个列表、一个按成员看的关系摘要。

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/api/v1/follows/me/following` | 登录 | 我关注的成员，按关注时间倒序。`page`（从 1 开始）、`pageSize`（默认 20，上限 100）；非法分页 `400/40002`。 |
| GET | `/api/v1/follows/me/followers` | 登录 | 关注我的成员，按关注时间倒序，分页同上。 |
| POST | `/api/v1/follows/me/following/{memberId}` | 登录 | 关注该成员。请求体可选 `{idempotencyKey}`（8–80 字）。重复关注返回 200 与同一条关系，不新增行。 |
| DELETE | `/api/v1/follows/me/following/{memberId}` | 登录 | 取消关注。没有这条关系时同样返回 200（`following=false`），不报错。 |
| GET | `/api/v1/follows/members/{memberId}` | 公开（登录可选） | 该成员的关系摘要：`memberId`、`followersCount`、`followingCount`、`following`（当前登录者是否关注了 ta；匿名或未登录时为 `false`）、`displayName`。 |

列表项字段：`memberId`、`displayName`、`followedAt`（ISO-8601）。分页响应统一 `data.items`、`data.page`、`data.pageSize`、`data.total`。关注/取消关注响应：`{memberId, following, followersCount, followedAt}`（取关时 `followedAt` 为 `null`）。

规则：
- 未登录返回 `401/41001`；`memberId` 缺失或不是合法成员编号返回 `400/40001`；目标不是存在中的成员档案返回 `404/49970 member not found`；不能关注自己，返回 `400/40001 cannot follow yourself`。**关注者自己也必须已建档**，否则返回 `400/40001 member profile required` —— 关注是成员之间的关系，没建档的账号关注别人会让对方粉丝列表出现空行。
- 目标必须存在成员档案：实现经 `MemberAccountHolder` 把 `memberId` 翻成账号 ID，再经 `AccountDisplayNameHolder` 确认账号存在；翻不到一律 `404/49970`，**不把未知字符串当成员**。
- 幂等：同一操作者、同一作用域（`follows.follow` / `follows.unfollow`）、同一 `idempotencyKey`、同一请求指纹返回首次响应；同键不同指纹返回 `409/49972`。幂等记录落 `app_idempotency_records`。
- 关注 / 取消关注写接口同事务写入业务表 `follows`、`app_audit_logs`（动作 `FOLLOW_ADDED` / `FOLLOW_REMOVED`，目标类型 `FOLLOW`）、`app_idempotency_records`（带幂等键时）和 `app_request_logs`。审计或幂等写入失败必须阻断写操作。
- 持久化落 `follows` 表（`follow_id` 主键、`follower_user_id`、`follower_member_id`、`followee_user_id`、`followee_member_id`、`created_at`，`(follower_user_id, followee_user_id)` 唯一）。模块启动时从库读回内存；取消关注删除对应行。
- 不修改 `profile` / `auth` 的表，只读它们的只读契约（`MemberAccountHolder`、`AccountDisplayNameHolder`、`MemberLookup`）。

PostgreSQL 是 `follows` 正式持久化验收依据。自动化测试必须用 `SpringBootTest` 的 `RANDOM_PORT` 通过真实 HTTP 请求进入后端，不允许用 MockMvc 替代真实链路。必须覆盖：关注后列表与摘要、取消关注、重复关注不新增行、关注自己 `400/40001`、未建档账号关注 `400/40001`、未知成员 `404/49970`、匿名 `401/41001`、非法分页 `400/40002`、幂等重放与同键不同指纹 `409/49972`。每个成功写接口后必须用独立 SQL 查询验证 `follows`、`app_audit_logs` 和 `app_request_logs`；带 `idempotencyKey` 时还必须验证 `app_idempotency_records`，并在测试日志输出 `SQL evidence`。`follows`、公共审计、幂等记录和请求日志必须同事务提交，审计失败或幂等写入失败都必须回滚业务写入。

### 个人数据导出（/me/data-export）

登录用户一次性拿到自己在站内的数据快照，用于迁移、留档或「我到底存了什么」的核对。

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/api/v1/me/data-export` | 登录 | 返回 `{generatedAt, userId, sections:[{section, data, truncated}]}`。 |

首版覆盖三块：`account`（用户名、邮箱、角色、状态、注册时间、最后登录、Minecraft 绑定）、`profile`（成员档案）、`notifications`（最近 100 条站内消息）。没有数据的块返回 `data:null`，不省略 section —— 前端能稳定渲染「这一类为空」。

边界：一次请求同步生成，不落文件、不发邮件；单块上限 100 条，超出时 `truncated=true`。社区帖子、活动报名、日程关注、白名单与考核记录按同一 `UserDataContributor` 契约在后续增量接入，不影响本端点响应结构。未登录 401/41001。

### 通知偏好（/notifications/me/preferences）

用户按通知类型开关站内消息。默认全部开启；关掉某类后，`deliver` 不再为该用户写入这条类型的收件记录，历史消息不受影响。

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| GET | `/api/v1/notifications/me/preferences` | 登录用户 | 返回 10 个类型的当前开关与 `availableTypes`，未设置过的类型按 `inApp=true` 返回。 |
| PUT | `/api/v1/notifications/me/preferences` | 登录用户 | 部分更新：只提交要改的项，未提交的类型保持不变。 |

请求（PUT）：

```json
{ "preferences": [ { "type": "ACTIVITY", "inApp": false } ] }
```

响应（两个方法同构）：

```json
{ "code": 0, "message": "ok", "data": { "preferences": [ { "type": "SYSTEM", "inApp": true, "updatedAt": null } ], "availableTypes": ["SYSTEM", "..."] } }
```

规则：`type` 必须是 `SYSTEM/AUDIT/WHITELIST/EXAM/CONTENT/RESOURCE/ATTENDANCE/COMMUNITY/ACTIVITY/OPS` 之一，否则 400/40001；`preferences` 为空或不是数组 400/40001；未登录 401/41001。PUT 幂等：重复提交同一值返回 200，不产生额外行。偏好只影响站内消息（`IN_APP`），不影响跨端通知模块自己的投递。持久化表 `notification_preferences`，按 `(user_id, notification_type)` 唯一，重启后读回。

## ops-image-market 模块接口

`ops-image-market` 由 `ops-core` 承载，路径前缀为 `/api/v1/ops-image-market`，负责镜像 provider、镜像目录、镜像版本、安全扫描摘要、兼容配置、部署模板、拉取计划、节点缓存快照和审计。除 `GET /health` 外均要求登录；读取接口要求 `HELPER`、`ADMIN` 或 `OWNER` 且具备 `NODE_READ`；写接口要求 `ADMIN` 或 `OWNER` 且具备 `NODE_WRITE`；provider 注册、provider 高风险更新、provider 启用、provider 归档、镜像或版本阻断、高风险拉取计划创建和拉取计划审批还要求 `HIGH_RISK_APPROVE` 或 `OWNER`。所有写接口支持 `idempotencyKey`，同一操作者、同一作用域、同一请求指纹返回原结果；同键不同指纹返回 `409/49712`。

健康和摘要接口包括 `GET /health` 和 `GET /admin/ops/summary`。摘要返回 provider、镜像、版本、模板、拉取计划、缓存快照、审计、幂等、测试控制、依赖适配模式和生产缺口。认证依赖不可用、超时或结构不兼容时分别返回 `502/47200`、`504/47201` 和 `502/47202`；测试控制头在本地测试控制关闭时必须被忽略。

provider 接口包括 `GET /admin/providers`、`GET /admin/providers/{providerId}`、`POST /admin/providers`、`PATCH /admin/providers/{providerId}`、`PATCH /admin/providers/{providerId}/enable`、`PATCH /admin/providers/{providerId}/disable`、`PATCH /admin/providers/{providerId}/archive` 和 `POST /admin/providers/{providerId}/health-refresh`。provider 字段包括 `providerId`、`displayName`、`registryType`、`status`、`healthStatus`、`endpointSummary`、`credentialRefSummary`、`allowedNamespaces`、`allowedSourceModules`、`allowedRiskLevels`、`syncPolicySummary`、`rateLimitSummary`、`lastHealthCheckedAt`、`degraded`、`degradeReasons`、`createdBy`、`updatedBy`、`createdAt` 和 `updatedAt`。provider 状态包括 `DRAFT`、`ENABLED`、`DISABLED` 和 `ARCHIVED`。provider 不存在返回 `404/49700`，状态冲突返回 `409/49710`，名称或镜像冲突返回 `409/49711`，端点、仓库或标签非法返回 `400/49713`，provider 不可用返回 `409/49719`。

镜像、版本、安全扫描和兼容配置接口包括 `GET /admin/images`、`GET /admin/images/{imageId}`、`POST /admin/images`、`PATCH /admin/images/{imageId}`、`PATCH /admin/images/{imageId}/publish`、`PATCH /admin/images/{imageId}/block`、`PATCH /admin/images/{imageId}/archive`、`GET /admin/images/{imageId}/versions`、`GET /admin/versions/{imageVersionId}`、`POST /admin/images/{imageId}/versions`、`PATCH /admin/versions/{imageVersionId}/approve`、`PATCH /admin/versions/{imageVersionId}/deprecate`、`PATCH /admin/versions/{imageVersionId}/block`、`PATCH /admin/versions/{imageVersionId}/archive`、`GET /admin/scans`、`GET /admin/scans/{scanId}`、`POST /admin/versions/{imageVersionId}/scans`、`GET /admin/compatibility-profiles`、`GET /admin/compatibility-profiles/{profileId}`、`POST /admin/compatibility-profiles`、`PATCH /admin/compatibility-profiles/{profileId}`、`PATCH /admin/compatibility-profiles/{profileId}/enable`、`PATCH /admin/compatibility-profiles/{profileId}/disable` 和 `PATCH /admin/compatibility-profiles/{profileId}/archive`。镜像状态包括 `DRAFT`、`PUBLISHED`、`DEPRECATED`、`BLOCKED` 和 `ARCHIVED`；版本状态包括 `DISCOVERED`、`APPROVED`、`DEPRECATED`、`BLOCKED` 和 `ARCHIVED`；兼容配置状态包括 `DRAFT`、`ENABLED`、`DISABLED` 和 `ARCHIVED`。镜像不存在返回 `404/49701`，版本不存在返回 `404/49702`，兼容配置不存在返回 `404/49703`，扫描不存在返回 `404/49705`，扫描不可用或过期返回 `409/49715`，兼容性失败返回 `409/49716`，真实执行被阻断返回 `409/49717`，签名阻断返回 `409/49718`，扫描依赖不可用返回 `502/47220`。

模板、拉取计划和缓存快照接口包括 `GET /admin/templates`、`GET /admin/templates/{templateId}`、`POST /admin/templates`、`PATCH /admin/templates/{templateId}`、`PATCH /admin/templates/{templateId}/enable`、`PATCH /admin/templates/{templateId}/disable`、`PATCH /admin/templates/{templateId}/archive`、`GET /admin/pull-plans`、`GET /admin/pull-plans/{planId}`、`POST /admin/pull-plans`、`PATCH /admin/pull-plans/{planId}/approve`、`PATCH /admin/pull-plans/{planId}/cancel`、`GET /admin/cache-snapshots` 和 `GET /admin/cache-snapshots/{snapshotId}`。模板状态包括 `DRAFT`、`ENABLED`、`DISABLED` 和 `ARCHIVED`；拉取计划状态包括 `RISK_REVIEW_REQUIRED`、`SIMULATED_READY`、`EXECUTION_BLOCKED`、`CANCELED`、`FAILED` 和 `SUCCEEDED_SIMULATED`。模板不存在返回 `404/49704`，拉取计划不存在返回 `404/49706`，缓存快照不存在返回 `404/49707`，ops-control 依赖不可用返回 `502/47210`，拉取计划写入失败返回 `500/55903`。

审计接口为 `GET /admin/audit-logs`。审计筛选支持 `actorUserId`、`action`、`targetType`、`targetId`、`providerId`、`imageId`、`imageVersionId`、`templateId`、`planId`、`result`、`riskLevel`、`from`、`to` 和 `sort`。审计字段至少包括 `requestId`、`actorUserId`、`actorRole`、`actorPermissions`、`sourceIp`、`targetType`、`targetId`、`action`、`riskLevel`、`reason`、`paramsSummary`、`beforeState`、`afterState`、`result`、`failureReason`、`createdAt` 和目标对象引用字段。审计写入失败必须阻断对应写操作并返回 `500/55901`。涉及数据库新增或更新的自动化测试必须通过真实 HTTP 请求进入后端，覆盖请求接收、后端处理、数据库写入、后端处理结果和响应返回；完成后必须使用独立 SQL 查询验证 provider、镜像、版本、兼容配置、模板、扫描、拉取计划、审计和请求日志证据，并在测试日志输出 `SQL evidence`。

## cross-platform-notification 模块接口

`cross-platform-notification` 由 `ops-core` 承载，路径前缀为 `/api/v1/cross-platform-notification`，负责外部渠道 provider、能力点、模板映射、路由、模拟投递、投递尝试、收件人快照、审计和运维摘要。除 `GET /health` 外均要求登录；读取接口要求 `NODE_READ` 或 `HIGH_RISK_APPROVE`；provider 写入要求 `NODE_WRITE` 且操作者为 `ADMIN` 或 `OWNER`；模板映射写入要求 `NODE_WRITE` 且操作者为 `ADMIN` 或 `OWNER`；路由创建、测试和高风险变更要求 `HIGH_RISK_APPROVE` 且操作者为 `ADMIN` 或 `OWNER`；模拟投递和重试要求 `NODE_WRITE` 且操作者为 `ADMIN` 或 `OWNER`。所有写接口必须带 `idempotencyKey`，同一操作者、同一作用域、同一请求指纹返回原结果；同键不同指纹返回 `409/49962`。

健康和摘要接口包括 `GET /health` 和 `GET /admin/ops/summary`。摘要返回 provider、能力点、模板映射、路由、投递、尝试、收件人、审计、幂等、降级状态和生产缺口。认证依赖不可用、超时或结构不兼容时分别返回 `502/47150`、`504/47151` 和 `502/47152`；测试控制头在本地测试控制关闭时必须被忽略。

provider 接口包括 `GET /admin/providers`、`GET /admin/providers/{providerId}`、`POST /admin/providers`、`PATCH /admin/providers/{providerId}`、`PATCH /admin/providers/{providerId}/enable`、`PATCH /admin/providers/{providerId}/disable` 和 `PATCH /admin/providers/{providerId}/archive`。provider 字段包括 `providerId`、`channel`、`displayName`、`status`、`endpointSummary`、`credentialRefSummary`、`receiverPolicy`、`allowedSourceModules`、`allowedRiskLevels`、`rateLimitSummary`、`healthStatus`、`lastTestAt`、`lastDeliveryAt`、`degraded`、`degradeReasons`、`createdBy`、`updatedBy`、`createdAt` 和 `updatedAt`。provider 不存在返回 `404/49950`，provider 冲突返回 `409/49961`，状态冲突返回 `409/49960`，安全端点非法返回 `400/49963`，接收方非法返回 `400/49964`，变量非法返回 `400/49965`，能力不匹配返回 `400/49966`。

能力点接口包括 `GET /admin/capabilities` 和 `GET /admin/capabilities/{capabilityId}`。能力点字段包括 `capabilityId`、`providerId`、`channel`、`supportsMarkdown`、`supportsRichBlocks`、`supportsImages`、`supportsThreads`、`supportsMentions`、`supportsDeliveryCallback`、`maxTitleLength`、`maxBodyLength`、`maxReceiversPerRequest`、`rateLimitSummary` 和 `updatedAt`。能力点不存在返回 `404/49956`。

模板映射接口包括 `GET /admin/template-mappings`、`GET /admin/template-mappings/{mappingId}`、`POST /admin/template-mappings`、`PATCH /admin/template-mappings/{mappingId}`、`PATCH /admin/template-mappings/{mappingId}/enable`、`PATCH /admin/template-mappings/{mappingId}/disable` 和 `PATCH /admin/template-mappings/{mappingId}/archive`。模板映射字段包括 `mappingId`、`sourceModule`、`sourceTemplateRef`、`providerId`、`channel`、`externalTemplateKey`、`allowedVariables`、`renderMode`、`fallbackTitleTemplate`、`fallbackBodyTemplate`、`status`、`version`、`createdBy`、`updatedBy`、`createdAt` 和 `updatedAt`。模板映射状态包括 `DRAFT`、`ENABLED`、`DISABLED` 和 `ARCHIVED`。模板映射冲突返回 `409/49961`，状态冲突返回 `409/49960`。

路由和投递接口包括 `GET /admin/routes`、`GET /admin/routes/{routeId}`、`POST /admin/routes`、`PATCH /admin/routes/{routeId}`、`PATCH /admin/routes/{routeId}/enable`、`PATCH /admin/routes/{routeId}/disable`、`PATCH /admin/routes/{routeId}/archive`、`POST /admin/routes/{routeId}/test`、`POST /admin/deliveries`、`GET /admin/deliveries`、`GET /admin/deliveries/{deliveryId}`、`PATCH /admin/deliveries/{deliveryId}/retry`、`PATCH /admin/deliveries/{deliveryId}/cancel`、`GET /admin/attempts`、`GET /admin/attempts/{attemptId}`、`GET /admin/receivers` 和 `GET /admin/receivers/{receiverId}`。路由字段包括 `routeId`、`displayName`、`sourceModule`、`eventType`、`riskLevel`、`matchers`、`providerId`、`templateMappingId`、`receiverSummary`、`groupingPolicy`、`retryPolicySummary`、`status`、`lastTestDeliveryId`、`createdBy`、`updatedBy`、`createdAt` 和 `updatedAt`。投递字段包括 `deliveryId`、`sourceModule`、`sourceId`、`eventType`、`riskLevel`、`routeId`、`providerId`、`channel`、`templateMappingId`、`receiverSummary`、`payloadSummary`、`status`、`attempts`、`lastAttemptAt`、`nextRetryAt`、`expiresAt`、`failureCode`、`failureSummary`、`createdBy`、`updatedBy`、`createdAt`、`updatedAt` 和 `receiverId`。尝试字段包括 `attemptId`、`deliveryId`、`providerId`、`channel`、`attemptNo`、`status`、`requestSummary`、`responseSummary`、`failureCode`、`failureSummary`、`startedAt`、`finishedAt` 和 `simulated`。收件人字段包括 `receiverId`、`providerId`、`channel`、`receiverType`、`sourceModule`、`displayName`、`targetRefSummary`、`verified`、`degraded`、`degradeReasons`、`lastUsedAt` 和 `createdAt`。路由不存在返回 `404/49952`，投递不存在返回 `404/49953`，尝试不存在返回 `404/49954`，收件人不存在返回 `404/49955`，路由冲突返回 `409/49961`，路由状态冲突返回 `409/49960`，真实外部投递被阻断返回 `409/49967`，重试窗口过期返回 `409/49968`。

审计接口为 `GET /admin/audit-logs`。审计筛选支持 `actorUserId`、`action`、`targetType`、`targetId`、`providerId`、`mappingId`、`routeId`、`deliveryId`、`attemptId`、`receiverId`、`sourceModule`、`result`、`riskLevel`、`from`、`to` 和 `sort`。审计字段至少包括 `requestId`、`actorUserId`、`actorRole`、`actorPermissions`、`targetType`、`targetId`、`action`、`riskLevel`、`reason`、`paramsSummary`、`beforeState`、`afterState`、`result`、`failureReason`、`providerId`、`mappingId`、`routeId`、`deliveryId`、`attemptId`、`receiverId`、`sourceModule`、`sourceIp`、`createdAt` 和 `requestIdRef`。审计写入失败必须阻断对应写操作并返回 `500/55801` 或 `500/55803`。涉及数据库新增或更新的自动化测试必须通过真实 HTTP 请求进入后端，完成后使用独立 SQL 查询验证 provider、模板映射、路由、投递、尝试、收件人、审计和请求日志证据，并在测试日志输出 `SQL evidence`。

## community 模块接口

`community` 由 `engagement-core` 承载，路径前缀为 `/api/v1/community`，负责板块、帖子、评论、点赞、收藏、投票、举报、工单、处罚、审计和运维摘要。公开读取接口不要求认证；`/me/**` 要求 `Authorization: Bearer <token>` 或可信网关身份头；后台读取接口要求 `HELPER`、`ADMIN` 或 `OWNER`；后台板块、处罚、投票和高影响状态写入要求 `ADMIN` 或 `OWNER`，帖子评论审核、举报和工单处理允许 `HELPER`、`ADMIN` 或 `OWNER`。`community` 只能通过认证上下文、profile 成员快照、content/resource 快照、notification 降级结果和 attendance 贡献候选语义适配前序模块，不得直接读取 auth、profile、notification、content、resource、attendance 或其他前序模块数据库，不执行真实服务器命令。

板块状态包括 `DRAFT`、`ACTIVE`、`LOCKED` 和 `ARCHIVED`，可见性包括 `PUBLIC`、`MEMBER_ONLY` 和 `STAFF_ONLY`。帖子类型包括 `DISCUSSION`、`QUESTION`、`GUIDE`、`SHOWCASE`、`SUGGESTION`、`ANNOUNCEMENT_DISCUSSION` 和 `RESOURCE_DISCUSSION`。帖子状态包括 `DRAFT`、`PENDING_REVIEW`、`APPROVED`、`NEEDS_CHANGES`、`REJECTED`、`LOCKED`、`OFFLINE`、`ARCHIVED` 和 `DELETED`。评论状态包括 `PENDING_REVIEW`、`APPROVED`、`NEEDS_CHANGES`、`REJECTED`、`OFFLINE`、`ARCHIVED` 和 `DELETED`。举报状态包括 `OPEN`、`UNDER_REVIEW`、`RESOLVED`、`DISMISSED`、`ESCALATED` 和 `ARCHIVED`。工单状态包括 `OPEN`、`WAITING_STAFF`、`WAITING_USER`、`RESOLVED`、`CLOSED` 和 `ARCHIVED`。处罚状态包括 `ACTIVE`、`EXPIRED`、`REVOKED` 和 `ARCHIVED`。投票状态包括 `DRAFT`、`OPEN`、`CLOSED` 和 `ARCHIVED`。

公开接口包括 `GET /boards`、`GET /boards/{boardId}`、`GET /posts`、`GET /posts/{postId}`、`GET /posts/{postId}/comments`、`GET /polls`、`GET /polls/{pollId}` 和 `GET /search`。板块列表支持 `page`、`pageSize`、`keyword`、`visibility`、`status` 和 `sort`，`sort` 可为 `sortOrder_asc`、`lastPostAt_desc`、`postCount_desc` 和 `createdAt_desc`。帖子列表支持 `page`、`pageSize`、`keyword`、`boardId`、`type`、`tag` 和 `sort`，`sort` 可为 `lastCommentAt_desc`、`createdAt_desc`、`likeCount_desc` 和 `viewCount_desc`；无论 `sort` 如何，`pinned=true` 的帖子始终排在最前，置顶组内部按 `pinnedAt` 倒序，其余按 `createdAt` 倒序（前端按 `pinned` 字段切置顶分组，顺序必须与之一致）。评论列表支持 `page`、`pageSize` 和 `sort`，`sort` 可为 `createdAt_asc`、`createdAt_desc` 和 `likeCount_desc`。搜索支持 `scope=ALL|POST|COMMENT|BOARD`、`keyword`、`page` 和 `pageSize`。公开响应字段包括板块、帖子、评论、投票的业务 ID、标题、摘要、正文或脱敏正文、作者快照、状态、`pinned` / `pinnedAt`、计数、标签、关联内容或资源快照、创建更新时间和公开可见的审核摘要；公开接口只展示公开且可见的 `ACTIVE` 板块、`APPROVED` 帖子评论和 `OPEN` 或 `CLOSED` 投票。`GET /community/topics` 是标签聚合榜：支持 `page`、`pageSize`（默认 20、上限 100）、`keyword` 和 `sort`（`postCount_desc` 缺省，另有 `postCount_asc`、`tag_asc`、`tag_desc`），返回 `tag` 与 `postCount`，`total` 为全站去重后的标签总数而不是本页条数；非法 `page`/`pageSize` 返回 `400/40002`，非法 `sort` 返回 `400/40003`。

**作者快照的字段真相（2026-12-17 定）**：帖子、评论、工单消息、举报的 `author` 快照固定包含 `userId`、`memberId`、`displayNameSnapshot`、`avatarUrlSnapshot`、`memberGroupSnapshot`、`memberStatusSnapshot`、`minecraftIdSnapshot` 和 `profileSnapshotStale`。`memberId` 取该账号在 profile 的真实成员编号（`mem_*`），未建档时为 `null`，**不得由 `userId` 拼接合成**（原来的 `member-<userId>` 是假号）；`memberStatusSnapshot` 取真实档案状态（如 `ACTIVE`、`PENDING_ACTIVATION`），未建档时回 `PENDING_PROFILE`；`minecraftIdSnapshot` 取账号真实的 Minecraft 绑定，未绑定或 profile/auth 未装配（模块切片）时为 `null`，**不得编造**（原来的 `<userId>_mc` 作废）。

当前用户接口包括 `GET /me/posts`、`GET /me/favorites`、`POST /me/media`、`GET /media/{fileName}`、`POST /me/posts`、`PATCH /me/posts/{postId}`、`POST /me/posts/{postId}/submit`、`PATCH /me/posts/{postId}/withdraw`、`POST /me/posts/{postId}/comments`、`PATCH /me/comments/{commentId}`、`PATCH /me/comments/{commentId}/archive`、`POST /me/posts/{postId}/like`、`DELETE /me/posts/{postId}/like`、`POST /me/comments/{commentId}/like`、`DELETE /me/comments/{commentId}/like`、`POST /me/posts/{postId}/favorite`、`DELETE /me/posts/{postId}/favorite`、`POST /me/polls`、`POST /me/polls/{pollId}/votes`、`POST /me/posts/{postId}/reports`、`POST /me/comments/{commentId}/reports`、`GET /me/reports`、`POST /me/tickets`、`GET /me/tickets`、`GET /me/tickets/{ticketId}`、`PATCH /me/tickets/{ticketId}` 和 `POST /me/tickets/{ticketId}/close`。发帖请求字段包括 `boardId`、`type`、`title`、`summary`、`body`、`tags`、`linkedContentId`、`linkedResourceId` 和 `idempotencyKey`，成功返回 `201` 和帖子详情；修改、提交和撤回只能由作者操作。评论请求字段包括 `parentCommentId`、`body` 和 `idempotencyKey`，最多支持一层父评论。点赞、收藏和取消接口返回目标对象计数。投票请求字段包括 `optionIds` 和 `idempotencyKey`，同一用户同一投票只能成功投一次。**投票可以由普通用户直接发起**：`POST /me/polls` 对所有登录用户开放（原来只有 `/admin/polls` 的 `ADMIN`/`OWNER` 能建）。发起字段包括 `title`、`description`、`options`（2–10 项，每项 `label` 非空且 ≤80 字，否则 `400/40001`）、`multipleChoice`、`minChoices`、`maxChoices`、`eligibleVisibility`、`anonymousResult`、`resultsVisibility`、`reason` 和 `idempotencyKey`，成功返回 `201` 且状态为 `DRAFT`（要管理员 `PATCH /admin/polls/{pollId}/open` 才会出现在公开列表）。可选 `postId` 有两种用法：**带上**表示把投票挂在该帖子上，此时必须是发起人自己的、状态为 `APPROVED` 的帖子，否则 `404/49001`（不是自己的）或 `409/49013`（尚未审核通过）；**不带**表示独立投票，不依附任何帖子，因此 `GET /polls` 是它唯一的公开入口，`postId` 回 `null`。`GET /polls` 支持 `page` 和 `pageSize`，默认只返回 `OPEN` 和 `CLOSED`，排序为「进行中在前、再按 `createdAt` 倒序」；`status=DRAFT` 只对 `HELPER`/`ADMIN`/`OWNER` 生效。`resultsVisibility` 决定票数何时可见：`AFTER_VOTE`（默认）表示**投票后才看得到**，`ALWAYS` 表示一开始就公开；投票详情与投票响应都带 `resultsVisibility`、`hasVoted` 和 `myOptions`（本人投的选项 id，游客为空数组）。**票数未公开时 `voteCount` 和每个选项的 `voteCount` 返回 `null` 而不是 `0`** —— `0` 会被读成「这项没人投」，`null` 才表达「还没到公开时机」；投票 `CLOSED` 之后一律公开，不受 `resultsVisibility` 限制。举报请求字段包括 `reasonType`、`description`、`evidenceLinks` 和 `idempotencyKey`，重复开放举报返回 `409/49021`。工单创建字段包括 `type`、`title`、`body`、`relatedObject` 和 `idempotencyKey`，回复字段包括 `messageType`、`body`、`attachments` 和 `idempotencyKey`，关闭字段包括 `reason` 和 `idempotencyKey`。

### 我的帖子、收藏与附件

`GET /me/posts` 返回作者本人的帖子，支持 `page`、`pageSize` 与 `status`（草稿、待审、已通过等均可查，`DELETED` 除外），按 `createdAt` 倒序，返回统一分页结构 `items`、`page`、`pageSize`、`total`。作者能看到自己未通过审核的帖子，但只有 `APPROVED` 的条目在公开详情页可达。

`GET /me/favorites` 返回本人收藏的帖子，支持 `page`、`pageSize`，只列出仍为 `APPROVED` 的帖子——否则列表里会挂着点进去 404 的死链。收藏集合不带收藏时间戳，因此按帖子 `createdAt` 倒序，不是「最近收藏」顺序。收藏动作本身走 `POST /me/posts/{postId}/favorite`，只接受**公开可见**的帖子，草稿或待审帖子返回 `404/49001`（不是 409），所以收藏集合里不会留下未公开内容。

`POST /me/media` 上传图片或视频，`multipart/form-data` 字段名 `file`，登录即可调用、不要求额外角色；成功返回 `201` 与 `mediaId`、`url`、`kind`、`mimeType`、`bytes`，并记录 `COMMUNITY_MEDIA_UPLOADED`。图片单文件上限 5 MB，视频单文件上限 200 MB；视频再按人按自然日累计 200 MB，超额返回 `429/42901`，文案里带剩余额度。

`GET /media/{fileName}` 读取已上传附件，**不做鉴权**（页面里的 `<img>`、`<video>` 带不上 `Authorization` 头），返回二进制流并带 `Cache-Control: public, max-age=31536000, immutable` 与 `Accept-Ranges: bytes`；文件名不存在或已被清理返回 `404/40401`。

`GET /topics` 按帖子标签聚合话题（公开、免登录），草稿、待审和已删除帖子的标签**不计入**。新标签的开通门槛是「连续三天每天至少发一帖」；门槛不足时发帖照常成功（发帖是主操作），只把新标签剔除并在响应的 `skippedTopics` 里回传，由前端提示。`HELPER`、`ADMIN`、`OWNER` 不受门槛限制。

后台接口包括 `GET /admin/boards`、`POST /admin/boards`、`PATCH /admin/boards/{boardId}`、`PATCH /admin/boards/{boardId}/archive`、`GET /admin/posts`、`GET /admin/posts/{postId}`、`PATCH /admin/posts/{postId}/approve`、`PATCH /admin/posts/{postId}/reject`、`PATCH /admin/posts/{postId}/request-changes`、`PATCH /admin/posts/{postId}/offline`、`PATCH /admin/posts/{postId}/archive`、`PATCH /admin/posts/{postId}/delete`、`POST /admin/posts/{postId}/pin`、`POST /admin/posts/{postId}/unpin`、`GET /admin/comments`、`PATCH /admin/comments/{commentId}/approve`、`PATCH /admin/comments/{commentId}/reject`、`PATCH /admin/comments/{commentId}/offline`、`GET /admin/reports`、`GET /admin/reports/{reportId}`、`PATCH /admin/reports/{reportId}/assign`、`PATCH /admin/reports/{reportId}/resolve`、`PATCH /admin/reports/{reportId}/dismiss`、`GET /admin/tickets`、`GET /admin/tickets/{ticketId}`、`PATCH /admin/tickets/{ticketId}/assign`、`POST /admin/tickets/{ticketId}/messages`、`PATCH /admin/tickets/{ticketId}/status`、`POST /admin/penalties`、`PATCH /admin/penalties/{penaltyId}`、`PATCH /admin/penalties/{penaltyId}/revoke`、`POST /admin/polls`、`PATCH /admin/polls/{pollId}`、`PATCH /admin/polls/{pollId}/open`、`PATCH /admin/polls/{pollId}/close`、`GET /admin/audit-logs` 和 `GET /admin/ops/summary`。后台列表统一支持 `page`、`pageSize`、模块字段筛选和合法排序，非法分页返回 `400/40002`，非法排序返回 `400/40003`。板块写入字段包括 `slug`、`name`、`description`、`visibility`、`status`、`allowedPostTypes`、`tags`、`sortOrder`、`reason` 和 `idempotencyKey`。审核请求字段包括 `reviewComment`、`internalNote`、`publicReason`、`reason` 和 `idempotencyKey`，对公开响应必须隐藏 `internalNote`。处罚创建必须带 `targetUserId`、`targetMemberId`、`type`、`publicReason`、`reason`、`confirmText=CREATE_COMMUNITY_PENALTY` 和 `idempotencyKey`，撤销处罚必须带 `confirmText=REVOKE_COMMUNITY_PENALTY`。`targetMemberId` 必须是目标账号在 profile 的真实成员编号；profile 已装配且该账号已建档时，与真实 `memberId` 不一致返回 `400/40001`，**服务端不得用 `targetUserId` 拼接替代**；未建档或 profile 未装配（切片）时按请求值原样记录。置顶/取消置顶 `POST /admin/posts/{postId}/pin|unpin` 只放行 `ADMIN` 或 `OWNER`（`HELPER` 的审核权限不外溢到展示权重），请求字段为 `reason` 和可选 `idempotencyKey`，只允许置顶 `APPROVED` 帖子，响应返回帖子详情并带 `pinned` / `pinnedAt`；置顶写 `pinnedAt`，取消置顶把 `pinnedAt` 置空。帖子 `submit` 成功时必须把所属板块 `lastPostAt` 推到本次提交时间（只前进不后退）；建草稿 `DRAFT` 不写，因为草稿可能永远不投递。

写接口幂等使用请求体内 `idempotencyKey`，长度 `8-80`。幂等作用域按接口固定为 board、post、comment、reaction、favorite、poll、report、ticket、penalty 和 moderation 对应操作；同一操作者、同一作用域、同一幂等键、同一请求指纹返回原响应；同键不同指纹返回 `409/49017` 并回滚业务变更。帖子提交限频：同一用户两次 `POST /community/me/posts/{postId}/submit` 之间至少间隔 10 秒（`beiming.community.post-interval-seconds` 可配），窗口内再次提交返回 `429/42902`「发帖太频繁了，请等 N 秒后再试」，帖子保持原状态不变；**被 `400/49024` 违规拒绝的那次不占用额度**，改完内容可立即重发。仅约束提交，建草稿与撤回不限频。状态流转规则为：帖子从 `DRAFT`、`NEEDS_CHANGES` 或 `PENDING_REVIEW` 可修改，提交时先过机器初筛——命中明确违规词直接拒绝且不入库（`400/49024`），命中「可疑」规则（联系方式、广告招揽、辱骂、刷屏）才进入 `PENDING_REVIEW`，其余正常内容直接 `APPROVED` 立即公开（不区分角色，管理员与普通用户同一套规则）；外链不作为可疑信号（贴 mod 站、GitHub、资源站是社区日常），带链接的正文照常直发；**已发布（`APPROVED`）的帖子在 `submittedAt` 之后 24 小时内允许作者修改**（`beiming.community.post-edit-window-hours` 可配，默认 24；≤0 关闭，即发出去即锁死），窗口从提交时刻算而不从 `updatedAt` 算，改一次不续期；窗口内修改必须重新过初筛——**草稿（`DRAFT`）和待修改（`NEEDS_CHANGES`）是作者私下半成品，改内容不拦**（它们在 `submit` 时统一判定）；**已发布（`APPROVED`）和待审（`PENDING_REVIEW`）只要改过标题或正文就重新过一遍**：改出违规内容返回 `400/49024` 且原内容保持不变（判定在写库之前做，被拒的正文不会留在记录里），已发布帖改出可疑内容自动回到 `PENDING_REVIEW` 等人工确认（待审帖改完仍是待审），正常改动保持原状态；超过窗口或非作者修改返回 `409/49011`；帖子详情响应带 `edited`（由 `editedAt` 非空推导：只有作者在帖子已提交（`APPROVED` 或 `PENDING_REVIEW`）后编辑过才会写入，管理员审核/置顶/下架等动作不写）与 `editDeadline`（仅 `APPROVED` 有值，其余 `null`）；作者本人可读取自己处于 `DRAFT`、`PENDING_REVIEW`、`NEEDS_CHANGES` 或 `REJECTED` 状态的帖子正文（供编辑预填），读取不计浏览，其他人和游客读取这些状态一律 404；待审的帖子可审核为 `APPROVED`、`REJECTED` 或 `NEEDS_CHANGES`，已公开帖子可下架、归档或软删除；评论从 `PENDING_REVIEW` 审核后公开或退回，公开评论可下架；投票只能从 `DRAFT` 打开，从 `OPEN` 关闭（作者自助发起的投票同样是 `DRAFT` 起步，开放/关闭仍由管理员执行；独立投票不挂帖子，`postId` 为空）；举报从 `OPEN` 或 `UNDER_REVIEW` 处理为 `RESOLVED`、`DISMISSED` 或 `ESCALATED`；工单可在等待用户和等待工作人员之间回复，最终进入 `RESOLVED`、`CLOSED` 或 `ARCHIVED`；处罚从 `ACTIVE` 可更新、过期或撤销。

失败降级规则为：auth 依赖不可用、超时和结构不兼容分别返回 `502/49200`、`504/49201` 和 `502/49202`；profile 快照不可用、超时和结构不兼容分别返回 `502/49210`、`504/49211` 和 `502/49212`；notification 投递失败不回滚帖子下架、审核或处罚核心状态，但必须在响应写入 `notificationFailure` 并记录失败摘要；content 快照不可用、超时和结构不兼容分别返回 `502/49230`、`504/49231` 和 `502/49232`；resource 快照不可用、超时和结构不兼容分别返回 `502/49240`、`504/49241` 和 `502/49242`；attendance 贡献候选当前只保留语义，不得直连 attendance 数据库。审计不得泄露 Authorization、Cookie、token、内部备注、下游完整响应、服务器命令、内部路径、节点凭据或终端内容。

错误码保持现有语义：字段校验失败返回 `400/40001`，分页非法返回 `400/40002`，排序非法返回 `400/40003`，未登录返回 `401/41000`，会话无效返回 `401/41001`，token 格式错误返回 `401/41003`，角色不足返回 `403/42001`，板块不存在返回 `404/49000`，帖子不存在返回 `404/49001`，评论不存在返回 `404/49002`，投票不存在返回 `404/49003`，举报不存在返回 `404/49004`，工单不存在返回 `404/49005`，处罚不存在返回 `404/49006`，板块冲突返回 `409/49010`，帖子状态冲突返回 `409/49011`，评论状态冲突返回 `409/49012`，投票状态冲突返回 `409/49013`，举报状态冲突返回 `409/49014`，工单状态冲突返回 `409/49015`，处罚状态冲突返回 `409/49016`，幂等冲突返回 `409/49017`，投票资格、选项或重复投票冲突返回 `409/49020`，重复举报返回 `409/49021`，发帖评论或待激活档案限制返回 `409/49022`，评论层级冲突返回 `409/49023`，模块内部错误返回 `500/54000`，审计写入失败返回 `500/54001`，状态写入失败返回 `500/54002`，互动写入失败返回 `500/54003`。

PostgreSQL 是 `community` 正式持久化验收依据。成功写接口必须经 `SpringBootTest` 的 `RANDOM_PORT` 通过真实 HTTP 请求进入后端，不允许用 MockMvc，不允许使用 `X-Test-Flow-Id`。测试必须覆盖后台创建 board，用户创建和提交 post，后台审核、下架、归档和删除 post，用户评论和评论审核，like、favorite、poll 创建开放关闭投票，report 创建分配处理，ticket 创建回复关闭，penalty 创建撤销，公开读取与后台读取，字段校验，认证失败，权限不足，资源不存在，状态冲突，幂等重放与冲突，失败降级，审计列表和 ops summary。每个成功写接口必须用独立 SQL 查询验证 `community_boards`、`community_posts`、`community_comments`、`community_reactions`、`community_favorites`、`community_polls`、`community_poll_votes`、`community_reports`、`community_tickets`、`community_ticket_messages` 或 `community_penalties` 对应业务表，以及 `app_audit_logs`、`app_request_logs` 和 `app_idempotency_records`。业务表、公共审计、幂等记录和请求日志必须同事务提交，审计、幂等或请求日志失败必须阻断写操作，幂等冲突必须回滚业务变更，并在测试日志输出 `SQL evidence`。

**持久化必须闭环到读（2026-11-29 补）。** 只写不读的模块不算落库：`CommunityPersistence` 除写方法外还必须提供读回方法，模块启动时必须用它们把库里的状态读回内存。当前读回契约固定为 11 个方法：`loadBoards`、`loadPosts`、`loadComments`、`loadReactions`、`loadFavorites`、`loadPolls`、`loadPollVotes`、`loadReports`、`loadTickets`、`loadTicketMessages`、`loadPenalties`；`NoopCommunityPersistence` 一律返回空集合。

回读必须满足以下口径，缺任一条都视为未闭环：

1. **覆盖而非合并。** 库里有行时整体替换内存集合，不合并。库里那份包含「已归档 / 已删除」这类决定，合并会让已删除的记录复活。读回为空（内存模式或空库首次启动）时不做任何替换，保持初始状态（含 `seedBoard()` 的默认板块）。
2. **重建派生索引。** 点赞、收藏、投票这三类互动在内存里是 `actorUserId:POST:<postId>` / `actorUserId:COMMENT:<commentId>` / `actorUserId:<pollId>` 形式的去重键集合，必须由 `community_reactions`、`community_favorites`、`community_poll_votes` 的 `active=true` 行重建；否则重启后重复点赞会被判成首次、取消点赞找不到记录。工单消息必须按 `ticketId` 归集回各自的 `TicketRecord.messages`。
3. **推进主键序号。** 所有 `xxx-<n>` 形式的业务标识里最大的 `n` 必须抬到 `idSeq` 之上，否则重启后新建的 `board-1001` 会撞库里已有的同号主键（whitelist、attendance 都踩过）。
4. **回读断言必须看内存态本身，不能走 HTTP。** 新起实例的 HTTP 读会被内存响应模型冒充成持久化，这正是假持久化能一直绿的原因。验收方式是「写入 → 重建模块实例 → 断言内存快照」，参照 `AttendanceReloadIntegrationTest`。
5. **一旦模块有了启动回读，测试的隔离必须同时管库和内存两层。** 同一 Testcontainers 库的数据不随 Spring 上下文重建清空，新上下文启动即回读上一用例的行。使用 `@DirtiesContext` 的用例必须在删库后同步重置内存（同包可见的 `reset()`），否则后续用例跑在幽灵数据上。

回读涉及的列缺失必须先补迁移，不允许只在 Java 对象里放字段。新增列一律用 `ADD COLUMN IF NOT EXISTS`。

## activity 模块接口

`activity` 由 `engagement-core` 承载，路径前缀为 `/api/v1/activity`，负责活动发布、报名、候补、签到、结果、奖励、贡献候选、审计和运维摘要。公开读取接口不要求认证；`/me/**` 要求登录或可信网关身份头；后台读取要求 `HELPER`、`ADMIN` 或 `OWNER`；活动发布、下架、归档、删除、结果发布和贡献候选生成要求 `ADMIN` 或 `OWNER`，其他活动维护、报名审核、签到和奖励处理允许 `HELPER`、`ADMIN` 或 `OWNER`。`activity` 只能通过 profile 快照、content 快照、notification 降级结果、attendance 贡献候选快照和 calendar summary API 或快照适配，不得直接读取 community、attendance、calendar 或其他模块数据库。

活动类型包括 `BUILD`、`REDSTONE`、`PVE`、`PVP`、`COMMUNITY`、`MAINTENANCE` 和 `OTHER`。活动可见性包括 `PUBLIC`、`MEMBER_ONLY`、`STAFF_ONLY` 和 `INVITE_ONLY`。报名策略包括 `OPEN`、`REVIEW_REQUIRED`、`INVITE_ONLY` 和 `CLOSED`。活动状态包括 `DRAFT`、`PENDING_REVIEW`、`APPROVED`、`REJECTED`、`NEEDS_CHANGES`、`PUBLISHED`、`REGISTRATION_OPEN`、`REGISTRATION_CLOSED`、`RUNNING`、`COMPLETED`、`RESULT_PUBLISHED`、`OFFLINE`、`ARCHIVED` 和 `DELETED`。报名状态包括 `SUBMITTED`、`CONFIRMED`、`WAITLISTED`、`REJECTED`、`CANCELED`、`CHECKED_IN` 和 `NO_SHOW`。结果状态包括 `DRAFT` 和 `PUBLISHED`。奖励状态包括 `PENDING_ISSUE`、`ISSUED` 和 `REVOKED`。贡献候选状态固定为 `PENDING`，等待 attendance 后续正式入口接收。

公开接口包括 `GET /events`、`GET /events/{activityIdOrSlug}`、`GET /events/{activityId}/result` 和 `GET /calendar-summary`。`GET /events` 支持 `page`、`pageSize`、`keyword`、`type` 和 `sort`，`sort` 可为 `startAt_asc`、`startAt_desc`、`publishedAt_desc` 和 `createdAt_desc`，缺省等价 `createdAt_desc`；`type` 只接受 `BUILD`、`REDSTONE`、`PVE`、`PVP`、`COMMUNITY`、`MAINTENANCE`、`OTHER`，非法值返回 `400/40001`，非法 `sort` 返回 `400/40003`。公开活动只展示 `PUBLISHED`、`REGISTRATION_OPEN`、`REGISTRATION_CLOSED`、`RUNNING`、`COMPLETED` 和 `RESULT_PUBLISHED`。公开详情字段包括 `activityId`、`slug`、`title`、`summary`、`description`、`type`、`visibility`、`registrationPolicy`、`status`、`startAt`、`endAt`、`registrationOpenAt`、`registrationCloseAt`、`capacity`、`waitlistCapacity`、报名和签到计数、地点、封面、标签、profile 快照是否陈旧、相邻活动 `prevEvent` / `nextEvent` 和时间字段。`prevEvent` / `nextEvent` 是同一公开可见集合按 `startAt` 升序（同刻按 `createdAt` 升序）排好后紧邻的两条，只含 `activityId` / `slug` / `title` / `startAt`，到头为 `null`；前端不再为相邻导航另拉列表。结果接口只在活动为 `RESULT_PUBLISHED` 且结果为 `PUBLISHED` 时返回 `result` 和公开 `rewards`，否则返回 `404/49602`；`result.participantTotal` 是有效报名数（`CONFIRMED` / `CHECKED_IN` / `NO_SHOW`，不含候补与已取消），`result.winnerTotal` 是该活动未被撤销的奖励按用户去重后的人数，两者都按查询时的真实数据现算，不落库也不写死。日历摘要返回活动日程只读快照，供 calendar 通过正式语义同步。

当前用户接口包括 `GET /me/registrations`、`GET /me/registrations/{registrationId}`、`POST /me/events/{activityId}/registrations`、`POST /me/registrations/{registrationId}/cancel`、`GET /me/events/{activityId}/check-in` 和 `GET /me/rewards`。报名请求字段包括 `answers`、`guestCount`、`note` 和 `idempotencyKey`，当前 `guestCount` 只允许 `0`。报名仅在活动 `REGISTRATION_OPEN` 且服务端当前时间位于报名窗口内成功；成员专属活动要求 profile 成员快照可用。容量未满返回 `CONFIRMED`，容量满且候补容量可用返回 `WAITLISTED`，重复报名返回 `409/49614`。取消报名请求字段包括 `reason` 和 `idempotencyKey`，活动进入 `RUNNING`、`COMPLETED` 或 `RESULT_PUBLISHED` 后不得取消。当前用户列表和奖励列表使用统一分页，不返回内部原因、后台备注、下游失败详情或其他用户私有字段。

`GET /me/registrations` 的每一条在报名字段之外，附带活动侧的只读摘要：`activityTitle`、`activityStartAt`、`activityEndAt`、`activityLocationText`、`activityStatus`。用户看「我的报名」必须知道报的是哪一场、什么时候开始 —— 只有 `activityId` 的列表是没法用的。这些字段取自活动公开视图，不受后台可见性影响（用户在名单里，本来就有权知道自己报了什么）；活动进入 `DELETED` 后报名记录照常返回，摘要字段仍然带着（用户要能看到「我报的那一场被取消了」，而不是一片空白），状态由 `activityStatus` 体现；只有活动记录真的不在时才回 `null`。

后台接口包括 `GET /admin/events`、`GET /admin/events/{activityId}`、`POST /admin/events`、`PATCH /admin/events/{activityId}`、`POST /admin/events/{activityId}/submit`、`PATCH /admin/events/{activityId}/approve`、`PATCH /admin/events/{activityId}/reject`、`PATCH /admin/events/{activityId}/request-changes`、`PATCH /admin/events/{activityId}/publish`、`PATCH /admin/events/{activityId}/open-registration`、`PATCH /admin/events/{activityId}/close-registration`、`PATCH /admin/events/{activityId}/start`、`PATCH /admin/events/{activityId}/complete`、`PATCH /admin/events/{activityId}/offline`、`PATCH /admin/events/{activityId}/archive`、`PATCH /admin/events/{activityId}/delete`、`GET /admin/events/{activityId}/registrations`、`PATCH /admin/registrations/{registrationId}/confirm`、`PATCH /admin/registrations/{registrationId}/reject`、`PATCH /admin/registrations/{registrationId}/promote`、`PATCH /admin/registrations/{registrationId}/cancel`、`PATCH /admin/registrations/{registrationId}/check-in`、`PATCH /admin/registrations/{registrationId}/no-show`、`PUT /admin/events/{activityId}/result`、`PATCH /admin/events/{activityId}/result/publish`、`POST /admin/events/{activityId}/rewards`、`PATCH /admin/rewards/{rewardId}/issue`、`PATCH /admin/rewards/{rewardId}/revoke`、`POST /admin/events/{activityId}/contribution-candidates`、`GET /admin/audit-logs` 和 `GET /admin/ops/summary`。后台活动列表支持 `page`、`pageSize` 和 `sort`，`sort` 可为 `createdAt_desc`、`updatedAt_desc`、`startAt_asc` 和 `startAt_desc`。活动写入字段包括 `slug`、`title`、`summary`、`description`、`type`、`visibility`、`registrationPolicy`、`startAt`、`endAt`、`registrationOpenAt`、`registrationCloseAt`、`capacity`、`waitlistCapacity`、`locationText`、`coverImageUrl`、`tags`、`linkedContentId`、`reason` 和 `idempotencyKey`。奖励创建字段包括 `registrationId`、`type`、`title`、`description`、`quantity`、`scoreCandidateDelta`、`reason` 和 `idempotencyKey`，撤销奖励必须带 `confirmText=REVOKE_ACTIVITY_REWARD`。

写接口幂等使用请求体内 `idempotencyKey`，长度 `8-80`。幂等作用域按活动、报名、结果、奖励和贡献候选操作固定；同一操作者、同一作用域、同一幂等键、同一请求指纹返回原响应；同键不同指纹返回 `409/49617` 并回滚业务变更。活动状态流转规则为：`DRAFT`、`NEEDS_CHANGES` 或 `REJECTED` 可提交为 `PENDING_REVIEW`；待审或需修改可审核为 `APPROVED`、`REJECTED` 或 `NEEDS_CHANGES`；`APPROVED` 才能发布并进入 `REGISTRATION_OPEN`；发布或报名关闭后可重新开放报名；公开活动可进入 `RUNNING`，运行中可进入 `COMPLETED`，完成后可写入结果并发布为 `RESULT_PUBLISHED`；已公开状态可下架为 `OFFLINE`，草稿、拒绝、需修改、下架状态可归档，删除必须带 `confirmText=DELETE_ACTIVITY_EVENT`。报名状态从 `SUBMITTED` 可确认、拒绝或在容量不足时进入 `WAITLISTED`，候补只在有空位时晋升，确认报名在签到窗口内可签到，未签到可标记 `NO_SHOW`。

失败降级规则为：auth 结构不兼容返回 `502/49402`；profile 快照不可用返回 `502/49410`；成员活动的报名资格按 profile 的成员档案判定——账号查得到成员号（`core.MemberLookup`，由 profile 实现）即可报名，未建档回 `403/49620`，真实会话与可信网关会话都走这一条；报名快照里 `minecraftIdSnapshot` 不编造，取不到就写 `null`；notification 投递失败不回滚活动审核、奖励发放或结果发布，但必须写入 `notificationFailure`，失败码为 `49420`；content 快照不可用返回 `502/49440`；attendance 贡献候选生成当前只写 activity 自有候选快照，不直连 attendance 数据库。审计不得泄露 Authorization、Cookie、token、profile 内部字段、content 内部字段、活动内部备注、下游完整响应、服务器命令、节点凭据、内部路径或终端内容。

错误码保持现有语义：字段校验失败返回 `400/40001`，分页非法返回 `400/40002`，排序非法返回 `400/40003`，未登录返回 `401/41000`，会话无效或未知 token 返回 `401/41003`，角色不足返回 `403/42001`，活动不存在返回 `404/49600`，活动存在但不在公开状态（下架 / 归档 / 删除 / 未发布）返回 `404/49623`，报名不存在返回 `404/49601`，结果不存在返回 `404/49602`，奖励不存在返回 `404/49603`，活动状态冲突返回 `409/49610`，报名状态冲突或不可取消返回 `409/49611`，报名未开放返回 `409/49612`，容量已满返回 `409/49613`，重复报名返回 `409/49614`，候补状态冲突返回 `409/49615`，奖励状态冲突返回 `409/49616`，幂等冲突返回 `409/49617`，签到窗口关闭返回 `409/49618`，活动 slug 冲突返回 `409/49619`，成员资格不足返回 `403/49620`，贡献候选不允许生成返回 `409/49622`，模块内部错误返回 `500/54600`，审计写入失败返回 `500/54601`。

PostgreSQL 是 `activity` 正式持久化验收依据。成功写接口必须经 `SpringBootTest` 的 `RANDOM_PORT` 通过真实 HTTP 请求进入后端，不允许用 MockMvc，不允许使用 `X-Test-Flow-Id`。测试必须覆盖活动创建、更新、提交、审核、发布、报名、取消报名、候补晋升、签到、未到、结果写入、结果发布、奖励创建、奖励发放、奖励撤销、贡献候选生成、公开活动和结果读取、当前用户报名和奖励读取、字段校验、认证失败、权限不足、资源不存在、状态冲突、幂等重放与冲突、失败降级、审计列表和 ops summary。每个成功写接口必须用独立 SQL 查询验证 `activity_events`、`activity_registrations`、`activity_results`、`activity_rewards` 或 `activity_contribution_candidates` 对应业务表，以及 `app_audit_logs`、`app_request_logs` 和 `app_idempotency_records`。业务表、公共审计、幂等记录和请求日志必须同事务提交，审计、幂等或请求日志失败必须阻断写操作，幂等冲突必须回滚业务变更，并在测试日志输出 `SQL evidence`。

**持久化必须闭环到读（2026-11-29 补）。** 只写不读的模块不算落库：`ActivityPersistence` 除写方法外还必须提供读回方法，模块启动时必须用它们把库里的状态读回 `ActivityStore` 的内存集合。当前读回契约固定为七个方法：`loadActivities`、`loadRegistrations`、`loadResults`、`loadRewards`、`loadCandidates`、`loadAudits`、`loadIdempotencyRecords`；`NoopActivityPersistence` 一律返回空集合。与 `attendance`、`community` 不同的是，`activity` 有两类**不在业务表里、但同样被读接口直接读取**的状态，必须一并回读：①`GET /admin/audit-logs` 读的是 `ActivityStore.audits` 内存列表，对应 `app_audit_logs` 中 `target_type LIKE 'ACTIVITY%'` 的行，不回读则重启后后台审计列表为空；②写接口的幂等重放读的是 `ActivityStore.idempotencyRecords`，对应 `app_idempotency_records` 中 `scope LIKE 'activity.%'` 的行，不回读则重启后同一幂等键会被重新执行（`activity_events` 按 `activity_id` 走 `ON CONFLICT`，表现为「响应 201 成功但其实什么都没做」），这条比数据丢失更难发现。

回读三原则：①**覆盖式，不合并**——库里五张业务表只要有行就以库为准整体替换内存状态，避免已 `ARCHIVED` / `DELETED` 的活动在重启后复活；读回为空（内存模式或空库）时保留 `seed()` 的种子活动，所以 `act-seed-open` 在全新库首次启动时存在，一旦库里有任何活动记录即不再补种。②**主键序号必须推进**——回读后把 `activitySeq` / `registrationSeq` / `resultSeq` / `rewardSeq` / `candidateSeq` 抬到库中 `act-<n>` / `areg-<n>` / `res-<n>` / `arwd-<n>` / `acand-<n>` 的最大号之上，否则重启后新建的第一条就撞已有主键。③**审计 ID 必须切到全局单调序号**——`ActivityAuditRecord` 的 `auditId` 改为由独立 `AtomicInteger` 生成、回读时推进到库中最大 `aaud-<n>` 之上，不得再按列表长度计算，否则回读后新审计会与旧审计重号。

`createdAt` / `updatedAt` 现在由记录构造函数用 `Instant.now()` 赋值，回读时必须能从行里恢复真实时间（涉及 `ActivityRecord`、`ActivityRegistrationRecord`、`ActivityResultRecord`、`ActivityRewardRecord`、`ActivityContributionRecord` 五个记录类与 `ActivityAuditRecord`），不允许回读后把创建时间刷成启动时刻。幂等重放的响应状态码取自持久化记录时，重放结果必须与首次写入一致（状态码、`code`、`message`、`data`）。

验收必须包含真库集成测试：通过真实 HTTP 写入活动、报名、结果、奖励与贡献候选后，**用同一份持久化实现重建模块实例并 hydrate**，断言内存快照与写入内容一致，并断言重建后继续新建活动的 ID 不会撞已有主键、同一幂等键重放返回首次响应而不重新执行。断言一律看内存态，不得只读 HTTP 响应——HTTP 会被内存响应模型冒充成持久化。最后必须在真实容器中复现并收口：重启 `beiming-backend` 前后各读一次刚创建的活动，改前读不到、改后读得到。

## calendar 模块接口

`calendar` 由 `engagement-core` 承载，路径前缀为 `/api/v1/calendar`，负责日程事件、维护窗口、工程节点、投票截止、版本占位、关注提醒、activity 同步、审计和运维摘要。公开读取接口不要求认证；`/me/**` 要求登录或可信网关身份头；后台读取和手工维护要求 `HELPER`、`ADMIN` 或 `OWNER`；发布、下架、归档、删除和 activity 同步要求 `ADMIN` 或 `OWNER`。`calendar` 只能通过 activity 日程摘要快照、changelog 版本占位快照、notification 降级结果和认证上下文适配，不得直接读取 activity、changelog、community 或其他模块数据库。

日程类型包括 `MAINTENANCE`、`ACTIVITY`、`PROJECT_MILESTONE`、`VOTE_DEADLINE`、`VERSION_RELEASE` 和 `OTHER`。来源类型包括 `MANUAL`、`ACTIVITY`、`CHANGELOG`、`COMMUNITY_POLL` 和 `OPS_PLACEHOLDER`，后台手工创建只允许 `MANUAL` 和 `CHANGELOG`，`CHANGELOG` 来源必须使用 `VERSION_RELEASE` 类型，`ACTIVITY` 只能通过同步接口写入。日程状态包括 `DRAFT`、`PENDING_REVIEW`、`APPROVED`、`REJECTED`、`NEEDS_CHANGES`、`PUBLISHED`、`OFFLINE`、`ARCHIVED` 和 `DELETED`。可见性包括 `PUBLIC`、`MEMBER_ONLY` 和 `STAFF_ONLY`。关注状态包括 `ACTIVE` 和 `CANCELED`。同步状态包括 `SKIPPED`、`SYNCED` 和 `STALE`。

公开接口包括 `GET /events`、`GET /events/{eventId}`、`GET /month` 和 `GET /upcoming`。`GET /events` 支持 `page`、`pageSize`、`keyword`、`type`、`sourceType`、`from`、`to` 和 `sort`，`sort` 可为 `startAt_asc`、`startAt_desc`、`priority_desc`、`publishedAt_desc` 和 `updatedAt_desc`。`GET /month` 必须传 `month=YYYY-MM`，支持 `type` 和 `sourceType`，按 `Asia/Shanghai` 月视图返回跨月重叠日程。`GET /upcoming` 支持 `limit`、`days`、`from`、`type` 和 `sourceType`，`limit` 范围为 `1-50`，`days` 范围为 `1-180`。公开详情只展示 `status=PUBLISHED` 且 `visibility=PUBLIC` 的日程，字段包括 `eventId`、source 摘要、`title`、`summary`、`description`、`type`、`status`、`visibility`、`startAt`、`endAt`、`timezone`、`allDay`、`location`、`relatedUrl`、`labels`、`priority`、`watchCount`、脱敏提醒策略、发布时间、下架时间、归档时间、创建更新时间和同步时间。

当前用户接口包括 `GET /me/watchlist`、`POST /me/events/{eventId}/watch` 和 `POST /me/events/{eventId}/unwatch`。关注列表支持 `page`、`pageSize`、`status`、`type`、`from`、`to` 和 `sort`，`sort` 可为 `updatedAt_desc`、`createdAt_desc` 和 `startAt_asc`。关注请求字段包括 `reminderEnabled`、`reminderOffsets` 和 `idempotencyKey`，`reminderOffsets` 必须是数字分钟数组；重复关注返回同一 `ACTIVE` 关注记录。取消关注请求字段包括 `reason` 和 `idempotencyKey`，无现存关注时可创建一个 `CANCELED` 快照用于保持幂等视图。当前用户响应返回 `watch` 和公开日程摘要，不返回创建人、审核人、删除时间、提醒失败内部详情或其他用户关注记录。

后台接口包括 `GET /admin/events`、`GET /admin/events/{eventId}`、`POST /admin/events`、`PATCH /admin/events/{eventId}`、`POST /admin/events/{eventId}/submit`、`PATCH /admin/events/{eventId}/approve`、`PATCH /admin/events/{eventId}/reject`、`PATCH /admin/events/{eventId}/publish`、`PATCH /admin/events/{eventId}/offline`、`PATCH /admin/events/{eventId}/archive`、`PATCH /admin/events/{eventId}/delete`、`POST /admin/sync/activity`、`GET /admin/audit-logs` 和 `GET /admin/ops/summary`。后台列表支持 `page`、`pageSize`、`keyword`、`type`、`status`、`visibility`、`sourceType`、`createdBy`、`from`、`to` 和 `sort`，`sort` 可为 `updatedAt_desc`、`startAt_asc`、`startAt_desc` 和 `publishedAt_desc`。事件写入字段包括 `title`、`summary`、`description`、`type`、`visibility`、`startAt`、`endAt`、`timezone`、`allDay`、`location`、`relatedUrl`、`labels`、`priority`、`sourceType`、`sourceId`、`reason` 和 `idempotencyKey`，时间范围必须满足 `endAt` 晚于 `startAt`。activity 同步请求字段包括 `from`、`to`、`mode`、`reason` 和 `idempotencyKey`，`mode=DRY_RUN` 返回 `SKIPPED` 且不写事件，`mode=UPSERT_SNAPSHOT` 按 activity 摘要创建或更新 `sourceType=ACTIVITY` 事件并返回 `SYNCED`。

写接口幂等使用请求体内 `idempotencyKey`，长度 `8-80`。幂等作用域按 calendar event、watch 和 activity sync 操作固定；同一操作者、同一作用域、同一幂等键、同一请求指纹返回原响应；同键不同指纹返回 `409/49914` 并回滚业务变更。日程状态流转规则为：`DRAFT`、`NEEDS_CHANGES` 或 `REJECTED` 可提交为 `PENDING_REVIEW`；待审或需修改可审核为 `APPROVED` 或 `REJECTED`；`APPROVED` 或 `OFFLINE` 可发布为 `PUBLISHED`；`PUBLISHED` 可下架为 `OFFLINE`；`DRAFT`、`REJECTED`、`NEEDS_CHANGES` 或 `OFFLINE` 可归档；删除不能处理仍为 `PUBLISHED` 的日程，且必须带 `confirmText=DELETE_CALENDAR_EVENT`。`HELPER` 只能修改自己创建的草稿类日程。

失败降级规则为：auth 不可用或结构不兼容分别返回 `502/49800` 和 `502/49802`；activity 同步依赖不可用返回 `502/49810`，同步失败不得写入部分 activity 事件；notification 投递失败不回滚发布或下架，但必须在后台响应的 `reminderPolicy.failure` 中记录失败摘要，失败码为 `49820`；changelog 当前只允许版本占位来源，不直读 changelog 数据库。审计不得泄露 Authorization、Cookie、token、内部备注、activity 内部字段、changelog 内部字段、下游完整响应、服务器命令、节点凭据、内部路径或终端内容。

错误码保持现有语义：字段校验失败返回 `400/40001`，分页或 upcoming 参数非法返回 `400/40002`，排序非法返回 `400/40003`，未登录返回 `401/41000`，token 格式错误或未知 token 返回 `401/41003`，角色不足返回 `403/42001`，日程不存在返回 `404/49900`，日程状态冲突返回 `409/49910`，时间范围冲突返回 `409/49911`，来源日程已存在返回 `409/49912`，幂等冲突返回 `409/49914`，模块内部错误返回 `500/54800`，审计写入失败返回 `500/54801`，关注写入失败返回 `500/54803`。

PostgreSQL 是 `calendar` 正式持久化验收依据。成功写接口必须经 `SpringBootTest` 的 `RANDOM_PORT` 通过真实 HTTP 请求进入后端，不允许用 MockMvc，不允许使用 `X-Test-Flow-Id`。测试必须覆盖日程创建、更新、提交、审核、发布、下架、归档、删除、关注、取消关注、月视图、upcoming、activity 同步 dry-run 与 upsert、时间范围和跨月查询、字段校验、认证失败、权限不足、资源不存在、状态冲突、幂等重放与冲突、失败降级、审计列表和 ops summary。每个成功写接口必须用独立 SQL 查询验证 `calendar_events`、`calendar_watches`、`calendar_activity_sync_runs` 或等价同步表，以及 `app_audit_logs`、`app_request_logs` 和 `app_idempotency_records`。业务表、公共审计、幂等记录和请求日志必须同事务提交，审计、幂等或请求日志失败必须阻断写操作，幂等冲突必须回滚业务变更，并在测试日志输出 `SQL evidence`。

**持久化必须闭环到读（2026-11-30 补）。** 只写不读的模块不算落库：`CalendarPersistence` 除 `replay` / `persistWrite` / `counts` 外还必须提供读回方法，模块启动时必须用它们把库里的状态读回 `CalendarStore` 的内存集合。当前读回契约固定为五个方法：`loadEvents`、`loadWatches`、`loadSyncRuns`、`loadAudits`、`loadIdempotencyRecords`；`NoopCalendarPersistence` 一律返回空集合。

与 `activity` 一致，`calendar` 同样有两类**不在日程业务表里、但被读接口直接读取**的状态必须一并回读：①`GET /admin/audit-logs` 与 ops summary 读的是 `CalendarStore.audits` 内存列表，对应 `app_audit_logs` 中 `target_type LIKE 'CALENDAR%'` 的行；②写接口的幂等重放读的是 `CalendarStore.idempotency`，对应 `app_idempotency_records` 中 `scope LIKE 'calendar.%'` 的行。不回读的表现是重启后后台审计列表为空、同一幂等键被重新执行。

`calendar_activity_sync_runs` 是**审计性流水**而非可枚举业务集合：内存侧只暴露 `lastActivitySyncAt` 一个时间点（ops summary 用它），因此 `loadSyncRuns` 只用于把最近的同步时间还原回来，不在内存里建立同步记录集合。同步产生的 `sourceType=ACTIVITY` 日程本身走 `calendar_events` 回读，两者不重复。

回读必须满足以下口径，缺任一条都视为未闭环：

1. **覆盖而非合并。** `calendar_events` / `calendar_watches` 有行时整体替换内存集合，不合并——库里那份包含 `ARCHIVED` / `DELETED` 这类决定，合并会让已下架、已删除的日程在重启后复活。读回为空（内存模式或空库首次启动）时不做替换，保留 `seed()` 的 `cal-seed-public` 种子日程。
2. **推进主键序号。** `eventSeq` / `watchSeq` 必须抬到库中 `cal-<n>` / `cwatch-<n>` 的最大 `n` 之上，否则重启后新建的第一条日程就撞已有主键。审计另需独立的 `auditSeq`（见第 3 条）。
3. **审计 ID 切到全局单调序号，归属靠反查。** `CalendarAuditRecord.auditId` 不得再按 `audits.size() + 1` 计算——回读后列表长度与库里行数不一致就会重号。改为独立 `AtomicInteger auditSeq` 生成 `caud-<n>`，并在落库时把 `auditId` 与 `eventId` 一并写进 `app_audit_logs.params_summary`（`app_audit_logs` 没有日程归属列，`target_id` 在 WATCHED / UNWATCHED 这类动作上存的是 `watchId`，不回填就还原不出归属）。回读时取值顺序为 `params_summary.eventId → target_id`，再对仍为空的审计按 `target_id` 在已回读的 `calendar_events` / `calendar_watches` 里反查归属。
4. **时间列一律还原成 ISO-8601。** `calendar_events` / `calendar_watches` 的时间列是 `timestamp with time zone`，JDBC 取回是 `java.sql.Timestamp`，`toString()` 得到 `2026-06-01 20:00:00.0`。内存里只能有一种时间表示，否则 `PATCH` 走到的 `Instant.parse` 会直接抛 `DateTimeParseException`，表现为「读回成功，改一下就 500/54800」。所有事件时间字段（`startAt` / `endAt` / `submittedAt` / `reviewedAt` / `publishedAt` / `offlineAt` / `archivedAt` / `deletedAt` / `lastSyncedAt` / `createdAt` / `updatedAt`）、关注时间字段（`createdAt` / `updatedAt` / `canceledAt`）、审计 `createdAt` 全部走统一的 `isoTime` 转换，`OffsetDateTime` / `Timestamp` / `ZonedDateTime` 统一取 `toInstant().toString()`。
5. **内存幂等键只能由库里存着的列拼出来。** `app_idempotency_records` 的唯一约束是 `(actor_user_id, scope, idempotency_key)`，内存键必须由这三列构造（`actor:scope:key`），不得包含 `METHOD`、`URI` 或任何按下标计算的序号——含了就在回读后永远失配，内存命中判定等于白做。写路径与 hydrate 必须共用同一个键构造函数。
6. **回读断言必须看内存态本身，不能走 HTTP。** 新起实例的 HTTP 读会被内存响应模型冒充成持久化，这正是假持久化能一直绿的原因。验收方式是「真实 HTTP 写入 → 用同一份持久化实现重建 `CalendarStore` → 断言内存快照」，参照 `ActivityReloadIntegrationTest`。

验收必须包含真库集成测试，覆盖三类用例：①发布日程、关注日程、activity 同步后重建 `CalendarStore` 并 hydrate，断言日程状态、`watchCount`、关注状态、审计归属与幂等记录都读得回来，且时间字段能被 `Instant.parse` 吃掉；②覆盖式回读——库里没有的内存残留必须被清掉，空库时保留种子日程，序号推进到库中最大号之上；③跨重启幂等——同一幂等键重放返回首次响应而不重新执行业务。

## changelog 模块接口

`changelog` 由 `engagement-core` 承载，路径前缀为 `/api/v1/changelog`，负责版本更新、插件变更、规则调整、资源包更新、地图更新、维护记录、收藏、日历同步、审计和运维摘要。公开读取接口不要求认证；`/me/**` 要求登录或可信网关身份头；后台读取要求 `HELPER`、`ADMIN` 或 `OWNER`；发布、下架、归档、删除和日历同步要求 `ADMIN` 或 `OWNER`，草稿创建和修改允许 `HELPER`、`ADMIN` 或 `OWNER`，其中 `HELPER` 只能修改自己创建且未公开的版本。`changelog` 只能通过 resource、server-status、content 快照、calendar 同步接口语义、notification 降级结果和认证上下文适配，不得直接读取这些模块数据库。

版本类型包括 `SERVER_VERSION`、`PLUGIN_UPDATE`、`RULE_CHANGE`、`RESOURCE_PACK`、`MAP_UPDATE`、`MAINTENANCE`、`SECURITY` 和 `OTHER`。版本状态包括 `DRAFT`、`PENDING_REVIEW`、`APPROVED`、`REJECTED`、`NEEDS_CHANGES`、`PUBLISHED`、`OFFLINE`、`ARCHIVED` 和 `DELETED`。可见性包括 `PUBLIC`、`MEMBER_ONLY` 和 `STAFF_ONLY`。影响级别包括 `LOW`、`MEDIUM`、`HIGH` 和 `CRITICAL`。变更分组类型包括 `ADDED`、`CHANGED`、`DEPRECATED`、`REMOVED`、`FIXED`、`SECURITY`、`PERFORMANCE` 和 `KNOWN_ISSUE`。变更严重度包括 `INFO`、`MINOR`、`MAJOR`、`BREAKING` 和 `SECURITY`。收藏状态包括 `ACTIVE` 和 `CANCELED`。日历同步状态包括 `SKIPPED` 和 `SYNCED`。

公开接口包括 `GET /releases`、`GET /releases/{releaseIdOrSlug}`、`GET /versions/latest`、`GET /tags` 和 `GET /changes`。`GET /releases` 支持 `page`、`pageSize`、`keyword`、`type`、`visibility`、`impactLevel`、`minecraftVersion`、`tag`、`from`、`to` 和 `sort`，`sort` 可为 `releasedAt_desc`、`releasedAt_asc`、`effectiveAt_desc`、`updatedAt_desc` 和 `impactLevel_desc`。`GET /changes` 支持 `page`、`pageSize`、`keyword`、`groupType`、`severity`、`component`、`releaseType`、`from`、`to` 和 `sort`，`sort` 可为 `releasedAt_desc`、`releasedAt_asc` 和 `severity_desc`。公开详情只展示 `status=PUBLISHED` 且 `visibility=PUBLIC` 的版本，不返回内部备注、审核意见、提交时间、审核时间、下架时间和归档时间；安全版本的非公开变更项必须脱敏展示。公开响应字段包括版本 ID、slug、版本名、标题、摘要、正文、类型、状态、可见性、影响级别、发布时间、生效时间、Minecraft 版本、插件版本、资源包版本、地图版本、分组和变更项、兼容说明、公开已知问题、公开安全摘要、关联资源快照、关联服务器快照、关联内容快照、日历引用、通知摘要、收藏计数和时间字段。

用户收藏接口包括 `GET /me/bookmarks`、`POST /me/releases/{releaseId}/bookmark` 和 `POST /me/releases/{releaseId}/unbookmark`。收藏列表支持 `page`、`pageSize`、`status`、`type`、`from`、`to` 和 `sort`，`sort` 可为 `updatedAt_desc`、`createdAt_desc` 和 `releasedAt_desc`。收藏只能作用于公开可见版本，返回 `bookmark` 和当前用户视角的 `release` 摘要。重复收藏保持 `ACTIVE`，取消收藏返回 `CANCELED`，并同步版本 `bookmarkCount`。收藏写入失败返回 `500/54903`，不得留下不一致的收藏计数。

后台版本接口包括 `GET /admin/releases`、`GET /admin/releases/{releaseId}`、`POST /admin/releases`、`PATCH /admin/releases/{releaseId}`、`POST /admin/releases/{releaseId}/submit`、`PATCH /admin/releases/{releaseId}/approve`、`PATCH /admin/releases/{releaseId}/reject`、`PATCH /admin/releases/{releaseId}/request-changes`、`PATCH /admin/releases/{releaseId}/publish`、`PATCH /admin/releases/{releaseId}/offline`、`PATCH /admin/releases/{releaseId}/archive` 和 `PATCH /admin/releases/{releaseId}/delete`。后台列表支持 `page`、`pageSize`、`keyword`、`type`、`status`、`visibility`、`impactLevel`、`createdBy`、`minecraftVersion`、`from`、`to` 和 `sort`，`sort` 可为 `updatedAt_desc`、`releasedAt_desc`、`releasedAt_asc` 和 `impactLevel_desc`。版本请求字段包括 `slug`、`versionName`、`title`、`summary`、`body`、`type`、`visibility`、`impactLevel`、`releasedAt`、`effectiveAt`、`minecraftVersion`、`pluginVersions`、`resourcePackVersions`、`mapVersion`、`groups`、`compatibilityNotes`、`knownIssues`、`rollbackNotes`、`securityPublicSummary`、`internalNote`、`relatedResourceIds`、`relatedServerInstanceIds`、`relatedContentId`、`reason` 和 `idempotencyKey`。`groups` 至少一组，每组包含 `type`、`title`、`description`、`items` 和 `sortOrder`，每个 item 包含 `title`、`description`、`severity`、`component`、`publicSafe` 和 `sortOrder`。安全版本必须提供 `securityPublicSummary`。删除必须带 `confirmText=DELETE_CHANGELOG_RELEASE`。

日历同步接口为 `POST /admin/releases/{releaseId}/calendar-sync`，请求字段包括 `mode`、`reason` 和 `idempotencyKey`。`mode=DRY_RUN` 返回 `syncStatus=SKIPPED` 且不写日历引用；`mode=UPSERT_SNAPSHOT` 时返回 `syncStatus=SYNCED`，并写入 `calendarEvent.eventId`、`calendarEvent.syncStatus` 和 `lastSyncedAt`。后台审计和运维接口包括 `GET /admin/audit-logs` 和 `GET /admin/ops/summary`。审计筛选支持 `actorUserId`、`action`、`targetType`、`targetId`、`releaseId`、`result`、`from`、`to` 和 `sort`，`targetType` 包括 `CHANGELOG_RELEASE` 和 `CHANGELOG_SERVICE`，`sort` 可为 `createdAt_desc` 和 `createdAt_asc`。审计字段至少包括 `id`、`requestId`、`action`、`targetType`、`releaseId`、`targetId`、`actorUserId`、`actorRole`、`result`、`riskLevel`、`reason`、`paramsSummary`、`beforeState`、`afterState`、`failureReason` 和 `createdAt`。

写接口幂等使用请求体内 `idempotencyKey`，长度 `8-80`。幂等作用域按 release、bookmark 和 calendar-sync 操作固定；同一操作者、同一作用域、同一幂等键、同一请求指纹返回原响应；同键不同指纹返回 `409/49312` 并回滚业务变更。版本状态流转规则为：`DRAFT`、`NEEDS_CHANGES` 或 `REJECTED` 可提交为 `PENDING_REVIEW`；待审或需修改可审核为 `APPROVED`、`REJECTED` 或 `NEEDS_CHANGES`；`APPROVED` 或 `OFFLINE` 可发布为 `PUBLISHED`；`PUBLISHED` 可下架为 `OFFLINE`；`DRAFT`、`REJECTED`、`NEEDS_CHANGES` 或 `OFFLINE` 可归档；删除不能处理仍为 `PUBLISHED` 的版本，且必须带删除确认文本。

失败降级规则为：auth 不可用或结构不兼容分别返回 `502/49100` 和 `502/49102`；resource 快照不可用、超时和结构不兼容分别返回 `502/49110`、`504/49111` 和 `502/49112`；server-status 快照不可用、超时和结构不兼容分别返回 `502/49120`、`504/49121` 和 `502/49122`；content 快照不可用、超时和结构不兼容分别返回 `502/49130`、`504/49131` 和 `502/49132`；calendar 同步依赖不可用、超时和结构不兼容分别返回 `502/49140`、`504/49141` 和 `502/49142`；notification 投递失败不阻断发布或下架，但必须在 `notificationSummary.failure` 中返回降级摘要，失败码为 `49150`、`49151` 或 `49152`。审计不得泄露 Authorization、Cookie、token、内部备注、回滚私密细节、安全漏洞私密细节、下游完整响应、服务器命令、节点凭据、内部路径或终端内容。

错误码保持现有语义：字段校验失败返回 `400/40001`，分页非法返回 `400/40002`，排序非法返回 `400/40003`，未登录返回 `401/41000`，token 格式错误或未知 token 返回 `401/41003`，角色不足返回 `403/42001`，版本不存在返回 `404/49300`，版本状态冲突返回 `409/49310`，slug 或版本号冲突返回 `409/49311`，幂等冲突返回 `409/49312`，安全公开摘要缺失返回 `409/49314`，分组或变更项缺失返回 `409/49315`，时间范围冲突返回 `409/49316`，模块内部错误返回 `500/54900`，审计写入失败返回 `500/54901`，收藏写入失败返回 `500/54903`。

PostgreSQL 是 `changelog` 正式持久化验收依据。成功写接口必须经 `SpringBootTest` 的 `RANDOM_PORT` 通过真实 HTTP 请求进入后端，不允许用 MockMvc，不允许使用 `X-Test-Flow-Id`。测试必须覆盖版本创建、更新、提交、审核、发布、下架、归档、删除、公开版本列表和详情、latest、tags、changes、收藏、取消收藏、日历同步 dry-run 和 upsert、通知失败降级、字段校验、认证失败、权限不足、资源不存在、状态冲突、幂等重放与冲突、失败降级、审计列表和 ops summary。每个成功写接口必须用独立 SQL 查询验证 `changelog_releases`、`changelog_release_groups` 或 jsonb groups、`changelog_bookmarks`、`changelog_calendar_syncs` 或等价同步表，以及 `app_audit_logs`、`app_request_logs` 和 `app_idempotency_records`。业务表、公共审计、幂等记录和请求日志必须同事务提交，审计、幂等或请求日志失败必须阻断写操作，幂等冲突必须回滚业务变更，并在测试日志输出 `SQL evidence`。

## ops-control 模块接口

`ops-control` 由 `ops-core` 承载，路径前缀为 `/api/v1/ops-control`，负责节点、资产、容器、虚拟机、Minecraft 实例、授权文件、日志查询、受控任务、审批和审计。所有接口都要求登录，读接口要求 `NODE_READ`，节点注册、启停和心跳要求 `NODE_WRITE`，容器和 Minecraft 操作要求 `CONTAINER_OPERATE`，虚拟机操作要求 `VM_OPERATE`，文件操作要求 `FILE_MANAGE`，终端命令和 Minecraft 命令要求 `TERMINAL_ACCESS`，高风险审批要求 `HIGH_RISK_APPROVE`。写接口使用 `idempotencyKey`，同一操作者、作用域和请求指纹返回原结果，同键不同指纹返回 `409/49412`。

资产和节点读取接口包括 `GET /overview`、`GET /assets`、`GET /assets/{assetId}`、`GET /nodes`、`GET /nodes/{nodeId}`、`GET /nodes/{nodeId}/capabilities`、`GET /nodes/{nodeId}/metrics/latest`、`GET /nodes/{nodeId}/containers`、`GET /nodes/{nodeId}/containers/{containerId}`、`GET /nodes/{nodeId}/vms`、`GET /nodes/{nodeId}/vms/{vmId}`、`GET /nodes/{nodeId}/minecraft-instances` 和 `GET /nodes/{nodeId}/minecraft-instances/{instanceId}`。列表接口使用统一分页和排序。节点详情包含最新指标和降级状态，运行时清单只展示脱敏快照，不泄露真实系统路径、token、命令行密钥或节点凭据。

节点写接口包括 `POST /nodes`、`PATCH /nodes/{nodeId}/disable`、`PATCH /nodes/{nodeId}/enable` 和 `POST /nodes/{nodeId}/heartbeat`。注册节点返回 `node` 和脱敏注册 token；禁用必须带 `confirmText=DISABLE_OPS_NODE`；心跳可更新节点状态、版本、能力点、指标、容器、虚拟机、Minecraft 实例和授权文件快照。审计失败时必须回滚节点创建或状态变更。节点不存在返回 `404/49401`，节点冲突返回 `409/49411`，确认文本不匹配返回 `409/49413`。

文件和日志接口包括 `GET /nodes/{nodeId}/files`、`POST /nodes/{nodeId}/files/read` 和 `POST /nodes/{nodeId}/logs/query`。文件路径必须以授权根内的 `/` 开头，禁止路径穿越、反斜杠和控制字符，非法路径返回 `409/49414`。文件读取和日志查询只返回脱敏摘要，并写入审计，不返回真实文件内容、真实日志密钥、真实系统路径或真实节点执行输出。

任务接口包括 `POST /tasks`、`GET /tasks`、`GET /tasks/{taskId}`、`PATCH /tasks/{taskId}/cancel` 和 `POST /tasks/{taskId}/node-result`。任务字段包括 `taskType`、`nodeId`、`targetType`、`targetId`、`params`、`reason`、`confirmText` 和 `idempotencyKey`。任务状态包括 `QUEUED`、`DISPATCHED`、`RUNNING`、`SUCCEEDED`、`FAILED`、`TIMEOUT`、`CANCELED` 和 `PENDING_APPROVAL`。高风险任务必须确认，更高风险任务生成审批。节点离线返回 `409/49415`，任务状态冲突返回 `409/49410`，目标不存在返回 `404/49400`。节点结果只能由具备 `NODE_WRITE` 的节点写入方回写，并必须保留 `nodeRequestId`、结果摘要、失败原因和审计记录。

审批、审计和运维摘要接口包括 `GET /approvals`、`GET /approvals/{approvalId}`、`PATCH /approvals/{approvalId}/approve`、`PATCH /approvals/{approvalId}/reject`、`GET /audit-logs` 和 `GET /ops/summary`。审批字段包括 `approvalId`、`taskId`、`status`、`riskLevel`、`requestedBy`、`approvedBy`、`reviewComment`、`createdAt`、`reviewedAt` 和 `expiresAt`。关键审计字段包括 `requestId`、`actorUserId`、`actorRole`、`actorPermissions`、`targetType`、`targetId`、`action`、`riskLevel`、`reason`、`paramsSummary`、`beforeState`、`afterState`、`result`、`failureReason` 和 `createdAt`。涉及数据库新增或更新的自动化测试必须通过真实 HTTP 请求进入后端，完成后使用独立 SQL 查询验证节点、运行时快照、任务、审批、审计和请求日志证据，并在测试日志输出 `SQL evidence`。

`ops-control` 的正式持久化表为 `ops_nodes`、`ops_runtime_snapshots`、`ops_tasks` 和 `ops_approvals`，公共表沿用 `app_audit_logs`、`app_request_logs` 和 `app_idempotency_records`。节点注册、节点启用、节点禁用和节点心跳写入 `ops_nodes`；心跳同时把 `containers`、`vms`、`minecraftInstances` 和 `files` 快照写入 `ops_runtime_snapshots`；任务创建、任务取消和节点结果回写写入 `ops_tasks`；审批创建、审批通过和审批拒绝写入 `ops_approvals`，并同步更新任务状态。每次成功写入必须同时写 `app_audit_logs` 和 `app_request_logs`；带 `idempotencyKey` 的写入还必须写 `app_idempotency_records`。业务表写入、审计写入、幂等记录和请求日志必须同事务提交；审计写入失败必须回滚业务变更并返回 `500/55001`。`ops_nodes` 的 `status` 允许 `PENDING_REGISTRATION`、`ONLINE`、`OFFLINE`、`DISABLED` 和 `REVOKED`；`ops_tasks` 的 `status` 允许 `QUEUED`、`DISPATCHED`、`RUNNING`、`SUCCEEDED`、`FAILED`、`TIMEOUT`、`CANCELED` 和 `PENDING_APPROVAL`；`ops_approvals` 的 `status` 允许 `PENDING`、`APPROVED`、`REJECTED` 和 `EXPIRED`。`app_audit_logs.risk_level` 只接受 `LOW`、`MEDIUM` 和 `HIGH`，模块内 `CRITICAL` 级任务在审计落库时按 `HIGH` 记录，原级别保留在 `params_summary` 中。

`ops-control` 正式验收必须使用 `SpringBootTest` 的 `RANDOM_PORT` 通过真实 HTTP 请求进入后端，并连接真实 PostgreSQL 容器，不允许使用 H2 内存库、不允许在测试内自行建表、不允许使用 `X-Test-Flow-Id` 代替真实业务表。验收必须覆盖节点注册、节点心跳、任务创建、节点结果回写、高风险任务进入待审批、审批通过后任务转 `FAILED` 的外部执行器缺失降级、字段校验、认证失败、权限不足、资源不存在、状态冲突、幂等重放与幂等冲突回滚、审计写入失败回滚和请求日志写入，并对每条成功写入用独立 SQL 查询校验对应业务表记录数、状态字段和 `created_by` 归属。

## cloudreve-sync 模块接口

`cloudreve-sync` 由 `ops-core` 承载，路径前缀为 `/api/v1/cloudreve-sync`，负责 Cloudreve provider 配置摘要、文件快照、分享快照、分享解析、同步任务、审计和运维摘要。所有非健康检查接口都要求登录，读取接口要求 `NODE_READ` 或 `FILE_MANAGE`，provider 写入要求 `NODE_WRITE` 且操作者为 `ADMIN` 或 `OWNER`，分享解析要求 `FILE_MANAGE` 且操作者为 `ADMIN` 或 `OWNER`，同步任务创建和取消要求 `FILE_MANAGE` 或 `NODE_WRITE`。所有写接口必须带 `idempotencyKey`，同一操作者、同一作用域、同一请求指纹返回原结果；同键不同指纹返回 `409/49712`。

健康和摘要接口包括 `GET /health` 和 `GET /ops/summary`。摘要返回 provider、文件、分享、任务、审计、幂等、配额、成本估算、降级状态和生产缺口。依赖认证不可用、超时或结构不兼容时分别返回 `502/46710`、`504/46711` 和 `502/46712`；本地测试控制关闭时，所有测试控制头必须被忽略。

provider 接口包括 `GET /providers`、`GET /providers/{providerId}`、`POST /providers`、`PATCH /providers/{providerId}`、`PATCH /providers/{providerId}/disable` 和 `PATCH /providers/{providerId}/enable`。provider 字段包括 `providerId`、`displayName`、`baseUrlSummary`、`authMode`、`status`、`capabilities`、`quotaTotalBytes`、`quotaUsedBytes`、`quotaUsagePercent`、`quotaWarningThresholdPercent`、`quotaStatus`、`estimatedMonthlyCostCents`、`pricingPlanSummary`、`opsAssetRef`、`lastHealthStatus`、`lastCheckedAt`、`lastSyncJobId`、`createdBy`、`updatedBy`、`createdAt` 和 `updatedAt`。凭据只允许写入，不允许在响应、审计和日志中返回明文。provider 不存在返回 `404/49700`，重复 provider 或禁用 provider 执行同步返回 `409/49710`，Cloudreve 未授权返回 `502/46703`，ops-control 资产依赖不可用返回 `502/46730`。

文件和分享接口包括 `GET /files`、`GET /shares` 和 `POST /shares/resolve`。文件路径必须以 `/` 开头，禁止路径穿越、反斜杠和控制字符，非法路径返回 `400/49714`。分享解析可以通过 `fileId`、`path` 或 `shareUrl` 定位文件，成功后返回 provider、file、share、资源引用、可下载状态和降级摘要。Cloudreve 不可用且允许使用可用旧快照时返回 `stale=true` 和降级原因；没有可用旧快照时返回 `409/49713`。Cloudreve 超时、结构不兼容和未授权分别返回 `504/46701`、`502/46702` 和 `502/46703`。资源依赖不可用、超时和结构不兼容分别返回 `502/46720`、`504/46721` 和 `502/46722`。

同步任务接口包括 `POST /sync-jobs`、`GET /sync-jobs`、`GET /sync-jobs/{jobId}` 和 `PATCH /sync-jobs/{jobId}/cancel`。任务字段包括 `jobId`、`jobType`、`status`、`trigger`、`providerId`、`target`、`idempotencyKey`、`steps`、`resultSummary`、`failureReason`、`createdBy`、`createdAt`、`startedAt`、`finishedAt` 和 `updatedAt`。任务类型包括 `PROVIDER_HEALTH_CHECK`、`DIRECTORY_SYNC`、`SHARE_REFRESH` 和 `RESOURCE_LINK_VERIFY`。状态包括 `PENDING`、`RUNNING`、`SUCCEEDED`、`FAILED` 和 `CANCELLED`。只有 `PENDING` 和 `RUNNING` 可以取消，终态取消返回 `409/49711`。写入同步状态失败返回 `500/55302`。

审计接口为 `GET /audit-logs`。审计筛选支持 `actorUserId`、`providerId`、`fileId`、`shareSnapshotId`、`jobId`、`action`、`result`、`from`、`to` 和 `sort`。审计字段至少包括 `requestId`、`actorUserId`、`actorRole`、`actorPermissions`、`targetType`、`targetId`、`action`、`riskLevel`、`reason`、`paramsSummary`、`beforeState`、`afterState`、`result`、`failureReason`、`providerId`、`fileId`、`shareSnapshotId`、`jobId`、`dependencyStatus` 和 `createdAt`。审计写入失败必须阻断对应写操作并返回 `500/55301`。涉及数据库新增或更新的自动化测试必须通过真实 HTTP 请求进入后端，完成后使用独立 SQL 查询验证 provider、share、sync job、文件快照、审计和请求日志证据，并在测试日志输出 `SQL evidence`。

## backup-recovery 模块接口

`backup-recovery` 由 `ops-core` 承载，路径前缀为 `/api/v1/backup-recovery`，负责备份域、备份策略、备份任务、备份点、校验、恢复演练、恢复申请、审批摘要和审计。所有非健康检查接口都要求登录，读取接口要求 `NODE_READ` 或 `HIGH_RISK_APPROVE`，策略和任务写入要求 `NODE_WRITE` 且操作者为 `ADMIN` 或 `OWNER`，备份点校验、恢复演练、恢复申请和审批要求 `HIGH_RISK_APPROVE` 且操作者为 `ADMIN` 或 `OWNER`。所有写接口必须带 `idempotencyKey`，同一操作者、同一作用域、同一请求指纹返回原结果；同键不同指纹返回 `409/49812`。

健康、摘要和备份域接口包括 `GET /health`、`GET /ops/summary` 和 `GET /domains`。摘要返回域、策略、任务、备份点、已校验备份点、恢复演练、恢复申请、审计、幂等、最近成功和失败时间、降级状态和生产缺口。认证依赖不可用、超时或结构不兼容时分别返回 `502/46810`、`504/46811` 和 `502/46812`。本地测试控制关闭时，所有测试控制头必须被忽略。

策略接口包括 `GET /policies`、`GET /policies/{policyId}`、`POST /policies`、`PATCH /policies/{policyId}`、`PATCH /policies/{policyId}/enable` 和 `PATCH /policies/{policyId}/disable`。策略字段包括 `policyId`、`displayName`、`domains`、`scheduleSummary`、`retentionDays`、`minimumCopies`、`storageRef`、`encryptionMode`、`status`、`lastRunStatus`、`createdBy`、`updatedBy`、`createdAt` 和 `updatedAt`。状态包括 `DRAFT`、`ENABLED`、`DISABLED` 和 `ARCHIVED`。策略不存在返回 `404/49801`，状态冲突返回 `409/49810`，名称冲突返回 `409/49811`。

备份任务和备份点接口包括 `POST /jobs`、`GET /jobs`、`GET /jobs/{jobId}`、`PATCH /jobs/{jobId}/cancel`、`GET /backup-points`、`GET /backup-points/{backupPointId}` 和 `POST /backup-points/{backupPointId}/verify`。任务字段包括 `jobId`、`policyId`、`trigger`、`status`、`domains`、`startedAt`、`finishedAt`、`resultSummary`、`failureReason`、`idempotencyKey`、`createdBy`、`createdAt` 和 `updatedAt`。成功任务必须生成 `backupPointId`，同步策略 `lastRunStatus`，并更新域最近备份点。任务状态包括 `PENDING`、`RUNNING`、`PENDING_APPROVAL`、`SUCCEEDED`、`FAILED`、`TIMEOUT` 和 `CANCELLED`。只有待执行或运行中任务可以取消，终态取消返回 `409/49810`。备份点字段包括 `backupPointId`、`policyId`、`jobId`、`domains`、`storageRef`、`checksumSummary`、`sizeBytes`、`encrypted`、`verified`、`verifiedAt`、`expiresAt`、`status` 和 `createdAt`。备份点不存在返回 `404/49803`，不可用备份点校验或恢复返回 `409/49813`。

恢复演练和恢复申请接口包括 `POST /restore-drills`、`GET /restore-drills`、`GET /restore-drills/{drillId}`、`POST /restore-requests`、`GET /restore-requests`、`GET /restore-requests/{restoreRequestId}`、`PATCH /restore-requests/{restoreRequestId}/approve` 和 `PATCH /restore-requests/{restoreRequestId}/reject`。恢复演练字段包括 `drillId`、`backupPointId`、`domains`、`status`、`validationSummary`、`startedAt`、`finishedAt`、`failureReason`、`createdBy` 和 `createdAt`。恢复申请字段包括 `restoreRequestId`、`backupPointId`、`domains`、`restoreMode`、`riskLevel`、`status`、`approvalSummary`、`requestedBy`、`approvedBy`、`reason`、`createdAt` 和 `updatedAt`。`SANDBOX_RESTORE` 必须先有通过的演练，否则返回 `409/49814`。申请确认文本必须为 `REQUEST_RESTORE_REVIEW`，审批确认文本必须为 `APPROVE_SIMULATED_RESTORE`。恢复审批禁止自审，状态冲突返回 `409/49810`。仓库内只允许模拟恢复，不允许生产写入。

审计接口为 `GET /audit-logs`。审计筛选支持 `actorUserId`、`policyId`、`jobId`、`backupPointId`、`drillId`、`restoreRequestId`、`action`、`result`、`riskLevel`、`from`、`to` 和 `sort`。审计字段至少包括 `requestId`、`actorUserId`、`actorRole`、`actorPermissions`、`targetType`、`targetId`、`action`、`riskLevel`、`reason`、`paramsSummary`、`beforeState`、`afterState`、`result`、`failureReason`、`policyId`、`jobId`、`backupPointId`、`drillId`、`restoreRequestId`、`dependencyStatus` 和 `createdAt`。审计写入失败必须阻断对应写操作并返回 `500/55401`。涉及数据库新增或更新的自动化测试必须通过真实 HTTP 请求进入后端，完成后使用独立 SQL 查询验证策略、任务、备份点、校验记录、恢复演练、恢复申请、审批摘要、审计和请求日志证据，并在测试日志输出 `SQL evidence`。

## alerting 模块接口

`alerting` 由 `ops-core` 承载，路径前缀为 `/api/v1/alerting`，负责告警来源、规则、评估、告警实例、静默、路由、投递、审计和运维摘要。除 `GET /health` 外均要求登录；读取接口要求 `NODE_READ` 或 `HIGH_RISK_APPROVE`；规则写入要求 `NODE_WRITE` 且操作者为 `ADMIN` 或 `OWNER`；规则评估要求 `NODE_READ` 且操作者为 `ADMIN` 或 `OWNER`；告警确认、关闭、静默创建和取消要求 `ADMIN` 或 `OWNER`，其中 `BLOCKER` 级告警关闭还要求 `HIGH_RISK_APPROVE` 或 `OWNER`；路由创建、修改和测试要求 `HIGH_RISK_APPROVE` 且操作者为 `ADMIN` 或 `OWNER`。所有写接口支持 `idempotencyKey`，同一操作者、同一作用域、同一请求指纹返回原结果；同键不同指纹返回 `409/49912`。

健康、摘要和来源接口包括 `GET /health`、`GET /ops/summary`、`GET /sources` 和 `GET /sources/{sourceId}`。摘要返回来源、规则、启用规则、告警、活跃静默、路由、投递、审计、幂等、降级状态和生产缺口。来源列表支持 `keyword`、`sourceService`、`sourceType`、`healthStatus`、`enabled`、`page`、`pageSize` 和 `sort`。认证依赖不可用、超时或结构不兼容时分别返回 `502/46920`、`504/46921` 和 `502/46922`；测试控制头在本地测试控制关闭时必须被忽略。

规则接口包括 `GET /rules`、`GET /rules/{ruleId}`、`POST /rules`、`PATCH /rules/{ruleId}`、`PATCH /rules/{ruleId}/enable`、`PATCH /rules/{ruleId}/disable` 和 `POST /rules/{ruleId}/evaluate`。规则字段包括 `ruleId`、`displayName`、`sourceService`、`sourceType`、`severity`、`labels`、`conditionType`、`conditionSummary`、`evaluationWindowSeconds`、`forDurationSeconds`、`dedupeKeyTemplate`、`routeId`、`runbookUrl`、`status`、`createdBy`、`updatedBy`、`createdAt` 和 `updatedAt`。规则状态包括 `DRAFT`、`ENABLED`、`DISABLED` 和 `ARCHIVED`。评估请求字段包括 `sourceSnapshot`、`dryRun`、`reason` 和 `idempotencyKey`；启用规则评估命中时必须写入 evaluation，非 dry run 且无可复用未关闭告警时写入 alert，并根据路由写入 delivery 或记录未投递原因。规则不存在返回 `404/49901`，路由不存在返回 `404/49904`，规则冲突或状态冲突返回 `409/49910`，条件非法返回 `400/49911`。来源依赖不可用、超时或结构不兼容时分别返回 `502/46910`、`504/46911` 和 `502/46912`。

告警接口包括 `GET /alerts`、`GET /alerts/{alertId}`、`PATCH /alerts/{alertId}/acknowledge` 和 `PATCH /alerts/{alertId}/close`。告警字段包括 `alertId`、`ruleId`、`sourceService`、`sourceRef`、`severity`、`status`、`labels`、`fingerprint`、`groupKey`、`firstFiredAt`、`lastFiredAt`、`acknowledgedBy`、`acknowledgedAt`、`closedBy`、`closedAt`、`summary`、`runbookUrl`、`notificationSummary`、`suppressionSummary` 和 `resolutionSummary`。状态包括 `FIRING`、`SUPPRESSED`、`ACKNOWLEDGED` 和 `CLOSED`。确认已关闭告警返回 `409/49910`；关闭告警必须带 `confirmText=CLOSE_ALERT`，未确认返回 `403/42003`；告警不存在返回 `404/49902`。

静默接口包括 `GET /silences`、`POST /silences` 和 `PATCH /silences/{silenceId}/cancel`。静默字段包括 `silenceId`、`matchers`、`startsAt`、`endsAt`、`reason`、`status`、`createdBy`、`cancelledBy`、`createdAt` 和 `cancelledAt`。状态包括 `ACTIVE`、`EXPIRED` 和 `CANCELLED`。`matchers` 至少包含 `sourceService`、`severity`、`groupKey` 或 `labels` 之一；`endsAt` 必须晚于 `startsAt`。时间非法返回 `400/49913`，匹配器非法返回 `400/49914`，静默不存在返回 `404/49903`，终态静默取消返回 `409/49910`。

路由和投递接口包括 `GET /routes`、`POST /routes`、`PATCH /routes/{routeId}`、`POST /routes/{routeId}/test` 和 `GET /deliveries`。路由字段包括 `routeId`、`displayName`、`matchers`、`groupBy`、`groupWaitSeconds`、`groupIntervalSeconds`、`repeatIntervalSeconds`、`notificationTemplateRef`、`receiverSummary`、`status`、`createdBy`、`updatedBy`、`createdAt` 和 `updatedAt`。投递字段包括 `deliveryId`、`alertId`、`routeId`、`notificationRef`、`deliveryMode`、`externalModule`、`externalDeliveryId`、`externalDeliveryStatus`、`externalAttemptStatus`、`realExternalSend`、`status`、`attempts`、`lastAttemptAt`、`failureCode`、`failureSummary`、`nextRetryAt` 和 `createdAt`。投递状态包括 `SENT`、`FAILED`、`RETRYING` 和 `SUPPRESSED`。通知依赖不可用、超时或结构不兼容时分别返回 `502/46900`、`504/46901` 和 `502/46902`；路由不存在返回 `404/49904`；路由字段非法返回 `400/40001`。

审计接口为 `GET /audit-logs`。审计筛选支持 `actorUserId`、`ruleId`、`alertId`、`silenceId`、`routeId`、`action`、`result`、`riskLevel`、`from`、`to` 和 `sort`。审计字段至少包括 `requestId`、`actorUserId`、`actorRole`、`actorPermissions`、`targetType`、`targetId`、`action`、`riskLevel`、`reason`、`paramsSummary`、`beforeState`、`afterState`、`result`、`failureReason`、`ruleId`、`alertId`、`silenceId`、`routeId`、`deliveryId`、`dependencyStatus` 和 `createdAt`。审计写入失败必须阻断对应写操作并返回 `500/55501`。涉及数据库新增或更新的自动化测试必须通过真实 HTTP 请求进入后端，完成后使用独立 SQL 查询验证规则、评估、告警、静默、路由、投递、审计和请求日志证据，并在测试日志输出 `SQL evidence`。

## plugin-integration 模块接口

`plugin-integration` 由 `ops-core` 承载，路径前缀为 `/api/v1/plugin-integration`，负责插件 provider、插件实例、能力点、事件 schema、事件接收、事件重放、路由规则、同步任务、对象映射、健康快照和审计。除 `GET /health` 外均要求登录；读取接口要求 `NODE_READ`；写接口要求 `NODE_WRITE` 且操作者为 `ADMIN` 或 `OWNER`；审计读取要求 `ADMIN` 或 `OWNER`。provider 端点注册、公开可见、启用、归档、高风险路由、事件重放、高风险同步任务和公开在线地图对象映射必须带对应 `confirmText`。所有写接口支持 `idempotencyKey`，同一操作者、同一作用域、同一请求指纹返回原结果；同键不同指纹返回 `409/49812`。

健康、摘要、实例和能力接口包括 `GET /health`、`GET /admin/ops/summary`、`GET /admin/instances`、`GET /admin/instances/{instanceId}` 和 `GET /admin/capabilities`。摘要返回 provider、实例、schema、事件、路由、同步任务、对象映射、审计、幂等、降级状态和生产缺口。认证依赖不可用、超时或结构不兼容时分别返回 `502/47050`、`504/47051` 和 `502/47052`；本地测试控制关闭时，测试控制头必须被忽略。实例不存在返回 `404/49801`。

provider 接口包括 `GET /admin/providers`、`GET /admin/providers/{providerId}`、`POST /admin/providers`、`PATCH /admin/providers/{providerId}`、`PATCH /admin/providers/{providerId}/enable`、`PATCH /admin/providers/{providerId}/disable`、`PATCH /admin/providers/{providerId}/archive` 和 `GET /admin/providers/{providerId}/health-snapshots`。provider 字段包括 `providerId`、`providerType`、`displayName`、`pluginName`、`pluginVersion`、`serverKind`、`instanceRef`、`nodeRef`、`status`、`publicVisible`、`eventEndpointSummary`、`allowedEventTypes`、`allowedOrigins`、`healthStatus`、`lastEventAt`、`lastSyncAt`、`degradeReasons`、`adminNote`、`createdBy`、`updatedBy`、`createdAt` 和 `updatedAt`。provider 状态包括 `DRAFT`、`ENABLED`、`DISABLED` 和 `ARCHIVED`。provider 不存在返回 `404/49800`，状态冲突返回 `409/49810`，名称冲突返回 `409/49811`，端点或来源非法返回 `400/49813`。ops-control 依赖不可用返回 `502/47060`。

事件 schema 接口包括 `GET /admin/event-schemas`、`GET /admin/event-schemas/{schemaId}`、`POST /admin/event-schemas`、`PATCH /admin/event-schemas/{schemaId}`、`PATCH /admin/event-schemas/{schemaId}/enable` 和 `PATCH /admin/event-schemas/{schemaId}/disable`。schema 字段包括 `schemaId`、`providerId`、`eventType`、`sourcePlugin`、`version`、`status`、`requiredFields`、`optionalFields`、`sensitiveFields`、`routingHints`、`samplePayloadSummary`、`createdBy`、`updatedBy`、`createdAt` 和 `updatedAt`。schema 状态包括 `DRAFT`、`ENABLED`、`DISABLED` 和 `ARCHIVED`。schema 不存在返回 `404/49802`，schema 冲突返回 `409/49811`，schema 中不得包含敏感明文字段。

事件接口包括 `POST /admin/events/ingest`、`GET /admin/events`、`GET /admin/events/{eventId}` 和 `POST /admin/events/{eventId}/replay`。事件字段包括 `eventId`、`providerId`、`eventType`、`schemaId`、`sourcePlugin`、`sourceInstanceId`、`dedupeKey`、`payloadSummary`、`rawPayloadStored`、`validationStatus`、`routeStatus`、`syncStatus`、`notificationStatus`、`receivedAt`、`processedAt`、`failureReason` 和 `requestId`。事件接收必须校验 provider 启用状态、允许事件类型、允许来源、启用 schema、必填字段和敏感字段脱敏；原始 payload 不得存储。事件不存在返回 `404/49803`，事件来源不允许返回 `403/49815`，payload 校验失败返回 `400/49814`。通知依赖失败不阻断事件写入，但必须在 `notificationStatus` 中返回失败或降级摘要。

路由规则接口包括 `GET /admin/route-rules`、`GET /admin/route-rules/{ruleId}`、`POST /admin/route-rules`、`PATCH /admin/route-rules/{ruleId}`、`PATCH /admin/route-rules/{ruleId}/enable` 和 `PATCH /admin/route-rules/{ruleId}/disable`。路由字段包括 `ruleId`、`displayName`、`eventType`、`matchers`、`targetModule`、`targetAction`、`enabled`、`riskLevel`、`rateLimitSummary`、`createdBy`、`updatedBy`、`createdAt` 和 `updatedAt`。目标模块不得指向 `OPS_CONTROL`，否则返回 `409/49817`。路由不存在返回 `404/49804`，路由冲突返回 `409/49811`，高风险路由缺确认返回 `403/42003`。

同步任务和对象映射接口包括 `POST /admin/sync-tasks`、`GET /admin/sync-tasks`、`GET /admin/sync-tasks/{taskId}`、`PATCH /admin/sync-tasks/{taskId}/cancel`、`GET /admin/object-mappings`、`GET /admin/object-mappings/{mappingId}`、`PUT /admin/object-mappings/{mappingId}` 和 `PATCH /admin/object-mappings/{mappingId}/archive`。同步任务字段包括 `taskId`、`providerId`、`eventId`、`targetModule`、`targetAction`、`status`、`riskLevel`、`paramsSummary`、`resultSummary`、`failureReason`、`idempotencyKey`、`createdBy`、`createdAt`、`updatedAt` 和 `expiresAt`；状态包括 `QUEUED`、`SIMULATED_BLOCKED`、`SUCCEEDED`、`FAILED`、`CANCELED` 和 `TIMEOUT`。对象映射字段包括 `mappingId`、`providerId`、`sourcePlugin`、`sourceObjectType`、`sourceObjectKey`、`targetModule`、`targetObjectType`、`targetObjectId`、`status`、`visibility`、`lastSyncedAt`、`syncHash`、`createdBy`、`updatedBy`、`createdAt` 和 `updatedAt`；状态包括 `ACTIVE` 和 `ARCHIVED`。任务不存在返回 `404/49805`，对象映射不存在返回 `404/49806`，任务状态冲突返回 `409/49810`，对象映射冲突返回 `409/49811`，online-map 依赖不可用返回 `502/47080`。

审计接口为 `GET /admin/audit-logs`。审计筛选支持 `actorUserId`、`action`、`targetType`、`targetId`、`providerId`、`eventId`、`schemaId`、`ruleId`、`taskId`、`mappingId`、`result`、`riskLevel` 和 `sort`。审计字段至少包括 `requestId`、`actorUserId`、`actorRole`、`actorPermissions`、`targetType`、`targetId`、`action`、`riskLevel`、`reason`、`paramsSummary`、`beforeState`、`afterState`、`result`、`failureReason`、`providerId`、`eventId`、`schemaId`、`ruleId`、`taskId`、`mappingId`、`dependencyStatus`、`notificationStatus` 和 `createdAt`。审计写入失败必须阻断对应写操作并返回 `500/55701`。涉及数据库新增或更新的自动化测试必须通过真实 HTTP 请求进入后端，完成后使用独立 SQL 查询验证 provider、schema、event、route rule、sync task、object mapping、审计和请求日志证据，并在测试日志输出 `SQL evidence`。

## content 模块接口

`content` 由 `business-core` 承载，路径前缀为 `/api/v1/content`，负责官网首页配置、公告、文章、页面内容、摄影作品、成员作品、服务器进度、专题、分类、标签、预览、版本历史和 SEO 配置。公开读取接口不要求登录；后台读取接口要求 `HELPER`、`ADMIN` 或 `OWNER`；后台写接口要求 `ADMIN` 或 `OWNER`；审计读取和运维摘要要求 `ADMIN` 或 `OWNER`。`content` 只能使用认证上下文、可信网关头、profile 成员快照 provider 和 notification 正式客户端，不得直接读取 auth、profile、notification 或其他模块数据库。

内容类型包括 `ARTICLE`、`ANNOUNCEMENT`、`PAGE`、`PHOTO`、`MEMBER_WORK`、`SERVER_PROGRESS` 和 `MOMENT`。内容状态包括 `DRAFT`、`PENDING_REVIEW`、`APPROVED`、`REJECTED`、`NEEDS_CHANGES`、`OFFLINE`、`ARCHIVED` 和 `DELETED`。内容可见性包括 `PUBLIC`、`MEMBER_ONLY` 和 `PRIVATE`。专题状态包括 `DRAFT`、`APPROVED`、`OFFLINE`、`ARCHIVED` 和 `DELETED`，专题可见性包括 `PUBLIC` 和 `PRIVATE`。SEO robots 包括 `INDEX_FOLLOW`、`NOINDEX_FOLLOW` 和 `NOINDEX_NOFOLLOW`。首页区块类型包括 `HERO`、`FEATURED_ARTICLES`、`ANNOUNCEMENTS`、`MEMBER_WORKS`、`MOMENTS`、`MILESTONES`、`TOPICS`、`SERVER_ENTRY`、`RESOURCE_ENTRY` 和 `CUSTOM_LINKS`。

内容状态流转规则为：`DRAFT` 可转 `PENDING_REVIEW`、`ARCHIVED` 或 `DELETED`；`REJECTED` 可转 `PENDING_REVIEW`、`ARCHIVED` 或 `DELETED`；`NEEDS_CHANGES` 可转 `PENDING_REVIEW`、`ARCHIVED` 或 `DELETED`；`PENDING_REVIEW` 可转 `APPROVED`、`REJECTED` 或 `NEEDS_CHANGES`；`APPROVED` 可发布，已发布内容可转 `OFFLINE`，未发布已批准内容可以重复批准或发布；`OFFLINE` 可重新发布、归档或删除；`ARCHIVED` 和 `DELETED` 为终态，禁止普通修改、预览 token 创建、提交审核、发布、下线和版本恢复。专题状态流转规则为：`DRAFT` 可发布、归档或删除；`APPROVED` 可下线；`OFFLINE` 可发布、归档或删除；`ARCHIVED` 和 `DELETED` 为终态。内容版本恢复会把目标版本快照恢复为新的 `DRAFT`，并清空审核、发布和通知状态。

公开接口包括 `GET /home`、`GET /items`、`GET /items/{contentId}`、`GET /items/by-slug/{slug}`、`GET /items/{contentId}/preview`、`GET /categories`、`GET /tags`、`GET /topics`、`GET /topics/{topicId}`、`GET /topics/by-slug/{slug}`、`GET /seo` 和 `GET /seo/sitemap`。`GET /items` 支持 `page`、`pageSize`、`type`、`categoryId`、`tag`、`keyword` 和 `sort`，`sort` 可为 `publishedAt_desc`、`publishedAt_asc`、`updatedAt_desc`、`createdAt_desc` 和 `title_asc`，只返回状态为已发布 `APPROVED` 且可见性为 `PUBLIC` 的未过期内容，不返回 `body`、`adminNote`、`reviewOpinion`、`notificationStatus` 或 `idempotencyKey`。公开详情返回 `contentId`、`type`、`status`、`visibility`、`slug`、`title`、`summary`、`body`、`coverUrl`、`categoryId`、`tagIds`、作者快照、成员快照、SEO 摘要、发布时间、可见时间和更新时间；非公开、未发布、下线、归档、删除、未到可见时间或已过可见时间返回 `409/43412`。预览接口必须带有效 token，token 不存在、过期或指向终态内容返回 `404/43419`。

公开首页 `GET /home` 返回已发布首页配置的 `homeConfigId`、`version`、`sections`、`degraded`、`degradeReasons`、`publishedAt` 和 `seo`。引用的内容或专题不可公开展示时，该区块局部降级并在区块和首页上返回降级原因，不得把草稿、下线、归档、删除、私有内容或后台字段泄露到公开响应。没有已发布首页时返回降级空配置，不影响其他公开读取接口。`GET /categories` 和 `GET /tags` 只返回未归档分类和标签。`GET /topics` 支持 `page`、`pageSize`、`keyword`、`visibility` 和 `sort`，`sort` 可为 `publishedAt_desc`、`updatedAt_desc`、`createdAt_desc` 和 `title_asc`，公开接口只返回 `APPROVED` 且 `PUBLIC` 的专题。`GET /seo` 按 route 返回启用 SEO，未配置或已禁用时返回默认 SEO。`GET /seo/sitemap` 支持 `type=HOME|CONTENT|TOPIC`，只输出公开可访问资源。

后台内容接口包括 `GET /admin/items`、`GET /admin/items/{contentId}`、`POST /admin/items`、`PATCH /admin/items/{contentId}`、`POST /admin/items/{contentId}/preview-token`、`PATCH /admin/items/{contentId}/submit-review`、`PATCH /admin/items/{contentId}/approve`、`PATCH /admin/items/{contentId}/reject`、`PATCH /admin/items/{contentId}/request-changes`、`PATCH /admin/items/{contentId}/publish`、`PATCH /admin/items/{contentId}/offline`、`PATCH /admin/items/{contentId}/archive`、`PATCH /admin/items/{contentId}/delete`、`GET /admin/items/{contentId}/versions`、`GET /admin/items/{contentId}/versions/{version}`、`PATCH /admin/items/{contentId}/versions/{version}/restore` 和 `GET /admin/items/{contentId}/audit-logs`。后台列表支持 `page`、`pageSize`、`type`、`status`、`visibility`、`categoryId`、`tagId`、`createdBy`、`keyword` 和 `sort`，`sort` 可为 `createdAt_desc`、`updatedAt_desc`、`publishedAt_desc` 和 `title_asc`。后台内容字段包括公开字段以及 `adminNote`、`reviewOpinion`、`notificationStatus`、`submittedAt`、`reviewedAt`、`deletedAt`、`createdBy` 和 `updatedBy`。

`POST /admin/items` 请求字段包括 `type`、`slug`、`title`、`summary`、`body`、`coverUrl`、`categoryId`、`tagIds`、`visibility`、`authorUserId`、`memberId`、`seo`、`adminNote`、`visibleFrom`、`visibleUntil`、`reason` 和 `idempotencyKey`，成功返回 `201` 和后台内容详情，初始状态为 `DRAFT`，写入 `CONTENT_ITEM_CREATED` 审计并生成版本 `1`。`PATCH /admin/items/{contentId}` 允许修改 `slug`、`title`、`summary`、`body`、`coverUrl`、`categoryId`、`tagIds`、`visibility`、`memberId`、`seo`、`adminNote`、`visibleFrom` 和 `visibleUntil`，必须带 `reason`，成功写入 `CONTENT_ITEM_UPDATED` 并生成新版本。slug 冲突返回 `409/43411`，分类不存在返回 `404/43401`，标签不存在返回 `404/43405`，终态内容修改返回 `409/43410`。

预览、审核和发布接口都必须带 `reason`。`POST /admin/items/{contentId}/preview-token` 请求字段包括 `expiresInMinutes` 和 `reason`，过期分钟数范围为 `5-1440`，成功返回 `token`、`previewUrl`、`expiresAt` 和 `createdAt`，并记录 `CONTENT_ITEM_PREVIEW_TOKEN_CREATED`。`PATCH /admin/items/{contentId}/submit-review` 将 `DRAFT`、`REJECTED` 或 `NEEDS_CHANGES` 转为 `PENDING_REVIEW`，重复提交保持幂等返回当前状态。`PATCH /admin/items/{contentId}/approve`、`PATCH /admin/items/{contentId}/reject` 和 `PATCH /admin/items/{contentId}/request-changes` 只能处理 `PENDING_REVIEW`，请求字段包括 `reviewOpinion` 和 `reason`，成功分别写入 `CONTENT_ITEM_APPROVED`、`CONTENT_ITEM_REJECTED` 和 `CONTENT_ITEM_CHANGES_REQUESTED`，其中通知依赖为必需依赖，失败分别返回 `502/46410` 或 `504/46411` 且不得完成状态流转。`PATCH /admin/items/{contentId}/publish` 只能发布 `APPROVED` 或 `OFFLINE` 内容，可带 `visibleFrom` 和 `visibleUntil`，成功写入 `CONTENT_ITEM_PUBLISHED` 并生成版本；通知依赖为可选依赖，失败只写入 `notificationStatus` 降级摘要，不阻断发布。`PATCH /admin/items/{contentId}/offline`、`PATCH /admin/items/{contentId}/archive` 和 `PATCH /admin/items/{contentId}/delete` 分别写入 `CONTENT_ITEM_OFFLINE`、`CONTENT_ITEM_ARCHIVED` 和 `CONTENT_ITEM_DELETED`；已发布内容必须先下线再归档或删除。

版本接口中 `GET /admin/items/{contentId}/versions` 支持 `page`、`pageSize` 和 `sort`，`sort` 可为 `version_desc` 和 `version_asc`。版本字段包括 `contentId`、`version`、`sourceAction`、`snapshot`、`createdBy`、`createdAt`、`reason` 和 `restoredFromVersion`。版本不存在返回 `404/43417`，终态内容恢复返回 `409/43418`，恢复后必须生成新的版本记录并写入 `CONTENT_ITEM_VERSION_RESTORED` 审计。

后台首页接口包括 `GET /admin/home`、`PUT /admin/home`、`POST /admin/home/preview`、`PATCH /admin/home/publish` 和 `PATCH /admin/home/rollback`。`PUT /admin/home` 请求字段包括 `sections`、`seo`、`reason` 和 `idempotencyKey`，`sections` 最多 20 个，成功保存草稿并写入 `CONTENT_HOME_DRAFT_SAVED`。`POST /admin/home/preview` 只返回预览结果，不写业务表、不写审计、不改变公开首页。`PATCH /admin/home/publish` 发布当前草稿并写入 `CONTENT_HOME_PUBLISHED`；无草稿返回 `404/43404`；重复发布相同草稿保持幂等返回当前发布版本。`PATCH /admin/home/rollback` 请求字段为 `version` 和 `reason`，成功回滚已发布首页并写入 `CONTENT_HOME_ROLLED_BACK`，目标版本不存在返回 `404/43404`。

分类和标签接口包括 `GET /admin/categories`、`POST /admin/categories`、`PATCH /admin/categories/{categoryId}`、`PATCH /admin/categories/{categoryId}/archive`、`GET /admin/tags`、`POST /admin/tags`、`PATCH /admin/tags/{tagId}` 和 `PATCH /admin/tags/{tagId}/archive`。列表支持 `includeArchived`。分类字段包括 `categoryId`、`name`、`slug`、`description`、`sortOrder`、`archived`、`createdAt` 和 `updatedAt`；标签字段包括 `tagId`、`name`、`slug`、`archived`、`createdAt` 和 `updatedAt`。创建接口请求字段包括名称、slug、可选描述或排序、`reason` 和 `idempotencyKey`，成功返回 `201`。名称或 slug 冲突返回 `409/43001`，仍被非归档非删除内容使用时归档返回 `409/43415`。

专题接口包括 `GET /admin/topics`、`GET /admin/topics/{topicId}`、`POST /admin/topics`、`PATCH /admin/topics/{topicId}`、`PATCH /admin/topics/{topicId}/publish`、`PATCH /admin/topics/{topicId}/offline`、`PATCH /admin/topics/{topicId}/archive` 和 `PATCH /admin/topics/{topicId}/delete`。列表支持 `page`、`pageSize`、`status`、`visibility`、`keyword` 和 `sort`，`sort` 可为 `updatedAt_desc`、`createdAt_desc`、`publishedAt_desc` 和 `title_asc`。专题字段包括 `topicId`、`slug`、`title`、`summary`、`coverUrl`、`status`、`visibility`、`contentIds`、`items`、`seo`、`publishedAt`、`createdAt`、`updatedAt` 和 `deletedAt`。创建和修改请求字段包括 `slug`、`title`、`summary`、`coverUrl`、`visibility`、`contentIds`、`seo`、`reason` 和 `idempotencyKey`；`contentIds` 最多 50 个，可保存缺失引用但公开渲染必须局部降级。slug 冲突返回 `409/43411`，终态或非法流转返回 `409/43414`。

SEO 后台接口包括 `GET /admin/seo`、`GET /admin/seo/{seoId}`、`PUT /admin/seo/by-route` 和 `PATCH /admin/seo/{seoId}/disable`。列表支持 `page`、`pageSize`、`route`、`keyword` 和 `sort`，`sort` 可为 `updatedAt_desc` 和 `route_asc`。SEO 字段包括 `seoId`、`route`、`title`、`description`、`keywords`、`coverUrl`、`robots`、`canonicalUrl`、`enabled` 和 `updatedAt`。`PUT /admin/seo/by-route` 请求字段包括 `route`、`title`、`description`、`keywords`、`coverUrl`、`robots`、`canonicalUrl`、`reason` 和 `idempotencyKey`，按 route 创建或更新，成功分别写入 `CONTENT_SEO_CREATED` 或 `CONTENT_SEO_UPDATED`。SEO 不存在返回 `404/43403`，字段非法返回 `400/40001`，幂等冲突返回 `409/43002`。

审计接口为 `GET /admin/items/{contentId}/audit-logs`，支持 `page` 和 `pageSize`。审计字段至少包括 `id`、`requestId`、`actorUserId`、`actorRole`、`actorPermissions`、`sourceIp`、`targetType`、`targetId`、`action`、`riskLevel`、`reason`、`paramsSummary`、`beforeState`、`afterState`、`result`、`failureReason` 和 `createdAt`。审计记录不得泄露 `Authorization`、Cookie、token、预览 token 原文、`idempotencyKey`、完整正文中的敏感片段或后台私有备注。审计写入失败必须阻断对应写操作并返回 `500/51401`。`GET /admin/ops/summary` 返回 `service`、`storageMode`、`authMode`、内容、分类、标签、专题、SEO、首页配置、版本、预览 token、审计、幂等、降级状态和生产缺口摘要，不得包含正文、token 或幂等键。

写接口幂等使用请求体内 `idempotencyKey`。同一操作者、同一作用域、同一幂等键和同一请求指纹必须返回原响应；同键不同指纹返回 `409/43002`。当前必须覆盖内容创建、首页草稿保存、分类创建、标签创建、专题创建和 SEO by-route upsert 的幂等重放和冲突；其他带 `idempotencyKey` 的写接口按同一规则落库。请求字段顺序不同但语义相同时应视为同一指纹。

错误码保持现有语义：字段校验失败返回 `400/40001`，分页非法返回 `400/40002`，排序非法返回 `400/40003`，未登录返回 `401/41000`，会话无效返回 `401/41001`，token 格式错误返回 `401/41003`，角色不足返回 `403/42001`，普通冲突返回 `409/43001`，幂等冲突返回 `409/43002`，内容不存在返回 `404/43400`，分类不存在返回 `404/43401`，专题不存在返回 `404/43402`，SEO 不存在返回 `404/43403`，首页配置不存在返回 `404/43404`，标签不存在返回 `404/43405`，内容状态冲突返回 `409/43410`，slug 冲突返回 `409/43411`，内容不可公开展示返回 `409/43412`，专题状态冲突返回 `409/43414`，分类或标签使用中返回 `409/43415`，版本不存在返回 `404/43417`，版本恢复状态冲突返回 `409/43418`，预览 token 不存在或过期返回 `404/43419`，profile 依赖不可用、超时或结构不兼容分别返回 `502/46400`、`504/46401` 和 `502/46402`，notification 必需投递不可用或超时分别返回 `502/46410` 和 `504/46411`，auth 依赖不可用、超时或结构不兼容分别返回 `502/46420`、`504/46421` 和 `502/46422`，模块内部错误返回 `500/51400`，审计写入失败返回 `500/51401`。

PostgreSQL 是 `content` 正式持久化验收依据。成功写接口必须经 `SpringBootTest` 的 `RANDOM_PORT` 通过真实 HTTP 请求进入后端，覆盖请求接收、认证上下文解析、业务校验、内存响应模型更新、PostgreSQL 写入和响应返回。每个成功写接口必须用独立 SQL 查询验证 `content_items`、`content_item_versions`、`content_categories`、`content_tags`、`content_item_tags`、`content_topics`、`content_topic_items`、`content_home_configs`、`content_home_versions`、`content_preview_tokens` 或 `content_seo_configs` 对应业务表，以及 `app_audit_logs` 和 `app_request_logs`；带 `idempotencyKey` 的接口还必须验证 `app_idempotency_records`。业务表写入、审计、幂等记录和请求日志必须在同一事务内提交，并在测试日志输出 `SQL evidence`。H2 只保留为旧 request database flow evidence，不作为 content 正式持久化验收依据。

## server-status 模块接口

`server-status` 由 `business-core` 承载，路径前缀为 `/api/v1/server-status`，负责玩家可见的 Minecraft 服务器状态、线路、在线人数、延迟、历史快照和故障展示。公开读取接口不要求登录；后台读取接口要求 `HELPER`、`ADMIN` 或 `OWNER`；后台写接口、来源刷新、审计读取和运维摘要要求 `ADMIN` 或 `OWNER`。`server-status` 只能使用认证上下文和采集器摘要，不得直接读取 auth、profile、resource、ops-control 或节点守护进程数据库，不得执行服务器启停、容器操作、文件操作、终端命令或真实节点控制。

来源配置状态包括 `ENABLED`、`DISABLED` 和 `ARCHIVED`。来源类型包括 `MINECRAFT_PING`、`HTTP_HEALTH`、`MANUAL` 和 `STUB`。实例类型包括 `SURVIVAL`、`CREATIVE`、`TEST`、`LOBBY` 和 `OTHER`。实例运行状态包括 `ONLINE`、`DEGRADED`、`OFFLINE` 和 `UNKNOWN`。线路配置状态包括 `ENABLED`、`DISABLED` 和 `ARCHIVED`，线路运行状态包括 `AVAILABLE`、`DEGRADED`、`UNAVAILABLE` 和 `UNKNOWN`。快照来源包括 `SCHEDULED`、`MANUAL_REFRESH`、`SEED` 和 `DEGRADED_FALLBACK`。故障状态包括 `OPEN`、`ACKNOWLEDGED`、`RESOLVED` 和 `ARCHIVED`，故障等级包括 `LOW`、`MEDIUM`、`HIGH` 和 `CRITICAL`。

来源状态流转规则为：`ENABLED` 可转 `DISABLED` 或 `ARCHIVED`；`DISABLED` 可转 `ENABLED` 或 `ARCHIVED`；`ARCHIVED` 为终态，禁止修改、启用、禁用和刷新。线路状态流转规则与来源一致。故障状态流转规则为：`OPEN` 可转 `ACKNOWLEDGED` 或 `RESOLVED`；`ACKNOWLEDGED` 可转 `RESOLVED`；`RESOLVED` 可转 `ARCHIVED`；`ARCHIVED` 为终态。重复禁用、重复启用、重复确认、重复解决在状态已满足时保持幂等返回当前状态，不重复写入同一动作审计。

公开接口包括 `GET /overview`、`GET /instances`、`GET /instances/{instanceId}`、`GET /lines`、`GET /history/snapshots` 和 `GET /outages`。`GET /overview` 返回 `overallStatus`、`primaryInstance`、`primaryLine`、`onlinePlayers`、`maxPlayers`、`version`、`motd`、`latencyMs`、`uptimeSeconds`、`peakOnlinePlayers`、`lastSuccessfulSnapshotAt`、`lastCheckedAt`、公开 `instances`、公开 `lines`、公开 `openOutages`、`degraded` 和 `degradeReasons`。公开响应不得包含 `target`、`checkTarget`、`adminNote`、`internalReason`、`idempotencyKey`、节点凭据或运维命令字段。公开线路额外返回 `primary`（首屏入口标记，纯路由信息，可公开）和 `lastCheckedAt`（**仅当该线路确有快照时才有值**，无快照必须为 `null`——不得用记录更新时间冒充检查时间）。

`GET /instances` 支持 `page`、`pageSize`、`kind`、`status` 和 `sort`，`sort` 可为 `sortOrder_asc`、`name_asc` 和 `onlinePlayers_desc`，只返回 `publicVisible=true` 且来源配置状态为 `ENABLED` 的实例。实例列表字段包括 `instanceId`、`name`、`kind`、`status`、`version`、`motd`、`onlinePlayers`、`maxPlayers`、`latencyMs`、`startedAt`、`lastSuccessfulSnapshotAt` 和 `sortOrder`。`GET /instances/{instanceId}` 返回同一公开实例详情；实例不存在、隐藏或禁用返回 `404/43500`。

`GET /lines` 支持 `page`、`pageSize`、`status` 和 `sort`，`sort` 可为 `sortOrder_asc`、`latencyMs_asc` 和 `name_asc`，只返回 `publicVisible=true` 且配置状态为 `ENABLED` 的线路。线路字段包括 `lineId`、`name`、`entryAddress`、`description`、`status`、`latencyMs`、`packetLossPercent`、`lastCheckedAt` 和 `sortOrder`。线路不存在或不可公开时返回 `404/43501`。

`GET /history/snapshots` 支持 `page`、`pageSize`、`instanceId`、`lineId`、`status`、`from`、`to` 和 `sort`，`sort` 可为 `checkedAt_desc`、`checkedAt_asc` 和 `onlinePlayers_desc`。快照字段包括 `snapshotId`、`sourceId`、`instanceId`、`lineId`、`source`、`status`、`lineStatus`、`version`、`motd`、`onlinePlayers`、`maxPlayers`、`latencyMs`、`lineLatencyMs`、`checkedAt` 和 `degraded`。`from` 晚于 `to` 返回 `400/40001`，实例或线路不存在返回对应 `404/43500` 或 `404/43501`。

`GET /outages` 支持 `page`、`pageSize`、`status`、`severity` 和 `sort`，`sort` 可为 `startedAt_desc` 和 `updatedAt_desc`。公开故障只返回 `publicVisible=true` 且状态不是 `ARCHIVED` 的记录，字段包括 `outageId`、`title`、`publicMessage`、`status`、`severity`、`startedAt`、`resolvedAt` 和 `updatedAt`。公开接口不接受 `ARCHIVED` 状态筛选，非法状态返回 `400/40001`。

后台来源接口包括 `GET /admin/sources`、`POST /admin/sources`、`PATCH /admin/sources/{sourceId}`、`PATCH /admin/sources/{sourceId}/disable`、`PATCH /admin/sources/{sourceId}/enable` 和 `POST /admin/sources/{sourceId}/refresh`。`GET /admin/sources` 支持 `page`、`pageSize`、`keyword`、`sourceType`、`configStatus`、`instanceKind`、`publicVisible` 和 `sort`，`sort` 可为 `createdAt_desc`、`updatedAt_desc`、`sortOrder_asc` 和 `displayName_asc`。来源字段包括 `sourceId`、`instanceId`、`displayName`、`instanceName`、`instanceKind`、`sourceType`、`configStatus`、`publicVisible`、`primary`、`target`、`timeoutMs`、`sortOrder`、`startedAt`、`adminNote`、`lastSnapshotAt`、`createdBy`、`updatedBy`、`createdAt` 和 `updatedAt`。

`POST /admin/sources` 请求字段包括 `instanceName`、`displayName`、`instanceKind`、`sourceType`、`target`、`publicVisible`、`primary`、`timeoutMs`、`sortOrder`、`startedAt`、`adminNote`、`reason` 和 `idempotencyKey`，成功返回 `201` 和来源详情，默认 `configStatus=ENABLED`，记录 `SERVER_STATUS_SOURCE_CREATED`。同一个未归档来源的 `target` 或 `instanceName` 冲突返回 `409/43511`。`PATCH /admin/sources/{sourceId}` 允许修改 `displayName`、`instanceName`、`instanceKind`、`sourceType`、`target`、`publicVisible`、`primary`、`timeoutMs`、`sortOrder`、`startedAt` 和 `adminNote`，必须带 `reason`，成功记录 `SERVER_STATUS_SOURCE_UPDATED`。同一约束：列出的字段必须全部实现，`primary` / `startedAt` / `adminNote` 曾同样漏实现（2026-12-13 修正）。来源不存在返回 `404/43502`，终态或非法流转返回 `409/43510`。

`PATCH /admin/sources/{sourceId}/disable` 和 `PATCH /admin/sources/{sourceId}/enable` 必须带 `reason`，成功分别记录 `SERVER_STATUS_SOURCE_DISABLED` 和 `SERVER_STATUS_SOURCE_ENABLED`。`POST /admin/sources/{sourceId}/refresh` 必须带 `reason`，可带 `idempotencyKey`，只允许刷新 `ENABLED` 来源；同一来源同一时刻只允许一个刷新请求，未带幂等键的手动刷新在 10 分钟冷却期内返回 `409/43512`。刷新成功写入 `server_status_snapshots`，返回快照字段并记录 `SERVER_STATUS_SOURCE_REFRESHED`。采集器不可用、超时和结构不兼容分别返回 `502/46510`、`504/46511` 和 `502/46512`，快照写入失败返回 `500/51502`。

### 线路自动探测与状态判定（2026-12-13 新增）

线路状态不能靠人工填，也不能拿记录更新时间冒充。后端按固定间隔对所有 `publicVisible=true` 且 `configStatus=ENABLED` 的线路执行真实探测，探测结果写入 `server_status_snapshots`（`source=SCHEDULED`）并回写线路的 `currentStatus`、`latencyMs`、`updatedAt`。

**探测目标**：取自线路的 `checkTarget`，支持 `host` 或 `host:port` 两种写法；只写 `host` 时使用 Minecraft 默认端口 `25565`。禁止在文档或实现里臆造端口——端口由 `checkTarget` 显式表达。

**探测协议**：Minecraft Server List Ping（1.7 及以上协议）。先发 Handshake（protocolVersion、host、port、nextState=1），再发 Status Request，读取 Status Response 的 `version.name`、`players.online`、`players.max`、`description` 和往返耗时。实现必须是纯标准库 TCP，不引入新的运行时依赖，不依赖游戏内统计插件。

**状态判定**：探测成功且字段完整记为 `AVAILABLE`；探测成功但缺少版本或人数、或响应耗时超过阈值记为 `DEGRADED`；TCP 连接被明确拒绝（RST）记为 `UNAVAILABLE`；域名解析失败、连接超时、协议不匹配、只读到部分数据记为 `UNKNOWN`，**不得记为 `UNAVAILABLE`**。

**关键约束**：解析失败和超时只能代表「我们不知道」，不代表服务器离线。线路在从未成功探测过之前必须保持 `UNKNOWN`，公开页面按 `UNKNOWN` 走未知态文案，不得对访客断言服务器不可用。探测失败不得写入任何伪造的人数、版本或延迟，`onlinePlayers`、`maxPlayers` 缺省为 `0`，`latencyMs` 缺省为 `null`。

**状态口径两套，不许混用**：实例状态是 `ONLINE`、`DEGRADED`、`OFFLINE`、`UNKNOWN`；线路状态是 `AVAILABLE`、`DEGRADED`、`UNAVAILABLE`、`UNKNOWN`。快照同时记录两份（`status` 为实例口径、`lineStatus` 为线路口径），`GET /instances` 取前者、`GET /lines` 取后者。把线路口径写进实例字段会导致实例永远认不出 `ONLINE`（2026-12-13 修正）。

**整体状态判定**：`GET /overview` 的 `overallStatus` 必须由「真的探通了什么」决定，不能只看列表非空。规则是——有任一实例 `ONLINE` 或线路 `AVAILABLE` 才算 `ONLINE`；若同时存在 `DEGRADED` 或 `UNAVAILABLE` 则降为 `DEGRADED`；没有在线但有 `DEGRADED` 记 `DEGRADED`；没有在线也没有降级但有 `UNAVAILABLE`/`OFFLINE` 记 `OFFLINE`；其余（含全部 `UNKNOWN`）记 `UNKNOWN`。**只要一条都没探通，整体必须是 `UNKNOWN`**——曾出现全部线路 `UNKNOWN` 而 `overallStatus` 报 `ONLINE`，等于替服务器向访客宣布「活着」（2026-12-13 修正，见 `ServerStatusProbeFlowTest`）。

**降级原因**：`degradeReasons` 至少支持 `NO_RECENT_SNAPSHOT`（从未有过快照）、`NO_REACHABLE_TARGET`（探测跑过但一条都没通）、`PARTIAL_LINE_FAILURE`（存在 `DEGRADED` 线路）。前端据此区分「还没采集」和「采了但连不上」，两种情况的文案不能一样。

**资源 ID 生成**：来源与线路的 ID 由名称派生。名称里不含 ASCII 字母数字时（例如纯中文），派生结果为空，**必须用名称哈希兜底**，否则不同名称会塌成同一个 ID 并静默覆盖（2026-12-13 修正）。

**调度约束**：单轮探测对所有线路串行或小并发执行，单条超时必须有上限，不得让一条挂死线路拖垮整轮；单轮总耗时有上限，超过则终止本轮并记录降级原因。探测不修改线路的 `configStatus`、`publicVisible`、`primary` 等人工配置字段，也不写入审计（自动探测不是人工操作），但必须在 `server_status_snapshots` 留下可追溯记录。手动刷新（`POST /admin/sources/{sourceId}/refresh`）与自动探测互不影响，手动刷新仍然写审计和 `refresh_records`。

后台线路接口包括 `GET /admin/lines`、`POST /admin/lines`、`PATCH /admin/lines/{lineId}`、`PATCH /admin/lines/{lineId}/disable` 和 `PATCH /admin/lines/{lineId}/enable`。`GET /admin/lines` 支持 `page`、`pageSize`、`keyword`、`configStatus`、`currentStatus`、`publicVisible` 和 `sort`，`sort` 可为 `createdAt_desc`、`updatedAt_desc`、`sortOrder_asc` 和 `name_asc`。后台线路字段包括公开线路字段以及 `checkTarget`、`configStatus`、`currentStatus`、`publicVisible`、`primary`、`adminNote`、`createdBy`、`updatedBy`、`createdAt` 和 `updatedAt`。

`POST /admin/lines` 请求字段包括 `name`、`entryAddress`、`checkTarget`、`description`、`publicVisible`、`primary`、`sortOrder`、`adminNote`、`reason` 和 `idempotencyKey`，成功返回 `201`，默认 `configStatus=ENABLED`、`currentStatus=UNKNOWN`，记录 `SERVER_STATUS_LINE_CREATED`。未归档线路 `entryAddress` 冲突返回 `409/43511`。`PATCH /admin/lines/{lineId}` 允许修改 `name`、`entryAddress`、`checkTarget`、`description`、`publicVisible`、`primary`、`sortOrder` 和 `adminNote`，必须带 `reason`，成功记录 `SERVER_STATUS_LINE_UPDATED`。**本段列出的每个字段都必须在实现里真正落库**：曾出现 `primary`、`adminNote` 只写在文档、代码未处理，接口返回 `200 success` 而实际未变更（2026-12-13 修正，见 `ServerStatusPatchFieldCoverageTest`）。线路不存在返回 `404/43501`，终态或非法流转返回 `409/43510`。禁用和启用接口成功分别记录 `SERVER_STATUS_LINE_DISABLED` 和 `SERVER_STATUS_LINE_ENABLED`。

后台故障接口包括 `GET /admin/outages`、`POST /admin/outages`、`PATCH /admin/outages/{outageId}`、`PATCH /admin/outages/{outageId}/acknowledge`、`PATCH /admin/outages/{outageId}/resolve` 和 `PATCH /admin/outages/{outageId}/archive`。`GET /admin/outages` 支持 `page`、`pageSize`、`keyword`、`status`、`severity`、`instanceId`、`lineId` 和 `sort`，`sort` 可为 `startedAt_desc`、`updatedAt_desc` 和 `resolvedAt_desc`。后台故障字段包括公开故障字段以及 `instanceId`、`lineId`、`internalReason`、`adminNote`、`createdBy`、`updatedBy`、`acknowledgedBy`、`resolvedBy`、`archivedBy`、`acknowledgedAt`、`archivedAt` 和 `createdAt`。

`POST /admin/outages` 请求字段包括 `title`、`publicMessage`、`severity`、`instanceId`、`lineId`、`startedAt`、`internalReason`、`adminNote`、`publicVisible`、`reason` 和 `idempotencyKey`，成功返回 `201`，初始状态为 `OPEN`，记录 `SERVER_STATUS_OUTAGE_CREATED`。实例不存在返回 `404/43500`，线路不存在返回 `404/43501`。`PATCH /admin/outages/{outageId}` 允许修改 `publicMessage`、`internalReason`、`adminNote`、`instanceId`、`lineId` 和 `publicVisible`，必须带 `reason`，成功记录 `SERVER_STATUS_OUTAGE_UPDATED`。确认、解决和归档接口必须带 `reason`；解决接口可带 `resolvedAt` 和 `publicMessage`，`resolvedAt` 不能早于 `startedAt`；成功分别记录 `SERVER_STATUS_OUTAGE_ACKNOWLEDGED`、`SERVER_STATUS_OUTAGE_RESOLVED` 和 `SERVER_STATUS_OUTAGE_ARCHIVED`。故障不存在返回 `404/43504`，非法状态流转返回 `409/43510`。

审计接口为 `GET /admin/audit-logs`，支持 `page`、`pageSize`、`targetType`、`targetId`、`action`、`actorUserId`、`result`、`from`、`to` 和 `sort`，`sort` 可为 `createdAt_desc` 和 `createdAt_asc`。审计字段至少包括 `id`、`requestId`、`actorUserId`、`actorRole`、`actorPermissions`、`sourceIp`、`targetType`、`targetId`、`action`、`riskLevel`、`reason`、`paramsSummary`、`beforeState`、`afterState`、`result`、`failureReason` 和 `createdAt`。审计记录不得泄露 `Authorization`、Cookie、token、`idempotencyKey`、来源目标中的凭据、后台备注中的敏感片段或节点运维参数。审计写入失败必须阻断对应写操作并返回 `500/51501`。

`GET /admin/ops/summary` 返回 `service`、`storageMode`、`collectorMode`、`authMode`、`sourcesTotal`、`instancesTotal`、`linesTotal`、`snapshotsTotal`、`outagesTotal`、`auditsTotal`、`lastSnapshotAt`、`lastAuditAt`、`warnings`、`postgresTablesReady` 和 `persistenceGaps`。该接口不得包含 `target`、`checkTarget`、`adminNote`、`internalReason`、token、节点凭据或真实服务器操作入口。当前 PostgreSQL 前置闭环完成后 `storageMode` 可返回 `POSTGRESQL_WITH_IN_MEMORY_RESPONSE_MODEL`，旧内存契约测试仍可在无 JDBC 环境下返回 `IN_MEMORY`。

写接口幂等使用请求体内 `idempotencyKey`。同一操作者、同一作用域、同一幂等键和同一请求指纹必须返回原结果；同键不同指纹返回 `409/43002`。当前必须覆盖来源创建和来源刷新的幂等重放与冲突，线路创建和故障创建按同一规则落库。请求字段顺序不同但语义相同时应视为同一指纹。幂等记录作用域固定为 `server-status.source.create`、`server-status.source.refresh`、`server-status.line.create` 和 `server-status.outage.create`。

错误码保持现有语义：字段校验失败返回 `400/40001`，分页非法返回 `400/40002`，排序非法返回 `400/40003`，未登录返回 `401/41000`，会话无效返回 `401/41001`，token 格式错误返回 `401/41003`，角色不足返回 `403/42001`，普通冲突返回 `409/43001`，幂等冲突返回 `409/43002`，实例不存在或不可公开返回 `404/43500`，线路不存在或不可公开返回 `404/43501`，来源不存在返回 `404/43502`，快照不存在返回 `404/43503`，故障不存在返回 `404/43504`，终态或状态流转冲突返回 `409/43510`，来源、线路或唯一字段冲突返回 `409/43511`，刷新并发或冷却冲突返回 `409/43512`，auth 依赖不可用、超时或结构不兼容分别返回 `502/46500`、`504/46501` 和 `502/46502`，采集器不可用、超时或结构不兼容分别返回 `502/46510`、`504/46511` 和 `502/46512`，模块内部错误返回 `500/51500`，审计写入失败返回 `500/51501`，快照写入失败返回 `500/51502`。

PostgreSQL 是 `server-status` 正式持久化验收依据。成功写接口必须经 `SpringBootTest` 的 `RANDOM_PORT` 通过真实 HTTP 请求进入后端，覆盖请求接收、认证上下文解析、业务校验、内存响应模型更新、PostgreSQL 写入和响应返回。每个成功写接口必须用独立 SQL 查询验证 `server_status_sources`、`server_status_lines`、`server_status_snapshots`、`server_status_outages` 或 `server_status_refresh_records` 对应业务表，以及 `app_audit_logs` 和 `app_request_logs`；带 `idempotencyKey` 的接口还必须验证 `app_idempotency_records`。业务表写入、审计、幂等记录和请求日志必须在同一事务内提交，并在测试日志输出 `SQL evidence`。H2 只保留为旧 request database flow evidence，不作为 `server-status` 正式持久化验收依据。

## resource 模块接口

`resource` 由 `business-core` 承载，路径前缀为 `/api/v1/resources`，负责玩家资源下载、资源分类、版本、Cloudreve 分享链接、下载权限、资源状态、下载记录和资源审计。公开读取接口不要求登录；需要下载 `AUTHENTICATED`、`MEMBER_ONLY` 或 `ADMIN_ONLY` 可见资源时分别要求登录、成员档案状态为 `ACTIVE` 或 `INACTIVE`、以及 `ADMIN` 或 `OWNER`；后台读取接口要求 `HELPER`、`ADMIN` 或 `OWNER`；后台写接口、审计读取和运维摘要要求 `ADMIN` 或 `OWNER`。`resource` 只能使用认证上下文、profile 成员快照、notification 投递摘要和 Cloudreve 分享快照，不得直接读取 auth、profile、notification、content、server-status、ops-control 或节点守护进程数据库，不得执行后台服务器文件管理、终端命令、容器操作或真实节点控制。

资源类型包括 `CLIENT_PACK`、`RESOURCE_PACK`、`SHADER_PACK`、`MAP_FILE`、`RULE_DOCUMENT`、`ACTIVITY_RESOURCE`、`GUIDE_ATTACHMENT` 和 `OTHER`。资源可见性包括 `PUBLIC`、`AUTHENTICATED`、`MEMBER_ONLY` 和 `ADMIN_ONLY`。资源状态包括 `DRAFT`、`PENDING_REVIEW`、`APPROVED`、`REJECTED`、`NEEDS_CHANGES`、`PUBLISHED`、`OFFLINE`、`ARCHIVED` 和 `DELETED`。版本状态包括 `ENABLED`、`DISABLED` 和 `ARCHIVED`。下载入口状态包括 `ACTIVE`、`DISABLED`、`EXPIRED` 和 `UNAVAILABLE`。下载 provider 包括 `CLOUDREVE_SHARE` 和 `EXTERNAL_URL`。Cloudreve 降级模式包括正常、可用旧快照、不可用和超时；可用旧快照时响应返回 `degraded=true`、`stale=true` 和 `degradeReasons`，不可用或超时分别返回依赖错误。

资源状态流转规则为：`DRAFT`、`REJECTED` 和 `NEEDS_CHANGES` 可提交为 `PENDING_REVIEW`；`PENDING_REVIEW` 可转 `APPROVED`、`REJECTED` 或 `NEEDS_CHANGES`；`APPROVED` 和 `OFFLINE` 可发布为 `PUBLISHED`；`PUBLISHED` 可转 `OFFLINE`；`DRAFT`、`REJECTED`、`NEEDS_CHANGES` 和 `OFFLINE` 可转 `ARCHIVED` 或 `DELETED`；`ARCHIVED` 和 `DELETED` 为终态。重复提交审核、重复审核同一结果、重复发布、重复下线、重复归档或重复删除在状态已满足时返回当前状态，不得破坏已有响应格式。发布必须存在至少一个 `ENABLED` 且下载入口 `ACTIVE` 的版本，否则返回状态冲突。

公开接口包括 `GET /`、`GET /{resourceId}`、`GET /by-slug/{slug}`、`GET /categories`、`GET /{resourceId}/versions` 和 `POST /{resourceId}/versions/{versionId}/download`。`GET /` 支持 `page`、`pageSize`、`keyword`、`type`、`categoryId`、`visibility`、`tag`、`minecraftVersion` 和 `sort`，`sort` 可为 `publishedAt_desc`、`updatedAt_desc`、`title_asc` 和 `downloadUpdatedAt_desc`，只返回 `PUBLISHED`、未超出可见时间窗口且非 `ADMIN_ONLY` 的资源。公开资源列表字段包括 `resourceId`、`slug`、`type`、`title`、`summary`、`coverUrl`、`visibility`、`category`、`tags`、`latestVersion`、`downloadAvailable`、`downloads`、`degraded`、`degradeReasons`、`publishedAt` 和 `updatedAt`。`downloads` 是该资源累计成功下载次数，由 `resource_download_records` 按 `resourceId` 聚合后一次查出（不逐条 count）；没有下载记录时为 `0`，前端据此决定是否显示「↓ N」。公开详情同样返回该字段。公开详情额外返回 `description`、`visibleFrom`、`visibleUntil`、`maintainerSnapshot`、公开版本列表和 `createdAt`。资源不存在、草稿、下线、归档、删除、隐藏或后台专用时返回 `404/43600`。公开响应不得包含 `adminNote`、`reviewOpinion`、`idempotencyKey`、`downloadUrl`、`sharePassword`、`internalPath`、节点凭据或运维命令字段。

`GET /categories` 支持 `type`，只返回启用且未归档分类。分类字段包括 `categoryId`、`name`、`slug`、`description`、`icon`、`sortOrder`、`enabled`、`archived`、`createdAt`、`updatedAt` 和 `archivedAt`。`GET /{resourceId}/versions` 只返回公开资源下 `ENABLED`、未归档且存在下载入口的版本，字段包括 `versionId`、`versionName`、`title`、`changelog`、`minecraftVersions`、`loader`、`fileSizeBytes`、`checksumSha256`、`releasedAt`、`downloadEntryId`、`downloadAvailable` 和 `createdAt`。版本不存在返回 `404/43602`，下载入口不存在返回 `404/43603`。

`POST /{resourceId}/versions/{versionId}/download` 请求字段包括 `downloadEntryId`、`clientLabel` 和 `idempotencyKey`。成功返回下载票据字段 `ticketId`、`resourceId`、`versionId`、`downloadEntryId`、`provider`、`downloadUrl`、`expiresAt`、`degraded`、`stale`、`degradeReasons`、`maskedPasswordRequired` 和 `createdAt`，并写入 `RESOURCE_DOWNLOADED` 审计和下载记录。公开资源可匿名下载；`AUTHENTICATED` 资源要求登录；`MEMBER_ONLY` 资源要求 profile 成员状态为 `ACTIVE` 或 `INACTIVE`；`ADMIN_ONLY` 资源要求 `ADMIN` 或 `OWNER`。版本非 `ENABLED` 返回 `409/43610`，下载入口非 `ACTIVE` 返回 `409/43613`，Cloudreve 不可用或超时分别返回 `502/46630` 和 `504/46631`。下载票据不得返回分享密码、内部路径、原始 token 或 Cloudreve 管理凭据。

后台资源接口包括 `GET /admin/items`、`GET /admin/items/{resourceId}`、`POST /admin/items`、`PATCH /admin/items/{resourceId}`、`PATCH /admin/items/{resourceId}/submit-review`、`PATCH /admin/items/{resourceId}/approve`、`PATCH /admin/items/{resourceId}/reject`、`PATCH /admin/items/{resourceId}/request-changes`、`PATCH /admin/items/{resourceId}/publish`、`PATCH /admin/items/{resourceId}/offline`、`PATCH /admin/items/{resourceId}/archive` 和 `PATCH /admin/items/{resourceId}/delete`。`GET /admin/items` 支持 `page`、`pageSize`、`keyword`、`status`、`type`、`visibility`、`categoryId`、`tag`、`maintainerMemberId` 和 `sort`，`sort` 可为 `createdAt_desc`、`updatedAt_desc`、`publishedAt_desc` 和 `title_asc`。后台资源详情字段包括公开字段以及 `status`、完整 `description`、`adminNote`、`reviewOpinion`、`notificationStatus`、`submittedAt`、`reviewedAt`、`visibleFrom`、`visibleUntil`、`createdBy`、`updatedBy`、`createdAt`、`updatedAt`、`deletedAt` 和后台版本列表。

`POST /admin/items` 请求字段包括 `type`、`visibility`、`slug`、`title`、`summary`、`description`、`coverUrl`、`categoryId`、`tags`、`maintainerMemberId`、`visibleFrom`、`visibleUntil`、`adminNote`、`reason` 和 `idempotencyKey`，成功返回 `201` 和后台资源详情，初始状态为 `DRAFT`，记录 `RESOURCE_CREATED`。`PATCH /admin/items/{resourceId}` 允许修改 `type`、`visibility`、`slug`、`title`、`summary`、`description`、`coverUrl`、`categoryId`、`tags`、`maintainerMemberId`、`visibleFrom`、`visibleUntil` 和 `adminNote`，必须带 `reason`，成功记录 `RESOURCE_UPDATED`。资源 slug 冲突返回 `409/43611`，分类不存在返回 `404/43601`，profile 依赖不可用、超时或结构不兼容分别返回 `502/46610`、`504/46611` 和 `502/46612`，终态资源修改返回 `409/43610`。

审核和发布接口都必须带 `reason`。`PATCH /admin/items/{resourceId}/submit-review` 写入 `RESOURCE_SUBMIT_REVIEW`；`PATCH /admin/items/{resourceId}/approve`、`PATCH /admin/items/{resourceId}/reject` 和 `PATCH /admin/items/{resourceId}/request-changes` 请求字段包括 `reviewOpinion` 和 `reason`，成功分别写入 `RESOURCE_APPROVE`、`RESOURCE_REJECT` 和 `RESOURCE_REQUEST_CHANGES`。拒绝和要求修改依赖 notification 必需投递，notification 不可用或超时分别返回 `502/46620` 和 `504/46621`，不得完成状态流转。`PATCH /admin/items/{resourceId}/publish` 成功写入 `RESOURCE_PUBLISH`，并设置 `publishedAt`；通知失败只写入 `notificationStatus=FAILED` 降级摘要，不阻断发布。`PATCH /admin/items/{resourceId}/offline`、`PATCH /admin/items/{resourceId}/archive` 和 `PATCH /admin/items/{resourceId}/delete` 分别写入 `RESOURCE_OFFLINE`、`RESOURCE_ARCHIVE` 和 `RESOURCE_DELETE`。资源不存在返回 `404/43600`，非法状态流转返回 `409/43610`，发布条件不足返回 `409/43614`。

后台版本接口包括 `GET /admin/items/{resourceId}/versions`、`POST /admin/items/{resourceId}/versions`、`PATCH /admin/items/{resourceId}/versions/{versionId}`、`PATCH /admin/items/{resourceId}/versions/{versionId}/disable` 和 `PATCH /admin/items/{resourceId}/versions/{versionId}/enable`。后台版本字段包括 `versionId`、`resourceId`、`status`、`versionName`、`title`、`changelog`、`minecraftVersions`、`loader`、`fileSizeBytes`、`checksumSha256`、`releasedAt`、`downloadEntry`、`createdBy`、`updatedBy`、`createdAt` 和 `updatedAt`。下载入口字段包括 `downloadEntryId`、`provider`、`status`、`displayName`、`shareSnapshot`、`lastCheckedAt`、`expiresAt` 和后台 `adminNote`；后台响应不得包含分享密码、内部路径或 Cloudreve 管理 token。

`POST /admin/items/{resourceId}/versions` 请求字段包括 `versionName`、`title`、`changelog`、`minecraftVersions`、`loader`、`fileSizeBytes`、`checksumSha256`、`downloadEntry`、`releasedAt`、`reason` 和 `idempotencyKey`，成功返回 `201`，默认版本状态为 `ENABLED`，记录 `RESOURCE_VERSION_CREATED`。`downloadEntry` 字段包括 `provider`、`displayName`、`shareUrl` 或 `url`、`status`、`expiresAt` 和 `adminNote`。`PATCH /admin/items/{resourceId}/versions/{versionId}` 允许修改版本基础字段和下载入口，必须带 `reason`，成功记录 `RESOURCE_VERSION_UPDATED`。禁用和启用接口必须带 `reason`，成功分别记录 `RESOURCE_VERSION_DISABLED` 和 `RESOURCE_VERSION_ENABLED`；启用时必须存在 `ACTIVE` 下载入口。版本名冲突返回 `409/43611`，版本状态冲突返回 `409/43610`，下载入口不可用返回 `409/43613`。

后台分类接口包括 `GET /admin/categories`、`POST /admin/categories`、`PATCH /admin/categories/{categoryId}` 和 `PATCH /admin/categories/{categoryId}/archive`。`GET /admin/categories` 支持 `includeArchived`、`enabled` 和 `keyword`。`POST /admin/categories` 请求字段包括 `name`、`slug`、`description`、`icon`、`sortOrder`、`enabled`、`reason` 和 `idempotencyKey`，成功返回 `201` 并记录 `RESOURCE_CATEGORY_CREATED`。`PATCH /admin/categories/{categoryId}` 允许修改 `name`、`slug`、`description`、`icon`、`sortOrder` 和 `enabled`，必须带 `reason`，成功记录 `RESOURCE_CATEGORY_UPDATED`。`PATCH /admin/categories/{categoryId}/archive` 必须带 `reason`，成功记录 `RESOURCE_CATEGORY_ARCHIVED`；仍被非归档非删除资源使用的分类不能归档，返回 `409/43615`。分类不存在返回 `404/43601`，名称或 slug 冲突返回 `409/43611`。

审计接口为 `GET /admin/items/{resourceId}/audit-logs`，支持 `page`、`pageSize`、`action`、`from`、`to` 和 `sort`，`sort` 可为 `createdAt_desc` 和 `createdAt_asc`。审计字段至少包括 `id`、`requestId`、`actorUserId`、`actorRole`、`actorPermissions`、`sourceIp`、`targetType`、`targetId`、`action`、`riskLevel`、`reason`、`paramsSummary`、`beforeState`、`afterState`、`result`、`failureReason` 和 `createdAt`。审计记录不得泄露 `Authorization`、Cookie、token、`idempotencyKey`、下载票据、完整下载地址中的敏感参数、分享密码、Cloudreve 管理凭据、后台私有备注中的敏感片段、内部路径或节点运维参数。审计写入失败必须阻断对应写操作并返回 `500/51601`。

`GET /admin/ops/summary` 返回 `service`、`storageMode`、`authMode`、`profileMode`、`notificationMode`、`cloudreveMode`、`resourcesTotal`、`publishedResourcesTotal`、`versionsTotal`、`categoriesTotal`、`downloadEntriesTotal`、`downloadRecordsTotal`、`auditsTotal`、`idempotencyRecordsTotal`、`lastAuditAt`、`lastDownloadAt`、`warnings`、`postgresTablesReady` 和 `productionGaps`。该接口不得包含下载 URL、分享密码、token、内部路径、后台备注、节点凭据、真实文件管理入口或运维命令。当前 PostgreSQL 前置闭环完成后 `storageMode` 可返回 `POSTGRESQL_WITH_IN_MEMORY_RESPONSE_MODEL`，旧内存契约测试仍可在无 JDBC 环境下返回 `IN_MEMORY`。

写接口幂等使用请求体内 `idempotencyKey`。同一操作者、同一作用域、同一幂等键和同一请求指纹必须返回原结果；同键不同指纹返回 `409/43612`。当前必须覆盖资源创建、版本创建、分类创建和下载票据创建的幂等重放与冲突；资源修改、状态流转、版本修改、版本启用禁用、分类修改和分类归档按同一规则落库。请求字段顺序不同但语义相同时应视为同一指纹。幂等记录作用域固定为 `resource.item.create`、`resource.version.create`、`resource.category.create` 和 `resource.download.create`。

错误码保持现有语义：字段校验失败返回 `400/40001`，分页非法返回 `400/40002`，排序非法返回 `400/40003`，未登录返回 `401/41000`，会话无效返回 `401/41001`，token 格式错误返回 `401/41003`，角色不足返回 `403/42001`，普通冲突返回 `409/43001`，通用幂等冲突保留 `409/43002`，resource 当前幂等冲突返回 `409/43612`，资源不存在或不可公开返回 `404/43600`，分类不存在返回 `404/43601`，版本不存在返回 `404/43602`，下载入口不存在返回 `404/43603`，资源或版本状态冲突返回 `409/43610`，slug、分类或版本名冲突返回 `409/43611`，下载入口不可用返回 `409/43613`，发布条件不足返回 `409/43614`，分类使用中返回 `409/43615`，auth 依赖不可用、超时或结构不兼容分别返回 `502/46600`、`504/46601` 和 `502/46602`，profile 依赖不可用、超时或结构不兼容分别返回 `502/46610`、`504/46611` 和 `502/46612`，notification 必需投递不可用或超时分别返回 `502/46620` 和 `504/46621`，Cloudreve 不可用或超时分别返回 `502/46630` 和 `504/46631`，模块内部错误返回 `500/51600`，审计写入失败返回 `500/51601`，下载记录写入失败返回 `500/51602`。

PostgreSQL 是 `resource` 正式持久化验收依据。成功写接口必须经 `SpringBootTest` 的 `RANDOM_PORT` 通过真实 HTTP 请求进入后端，覆盖请求接收、认证上下文解析、业务校验、内存响应模型更新、PostgreSQL 写入和响应返回。每个成功写接口必须用独立 SQL 查询验证 `resource_items`、`resource_versions`、`resource_categories`、`resource_download_entries` 或 `resource_download_records` 对应业务表，以及 `app_audit_logs` 和 `app_request_logs`；带 `idempotencyKey` 的接口还必须验证 `app_idempotency_records`。业务表写入、审计、幂等记录和请求日志必须在同一事务内提交，审计、幂等或请求日志写入失败必须阻断对应写操作，并在测试日志输出 `SQL evidence`。H2 只保留为旧 request database flow evidence，不作为 `resource` 正式持久化验收依据。

**持久化回读的列集不变量（必须遵守）**：`resource` 的写路径是 `replaceRows`（DELETE 全表 + 重插），而重插的值来自内存 Map。因此 `ResourcePersistence.loadAll()` 的 SELECT 列集 **必须覆盖 `insertItem` / `insertCategory` / `insertVersion` / `insertDownloadEntry` 写入的全部业务列**。少读一列，该列就会在下一次任何业务写时被静默洗成 `null`——不报错、不返回 500，只是数据丢失；且洗成 `null` 后再也恢复不了，只能手工 UPDATE 库。

这条不是理论风险：2026-12-14 曾漏读 `resource_items` 的 7 列（`maintainer_snapshot`、`submitted_at`、`reviewed_at`、`published_at`、`visible_from`、`visible_until`、`deleted_at`），后果是 `isPublicVisible()` 的两个可见窗口判断因值为 `null` 而短路，**设了「未来可见」和「已过期」的资源照常出现在公开列表里**（用户可见的泄漏），同时 `publishedAt` 全为 `null` 使公开列表排序退化成 id 顺序。`resource_categories.archived_at` 与 `resource_download_entries` 的 `last_checked_at` / `expires_at` 属同一类缺口，已一并补齐。

验收口径：**不能靠「写 → 读」**（不重启时内存里是对的，测试会假绿）。必须断言 `loadAll()` 读回的字段集包含上述全部列（`containsKey` 而非「非空」——部分列当前在内存里没有写入点、值恒为 `null`，但漏读它们会埋下同一个坑），并对内存里确有值的列断言原样读回；再加一条行为断言：可见窗口外的资源在一次全表重写 + `bootstrap()` 重启读回之后，仍然不得出现在公开列表。回归测试见 `ResourceReloadColumnCoverageIntegrationTest`。

`row_to_json()` 拼出的 `timestamptz` 是 `+00:00` 形式，而其余时间列走 `Instant` 输出 `Z`；内存里只允许存在一种时间格式，读回时必须统一归一（`normalizeIso`）。

## admin 模块接口

`admin` 由 `business-core` 承载，路径前缀为 `/api/v1/admin`，负责后台聚合入口、模块索引、待办队列、指标聚合、审计索引、运营配置、布局配置和后台运维摘要。`admin` 不吞掉业务模块职责，不代理业务模块写操作，不提供 `/api/v1/admin/users`、`/api/v1/admin/resources`、文件管理、终端、容器、节点注册或真实服务器操作接口。后台聚合读取接口要求 `HELPER`、`ADMIN` 或 `OWNER`；审计、配置和运维摘要接口要求 `ADMIN` 或 `OWNER`；高影响配置读取或写入只允许 `OWNER`。`admin` 只能使用认证上下文和现有聚合快照，不得直接读取 auth、profile、notification、content、server-status、resource、ops-control 或节点守护进程业务表。JDBC 可用时 PostgreSQL 是 `admin` 自有数据的权威来源，`admin_settings`、`admin_layouts`、`admin_module_indexes`、`admin_todo_indexes`、`admin_metric_snapshots`、`admin_audit_indexes` 和 `admin_setting_change_records` 保存后台配置、布局、索引和快照；这些索引和快照不等于源模块主数据。

模块状态包括 `AVAILABLE`、`DEGRADED`、`UNAVAILABLE`、`NOT_IMPLEMENTED` 和 `DISABLED`。待办类型包括 `REVIEW`、`CONFIG`、`FAILURE`、`HEALTH`、`SECURITY` 和 `FOLLOW_UP`；待办严重级别包括 `LOW`、`MEDIUM`、`HIGH` 和 `CRITICAL`；待办状态包括 `OPEN`、`READ_ONLY`、`SOURCE_UNAVAILABLE` 和 `STALE`。审计风险级别包括 `LOW`、`MEDIUM` 和 `HIGH`，审计结果包括 `SUCCESS` 和 `FAILED`。设置 scope 包括 `GLOBAL`、`MODULE`、`DASHBOARD`、`NAVIGATION` 和 `AUDIT`；设置 valueType 包括 `STRING`、`INTEGER`、`BOOLEAN`、`JSON` 和 `SECRET`。布局字段包括 `dashboardCards`、`navigationModuleOrder`、`hiddenModules` 和 `quickActions`，其中 `dashboardCards` 只接受 `todos`、`metrics` 和 `health`，模块列表字段只接受正式模块 key，`quickActions.targetRoute` 只能指向已实现且当前操作者可访问的后台前端路由，不能指向 `/api`、外部 URL、终端、文件、容器、节点、任务、审批或实时日志入口。

`GET /overview` 返回后台总览，支持 `includeDisabled`、`moduleLimit`、`todoLimit` 和 `auditLimit`。`includeDisabled=true` 只允许 `OWNER`，`moduleLimit` 范围为 `1-50`，`todoLimit` 和 `auditLimit` 范围为 `0-50`。响应字段包括 `modules`、`todoSummary`、`metrics`、`recentAudits`、`degradedModules`、`notImplementedModules`、`externalExecutorStatus`、`platformDependencies` 和 `generatedAt`。`HELPER` 只能看到自己有角色和能力访问的模块，不返回配置和审计管理入口。来源模块降级时，总览保留可用聚合结果，并在 `degradedModules`、模块 `health` 和相关待办中给出降级摘要，不返回源模块私有数据。JDBC 可用时，总览从 `admin_module_indexes`、`admin_todo_indexes`、`admin_metric_snapshots` 和 `admin_audit_indexes` 读取 admin 已保存的模块、待办、指标和审计索引，再按当前认证上下文裁剪。

`GET /modules` 返回模块索引，支持 `includeDisabled`、`includeNotImplemented`、`status`、`keyword` 和 `sort`。`sort` 可为 `sortOrder_asc`、`moduleKey_asc` 和 `updatedAt_desc`。响应字段包括 `moduleKey`、`name`、`description`、`status`、`implemented`、`enabled`、`requiredRoles`、`requiredPermissions`、`frontendRoute`、`targetApiBase`、`sortOrder`、`badgeCount`、`capabilities`、`health` 和 `updatedAt`。`GET /modules/{moduleKey}` 返回单个模块详情；非法模块 key 返回 `400/40001`，模块不存在返回 `404/43700`，模块被隐藏且操作者不是 `OWNER` 时返回 `409/43713`，缺少能力点返回 `403/42002`。模块索引只暴露后台入口和源模块正式 API base，不暴露业务写代理、节点注册、终端、容器或文件管理接口。JDBC 可用时，模块索引从 `admin_module_indexes` 读取，再补齐当前请求的权限裁剪、能力列表和健康降级摘要。

`GET /todos` 返回待办队列，支持 `page`、`pageSize`、`sourceModule`、`type`、`severity`、`status`、`keyword` 和 `sort`。`sort` 可为 `severity_desc`、`updatedAt_desc`、`createdAt_desc` 和 `sourceModule_asc`。响应字段包括 `todoId`、`sourceModule`、`sourceType`、`sourceId`、`type`、`severity`、`status`、`title`、`summary`、`targetRoute`、`targetApi`、`readOnly`、`createdAt`、`updatedAt` 和 `indexedAt`。`GET /todos/{todoId}` 返回待办详情并额外包含 `context`。待办只作为只读聚合索引，处理动作必须进入源模块正式接口；待办不存在返回 `404/43701`。JDBC 可用时，基础待办队列从 `admin_todo_indexes` 读取，当前请求中的源模块降级待办可以作为运行态只读补充返回。

`GET /metrics/summary` 返回指标聚合，支持 `sourceModule` 和 `includeDegraded`。响应字段包括 `metricKey`、`label`、`sourceModule`、`value`、`unit`、`trend`、`targetRoute`、`degraded` 和 `updatedAt`。源模块降级且 `includeDegraded=true` 时返回降级指标，`value=0` 只代表当前聚合值不可用，不代表源模块真实业务数量为零；`includeDegraded=false` 时过滤降级指标。非法来源模块返回 `400/40001`。JDBC 可用时，指标基础数据从 `admin_metric_snapshots` 读取，当前请求中的降级状态可以覆盖对应快照的 `degraded` 和 `value` 表达。

`GET /audit-logs` 返回后台审计索引，要求 `ADMIN` 或 `OWNER`，支持 `page`、`pageSize`、`sourceModule`、`actorUserId`、`action`、`result`、`riskLevel`、`targetType`、`targetId`、`from`、`to` 和 `sort`。`sort` 可为 `createdAt_desc` 和 `createdAt_asc`。响应字段包括 `id`、`sourceModule`、`sourceAuditId`、`requestId`、`actorUserId`、`actorDisplayName`、`actorRole`、`targetType`、`targetId`、`action`、`riskLevel`、`result`、`reasonSummary`、`failureReason`、`targetRoute`、`indexedAt` 和 `createdAt`。审计索引不得泄露 Authorization、Cookie、token、Cloudreve 密码、节点凭据、内部文件路径、终端命令、完整敏感请求体或堆栈信息。JDBC 可用时，查询结果从 `admin_audit_indexes` 读取；PostgreSQL adapter 可把 `app_audit_logs` 中的公共审计证据同步为 `admin_audit_indexes`，查询结果继续保持现有响应结构。

`GET /settings` 返回运营配置和布局配置，要求 `ADMIN` 或 `OWNER`，支持 `scope` 和 `includeHighImpact`。`includeHighImpact=true` 只允许 `OWNER`。响应字段包括 `items`、`layout`、`modules` 和 `updatedAt`。设置项字段包括 `key`、`scope`、`valueType`、`value`、`description`、`sensitive`、`highImpact`、`updatedBy` 和 `updatedAt`。`updatedAt` 必须是该设置项最近一次真实修改时刻（`PATCH /settings` 命中该键时由服务端写入请求时刻，seed 项取索引写入时刻），顶层 `updatedAt` 为本次响应组装时刻；二者都不得返回固定的历史常量（如 `2026-05-22T12:00:00Z`）。`admin_settings.created_at` / `updated_at` 同样必须写真实时间，不得写死常量。敏感配置的 `value` 必须脱敏，响应不得包含真实 token、Authorization、Cookie、Cloudreve 密码、节点凭据、终端命令或内部文件路径。JDBC 可用时，设置项从 `admin_settings` 读取，布局从 `admin_layouts` 读取，模块列表从 `admin_module_indexes` 读取；已通过 `PATCH /settings` 写入 PostgreSQL 的值不得被下一次 seed 或上下文刷新覆盖。

`PATCH /settings` 修改后台运营配置和布局配置，要求 `ADMIN` 或 `OWNER`，高影响配置只允许 `OWNER`。请求字段包括 `items`、`layout`、`reason` 和 `idempotencyKey`。`items` 为设置项变更数组，每项包含 `key` 和 `value`；`layout` 可包含 `dashboardCards`、`navigationModuleOrder`、`hiddenModules` 和 `quickActions`；`reason` 必填且最长 `200`；`idempotencyKey` 必填，长度为 `8-80`。成功返回当前 `GET /settings` 同形响应，并包含 `idempotency.replayed=false`；同一操作者、固定作用域 `admin.settings.patch`、同一 `idempotencyKey` 和同一请求指纹重放时返回原响应并包含 `idempotency.replayed=true`，不得重复写业务表；同键不同请求指纹返回 `409/43712`，不得写入业务表、审计、幂等新记录或成功请求日志。字段校验、权限不足或高影响配置被 `ADMIN` 修改时不得写入 `admin_settings`、`admin_layouts`、`admin_audit_indexes`、`app_audit_logs` 或 `app_idempotency_records`。成功写入必须记录 `ADMIN_SETTINGS_UPDATED` 审计，重放可作为幂等读取返回，不产生重复业务变更。

`GET /ops/summary` 返回后台运维摘要，要求 `ADMIN` 或 `OWNER`。响应字段包括 `service`、`port`、`storageMode`、`authMode`、`moduleAdapterMode`、`testMode`、`modulesTotal`、`availableModulesTotal`、`degradedModulesTotal`、`notImplementedModulesTotal`、`todosIndexedTotal`、`auditIndexesTotal`、`settingsTotal`、`idempotencyRecordsTotal`、`lastAggregatedAt`、`externalExecutorStatus`、`productionGaps`、`moduleHealth`、`platformDependencies`、`postgresTablesReady` 和 `postgresCounts`。无 JDBC 环境下 `storageMode` 保持 `IN_MEMORY`；PostgreSQL adapter 可用且读路径由 PostgreSQL 驱动时返回 `POSTGRESQL_PRIMARY`。`postgresTablesReady` 至少报告 `admin_settings`、`admin_layouts`、`admin_module_indexes`、`admin_todo_indexes`、`admin_metric_snapshots`、`admin_audit_indexes`、`admin_setting_change_records`、`app_audit_logs`、`app_idempotency_records` 和 `app_request_logs` 的可用状态，`postgresCounts` 返回对应表计数摘要，并且 `modulesTotal`、`todosIndexedTotal`、`auditIndexesTotal`、`settingsTotal` 和 `idempotencyRecordsTotal` 在 JDBC 可用时以 PostgreSQL 计数为准。`lastAggregatedAt` 与 `moduleHealth[].lastCheckedAt` 必须是本次请求处理时刻（ISO-8601 UTC，带 `Z`）；聚合与模块状态都在请求内实时计算，没有后台定时采集任务，因此这两个字段不得返回固定的历史常量。`moduleHealth[].status` 每次请求按 `NOT_IMPLEMENTED` 与当前模块模式实时判定，不是索引里的静态快照。`moduleHealth[].latencyMs` 只有在存在真实上游适配器时才给实测毫秒值；当前各模块没有真实适配器，必须为 `null`，不得写死 `3` 之类的假数字。该接口不得返回下载 URL、分享密码、token、内部路径、后台私有备注、节点凭据、真实文件管理入口或运维命令。

**后台聚合读接口的响应形状（2026-12-02 补）。** 后台「待办中心」「模块状态」两页按下面的字段渲染，改后端时要同步：

- `GET /admin/todos`：`{ items, page, pageSize, total }`。`items[]` 含 `todoId`、`title`、`type`、`severity`（`CRITICAL` / `HIGH` / `MEDIUM` / `LOW`）、`sourceModule`、`sourceType`、`sourceId`、`summary`、`targetRoute`、`targetApi`、`readOnly`、`status`（当前一律 `READ_ONLY`）、`createdAt`、`updatedAt`。**`targetRoute` 可能指向前端并不存在的路径**（如 `/admin/alerting`、`/admin/auth`），消费方必须先判断可达性，不可达时回落到 `/admin/modules/{sourceModule}`，否则就是 404。
- `GET /admin/modules`：`{ items }`，**没有 `page` / `total`**。`items[]` 含 `moduleKey`、`name`、`description`、`status`、`implemented`、`enabled`、`requiredRoles`、`requiredPermissions`、`frontendRoute`、`targetApiBase`、`sortOrder`、`badgeCount`、`capabilities[]`、`health`、`updatedAt`。
- `GET /admin/modules/{moduleKey}`：与 `items[]` 单项同构。`health` 含 `port`、`status`、`service`、`authMode`、`degraded`、`latencyMs`、`storageMode`、`degradeReason`、`lastCheckedAt`、`productionGaps[]`。`storageMode=IN_MEMORY` 与 `productionGaps` 必须原样展示 —— 前端不得把「没落库」改写成「正常」。
- `capabilities[]` 含 `key`、`type`、`label`、`targetRoute`、`targetApi`、`requiredRoles`、`requiredPermissions`、`riskLevel`、`available`、`readOnly`。
- **时间戳验收口径（2026-12-02 补）**：`health.lastCheckedAt`、`lastAggregatedAt`、`generatedAt`、设置项 `updatedAt` 都必须是请求时刻的真实时间，断言方式为「与测试进程当前时间相差小于 1 分钟」；任何一处仍返回 `2026-05-22T12:00:00Z` 即视为未完成。`health.latencyMs` 当前必须为 `null`。

错误码保持现有语义：字段校验失败返回 `400/40001`，分页非法返回 `400/40002`，排序非法返回 `400/40003`，未登录返回 `401/41000`，会话无效返回 `401/41001`，角色不足返回 `403/42001`，能力点不足返回 `403/42002`，模块或设置不存在返回 `404/43700`，待办不存在返回 `404/43701`，不能隐藏全部已实现模块返回 `409/43710`，配置幂等冲突返回 `409/43712`，模块、快捷入口或布局目标不可用返回 `409/43713`，auth 上下文结构不兼容、不可用和超时分别返回 `502/46702`、`502/46703` 和 `504/46704`，生产模式测试 hook 被拒绝返回 `400/51735`，模块内部错误返回 `500/51700`，审计写入失败返回 `500/51701`，配置写入失败返回 `500/51702`。

PostgreSQL 是 `admin` 正式持久化和主读验收依据。成功写接口必须经 `SpringBootTest` 的 `RANDOM_PORT` 通过真实 HTTP 请求进入后端，不允许用 MockMvc 替代真实链路，不允许使用 `X-Test-Flow-Id`。测试必须覆盖 `PATCH /api/v1/admin/settings` 成功写入 `admin_settings`、`admin_layouts`、`admin_audit_indexes`、`app_audit_logs`、`app_request_logs` 和 `app_idempotency_records`；同一 `idempotencyKey` 同一请求指纹重放返回原响应并保持业务表不重复写；同一 `idempotencyKey` 不同请求指纹返回 `409/43712` 且变更不落业务表；`ADMIN` 修改高影响配置返回 `403/42001` 且不写业务表；`OWNER` 修改高影响配置成功写 PostgreSQL；`GET /settings` 在 JDBC 可用时从 `admin_settings` 和 `admin_layouts` 读取当前值；`GET /audit-logs` 从 `admin_audit_indexes` 或公共审计同步证据读取设置更新；`GET /modules`、`GET /todos`、`GET /metrics/summary` 和 `GET /overview` 分别从 PostgreSQL 模块索引、待办索引、指标快照和审计索引组装响应；`GET /ops/summary` 在 PostgreSQL adapter 可用且主读生效时返回 `POSTGRESQL_PRIMARY`，并给出表就绪和准确计数摘要；seed 或上下文刷新不得覆盖已由 `PATCH /settings` 写入 PostgreSQL 的设置和布局。每个成功写接口必须验证 `app_request_logs`；每个带 `idempotencyKey` 的成功写接口必须验证 `app_idempotency_records`。`admin` 业务表写入、公共审计、幂等记录和请求日志必须在同一事务内提交，审计、幂等或请求日志写入失败必须阻断写操作，幂等冲突必须回滚业务变更，并在测试日志输出 `SQL evidence`。H2 只保留为旧 request database flow evidence，不作为 `admin` 正式持久化或主读验收依据。

## onboarding 模块接口

`onboarding` 由 `admission-core` 承载，路径前缀为 `/api/v1/onboarding`，负责新玩家入服流程状态、步骤进度、规则确认、方向选择、后台阻断、后台重置和考试交接快照。它只保存入服流程状态，不判定考试分数，不写白名单结果，不创建成员档案。`onboarding` 只能使用认证上下文、可信网关身份头、profile 成员状态快照、content 规则版本快照和 notification 投递结果快照，不得直接读取或修改 auth、profile、content、exam、whitelist、attendance 或 notification 数据库。

认证要求为：当前用户接口要求 `Authorization: Bearer <token>` 或可信网关身份头；后台列表、详情和审计读取要求 `HELPER`、`ADMIN` 或 `OWNER`，其中考试交接、重置、阻断、解除阻断、审计和运维摘要要求 `ADMIN` 或 `OWNER`。写接口必须带 `idempotencyKey`，长度 `8-80`；后台写接口还必须带 `reason`，最长 `200`。幂等作用域固定为 `onboarding.start`、`onboarding.profile-confirm`、`onboarding.rules-confirm`、`onboarding.direction`、`onboarding.advance`、`onboarding.reset`、`onboarding.block` 和 `onboarding.unblock`。同一操作者、同一作用域、同一幂等键和同一请求指纹返回原响应并标记重放；同键不同指纹返回 `409/43817`，不得写业务表、公共审计、幂等新记录或成功请求日志。

流程状态包括 `NOT_STARTED`、`IN_PROGRESS`、`BLOCKED`、`READY_FOR_EXAM`、`WAITING_EXAM`、`READY_FOR_WHITELIST`、`WAITING_WHITELIST`、`COMPLETED` 和 `CANCELLED`。步骤 key 包括 `ACCOUNT_READY`、`MINECRAFT_BOUND`、`PROFILE_CONFIRMED`、`RULES_CONFIRMED`、`DIRECTION_SELECTED`、`EXAM_READY` 和 `WHITELIST_READY`。审核方向包括 `REDSTONE`、`LATE_GAME`、`BUILDING` 和 `GENERAL`。状态流转规则为：未开始用户可通过 start 进入 `IN_PROGRESS`；完成 profile、rules 和 direction 后可 advance 到 `READY_FOR_EXAM`；后台可把非终态申请 block 到 `BLOCKED` 并保留 previousStatus；unblock 只能回到 previousStatus；reset 只能回退到 `ACCOUNT_READY`、`PROFILE_CONFIRMED`、`RULES_CONFIRMED` 或 `DIRECTION_SELECTED` 对应阶段，不能越过已锁定考试或白名单终态；`COMPLETED` 和 `CANCELLED` 为终态，不能回退或阻断。

当前用户接口包括 `GET /me/progress`、`POST /me/start`、`PATCH /me/profile-confirmation`、`PATCH /me/rules-confirmation`、`PATCH /me/direction`、`POST /me/advance` 和 `GET /me/next-action`。`GET /me/progress` 和 `GET /me/next-action` 不产生写入。`POST /me/start` 请求字段包括 `idempotencyKey`，成功返回 `201` 或幂等重放 `200`，响应字段包括 `applicationId`、`userId`、`displayNameSnapshot`、`minecraftBindingSnapshot`、`status`、`currentStep`、`steps`、`profileConfirmation`、`ruleConfirmation`、`reviewDirection`、`serverType`、`nextAction`、`notificationStatus`、`degraded`、`degradeReasons`、`createdAt`、`updatedAt` 和 `completedAt`。`PATCH /me/profile-confirmation` 请求字段为 `confirmed=true` 和 `idempotencyKey`，服务端只能使用认证上下文中的 displayName 与 Minecraft 快照，忽略客户端伪造快照字段。`PATCH /me/rules-confirmation` 请求字段为 `confirmed=true`、`ruleContentId`、`ruleVersion` 和 `idempotencyKey`，必须校验当前规则版本。`PATCH /me/direction` 请求字段为 `reviewDirection`、`serverType` 和 `idempotencyKey`；`serverType` 取 `SURVIVAL`（原版生电服，考核按生电服服规出题）、`MODPACK`（整合包服，只考基本友好合作守则）或 `GUEST`（其他服游客，方向固定为 `TRAINEE` 见习，先考通用卷再考见习方向卷），缺省按 `MODPACK` 处理；`serverType=GUEST` 时 `reviewDirection` 必须为 `TRAINEE`，传其他方向返回 `400/40001`；选定后 `POST /me/advance` 会把它锁定（重置到 `ACCOUNT_READY` 时一并清空）。**`MINECRAFT_BOUND` 步骤（2026-12-15 补）**：该步由前端在 `/me/onboarding` 内嵌绑定表单完成（`PUT /api/v1/auth/me/minecraft-binding`），`GET /me/next-action` 在该步返回 `targetRoute=/me/onboarding`、`targetApi=/api/v1/auth/me/minecraft-binding`、`targetModuleStatus=AVAILABLE`、`enabled=true`，不再指向不存在的 `/profile/minecraft`。`POST /me/advance` 请求字段为 `idempotencyKey`，必须在 profile、rules 和 direction 均完成且规则未过期时进入 `READY_FOR_EXAM`。**`PATCH /me/direction` 只保存选择、不改状态**（`app.status` 保持 `IN_PROGRESS`），把流程推进到 `READY_FOR_EXAM`（整合包为 `READY_FOR_WHITELIST`）的唯一动作是 `POST /me/advance`（2026-12-15 补）。因此前端保存方向成功后必须**紧接着**调用 advance，否则 onboarding 永远停在 `IN_PROGRESS`，方向卷按 `stage=DIRECTION` 建卷时拿到的申请虽然存在、但流程状态与步骤链都不前进；`READY_FOR_EXAM` / `WAITING_EXAM` 状态下再调 `PATCH /me/direction` 返回 `409/43815 direction locked`。

后台接口包括 `GET /admin/applications`、`POST /admin/applications/direct`（管理员直接录入）、`GET /admin/applications/{applicationId}`、`GET /admin/applications/{applicationId}/exam-handoff`、`PATCH /admin/applications/{applicationId}/reset`、`PATCH /admin/applications/{applicationId}/block`、`PATCH /admin/applications/{applicationId}/unblock`、`GET /admin/audit-logs` 和 `GET /admin/ops/summary`。后台列表支持 `page`、`pageSize`、`keyword`、`status`、`reviewDirection`、`blocked`、`from`、`to` 和 `sort`，`sort` 可为 `updatedAt_desc`、`createdAt_desc`、`status_asc` 和 `displayName_asc`。后台详情额外返回 blockedReason、blockedBy、blockedAt、previousStatus、handoffVersion、admin-visible confirmations 和审计摘要。考试交接返回 `applicationId`、`handoffVersion`、`userId`、`displayNameSnapshot`、`minecraftBindingSnapshot`、`reviewDirection`、`status`、`ruleConfirmation`、`profileConfirmation`、`readyAt` 和 `generatedAt`，不得包含考试分数、白名单状态或 attendance 字段。`PATCH /admin/applications/{applicationId}/reset` 请求字段包括 `targetStep`、`reason` 和 `idempotencyKey`。`PATCH /admin/applications/{applicationId}/block` 请求字段包括 `blockReason`、`notifyUser`、`reason` 和 `idempotencyKey`。`PATCH /admin/applications/{applicationId}/unblock` 请求字段包括 `reason` 和 `idempotencyKey`。

**管理员直接录入（`POST /admin/applications/direct`，花蝉 2026-11-27 定）**：白名单不走邀请码，管理员可直接把玩家录进白名单。请求字段 `minecraftName`（必填，1-32）、`minecraftPlatform`（缺省 `OFFLINE`）、`serverType`（`SURVIVAL`/`MODPACK`，缺省 `MODPACK`）、`displayName`、`qqGroupNickname`、`userId`（可空；为空时用 `direct-<序号>` 占位，等玩家注册后再关联）、`reviewComment`、`reason`、`idempotencyKey`。此路径不要求 `examSessionId`、不校验考核结果、不消耗邀请码；创建后直接为 `status=APPROVED`、`result=APPROVED`，并调用 profile 建档（成功记 `profileActivation=ACTIVATED`，失败则降级为 `APPROVAL_BLOCKED` 交人工）。审计动作 `WHITELIST_DIRECT_ENTRY`，成功返回 `201`。仅 `ADMIN`/`OWNER` 可调用。

失败降级规则为：profile 读取失败时公开进度可返回 degraded=true；profile 写前置校验失败必须返回 `502/46810`、`504/46811` 或 `502/46812` 且不写业务表；content 规则读取失败返回 `502/46820`、`504/46821` 或 `502/46822`；notification 投递失败不回滚核心流程，但必须把 `notificationStatus=FAILED` 和失败摘要写入业务表并记录审计。审计记录不得泄露 Authorization、Cookie、token、完整规则正文、内部路径或下游私有响应体。

错误码保持现有语义：字段校验失败返回 `400/40001`，分页非法返回 `400/40002`，排序非法返回 `400/40003`，未登录返回 `401/41000`，会话无效返回 `401/41001`，token 格式错误返回 `401/41003`，角色不足返回 `403/42001`，申请不存在返回 `404/43800`，步骤前置条件不足返回 `409/43811`，成员档案已存在返回 `409/43812`，Minecraft 身份缺失返回 `409/43813`，规则版本过期返回 `409/43814`，方向已锁定返回 `409/43815`，申请已阻断返回 `409/43816`，幂等冲突返回 `409/43817`，auth 依赖不可用、超时和结构不兼容分别返回 `502/46800`、`504/46801` 和 `502/46802`，profile 依赖不可用、超时和结构不兼容分别返回 `502/46810`、`504/46811` 和 `502/46812`，content 依赖不可用、超时和结构不兼容分别返回 `502/46820`、`504/46821` 和 `502/46822`，notification 必需投递不可用、超时和结构不兼容分别返回 `502/46830`、`504/46831` 和 `502/46832`，模块内部错误返回 `500/51800`，审计写入失败返回 `500/51801`，状态写入失败返回 `500/51802`。

**已建档成员不得重走准入（2026-12-16 修）**：onboarding 经 `core.MemberStatusLookup`（profile 实现、`ObjectProvider` 可选消费；切片测试未装配 profile 时按无档案处理）读取当前用户的真实成员档案状态。档案状态为 `ACTIVE` 或 `INACTIVE` 时：`GET /me/progress` 的 `nextAction.step` 返回 `MEMBER_EXISTS`（`enabled=false`），`profileSummary.memberId` 返回真实 `mem_*` 编号与档案状态（不再是 `member-` + userId 拼接）；五个用户写接口 `POST /me/start`、`PATCH /me/profile-confirmation`、`PATCH /me/rules-confirmation`、`PATCH /me/direction`、`POST /me/advance` 一律返回 `409/43812 member profile exists`。此前真实会话只带桩 token 的 profileStatus，真实用户档案状态恒为 null，这些分支永不触发，已通过白名单的成员还能改方向、再推进。

PostgreSQL 是 `onboarding` 正式持久化验收依据。成功写接口必须经 `SpringBootTest` 的 `RANDOM_PORT` 通过真实 HTTP 请求进入后端，不允许用 MockMvc，不允许使用 `X-Test-Flow-Id`。测试必须覆盖流程状态创建、profile/rules/direction 确认、advance、后台 reset、block、unblock、状态回退限制、考试交接读取、公开或后台读取证据、字段校验、认证失败、权限不足、资源不存在、状态冲突、幂等重放与冲突、下游失败降级、审计和请求日志。每个成功写接口必须用独立 SQL 查询验证 `onboarding_applications`、`onboarding_confirmations`、`onboarding_status_events` 或 `onboarding_handoff_snapshots` 对应业务表，以及 `app_audit_logs`、`app_request_logs` 和 `app_idempotency_records`。业务表写入、公共审计、幂等记录和请求日志必须在同一事务内提交，审计、幂等或请求日志写入失败必须阻断写操作，幂等冲突必须回滚业务变更，并在测试日志输出 `SQL evidence`。

## exam 模块接口

`exam` 由 `admission-core` 承载，路径前缀为 `/api/v1/exams`，负责题库、试卷模板、考试会话、答题草稿、自动判分、人工阅卷、补充作答、结果修正、考试取消和白名单交接快照。它只能读取 onboarding 的正式考试交接、认证上下文、content 规则快照和 notification 投递快照，不写 onboarding 或 whitelist 数据，不直接读取其他模块数据库。

认证要求为：当前用户考试接口要求登录或可信网关身份头；后台读取题库、模板和会话要求 `HELPER`、`ADMIN` 或 `OWNER`；题库、模板、结果修正、补充请求、取消和白名单交接要求 `ADMIN` 或 `OWNER`；人工阅卷允许 `HELPER`、`ADMIN` 或 `OWNER`（批卷属于协助工作，结果可被复核和纠正），而白名单通过、拒绝和补件仍只由 `ADMIN` 或 `OWNER` 操作。写接口必须带 `idempotencyKey`，长度 `8-80`；后台写接口必须带 `reason`，最长 `200`。幂等作用域固定为 `exam.session.create`、`exam.answers.save`、`exam.session.submit`、`exam.supplement.submit`、`exam.manual-review`、`exam.allow-retake`、`exam.revoke-qualification`、`exam.result-correction`、`exam.supplement.request`、`exam.session.cancel`、`exam.question.create`、`exam.question.update`、`exam.question.archive`、`exam.template.create`、`exam.template.update`、`exam.template.publish` 和 `exam.template.archive`。同键同指纹返回原响应，同键不同指纹返回 `409/43919` 并回滚业务变更。

考试方向包括 `REDSTONE`（红石）、`LATE_GAME`（后勤）、`BUILDING`（建筑）、`TRAINEE`（见习）、`COMMUNITY`（交流）和 `GENERAL`（通用）。**通用卷与方向卷分两段考（花蝉 2026-12-14 定）**：先考通用卷（`GENERAL`），通过后按玩家在 onboarding 选的方向再考一张方向卷；方向卷覆盖 `REDSTONE`、`LATE_GAME`、`BUILDING`、`TRAINEE`、`COMMUNITY` 五类，每张 15 题、150 分、90 分及格、限时 20 分钟，全部为客观题（`TRUE_FALSE` / `SINGLE_CHOICE` / `MULTIPLE_CHOICE`），可全自动判分。服型包括 `SURVIVAL`（原版生电服）、`MODPACK`（整合包服）和 `GUEST`（其他服游客）。题型包括 `SINGLE_CHOICE`、`MULTIPLE_CHOICE`、`TRUE_FALSE` 和 `SHORT_TEXT`。难度包括 `NORMAL` 和 `RECHECK`。题目状态包括 `DRAFT`、`PUBLISHED` 和 `ARCHIVED`。模板状态包括 `DRAFT`、`PUBLISHED` 和 `ARCHIVED`。考试会话状态包括 `IN_PROGRESS`、`SUBMITTED`、`PENDING_MANUAL_REVIEW`、`NEEDS_SUPPLEMENT`、`SUPPLEMENT_SUBMITTED`、`AUTO_PASSED`、`AUTO_FAILED`、`MANUAL_PASSED`、`MANUAL_FAILED`、`CANCELLED` 和 `EXPIRED`。结果值包括 `PENDING`、`PASSED`、`FAILED`、`CANCELLED` 和 `EXPIRED`。状态流转规则为：create 只能从 onboarding ready handoff 创建 `IN_PROGRESS`；save answers 只允许 `IN_PROGRESS`；submit 后按客观题分数进入自动通过、自动失败或待人工阅卷；人工阅卷只能处理 `PENDING_MANUAL_REVIEW` 或 `SUPPLEMENT_SUBMITTED`；补充请求进入 `NEEDS_SUPPLEMENT`，用户补充后进入 `SUPPLEMENT_SUBMITTED`；取消只能处理非终态；通过、失败、取消、过期为结果终态，终态不得继续答题或补充。

**用户侧接口与创建会话的 `applicationId` 口径（2026-12-15 补）**：当前用户考试接口包括 `POST /me/sessions`、`GET /me/sessions`、`GET /me/sessions/current`、`GET /me/sessions/{sessionId}/paper`、`PUT /me/sessions/{sessionId}/answers`、`POST /me/sessions/{sessionId}/submit`、`POST /me/sessions/{sessionId}/supplement` 和 `GET /me/sessions/{sessionId}/result`。`POST /me/sessions` 请求字段为 `stage`（`GENERAL` 或 `DIRECTION`，缺省 `DIRECTION`）、`applicationId` 和 `idempotencyKey`。**`applicationId` 必须是 onboarding 的申请号（`app-` 前缀），不是白名单申请号（`wl-` 前缀）**：handoff 对不以 `app-` 开头的值一律返回 `409/43910 onboarding not ready`。前端只能取 `GET /onboarding/me/progress` 的 `applicationId`，不得取 `GET /whitelist/me/applications/current` 的 `applicationId`——后者是白名单申请号，两者混用会导致方向卷永远开不出来（2026-12-15 实测：传 `wl-1011` 恒得 `409/43910`，传对应的 `app-*` 才进下一步校验）。`stage=GENERAL` 不要求 `applicationId`（通用卷是注册后第一件事，与入服申请无关）；`stage=DIRECTION` 必须有 onboarding 申请、且通用卷已通过（否则 `409/43917`），方向卷没过而想重考须管理员放行（否则 `409/43916`）。**通用卷未通过可立即重新参加、无需管理员放行（2026-12-15 补）**：通用卷全客观、自动判分，`retakeCooldownHours` 只作为模板配置字段保留，当前不拦截通用卷重考；前端文案不得写「24 小时后才能重考」。

结果查询返回对用户可见的分数、结果、公开评语、补充要求和下一步，不返回内部备注。**草稿的真落库口径（2026-12-14 补）**：`PUT /me/sessions/{sessionId}/answers` 必须把当前作答同时写进两处——①`exam_sessions.answer_snapshot`（这一场当前有效答案）与 `last_saved_at`，这是读回的唯一来源；②`exam_answer_sheets` 追加一行 `draft=true` 留痕。只写 ② 不写 ① 时，草稿页面上提示「已自动保存」，进程重启后却一个字都读不回来，`lastSavedAt` 也一直是 null（2026-12-14 实测）。为此 `GET /me/sessions/{sessionId}/paper` 除原有字段外必须返回 `answers`（数组，元素同提交的 answer 结构）与 `lastSavedAt`（为 null 表示从没存过草稿），供答题页在重新进入时恢复未交的作答；二者只回给考生本人，后台详情仍走 `GET /admin/sessions/{sessionId}` 的 `answerSheet`。

后台接口包括 `GET /admin/sessions`、`GET /admin/sessions/{sessionId}`、`PATCH /admin/sessions/{sessionId}/manual-review`、`PATCH /admin/sessions/{sessionId}/allow-retake`、`PATCH /admin/sessions/{sessionId}/revoke-qualification`、`PATCH /admin/sessions/{sessionId}/result-correction`、`PATCH /admin/sessions/{sessionId}/request-supplement`、`PATCH /admin/sessions/{sessionId}/cancel`、`GET /admin/sessions/{sessionId}/whitelist-handoff`、`GET /admin/question-bank/questions`、`GET /admin/question-bank/questions/{questionId}/versions`、`POST /admin/question-bank/questions`、`PATCH /admin/question-bank/questions/{questionId}`、`PATCH /admin/question-bank/questions/{questionId}/archive`、`GET /admin/paper-templates`、`POST /admin/paper-templates`、`PATCH /admin/paper-templates/{templateId}`、`GET /admin/paper-templates/{templateId}/publish-preview`、`PATCH /admin/paper-templates/{templateId}/publish`、`PATCH /admin/paper-templates/{templateId}/archive`、`GET /admin/audit-logs` 和 `GET /admin/ops/summary`。会话列表支持 `page`、`pageSize`、`keyword`、`status`、`result`、`reviewDirection`、`difficulty`、`from`、`to` 和 `sort`，`sort` 可为 `updatedAt_desc`、`createdAt_asc`、`submittedAt_desc`、`status_asc` 和 `score_desc`。题库列表支持 `page`、`pageSize`、`keyword`、`type`、`reviewDirection`、`difficulty`、`status`、`tag` 和 `sort`，`sort` 可为 `updatedAt_desc`、`createdAt_desc`、`score_desc` 和 `type_asc`。模板列表支持 `page`、`pageSize`、`reviewDirection`、`difficulty`、`status` 和 `sort`，`sort` 可为 `updatedAt_desc`、`publishedAt_desc` 和 `name_asc`。

人工阅卷请求字段包括 `manualScores`、`result`、`publicComment`、`internalNote`、`reason` 和 `idempotencyKey`。**字段屏蔽的适用范围（2026-12-14 定）**：`serverType` 与 `qualificationRevocation` 用同一套标准——**只有 `ADMIN`/`OWNER` 视图返回真实值，考生视图（`/me/**`）与 `HELPER` 视图一律为 `null`，但键必须保留**（前端按「没有」处理，不能靠键缺失判断）。`serverType` 回答的是「这张卷按哪个服型出的」，`qualificationRevocation` 回答的是「这人为什么在重考」，两者都属于操作凭据，帮助者不该看到。屏蔽只作用于下发视图，`exam_sessions.server_type` 列本身永远存真值，后台详情 `GET /admin/sessions/{sessionId}` 对 `ADMIN`/`OWNER` 照常返回。**`paper.questions[]` 里的 `correctOptionIds` 与 `referenceAnswer` 同样只给 `ADMIN`/`OWNER`**（2026-12-14 补）：`HELPER` 打开后台详情能看到题面、题型、选项、分值和考生作答（阅卷要这些），但这两个键不下发——他有阅卷权、没有改卷权，拿到答案就能抄给正在考的考生；`ADMIN`/`OWNER` 收全字段。该屏蔽与 `serverType`、`qualificationRevocation` 共用一个 `admin` 判定，不允许某个入口单独硬编码放开。结果修正请求字段包括 `result`、`manualScore`、`publicComment`、`internalNote`、`reason` 和 `idempotencyKey`。补充请求字段包括 `questionIds`、`publicComment`、`supplementDueAt`、`reason` 和 `idempotencyKey`。取消请求字段包括 `notifyUser`、`reason` 和 `idempotencyKey`。放行重考和剔除考核资格的请求字段都是 `reason` 和 `idempotencyKey`，都只作用于「那一场会话」，都不修改 `profile_members.status`：`allow-retake` 只对 `result=FAILED` 且未放行的场次生效，标记 `retakeAuthorized=true` 后该用户才能再开卷；`revoke-qualification` 只对 `result=PASSED` 且还没生成白名单交接的场次生效，把本场改回 `FAILED`、`passedAt=null`、状态置 `MANUAL_FAILED` 或 `AUTO_FAILED`，同时 `retakeAuthorized=true`（撤完立刻能重考），撤销记录写在会话的 `qualificationRevocation` 里（含 `revokedBy`、`revokedAt`、`reason`），**只有 `ADMIN`/`OWNER` 视图返回；`HELPER` 与考生都是 `null`**（`HELPER` 能看场次列表但不能撤销，看不到撤销块 —— 花蝉 2026-12-14 确认的口径）。会话的 `origin` 取值 `IMMEDIATE`（玩家申请入服后自动发卷）或 `UNIFIED`（管理员统一发卷，当前还没有产生路径），后台队列按它分组。题目创建和修改字段包括 `type`、`reviewDirection`、`serverType`、`difficulty`、`stem`、`options`、`correctOptionIds`、`referenceAnswer`、`score`、`tags`、`reason` 和 `idempotencyKey`；每次修改产生新版本。模板字段包括 `name`、`reviewDirection`、`serverType`、`difficulty`、`timeLimitMinutes`、`passScore`、`objectivePassScore`、`questionRules`、`contentRuleVersion`、`retakeCooldownHours`、`reason` 和 `idempotencyKey`。发布预检只读取，不写表。白名单交接只在结果为 `PASSED` 时返回 `sessionId`、`handoffVersion`、`applicationId`、`onboardingHandoffVersion`、`userId`、`minecraftBindingSnapshot`、`reviewDirection`、`attemptType`、`result`、`scoreSummary` 和 `passedAt`，不得包含白名单申请号或 attendance 字段。

失败降级规则为：onboarding 交接不可用、超时或结构不兼容返回 `502/46910`、`504/46911` 和 `502/46912`；content 题库或规则快照不可用、超时或结构不兼容返回 `502/46930`、`504/46931` 和 `502/46932`；notification 投递失败不回滚考试结果，但必须写入 `notificationStatus=FAILED` 和失败摘要，并记录审计。审计不得泄露答案正确选项给当前用户、参考答案、内部备注、Authorization、Cookie、token、完整下游响应或内部路径。

**成绩与作答的真落库口径（2026-12-14 补，修 `sessionFromRow` 只回填一半导致的假持久化）**：`exam_sessions` 的 `score_summary` 是判分结果的正式落点，`sessionFromRow` 必须把其中**全部**判分字段回填到会话记录，不能只回填 `objectiveScore`：`objectivePassed`（布尔）、`finalPassed`（布尔，未判出结果时为 null）、`totalScore`（整数，待人工阅卷或未判分时为 null）、`manualScore`（整数，人工分未打时为 null）、`manualRequired`（布尔）。**只回填 objectiveScore 的症状**：库内 `score_summary` 写的是 `{totalScore:30, finalPassed:true, objectivePassed:true}`，重启后 `GET /admin/sessions/{sessionId}` 返回 `totalScore:null, finalPassed:null, objectivePassed:false` —— 状态与 `result` 仍是 `PASSED`，但后台成绩摘要显示「未通过」，阅卷人按摘要判断就会误判。判分阈值（`passScore` / `objectivePassScore`）仍以独立列优先、列值 0 时回落 `score_summary`。

作答内容同理：`exam_sessions.answer_snapshot` 是这一场**当前有效答案**的正式落点，会话写入时必须写真实答案列表，不得写死空数组。`GET /admin/sessions/{sessionId}` 的 `answerSheet` 从该快照与 `lastSavedAt` / `submittedAt` 拼装，重启后必须仍能看到考生作答；读回来是空数组而库里有作答记录，属于假持久化缺陷。`exam_answer_sheets` 只作追加式留痕（每次保存/补充一行草稿或提交快照），不作为视图的唯一来源 —— 它按 `saved_at` 累积多行，直接当作「当前答案」会把草稿和最终答案混在一起。

补充作答的题号清单（`supplementQuestionIds`）不是独立列，正式落点是 `supplement_request.questionIds`：请求补充时写入，`sessionFromRow` 必须从该 jsonb 回填。它决定补充作答时哪些题可以交（非清单内题号返回 `409/43916`），**重启后不回填就等于所有补交题都被判成「不在清单里」**，管理员的补充要求随之作废。

错误码保持现有语义（2026-12-05 按 `ExamModule` 实际实现逐条核对，旧表把 43902/43903、43914/43915/43916 写反了）：字段校验失败返回 `400/40001`，分页非法返回 `400/40002`，排序非法返回 `400/40003`，未登录返回 `401/41000`，会话无效返回 `401/41001`，token 格式错误返回 `401/41003`，角色不足返回 `403/42001`，考试会话不存在返回 `404/43900`，题目不存在返回 `404/43902`，模板不存在返回 `404/43903`，onboarding 未就绪或申请阻断返回 `409/43910`，成员已激活不能考试返回 `409/43911`，考试会话状态冲突返回 `409/43913`，没有已发布模板返回 `409/43914`，题库数量不够出卷返回 `409/43915`，答案缺失返回 `400/43916`、未放行重考返回 `409/43916`，放行重考不适用（非 `FAILED`）返回 `409/43917`，终态答题冲突返回 `409/43918`，幂等冲突返回 `409/43919`，阅卷分数越界返回 `400/43923`，模板已归档返回 `409/43922`，未通过不能生成交接返回 `409/43924`，白名单交接已生成返回 `409/43925`，非 `PASSED` 场次不能剔除考核资格返回 `409/43926`，auth 依赖不可用、超时和结构不兼容分别返回 `502/46900`、`504/46901` 和 `502/46902`，onboarding 依赖不可用、超时和结构不兼容分别返回 `502/46910`、`504/46911` 和 `502/46912`，notification 必需投递不可用、超时和结构不兼容分别返回 `502/46920`、`504/46921` 和 `502/46922`，content 依赖不可用、超时和结构不兼容分别返回 `502/46930`、`504/46931` 和 `502/46932`，模块内部错误返回 `500/51900`，审计写入失败返回 `500/51901`，考试状态写入失败返回 `500/51902`。

**成员档案状态的判定口径（2026-12-16 修）**：exam 对真实会话（`ses_*` 与可信网关身份头）经 `core.MemberStatusLookup`（profile 实现、`ObjectProvider` 可选消费；切片测试未装配 profile 时为 null，按「还没建档」处理）取档案状态。档案为 `ACTIVE` / `INACTIVE` 时 `POST /me/sessions` 返回 `409/43911 member profile exists`；档案为 `REMOVED` 时按重考处理（难度与尝试类型 `RECHECK`）。此前真实会话的 profileStatus 恒为 null，这两条分支只对桩 token 生效。

### 阅卷人申请

通过考核并完成 3 周观察期转正的成员，可自荐成为阅卷人（花蝉 2026-12-14 定）。资格判定规则：`whitelist_applications` 中存在该用户 `status=APPROVED` 且 `probation_result=PASSED` 的记录即算具备资格；已经是 `HELPER`／`ADMIN`／`OWNER` 的账号返回 `alreadyReviewer=true`，无需再申请。

当前用户接口为 `GET /api/v1/reviewers/me/eligibility`、`GET /api/v1/reviewers/me/application` 和 `POST /api/v1/reviewers/me/application`。资格接口返回 `eligible`、`reason`、`alreadyReviewer`、`probationPassed`、`probationPassedAt` 和 `whitelistApplicationId`；不具备资格时 `reason` 必须给出人话说明，不得只回一个布尔值。申请接口请求字段为 `motivation`（1-1000 字）和可选 `weeklyHours`（1-40 的整数）。同一用户同时只能有一份未终态申请，重复提交返回 `409/44901`。

后台接口为 `GET /api/v1/reviewers/admin/applications`（`HELPER`、`ADMIN`、`OWNER`）、`PATCH /api/v1/reviewers/admin/applications/{applicationId}/review`（`ADMIN`、`OWNER`，请求字段 `decision` 取 `APPROVE` 或 `REJECT`，可选 `reviewComment`）、`PATCH /api/v1/reviewers/admin/applications/{applicationId}/grant`（**仅 `OWNER`**，授权后自动给该用户加上 `HELPER` 角色）和 `PATCH /api/v1/reviewers/admin/applications/{applicationId}/revoke`（`ADMIN`、`OWNER`，请求字段 `reason`，撤销时收回 `HELPER` 角色）。

状态包括 `PENDING_REVIEW`、`APPROVED_PENDING_GRANT`、`ACTIVE`、`REJECTED` 和 `REVOKED`。流转规则为：提交后进 `PENDING_REVIEW`；审核通过进 `APPROVED_PENDING_GRANT`（此时还没拿到权限）；`grant` 后进 `ACTIVE` 并落 `HELPER`；`revoke` 后进 `REVOKED` 并收回角色。**审核与授权分离**：审核通过不等于拿到权限，必须由 `OWNER` 再点一次 `grant`——授予 `HELPER` 等于扩大后台审阅面，这一步不交给 `ADMIN`。`ADMIN` 调 `grant` 返回 `403/42002`。

错误码：未登录 `401/41000`，非管理员访问后台列表 `403/42001`，非 `OWNER` 授权 `403/42002`，申请不存在 `404/44900`，资格不足或重复提交 `409/44901`，状态流转冲突 `409/44902`。审计动作记为 `REVIEWER_APPLICATION_SUBMITTED`、`REVIEWER_APPLICATION_APPROVED`、`REVIEWER_APPLICATION_REJECTED`、`REVIEWER_GRANTED` 和 `REVIEWER_REVOKED`，不得泄露申请人内部备注。

PostgreSQL 是 `exam` 正式持久化验收依据。成功写接口必须经 `SpringBootTest` 的 `RANDOM_PORT` 通过真实 HTTP 请求进入后端，不允许用 MockMvc，不允许使用 `X-Test-Flow-Id`。测试必须覆盖题库、题目版本、试卷模板、发布预检、会话创建、答题保存、提交、自动判分、人工阅卷、补充请求、用户补充、结果修正、取消、结果查询、白名单交接、字段校验、认证失败、权限不足、资源不存在、状态冲突、幂等重放与冲突、下游失败降级、审计和请求日志。每个成功写接口必须用独立 SQL 查询验证 `exam_questions`、`exam_question_versions`、`exam_paper_templates`、`exam_sessions`、`exam_answers`、`exam_reviews` 或 `exam_handoff_snapshots` 对应业务表，以及 `app_audit_logs`、`app_request_logs` 和 `app_idempotency_records`。业务表、公共审计、幂等记录和请求日志必须同事务提交，幂等冲突必须回滚业务变更，并在测试日志输出 `SQL evidence`。

## whitelist 模块接口

`whitelist` 由 `admission-core` 承载，路径前缀为 `/api/v1/whitelist`，负责白名单申请、材料补充、撤回、领取审核、请求补充、审核通过、审核拒绝、移除、重新申请和 attendance 交接快照。它只能通过 exam 正式交接、onboarding 快照、profile 激活接口或认证上下文读取依赖，不得直接读写 exam、onboarding、profile、attendance 或 notification 数据库，不执行真实 Minecraft 服务器白名单命令。

认证要求为：当前用户接口要求登录或可信网关身份头；后台列表、详情、领取审核、审计和运维摘要要求 `HELPER`、`ADMIN` 或 `OWNER`；请求补充、通过、拒绝、移除、重新申请和 attendance 交接要求 `ADMIN` 或 `OWNER`，移除还要求高风险二次确认。写接口必须带 `idempotencyKey`，长度 `8-80`；后台写接口必须带 `reason`，最长 `200`。幂等作用域固定为 `whitelist.application.create`、`whitelist.materials.update`、`whitelist.application.submit`、`whitelist.supplement.submit`、`whitelist.application.withdraw`、`whitelist.application.assign`、`whitelist.supplement.request`、`whitelist.application.approve`、`whitelist.application.reject`、`whitelist.application.remove` 和 `whitelist.application.reopen`。同键同指纹返回原响应，同键不同指纹返回 `409/44017` 并回滚业务变更。

申请状态包括 `DRAFT`、`PENDING_REVIEW`、`UNDER_REVIEW`、`NEEDS_SUPPLEMENT`、`SUPPLEMENT_SUBMITTED`、`APPROVAL_BLOCKED`、`APPROVED`、`REJECTED`、`WITHDRAWN`、`REMOVED`、`REAPPLYING` 和 `ARCHIVED`。结果值包括 `PENDING`、`NEEDS_SUPPLEMENT`、`APPROVED`、`REJECTED`、`WITHDRAWN` 和 `REMOVED`。材料类型包括 `TEXT`、`LINK`、`IMAGE` 和 `OTHER`。状态流转规则为：create 从 exam passed handoff 创建 `PENDING_REVIEW`；用户可在 `DRAFT`、`PENDING_REVIEW`、`NEEDS_SUPPLEMENT` 和 `SUPPLEMENT_SUBMITTED` 更新材料；submit 只允许 `DRAFT` 或 `PENDING_REVIEW`；assign 只允许待审核、补充已提交或审核中；request supplement 只允许待审核、审核中或补充已提交；supplement 只允许 `NEEDS_SUPPLEMENT`；approve 只允许待审核、审核中、补充已提交或审批阻断；reject 只允许待审核、审核中、补充已提交或审批阻断；withdraw 只允许未终审状态；remove 只允许 `APPROVED`；reopen 只允许 `REJECTED`、`WITHDRAWN` 或 `REMOVED`。

当前用户接口包括 `POST /me/applications`、`GET /me/applications/current`、`GET /me/applications`、`GET /me/applications/{applicationId}`、`PATCH /me/applications/{applicationId}`、`POST /me/applications/{applicationId}/submit`、`PATCH /me/applications/{applicationId}/supplement`、`PATCH /me/applications/{applicationId}/withdraw` 和 `GET /me/applications/{applicationId}/result`。创建请求字段为 `examSessionId`、`serverType`、`minecraftPlatform`、`minecraftName`、`qqGroupNickname`、`materials` 和 `idempotencyKey`。`serverType` 取值 `SURVIVAL`、`MODPACK` 或 `GUEST`，缺省按 `MODPACK`；`GUEST` 表示其他服的成员只作为游客短期参观（花蝉 2026-12-14 定），游客同样要先考通用卷再考一张基础见习方向的卷子，审核通过后由管理员在通过时选定白名单时长。选 `SURVIVAL` 时 `minecraftName` 必填，缺失返回 `400`/`44013`，`minecraftName` 非空时服务端按 `minecraftPlatform` 去对应平台查 UUID，查不到返回 `400`/`43102`；选 `MODPACK` 时绑定可留空（考核快照若已有绑定则沿用）。**`examSessionId` 必须按服型对应轮次的 `PASSED` 场次（2026-12-15 补）**：`serverType=SURVIVAL` 只认 `stage=DIRECTION` 且 `result=PASSED` 的那一场（服务端另有一道 `directionExamPassed(userId, reviewDirection)` 复核，拿通用卷的 PASSED 会返回 `409`/`44010 direction exam not passed`）；`serverType=MODPACK` 认 `stage=GENERAL` 的 `PASSED`；`serverType=GUEST` 只认 `stage=DIRECTION` 且 `reviewDirection=TRAINEE` 的 `PASSED` 场次（服务端另有 `directionExamPassed(userId, TRAINEE)` 复核，不通过返回 `409`/`44010 direction exam not passed`），游客申请仍需管理员人工审核、不自动放行，白名单时长由管理员在通过时选定。**模板匹配的回退口径（2026-12-15 补）**：`latestTemplate` 先找 `serverType` 精确匹配的已发布模板，找不到再找 `serverType` 为空的通用模板；两者都落空且请求带了服型时，回退到同 `reviewDirection`、同 `difficulty` 的任意服型已发布模板（否则游客的见习方向卷会因库里只有 `SURVIVAL` 的 TRAINEE 模板而一律 `409/43914`）；请求未带服型时不回退，仍按无模板返回 `409/43914`。**前端不得只按 `result=PASSED` 判断「考核已通过」**——不按 `stage` 过滤会让页面显示「可以提交申请」而提交必然 44010，同时「前往考核」又因方向卷开不出来，形成死循环。另：申请表草稿只存客户端（`localStorage`，key 含 `userId`），不落服务器，服务端不提供草稿写入路径，`DRAFT` 只是状态集合里的合法值而 `createApplication` 直接置 `PENDING_REVIEW`（花蝉 2026-12-15 定）。**免审核直发规则（B 方案）**：邀请码只用于注册；当该玩家的注册邀请码为 `ADMIN` 类型（管理员签发）且本次考核结果已 `PASSED` 时，申请创建后不经人工审核，直接置 `status=APPROVED`、`result=APPROVED` 并完成 `profileActivation`，审计动作记为 `WHITELIST_AUTO_APPROVED`；`PLAYER` 类型邀请码或查不到邀请码来源时一律保持 `PENDING_REVIEW` 等待人工审核；考核未通过会在此之前以 `409`/`44010` 拒绝，管理员码不能豁免考核。成功返回 `201` 或重放 `200`，响应字段包括 `applicationId`、`examSessionId`、`onboardingApplicationId`、`examHandoffVersion`、`onboardingHandoffVersion`、`userId`、`displayNameSnapshot`、`minecraftBindingSnapshot`、`reviewDirection`、`serverType`、`qqGroupNickname`、`attemptType`、`status`、`result`、`materials`、`scoreSummary`、`examPassedAt`、`notificationStatus`、`profileActivation`、`attendanceHandoff`、`reapplyRequired`、`createdAt` 和 `updatedAt`。当前用户详情不得返回 `internalNote`。材料更新和补充请求字段为 `materials` 和 `idempotencyKey`，materials 最多 20 条。撤回请求字段为 `reason` 和 `idempotencyKey`。

### 观察期判定

玩家审核通过后有 3 周观察期，结束后由协助者人工判定是否转正（花蝉 2026-12-08 定）。`PATCH /admin/applications/{applicationId}/probation` 权限为 `HELPER`、`ADMIN` 或 `OWNER`，请求字段 `result`（只接受 `PASSED` 或 `FAILED`）与可选 `comment`。

阶段不落库，读取时按 `probation_started_at + 21 天` 与当前时间比较派生：`NOT_STARTED`、`ON_PROBATION`（带 `daysLeft`）、`DUE`（带 `daysOverdue`）、`PASSED`、`FAILED`。未满 3 周调用判定返回 `409/44015`，系统不会自动转正。成功返回更新后的申请对象，`probation` 块含 `stage`、`daysLeft`、`daysOverdue`、`dueAt`、`decidedAt`、`decidedBy`、`comment`。

### 白名单有效期

白名单可带有效期，范围 1 天到永久（花蝉 2026-12-14 定），用于游客和短期参观。请求字段 `accessDurationDays`：不传、传 `null` 或传 `0` 都按**永久**处理；`1` 到 `3650`（10 年）按天数计算；负数、非数字、超过 `3650` 一律返回 `400/44012`。时长是权限边界，不做任何猜测式兜底。

到期状态由后端计算并放在申请的 `access` 块里下发：`durationDays`、`expiresAt`、`permanent`、`expired`、`remainingDays`。**前端不得用本地时间自行判断是否过期**，避免客户端时钟偏差造成权限误判。到期**不删除记录**：`whitelist_applications` 保留全部历史，过期只是 `access.expired=true`，方便审计和续期。`accessExpiresAt` 与 `accessDurationDays` 同时落库，续期时两者一起覆盖。

后台接口包括 `GET /admin/applications`、`GET /admin/applications/{applicationId}`、`PATCH /admin/applications/{applicationId}/assign`、`PATCH /admin/applications/{applicationId}/request-supplement`、`PATCH /admin/applications/{applicationId}/approve`、`PATCH /admin/applications/{applicationId}/reject`、`PATCH /admin/applications/{applicationId}/remove`、`POST /admin/applications/{applicationId}/reopen`、`GET /admin/applications/{applicationId}/attendance-handoff`、`GET /admin/audit-logs` 和 `GET /admin/ops/summary`。后台列表支持 `page`、`pageSize`、`keyword`、`status`、`result`、`reviewDirection`、`serverType`、`attemptType`、`reviewerUserId`、`from`、`to` 和 `sort`，`sort` 可为 `createdAt_desc`、`updatedAt_desc`、`reviewedAt_desc` 和 `approvedAt_desc`。assign 请求字段包括 `reviewerUserId`、`reason` 和 `idempotencyKey`，HELPER 只能领取给自己。request supplement 请求字段包括 `publicComment`、`dueAt`、`reason` 和 `idempotencyKey`，dueAt 必须晚于当前时间且不超过 14 天。approve 请求字段包括 `reviewComment`、`internalNote`、可选 `accessDurationDays`、`reason` 和 `idempotencyKey`，成功后生成 profileActivation 快照和 attendanceHandoff 快照。管理员直接录入接口 `POST /admin/applications/direct` 同样接受 `accessDurationDays`，两条入口语义必须一致。reject 请求字段包括 `reviewComment`、`internalNote`、`allowReapply`、`reason` 和 `idempotencyKey`。remove 请求字段包括 `publicComment`、`reason`、`confirmText=REMOVE_WHITELIST` 和 `idempotencyKey`，只记录移除决策，不执行真实服务器命令。reopen 请求字段包括 `publicComment`、`reason` 和 `idempotencyKey`。attendance handoff 只在 `APPROVED` 且 profileActivation 为 `ACTIVATED` 时可读。

失败降级规则为：exam 交接不可用、超时或结构不兼容返回 `502/47010`、`504/47011` 和 `502/47012`；profile 激活不可用、超时或结构不兼容返回 `502/47020`、`504/47021` 和 `502/47022`，审核通过可进入 `APPROVAL_BLOCKED` 并保留补偿证据；notification 投递失败不回滚白名单核心状态，但必须写失败摘要和 `WHITELIST_NOTIFICATION_FAILED` 审计。真实服务器白名单写入当前未接入，ops summary 必须继续暴露 `REAL_SERVER_WHITELIST_NOT_CONNECTED`。审计不得泄露 Authorization、Cookie、token、profile 私有备注、exam 正确答案、内部补偿堆栈、服务器命令或内部路径。

错误码保持现有语义：字段校验失败返回 `400/40001`，分页非法返回 `400/40002`，排序非法返回 `400/40003`，未登录返回 `401/41000`，会话无效返回 `401/41001`，token 格式错误返回 `401/41003`，角色不足返回 `403/42001`，高风险确认缺失返回 `403/42003`，申请不存在返回 `404/44000`，exam 未通过返回 `409/44010`，exam handoff 用户不匹配返回 `409/44011`，exam handoff 已消费返回 `409/44012`，申请归属不匹配按不存在返回 `404/44000`，材料或状态冲突返回 `409/44014`，审批依赖失败进入阻断返回 `409/44015`，移除需要复核返回 `409/44016`，幂等冲突返回 `409/44017`，终态申请冲突返回 `409/44018`，重新申请必须使用 RECHECK handoff 返回 `409/44019`，attendance 交接缺失返回 `409/44021`，重新打开状态冲突返回 `409/44022`，白名单时长非法返回 `400/44012`，auth 依赖不可用、超时和结构不兼容分别返回 `502/47000`、`504/47001` 和 `502/47002`，exam 依赖不可用、超时和结构不兼容分别返回 `502/47010`、`504/47011` 和 `502/47012`，profile 依赖不可用、超时和结构不兼容分别返回 `502/47020`、`504/47021` 和 `502/47022`，notification 必需投递不可用、超时和结构不兼容分别返回 `502/47030`、`504/47031` 和 `502/47032`，模块内部错误返回 `500/52000`，审计写入失败返回 `500/52001`，状态写入失败返回 `500/52002`，下游补偿需要人工处理返回 `500/52003`。

PostgreSQL 是 `whitelist` 正式持久化验收依据。成功写接口必须经 `SpringBootTest` 的 `RANDOM_PORT` 通过真实 HTTP 请求进入后端，不允许用 MockMvc，不允许使用 `X-Test-Flow-Id`。测试必须覆盖申请、补充、撤回、领取审核、请求补充、审核通过、审核拒绝、移除、重新申请、状态流转、对 exam 和 onboarding 的正式依赖读取、attendance 交接读取、字段校验、认证失败、权限不足、资源不存在、状态冲突、幂等重放与冲突、下游失败降级、审计和请求日志。每个成功写接口必须用独立 SQL 查询验证 `whitelist_applications`、`whitelist_materials`、`whitelist_review_events`、`whitelist_dependency_snapshots` 或 `whitelist_attendance_handoffs` 对应业务表，以及 `app_audit_logs`、`app_request_logs` 和 `app_idempotency_records`。业务表、公共审计、幂等记录和请求日志必须同事务提交，幂等冲突必须回滚业务变更，并在测试日志输出 `SQL evidence`。

## attendance 模块接口

`attendance` 由 `admission-core` 承载，路径前缀为 `/api/v1/attendance`，负责考勤积分账户、积分流水、贡献记录、公开榜单、月度扣分任务、移除候选和后台重建榜单。它只能通过 whitelist 交接、profile 成员快照、认证上下文和 notification 投递结果适配前序模块，不得直接读取 whitelist、profile、activity、community 或 notification 数据库，不执行白名单移除决策。

认证要求为：`GET /leaderboard` 为公开接口；当前用户账户、流水、贡献和排名要求登录或可信网关身份头；后台读取要求 `HELPER`、`ADMIN` 或 `OWNER`；初始化、调整、反转、贡献创建和修正、月度任务、候选确认或驳回、榜单重建、审计要求 `ADMIN` 或 `OWNER`。写接口必须带 `idempotencyKey`，长度 `8-80`；后台写接口必须带 `reason`，最长 `200`；月度扣分和候选确认还必须带二次确认。幂等作用域固定为 `attendance.initialization.create`、`attendance.adjustment.create`、`attendance.ledger.reverse`、`attendance.contribution.create`、`attendance.contribution.correct`、`attendance.monthly-run.execute`、`attendance.candidate.confirm`、`attendance.candidate.dismiss` 和 `attendance.leaderboard.rebuild`。同键同指纹返回原响应，同键不同指纹返回 `409/45017` 并回滚业务变更。

账户状态包括 `PENDING_INITIALIZATION`、`ACTIVE`、`FROZEN`、`REMOVAL_CANDIDATE`、`REMOVED` 和 `ARCHIVED`。流水类型包括 `INITIAL_GRANT`、`ADMIN_ADJUSTMENT`、`ACTIVITY_REWARD`、`CONTRIBUTION_REWARD`、`MONTHLY_DEDUCTION` 和 `REVERSAL`。贡献类型包括 `ONLINE_ACTIVE`、`PROJECT_BUILD`、`EVENT_PARTICIPATION`、`WORK_SUBMISSION`、`HELPER_SUPPORT` 和 `MANUAL`。候选状态包括 `OPEN`、`CONFIRMED`、`DISMISSED` 和 `EXPIRED`。月度任务状态包括 `PREVIEW`、`COMPLETED` 和 `FAILED`。积分账户初始化后进入 `ACTIVE`；积分小于等于 0 时进入 `REMOVAL_CANDIDATE` 并生成候选；正向流水可恢复 `ACTIVE`；候选确认只生成 `WHITELIST_REVIEW_REQUIRED` 决策快照，不直接调用 whitelist remove；反转流水只能反转未反转且非 reversal 的流水。

公开与当前用户接口包括 `GET /leaderboard`、`GET /me/account`、`GET /me/ledger`、`GET /me/contributions` 和 `GET /me/ranking`。公开榜单支持 `page`、`pageSize`、`cycleKey`、`status`、`keyword` 和 `sort`，`sort` 可为 `score_desc`、`lastPositiveActivityAt_desc` 和 `createdAt_desc`。当前用户流水支持 `page`、`pageSize`、`type`、`cycleKey`、`from`、`to` 和 `sort`，`sort` 可为 `createdAt_desc` 和 `createdAt_asc`。当前用户只返回本人账户、公开原因和公开贡献摘要，不返回内部 reason、操作者私有备注或下游失败详情。

后台接口包括 `GET /admin/accounts`、`GET /admin/accounts/{accountId}`、`POST /admin/initializations`、`POST /admin/accounts/{accountId}/adjustments`、`POST /admin/ledger/{ledgerId}/reverse`、`POST /admin/contributions`、`PATCH /admin/contributions/{contributionId}`、`POST /admin/monthly-runs/preview`、`POST /admin/monthly-runs`、`GET /admin/monthly-runs/{runId}`、`GET /admin/removal-candidates`、`PATCH /admin/removal-candidates/{candidateId}/confirm`、`PATCH /admin/removal-candidates/{candidateId}/dismiss`、`POST /admin/leaderboard/rebuild`、`GET /admin/audit-logs` 和 `GET /admin/ops/summary`。账户列表支持 `page`、`pageSize`、`keyword`、`status`、`memberGroup`、`cycleKey` 和 `sort`，`sort` 可为 `score_desc`、`score_asc`、`updatedAt_desc`、`createdAt_desc` 和 `lastPositiveActivityAt_desc`。初始化请求字段为 `applicationId`、`reason` 和 `idempotencyKey`，从 whitelist handoff 获取 `memberId`、`userId`、Minecraft 快照和通过时间，成功返回 account 与初始 ledger。调整请求字段为 `delta`、`publicReason`、`reason` 和 `idempotencyKey`。反转请求字段为 `publicReason`、`reason` 和 `idempotencyKey`。贡献创建字段包括 `accountId`、`type`、`sourceModule`、`sourceId`、`title`、`description`、`occurredAt`、`scoreDelta`、`publicReason`、`reason` 和 `idempotencyKey`；`scoreDelta=0` 可只记贡献不产生流水。月度预览请求字段为 `cycleKey`、`deductionScore` 和 `reason`，只读不写。月度执行请求字段为 `cycleKey`、`deductionScore`、`confirmText=RUN_MONTHLY_DEDUCTION`、`reason` 和 `idempotencyKey`。候选确认请求字段为 `publicReason`、`reason`、`confirmText=CONFIRM_REMOVAL_CANDIDATE` 和 `idempotencyKey`。榜单重建请求字段为 `cycleKey`、`reason` 和 `idempotencyKey`。

失败降级规则为：whitelist 交接不可用、超时或结构不兼容返回 `502/48010`、`504/48011` 和 `502/48012`；profile 快照不可用、超时或结构不兼容返回 `502/48020`、`504/48021` 和 `502/48022`，公开榜单可以保留旧快照并标记 `profileSnapshotStale=true`；notification 投递失败不回滚积分主账，但必须写失败摘要和审计。审计不得泄露 Authorization、Cookie、token、profile 私有字段、whitelist 审核内部备注、内部路径、节点凭据或服务器命令。

错误码保持现有语义：字段校验失败返回 `400/40001`，分页非法返回 `400/40002`，排序非法返回 `400/40003`，未登录返回 `401/41000`，会话无效返回 `401/41001`，token 格式错误返回 `401/41003`，角色不足返回 `403/42001`，高风险确认缺失返回 `403/42003`，账户不存在返回 `404/45000`，流水不存在返回 `404/45001`，贡献不存在返回 `404/45002`，月度任务不存在返回 `404/45003`，候选不存在返回 `404/45004`，whitelist handoff 状态不可初始化返回 `409/45010`，handoff 已消费返回 `409/45011`，考勤账户已存在返回 `409/45012`，账户状态冲突返回 `409/45013`，积分越界返回 `409/45014`，流水已反转或不可反转返回 `409/45015`，月度周期已执行返回 `409/45016`，幂等冲突返回 `409/45017`，候选状态冲突返回 `409/45018`，auth 依赖不可用、超时和结构不兼容分别返回 `502/48000`、`504/48001` 和 `502/48002`，whitelist 依赖不可用、超时和结构不兼容分别返回 `502/48010`、`504/48011` 和 `502/48012`，profile 依赖不可用、超时和结构不兼容分别返回 `502/48020`、`504/48021` 和 `502/48022`，notification 必需投递不可用、超时和结构不兼容分别返回 `502/48030`、`504/48031` 和 `502/48032`，模块内部错误返回 `500/53000`，审计写入失败返回 `500/53001`，状态写入失败返回 `500/53002`，流水写入失败返回 `500/53003`。

`attendance` 的持久化必须闭环到读。`AttendancePersistence` 除写方法外必须提供 `loadAccounts`、`loadLedgers`、`loadContributions`、`loadMonthlyRuns`、`loadRemovalCandidates`、`loadLeaderboardSnapshots` 六个读方法，`NoopAttendancePersistence` 一律返回空集合。模块启动（`AttendanceStore` 构造）时必须用这些读方法把六张表读回内存，且是**覆盖式回读**而非合并：库里有行就以库为准整体替换内存状态，避免已被删除或归档的记录在重启后复活；读回为空（内存模式或空库首次启动）时保留原内存状态。回读必须同步重建派生索引（`userId→accountId`、`memberId→accountId`、`whitelistApplicationId→accountId`、贡献来源键去重）并推进主键序号，使重启后新建的 `att-acc-*`、`att-ledger-*` 等不会再撞已有主键。已执行的月度周期（`cycle_key` 且 `dry_run=false`）必须随 `attendance_monthly_runs` 回读，重启后不得对同一周期重复扣分（`409/45016`）。验收必须包含真库集成测试：写入账号、流水、贡献、月度结算后**重建模块实例**，断言读回来的数据与写进去的一致。

PostgreSQL 是 `attendance` 正式持久化验收依据。成功写接口必须经 `SpringBootTest` 的 `RANDOM_PORT` 通过真实 HTTP 请求进入后端，不允许用 MockMvc，不允许使用 `X-Test-Flow-Id`。测试必须覆盖积分生成、初始流水、后台调整、流水反转、贡献创建和修正、公开榜单、当前用户流水、月度预览、月度执行、移除候选确认和驳回、榜单重建、状态依赖、字段校验、认证失败、权限不足、资源不存在、状态冲突、幂等重放与冲突、下游失败降级、审计和请求日志。每个成功写接口必须用独立 SQL 查询验证 `attendance_accounts`、`attendance_ledgers`、`attendance_contributions`、`attendance_monthly_runs`、`attendance_removal_candidates` 或 `attendance_leaderboard_snapshots` 对应业务表，以及 `app_audit_logs`、`app_request_logs` 和 `app_idempotency_records`。业务表、公共审计、幂等记录和请求日志必须同事务提交，流水失败必须回滚账户余额，幂等冲突必须回滚业务变更，并在测试日志输出 `SQL evidence`。

## guide 模块接口

`guide` 由 `portal-core` 承载，路径前缀为 `/api/v1/guides`，负责指南、规则、指令和外部交流入口，共 46 个路由。公开读取接口不要求登录，但按 `visibility` 过滤：`PUBLIC` 对所有人可见，`AUTHENTICATED` 要求已登录，`MEMBER_ONLY` 要求成员身份，`ADMIN_ONLY` 要求 `HELPER`、`ADMIN` 或 `OWNER`。后台读取接口要求 `HELPER`、`ADMIN` 或 `OWNER`；后台写接口要求 `ADMIN` 或 `OWNER`；`GET /admin/ops/summary` 要求 `OWNER`。`guide` 只能使用认证上下文和 profile 快照字段判断可见性，不得直接读取 auth 或 profile 数据库表。

指南类型包括 `SERVER_RULE`、`JOIN_GUIDE`、`PLAY_GUIDE`、`PLAYER_GUIDE`、`ENGINEERING`、`ACTIVITY_GUIDE`、`COMMAND_REFERENCE`、`CLIENT_SETUP`、`JAVA_ENVIRONMENT`、`SERVER_ADDRESS`、`DOWNLOAD_ACCELERATION`、`EXTERNAL_CHANNEL`、`TROUBLESHOOTING`、`PLUGIN_GUIDE` 和 `OTHER`。受众包括 `VISITOR`、`REGISTERED_USER`、`MEMBER`、`HELPER`、`ADMIN` 和 `OPERATOR`。可见性包括 `PUBLIC`、`AUTHENTICATED`、`MEMBER_ONLY` 和 `ADMIN_ONLY`。状态包括 `DRAFT`、`PENDING_REVIEW`、`APPROVED`、`REJECTED`、`NEEDS_CHANGES`、`PUBLISHED`、`OFFLINE`、`ARCHIVED` 和 `DELETED`。状态流转规则为：`DRAFT` 可提交审核转 `PENDING_REVIEW`；`PENDING_REVIEW` 可通过转 `APPROVED`、拒绝转 `REJECTED`、要求修改转 `NEEDS_CHANGES`；`APPROVED` 可发布转 `PUBLISHED`、下线转 `OFFLINE`、退回修改转 `NEEDS_CHANGES`；`PUBLISHED` 可下线转 `OFFLINE`；`REJECTED`、`NEEDS_CHANGES` 和 `OFFLINE` 可重新提交审核转 `PENDING_REVIEW`；任意非终态可归档转 `ARCHIVED`、删除转 `DELETED`；`ARCHIVED` 和 `DELETED` 为终态，归档或删除后的编辑返回 `409/43910`。

公开读取接口包括 `GET /home`、`GET /categories`、`GET /articles`、`GET /articles/{guideId}`、`GET /articles/by-slug/{slug}`、`GET /search`、`GET /commands`、`GET /external-channels`、`GET /rules/current` 和 `GET /rules/versions/{ruleVersion}`。列表支持 `page`、`pageSize`、`keyword`、`categoryId`、`tag`、`type`、`audience`、`visibility`、`ruleVersion`、`pinned`、`includeArchived`、`expired`、`maintainerUserId` 和 `sort`。`GET /search` 使用 `q` 作为检索词，只返回已发布且当前用户可见的条目。指南详情字段包括 `guideId`、`slug`、`type`、`status`、`categoryId`、`tags`、`ruleVersion`、`pinned`、`title`、`body`、`summary`、`audience`、`visibility`、`toc`、`commandEntries`、`externalChannelIds`、`visibleFrom`、`visibleUntil`、`verifiedAt`、`expiresAt`、`maintainer`、`currentVersion`、`createdAt` 和 `updatedAt`。`toc` 每项含 `title`、`anchor`、`level` 和 `sortOrder`；`commandEntries` 每项含 `command`、`usage` 和 `permissionHint`。指南不存在返回 `404/43900`，slug 不存在返回 `404/43900`，规则版本不存在返回 `404/43902`。反馈接口为 `POST /articles/{guideId}/feedback`，请求字段为 `type`、可选 `message` 和可选 `idempotencyKey`；反馈类型包括 `HELPFUL`、`NOT_HELPFUL`、`OUTDATED`、`BROKEN_LINK`、`UNCLEAR_STEP`、`WRONG_COMMAND` 和 `OTHER`，成功返回 `201` 并记录 `GUIDE_FEEDBACK_CREATED`，审计写入失败返回 `500/51900`。

后台指南接口包括 `GET /admin/articles`、`GET /admin/articles/{guideId}`、`POST /admin/articles`、`PATCH /admin/articles/{guideId}`、`PATCH /admin/articles/{guideId}/submit-review`、`PATCH /admin/articles/{guideId}/approve`、`PATCH /admin/articles/{guideId}/reject`、`PATCH /admin/articles/{guideId}/request-changes`、`PATCH /admin/articles/{guideId}/publish`、`PATCH /admin/articles/{guideId}/offline`、`PATCH /admin/articles/{guideId}/archive`、`PATCH /admin/articles/{guideId}/delete`、`GET /admin/articles/{guideId}/versions`、`GET /admin/articles/{guideId}/versions/{version}`、`PATCH /admin/articles/{guideId}/versions/{version}/restore` 和 `GET /admin/articles/{guideId}/audit-logs`。`POST /admin/articles` 请求字段必须有 `slug`、`type`、`categoryId`、`title`、`body` 和 `reason`，可选 `tags`、`audience`、`visibility`、`pinned`、`toc`、`commandEntries`、`externalChannelIds`、`ruleVersion`、`summary`、`visibleFrom`、`visibleUntil`、`verifiedAt`、`expiresAt` 和 `idempotencyKey`，成功返回 `201` 并记录 `GUIDE_CREATED`；slug 冲突返回 `409/43911`，分类不存在返回 `404/43901` 或请求校验失败 `400/40001`，`ruleVersion` 与已有指南冲突返回 `409/43913`。`PATCH /admin/articles/{guideId}` 允许修改 `slug`、`type`、`title`、`body`、`categoryId`、`tags`、`audience`、`visibility`、`pinned`、`toc`、`commandEntries`、`externalChannelIds`、`ruleVersion`、`summary`、`visibleFrom`、`visibleUntil`、`verifiedAt`、`expiresAt` 和 `adminNote`，必须带 `reason`，成功记录 `GUIDE_UPDATED`。所有状态流转接口请求字段必须有 `reason`，可选 `idempotencyKey`；`reject` 和 `request-changes` 还必须带 `reviewOpinion` 和 `publicComment`，缺失返回 `400/40001`；成功分别记录 `GUIDE_PUBLISHED` 和对应流转审计，状态不允许返回 `409/43910`。

版本接口为 `GET /admin/articles/{guideId}/versions` 和 `GET /admin/articles/{guideId}/versions/{version}`，分别返回版本列表和单个版本快照，含变更动作、操作者、变更原因和时间。恢复接口为 `PATCH /admin/articles/{guideId}/versions/{version}/restore`，请求字段必须有 `reason`，可选 `idempotencyKey`，恢复后版本号自增并记录 `GUIDE_VERSION_RESTORED`；恢复后与原内容冲突返回 `409/43914`，版本不存在返回 `404/43902`。

分类接口包括 `GET /admin/categories`、`POST /admin/categories`、`PATCH /admin/categories/{categoryId}` 和 `PATCH /admin/categories/{categoryId}/archive`。分类字段包括 `categoryId`、`name`、`slug`、`description`、`icon`、`sortOrder`、`enabled`、`archived`、`createdAt` 和 `updatedAt`。创建请求字段必须有 `name`、`slug` 和 `reason`，可选 `description`、`icon`、`sortOrder` 和 `idempotencyKey`，成功记录 `GUIDE_CATEGORY_CREATED`；`sortOrder` 非数字返回 `400/40001`，`slug` 冲突返回 `409/43911`。修改请求字段必须有 `reason`，可改 `name`、`slug`、`description`、`icon`、`sortOrder` 和 `enabled`，成功记录 `GUIDE_CATEGORY_UPDATED`，幂等键重复但指纹不同返回 `409/43914`。归档请求字段必须有 `reason`，成功记录 `GUIDE_CATEGORY_ARCHIVED`；仍被非归档指南使用的分类不能归档，返回 `409/43915`。

外部交流入口接口包括 `GET /admin/external-channels`、`POST /admin/external-channels`、`PATCH /admin/external-channels/{channelId}`、`PATCH /admin/external-channels/{channelId}/enable`、`PATCH /admin/external-channels/{channelId}/disable` 和 `PATCH /admin/external-channels/{channelId}/archive`。入口字段包括 `channelId`、`name`、`type`、`entryUrl`、`entryHint`、`purpose`、`visibility`、`status`、`createdAt` 和 `updatedAt`；`type` 包括 `OOPZ`、`QQ_GROUP`、`IN_GAME_CHAT`、`DISCORD`、`WEBSITE` 和 `OTHER`；状态包括 `ENABLED`、`DISABLED` 和 `ARCHIVED`。创建请求字段必须有 `name`、`type`、`entryUrl`、`purpose` 和 `reason`，可选 `entryHint`、`visibility` 和 `idempotencyKey`，成功记录 `GUIDE_CHANNEL_CREATED`；`visibility` 非法返回 `400/40001`，名称或入口地址冲突返回 `409/43911`。修改请求字段必须有 `reason`，成功记录 `GUIDE_CHANNEL_UPDATED`。启用、禁用和归档分别记录 `GUIDE_CHANNEL_UPDATED`，入口不存在返回 `404/43903`，仍被指南引用时不能归档返回 `409/43915`。

反馈管理接口包括 `GET /admin/feedback`、`PATCH /admin/feedback/{feedbackId}/resolve` 和 `PATCH /admin/feedback/{feedbackId}/ignore`。反馈状态包括 `OPEN`、`RESOLVED` 和 `IGNORED`。列表支持 `page`、`pageSize`、`type`、`status` 和 `sort`。处理接口请求字段必须有 `reason`，可带 `resolutionNote`，成功记录 `GUIDE_FEEDBACK_CREATED` 之外的对应流转记录，反馈不存在返回 `404/43904`。运维摘要接口 `GET /admin/ops/summary` 返回模块运行态，必须显式列出 `productionGaps` 为 `PERSISTENT_STORAGE_NOT_ENABLED`、`REAL_CROSS_SERVICE_HTTP_NOT_ENABLED` 和 `GATEWAY_INTERNAL_SIGNATURE_NOT_ENABLED`，`storageMode` 当前为 `IN_MEMORY`，`authAdapterMode`、`profileAdapterMode`、`notificationAdapterMode`、`resourceAdapterMode` 和 `serverStatusAdapterMode` 当前为 `TEST_STUB`。

写接口幂等使用请求体内 `idempotencyKey`，作用域按操作类型区分，格式为调用者身份加动作加目标标识加幂等键。同一操作者、同一作用域、同一幂等键和同一请求指纹必须返回原响应；同键不同指纹返回 `409/43914`。

**字段清空语义（2026-12-15 补，适用于 guide / content / changelog 等所有 PATCH 类接口）**：PATCH 请求体里**不出现某个键**时后端按「保留旧值」处理（`GuideModule.optionalString` 在 `!body.containsKey(key)` 时返回旧值；`ContentModule` 同理；`ChangelogModule.text()` 只在值为 `null` 时回落旧值）。因此：

- 要**清空**一个可选文本字段（`summary`、`body`、`description` 等），前端必须显式传**空字符串 `''`**，不能写 `value.trim() || undefined` —— 那会让键在 JSON 序列化后消失，后端保留旧值，用户以为清空了其实没改。
- 要**清空** `categoryId`，前端必须显式传 `null`；传 `''` 会被 `ContentModule.validateCategoryAndTags` 当成 categoryId 去查分类而返回 `404/43401 category not found`。
- 前端编辑页的保存载荷按此写；`docs/api-reference.md` 的接口契约以本段为准。

错误码保持现有语义：字段校验失败 `400/40001`，分页非法 `400/40002`，排序非法 `400/40003`，未登录 `401/41000`，token 格式错误 `401/41003`，角色不足 `403/42001`，指南不存在 `404/43900`，分类不存在 `404/43901`，版本不存在 `404/43902`，入口不存在 `404/43903`，反馈不存在 `404/43904`，状态冲突 `409/43910`，slug 或分类或入口冲突 `409/43911`，规则版本冲突 `409/43913`，幂等冲突 `409/43914`，分类或入口仍被使用 `409/43915`，auth 依赖不可用或超时或结构不兼容分别返回 `502/46940`、`504/46941` 和 `502/46942`，profile 依赖不可用或超时或结构不兼容分别返回 `502/46950`、`504/46951` 和 `502/46952`，notification 不可用或超时分别返回 `502/46960` 和 `504/46961`，审计写入失败 `500/51901`，反馈审计写入失败 `500/51900`。

**站内通知的 `actionUrl` 口径（2026-12-17 补）**：指南通知的收件人与跳转端必须配套——发给管理员/协助者（`OWNER`/`ADMIN`/`HELPER`）的「有新的指南投稿待审核」「指南有修改」「指南有撤回」「指南收到一条修正建议」一律跳后台：`/admin/guides/{guideId}`（反馈类 `/admin/guides/feedback`）。投稿稿件提交后仍在 `PENDING_REVIEW`/`NEEDS_CHANGES`/`REJECTED`，公开详情 `GET /articles/{guideId}` 只放行 `PUBLISHED` 且 `PUBLIC`（否则 `404/43900`），点 `/guides/{guideId}` 只会得到「这篇指南不存在，或还没有公开」。发给投稿/反馈作者的「你的指南修正建议已处理」仍跳 `/guides/{guideId}`（该指南已公开）。验收点：管理员收件箱里任何指向 `/guides/<id>` 且 `source_module=GUIDE` 的条目都是缺陷（可用 SQL 按 `action_url like '/guides/%' and source_module='GUIDE'` 自查，2026-12-17 实测库里 8 条全是在 `PENDING_REVIEW` 阶段发的投稿通知）。

`guide` 当前只完成接口、契约测试和依赖降级边界，尚未进入正式 PostgreSQL 持久化阶段：`backend/src/main/resources/db/migration` 下没有 `guide` 迁移，`GET /admin/ops/summary` 自报 `PERSISTENT_STORAGE_NOT_ENABLED`。按仓库开发闭环，`guide` 的正式验收必须在补齐 Flyway 迁移、把契约测试升级为 `SpringBootTest` 加 `RANDOM_PORT` 的真实 HTTP 加 SQL 校验后重新完成，验收口径与其他已落库模块一致：业务表写入、`app_audit_logs`、`app_request_logs`、`app_idempotency_records` 同事务提交，并在测试日志输出 `SQL evidence`。

## material 模块接口

`material` 由 `portal-core` 承载，路径前缀为 `/api/v1/materials`，负责素材投稿、展示、精选、审核和授权，共 32 个路由。公开读取接口不要求登录，只展示 `visibility=PUBLIC` 且状态为 `APPROVED`、`FEATURED` 或 `PENDING_REVIEW` 中允许公开的条目。当前用户接口要求已登录，且要求 profile 成员状态不是 `SUSPENDED`，否则返回 `403/42001`。后台接口要求 `HELPER`、`ADMIN` 或 `OWNER`；后台写接口要求 `ADMIN` 或 `OWNER`；`GET /admin/ops/summary` 要求 `OWNER`。

素材状态包括 `DRAFT`、`PENDING_UPLOAD`、`PENDING_REVIEW`、`APPROVED`、`FEATURED`、`REJECTED`、`NEEDS_CHANGES`、`OFFLINE`、`ARCHIVED` 和 `DELETED`。状态流转规则为：`DRAFT` 或 `NEEDS_CHANGES` 可提交审核转 `PENDING_REVIEW`；`PENDING_UPLOAD` 在上传完成后转 `DRAFT` 或直接转 `PENDING_REVIEW`；`PENDING_REVIEW` 可通过转 `APPROVED`、拒绝转 `REJECTED`、要求修改转 `NEEDS_CHANGES`；`APPROVED` 可精选转 `FEATURED`、下线转 `OFFLINE`；`FEATURED` 可取消精选回 `APPROVED`、下线转 `OFFLINE`；`REJECTED`、`NEEDS_CHANGES` 和 `OFFLINE` 可重新提交转 `PENDING_REVIEW` 或重新投稿；用户只能在 `DRAFT`、`REJECTED`、`NEEDS_CHANGES` 状态修改或撤回自己的投稿；`ARCHIVED` 和 `DELETED` 为终态。素材类型包括 `IMAGE`、`VIDEO`、`BUILD_SCREENSHOT`、`PROJECT_RECORD`、`EVENT_MEMORY`、`DOCUMENT_ATTACHMENT` 和 `OTHER`。附件安全状态包括 `SCANNING`、`SAFE`、`REJECTED` 和 `QUARANTINED`。

公开读取接口包括 `GET /featured`、`GET /{materialId}`、`GET /by-slug/{slug}`、`GET /categories` 和 `GET /{materialId}/assets`。

**前端消费口径（2026-12-14）**：素材详情页 `/materials/:materialId` 走 `GET /{materialId}`，字段由 `api/modules/public.ts` 的 `getMaterialDetail` 归一后交给页面。详情独有 `description`、`assets[]`（含 `publicAssetUrl` 直链，前端不拼路径）和 `license`（`licenseType` / `creditText` / `sourceUrl` / `allowDerivativeUse` / `allowHomepageFeature` / `authorConfirmed`）。

排查记录：此前一度判断「素材没有详情接口」，依据是 `GET /materials/assets` 返回 404 —— 那是**列表路径**，不是详情路径。判据应是先 `GET /materials` 拿一个真实 `materialId`，再 `GET /materials/{materialId}` 看是否 200；只看 `endpoints.ts` 里有没有路径不够（那张表写的是「打算调什么」），只看某个猜出来的路径 404 也不够。列表支持 `page`、`pageSize`、`keyword`、`categoryId`、`tag`、`kind`、`visibility`、`sort` 等过滤。素材字段包括 `materialId`、`slug`、`title`、`summary`、`description`、`kind`、`categoryId`、`tags`、`coverAssetId`、`status`、`visibility`、`authorUserId`、`ownerUserId`、`creditText`、`license`、`licenseType`、`allowDerivativeUse`、`allowHomepageFeature`、`visibleFrom`、`visibleUntil`、`createdAt` 和 `updatedAt`。附件字段包括 `assetId`、`mimeType`、`extension`、`fileSizeBytes`、`width`、`height`、`durationSeconds`、`checksumSha256`、`assetStatus` 和 `securityRejectReason`。素材不存在返回 `404/43700`，附件不存在返回 `404/43702`，分类不存在返回 `404/43703`。

投稿接口包括 `POST /me/upload-sessions`、`PATCH /me/upload-sessions/{uploadSessionId}/complete`、`POST /me/submissions`、`GET /me/submissions`、`GET /me/submissions/{materialId}`、`PATCH /me/submissions/{materialId}`、`PATCH /me/submissions/{materialId}/submit-review`、`PATCH /me/submissions/{materialId}/withdraw` 和 `PATCH /me/submissions/{materialId}/resubmit`。上传会话创建请求字段包括 `kind`、`expectedFileNames`、`expectedMimeTypes` 和可选 `maxFileSizeBytes`，成功返回 `uploadTicket` 并记录 `MATERIAL_UPLOAD_SESSION_CREATED`；`kind` 非法返回 `400/40001`。上传完成接口请求字段为 `files`，每项含 `name`、`mimeType`、`fileSizeBytes`、`checksumSha256`，成功记录 `MATERIAL_UPLOAD_COMPLETED`；会话不存在返回 `404/43701`，会话已完成返回 `409/43710`，校验和不匹配返回 `409/43712`，扩展名不匹配或危险文件或文件过大或文件数量非法返回 `400/43712`，许可证缺失或不允许首页精选返回 `400/43713`。创建投稿请求字段包括 `title`、`summary`、`kind`、`categoryId`、`assetIds` 和必须有 `reason` 或可选 `idempotencyKey`，可选 `description`、`tags`、`creditText`、`license`、`licenseType`、`allowDerivativeUse`、`allowHomepageFeature`、`visibility`、`visibleFrom` 和 `visibleUntil`，成功返回 `201` 并记录 `MATERIAL_CREATED`；slug 冲突返回 `409/43711`。修改投稿请求字段必须有 `reason`，可改 `title`、`summary`、`description`、`categoryId`、`tags`、`assetIds`、`creditText`、`license`、`visibility` 等，成功记录 `MATERIAL_UPDATED`；状态不允许修改返回 `409/43710`。提交审核、撤回和重新投稿请求字段必须有 `reason`，成功分别记录 `MATERIAL_SUBMITTED`、`MATERIAL_WITHDRAWN` 和 `MATERIAL_RESUBMITTED`。

后台素材接口包括 `GET /admin/items`、`GET /admin/items/{materialId}`、`PATCH /admin/items/{materialId}/approve`、`PATCH /admin/items/{materialId}/reject`、`PATCH /admin/items/{materialId}/request-changes`、`PATCH /admin/items/{materialId}/feature`、`PATCH /admin/items/{materialId}/unfeature`、`PATCH /admin/items/{materialId}/offline`、`PATCH /admin/items/{materialId}/archive`、`PATCH /admin/items/{materialId}/delete` 和 `GET /admin/items/{materialId}/audit-logs`。列表支持 `page`、`pageSize`、`keyword`、`categoryId`、`status`、`visibility`、`authorUserId`、`ownerUserId`、`assetStatus`、`kind`、`mimeType`、`extension`、`from`、`to`、`includeArchived` 和 `sort`。审核通过与精选、取消精选分别记录 `MATERIAL_UPDATED` 和 `MATERIAL_FEATURED`；拒绝和要求修改请求字段必须有 `reason`、`reviewOpinion` 和 `publicComment`，缺失返回 `400/40001`；审核、下线、归档和删除都要求 `reason`，状态不允许返回 `409/43710`。

分类接口包括 `GET /admin/categories`、`POST /admin/categories`、`PATCH /admin/categories/{categoryId}` 和 `PATCH /admin/categories/{categoryId}/archive`。分类字段包括 `categoryId`、`name`、`slug`、`description`、`icon`、`sortOrder`、`enabled`、`archived`、`createdAt` 和 `updatedAt`。创建和修改请求字段必须有 `reason`，成功分别记录 `MATERIAL_CATEGORY_CREATED` 和 `MATERIAL_CATEGORY_UPDATED`；slug 冲突返回 `409/43711`。归档成功记录 `MATERIAL_CATEGORY_ARCHIVED`，仍被素材使用返回 `409/43710`。附件管理接口包括 `GET /admin/assets` 和 `PATCH /admin/assets/{assetId}/security-status`，后者请求字段必须有 `assetStatus`、`securityRejectReason` 和 `reason`，成功记录 `MATERIAL_ASSET_SECURITY_UPDATED`；`assetStatus` 非法返回 `400/40001`，附件不存在返回 `404/43702`。

写接口幂等使用请求体内 `idempotencyKey`，作用域按操作类型区分。同一操作者、同一作用域、同一幂等键和同一请求指纹必须返回原响应；同键不同指纹返回 `409/43711`。

错误码保持现有语义：字段校验失败 `400/40001`，分页非法 `400/40002`，排序非法 `400/40003`，未登录 `401/41000`，token 格式错误 `401/41003`，角色不足或成员被暂停 `403/42001`，素材不存在 `404/43700`，上传会话或上传凭证无效 `404/43701`，附件不存在 `404/43702`，分类不存在 `404/43703`，状态不允许或上传会话已完成 `409/43710`，slug 或分类冲突 `409/43711`，幂等冲突 `409/43714`，附件安全状态不允许上线 `409/43715`，分类仍被素材使用 `409/43716`，校验和不匹配或危险文件或扩展名不合法或文件过大或文件数量非法 `400/43712`，许可证缺失、来源地址缺失或许可不允许精选 `400/43713`，auth 依赖不可用或超时或结构不兼容分别返回 `502/46700`、`504/46701` 和 `502/46702`，profile 依赖不可用或超时或结构不兼容分别返回 `502/46710`、`504/46711` 和 `502/46712`，notification 不可用或超时或收件人缺失分别返回 `502/46720`、`504/46721` 和 `502/46722`，对象存储不可用或超时分别返回 `502/46730` 和 `504/46731`，素材内部错误 `500/51700`，审计写入失败 `500/51701`，上传记录写入失败 `500/51702`。

`material` 当前同样只完成接口、契约测试和依赖降级边界，尚未进入正式 PostgreSQL 持久化阶段：迁移目录没有 `material` 迁移，运维摘要自报 `productionGaps` 包含 `PERSISTENT_STORAGE_NOT_ENABLED`、`REAL_AUTH_ADAPTER_NOT_ENABLED`、`REAL_PROFILE_ADAPTER_NOT_ENABLED`、`REAL_NOTIFICATION_ADAPTER_NOT_ENABLED`、`REAL_OBJECT_STORAGE_NOT_ENABLED` 和 `GATEWAY_INTERNAL_SIGNATURE_NOT_ENABLED`。正式验收必须在补齐 Flyway 迁移、真实对象存储适配和真实 HTTP 加 SQL 校验后重新完成。

## online-map 模块接口

`online-map` 由 `portal-core` 承载，路径前缀为 `/api/v1/online-map`，负责在线地图 provider、世界、图层、marker、区域、嵌入配置和健康快照，共 34 个路由。公开读取接口不要求登录，只返回 `publicVisible=true` 的 provider、世界、图层、marker 和区域。后台读取接口要求 `HELPER`、`ADMIN` 或 `OWNER`；后台写接口要求 `ADMIN` 或 `OWNER`；provider 健康刷新等运维动作要求 `NODE_WRITE` 能力点，高风险动作要求 `HIGH_RISK_APPROVE` 并带二次确认，否则返回 `403/42003`。`GET /admin/ops/summary` 要求 `OWNER`。

地图渲染状态包括 `READY`、`RENDERING`、`STALE`、`FAILED` 和 `UNKNOWN`；provider 健康状态包括 `ENABLED` 和 `DEGRADED`；图层类型包括 `SHAPE` 和 `EXTRUDE`；图层几何维度包括 `2D` 和 `3D`。provider 字段包括 `providerId`、`displayName`、`providerType`、`publicBaseUrl`、`secretKey`、`allowedOrigins`、`publicVisible`、`status`、`healthStatus`、`lastRenderedAt`、`iconRef`、`adminNote`、`createdAt` 和 `updatedAt`。世界字段包括 `worldId`、`providerId`、`worldName`、`sourceWorldKey`、`dimension`、`enabled`、`publicVisible`、`renderStatus`、`center`、`bounds`、`minY`、`maxY`、`createdAt` 和 `updatedAt`。图层字段包括 `layerId`、`worldId`、`providerId`、`displayName`、`layerType`、`visibility`、`sortOrder`、`defaultVisible`、`toggleable`、`styleSummary`、`contentRef`、`status` 和 `archived`。marker 字段包括 `markerId`、`layerId`、`worldId`、`providerId`、`markerType`、`title`、`position`、`summary`、`iconRef`、`sourceModule`、`sourceRef`、`status` 和 `archived`。区域字段包括 `regionId`、`layerId`、`worldId`、`providerId`、`name`、`points`、`minZ`、`maxZ`、`bounds`、`sourceModule`、`status` 和 `archived`。

公开读取接口包括 `GET /health`、`GET /overview`、`GET /providers`、`GET /providers/{providerId}`、`GET /worlds`、`GET /layers`、`GET /markers`、`GET /regions` 和 `GET /embed`。`GET /providers` 支持 `keyword`、`providerType`、`healthStatus` 和 `sort`；`GET /worlds` 支持 `keyword`、`providerId`、`dimension`、`renderStatus` 和 `sort`；`GET /layers` 支持 `keyword`、`providerId`、`worldId`、`layerType`、`visibility` 和 `sort`；`GET /markers` 和 `GET /regions` 支持 `keyword`、`providerId`、`worldId`、`layerId`、`markerType`、`sourceModule`、`bounds`、`from`、`to` 和 `sort`。`GET /embed` 需要 `providerId`，可选 `worldId` 和 `origin`；`origin` 不在 `allowedOrigins` 白名单内返回 `400/49715`。provider 不存在返回 `404/49700`，世界不存在返回 `404/49701`，图层不存在返回 `404/49702`，marker 不存在返回 `404/49703`，区域不存在返回 `404/49704`。

后台接口包括 `GET /admin/ops/summary`、`GET /admin/providers`、`GET /admin/providers/{providerId}`、`POST /admin/providers`、`PATCH /admin/providers/{providerId}`、`PATCH /admin/providers/{providerId}/enable`、`PATCH /admin/providers/{providerId}/disable`、`PATCH /admin/providers/{providerId}/archive`、`POST /admin/providers/{providerId}/health/refresh`、`GET /admin/providers/{providerId}/health/snapshots`、`GET /admin/worlds`、`PUT /admin/worlds/{worldId}`、`GET /admin/layers`、`POST /admin/layers`、`PATCH /admin/layers/{layerId}`、`PATCH /admin/layers/{layerId}/archive`、`GET /admin/markers`、`POST /admin/markers`、`PATCH /admin/markers/{markerId}`、`PATCH /admin/markers/{markerId}/archive`、`GET /admin/regions`、`POST /admin/regions`、`PATCH /admin/regions/{regionId}`、`PATCH /admin/regions/{regionId}/archive` 和 `GET /admin/audit-logs`。provider 创建和修改请求字段包括 `displayName`、`providerType`、`publicBaseUrl`、`allowedOrigins`、`publicVisible`、`iconRef`、`secretKey`、`adminNote`、`reason` 和 `idempotencyKey`，成功分别记录 `MAP_PROVIDER_CREATED` 和 `MAP_PROVIDER_UPDATED`；`publicBaseUrl` 不在允许域名内返回 `400/49713`，域名冲突返回 `409/49711`。启用、禁用和归档分别记录 `MAP_PROVIDER_ENABLED`、`MAP_PROVIDER_DISABLED` 和 `MAP_PROVIDER_ARCHIVED`，状态冲突返回 `409/49710`；仍被公开世界引用的 provider 不能归档，返回 `409/49717`。健康刷新记录 `MAP_PROVIDER_HEALTH_REFRESHED`，同一 provider 在冷却窗口内重复刷新返回 `429/49716`，健康快照写入失败返回 `500/55603`。

世界保存接口为 `PUT /admin/worlds/{worldId}`，请求字段包括 `providerId`、`worldName`、`sourceWorldKey`、`dimension`、`enabled`、`publicVisible`、`renderStatus`、`center`、`bounds`、`minY`、`maxY`、`reason` 和 `idempotencyKey`，成功记录 `MAP_WORLD_SAVED`；`minY` 大于 `maxY`、坐标或包围盒或 marker 或区域点集非法返回 `400/49714`。图层创建和修改请求字段包括 `worldId`、`providerId`、`displayName`、`layerType`、`visibility`、`sortOrder`、`defaultVisible`、`toggleable`、`styleSummary`、`contentRef`、`reason` 和 `idempotencyKey`，成功分别记录 `MAP_LAYER_CREATED` 和 `MAP_LAYER_UPDATED`；图层世界不匹配返回 `400/40001`。marker 创建和修改请求字段包括 `layerId`、`worldId`、`markerType`、`title`、`position`、`summary`、`iconRef`、`sourceModule`、`sourceRef`、`reason` 和 `idempotencyKey`，成功分别记录 `MAP_MARKER_CREATED` 和 `MAP_MARKER_UPDATED`。区域创建和修改请求字段包括 `layerId`、`worldId`、`name`、`points`、`minZ`、`maxZ`、`reason` 和 `idempotencyKey`，成功分别记录 `MAP_REGION_CREATED` 和 `MAP_REGION_UPDATED`。图层、marker 和区域的归档分别记录 `MAP_LAYER_ARCHIVED`、`MAP_MARKER_ARCHIVED` 和 `MAP_REGION_ARCHIVED`，状态冲突统一返回 `409/49710`。

审计查询接口为 `GET /admin/audit-logs`，支持 `page`、`pageSize`、`action`、`actorUserId`、`providerId`、`layerId`、`markerId`、`regionId`、`targetType`、`targetId`、`result`、`riskLevel`、`from`、`to` 和 `sort`。审计字段与其他模块一致，至少包括 `id`、`requestId`、`actorUserId`、`actorRole`、`actorPermissions`、`sourceIp`、`targetType`、`targetId`、`action`、`riskLevel`、`reason`、`paramsSummary`、`beforeState`、`afterState`、`result`、`failureReason` 和 `createdAt`，且不得泄露 `secretKey`、`mapAdminPassword`、`smtpPassword`、`cloudreveToken` 等敏感字段。

写接口幂等使用请求体内 `idempotencyKey`，作用域按操作类型区分。同一操作者、同一作用域、同一幂等键和同一请求指纹必须返回原响应；同键不同指纹返回 `409/49712`。

错误码保持现有语义：字段校验失败 `400/40001`，分页非法 `400/40002`，排序非法 `400/40003`，未登录 `401/41000`，token 格式错误 `401/41003`，角色不足 `403/42001`，能力点不足 `403/42002`，高风险二次确认缺失 `403/42003`，provider 不存在 `404/49700`，世界不存在 `404/49701`，图层不存在 `404/49702`，marker 不存在 `404/49703`，区域不存在 `404/49704`，状态冲突 `409/49710`，provider 域名冲突 `409/49711`，幂等冲突 `409/49712`，目标地址不在允许范围 `400/49713`，坐标或高度或包围盒非法 `400/49714`，嵌入来源不在白名单 `400/49715`，健康刷新冷却中 `409/49716`，provider 仍有公开子对象 `409/49717`，auth 依赖不可用或超时或结构不兼容分别返回 `502/46820`、`504/46821` 和 `502/46822`，server-status 依赖不可用 `502/46800`，ops-control 依赖不可用 `502/46810`，模块内部错误 `500/55600`，审计写入失败 `500/55601`，健康快照写入失败 `500/55603`。

`online-map` 的元数据（provider、世界、图层、marker、区域、健康快照）已经落 PostgreSQL：迁移 `V35__create_onlinemap_snapshot.sql` 建 `online_map_snapshot` 单行 jsonb 快照（主键固定 `default`），写请求响应 2xx 后由 `OnlineMapSnapshotFlushFilter` 整包覆盖写，启动时 `@PostConstruct` 先回读快照 —— 有快照就不再写入 seed 的两条演示数据。`GET /admin/ops/summary` 的 `storageMode` 在数据库可用时为 `POSTGRESQL_PRIMARY`，无 JDBC 的切片测试仍是 `IN_MEMORY`。`productionGaps` 里的 `REAL_PERSISTENCE_NOT_CONNECTED` 只在这类无数据库上下文时出现；`REAL_PROVIDER_HTTP_NOT_CONNECTED`、`REAL_MARKER_SYNC_NOT_CONNECTED`、`REAL_TILE_PROXY_FORBIDDEN` 和 `REAL_DEPENDENCY_HTTP_NOT_CONNECTED` 仍是真实缺口（还没有接真实地图服务商的 HTTP 适配与 marker 同步）。正式验收仍需在真实 provider HTTP 适配、真实 tile 代理和真实 HTTP 加 SQL 校验补齐后重新完成。

## 站内搜索接口

`GET /api/v1/search` 公开只读，无需登录。

请求参数：`q`（检索词，可空；空串返回空结果）、`limit`（每种类型返回条数，默认 10）。

响应 `data` 字段：`keyword`（原样回显）、`total`（命中总数）、`groups[]`。`groups` 按 scope 保序分组，每项含 `scope` 与 `items[]`。

### 索引覆盖范围（2026-12-14 扩充后）

| scope | 来源 | 可见口径 | 前端跳转 |
|---|---|---|---|
| `content` | 公告 / 内容模块 | 已发布且公开 | `/announcements/{id}` |
| `guide` | 指南模块 | `isPublicVisible`（已发布 + `PUBLIC` + 分类可用 + 在可见期内） | `/guides/{guideId}` |
| `post` | 社区帖子 | 已通过审核且公开 | `/community/posts/{postId}` |
| `activity` | 活动模块（2026-12-14 新增） | 与 `/sitemap.xml` 同源：`isPublicVisible` | `/activities/{activityId}` |
| `changelog` | 更新日志（2026-12-14 新增） | 与 `/sitemap.xml` 同源：`PUBLISHED` + `PUBLIC` | `/changelog/{releaseId}` |
| `resource` | 资源库（2026-12-14 新增） | 与 `/resources` 列表同源：`isPublicVisible`（`PUBLISHED` + 非 `ADMIN_ONLY` + 在 `visibleFrom` / `visibleUntil` 窗口内） | `/resources/{resourceId}` |

`resource` 文档的可检索字段：`title` 走标题索引（含拼音三形态），`summary`、`description`、`category`（分类名）、`type`（资源类型枚举）、`tags` 走附加文本。**分类名进索引是刻意的**：搜「材质包」要能带出该分类下的全部资源，哪怕某个资源的标题里没有这三个字；这与云盘那边「不要把 kind 放进可检索字段」是相反取舍——`kind` 每条都一样是噪音，分类名有区分度。`payload` 回传 `id`、`kind`、`title`、`slug`、`summary`、`type`、`categoryName`、`tags`、`updatedAt`、`url`。

`ADMIN_ONLY` 的资源**不进索引**：公开详情对它是 `404/43600`，索引里若留着它，用户搜得到、点进去 404，比搜不到更糟。这条由 `ResourceStore.indexDocs()` 与 `publicResources` 共用同一个 `isPublicVisible` 保证，不靠调用方自觉。

**验收口径**：新增一个内容域必须同时满足三条 —— ①`indexDocs()` 的过滤口径与公开列表/sitemap 同源（搜到点进去 404 比搜不到更糟）；②索引 `url` 必须指向前端真实存在的路由；③拿**只出现在正文**的词验证（标题里就有的词会掩盖 body 未入索引）。

索引重建自动触发：`ensureIndexed` 的指纹取「id + 标题 + extra 全文」，新增文档会改指纹自动重建，不需要手动清索引卷；只有改**索引字段结构**才需要清空。
## 站点发现接口（sitemap / robots / feed）

这三个接口必须挂在站点根路径，不进入 `/api/v1` 前缀，也不需要登录；它们只服务搜索引擎与 RSS 阅读器，不参与业务契约。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/sitemap.xml` | 站点地图。收录首页、公开公告、公开指南、公开活动、公开更新日志；每条带 `loc`，有更新时间时带 `lastmod`（ISO-8601）。 |
| GET | `/robots.txt` | 放行 `/`，禁止 `/admin`、`/me`、`/ops`、`/api/`，并给出 `Sitemap:` 绝对地址。 |
| GET | `/feed.xml` | RSS 2.0，按更新时间倒序取最近 20 条公开内容。字段为 `title`、`link`、`guid`、`description`、`pubDate`。 |

站点根地址由配置 `beiming.site.base-url` 提供，默认 `https://beiming.games`；本地联调可在 `application.yml` 或环境变量覆盖。条目来源由各模块实现 `cn.beiming.core.SiteEntrySource` 提供，聚合层通过 `ApplicationContext` 运行时取 bean，避免跨模块构造器依赖成环。

边界：sitemap 只收录有前台详情页的内容类型（公告走 `/announcements/{id}`，其它内容类型没有详情路由，不收录）；详情页的运行时 `og:*` 由前端 `useDocumentMeta` 写入，服务端不提供 SSR。

## 模块健康与自检端点

各聚合模块还暴露一组探活与自检端点，供后台「模块状态」页和运维脚本使用，不参与业务契约，返回统一信封。

- 存活探针（不要求登录）：`/api/v1/admission-core/health`、`/api/v1/alerting/health`、`/api/v1/backup-recovery/health`、`/api/v1/business-core/health`、`/api/v1/cloudreve-sync/health`、`/api/v1/cross-platform-notification/health`、`/api/v1/engagement-core/health`、`/api/v1/gateway/health`、`/api/v1/online-map/health`、`/api/v1/ops-core/health`、`/api/v1/ops-image-market/health`、`/api/v1/plugin-integration/health`、`/api/v1/portal-core/health`。字段包括 `status`、`service`、`livenessStatus`、`readinessProbePath`、`startupProbePath`、`storageMode`。
- 就绪自检（`ADMIN` 或 `OWNER`）：`GET /api/v1/business-core/admin/production-readiness`、`GET /api/v1/engagement-core/admin/production-readiness`、`GET /api/v1/ops-core/admin/readiness`、`GET /api/v1/portal-core/admin/readiness`、`GET /api/v1/unified-backend/admin/readiness`。
- 冒烟与拓扑（`ADMIN` 或 `OWNER`）：`POST /api/v1/ops-core/admin/http-smoke/run`、`POST /api/v1/portal-core/admin/http-smoke/run`、`POST /api/v1/unified-backend/admin/http-smoke/run`、`GET /api/v1/unified-backend/admin/mounts`、`GET /api/v1/gateway/admin/upstreams`、`GET /api/v1/gateway/admin/request-logs`、`GET /api/v1/gateway/admin/runtime-topology`。

## 受控生产入口字段

统一后端 readiness 可以暴露生产入口、旧入口退役、外部入口和审计观测相关状态字段。当前这些字段只代表仓库内运行态和外部证据接收状态，不代表真实生产切流完成。

`apiGatewayControlledRetirementStatus=BLOCKED_BY_API_GATEWAY_RETIREMENT_RECEIPT_NOT_PROVIDED` 表示旧入口退役收据未提供，对应仓库外证据引用 `EXTERNAL_EVIDENCE_REF:API_GATEWAY_RETIREMENT_RECEIPT`。

`apiGatewayExternalRetirementEvidenceStatus=BLOCKED_BY_EXTERNAL_API_GATEWAY_RETIREMENT_EVIDENCE_NOT_PROVIDED` 表示旧网关外部退役证据未提供，对应仓库外证据引用 `EXTERNAL_EVIDENCE_REF:API_GATEWAY_EXTERNAL_RETIREMENT`。

`realProductionEntrypointCutoverStatus=BLOCKED_BY_REAL_PRODUCTION_ENTRYPOINT_CUTOVER_EVIDENCE_NOT_PROVIDED` 表示真实生产入口切流证据未提供，对应仓库外证据引用 `EXTERNAL_EVIDENCE_REF:REAL_PRODUCTION_ENTRYPOINT_CUTOVER`。

`externalEntrypointCutoverEvidenceIntakeStatus=BLOCKED_BY_EXTERNAL_ENTRYPOINT_CUTOVER_EVIDENCE_NOT_PROVIDED` 表示外部入口与切流证据未提供，对应仓库外证据引用 `EXTERNAL_EVIDENCE_REF:EXTERNAL_ENTRYPOINT_CUTOVER_INTAKE`。

`localApiGatewayEntrypointRetirementStatus=PASS_LOCAL_API_GATEWAY_ENTRYPOINT_RETIRED_UNIFIED_GATEWAY_APIS_PRESERVED` 表示本地旧网关入口已经退役，统一后端 API 仍保持可用。

`productionAuditSinkPrecheckStatus=BLOCKED_BY_PERSISTENT_AUDIT_SINK_NOT_CONFIGURED` 表示生产持久化审计 sink 未配置。

外部入口与切流证据接收门禁使用 `frontendEntrypointRef`、`reverseProxyUpstreamRef`、`deploymentEntrypointRef`、`rollbackEntrypointRef`、`canaryWeightRef`、`observabilityRef` 和 `approvalRef` 记录仓库外证据引用。前端联调入口通过 `VITE_API_BASE_URL` 指向 `http://127.0.0.1:8135`，不得展示成真实生产切流完成。

历史网关行为对照只用于回滚追溯。旧网关引用为 `api-gateway:8125`，当前调用入口保持 `http://127.0.0.1:8135`，历史回滚引用不得作为默认前端入口。

没有仓库外证据时，`readyForProduction=false`、`readyToReplaceGateway=false`、`oldApiGatewayRetirementAllowed=false`、`readyToRetireBusinessCore=false`、`readyToRetireAdmissionCore=false`、`readyToRetireEngagementCore=false`、`readyToRetireOpsCore=false` 和 `readyToRetirePortalCore=false` 必须保持。`api-gateway-service` 只作为历史回滚引用，当前入口保持 `backend:8135`。

## 验收

当前后端统一验证命令是 `mvn -q -f backend/pom.xml test`。前端依赖安装和验证命令是进入 `frontend` 后执行 `npm ci`、`npm test` 和 `npm run build`。容器联调以仓库根目录 `docker-compose.yml` 为入口，当前编排 `beiming-postgres`、`beiming-backend` 和 `beiming-frontend`，后端健康检查为 `/api/v1/unified-backend/health`，前端本地入口为 `http://127.0.0.1:5173`。接口路径、响应格式、认证方式、错误码、分页、幂等、状态流转、失败降级和审计字段以本文档、`docs/system-design.md` 和当前代码为准。`docs/` 当前只保留本文档和模块设计文档，不再保留独立模块契约文件、本地测试文档、阶段治理文档或旧微服务样例文件。
