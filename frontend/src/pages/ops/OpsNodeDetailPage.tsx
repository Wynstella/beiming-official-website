/**
 * 节点详情 — 只读：概要、最新指标、能力点，以及容器 / 虚拟机 / MC 实例快照。
 * 启停、终端、文件读写都不在这里；执行器没接入之前只展示节点上报的现状。
 */

import { useCallback, useEffect, useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { PageLayout } from '../../components/layout/PageLayout'
import { LoadingState } from '../../components/feedback/LoadingState'
import { ErrorState } from '../../components/feedback/ErrorState'
import { EmptyState } from '../../components/feedback/EmptyState'
import { Seal } from '../../components/common/Seal'
import { InkStroke } from '../../components/common/InkStroke'
import { TimeDisplay } from '../../components/data-display/TimeDisplay'
import { DataTable } from '../../components/data-display/DataTable'
import { useRequest } from '../../hooks/useRequest'
import {
  getOpsNode,
  getOpsNodeCapabilities,
  getOpsNodeContainers,
  getOpsNodeMetrics,
  getOpsNodeMinecraft,
  getOpsNodeVms,
} from '../../api/modules/ops'
import type {
  OpsContainer,
  OpsMinecraftInstance,
  OpsNode,
  OpsNodeMetric,
  OpsVm,
  PageResult,
} from '../../api/modules/ops'

type Tab = 'containers' | 'vms' | 'minecraft'

const TABS: { key: Tab; label: string }[] = [
  { key: 'containers', label: '容器' },
  { key: 'vms', label: '虚拟机' },
  { key: 'minecraft', label: 'MC 实例' },
]

type Capabilities = { nodeId: string; nodeCapabilities: string[]; currentUserCapabilities: string[] }

function Row({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div className="flex items-baseline gap-3 text-sm">
      <span className="w-24 shrink-0 text-xs text-text-muted">{label}</span>
      <span className="text-text-secondary">{children}</span>
    </div>
  )
}

export function OpsNodeDetailPage() {
  const { nodeId = '' } = useParams()
  const [tab, setTab] = useState<Tab>('containers')

  const { data: node, loading, error, run } = useRequest<OpsNode>()
  const { data: metric, run: runMetric } = useRequest<OpsNodeMetric>()
  const { data: capabilities, run: runCapabilities } = useRequest<Capabilities>()
  const { data: containers, run: runContainers } = useRequest<PageResult<OpsContainer>>()
  const { data: vms, run: runVms } = useRequest<PageResult<OpsVm>>()
  const { data: instances, run: runInstances } = useRequest<PageResult<OpsMinecraftInstance>>()

  const load = useCallback(() => {
    if (!nodeId) return
    run(() => getOpsNode(nodeId))
    runMetric(() => getOpsNodeMetrics(nodeId))
    runCapabilities(() => getOpsNodeCapabilities(nodeId))
  }, [nodeId, run, runMetric, runCapabilities])

  useEffect(() => {
    load()
  }, [load])

  const loadTab = useCallback(() => {
    if (!nodeId) return
    if (tab === 'containers') runContainers(() => getOpsNodeContainers(nodeId))
    if (tab === 'vms') runVms(() => getOpsNodeVms(nodeId))
    if (tab === 'minecraft') runInstances(() => getOpsNodeMinecraft(nodeId))
  }, [nodeId, tab, runContainers, runVms, runInstances])

  useEffect(() => {
    loadTab()
  }, [loadTab])

  const tabLoading = tab === 'containers' ? containers === null : tab === 'vms' ? vms === null : instances === null

  return (
    <PageLayout variant="ops">
      <div className="mb-6">
        <div className="flex items-center gap-3 mb-2">
          <Seal text="节" />
          <h1 className="font-display text-2xl text-indigo">节点详情</h1>
        </div>
        <InkStroke />
        <p className="text-xs text-text-muted mt-2">
          <Link to="/ops/nodes" className="underline hover:text-indigo">← 返回节点列表</Link>
        </p>
      </div>

      {loading && !node && <LoadingState />}
      {error && <ErrorState message={error.message} onRetry={load} />}

      {node && (
        <section className="panel-ink p-4 mb-6 space-y-2">
          <Row label="节点">{node.displayName} <span className="text-xs text-text-muted">({node.nodeId})</span></Row>
          <Row label="状态">{node.status}</Row>
          <Row label="接入地址">{node.endpointSummary || '—'}</Row>
          <Row label="版本">{node.version ?? '—'}</Row>
          <Row label="最后心跳">{node.lastHeartbeatAt ? <TimeDisplay iso={node.lastHeartbeatAt} /> : '—'}</Row>
          <Row label="更新时间"><TimeDisplay iso={node.updatedAt} /></Row>
        </section>
      )}

      <section className="grid gap-4 md:grid-cols-2 mb-6">
        <div className="panel-ink p-4">
          <h2 className="font-display text-sm text-ochre mb-2">最新指标</h2>
          {metric ? (
            <div className="space-y-1">
              <Row label="CPU">{metric.cpuUsagePercent == null ? '—' : `${metric.cpuUsagePercent}%`}</Row>
              <Row label="内存">{metric.memoryUsagePercent == null ? '—' : `${metric.memoryUsagePercent}%`}</Row>
              <Row label="磁盘">{metric.diskUsagePercent == null ? '—' : `${metric.diskUsagePercent}%`}</Row>
              <Row label="采集时间">{metric.collectedAt ? <TimeDisplay iso={metric.collectedAt} /> : '—'}</Row>
            </div>
          ) : (
            <p className="text-xs text-text-muted">节点还没上报指标。</p>
          )}
        </div>
        <div className="panel-ink p-4">
          <h2 className="font-display text-sm text-ochre mb-2">能力点</h2>
          {capabilities ? (
            <div className="space-y-2">
              <div className="flex flex-wrap gap-1">
                {capabilities.nodeCapabilities.length === 0 && <span className="text-xs text-text-muted">节点未声明能力</span>}
                {capabilities.nodeCapabilities.map((cap) => (
                  <span key={cap} className="px-2 py-0.5 text-xs border border-ink-600/40 rounded-sm text-text-secondary">{cap}</span>
                ))}
              </div>
              <p className="text-xs text-text-muted">
                你在该节点可用：{capabilities.currentUserCapabilities.length === 0 ? '无' : capabilities.currentUserCapabilities.join('、')}
              </p>
            </div>
          ) : (
            <p className="text-xs text-text-muted">读取中…</p>
          )}
        </div>
      </section>

      <div className="flex gap-2 mb-3">
        {TABS.map((item) => (
          <button
            key={item.key}
            onClick={() => setTab(item.key)}
            className={`px-3 py-1 text-sm rounded-sm border ${tab === item.key ? 'border-indigo text-indigo' : 'border-ink-600/40 text-text-muted hover:text-text-primary'}`}
          >
            {item.label}
          </button>
        ))}
        <button onClick={loadTab} className="ml-auto btn-ink-ghost text-xs">刷新</button>
      </div>

      {tabLoading && <LoadingState />}

      {tab === 'containers' && containers && (
        containers.items.length === 0
          ? <EmptyState title="暂无容器" text="节点还没上报容器快照。" />
          : <DataTable<OpsContainer>
              rowKey={(row) => row.containerId}
              data={containers.items}
              columns={[
                { key: 'name', header: '容器', render: (row) => <div><p>{row.name}</p><p className="text-xs text-text-muted">{row.containerId}</p></div> },
                { key: 'image', header: '镜像', render: (row) => <span className="text-xs text-text-muted">{row.image}</span> },
                { key: 'status', header: '状态', render: (row) => <span className="text-xs">{row.status}{row.stale ? '（快照过期）' : ''}</span> },
                { key: 'synced', header: '同步于', render: (row) => <TimeDisplay iso={row.lastSyncedAt} /> },
              ]}
            />
      )}

      {tab === 'vms' && vms && (
        vms.items.length === 0
          ? <EmptyState title="暂无虚拟机" text="节点还没上报虚拟机快照。" />
          : <DataTable<OpsVm>
              rowKey={(row) => row.vmId}
              data={vms.items}
              columns={[
                { key: 'name', header: '虚拟机', render: (row) => <div><p>{row.name}</p><p className="text-xs text-text-muted">{row.vmId}</p></div> },
                { key: 'platform', header: '平台', render: (row) => <span className="text-xs text-text-muted">{row.platform}</span> },
                { key: 'status', header: '状态', render: (row) => <span className="text-xs">{row.status}</span> },
                { key: 'synced', header: '同步于', render: (row) => <TimeDisplay iso={row.lastSyncedAt} /> },
              ]}
            />
      )}

      {tab === 'minecraft' && instances && (
        instances.items.length === 0
          ? <EmptyState title="暂无实例" text="节点还没上报 MC 实例快照。" />
          : <DataTable<OpsMinecraftInstance>
              rowKey={(row) => row.instanceId}
              data={instances.items}
              columns={[
                { key: 'name', header: '实例', render: (row) => <div><p>{row.name}</p><p className="text-xs text-text-muted">{row.publicInstanceId}</p></div> },
                { key: 'version', header: '版本', render: (row) => <span className="text-xs text-text-muted">{row.version}</span> },
                { key: 'status', header: '状态', render: (row) => <span className="text-xs">{row.status}</span> },
                { key: 'players', header: '在线', render: (row) => <span className="text-xs">{row.onlinePlayers}</span> },
                { key: 'synced', header: '同步于', render: (row) => <TimeDisplay iso={row.lastSyncedAt} /> },
              ]}
            />
      )}
    </PageLayout>
  )
}
