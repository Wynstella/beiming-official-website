/** 发起任务页：必填校验、高风险确认、提交调用。 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, cleanup, fireEvent, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'

import type { OpsNode, PageResult, QueryParams } from '../../api/modules/ops'

const node: OpsNode = {
  nodeId: 'node-1', displayName: '成都主节点', status: 'ONLINE', endpointSummary: '10.0.0.2:9443',
  version: null, capabilities: [], labels: {}, lastHeartbeatAt: null, lastSeenRequestId: null,
  tokenDigest: '', createdBy: 'u', updatedBy: 'u', createdAt: '2026-11-01T00:00:00Z', updatedAt: '2026-11-01T00:00:00Z',
}

const getOpsNodes = vi.fn(async (_p?: QueryParams): Promise<PageResult<OpsNode>> => ({ items: [node], page: 1, pageSize: 100, total: 1 }))
const createOpsTask = vi.fn(async (_body: Record<string, unknown>) => ({ taskId: 'task-9' }))

vi.mock('../../api/modules/ops', () => ({
  getOpsNodes: (p?: QueryParams) => getOpsNodes(p),
  createOpsTask: (b: Record<string, unknown>) => createOpsTask(b),
}))

import { OpsTaskNewPage } from './OpsTaskNewPage'

describe('OpsTaskNewPage 发起任务', () => {
  beforeEach(() => {
    cleanup()
    getOpsNodes.mockClear()
    createOpsTask.mockClear()
  })

  it('目标或事由缺失时给中文提示，不发请求', async () => {
    render(<MemoryRouter><OpsTaskNewPage /></MemoryRouter>)
    await waitFor(() => expect(getOpsNodes).toHaveBeenCalled())

    fireEvent.click(screen.getByRole('button', { name: '提交任务' }))
    await waitFor(() => expect(screen.getByText('目标 ID 必填。')).toBeInTheDocument())

    fireEvent.change(screen.getByPlaceholderText(/containerId/), { target: { value: 'c-1' } })
    fireEvent.click(screen.getByRole('button', { name: '提交任务' }))
    await waitFor(() => expect(screen.getByText('事由至少 2 个字。')).toBeInTheDocument())
    expect(createOpsTask).not.toHaveBeenCalled()
  })

  it('普通任务直接提交，高风险要先填确认', async () => {
    render(<MemoryRouter><OpsTaskNewPage /></MemoryRouter>)
    await waitFor(() => expect(getOpsNodes).toHaveBeenCalled())

    fireEvent.change(screen.getByPlaceholderText(/containerId/), { target: { value: 'c-1' } })
    fireEvent.change(screen.getByPlaceholderText(/事由/), { target: { value: '例行重启' } })
    fireEvent.click(screen.getByRole('button', { name: '提交任务' }))
    await waitFor(() => expect(createOpsTask).toHaveBeenCalledTimes(1))
    expect(createOpsTask.mock.calls[0][0]).toMatchObject({ taskType: 'CONTAINER_RESTART', targetId: 'c-1', reason: '例行重启' })

    fireEvent.change(screen.getByRole('combobox', { name: /任务类型/ }), { target: { value: 'CONTAINER_DELETE' } })
    await waitFor(() => expect(screen.getByText(/高风险确认/)).toBeInTheDocument())
  })
})
