/** 日志页：事由必填、目标必填，查询后展示日志行。 */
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
const queryOpsNodeLogs = vi.fn(async (_id: string, _b: Record<string, unknown>) => ({
  nodeId: 'node-1', targetType: 'CONTAINER', targetId: 'beiming-backend',
  logSummary: ['[INFO] simulated log line'], stale: false,
}))

vi.mock('../../api/modules/ops', () => ({
  getOpsNodes: (p?: QueryParams) => getOpsNodes(p),
  queryOpsNodeLogs: (id: string, b: Record<string, unknown>) => queryOpsNodeLogs(id, b),
}))

import { OpsLogsPage } from './OpsLogsPage'

describe('OpsLogsPage 日志查询', () => {
  beforeEach(() => {
    cleanup()
    getOpsNodes.mockClear()
    queryOpsNodeLogs.mockClear()
  })

  it('缺目标或事由时只给中文提示，不发请求', async () => {
    render(<MemoryRouter><OpsLogsPage /></MemoryRouter>)
    await waitFor(() => expect(getOpsNodes).toHaveBeenCalled())

    fireEvent.click(screen.getByRole('button', { name: '查询' }))
    await waitFor(() => expect(screen.getByText('目标 ID 必填。')).toBeInTheDocument())

    fireEvent.change(screen.getByPlaceholderText('目标 ID'), { target: { value: 'c-1' } })
    fireEvent.click(screen.getByRole('button', { name: '查询' }))
    await waitFor(() => expect(screen.getByText(/事由至少 2 个字/)).toBeInTheDocument())

    expect(queryOpsNodeLogs).not.toHaveBeenCalled()
  })

  it('填全后查询并渲染日志', async () => {
    render(<MemoryRouter><OpsLogsPage /></MemoryRouter>)
    await waitFor(() => expect(getOpsNodes).toHaveBeenCalled())

    fireEvent.change(screen.getByPlaceholderText('目标 ID'), { target: { value: 'beiming-backend' } })
    fireEvent.change(screen.getByPlaceholderText('事由（必填）'), { target: { value: '排查启动失败' } })
    fireEvent.click(screen.getByRole('button', { name: '查询' }))

    await waitFor(() => expect(screen.getByText(/simulated log line/)).toBeInTheDocument())
    expect(queryOpsNodeLogs).toHaveBeenCalledWith('node-1', {
      targetType: 'CONTAINER', targetId: 'beiming-backend', tailLines: 100, reason: '排查启动失败',
    })
  })
})
