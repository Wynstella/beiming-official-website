/** 运维任务页：只读列表 + 空态。 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, cleanup, waitFor } from '@testing-library/react'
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

const getOpsTasks = vi.fn(async (_params?: QueryParams): Promise<PageResult<OpsTask>> => ({
  items: [makeTask()],
  page: 1,
  pageSize: 20,
  total: 1,
}))

vi.mock('../../api/modules/ops', () => ({
  getOpsTasks: (params?: QueryParams) => getOpsTasks(params),
}))

import { OpsTasksPage } from './OpsTasksPage'

describe('OpsTasksPage 运维任务', () => {
  beforeEach(() => {
    cleanup()
    getOpsTasks.mockClear()
    getOpsTasks.mockImplementation(async () => ({ items: [makeTask()], page: 1, pageSize: 20, total: 1 }))
  })

  it('渲染任务行，且只提供只读视图', async () => {
    render(<MemoryRouter><OpsTasksPage /></MemoryRouter>)

    await waitFor(() => expect(screen.getByText('RESTART_CONTAINER')).toBeInTheDocument())
    expect(screen.getByText('task-1')).toBeInTheDocument()
    expect(screen.getByText('PENDING_APPROVAL')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /取消/ })).toBeNull()

    const first = getOpsTasks.mock.calls[0][0]
    expect(first?.page).toBe(1)
    expect(first?.pageSize).toBe(20)
  })

  it('没有任务时显示空态', async () => {
    getOpsTasks.mockImplementation(async () => ({ items: [], page: 1, pageSize: 20, total: 0 }))

    render(<MemoryRouter><OpsTasksPage /></MemoryRouter>)

    await waitFor(() => expect(screen.getByText('暂无任务')).toBeInTheDocument())
    expect(screen.queryByRole('table')).toBeNull()
  })
})
