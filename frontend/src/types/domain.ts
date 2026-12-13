/**
 * 业务域类型 — 跨页面复用的业务摘要
 * 供 pages/ 各页面和 api/modules/ 引用
 */

import type { Status } from './common'

/** 通知列表项，通知中心和导航栏未读气泡用 */
/** 站内通知。后端用 `status`（UNREAD/READ/ARCHIVED）表达状态，经 account.ts 归一成 read/archived。 */
export interface NotificationSummary {
  notificationId: string
  title: string
  read: boolean
  archived: boolean
  createdAt: string
  body?: string
  type?: string
  sourceModule?: string
  riskLevel?: string
  actionUrl?: string
  readAt?: string
  expiresAt?: string
  deliveryStatus?: string
}

/** 内容列表项，首页公告区、公告列表页、后台内容管理共用 */
export interface ContentSummary {
  contentId: string
  title: string
  slug: string
  category: string
  status: Status
  publishedAt?: string
  coverUrl?: string
}

/** 服务器状态总览，首页状态卡片和状态详情页用 */
export interface ServerStatusSummary {
  online: boolean
  playerCount: number
  maxPlayers: number
  version: string
  motd: string
  lines: LineSummary[]
  /**
   * 后端 `overallStatus` 是否是**已知结论**（不是 `UNKNOWN`）。
   *
   * 2026-12-13：线路刚录进库、采集器还没接时，后端返回 `overallStatus: "UNKNOWN"`。
   * 这时首页若直接写「当前离线」，等于对访客断言「服挂了」——实际只是还没采到数据。
   * 两种情况在页面上分开说：未知 → 「暂无实时数据」，已知离线 → 「当前离线」。
   */
  statusKnown?: boolean
  /**
   * 后端给的降级原因。`NO_REACHABLE_TARGET` 表示探测跑过、但一条线路都没连上——
   * 这和「还没开始采集」是两件事，页面不能说成同一句。
   */
  degradeReasons?: string[]
}

/** 线路摘要，状态卡片内线路列表用 */
export interface LineSummary {
  lineId: string
  name: string
  address: string
  latency: number
  online: boolean
  /** 后台标记的首屏入口线路；首页地址条优先取它，而不是「列表第一条」。 */
  primary?: boolean
}

/** server-status 公开实例（GET /server-status/instances） */
export interface ServerInstanceSummary {
  instanceId: string
  name: string
  kind: string
  status: string
  version?: string
  motd?: string
  onlinePlayers?: number
  maxPlayers?: number
  latencyMs?: number
  startedAt?: string
  /** 在线玩家名单；采集端未接入时为空数组并置 playersSupported=false */
  players?: { name: string; uuid?: string }[]
  playersSupported?: boolean
}

/** server-status 公开线路（GET /server-status/lines） */
export interface ServerLineSummary {
  lineId: string
  name: string
  entryAddress: string
  description?: string
  status: string
  latencyMs?: number
  packetLossPercent?: number
  lastCheckedAt?: string
}

/** server-status 公开故障（GET /server-status/outages） */
export interface ServerOutageSummary {
  outageId: string
  title: string
  publicMessage?: string
  status: string
  severity: string
  startedAt: string
  resolvedAt?: string
  updatedAt?: string
}

/** GET /server-status/overview 的完整公开形状 */
export interface ServerStatusOverview {
  overallStatus: string
  online: boolean
  playerCount: number
  maxPlayers: number
  version?: string
  motd?: string
  latencyMs?: number
  uptimeSeconds?: number
  peakOnlinePlayers?: number
  lastCheckedAt?: string
  lastSuccessfulSnapshotAt?: string
  instances: ServerInstanceSummary[]
  lines: ServerLineSummary[]
  openOutages: ServerOutageSummary[]
  degraded: boolean
  degradeReasons: string[]
}

/** 资源列表项。后端 `category` 是对象、版本在 `latestVersion.versionName`，经 public.ts 归一。 */
export interface ResourceSummary {
  resourceId: string
  title: string
  slug: string
  category: string
  categoryId?: string
  version: string
  downloads: number
  coverUrl?: string
  type?: string
  summary?: string
  visibility?: string
  tags?: string[]
  latestVersionName?: string
  downloadAvailable?: boolean
  degraded?: boolean
  degradeReasons?: string[]
  publishedAt?: string
  updatedAt?: string
}

/** 指南列表项，指南中心和首页指南入口用 */
export interface GuideSummary {
  guideId: string
  title: string
  slug: string
  category: string
  categoryId?: string
  updatedAt: string
  summary?: string
  tags?: string[]
  pinned?: boolean
  type?: string
  audience?: string
  visibility?: string
  verifiedAt?: string
  expiresAt?: string
  currentVersion?: number
  degraded?: boolean
  degradeReasons?: string[]
}

/** 素材列表项。后端 `coverAsset.publicAssetUrl` / `author.displayName` 经 public.ts 归一到 coverUrl / authorName。 */
export interface MaterialSummary {
  materialId: string
  title: string
  slug: string
  featured: boolean
  authorName: string
  coverUrl?: string
  kind?: string
  category?: string
  summary?: string
  tags?: string[]
  licenseType?: string
  publishedAt?: string
}

/** 素材附件（详情页用）。`publicAssetUrl` 是后端给的直链，前端不要再拼路径。 */
export interface MaterialAsset {
  assetId: string
  displayName: string
  mimeType?: string
  fileSizeBytes?: number
  width?: number
  height?: number
  durationSeconds?: number
  publicAssetUrl?: string
}

/**
 * 素材详情。
 *
 * <p>后端 `GET /materials/{materialId}` 早就有了（`/{materialId}` 与 `/by-slug/{slug}` 都通），
 * 之前以为「素材没有详情接口」，是因为只探了 `materials/assets` 得到 404 就下了结论 ——
 * 没穷举路径。缺的其实是前端这一层。
 */
export interface MaterialDetail extends MaterialSummary {
  description?: string
  assets: MaterialAsset[]
  license?: {
    licenseType?: string
    creditText?: string
    sourceUrl?: string
    allowDerivativeUse?: boolean
    allowHomepageFeature?: boolean
    authorConfirmed?: boolean
  }
  categorySlug?: string
  visibleUntil?: string
}

/** 活动列表项，活动列表页和首页活动日历用 */
export interface ActivitySummary {
  activityId: string
  title: string
  slug: string
  startTime: string
  endTime: string
  registrationOpen: boolean
  status: Status
}

/** 日历事件摘要，日历页和首页日程区用 */
export interface CalendarEventSummary {
  eventId: string
  title: string
  type: string
  startTime: string
  endTime: string
}

/** 更新日志列表项，更新日志页和首页版本信息用 */
/**
 * 更新日志列表项 —— **字段名必须照抄后端** `GET /api/v1/changelog/releases`。
 *
 * ⚠ 这里曾经写成 `version` / `tags`，后端实际是 `versionName` / `groups`。
 * TypeScript 只认声明、不认接口，于是编译期全绿；运行时 `c.tags.length` 在
 * undefined 上取 length 抛 TypeError，而当时没有 ErrorBoundary，
 * 整棵 React 树被卸载 —— 页面从「更新日志列表」直接变成全白，顶栏一起消失。
 * 改后端字段名前先 curl 一次这个接口核对，别信这张表。
 */
export interface ChangelogSummary {
  releaseId: string
  slug: string
  versionName: string
  title: string
  summary?: string
  type?: string
  impactLevel?: string
  releasedAt?: string
  publishedAt?: string
  /** 变更分组；列表页只用它判断「有没有分组」，不当标签用 */
  groups?: Array<{ groupId?: string; type?: string; title?: string }>
}

/** 帖子列表项，板块帖子列表和搜索结果用 */
export interface PostSummary {
  postId: string
  title: string
  boardName: string
  authorName: string
  likes: number
  comments: number
  createdAt: string
}

/** 成员列表项，成员展示页和首页成员区用 */
/** 公开成员档案摘要。后端 `group` 是对象，经 public.ts 归一成 groupName。 */
export interface MemberSummary {
  memberId: string
  displayName: string
  groupName?: string
  avatarUrl?: string
  minecraftName?: string
  status?: string
  /** 2026-12-09：是否在官网在线（5 分钟内有请求）。列表里的小绿点用它。 */
  onlineNow?: boolean
  joinedAt?: string
  bio?: string
  featuredWorkCount?: number
  milestoneCount?: number
}
