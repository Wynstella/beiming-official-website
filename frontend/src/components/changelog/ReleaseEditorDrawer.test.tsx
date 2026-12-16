/**
 * 新建/编辑更新日志的抽屉 —— 先写测试，边界都来自后端的真实拒绝条件。
 *
 * 后端会拒的三种情况必须在点按钮之前就拦住：
 *   - slug 非法（`40001`）
 *   - groups 为空或某组没有条目（`49315`）
 *   - SECURITY 类型缺 securityPublicSummary（`49314`）
 *
 * 这三条如果只靠后端回错误码，用户看到的是英文错误提示，还得自己猜哪里错了。
 */
import { describe, it, expect, vi } from 'vitest'
import { render, screen, fireEvent } from '@testing-library/react'
import { ReleaseEditorDrawer } from './ReleaseEditorDrawer'

function fillBasics() {
  fireEvent.change(screen.getByPlaceholderText('v1-8-0'), { target: { value: 'v1-8-0' } })
  fireEvent.change(screen.getByPlaceholderText('v1.8.0'), { target: { value: 'v1.8.0' } })
  fireEvent.change(screen.getByLabelText('版本标题'), { target: { value: '秋季更新' } })
}

describe('ReleaseEditorDrawer', () => {
  it('空表单提交时不发请求，并指出缺什么', () => {
    const onSubmit = vi.fn()
    render(<ReleaseEditorDrawer onClose={() => {}} onSubmit={onSubmit} />)

    fireEvent.click(screen.getByText('创建版本'))

    expect(onSubmit).not.toHaveBeenCalled()
    // 用整句断言：label 本身也叫 slug，/slug/ 会命中两个
    expect(screen.getByText('slug 不能空，它是这条发布的网址标识')).toBeTruthy()
  })

  it('slug 填中文时提示格式，不是等后端回 40001', () => {
    const onSubmit = vi.fn()
    render(<ReleaseEditorDrawer onClose={() => {}} onSubmit={onSubmit} />)

    fireEvent.change(screen.getByPlaceholderText('v1-8-0'), { target: { value: '秋季更新' } })
    fireEvent.change(screen.getByPlaceholderText('v1.8.0'), { target: { value: 'v1.8.0' } })
    fireEvent.change(screen.getByLabelText('版本标题'), { target: { value: '秋季更新' } })
    fireEvent.click(screen.getByText('创建版本'))

    expect(onSubmit).not.toHaveBeenCalled()
    expect(screen.getByText(/小写字母/)).toBeTruthy()
  })

  it('分组里一条都没填时拦住 —— 后端这里回 49315', () => {
    const onSubmit = vi.fn()
    render(<ReleaseEditorDrawer onClose={() => {}} onSubmit={onSubmit} />)

    fillBasics()
    fireEvent.click(screen.getByText('创建版本'))

    expect(onSubmit).not.toHaveBeenCalled()
    expect(screen.getByText(/每组至少要有一条/)).toBeTruthy()
  })

  it('正文说明有并排实时预览，不是纯写', () => {
    render(<ReleaseEditorDrawer onClose={() => {}} onSubmit={() => {}} />)
    expect(screen.getByText('实时预览')).toBeTruthy()
    const area = screen.getByPlaceholderText(/想多写一点的放这里/)
    fireEvent.change(area, { target: { value: '## 改动清单\n\n- 新地图' } })
    expect(screen.getByRole('heading', { level: 2, name: '改动清单' })).toBeTruthy()
  })

  it('填齐后交出的 payload 与后端字段对齐', () => {
    const onSubmit = vi.fn()
    render(<ReleaseEditorDrawer onClose={() => {}} onSubmit={onSubmit} />)

    fillBasics()
    fireEvent.change(screen.getByLabelText('条目 1'), { target: { value: '新增秋季地图' } })
    fireEvent.change(screen.getByPlaceholderText('说明这条改了什么，玩家能看懂的话'), {
      target: { value: '雨林地图，含三处新遗迹' },
    })
    fireEvent.change(screen.getByPlaceholderText('为什么建这个版本，会进审计'), {
      target: { value: '秋季内容上线' },
    })
    fireEvent.click(screen.getByText('创建版本'))

    expect(onSubmit).toHaveBeenCalledTimes(1)
    const payload = onSubmit.mock.calls[0][0]
    expect(payload.slug).toBe('v1-8-0')
    expect(payload.versionName).toBe('v1.8.0')
    expect(payload.title).toBe('秋季更新')
    expect(payload.reason).toBe('秋季内容上线')
    expect(payload.groups).toHaveLength(1)
    expect(payload.groups[0].type).toBe('ADDED')
    expect(payload.groups[0].items[0].title).toBe('新增秋季地图')
    expect(payload.groups[0].items[0].description).toBe('雨林地图，含三处新遗迹')
  })

  it('选安全类型才出现对外说明输入框 —— 别的类型不需要，别一直摆着', () => {
    render(<ReleaseEditorDrawer onClose={() => {}} onSubmit={vi.fn()} />)

    expect(screen.queryByLabelText('对外安全说明')).toBeNull()

    fireEvent.change(screen.getByLabelText('版本类型'), { target: { value: 'SECURITY' } })
    expect(screen.getByLabelText('对外安全说明')).toBeTruthy()
  })

  it('安全类型不填对外说明就拦住 —— 后端回 49314', () => {
    const onSubmit = vi.fn()
    render(<ReleaseEditorDrawer onClose={() => {}} onSubmit={onSubmit} />)

    fillBasics()
    fireEvent.change(screen.getByLabelText('版本类型'), { target: { value: 'SECURITY' } })
    fireEvent.change(screen.getByLabelText('条目 1'), { target: { value: '修复权限绕过' } })
    fireEvent.change(screen.getByPlaceholderText('为什么建这个版本，会进审计'), {
      target: { value: '安全修复' },
    })
    fireEvent.click(screen.getByText('创建版本'))

    expect(onSubmit).not.toHaveBeenCalled()
    expect(screen.getByText(/安全公告要有一句对外说明/)).toBeTruthy()
  })

  it('能加分组，也能删到只剩一组', () => {
    render(<ReleaseEditorDrawer onClose={() => {}} onSubmit={vi.fn()} />)

    fireEvent.click(screen.getByText('加一组'))
    expect(screen.getAllByLabelText(/条目 1/)).toHaveLength(2)

    fireEvent.click(screen.getAllByText('删除这组')[0])
    expect(screen.getAllByLabelText(/条目 1/)).toHaveLength(1)
    // 最后一组不给删，否则表单一进来就是空结构
    expect(screen.queryByText('删除这组')).toBeNull()
  })
})
