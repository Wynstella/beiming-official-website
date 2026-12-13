/** 文件页：未查询时给引导空态；查询后渲染文件行。 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, cleanup, fireEvent, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'

import type { OpsFile, OpsNode, PageResult, QueryParams } from '../../api/modules/ops'

const node: OpsNode = {
  nodeId: 'node-1', displayName: '成都主节点', status: 'ONLINE', endpointSummary: '10.0.0.2:9443',
  version: null, capabilities: [], labels: {}, lastHeartbeatAt: null, lastSeenRequestId: null,
  tokenDigest: '', createdBy: 'u', updatedBy: 'u', createdAt: '2026-11-01T00:00:00Z', updatedAt: '2026-11-01T00:00:00Z',
}

const file: OpsFile = {
  nodeId: 'node-1', rootAlias: 'mc-config', path: '/server.properties', name: 'server.properties',
  type: 'FILE', sizeBytes: 2048, editableText: true, modifiedAt: '2026-12-01T00:00:00Z',
}

const getOpsNodes = vi.fn(async (_p?: QueryParams): Promise<PageResult<OpsNode>> => ({ items: [node], page: 1, pageSize: 100, total: 1 }))
const getOpsNodeFiles = vi.fn(async (_id: string, _p: QueryParams) => ({ items: [file], rootAlias: 'mc-config', path: '/', stale: false }))

vi.mock('../../api/modules/ops', () => ({
  getOpsNodes: (p?: QueryParams) => getOpsNodes(p),
  getOpsNodeFiles: (id: string, p: QueryParams) => getOpsNodeFiles(id, p),
}))

import { OpsFilesPage } from './OpsFilesPage'

describe('OpsFilesPage 节点文件', () => {
  beforeEach(() => {
    cleanup()
    getOpsNodes.mockClear()
    getOpsNodeFiles.mockClear()
  })

  it('未查询时给引导空态，点浏览后请求并渲染', async () => {
    render(<MemoryRouter><OpsFilesPage /></MemoryRouter>)

    await waitFor(() => expect(getOpsNodes).toHaveBeenCalled())
    await waitFor(() => expect((screen.getByRole('combobox') as HTMLSelectElement).value).toBe('node-1'))
    expect(screen.getByText('选择节点与根目录')).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: '浏览' }))
    await waitFor(() => expect(screen.getByText('server.properties')).toBeInTheDocument())
    expect(getOpsNodeFiles).toHaveBeenCalledWith('node-1', { rootAlias: 'mc-config', path: '/' })
  })

  it('目录为空时给出空态', async () => {
    getOpsNodeFiles.mockImplementation(async () => ({ items: [], rootAlias: 'mc-config', path: '/', stale: false }))

    render(<MemoryRouter><OpsFilesPage /></MemoryRouter>)
    await waitFor(() => expect(getOpsNodes).toHaveBeenCalled())
    await waitFor(() => expect((screen.getByRole('combobox') as HTMLSelectElement).value).toBe('node-1'))
    fireEvent.click(screen.getByRole('button', { name: '浏览' }))

    await waitFor(() => expect(screen.getByText('目录为空')).toBeInTheDocument())
  })
})
