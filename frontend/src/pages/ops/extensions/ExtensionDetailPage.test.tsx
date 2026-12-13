/** 扩展详情：列表、空态、字段详情；模块名不认识时给空态。 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, cleanup, fireEvent, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'

const get = vi.fn(async (_url: string, _opts?: unknown): Promise<Record<string, unknown>> => ({
  items: [{ shareId: 'share-1', status: 'ACTIVE', createdAt: '2026-12-01T00:00:00Z' }],
  page: 1, pageSize: 20, total: 1,
}))

vi.mock('../../../api/client', () => ({
  get: (url: string, opts?: unknown) => get(url, opts as never),
}))

import { ExtensionDetailPage } from './ExtensionDetailPage'

function renderAt(path: string) {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route path="/ops/extensions/:module" element={<ExtensionDetailPage />} />
      </Routes>
    </MemoryRouter>,
  )
}

describe('ExtensionDetailPage 扩展详情', () => {
  beforeEach(() => {
    cleanup()
    get.mockClear()
    get.mockImplementation(async () => ({
      items: [{ shareId: 'share-1', status: 'ACTIVE', createdAt: '2026-12-01T00:00:00Z' }],
      page: 1, pageSize: 20, total: 1,
    }))
  })

  it('按模块配置请求列表并渲染派生列', async () => {
    renderAt('/ops/extensions/cloudreve')

    await waitFor(() => expect(screen.getByText('share-1')).toBeInTheDocument())
    expect(screen.getByText('状态')).toBeInTheDocument()
    expect(get.mock.calls[0][0]).toBe('/api/v1/cloudreve-sync/shares')

    fireEvent.click(screen.getByRole('button', { name: '查看第一条的全部字段' }))
    await waitFor(() => expect(screen.getByText('字段详情')).toBeInTheDocument())
  })

  it('没有记录时给空态', async () => {
    get.mockImplementation(async () => ({ items: [], page: 1, pageSize: 20, total: 0 }))
    renderAt('/ops/extensions/backup')

    await waitFor(() => expect(screen.getByText('暂无数据')).toBeInTheDocument())
  })

  it('模块名不认识时明确说没有这个模块', async () => {
    renderAt('/ops/extensions/nope')
    await waitFor(() => expect(screen.getByText('没有这个模块')).toBeInTheDocument())
    expect(get).not.toHaveBeenCalled()
  })
})
