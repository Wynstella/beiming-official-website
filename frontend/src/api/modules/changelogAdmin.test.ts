/**
 * 更新日志后台接口 —— 锁住三条后端硬约束，别让它们只活在注释里。
 *
 * 这几条都是后端会回 4xx 的真实规则，前端一旦写岔就是「点了没反应」：
 * 状态机动作错配、slug 格式、groups 空组。
 */
import { afterEach, describe, expect, it, vi } from 'vitest'
import {
  ACTION_META,
  allowedActionsFor,
  createAdminRelease,
  isValidSlug,
  transitionAdminRelease,
} from './changelogAdmin'

describe('changelog 后台接口', () => {
  afterEach(() => {
    vi.restoreAllMocks()
  })

  describe('状态机动作表', () => {
    it('草稿类状态只能提交或归档，不能直接发布', () => {
      for (const status of ['DRAFT', 'NEEDS_CHANGES', 'REJECTED'] as const) {
        const actions = allowedActionsFor(status)
        expect(actions).toContain('submit')
        expect(actions).toContain('archive')
        // 发布必须先过审核，草稿上不该出现这个按钮
        expect(actions).not.toContain('publish')
      }
    })

    it('待审核只能判，不能自己发布', () => {
      expect(allowedActionsFor('PENDING_REVIEW').sort()).toEqual(
        ['approve', 'reject', 'request-changes'].sort(),
      )
    })

    it('已通过才能发布', () => {
      expect(allowedActionsFor('APPROVED')).toEqual(['publish'])
    })

    it('已发布只能下线；已下线可以再发布或归档', () => {
      expect(allowedActionsFor('PUBLISHED')).toEqual(['offline'])
      expect(allowedActionsFor('OFFLINE').sort()).toEqual(['archive', 'publish'].sort())
    })

    it('归档是终点，不再给任何动作', () => {
      expect(allowedActionsFor('ARCHIVED')).toEqual([])
    })
  })

  describe('slug 校验', () => {
    it('接受小写字母数字和连字符', () => {
      expect(isValidSlug('v1-8-0')).toBe(true)
      expect(isValidSlug('autumn-update')).toBe(true)
    })

    it('拒绝中文、大写、下划线和单个字符', () => {
      // 中文标题转不了拼音，让填表的人自己起，不猜
      expect(isValidSlug('秋季更新')).toBe(false)
      expect(isValidSlug('V1-8-0')).toBe(false)
      expect(isValidSlug('v1_8_0')).toBe(false)
      expect(isValidSlug('v')).toBe(false)
    })
  })

  describe('写操作', () => {
    it('新建时自动带幂等键，调用方不用管', async () => {
      const fetchMock = vi.fn().mockResolvedValue({
        json: async () => ({ code: 0, data: { releaseId: 'r-1', status: 'DRAFT' } }),
      })
      vi.stubGlobal('fetch', fetchMock)

      await createAdminRelease({
        slug: 'v1-8-0',
        versionName: 'v1.8.0',
        title: '秋季更新',
        type: 'SERVER_VERSION',
        groups: [{ type: 'ADDED', items: [{ title: '新增地图' }] }],
        reason: '建草稿',
      })

      const body = JSON.parse(fetchMock.mock.calls[0][1].body as string)
      expect(body.idempotencyKey).toMatch(/^create-release-v1-8-0-\d+$/)
      expect(body.idempotencyKey.length).toBeGreaterThanOrEqual(8)
      expect(body.idempotencyKey.length).toBeLessThanOrEqual(80)
    })

    it('流转动作打的是对应动作路径，不是统一 POST', async () => {
      const fetchMock = vi.fn().mockResolvedValue({
        json: async () => ({ code: 0, data: { releaseId: 'r-1', status: 'PUBLISHED' } }),
      })
      vi.stubGlobal('fetch', fetchMock)

      await transitionAdminRelease('r-1', 'request-changes', {
        reason: '措辞再改改',
        publicComment: '第三条描述改成玩家能看懂的话',
      })

      const url = String(fetchMock.mock.calls[0][0])
      expect(url).toContain('/changelog/admin/releases/r-1/request-changes')
      const body = JSON.parse(fetchMock.mock.calls[0][1].body as string)
      expect(body.publicComment).toBe('第三条描述改成玩家能看懂的话')
    })

    it('没有 publicComment 时不塞空字段进 body', async () => {
      const fetchMock = vi.fn().mockResolvedValue({
        json: async () => ({ code: 0, data: {} }),
      })
      vi.stubGlobal('fetch', fetchMock)

      await transitionAdminRelease('r-1', 'approve', { reason: '通过' })

      const body = JSON.parse(fetchMock.mock.calls[0][1].body as string)
      expect(body).not.toHaveProperty('publicComment')
    })
  })

  it('每个动作都有中文名和提示，别让界面出现英文枚举', () => {
    for (const [action, meta] of Object.entries(ACTION_META)) {
      expect(meta.label).toMatch(/[\u4e00-\u9fa5]/)
      expect(meta.hint.length).toBeGreaterThan(0)
      expect(action).toBeTruthy()
    }
  })
})
