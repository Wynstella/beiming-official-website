/**
 * 运维审计 — 只读列表，按时间倒序。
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
import { getOpsAuditLogs } from '../../api/modules/ops'
import type { OpsAuditLog, PageResult } from '../../api/modules/ops'

export function OpsAuditLogsPage() {
  const { page, pageSize, goTo } = usePagination()
  const { data, loading, error, run } = useRequest<PageResult<OpsAuditLog>>()

  const load = useCallback(() => {
    run(() => getOpsAuditLogs({ page, pageSize, sort: 'createdAt_desc' }))
  }, [run, page, pageSize])

  useEffect(() => {
    load()
  }, [load])

  return (
    <PageLayout variant="ops">
      <div className="mb-6">
        <div className="flex items-center gap-3 mb-2">
          <Seal text="审" />
          <h1 className="font-display text-2xl text-indigo">运维审计</h1>
        </div>
        <InkStroke />
      </div>

      {loading && <LoadingState />}
      {error && <ErrorState message={error.message} onRetry={load} />}
      {data && data.items.length === 0 && <EmptyState title="暂无审计记录" text="还没有运维操作被记录。" />}

      {data && data.items.length > 0 && (
        <>
          <DataTable<OpsAuditLog>
            rowKey={(row) => row.id}
            data={data.items}
            columns={[
              { key: 'action', header: '动作', render: (row) => <div><p>{row.action}</p><p className="text-xs text-text-muted">{row.targetType} / {row.targetId}</p></div> },
              { key: 'actor', header: '操作人', render: (row) => <span className="text-xs text-text-muted">{row.actorUserId}（{row.actorRole}）</span> },
              { key: 'risk', header: '风险', render: (row) => <span className="text-xs">{row.riskLevel}</span> },
              { key: 'result', header: '结果', render: (row) => <span className="text-xs">{row.result}{row.failureReason ? `：${row.failureReason}` : ''}</span> },
              { key: 'time', header: '时间', render: (row) => <TimeDisplay iso={row.createdAt} /> },
            ]}
          />
          <Pagination page={data.page} pageSize={data.pageSize} total={data.total} onChange={goTo} />
        </>
      )}
    </PageLayout>
  )
}
