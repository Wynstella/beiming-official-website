/** 运维审计页：只读列表 + 空态。 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, cleanup, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'

import type { OpsAuditLog, PageResult, QueryParams } from '../../api/modules/ops'

function makeLog(overrides: Partial<OpsAuditLog> = {}): OpsAuditLog {
  return {
    id: 'log-1',
    requestId: 'req-1',
    actorUserId: 'usr_admin',
    actorRole: 'ADMIN',
    actorPermissions: ['OPS_WRITE'],
    targetType: 'NODE',
    targetId: 'node-1',
    action: 'NODE_DISABLE',
    riskLevel: 'HIGH',
    reason: '维护',
    result: 'SUCCESS',
    failureReason: null,
    createdAt: '2026-12-10T08:00:00Z',
    ...overrides,
  }
}

const getOpsAuditLogs = vi.fn(async (_params?: QueryParams): Promise<PageResult<OpsAuditLog>> => ({
  items: [makeLog()],
  page: 1,
  pageSize: 20,
  total: 1,
}))

vi.mock('../../api/modules/ops', () => ({
  getOpsAuditLogs: (params?: QueryParams) => getOpsAuditLogs(params),
}))

import { OpsAuditLogsPage } from './OpsAuditLogsPage'

describe('OpsAuditLogsPage 运维审计', () => {
  beforeEach(() => {
    cleanup()
    getOpsAuditLogs.mockClear()
    getOpsAuditLogs.mockImplementation(async () => ({ items: [makeLog()], page: 1, pageSize: 20, total: 1 }))
  })

  it('渲染审计行，带操作人与结果', async () => {
    render(<MemoryRouter><OpsAuditLogsPage /></MemoryRouter>)

    await waitFor(() => expect(screen.getByText('NODE_DISABLE')).toBeInTheDocument())
    expect(screen.getByText('usr_admin（ADMIN）')).toBeInTheDocument()
    expect(screen.getByText('SUCCESS')).toBeInTheDocument()
    expect(screen.getByText('node-1', { exact: false })).toBeInTheDocument()
  })

  it('没有记录时显示空态', async () => {
    getOpsAuditLogs.mockImplementation(async () => ({ items: [], page: 1, pageSize: 20, total: 0 }))

    render(<MemoryRouter><OpsAuditLogsPage /></MemoryRouter>)

    await waitFor(() => expect(screen.getByText('暂无审计记录')).toBeInTheDocument())
  })
})
