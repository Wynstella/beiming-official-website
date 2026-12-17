import { describe, it, expect } from 'vitest'
import { describeApiError } from './errorMessages'

/**
 * 错误码翻译的回归测试。
 *
 * 背景：2026-11-26 花蝉验收时点注册，界面只弹「注册失败，请稍后重试」，
 * 而真实原因是邀请码用尽（43114）。一句兜底文案等于没给失败原因。
 * 这些用例锁住「常见错误码必须翻译成具体中文」这件事。
 */
describe('describeApiError', () => {
  it('把邀请码相关的错误码翻译成具体原因', () => {
    expect(describeApiError(43114)).toContain('邀请码已用尽')
    expect(describeApiError(43101)).toContain('邀请码不存在')
    expect(describeApiError(43112)).toContain('已被停用')
    expect(describeApiError(43113)).toContain('已过期')
  })

  it('把账号冲突翻译成具体原因', () => {
    expect(describeApiError(43110)).toContain('用户名已被注册')
    expect(describeApiError(43111)).toContain('显示名已被使用')
  })

  it('发码限流 44103 有中文说明', () => {
    // 2026-12-17：发码端点加限流，10 分钟 10 次，超限 429/44103
    expect(describeApiError(44103, 'verification code requested too frequently')).toContain('太频繁')
  })

  it('把登录类错误翻译成具体原因', () => {
    expect(describeApiError(41100)).toContain('用户名或密码错误')
    expect(describeApiError(41102)).toContain('封禁')
    expect(describeApiError(44100)).toContain('过于频繁')
  })

  it('code 0 是前端合成的错误，直接用自带的 message', () => {
    const msg = '无法连接到服务器（http://127.0.0.1:8135）'
    expect(describeApiError(0, msg)).toBe(msg)
  })

  it('未收录的错误码退化为后端原文加错误码，不吞掉线索', () => {
    // 宁可显示英文 + 码，也不要显示一句无信息量的兜底
    expect(describeApiError(99999, 'something odd')).toBe('something odd（错误码 99999）')
  })

  it('未收录且没有 message 时仍然带出错误码', () => {
    expect(describeApiError(99999)).toBe('请求失败（错误码 99999）')
  })

  it('任何错误码都不会返回空字符串', () => {
    for (const code of [0, 40001, 43114, 41100, 99999]) {
      expect(describeApiError(code, 'x').length).toBeGreaterThan(0)
    }
  })

  it('指南与内容的错误码有中文说明，不再把英文 state conflict 甩给用户', () => {
    // 2026-12-15 花蝉反馈「指南编辑保存会失败」：ARCHIVED/DELETED 文章
    // 后端回 409/43910，而 errorMessages 里没有这个码，界面显示英文原文。
    expect(describeApiError(43910, 'state conflict')).toContain('已归档或已删除')
    expect(describeApiError(43910, 'state conflict')).not.toContain('state conflict')
    expect(describeApiError(43911, 'slug conflict')).toContain('slug')
    expect(describeApiError(43914, 'idempotency conflict')).toContain('重复提交')
    expect(describeApiError(51901, 'audit failed')).toContain('审计')
    expect(describeApiError(43410, 'content state conflict')).toContain('已归档或已删除')
    expect(describeApiError(43411, 'slug conflict')).toContain('slug')
  })

  it('43916 两个模块共用：考试文案与指南撤回超窗按 message 分流', () => {
    // 考试：retake requires approval
    expect(describeApiError(43916, 'retake requires approval')).toContain('管理员放行')
    // 指南：restore window expired
    const guide = describeApiError(43916, 'restore window expired')
    expect(guide).toContain('7 天')
    expect(guide).not.toContain('卷子')
  })

  it('43911 两个模块共用：考试「已是成员」与指南 slug 冲突按 message 分流', () => {
    const exam = describeApiError(43911, 'member profile exists')
    expect(exam).toContain('已经是成员')
    expect(exam).not.toContain('slug')
    // 指南侧文案不变
    expect(describeApiError(43911, 'slug conflict')).toContain('slug')
  })
})