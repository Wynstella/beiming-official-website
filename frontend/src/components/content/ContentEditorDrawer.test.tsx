/**
 * 内容编辑器抽屉（公告 / 日历共用）—— 锁住「预览要真的渲染 Markdown」这条：
 *
 * 2026-12-15 花蝉反馈「md 编辑一点预览都没有纯写」：这儿的预览原来是
 * `whitespace-pre-wrap` 原样显示源码，井号和星号都露在外面，等于没预览。
 * 现在改成并排的 Prose 渲染，并且编辑区带 MarkdownToolbar。
 */
import { describe, it, expect, vi } from 'vitest'
import { render, screen, fireEvent } from '@testing-library/react'
import { ContentEditorDrawer } from './ContentEditorDrawer'

function renderDrawer(onSave = vi.fn()) {
  render(
    <ContentEditorDrawer
      title="编辑公告"
      status="DRAFT"
      actions={[]}
      onClose={() => {}}
      onSave={onSave}
      onAction={() => {}}
      initial={{ title: '冬季维护', summary: '摘要', body: '## 维护窗口\n\n**请提前安排**' }}
    />,
  )
  return onSave
}

describe('ContentEditorDrawer', () => {
  it('正文区并排显示实时预览，Markdown 真的渲染成标签而不是原样露出源码', () => {
    renderDrawer()
    expect(screen.getByText('实时预览')).toBeTruthy()
    expect(screen.getByRole('heading', { level: 2, name: '维护窗口' })).toBeTruthy()
    expect(screen.getByText('请提前安排').tagName).toBe('STRONG')
  })

  it('改正文时预览跟着变（不用点任何预览按钮）', () => {
    renderDrawer()
    const area = screen.getByPlaceholderText(/正文用 Markdown 写/)
    fireEvent.change(area, { target: { value: '### 新章节\n\n- 一\n- 二' } })
    expect(screen.getByRole('heading', { level: 3, name: '新章节' })).toBeTruthy()
    expect(screen.queryByRole('heading', { level: 2, name: '维护窗口' })).toBeNull()
  })

  it('编辑区有 Markdown 工具条（不再纯写）', () => {
    renderDrawer()
    expect(screen.getByRole('button', { name: 'H2' })).toBeTruthy()
    expect(screen.getByRole('button', { name: 'B' })).toBeTruthy()
  })

  it('保存时把摘要空串照传，不吞掉字段（否则后端 containsKey 为 false 保留旧值）', () => {
    const onSave = vi.fn()
    render(
      <ContentEditorDrawer
        title="编辑公告"
        status="DRAFT"
        actions={[]}
        showTransitions={false}
        onClose={() => {}}
        onSave={onSave}
        onAction={() => {}}
        initial={{ title: '冬季维护', summary: '摘要', body: '## 维护窗口' }}
      />,
    )
    fireEvent.change(screen.getByPlaceholderText('列表里显示的一两句话'), { target: { value: '' } })
    fireEvent.change(screen.getByPlaceholderText('为什么新建这条内容，会进审计'), { target: { value: '测试' } })
    fireEvent.click(screen.getByRole('button', { name: '保存' }))
    expect(onSave).toHaveBeenCalledTimes(1)
    expect(onSave.mock.calls[0][0].summary).toBe('')
  })
})
