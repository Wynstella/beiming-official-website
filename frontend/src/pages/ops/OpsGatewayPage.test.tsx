/** 网关页：路由表、切到上游健康会单独请求，只读。 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, cleanup, fireEvent, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'

import type { GatewayRouteView, GatewayUpstreamView, PageResult } from '../../api/modules/ops'

const route: GatewayRouteView = {
  routeId: 'route-portal',
  serviceKey: 'portal-core',
  serviceName: '门户核心',
  pathPrefix: '/api/v1/portal',
  upstreamBaseUrl: 'http://127.0.0.1',
  upstreamPort: 8134,
  healthCheckPath: '/health',
  timeoutMs: 3000,
  enabled: true,
  methods: ['GET'],
  authDelegated: true,
  createdAt: '2026-11-01T00:00:00Z',
  updatedAt: '2026-12-01T00:00:00Z',
}

const upstream: GatewayUpstreamView = {
  serviceKey: 'portal-core',
  routeId: 'route-portal',
  pathPrefix: '/api/v1/portal',
  status: 'UP',
  lastHttpStatus: 200,
  lastErrorCode: null,
  lastErrorMessage: null,
  lastCheckedAt: '2026-12-13T06:00:00Z',
  durationMs: 42,
}

function page<T>(items: T[]): PageResult<T> {
  return { items, page: 1, pageSize: 20, total: items.length }
}

const getGatewayRoutes = vi.fn(async () => page([route]))
const getGatewayUpstreams = vi.fn(async () => page([upstream]))

vi.mock('../../api/modules/ops', () => ({
  getGatewayRoutes: () => getGatewayRoutes(),
  getGatewayUpstreams: () => getGatewayUpstreams(),
}))

import { OpsGatewayPage } from './OpsGatewayPage'

describe('OpsGatewayPage 网关', () => {
  beforeEach(() => {
    cleanup()
    getGatewayRoutes.mockClear()
    getGatewayUpstreams.mockClear()
    getGatewayRoutes.mockImplementation(async () => page([route]))
    getGatewayUpstreams.mockImplementation(async () => page([upstream]))
  })

  it('默认渲染路由表，不出现健康刷新按钮', async () => {
    render(<MemoryRouter><OpsGatewayPage /></MemoryRouter>)

    await waitFor(() => expect(screen.getByText('route-portal')).toBeInTheDocument())
    expect(screen.getByText('门户核心（portal-core）')).toBeInTheDocument()
    expect(screen.getByText('启用')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /刷新健康|健康刷新/ })).toBeNull()
    expect(getGatewayUpstreams).not.toHaveBeenCalled()
  })

  it('切到上游健康后才请求并渲染健康行', async () => {
    render(<MemoryRouter><OpsGatewayPage /></MemoryRouter>)

    await waitFor(() => expect(screen.getByText('route-portal')).toBeInTheDocument())
    fireEvent.click(screen.getByRole('button', { name: '上游健康' }))

    await waitFor(() => expect(screen.getByText('UP')).toBeInTheDocument())
    expect(screen.getByText('42 ms')).toBeInTheDocument()
    expect(getGatewayUpstreams).toHaveBeenCalledTimes(1)
  })
})
