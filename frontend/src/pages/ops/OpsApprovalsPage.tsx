/**
 * 运维审批 — 只读列表。通过 / 驳回在审批动线落地后单独做。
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
import { getOpsApprovals } from '../../api/modules/ops'
import type { OpsApproval, PageResult } from '../../api/modules/ops'

export function OpsApprovalsPage() {
  const { page, pageSize, goTo } = usePagination()
  const { data, loading, error, run } = useRequest<PageResult<OpsApproval>>()

  const load = useCallback(() => {
    run(() => getOpsApprovals({ page, pageSize, sort: 'createdAt_desc' }))
  }, [run, page, pageSize])

  useEffect(() => {
    load()
  }, [load])

  return (
    <PageLayout variant="ops">
      <div className="mb-6">
        <div className="flex items-center gap-3 mb-2">
          <Seal text="批" />
          <h1 className="font-display text-2xl text-indigo">运维审批</h1>
        </div>
        <InkStroke />
        <p className="text-xs text-text-muted mt-2">只读视图。通过和驳回要等审批动线正式接入。</p>
      </div>

      {loading && <LoadingState />}
      {error && <ErrorState message={error.message} onRetry={load} />}
      {data && data.items.length === 0 && <EmptyState title="暂无审批" text="没有待审或已审的运维申请。" />}

      {data && data.items.length > 0 && (
        <>
          <DataTable<OpsApproval>
            rowKey={(row) => row.approvalId}
            data={data.items}
            columns={[
              { key: 'id', header: '审批', render: (row) => <div><p>{row.approvalId}</p><p className="text-xs text-text-muted">任务 {row.taskId}</p></div> },
              { key: 'status', header: '状态', render: (row) => <span className="text-xs">{row.status}</span> },
              { key: 'risk', header: '风险', render: (row) => <span className="text-xs">{row.riskLevel}</span> },
              { key: 'requester', header: '申请人', render: (row) => <span className="text-xs text-text-muted">{row.requestedBy}</span> },
              { key: 'reviewer', header: '审批人', render: (row) => <span className="text-xs text-text-muted">{row.approvedBy ?? '—'}</span> },
              { key: 'created', header: '提交时间', render: (row) => <TimeDisplay iso={row.createdAt} /> },
            ]}
          />
          <Pagination page={data.page} pageSize={data.pageSize} total={data.total} onChange={goTo} />
        </>
      )}
    </PageLayout>
  )
}
