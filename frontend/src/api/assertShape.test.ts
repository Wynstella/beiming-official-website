import { describe, expect, it, vi, beforeEach } from 'vitest'
import { assertShape, resetShapeReports } from './assertShape'

describe('assertShape', () => {
  beforeEach(() => {
    resetShapeReports()
    vi.restoreAllMocks()
  })

  it('字段齐全时返回 null，不喊', () => {
    const spy = vi.spyOn(console, 'error').mockImplementation(() => {})
    expect(assertShape({ a: 1, b: 2 }, ['a', 'b'], 't/full')).toBeNull()
    expect(spy).not.toHaveBeenCalled()
  })

  it('字段缺失时返回缺失清单，并报出来', () => {
    const spy = vi.spyOn(console, 'error').mockImplementation(() => {})
    // 模拟「页面读 capturedAt，后端给 checkedAt」——两个字段都 undefined
    const bad = assertShape({ snapshotId: 's1' }, ['snapshotId', 'status', 'checkedAt'], 't/missing')
    expect(bad).toEqual({ where: 't/missing', missing: ['status', 'checkedAt'] })
    expect(spy).toHaveBeenCalledTimes(1)
    expect(String(spy.mock.calls[0][0])).toContain('status')
    expect(String(spy.mock.calls[0][0])).toContain('checkedAt')
  })

  it('空数组 / null 不报错（空数据是另一种情况）', () => {
    const spy = vi.spyOn(console, 'error').mockImplementation(() => {})
    expect(assertShape([], ['x'], 't/empty')).toBeNull()
    expect(assertShape(null, ['x'], 't/null')).toBeNull()
    expect(spy).not.toHaveBeenCalled()
  })

  it('同一个问题只喊一次，列表滚屏不刷屏', () => {
    const spy = vi.spyOn(console, 'error').mockImplementation(() => {})
    assertShape([{ a: 1 }], ['a', 'b'], 't/once')
    assertShape([{ a: 1 }], ['a', 'b'], 't/once')
    assertShape([{ a: 1 }], ['a', 'b'], 't/once')
    expect(spy).toHaveBeenCalledTimes(1)
  })

  it('只看第一行：同批数据字段一致', () => {
    const spy = vi.spyOn(console, 'error').mockImplementation(() => {})
    expect(assertShape([{ a: 1 }, { a: 2 }], ['a'], 't/rows')).toBeNull()
    expect(spy).not.toHaveBeenCalled()
  })
})
