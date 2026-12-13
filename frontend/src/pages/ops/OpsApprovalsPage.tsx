/**
 * 运维审批 — 只读列表。通过 / 驳回在审批动线落地后单独做。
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
import { approveOpsApproval, getOpsApprovals, rejectOpsApproval } from '../../api/modules/ops'
import type { OpsApproval, PageResult } from '../../api/modules/ops'

export function OpsApprovalsPage() {
  const { page, pageSize, goTo } = usePagination()
  const { data, loading, error, run } = useRequest<PageResult<OpsApproval>>()
  const [actionId, setActionId] = useState<string | null>(null)
  const [actionReason, setActionReason] = useState('')
  const [actionHint, setActionHint] = useState('')

  const load = useCallback(() => {
    run(() => getOpsApprovals({ page, pageSize, sort: 'createdAt_desc' }))
  }, [run, page, pageSize])

  useEffect(() => {
    load()
  }, [load])

  const review = async (approvalId: string, approved: boolean) => {
    setActionHint('')
    if (actionReason.trim().length < 2) { setActionHint('审批意见至少 2 个字。'); return }
    try {
      if (approved) await approveOpsApproval(approvalId, { reason: actionReason.trim() })
      else await rejectOpsApproval(approvalId, { reason: actionReason.trim() })
      setActionId(null)
      setActionReason('')
      load()
    } catch (error) {
      setActionHint(error instanceof Error ? error.message : '提交失败。')
    }
  }

  return (
    <PageLayout variant="ops">
      <div className="mb-6">
        <div className="flex items-center gap-3 mb-2">
          <Seal text="批" />
          <h1 className="font-display text-2xl text-indigo">运维审批</h1>
        </div>
        <InkStroke />
        <p className="text-xs text-text-muted mt-2">
          审批通过后任务会交给节点执行器；执行器未接入时任务以 EXTERNAL_EXECUTOR_NOT_CONNECTED 结束。
        </p>
      </div>

      {actionHint && <p className="text-xs text-cinnabar mb-3">{actionHint}</p>}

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
              {
                key: 'ops',
                header: '操作',
                render: (row) => {
                  if (row.status !== 'PENDING') return <span className="text-xs text-text-muted">—</span>
                  if (actionId === row.approvalId) {
                    return (
                      <div className="flex items-center gap-1">
                        <input value={actionReason} onChange={(e) => setActionReason(e.target.value)} placeholder="审批意见" className="w-28 px-2 py-0.5 text-xs bg-surface border border-ink-600/40 rounded-sm" />
                        <button onClick={() => review(row.approvalId, true)} className="btn-ink text-xs px-2 py-0.5">通过</button>
                        <button onClick={() => review(row.approvalId, false)} className="btn-ink-ghost text-xs px-2 py-0.5">驳回</button>
                        <button onClick={() => { setActionId(null); setActionReason('') }} className="text-xs text-text-muted">算了</button>
                      </div>
                    )
                  }
                  return <button onClick={() => { setActionId(row.approvalId); setActionReason(''); setActionHint('') }} className="btn-ink text-xs px-2 py-0.5">审批</button>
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
