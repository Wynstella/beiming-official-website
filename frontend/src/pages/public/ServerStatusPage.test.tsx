/**
 * 服务器状态 — UNKNOWN 不能当离线、降级原因要说人话、实例/线路/故障/历史快照。
 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, fireEvent, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import type { ServerStatusOverview } from '../../types/domain'

const emptyOverview = {
  overallStatus: 'UNKNOWN',
  online: false,
  playerCount: 0,
  maxPlayers: 0,
  peakOnlinePlayers: 0,
  degraded: true,
  degradeReasons: ['NO_RECENT_SNAPSHOT'],
  instances: [],
  lines: [],
  openOutages: [],
}

const liveOverview = {
  overallStatus: 'ONLINE',
  online: true,
  playerCount: 12,
  maxPlayers: 60,
  version: '1.20.1',
  motd: '北冥生存',
  latencyMs: 38,
  uptimeSeconds: 93784,
  peakOnlinePlayers: 41,
  lastCheckedAt: '2026-12-04T03:00:00Z',
  degraded: false,
  degradeReasons: [],
  instances: [
    {
      instanceId: 'ins-1',
      name: '主世界',
      kind: 'SURVIVAL',
      status: 'ONLINE',
      version: '1.20.1',
      motd: '北冥生存',
      onlinePlayers: 12,
      maxPlayers: 60,
      latencyMs: 38,
    },
  ],
  lines: [
    {
      lineId: 'line-1',
      name: '电信',
      entryAddress: 'mc.example.com:25565',
      status: 'AVAILABLE',
      latencyMs: 38,
      packetLossPercent: 0,
    },
    {
      lineId: 'line-2',
      name: '联通',
      entryAddress: 'cu.example.com:25565',
      status: 'UNAVAILABLE',
      latencyMs: 210,
    },
  ],
  openOutages: [
    {
      outageId: 'out-1',
      title: '联通入口延迟升高',
      publicMessage: '正在与机房沟通，可先走电信入口。',
      status: 'OPEN',
      severity: 'MEDIUM',
      startedAt: '2026-12-04T01:00:00Z',
    },
  ],
}

const getServerStatusOverview = vi.fn(async (): Promise<ServerStatusOverview> => emptyOverview)
const getServerSnapshots = vi.fn(async (_params?: Record<string, unknown>) => ({
  items: [] as Record<string, unknown>[],
  page: 1,
  pageSize: 10,
  total: 0,
}))
const getServerOutages = vi.fn(async (_params?: Record<string, unknown>) => ({
  items: [] as Record<string, unknown>[],
  page: 1,
  pageSize: 10,
  total: 0,
}))

vi.mock('../../api/modules/public', () => ({
  getServerStatusOverview: () => getServerStatusOverview(),
  getServerSnapshots: (params?: Record<string, unknown>) => getServerSnapshots(params),
  getServerOutages: (params?: Record<string, unknown>) => getServerOutages(params),
}))

import { ServerStatusPage } from './ServerStatusPage'

function renderPage() {
  return render(
    <MemoryRouter>
      <ServerStatusPage />
    </MemoryRouter>,
  )
}

describe('服务器状态', () => {
  beforeEach(() => {
    getServerStatusOverview.mockClear()
    getServerSnapshots.mockClear()
    getServerOutages.mockClear()
    getServerStatusOverview.mockResolvedValue(emptyOverview)
  })

  it('状态未知时说明没有采集到数据，并把降级原因翻成中文', async () => {
    renderPage()
    expect(await screen.findByText('状态未知')).toBeTruthy()
    expect(screen.getByText(/还没有采集到有效状态快照/)).toBeTruthy()
    expect(screen.getByText(/不是实时在线情况/)).toBeTruthy()
    expect(screen.queryByText('离线')).toBeNull()
  })

  it('没有实例和线路时分别给出可执行的说明', async () => {
    renderPage()
    expect(await screen.findByText('还没有配置服务器实例')).toBeTruthy()
    expect(screen.getByText('还没有可用的线路')).toBeTruthy()
  })

  it('运行正常时渲染实例卡、线路表与进行中故障', async () => {
    getServerStatusOverview.mockResolvedValue(liveOverview)
    renderPage()
    expect(await screen.findByText('运行正常')).toBeTruthy()
    expect(screen.getByText('主世界')).toBeTruthy()
    expect(screen.getAllByText('12/60').length).toBeGreaterThan(0)
    expect(screen.getByText('mc.example.com:25565')).toBeTruthy()
    expect(screen.getByText('联通入口延迟升高')).toBeTruthy()
    expect(screen.getByText('1 天 2 小时')).toBeTruthy()
  })

  it('接口失败时显示网络错误并可重试', async () => {
    getServerStatusOverview.mockRejectedValueOnce(new Error('boom'))
    renderPage()
    expect(await screen.findByText('网络异常，请检查连接后重试')).toBeTruthy()
    getServerStatusOverview.mockResolvedValueOnce(liveOverview)
    fireEvent.click(screen.getByRole('button', { name: '重试' }))
    expect(await screen.findByText('运行正常')).toBeTruthy()
  })

  it('展开历史快照才请求，且没有快照时如实说明', async () => {
    renderPage()
    await screen.findByText('状态未知')
    expect(getServerSnapshots).not.toHaveBeenCalled()
    fireEvent.click(screen.getByRole('button', { name: '查看历史快照' }))
    await waitFor(() => expect(getServerSnapshots).toHaveBeenCalledWith({ page: 1, pageSize: 10 }))
    expect(await screen.findByText('还没有留下历史快照。')).toBeTruthy()
  })

  it('在线名单：采集端未接入时如实说明，有名单时最多显示 12 个', async () => {
    getServerStatusOverview.mockResolvedValueOnce(liveOverview)
    const { unmount } = renderPage()
    expect(await screen.findByText('采集端未接入，暂时拿不到名单')).toBeTruthy()
    unmount()

    const withPlayers = {
      ...liveOverview,
      instances: [
        {
          ...liveOverview.instances[0],
          playersSupported: true,
          players: Array.from({ length: 15 }, (_, index) => ({ name: `玩家${index + 1}` })),
        },
      ],
    }
    getServerStatusOverview.mockResolvedValueOnce(withPlayers)
    renderPage()
    expect(await screen.findByText('仅显示部分（共 15 人）')).toBeTruthy()
    expect(screen.queryByText('玩家13')).toBeNull()
    expect(screen.getByText(/玩家1、/)).toBeTruthy()
  })

  it('历史快照按真实字段渲染：时间、实例名、状态、人数', async () => {
    getServerSnapshots.mockImplementation(async () => ({
      items: [
        {
          snapshotId: 'snap-1', instanceId: 'inst-1', status: 'ONLINE',
          onlinePlayers: 3, maxPlayers: 20, latencyMs: 12,
          checkedAt: '2026-12-13T16:53:45.627Z', degraded: false,
        },
      ],
      page: 1, pageSize: 10, total: 1,
    }) as never)

    renderPage()
    await screen.findByText('状态未知')
    fireEvent.click(screen.getByRole('button', { name: '查看历史快照' }))

    // 字段名读错时会显示成「— · UNKNOWN · 在线 0」，这三条断言就是抓这个的
    expect(await screen.findByText('ONLINE')).toBeTruthy()
    expect(screen.getByText('3/20')).toBeTruthy()
    expect(screen.getByText('12ms')).toBeTruthy()
    expect(screen.queryByText(/— · UNKNOWN/)).toBeNull()
  })

  it('过往事故要单独展开才请求，空列表时说明「不是一切正常」', async () => {
    renderPage()
    await screen.findByText('状态未知')
    expect(getServerOutages).not.toHaveBeenCalled()

    fireEvent.click(screen.getByRole('button', { name: '查看过往事故' }))
    await waitFor(() => expect(getServerOutages).toHaveBeenCalledWith({ page: 1, pageSize: 10 }))
    expect(await screen.findByText(/还没有记录过事故/)).toBeTruthy()
  })

  it('有事故时列出标题、严重度、状态与恢复时间', async () => {
    getServerOutages.mockImplementation(async () => ({
      items: [
        {
          outageId: 'outage-1', title: '主世界掉线', publicMessage: '正在排查',
          status: 'RESOLVED', severity: 'HIGH',
          startedAt: '2026-12-10T10:00:00Z', resolvedAt: '2026-12-10T11:30:00Z',
        },
      ],
      page: 1, pageSize: 10, total: 1,
    }) as never)

    renderPage()
    await screen.findByText('状态未知')
    fireEvent.click(screen.getByRole('button', { name: '查看过往事故' }))

    expect(await screen.findByText('主世界掉线')).toBeTruthy()
    expect(screen.getByText('高')).toBeTruthy()
    expect(screen.getByText('已恢复')).toBeTruthy()
    expect(screen.getByText('正在排查')).toBeTruthy()
    expect(screen.getByText(/恢复于/)).toBeTruthy()
  })
})
