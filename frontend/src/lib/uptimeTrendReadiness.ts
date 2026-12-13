/**
 * 90 天可用性趋势「数据够不够」的判定（2026-12-14）。
 *
 * <p>为什么要有这个：状态页曾经想画 90 天热力条，但快照来源接的是探测前的 seed 地址，
 * 结果 `status` 全是 `UNKNOWN`、时间跨度只有几分钟。画出来是一格格的假绿/假红，
 * 比不画更糟 —— 它会让访客以为「这段时间一直在线」。
 *
 * <p>所以画之前先问数据：**要么有真实状态样本，要么有足够长的跨度**，
 * 缺哪条都不画，改成一句如实说明。
 *
 * <p>2026-12-14 实测：`GET /server-status/history/snapshots` 返回 20 条，
 * `status` 全部 `UNKNOWN`，跨度 3 分钟 —— 明确不够。
 */

/** 趋势至少需要覆盖的天数。不足就不画，避免把几小时的样本吹成「90 天趋势」。 */
export const MIN_TREND_DAYS = 7

export interface SnapshotSample {
  status?: string
  checkedAt?: string
}

export interface TrendReadiness {
  /** 能不能画趋势图 */
  ready: boolean
  /** 快照条数（用于如实告知） */
  sampleCount: number
  /** 有真实状态（非 UNKNOWN）的条数 */
  knownCount: number
  /** 时间跨度天数；无法解析时为 0 */
  spanDays: number
  /** 不够时的原因，直接拿去显示，不要自己再编一句 */
  reason?: string
}

/**
 * 判定快照数据是否足以支撑趋势展示。
 *
 * @param samples 后端 `/server-status/history/snapshots` 的 items（任意顺序）
 */
export function assessTrendReadiness(samples: readonly SnapshotSample[] | null | undefined): TrendReadiness {
  const rows = samples ?? []
  const sampleCount = rows.length
  const knownCount = rows.filter((s) => s.status && s.status !== 'UNKNOWN').length

  const times = rows
    .map((s) => (s.checkedAt ? Date.parse(s.checkedAt) : NaN))
    .filter((t) => Number.isFinite(t))
  const spanDays =
    times.length >= 2 ? (Math.max(...times) - Math.min(...times)) / 86_400_000 : 0

  if (sampleCount === 0) {
    return { ready: false, sampleCount, knownCount, spanDays, reason: '还没有留下探测快照。' }
  }
  if (knownCount === 0) {
    return {
      ready: false,
      sampleCount,
      knownCount,
      spanDays,
      reason: `已有 ${sampleCount} 条快照，但状态全部是「未知」——探测端还没连通，没有可展示的真实状态。`,
    }
  }
  if (spanDays < MIN_TREND_DAYS) {
    return {
      ready: false,
      sampleCount,
      knownCount,
      spanDays,
      reason: `已有 ${knownCount} 条有效快照，但只覆盖 ${formatSpan(spanDays)}，不足 ${MIN_TREND_DAYS} 天。`,
    }
  }
  return { ready: true, sampleCount, knownCount, spanDays }
}

/** 跨度的人话：分钟 / 小时 / 天。别写 0.003 天。 */
export function formatSpan(days: number): string {
  if (days <= 0) return '不到 1 分钟'
  const minutes = days * 24 * 60
  if (minutes < 60) return `约 ${Math.max(1, Math.round(minutes))} 分钟`
  const hours = days * 24
  if (hours < 48) return `约 ${Math.round(hours)} 小时`
  return `约 ${Math.round(days)} 天`
}
