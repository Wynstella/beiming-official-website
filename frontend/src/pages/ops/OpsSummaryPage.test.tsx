/** 运维汇总页：计数、执行器未接入提示、缺口列表。 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, cleanup, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'

import type { OpsSummary } from '../../api/modules/ops'

const summary: OpsSummary = {
  service: 'ops-control',
  port: 18135,
  storageMode: 'POSTGRES',
  authMode: 'SESSION',
  adminAdapterMode: 'LOCAL',
  nodeAdapterMode: 'STUB',
  externalExecutorConnected: false,
  nodesTotal: 2,
  assetsTotal: 5,
  tasksTotal: 3,
  pendingApprovalsTotal: 1,
  productionGaps: ['EXTERNAL_EXECUTOR_NOT_CONNECTED', 'ONLINE_MAP_PROVIDER_HTTP_NOT_CONNECTED'],
  lastHeartbeatAt: '2026-12-13T06:00:00Z',
  lastAuditAt: null,
}

const getOpsSummary = vi.fn(async (): Promise<OpsSummary> => summary)

vi.mock('../../api/modules/ops', () => ({
  getOpsSummary: () => getOpsSummary(),
}))

import { OpsSummaryPage } from './OpsSummaryPage'

describe('OpsSummaryPage 运维汇总', () => {
  beforeEach(() => {
    cleanup()
    getOpsSummary.mockClear()
    getOpsSummary.mockImplementation(async () => summary)
  })

  it('渲染计数、存储模式与执行器状态', async () => {
    render(<MemoryRouter><OpsSummaryPage /></MemoryRouter>)

    await waitFor(() => expect(screen.getByText('运维汇总')).toBeInTheDocument())
    expect(screen.getByText('2')).toBeInTheDocument()
    expect(screen.getByText('5')).toBeInTheDocument()
    expect(screen.getByText('POSTGRES')).toBeInTheDocument()
    expect(screen.getByText(/未接入/)).toBeInTheDocument()
    expect(screen.getByText(/EXTERNAL_EXECUTOR_NOT_CONNECTED/)).toBeInTheDocument()
  })

  it('执行器已接入时不显示警示', async () => {
    getOpsSummary.mockImplementation(async () => ({ ...summary, externalExecutorConnected: true, productionGaps: [] }))

    render(<MemoryRouter><OpsSummaryPage /></MemoryRouter>)

    await waitFor(() => expect(screen.getByText('已接入')).toBeInTheDocument())
    expect(screen.queryByText(/不会真执行/)).toBeNull()
    expect(screen.getByText('后端没有上报缺口。')).toBeInTheDocument()
  })
})
