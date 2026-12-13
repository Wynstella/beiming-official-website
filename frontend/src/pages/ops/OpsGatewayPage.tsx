/**
 * 网关 — 路由表与上游健康，只读。健康刷新需要 POST，不在这里做。
 */

import { useCallback, useEffect, useState } from 'react'
import { PageLayout } from '../../components/layout/PageLayout'
import { LoadingState } from '../../components/feedback/LoadingState'
import { ErrorState } from '../../components/feedback/ErrorState'
import { EmptyState } from '../../components/feedback/EmptyState'
import { Seal } from '../../components/common/Seal'
import { InkStroke } from '../../components/common/InkStroke'
import { TimeDisplay } from '../../components/data-display/TimeDisplay'
import { DataTable } from '../../components/data-display/DataTable'
import { useRequest } from '../../hooks/useRequest'
import { getGatewayRoutes, getGatewayUpstreams } from '../../api/modules/ops'
import type { GatewayRouteView, GatewayUpstreamView, PageResult } from '../../api/modules/ops'

type Tab = 'routes' | 'upstreams'

export function OpsGatewayPage() {
  const [tab, setTab] = useState<Tab>('routes')
  const { data: routes, loading, error, run } = useRequest<PageResult<GatewayRouteView>>()
  const { data: upstreams, run: runUpstreams } = useRequest<PageResult<GatewayUpstreamView>>()

  const load = useCallback(() => {
    run(() => getGatewayRoutes())
  }, [run])

  useEffect(() => {
    load()
  }, [load])

  const showUpstreams = useCallback(() => {
    runUpstreams(() => getGatewayUpstreams())
  }, [runUpstreams])

  return (
    <PageLayout variant="ops">
      <div className="mb-6">
        <div className="flex items-center gap-3 mb-2">
          <Seal text="关" />
          <h1 className="font-display text-2xl text-indigo">网关</h1>
        </div>
        <InkStroke />
        <p className="text-xs text-text-muted mt-2">只读。上游健康刷新要 POST，不在这里做。</p>
      </div>

      <div className="flex gap-2 mb-3">
        <button
          onClick={() => setTab('routes')}
          className={`px-3 py-1 text-sm rounded-sm border ${tab === 'routes' ? 'border-indigo text-indigo' : 'border-ink-600/40 text-text-muted hover:text-text-primary'}`}
        >
          路由
        </button>
        <button
          onClick={() => {
            setTab('upstreams')
            showUpstreams()
          }}
          className={`px-3 py-1 text-sm rounded-sm border ${tab === 'upstreams' ? 'border-indigo text-indigo' : 'border-ink-600/40 text-text-muted hover:text-text-primary'}`}
        >
          上游健康
        </button>
      </div>

      {tab === 'routes' && (
        <>
          {loading && <LoadingState />}
          {error && <ErrorState message={error.message} onRetry={load} />}
          {routes && routes.items.length === 0 && <EmptyState title="暂无路由" text="网关没有注册任何路由。" />}
          {routes && routes.items.length > 0 && (
            <DataTable<GatewayRouteView>
              rowKey={(row) => row.routeId}
              data={routes.items}
              columns={[
                { key: 'route', header: '路由', render: (row) => <div><p>{row.routeId}</p><p className="text-xs text-text-muted">{row.serviceName}（{row.serviceKey}）</p></div> },
                { key: 'prefix', header: '路径前缀', render: (row) => <span className="text-xs text-text-muted">{row.pathPrefix}</span> },
                { key: 'upstream', header: '上游', render: (row) => <span className="text-xs text-text-muted">{row.upstreamBaseUrl}:{row.upstreamPort}</span> },
                { key: 'enabled', header: '状态', render: (row) => <span className="text-xs">{row.enabled ? '启用' : '停用'}</span> },
                { key: 'updated', header: '更新时间', render: (row) => <TimeDisplay iso={row.updatedAt} /> },
              ]}
            />
          )}
        </>
      )}

      {tab === 'upstreams' && (
        <>
          {!upstreams && <LoadingState />}
          {upstreams && upstreams.items.length === 0 && <EmptyState title="暂无上游" text="还没有上游健康快照。" />}
          {upstreams && upstreams.items.length > 0 && (
            <DataTable<GatewayUpstreamView>
              rowKey={(row) => row.serviceKey}
              data={upstreams.items}
              columns={[
                { key: 'service', header: '服务', render: (row) => <div><p>{row.serviceKey}</p><p className="text-xs text-text-muted">{row.routeId}</p></div> },
                { key: 'status', header: '健康', render: (row) => <span className="text-xs">{row.status}</span> },
                { key: 'http', header: 'HTTP', render: (row) => <span className="text-xs text-text-muted">{row.lastHttpStatus ?? '—'}{row.lastErrorCode ? `（${row.lastErrorCode}）` : ''}</span> },
                { key: 'duration', header: '耗时', render: (row) => <span className="text-xs text-text-muted">{row.durationMs == null ? '—' : `${row.durationMs} ms`}</span> },
                { key: 'checked', header: '最近检查', render: (row) => (row.lastCheckedAt ? <TimeDisplay iso={row.lastCheckedAt} /> : '—') },
              ]}
            />
          )}
        </>
      )}
    </PageLayout>
  )
}
