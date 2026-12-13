/** 运维任务页：只读列表 + 空态。 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, cleanup, fireEvent, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'

import type { OpsTask, PageResult, QueryParams } from '../../api/modules/ops'

function makeTask(overrides: Partial<OpsTask> = {}): OpsTask {
  return {
    taskId: 'task-1',
    taskType: 'RESTART_CONTAINER',
    status: 'PENDING_APPROVAL',
    riskLevel: 'MEDIUM',
    nodeId: 'node-1',
    targetType: 'DOCKER_CONTAINER',
    targetId: 'container-1',
    reason: '例行重启',
    approvalId: 'approval-1',
    nodeRequestId: null,
    failureReason: null,
    createdBy: 'usr_admin',
    createdAt: '2026-12-10T08:00:00Z',
    updatedAt: '2026-12-10T08:00:00Z',
    expiresAt: '2026-12-11T08:00:00Z',
    ...overrides,
  }
}

const cancelOpsTask = vi.fn(async (_id: string, _body: Record<string, unknown>) => ({ taskId: 'task-1' }))
const getOpsTasks = vi.fn(async (_params?: QueryParams): Promise<PageResult<OpsTask>> => ({
  items: [makeTask()],
  page: 1,
  pageSize: 20,
  total: 1,
}))

vi.mock('../../api/modules/ops', () => ({
  getOpsTasks: (params?: QueryParams) => getOpsTasks(params),
  cancelOpsTask: (id: string, body: Record<string, unknown>) => cancelOpsTask(id, body),
}))

import { OpsTasksPage } from './OpsTasksPage'

describe('OpsTasksPage 运维任务', () => {
  beforeEach(() => {
    cleanup()
    getOpsTasks.mockClear()
    cancelOpsTask.mockClear()
    getOpsTasks.mockImplementation(async () => ({ items: [makeTask()], page: 1, pageSize: 20, total: 1 }))
  })

  it('渲染任务行，待处理任务可以取消', async () => {
    render(<MemoryRouter><OpsTasksPage /></MemoryRouter>)

    await waitFor(() => expect(screen.getByText('RESTART_CONTAINER')).toBeInTheDocument())
    expect(screen.getByText('task-1')).toBeInTheDocument()
    expect(screen.getByText('PENDING_APPROVAL')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '取消' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: '发起任务' })).toHaveAttribute('href', '/ops/tasks/new')

    const first = getOpsTasks.mock.calls[0][0]
    expect(first?.page).toBe(1)
    expect(first?.pageSize).toBe(20)
  })

  it('点取消要填事由，填满后调用取消接口', async () => {
    render(<MemoryRouter><OpsTasksPage /></MemoryRouter>)
    await waitFor(() => expect(screen.getByText('task-1')).toBeInTheDocument())

    fireEvent.click(screen.getByRole('button', { name: '取消' }))
    fireEvent.click(screen.getByRole('button', { name: '确认取消' }))
    await waitFor(() => expect(screen.getByText('取消事由至少 2 个字。')).toBeInTheDocument())
    expect(cancelOpsTask).not.toHaveBeenCalled()

    fireEvent.change(screen.getByPlaceholderText('取消事由'), { target: { value: '改到维护窗口' } })
    fireEvent.click(screen.getByRole('button', { name: '确认取消' }))
    await waitFor(() => expect(cancelOpsTask).toHaveBeenCalledWith('task-1', { reason: '改到维护窗口' }))
  })

  it('没有任务时显示空态', async () => {
    getOpsTasks.mockImplementation(async () => ({ items: [], page: 1, pageSize: 20, total: 0 }))

    render(<MemoryRouter><OpsTasksPage /></MemoryRouter>)

    await waitFor(() => expect(screen.getByText('暂无任务')).toBeInTheDocument())
    expect(screen.queryByRole('table')).toBeNull()
  })
})
