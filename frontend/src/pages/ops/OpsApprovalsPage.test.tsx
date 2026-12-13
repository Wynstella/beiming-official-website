/** 运维审批页：只读列表 + 空态。 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, cleanup, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'

import type { OpsApproval, PageResult, QueryParams } from '../../api/modules/ops'

function makeApproval(overrides: Partial<OpsApproval> = {}): OpsApproval {
  return {
    approvalId: 'approval-1',
    taskId: 'task-1',
    status: 'PENDING',
    riskLevel: 'MEDIUM',
    requestedBy: 'usr_helper',
    approvedBy: null,
    reviewComment: null,
    createdAt: '2026-12-10T08:00:00Z',
    reviewedAt: null,
    expiresAt: '2026-12-11T08:00:00Z',
    ...overrides,
  }
}

const getOpsApprovals = vi.fn(async (_params?: QueryParams): Promise<PageResult<OpsApproval>> => ({
  items: [makeApproval()],
  page: 1,
  pageSize: 20,
  total: 1,
}))

vi.mock('../../api/modules/ops', () => ({
  getOpsApprovals: (params?: QueryParams) => getOpsApprovals(params),
}))

import { OpsApprovalsPage } from './OpsApprovalsPage'

describe('OpsApprovalsPage 运维审批', () => {
  beforeEach(() => {
    cleanup()
    getOpsApprovals.mockClear()
    getOpsApprovals.mockImplementation(async () => ({ items: [makeApproval()], page: 1, pageSize: 20, total: 1 }))
  })

  it('渲染审批行，不出现通过/驳回按钮', async () => {
    render(<MemoryRouter><OpsApprovalsPage /></MemoryRouter>)

    await waitFor(() => expect(screen.getByText('approval-1')).toBeInTheDocument())
    expect(screen.getByText('PENDING')).toBeInTheDocument()
    expect(screen.getByText('usr_helper')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /通过/ })).toBeNull()
    expect(screen.queryByRole('button', { name: /驳回/ })).toBeNull()
  })

  it('没有审批时显示空态', async () => {
    getOpsApprovals.mockImplementation(async () => ({ items: [], page: 1, pageSize: 20, total: 0 }))

    render(<MemoryRouter><OpsApprovalsPage /></MemoryRouter>)

    await waitFor(() => expect(screen.getByText('暂无审批')).toBeInTheDocument())
  })
})
