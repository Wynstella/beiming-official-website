/** 扩展模块六卡：健康状态、版本、汇总计数；单模块失败不影响其他卡。 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, cleanup, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'

const get = vi.fn(async (url: string, _opts?: unknown): Promise<Record<string, unknown>> => {
  if (url.endsWith('/health')) return { service: 'x', status: 'READY', version: '1.0.0' }
  if (url.includes('cloudreve-sync')) return { service: 'cloudreve-sync', storageMode: 'IN_MEMORY', sharesTotal: 3, gaps: ['X'] }
  return { service: 'x', storageMode: 'IN_MEMORY' }
})

vi.mock('../../../api/client', () => ({
  get: (url: string, opts?: unknown) => get(url, opts as never),
}))

import { ExtensionsPage } from './ExtensionsPage'

describe('ExtensionsPage 运维扩展', () => {
  beforeEach(() => {
    cleanup()
    get.mockClear()
  })

  it('六张卡都渲染，健康状态与版本可见', async () => {
    render(<MemoryRouter><ExtensionsPage /></MemoryRouter>)

    await waitFor(() => expect(screen.getByText('Cloudreve 同步')).toBeInTheDocument())
    expect(screen.getByText('备份恢复')).toBeInTheDocument()
    expect(screen.getByText('告警')).toBeInTheDocument()
    expect(screen.getByText('插件集成')).toBeInTheDocument()
    expect(screen.getByText('跨端通知')).toBeInTheDocument()
    expect(screen.getByText('镜像市场')).toBeInTheDocument()

    await waitFor(() => expect(screen.getAllByText('READY').length).toBe(6))
    expect(screen.getAllByText('版本 1.0.0').length).toBe(6)
  })

  it('某模块健康接口失败时只在该卡片显示失败', async () => {
    get.mockImplementation(async (url: string) => {
      if (url.includes('alerting/health')) throw new Error('alerting 不可达')
      if (url.endsWith('/health')) return { service: 'x', status: 'READY', version: '1.0.0' }
      return { storageMode: 'IN_MEMORY' }
    })

    render(<MemoryRouter><ExtensionsPage /></MemoryRouter>)

    await waitFor(() => expect(screen.getByText(/alerting 不可达/)).toBeInTheDocument())
    expect(screen.getAllByText('READY').length).toBe(5)
  })
})
