/** 节点详情页：概要与能力点、三个快照 tab、空态。 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, cleanup, fireEvent, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'

import type {
  OpsContainer,
  OpsMinecraftInstance,
  OpsNode,
  OpsNodeMetric,
  OpsVm,
  PageResult,
} from '../../api/modules/ops'

const node: OpsNode = {
  nodeId: 'node-1',
  displayName: '成都主节点',
  status: 'ONLINE',
  endpointSummary: '10.0.0.2:9443',
  version: '1.4.0',
  capabilities: ['CONTAINER_READ'],
  labels: {},
  lastHeartbeatAt: '2026-12-13T06:00:00Z',
  lastSeenRequestId: 'req-9',
  tokenDigest: 'digest',
  createdBy: 'usr_admin',
  updatedBy: 'usr_admin',
  createdAt: '2026-11-01T00:00:00Z',
  updatedAt: '2026-12-13T06:00:00Z',
}

const metric: OpsNodeMetric = {
  cpuUsagePercent: 12.5,
  memoryUsagePercent: 40,
  diskUsagePercent: 61,
  collectedAt: '2026-12-13T06:00:00Z',
}

function page<T>(items: T[]): PageResult<T> {
  return { items, page: 1, pageSize: 20, total: items.length }
}

const container: OpsContainer = {
  containerId: 'c-1',
  nodeId: 'node-1',
  name: 'beiming-backend',
  image: 'beiming/backend:1.4.0',
  runtime: 'docker',
  status: 'RUNNING',
  lastSyncedAt: '2026-12-13T06:00:00Z',
  stale: false,
}

const vm: OpsVm = {
  vmId: 'vm-1',
  nodeId: 'node-1',
  name: 'win-ops',
  platform: 'hyperv',
  status: 'RUNNING',
  lastSyncedAt: '2026-12-13T06:00:00Z',
}

const instance: OpsMinecraftInstance = {
  instanceId: 'mc-1',
  nodeId: 'node-1',
  publicInstanceId: 'public-mc-1',
  name: '原版生存',
  version: '1.21.4',
  status: 'RUNNING',
  onlinePlayers: 7,
  lastSyncedAt: '2026-12-13T06:00:00Z',
}

const getOpsNode = vi.fn(async () => node)
const getOpsNodeMetrics = vi.fn(async () => metric)
const getOpsNodeCapabilities = vi.fn(async () => ({
  nodeId: 'node-1',
  nodeCapabilities: ['CONTAINER_READ', 'MC_READ'],
  currentUserCapabilities: ['CONTAINER_READ'],
}))
const getOpsNodeContainers = vi.fn(async () => page([container]))
const getOpsNodeVms = vi.fn(async () => page([vm]))
const getOpsNodeMinecraft = vi.fn(async () => page([instance]))

vi.mock('../../api/modules/ops', () => ({
  getOpsNode: () => getOpsNode(),
  getOpsNodeMetrics: () => getOpsNodeMetrics(),
  getOpsNodeCapabilities: () => getOpsNodeCapabilities(),
  getOpsNodeContainers: () => getOpsNodeContainers(),
  getOpsNodeVms: () => getOpsNodeVms(),
  getOpsNodeMinecraft: () => getOpsNodeMinecraft(),
}))

import { OpsNodeDetailPage } from './OpsNodeDetailPage'

function renderPage() {
  return render(
    <MemoryRouter initialEntries={['/ops/nodes/node-1']}>
      <Routes>
        <Route path="/ops/nodes/:nodeId" element={<OpsNodeDetailPage />} />
      </Routes>
    </MemoryRouter>,
  )
}

describe('OpsNodeDetailPage 节点详情', () => {
  beforeEach(() => {
    cleanup()
    getOpsNode.mockClear()
    getOpsNodeMetrics.mockClear()
    getOpsNodeCapabilities.mockClear()
    getOpsNodeContainers.mockClear()
    getOpsNodeVms.mockClear()
    getOpsNodeMinecraft.mockClear()
    getOpsNodeContainers.mockImplementation(async () => page([container]))
    getOpsNodeVms.mockImplementation(async () => page([vm]))
    getOpsNodeMinecraft.mockImplementation(async () => page([instance]))
  })

  it('渲染节点概要、指标、能力点与容器快照', async () => {
    renderPage()

    await waitFor(() => expect(screen.getByText('成都主节点')).toBeInTheDocument())
    expect(screen.getByText(/10\.0\.0\.2:9443/)).toBeInTheDocument()
    expect(screen.getByText('12.5%')).toBeInTheDocument()
    expect(screen.getByText('61%')).toBeInTheDocument()

    await waitFor(() => expect(screen.getByText('beiming-backend')).toBeInTheDocument())
    expect(screen.getAllByText('CONTAINER_READ').length).toBeGreaterThan(0)
  })

  it('切到虚拟机与 MC 实例 tab 会各自请求', async () => {
    renderPage()

    await waitFor(() => expect(screen.getByText('beiming-backend')).toBeInTheDocument())

    fireEvent.click(screen.getByRole('button', { name: '虚拟机' }))
    await waitFor(() => expect(screen.getByText('win-ops')).toBeInTheDocument())
    expect(getOpsNodeVms).toHaveBeenCalledTimes(1)

    fireEvent.click(screen.getByRole('button', { name: 'MC 实例' }))
    await waitFor(() => expect(screen.getByText('原版生存')).toBeInTheDocument())
    expect(getOpsNodeMinecraft).toHaveBeenCalledTimes(1)
  })

  it('节点没有容器快照时显示空态', async () => {
    getOpsNodeContainers.mockImplementation(async () => page([]))

    renderPage()

    await waitFor(() => expect(screen.getByText('暂无容器')).toBeInTheDocument())
  })
})
