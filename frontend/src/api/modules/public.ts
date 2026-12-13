/**
 * 官网公开页 API — content / server-status / resource / guide / material / activity / calendar / changelog / online-map 公开接口
 * 供 pages/public/ 引用
 */

import { get, post } from '../client'
import * as ep from '../endpoints'
import type { PageResult } from '../../types/api'
import type { ContentSummary, ServerStatusSummary, ServerStatusOverview, ResourceSummary, GuideSummary, MaterialSummary, ActivitySummary, CalendarEventSummary, ChangelogSummary, LineSummary, MemberSummary, MaterialDetail } from '../../types/domain'
import type { ActivityDetailView, ContentDetailView, GuideDetailView, ResourceDetailView, ResourceVersionView } from '../../types/view-models'

import { assertShape } from '../assertShape'
type BackendCategory = string | { name?: unknown; title?: unknown; categoryId?: unknown } | null | undefined

function categoryIdOf(category: BackendCategory): string | undefined {
  if (category && typeof category === 'object' && typeof category.categoryId === 'string') {
    return category.categoryId
  }
  return undefined
}

type BackendLine = Partial<LineSummary> & {
  entryAddress?: unknown
  status?: unknown
  latencyMs?: unknown
}

type BackendServerOverview = Partial<ServerStatusSummary> & {
  overallStatus?: unknown
  onlinePlayers?: unknown
  lines?: BackendLine[]
}

type BackendVersion = {
  versionName?: unknown
  version?: unknown
  downloadCount?: unknown
  downloads?: unknown
  downloadUrl?: unknown
}

type BackendResource = Omit<Partial<ResourceSummary>, 'category'> & {
  category?: BackendCategory
  latestVersion?: BackendVersion | null
  downloadUrl?: unknown
}

type BackendGuide = Omit<Partial<GuideSummary>, 'category'> & {
  category?: BackendCategory
}

function categoryName(category: BackendCategory): string {
  if (typeof category === 'string') return category
  if (category && typeof category.name === 'string') return category.name
  if (category && typeof category.title === 'string') return category.title
  return ''
}

function numberOrZero(value: unknown): number {
  return typeof value === 'number' && Number.isFinite(value) ? value : 0
}

function isOnlineStatus(value: unknown): boolean {
  return value === true || value === 'ONLINE' || value === 'AVAILABLE'
}

function mapLine(line: BackendLine): LineSummary {
  return {
    lineId: String(line.lineId ?? ''),
    name: String(line.name ?? ''),
    address: String(line.address ?? line.entryAddress ?? ''),
    latency: numberOrZero(line.latency ?? line.latencyMs),
    online: isOnlineStatus(line.online ?? line.status),
    // 只在后端确实标了首屏入口时才带这个字段：false 也塞进去会让既有
    // 深比较断言（public.test.ts 那三条）平白多一个键，也污染页面数据。
    ...(line.primary === true ? { primary: true as const } : {}),
  }
}

function mapResource<T extends BackendResource>(resource: T): T & ResourceSummary {
  const latestVersion = resource.latestVersion
  const versionName = String(
    resource.version ?? latestVersion?.versionName ?? latestVersion?.version ?? '',
  )
  return {
    ...resource,
    resourceId: String(resource.resourceId ?? ''),
    title: String(resource.title ?? ''),
    slug: String(resource.slug ?? ''),
    category: categoryName(resource.category),
    categoryId: categoryIdOf(resource.category),
    version: versionName,
    latestVersionName: versionName || undefined,
    downloads: numberOrZero(resource.downloads ?? latestVersion?.downloadCount),
    type: typeof resource.type === 'string' ? resource.type : undefined,
    summary: typeof resource.summary === 'string' ? resource.summary : undefined,
    visibility: typeof resource.visibility === 'string' ? resource.visibility : undefined,
    tags: Array.isArray(resource.tags)
      ? resource.tags.filter((tag): tag is string => typeof tag === 'string')
      : [],
    downloadAvailable: resource.downloadAvailable === true,
    degraded: resource.degraded === true,
    degradeReasons: Array.isArray(resource.degradeReasons)
      ? resource.degradeReasons.filter((reason): reason is string => typeof reason === 'string')
      : [],
    publishedAt: typeof resource.publishedAt === 'string' ? resource.publishedAt : undefined,
    updatedAt: typeof resource.updatedAt === 'string' ? resource.updatedAt : undefined,
  }
}

const textOf = (value: unknown): string | undefined =>
  typeof value === 'string' && value.length > 0 ? value : undefined

const stringsOf = (value: unknown): string[] =>
  Array.isArray(value) ? value.filter((item): item is string => typeof item === 'string') : []

function mapResourceVersion(raw: unknown): ResourceVersionView {
  const version = (raw ?? {}) as Record<string, unknown>
  return {
    versionId: String(version.versionId ?? ''),
    versionName: String(version.versionName ?? ''),
    title: textOf(version.title),
    changelog: textOf(version.changelog),
    minecraftVersions: stringsOf(version.minecraftVersions),
    loader: textOf(version.loader),
    fileSizeBytes:
      typeof version.fileSizeBytes === 'number' ? version.fileSizeBytes : undefined,
    releasedAt: textOf(version.releasedAt),
    downloadEntryId: textOf(version.downloadEntryId),
    downloadAvailable: version.downloadAvailable === true,
  }
}

function mapResourceDetail(resource: BackendResource): ResourceDetailView {
  const latestVersion = resource.latestVersion
  const detail = resource as BackendResource & {
    description?: unknown
    versions?: unknown
    visibleFrom?: unknown
    maintainerSnapshot?: { displayName?: unknown } | null
  }
  const maintainer = detail.maintainerSnapshot
  const versionName = String(
    resource.version ?? latestVersion?.versionName ?? latestVersion?.version ?? '',
  )
  return {
    ...mapResource(resource),
    resourceId: String(resource.resourceId ?? ''),
    title: String(resource.title ?? ''),
    slug: textOf(resource.slug),
    type: textOf(resource.type),
    category: categoryName(resource.category),
    version: versionName,
    summary: textOf(resource.summary),
    description: textOf(detail.description),
    visibility: textOf(resource.visibility),
    tags: stringsOf(resource.tags),
    coverUrl: textOf(resource.coverUrl),
    downloadAvailable: resource.downloadAvailable === true,
    degraded: resource.degraded === true,
    degradeReasons: stringsOf(resource.degradeReasons),
    maintainerName: maintainer ? textOf(maintainer.displayName) : undefined,
    publishedAt: textOf(resource.publishedAt),
    updatedAt: textOf(resource.updatedAt),
    versions: Array.isArray(detail.versions) ? detail.versions.map(mapResourceVersion) : [],
  }
}

function mapGuide<T extends BackendGuide>(guide: T): T & GuideSummary {
  return {
    ...guide,
    guideId: String(guide.guideId ?? ''),
    title: String(guide.title ?? ''),
    slug: String(guide.slug ?? ''),
    category: categoryName(guide.category),
    categoryId: categoryIdOf(guide.category),
    updatedAt: String(guide.updatedAt ?? ''),
    summary: textOf(guide.summary),
    tags: stringsOf(guide.tags),
    pinned: guide.pinned === true,
    type: textOf(guide.type),
    audience: textOf(guide.audience),
    visibility: textOf(guide.visibility),
    verifiedAt: textOf(guide.verifiedAt),
    expiresAt: textOf(guide.expiresAt),
    currentVersion: typeof guide.currentVersion === 'number' ? guide.currentVersion : undefined,
    degraded: guide.degraded === true,
    degradeReasons: stringsOf(guide.degradeReasons),
  }
}

/** 详情比列表多目录、指令表和正文；toc 项缺 anchor 时按标题生成锚点。 */
function mapGuideDetail(guide: BackendGuide): GuideDetailView {
  const summary = mapGuide(guide)
  const detail = guide as BackendGuide & {
    body?: unknown
    content?: unknown
    toc?: unknown
    commandEntries?: unknown
    maintainer?: { displayName?: unknown } | null
    maintainerSnapshot?: { displayName?: unknown } | null
  }
  const maintainer = detail.maintainerSnapshot ?? detail.maintainer
  const toc = Array.isArray(detail.toc)
    ? detail.toc
        .filter((item): item is Record<string, unknown> => typeof item === 'object' && item !== null)
        .map((item) => ({
          title: String(item.title ?? ''),
          anchor: String(item.anchor ?? ''),
          level: typeof item.level === 'number' ? item.level : undefined,
          sortOrder: typeof item.sortOrder === 'number' ? item.sortOrder : undefined,
        }))
        .filter((item) => item.title.length > 0)
    : []
  const commandEntries = Array.isArray(detail.commandEntries)
    ? detail.commandEntries
        .filter((item): item is Record<string, unknown> => typeof item === 'object' && item !== null)
        .map((item) => ({
          command: String(item.command ?? ''),
          usage: textOf(item.usage),
          permissionHint: textOf(item.permissionHint),
        }))
        .filter((item) => item.command.length > 0)
    : []

  return {
    ...summary,
    guideId: summary.guideId,
    title: summary.title,
    slug: summary.slug,
    updatedAt: summary.updatedAt,
    body: textOf(detail.body),
    content: textOf(detail.content),
    maintainerName: maintainer ? textOf(maintainer.displayName) : undefined,
    toc,
    commandEntries,
  }
}

/** 后端成员项的 `group` 是成员组对象（含 name），`minecraftId` 才是游戏名。 */
type BackendMember = Partial<MemberSummary> & {
  group?: BackendCategory
  minecraftId?: unknown
  status?: unknown
  joinedAt?: unknown
}

function mapMember(member: BackendMember): MemberSummary {
  return {
    memberId: String(member.memberId ?? ''),
    displayName: String(member.displayName ?? ''),
    avatarUrl: typeof member.avatarUrl === 'string' && member.avatarUrl ? member.avatarUrl : undefined,
    minecraftName: typeof member.minecraftId === 'string' && member.minecraftId
      ? member.minecraftId
      : (typeof member.minecraftName === 'string' ? member.minecraftName : undefined),
    groupName: categoryName(member.group) || (typeof member.groupName === 'string' ? member.groupName : undefined),
    status: typeof member.status === 'string' ? member.status : undefined,
    joinedAt: typeof member.joinedAt === 'string' ? member.joinedAt : undefined,
    bio: typeof member.bio === 'string' ? member.bio : undefined,
    featuredWorkCount: numberOrZero(member.featuredWorkCount),
    milestoneCount: numberOrZero(member.milestoneCount),
  }
}

function mapPage<T, U>(page: PageResult<T>, mapper: (item: T) => U): PageResult<U> {
  return {
    ...page,
    items: page.items.map(mapper),
  }
}

/** 后端素材项：封面在 `coverAsset.publicAssetUrl`，作者在 `author.displayName`。 */
type BackendMaterial = Partial<MaterialSummary> & {
  coverAsset?: { publicAssetUrl?: unknown } | null
  category?: BackendCategory | string | null
  author?: { displayName?: unknown } | null
  license?: {
    licenseType?: unknown
    creditText?: unknown
    sourceUrl?: unknown
    allowDerivativeUse?: unknown
    allowHomepageFeature?: unknown
    authorConfirmed?: unknown
  } | null
  status?: unknown
  description?: unknown
  visibleUntil?: unknown
  assets?: Array<{
    assetId?: unknown
    displayName?: unknown
    mimeType?: unknown
    fileSizeBytes?: unknown
    width?: unknown
    height?: unknown
    durationSeconds?: unknown
    publicAssetUrl?: unknown
  }> | null
}

function mapMaterial(material: BackendMaterial): MaterialSummary {
  return {
    materialId: String(material.materialId ?? ''),
    title: String(material.title ?? ''),
    slug: String(material.slug ?? ''),
    featured: material.featured === true || material.status === 'FEATURED',
    authorName:
      typeof material.author?.displayName === 'string' ? material.author.displayName : '',
    coverUrl:
      typeof material.coverAsset?.publicAssetUrl === 'string'
        ? material.coverAsset.publicAssetUrl
        : typeof material.coverUrl === 'string'
          ? material.coverUrl
          : undefined,
    kind: typeof material.kind === 'string' ? material.kind : undefined,
    category: categoryName(material.category),
    summary: typeof material.summary === 'string' ? material.summary : undefined,
    tags: Array.isArray(material.tags)
      ? material.tags.filter((tag): tag is string => typeof tag === 'string')
      : [],
    licenseType:
      typeof material.license?.licenseType === 'string' ? material.license.licenseType : undefined,
    publishedAt: typeof material.publishedAt === 'string' ? material.publishedAt : undefined,
  }
}

// ── 内容 ──
export const getHome = () => get<unknown>(ep.content.home())
export const getContentItems = (params?: Record<string, string | number | boolean | undefined>) => get<PageResult<ContentSummary>>(ep.content.items(), { params })
export const getContentDetail = (contentId: string) => get<ContentDetailView>(ep.content.item(contentId))
export const getContentBySlug = (slug: string) => get<unknown>(ep.content.itemBySlug(slug))
export const getCategories = () => get<unknown>(ep.content.categories())

// ── 服务器状态 ──
export const getServerOverview = async () => {
  const overview = await get<BackendServerOverview>(ep.serverStatus.overview())
  const overallStatus = overview.overallStatus
  return {
    online: isOnlineStatus(overview.online ?? overview.overallStatus),
    playerCount: numberOrZero(overview.playerCount ?? overview.onlinePlayers),
    maxPlayers: numberOrZero(overview.maxPlayers),
    version: String(overview.version ?? ''),
    motd: String(overview.motd ?? ''),
    lines: (overview.lines ?? []).map(mapLine),
    // UNKNOWN = 还没有任何快照，不知道服在不在线；不能当成「离线」展示给访客。
    statusKnown: typeof overallStatus === 'string' && overallStatus !== 'UNKNOWN',
    // 探测跑过但一条没通，和「还没采集」是两件事。原样透传，让页面自己说清楚。
    degradeReasons: Array.isArray(overview.degradeReasons) ? overview.degradeReasons : [],
  } satisfies ServerStatusSummary
}
export const getServerInstances = () => get<unknown>(ep.serverStatus.instances())
export const getServerLines = async () => (await get<PageResult<BackendLine>>(ep.serverStatus.lines())).items.map(mapLine)
export const getOutages = () => get<unknown>(ep.serverStatus.outages())

/**
 * 服务器状态的完整公开形状。`overview` 同时带 instances / lines / openOutages，
 * 状态页不再分别打三个接口；实例、线路、故障的独立列表接口用于分页与历史。
 */
export const getServerStatusOverview = async (): Promise<ServerStatusOverview> => {
  const raw = await get<Record<string, unknown>>(ep.serverStatus.overview())
  const overallStatus = typeof raw.overallStatus === 'string' ? raw.overallStatus : 'UNKNOWN'
  const objectsOf = (value: unknown): Record<string, unknown>[] =>
    Array.isArray(value)
      ? value.filter((item): item is Record<string, unknown> => typeof item === 'object' && item !== null)
      : []

  return {
    overallStatus,
    online: overallStatus === 'ONLINE' || raw.online === true,
    playerCount: numberOrZero(raw.onlinePlayers ?? raw.playerCount),
    maxPlayers: numberOrZero(raw.maxPlayers),
    version: textOf(raw.version),
    motd: textOf(raw.motd),
    latencyMs: typeof raw.latencyMs === 'number' ? raw.latencyMs : undefined,
    uptimeSeconds: typeof raw.uptimeSeconds === 'number' ? raw.uptimeSeconds : undefined,
    peakOnlinePlayers: numberOrZero(raw.peakOnlinePlayers),
    lastCheckedAt: textOf(raw.lastCheckedAt),
    lastSuccessfulSnapshotAt: textOf(raw.lastSuccessfulSnapshotAt),
    degraded: raw.degraded === true,
    degradeReasons: stringsOf(raw.degradeReasons),
    instances: objectsOf(raw.instances).map((instance) => ({
      instanceId: String(instance.instanceId ?? ''),
      name: String(instance.name ?? ''),
      kind: String(instance.kind ?? ''),
      status: String(instance.status ?? 'UNKNOWN'),
      version: textOf(instance.version),
      motd: textOf(instance.motd),
      onlinePlayers: numberOrZero(instance.onlinePlayers),
      maxPlayers: numberOrZero(instance.maxPlayers),
      latencyMs: typeof instance.latencyMs === 'number' ? instance.latencyMs : undefined,
      startedAt: textOf(instance.startedAt),
      players: Array.isArray(instance.players)
        ? instance.players
            .filter((player): player is Record<string, unknown> => typeof player === 'object' && player !== null)
            .map((player) => ({ name: String(player.name ?? ''), uuid: player.uuid == null ? undefined : String(player.uuid) }))
            .filter((player) => player.name.length > 0)
        : [],
      playersSupported: instance.playersSupported === true,
    })),
    lines: objectsOf(raw.lines).map((line) => ({
      lineId: String(line.lineId ?? ''),
      name: String(line.name ?? ''),
      entryAddress: String(line.entryAddress ?? line.address ?? ''),
      description: textOf(line.description),
      status: String(line.status ?? 'UNKNOWN'),
      latencyMs: typeof line.latencyMs === 'number' ? line.latencyMs : undefined,
      packetLossPercent:
        typeof line.packetLossPercent === 'number' ? line.packetLossPercent : undefined,
      lastCheckedAt: textOf(line.lastCheckedAt),
    })),
    openOutages: objectsOf(raw.openOutages).map((outage) => ({
      outageId: String(outage.outageId ?? ''),
      title: String(outage.title ?? ''),
      publicMessage: textOf(outage.publicMessage),
      status: String(outage.status ?? 'OPEN'),
      severity: String(outage.severity ?? 'LOW'),
      startedAt: String(outage.startedAt ?? ''),
      resolvedAt: textOf(outage.resolvedAt),
      updatedAt: textOf(outage.updatedAt),
    })),
  }
}

/**
 * 过往事故。后端 `publicOutageView`（2026-12-14 核对）只放这几个字段：
 * `outageId / title / publicMessage / status / severity / startedAt / resolvedAt / updatedAt`，
 * 不含 `internalReason`、`adminNote`、`acknowledgedBy`。不要在这些字段上写界面。
 */
export interface StatusOutage {
  outageId: string
  title: string
  publicMessage?: string
  status: string
  severity: string
  startedAt?: string
  resolvedAt?: string
  updatedAt?: string
}

export const getServerOutages = async (params?: Record<string, string | number | boolean | undefined>) => {
  const page = await get<PageResult<Record<string, unknown>>>(ep.serverStatus.outages(), { params })
  return {
    ...page,
    items: (page.items ?? []).map((raw) => ({
      outageId: String(raw.outageId ?? ''),
      title: String(raw.title ?? ''),
      publicMessage: raw.publicMessage == null ? undefined : String(raw.publicMessage),
      status: String(raw.status ?? 'OPEN'),
      severity: String(raw.severity ?? 'LOW'),
      startedAt: raw.startedAt ? String(raw.startedAt) : undefined,
      resolvedAt: raw.resolvedAt ? String(raw.resolvedAt) : undefined,
      updatedAt: raw.updatedAt ? String(raw.updatedAt) : undefined,
    })) as StatusOutage[],
  }
}

/**
 * 历史快照。**字段名和后端对齐过（2026-12-14）**：
 * 后端 `/server-status/history/snapshots` 每条给的是
 * `snapshotId / instanceId / lineId / source / status / lineStatus / onlinePlayers /
 *  maxPlayers / latencyMs / checkedAt / degraded`，
 * 而页面原来读的是 `capturedAt / overallStatus` —— 两个字段都不存在，
 * 于是渲染成一排「— · UNKNOWN · 在线 0」，把「字段名错了」伪装成「数据就是这样」。
 */
export interface StatusSnapshot {
  snapshotId: string
  instanceId?: string
  lineId?: string
  source?: string
  status: string
  lineStatus?: string
  onlinePlayers?: number
  maxPlayers?: number
  latencyMs?: number
  checkedAt?: string
  degraded?: boolean
}

export const getServerSnapshots = async (params?: Record<string, string | number | boolean | undefined>) => {
  const page = await get<PageResult<Record<string, unknown>>>(ep.serverStatus.history(), { params })
  return {
    ...page,
    items: (page.items ?? []).map((raw) => {
      // 字段名读错过一次：页面原来读 capturedAt / overallStatus，后端给的是 checkedAt / status，
      // 结果历史快照全渲染成「— · UNKNOWN · 在线 0」，看起来像「数据就是这样」。
      assertShape(raw, ['snapshotId', 'status', 'checkedAt'], 'server-status/snapshots')
      return {
      snapshotId: String(raw.snapshotId ?? ''),
      instanceId: raw.instanceId ? String(raw.instanceId) : undefined,
      lineId: raw.lineId ? String(raw.lineId) : undefined,
      source: raw.source ? String(raw.source) : undefined,
      status: String(raw.status ?? 'UNKNOWN'),
      lineStatus: raw.lineStatus ? String(raw.lineStatus) : undefined,
      onlinePlayers: typeof raw.onlinePlayers === 'number' ? raw.onlinePlayers : undefined,
      maxPlayers: typeof raw.maxPlayers === 'number' ? raw.maxPlayers : undefined,
      latencyMs: typeof raw.latencyMs === 'number' ? raw.latencyMs : undefined,
      checkedAt: raw.checkedAt ? String(raw.checkedAt) : undefined,
      degraded: raw.degraded === true,
      }
    }) as StatusSnapshot[],
  }
}

// ── 资源 ──
export const getResources = async (params?: Record<string, string | number | boolean | undefined>) => mapPage(await get<PageResult<BackendResource>>(ep.resource.list(), { params }), mapResource)
export const getResourceDetail = async (resourceId: string) => mapResourceDetail(await get<BackendResource>(ep.resource.detail(resourceId)))
export const getResourceBySlug = (slug: string) => get<unknown>(ep.resource.bySlug(slug))
export const getResourceCategories = () => get<unknown>(ep.resource.categories())

/** 下载票据。文档明确：票据里不会有分享密码、内部路径或 Cloudreve 管理凭据。 */
export interface ResourceDownloadTicket {
  ticketId: string
  resourceId: string
  versionId: string
  downloadEntryId: string
  provider: string
  downloadUrl: string
  expiresAt: string
  degraded?: boolean
  stale?: boolean
  degradeReasons?: string[]
  maskedPasswordRequired?: boolean
}

export const downloadResource = (
  resourceId: string,
  versionId: string,
  body: { downloadEntryId: string; clientLabel?: string; idempotencyKey: string },
) => post<ResourceDownloadTicket>(ep.resource.download(resourceId, versionId), body)

// ── 指南 ──
export const getGuideHome = () => get<unknown>(ep.guide.home())
export const getGuides = async (params?: Record<string, string | number | boolean | undefined>) => mapPage(await get<PageResult<BackendGuide>>(ep.guide.articles(), { params }), mapGuide)
export const getGuideDetail = async (guideId: string) =>
  mapGuideDetail(await get<BackendGuide>(ep.guide.article(guideId)))
export const getGuideBySlug = (slug: string) => get<unknown>(ep.guide.articleBySlug(slug))
export const getGuideCategories = () => get<unknown>(ep.guide.categories())
export const getGuideSearch = (q: string) => get<unknown>(ep.guide.search(), { params: { q } })
export const getCommands = () => get<unknown>(ep.guide.commands())
export const getExternalChannels = () => get<unknown>(ep.guide.externalChannels())
export const getRulesCurrent = () => get<unknown>(ep.guide.rulesCurrent())

// ── 素材 ──
export const getFeaturedMaterials = async () => {
  const page = await get<{ items?: BackendMaterial[] }>(ep.material.featured())
  return (page.items ?? []).map(mapMaterial)
}
export const getMaterials = async (params?: Record<string, string | number | boolean | undefined>) =>
  mapPage(await get<PageResult<BackendMaterial>>(ep.material.list(), { params }), mapMaterial)
/**
 * 素材详情。
 *
 * <p>2026-12-14 补：此前 `getMaterialDetail` 只 `get<unknown>` 原样透传，没有任何字段归一，
 * 页面要用就得自己猜后端字段名 —— 这正是「字段名读错 → 渲染成空白」的高发区。
 * 这里按 `mapMaterial` 同一口径归一，再补详情独有的 description / assets / license。
 */
/** 分类可能是对象也可能是字符串（不同接口口径），只取 slug。 */
function materialCategorySlug(category: BackendMaterial['category']): string | undefined {
  if (!category || typeof category !== 'object') return undefined
  const slug = (category as { slug?: unknown }).slug
  return typeof slug === 'string' ? slug : undefined
}
export const getMaterialDetail = async (materialId: string): Promise<MaterialDetail> => {
  const raw = await get<BackendMaterial>(ep.material.detail(materialId))
  assertShape(raw, ['materialId', 'title', 'status'], 'materials/detail')
  const base = mapMaterial(raw)
  const assets = Array.isArray(raw.assets) ? raw.assets : []
  return {
    ...base,
    description: typeof raw.description === 'string' ? raw.description : undefined,
    assets: assets.map((asset) => ({
      assetId: String(asset?.assetId ?? ''),
      displayName: String(asset?.displayName ?? ''),
      mimeType: typeof asset?.mimeType === 'string' ? asset.mimeType : undefined,
      fileSizeBytes: typeof asset?.fileSizeBytes === 'number' ? asset.fileSizeBytes : undefined,
      width: typeof asset?.width === 'number' ? asset.width : undefined,
      height: typeof asset?.height === 'number' ? asset.height : undefined,
      durationSeconds:
        typeof asset?.durationSeconds === 'number' ? asset.durationSeconds : undefined,
      publicAssetUrl:
        typeof asset?.publicAssetUrl === 'string' ? asset.publicAssetUrl : undefined,
    })),
    license: raw.license
      ? {
          licenseType:
            typeof raw.license.licenseType === 'string' ? raw.license.licenseType : undefined,
          creditText:
            typeof raw.license.creditText === 'string' ? raw.license.creditText : undefined,
          sourceUrl:
            typeof raw.license.sourceUrl === 'string' ? raw.license.sourceUrl : undefined,
          allowDerivativeUse: raw.license.allowDerivativeUse === true,
          allowHomepageFeature: raw.license.allowHomepageFeature === true,
          authorConfirmed: raw.license.authorConfirmed === true,
        }
      : undefined,
    categorySlug: materialCategorySlug(raw.category),
    visibleUntil: typeof raw.visibleUntil === 'string' ? raw.visibleUntil : undefined,
  }
}
export const getMaterialCategories = async () => {
  const page = await get<{ items?: Array<{ categoryId?: unknown; name?: unknown }> }>(
    ep.material.categories(),
  )
  return (page.items ?? []).map((category) => ({
    categoryId: String(category.categoryId ?? ''),
    name: String(category.name ?? ''),
  }))
}

// ── 活动 ──
export const getActivities = (params?: Record<string, string | number | boolean | undefined>) => get<PageResult<ActivitySummary>>(ep.activity.events(), { params })
export const getActivityDetail = (activityIdOrSlug: string) => get<ActivityDetailView>(ep.activity.event(activityIdOrSlug))
export const getActivityResult = (activityId: string) => get<unknown>(ep.activity.result(activityId))
export const getActivityCalendarSummary = () => get<unknown>(ep.activity.calendarSummary())

// ── 日历 ──
export const getCalendarEvents = (params?: Record<string, string | number | boolean | undefined>) => get<PageResult<CalendarEventSummary>>(ep.calendar.events(), { params })
/**
 * 后端 `/calendar/month` 的必填参数是 `month=YYYY-MM`（YearMonth.parse），不是 year + month 两个数字。
 * 原先这里传 `{ year, month }`，后端收不到 month 直接 400 / 40001；改成传字符串月份后与契约一致。
 */
export const getCalendarMonth = (month: string) => get<unknown>(ep.calendar.month(), { params: { month } })
export const getCalendarUpcoming = () => get<unknown>(ep.calendar.upcoming())

// ── 更新日志 ──
export const getChangelogReleases = (params?: Record<string, string | number | boolean | undefined>) => get<PageResult<ChangelogSummary>>(ep.changelog.releases(), { params })
export const getChangelogRelease = (releaseIdOrSlug: string) => get<unknown>(ep.changelog.release(releaseIdOrSlug))
export const getChangelogLatest = () => get<unknown>(ep.changelog.latest())

// ── 在线地图 ──
/**
 * 2026-12-14：五个公开读接口（providers/worlds/layers/markers/regions）实调全 200，
 * 而 `GET /online-map/overview` 走的是前缀裸路径、会掉进网关兜底转发返回 502/46210。
 * 所以页面不要用 overview，按资源分别取，缺哪个降级哪个。
 */
export interface MapProvider {
  providerId: string
  providerType?: string
  displayName?: string
  publicBaseUrl?: string
  embedUrl?: string
  status?: string
  healthStatus?: string
  worldCount?: number
  markerCount?: number
  regionCount?: number
  degradeReasons?: string[]
  sortOrder?: number
}
export interface MapWorld {
  worldId: string
  providerId?: string
  worldName?: string
  dimension?: string
  displayName?: string
  bounds?: { minX: number; maxX: number; minZ: number; maxZ: number }
  renderStatus?: string
  sortOrder?: number
}
export interface MapLayer {
  layerId: string
  providerId?: string
  worldId?: string
  displayName?: string
  layerType?: string
  status?: string
  defaultVisible?: boolean
  toggleable?: boolean
  visibility?: string
  styleSummary?: { color?: string }
  sortOrder?: number
}
export interface MapMarker {
  markerId: string
  providerId?: string
  worldId?: string
  layerId?: string
  markerType?: string
  title?: string
  summary?: string
  position?: { x: number; y: number; z: number }
  iconRef?: { url?: string }
  styleSummary?: { color?: string }
  visibility?: string
  status?: string
}
export interface MapRegion {
  regionId: string
  providerId?: string
  worldId?: string
  layerId?: string
  title?: string
  summary?: string
  points?: Array<{ x: number; z: number }>
  minY?: number
  maxY?: number
  styleSummary?: { fill?: string }
  visibility?: string
  status?: string
}

/**
 * online-map 系列的分页有一道硬上限：pageSize > 100 直接 400 `invalid pagination`
 * （2026-12-14 实测 100 OK、150 就挂）。所以这里不传大 pageSize，改成「每页 100、自己翻到底」。
 * 踩过的坑：传 200 时接口报错，调用方若用 allSettled 静默降级，页面会显示成「0 个地标」——
 * 把报错伪装成没数据，比直接报错更难查。
 */
const MAP_PAGE_SIZE = 100
const MAP_MAX_PAGES = 20

const mapPageAll = async <T,>(url: string, pageSize = MAP_PAGE_SIZE): Promise<T[]> => {
  const all: T[] = []
  for (let page = 1; page <= MAP_MAX_PAGES; page += 1) {
    const raw = await get<PageResult<T>>(url, { params: { page, pageSize } })
    const items = raw?.items ?? []
    all.push(...items)
    const total = raw?.total
    if (items.length < pageSize) break
    if (typeof total === 'number' && all.length >= total) break
  }
  return all
}

export const getMapProviders = (params?: { pageSize?: number }) =>
  mapPageAll<MapProvider>(ep.onlineMap.providers(), params?.pageSize)
export const getMapWorlds = (params?: { pageSize?: number }) =>
  mapPageAll<MapWorld>(ep.onlineMap.worlds(), params?.pageSize)
export const getMapLayers = (params?: { pageSize?: number }) =>
  mapPageAll<MapLayer>(ep.onlineMap.layers(), params?.pageSize)
export const getMapMarkers = (params?: { pageSize?: number }) =>
  mapPageAll<MapMarker>(ep.onlineMap.markers(), params?.pageSize)
export const getMapRegions = (params?: { pageSize?: number }) =>
  mapPageAll<MapRegion>(ep.onlineMap.regions(), params?.pageSize)
export const getOnlineMapEmbed = () => get<unknown>(ep.onlineMap.embed())

// ── 成员 ──
export const getMembers = async (params?: Record<string, string | number | boolean | undefined>) =>
  mapPage(await get<PageResult<BackendMember>>(ep.profile.members(), { params }), mapMember)

/** 成员组筛选标签。后端只给公开需要的字段，这里仍然逐字段归一——公开响应直读字段在打包产物里会变 undefined。 */
export interface MemberGroupOption {
  groupId: string
  name: string
  description?: string
  color?: string
  sortOrder?: number
  memberCount: number
}

export const getMemberGroups = async (): Promise<MemberGroupOption[]> => {
  const raw = await get<{ items?: unknown[] }>(ep.profile.memberGroups())
  const items = Array.isArray(raw?.items) ? raw.items : []
  return items
    .map((entry) => {
      const item = entry as Record<string, unknown>
      return {
        groupId: typeof item.groupId === 'string' ? item.groupId : '',
        name: typeof item.name === 'string' ? item.name : '',
        description: typeof item.description === 'string' ? item.description : undefined,
        color: typeof item.color === 'string' ? item.color : undefined,
        sortOrder: typeof item.sortOrder === 'number' ? item.sortOrder : undefined,
        memberCount: typeof item.memberCount === 'number' ? item.memberCount : 0,
      }
    })
    .filter((group) => group.groupId !== '' && group.name !== '')
}
export const getMemberDetail = (memberId: string) => get<unknown>(ep.profile.member(memberId))

// ── 指南反馈 ──
export const submitGuideFeedback = (guideId: string, body: unknown) => post<unknown>(ep.guide.feedback(guideId), body)

// ── 活动报名 ──
/**
 * 活动报名。
 *
 * 后端 `ActivityModule#register` 的硬校验（前端别绕，也别展示成"可以带人"）：
 * - `guestCount` 只接受 0，传别的直接 `400 40001 guestCount is not supported`；
 * - 报名未开 `49612`、重复报名 `49614`、需要成员身份 `49620`；
 * - 必须带 `idempotencyKey`，否则 400。
 *
 * 所以这里把 guestCount 固定成 0 —— 这个后端版本不支持带客。
 */
export const createActivityRegistration = (activityId: string, idempotencyKey: string) =>
  post<unknown>(ep.activity.register(activityId), { guestCount: 0, idempotencyKey })

/** 我报名过哪些活动。详情页用它判断「已报名」，避免让用户点了才撞 49614。 */
export const getMyActivityRegistrations = (params?: Record<string, string | number | undefined>) =>
  get<PageResult<unknown>>(ep.activity.meRegistrations(), { params })

/** 取消报名（按报名单号，不是活动号）。 */
export const cancelActivityRegistration = (registrationId: string, idempotencyKey: string) =>
  post<unknown>(ep.activity.cancelRegistration(registrationId), { idempotencyKey })
