/**
 * 运维汇总 — 一个页面看清当前部署的存储/认证/适配器模式、各模块计数和已知缺口。
 * 只读。
 */

import { useCallback, useEffect } from 'react'
import { PageLayout } from '../../components/layout/PageLayout'
import { LoadingState } from '../../components/feedback/LoadingState'
import { ErrorState } from '../../components/feedback/ErrorState'
import { Seal } from '../../components/common/Seal'
import { InkStroke } from '../../components/common/InkStroke'
import { TimeDisplay } from '../../components/data-display/TimeDisplay'
import { useRequest } from '../../hooks/useRequest'
import { getOpsSummary } from '../../api/modules/ops'
import type { OpsSummary } from '../../api/modules/ops'

function Stat({ label, value }: { label: string; value: React.ReactNode }) {
  return (
    <div className="panel-ink p-4">
      <p className="text-xs text-text-muted mb-1">{label}</p>
      <p className="font-display text-xl text-ochre">{value}</p>
    </div>
  )
}

export function OpsSummaryPage() {
  const { data, loading, error, run } = useRequest<OpsSummary>()

  const load = useCallback(() => {
    run(() => getOpsSummary())
  }, [run])

  useEffect(() => {
    load()
  }, [load])

  return (
    <PageLayout variant="ops">
      <div className="mb-6">
        <div className="flex items-center gap-3 mb-2">
          <Seal text="汇" />
          <h1 className="font-display text-2xl text-indigo">运维汇总</h1>
        </div>
        <InkStroke />
      </div>

      {loading && <LoadingState />}
      {error && <ErrorState message={error.message} onRetry={load} />}

      {data && (
        <>
          <section className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4 mb-6">
            <Stat label="节点" value={data.nodesTotal} />
            <Stat label="资产" value={data.assetsTotal} />
            <Stat label="任务" value={data.tasksTotal} />
            <Stat label="待审批" value={data.pendingApprovalsTotal} />
          </section>

          <section className="panel-ink p-4 mb-4 space-y-2 text-sm">
            <p><span className="text-xs text-text-muted w-24 inline-block">服务</span>{data.service} · 端口 {data.port}</p>
            <p><span className="text-xs text-text-muted w-24 inline-block">存储</span>{data.storageMode}</p>
            <p><span className="text-xs text-text-muted w-24 inline-block">认证</span>{data.authMode}</p>
            <p><span className="text-xs text-text-muted w-24 inline-block">管理适配</span>{data.adminAdapterMode}</p>
            <p><span className="text-xs text-text-muted w-24 inline-block">节点适配</span>{data.nodeAdapterMode}</p>
            <p>
              <span className="text-xs text-text-muted w-24 inline-block">执行器</span>
              {data.externalExecutorConnected
                ? <span className="text-jade">已接入</span>
                : <span className="text-cinnabar">未接入（启停类操作只登记，不会真执行）</span>}
            </p>
            <p><span className="text-xs text-text-muted w-24 inline-block">最近心跳</span>{data.lastHeartbeatAt ? <TimeDisplay iso={data.lastHeartbeatAt} /> : '—'}</p>
            <p><span className="text-xs text-text-muted w-24 inline-block">最近审计</span>{data.lastAuditAt ? <TimeDisplay iso={data.lastAuditAt} /> : '—'}</p>
          </section>

          <section className="panel-ink p-4">
            <h2 className="font-display text-sm text-ochre mb-2">已知缺口</h2>
            {data.productionGaps.length === 0 ? (
              <p className="text-xs text-text-muted">后端没有上报缺口。</p>
            ) : (
              <ul className="space-y-1">
                {data.productionGaps.map((gap) => (
                  <li key={gap} className="text-xs text-text-secondary">· {gap}</li>
                ))}
              </ul>
            )}
          </section>
        </>
      )}
    </PageLayout>
  )
}
