/**
 * 运维任务 — 只读列表。发起、取消、执行结果回填属于写入，等执行器接入后再开。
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
import { Pagination } from '../../components/data-display/Pagination'
import { useRequest } from '../../hooks/useRequest'
import { usePagination } from '../../hooks/usePagination'
import { cancelOpsTask, getOpsTasks } from '../../api/modules/ops'
import type { OpsTask, PageResult } from '../../api/modules/ops'

export function OpsTasksPage() {
  const { page, pageSize, goTo } = usePagination()
  const { data, loading, error, run } = useRequest<PageResult<OpsTask>>()
  const [actionId, setActionId] = useState<string | null>(null)
  const [actionReason, setActionReason] = useState('')
  const [actionHint, setActionHint] = useState('')

  const load = useCallback(() => {
    run(() => getOpsTasks({ page, pageSize, sort: 'createdAt_desc' }))
  }, [run, page, pageSize])

  useEffect(() => {
    load()
  }, [load])

  const submitCancel = async (taskId: string) => {
    setActionHint('')
    if (actionReason.trim().length < 2) { setActionHint('取消事由至少 2 个字。'); return }
    try {
      await cancelOpsTask(taskId, { reason: actionReason.trim() })
      setActionId(null)
      setActionReason('')
      load()
    } catch (error) {
      setActionHint(error instanceof Error ? error.message : '取消失败。')
    }
  }

  return (
    <PageLayout variant="ops">
      <div className="mb-6">
        <div className="flex items-center gap-3 mb-2">
          <Seal text="务" />
          <h1 className="font-display text-2xl text-indigo">运维任务</h1>
        </div>
        <InkStroke />
        <p className="text-xs text-text-muted mt-2">
          可以发起和取消任务，但节点执行器未接入：审批通过的任务会以 EXTERNAL_EXECUTOR_NOT_CONNECTED 结束，不会真的执行。
        </p>
        <div className="mt-2">
          <a href="/ops/tasks/new" className="btn-ink text-xs px-3 py-1">发起任务</a>
        </div>
      </div>

      {actionHint && <p className="text-xs text-cinnabar mb-3">{actionHint}</p>}

      {loading && <LoadingState />}
      {error && <ErrorState message={error.message} onRetry={load} />}
      {data && data.items.length === 0 && <EmptyState title="暂无任务" text="还没有任何运维任务记录。" />}

      {data && data.items.length > 0 && (
        <>
          <DataTable<OpsTask>
            rowKey={(row) => row.taskId}
            data={data.items}
            columns={[
              { key: 'task', header: '任务', render: (row) => <div><p>{row.taskType}</p><p className="text-xs text-text-muted">{row.taskId}</p></div> },
              { key: 'target', header: '目标', render: (row) => <span className="text-xs text-text-muted">{row.targetType} / {row.targetId}</span> },
              { key: 'status', header: '状态', render: (row) => <span className="text-xs">{row.status}</span> },
              { key: 'risk', header: '风险', render: (row) => <span className="text-xs">{row.riskLevel}</span> },
              { key: 'reason', header: '事由', render: (row) => <span className="text-xs text-text-muted">{row.reason || '—'}</span> },
              { key: 'created', header: '创建时间', render: (row) => <TimeDisplay iso={row.createdAt} /> },
              {
                key: 'ops',
                header: '操作',
                render: (row) => {
                  const cancelable = ['PENDING_APPROVAL', 'QUEUED', 'DISPATCHED'].includes(row.status)
                  if (!cancelable) return <span className="text-xs text-text-muted">—</span>
                  if (actionId === row.taskId) {
                    return (
                      <div className="flex items-center gap-1">
                        <input value={actionReason} onChange={(e) => setActionReason(e.target.value)} placeholder="取消事由" className="w-28 px-2 py-0.5 text-xs bg-surface border border-ink-600/40 rounded-sm" />
                        <button onClick={() => submitCancel(row.taskId)} className="btn-ink text-xs px-2 py-0.5">确认取消</button>
                        <button onClick={() => { setActionId(null); setActionReason('') }} className="text-xs text-text-muted">算了</button>
                      </div>
                    )
                  }
                  return <button onClick={() => { setActionId(row.taskId); setActionReason(''); setActionHint('') }} className="btn-ink-ghost text-xs px-2 py-0.5">取消</button>
                },
              },
            ]}
          />
          <Pagination page={data.page} pageSize={data.pageSize} total={data.total} onChange={goTo} />
        </>
      )}
    </PageLayout>
  )
}
