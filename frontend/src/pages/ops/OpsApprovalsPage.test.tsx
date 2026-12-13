/** 运维审批页：只读列表 + 空态。 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, cleanup, fireEvent, waitFor } from '@testing-library/react'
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

const approveOpsApproval = vi.fn(async (_id: string, _b: Record<string, unknown>) => ({ approvalId: 'approval-1' }))
const rejectOpsApproval = vi.fn(async (_id: string, _b: Record<string, unknown>) => ({ approvalId: 'approval-1' }))
const getOpsApprovals = vi.fn(async (_params?: QueryParams): Promise<PageResult<OpsApproval>> => ({
  items: [makeApproval()],
  page: 1,
  pageSize: 20,
  total: 1,
}))

vi.mock('../../api/modules/ops', () => ({
  getOpsApprovals: (params?: QueryParams) => getOpsApprovals(params),
  approveOpsApproval: (id: string, b: Record<string, unknown>) => approveOpsApproval(id, b),
  rejectOpsApproval: (id: string, b: Record<string, unknown>) => rejectOpsApproval(id, b),
}))

import { OpsApprovalsPage } from './OpsApprovalsPage'

describe('OpsApprovalsPage 运维审批', () => {
  beforeEach(() => {
    cleanup()
    getOpsApprovals.mockClear()
    approveOpsApproval.mockClear()
    rejectOpsApproval.mockClear()
    getOpsApprovals.mockImplementation(async () => ({ items: [makeApproval()], page: 1, pageSize: 20, total: 1 }))
  })

  it('渲染审批行，待审的可以审批', async () => {
    render(<MemoryRouter><OpsApprovalsPage /></MemoryRouter>)

    await waitFor(() => expect(screen.getByText('approval-1')).toBeInTheDocument())
    expect(screen.getByText('PENDING')).toBeInTheDocument()
    expect(screen.getByText('usr_helper')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '审批' })).toBeInTheDocument()
  })

  it('点审批要填意见，通过后调用接口', async () => {
    render(<MemoryRouter><OpsApprovalsPage /></MemoryRouter>)
    await waitFor(() => expect(screen.getByText('approval-1')).toBeInTheDocument())

    fireEvent.click(screen.getByRole('button', { name: '审批' }))
    fireEvent.click(screen.getByRole('button', { name: '通过' }))
    await waitFor(() => expect(screen.getByText('审批意见至少 2 个字。')).toBeInTheDocument())
    expect(approveOpsApproval).not.toHaveBeenCalled()

    fireEvent.change(screen.getByPlaceholderText('审批意见'), { target: { value: '维护窗口内执行' } })
    fireEvent.click(screen.getByRole('button', { name: '通过' }))
    await waitFor(() => expect(approveOpsApproval).toHaveBeenCalledWith('approval-1', { reason: '维护窗口内执行' }))
  })

  it('已审的审批不再显示操作按钮', async () => {
    getOpsApprovals.mockImplementation(async () => ({ items: [makeApproval({ status: 'APPROVED' })], page: 1, pageSize: 20, total: 1 }))
    render(<MemoryRouter><OpsApprovalsPage /></MemoryRouter>)

    await waitFor(() => expect(screen.getByText('APPROVED')).toBeInTheDocument())
    expect(screen.queryByRole('button', { name: '审批' })).toBeNull()
  })

  it('没有审批时显示空态', async () => {
    getOpsApprovals.mockImplementation(async () => ({ items: [], page: 1, pageSize: 20, total: 0 }))

    render(<MemoryRouter><OpsApprovalsPage /></MemoryRouter>)

    await waitFor(() => expect(screen.getByText('暂无审批')).toBeInTheDocument())
  })
})
