/**
 * 运维任务 — 只读列表。发起、取消、执行结果回填属于写入，等执行器接入后再开。
 */

import { useCallback, useEffect } from 'react'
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
import { getOpsTasks } from '../../api/modules/ops'
import type { OpsTask, PageResult } from '../../api/modules/ops'

export function OpsTasksPage() {
  const { page, pageSize, goTo } = usePagination()
  const { data, loading, error, run } = useRequest<PageResult<OpsTask>>()

  const load = useCallback(() => {
    run(() => getOpsTasks({ page, pageSize, sort: 'createdAt_desc' }))
  }, [run, page, pageSize])

  useEffect(() => {
    load()
  }, [load])

  return (
    <PageLayout variant="ops">
      <div className="mb-6">
        <div className="flex items-center gap-3 mb-2">
          <Seal text="务" />
          <h1 className="font-display text-2xl text-indigo">运维任务</h1>
        </div>
        <InkStroke />
        <p className="text-xs text-text-muted mt-2">只读视图。任务的发起、取消与节点回执要等执行器接入后才开放。</p>
      </div>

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
            ]}
          />
          <Pagination page={data.page} pageSize={data.pageSize} total={data.total} onChange={goTo} />
        </>
      )}
    </PageLayout>
  )
}
