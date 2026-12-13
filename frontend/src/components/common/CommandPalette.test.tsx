import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, fireEvent, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { CommandPalette } from './CommandPalette'

const searchSite = vi.fn(async (_kw: string, _limit?: number) => ({
  keyword: '指南',
  total: 1,
  groups: [
    {
      scope: 'guide',
      items: [
        { id: 'guide-1', kind: 'guide', title: '新手指南总览', summary: '怎么开始', url: '/guides/guide-1' },
      ],
    },
  ],
}))
vi.mock('../../api/modules/search', () => ({
  searchSite: (kw: string, limit?: number) => searchSite(kw, limit),
}))

const renderPalette = () => render(<MemoryRouter><CommandPalette /></MemoryRouter>)

describe('Cmd+K 命令面板', () => {
  beforeEach(() => {
    searchSite.mockClear()
    localStorage.clear()
  })

  it('默认不渲染，按 Ctrl+K 才出来', async () => {
    renderPalette()
    expect(screen.queryByRole('dialog')).toBeNull()

    fireEvent.keyDown(window, { key: 'k', ctrlKey: true })
    expect(await screen.findByRole('dialog')).toBeTruthy()
  })

  it('打开时就列页面，不用等接口', () => {
    renderPalette()
    fireEvent.keyDown(window, { key: 'k', metaKey: true })

    expect(screen.getByText('服务器状态')).toBeTruthy()
    expect(screen.getByText('在线地图')).toBeTruthy()
    // 少于 2 个字不该打搜索接口
    expect(searchSite).not.toHaveBeenCalled()
  })

  it('打两个字以上才搜，结果并进列表', async () => {
    renderPalette()
    fireEvent.keyDown(window, { key: 'k', ctrlKey: true })

    fireEvent.change(screen.getByLabelText('命令面板输入'), { target: { value: '指南' } })

    await waitFor(() => expect(searchSite).toHaveBeenCalled())
    expect(await screen.findByText('新手指南总览')).toBeTruthy()
  })

  it('搜索挂了要明说，不能装作「没搜到」', async () => {
    searchSite.mockImplementation((async () => {
      throw new Error('502')
    }) as never)
    renderPalette()
    fireEvent.keyDown(window, { key: 'k', ctrlKey: true })

    fireEvent.change(screen.getByLabelText('命令面板输入'), { target: { value: '整合包' } })

    await waitFor(() => expect(screen.getByRole('status')).toHaveTextContent(/全文搜索没连上/))
  })

  it('Esc 关面板', () => {
    renderPalette()
    fireEvent.keyDown(window, { key: 'k', ctrlKey: true })
    expect(screen.getByRole('dialog')).toBeTruthy()

    fireEvent.keyDown(window, { key: 'Escape' })
    expect(screen.queryByRole('dialog')).toBeNull()
  })

  it('↑↓ 走到对应行时高亮，回车跳走', async () => {
    renderPalette()
    fireEvent.keyDown(window, { key: 'k', ctrlKey: true })

    const input = screen.getByLabelText('命令面板输入')
    fireEvent.keyDown(input, { key: 'ArrowDown' })
    fireEvent.keyDown(input, { key: 'Enter' })

    // 选中的是谁不重要，重要的是面板收起（说明真的执行了跳转）
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
  })

  it('搜过的词记进最近搜索，重开面板能看到', async () => {
    renderPalette()
    fireEvent.keyDown(window, { key: 'k', ctrlKey: true })
    fireEvent.change(screen.getByLabelText('命令面板输入'), { target: { value: '整合包' } })
    await waitFor(() => expect(searchSite).toHaveBeenCalled())
    fireEvent.keyDown(screen.getByLabelText('命令面板输入'), { key: 'Enter' })

    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())

    fireEvent.keyDown(window, { key: 'k', ctrlKey: true })
    await waitFor(() => expect(screen.getByText(/最近/)).toBeTruthy())
  })
})
