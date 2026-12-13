import { describe, expect, it } from 'vitest'
import { assessTrendReadiness, formatSpan, MIN_TREND_DAYS } from './uptimeTrendReadiness'

const mk = (status: string, iso: string) => ({ status, checkedAt: iso })

describe('assessTrendReadiness', () => {
  it('全是 UNKNOWN 时判不够，并说明原因（2026-12-14 实测就是这种）', () => {
    const rows = Array.from({ length: 20 }, (_, i) =>
      mk('UNKNOWN', new Date(Date.UTC(2026, 11, 13, 20, 0, i * 10)).toISOString()),
    )
    const r = assessTrendReadiness(rows)
    expect(r.ready).toBe(false)
    expect(r.sampleCount).toBe(20)
    expect(r.knownCount).toBe(0)
    expect(r.reason).toContain('未知')
  })

  it('有真实状态但跨度不足 7 天，仍然不画', () => {
    const rows = [
      mk('ONLINE', '2026-12-13T00:00:00Z'),
      mk('ONLINE', '2026-12-14T00:00:00Z'),
    ]
    const r = assessTrendReadiness(rows)
    expect(r.ready).toBe(false)
    expect(r.knownCount).toBe(2)
    expect(r.reason).toContain(String(MIN_TREND_DAYS))
  })

  it('有真实状态且跨度够 7 天，才允许展示', () => {
    const rows = [
      mk('ONLINE', '2026-12-01T00:00:00Z'),
      mk('OFFLINE', '2026-12-10T00:00:00Z'),
    ]
    const r = assessTrendReadiness(rows)
    expect(r.ready).toBe(true)
    expect(r.reason).toBeUndefined()
  })

  it('空数据不报错，给「还没有快照」的说明', () => {
    expect(assessTrendReadiness([]).ready).toBe(false)
    expect(assessTrendReadiness(null).reason).toContain('还没有')
    expect(assessTrendReadiness(undefined).sampleCount).toBe(0)
  })

  it('时间解析失败时跨度算 0，不炸', () => {
    const r = assessTrendReadiness([{ status: 'ONLINE', checkedAt: 'not-a-date' }])
    expect(r.spanDays).toBe(0)
    expect(r.ready).toBe(false)
  })
})

describe('formatSpan', () => {
  it('几分钟说分钟，不要写 0.003 天', () => {
    expect(formatSpan(3 / 1440)).toBe('约 3 分钟')
    expect(formatSpan(0.25)).toBe('约 6 小时')
    expect(formatSpan(9)).toBe('约 9 天')
    expect(formatSpan(0)).toBe('不到 1 分钟')
  })
})
