/**
 * 日志查询 — 只读，但要 FILE/NODE 的 NODE_READ 能力且必须填事由，查询会进审计。
 * 库里目前只有模拟日志行，页面如实标注。
 */

import { useCallback, useState } from 'react'
import { PageLayout } from '../../components/layout/PageLayout'
import { LoadingState } from '../../components/feedback/LoadingState'
import { ErrorState } from '../../components/feedback/ErrorState'
import { EmptyState } from '../../components/feedback/EmptyState'
import { Seal } from '../../components/common/Seal'
import { InkStroke } from '../../components/common/InkStroke'
import { useRequest } from '../../hooks/useRequest'
import { getOpsNodes, queryOpsNodeLogs } from '../../api/modules/ops'
import type { OpsNode, PageResult } from '../../api/modules/ops'
import { useEffect } from 'react'

type LogResult = { nodeId: string; targetType: string; targetId: string; logSummary: string[]; stale: boolean }

const TARGET_TYPES = ['CONTAINER', 'VM', 'MINECRAFT_INSTANCE', 'NODE']

export function OpsLogsPage() {
  const [nodeId, setNodeId] = useState('')
  const [targetType, setTargetType] = useState('CONTAINER')
  const [targetId, setTargetId] = useState('')
  const [tailLines, setTailLines] = useState(100)
  const [reason, setReason] = useState('')
  const [hint, setHint] = useState('')
  const { data: nodes } = useRequest<PageResult<OpsNode>>()
  const { data, loading, error, run } = useRequest<LogResult>()

  useEffect(() => {
    void getOpsNodes({ page: 1, pageSize: 100 }).then((page) => {
      if (page.items.length > 0) setNodeId((current) => current || page.items[0].nodeId)
      return page
    })
  }, [])

  const submit = useCallback(() => {
    setHint('')
    if (!nodeId) return setHint('先选节点。')
    if (!targetId.trim()) return setHint('目标 ID 必填。')
    if (reason.trim().length < 2) return setHint('事由至少 2 个字，查询会记审计。')
    run(() => queryOpsNodeLogs(nodeId, { targetType, targetId: targetId.trim(), tailLines, reason: reason.trim() }))
  }, [nodeId, targetType, targetId, tailLines, reason, run])

  return (
    <PageLayout variant="ops">
      <div className="mb-6">
        <div className="flex items-center gap-3 mb-2">
          <Seal text="志" />
          <h1 className="font-display text-2xl text-indigo">日志查询</h1>
        </div>
        <InkStroke />
        <p className="text-xs text-text-muted mt-2">每次查询都会写审计。当前后端返回的是模拟日志行，节点守护进程接入后才会是真日志。</p>
      </div>

      <div className="flex flex-wrap items-center gap-2 mb-4">
        <select value={nodeId} onChange={(e) => setNodeId(e.target.value)} className="px-3 py-1.5 text-sm bg-surface border border-ink-600/40 rounded-md">
          <option value="">选择节点</option>
          {(nodes?.items ?? []).map((node) => (
            <option key={node.nodeId} value={node.nodeId}>{node.displayName}</option>
          ))}
        </select>
        <select value={targetType} onChange={(e) => setTargetType(e.target.value)} className="px-3 py-1.5 text-sm bg-surface border border-ink-600/40 rounded-md">
          {TARGET_TYPES.map((value) => <option key={value} value={value}>{value}</option>)}
        </select>
        <input value={targetId} onChange={(e) => setTargetId(e.target.value)} placeholder="目标 ID" className="px-3 py-1.5 text-sm bg-surface border border-ink-600/40 rounded-md" />
        <input
          type="number"
          min={1}
          max={1000}
          value={tailLines}
          onChange={(e) => setTailLines(Number(e.target.value))}
          className="w-24 px-3 py-1.5 text-sm bg-surface border border-ink-600/40 rounded-md"
        />
        <input value={reason} onChange={(e) => setReason(e.target.value)} placeholder="事由（必填）" className="px-3 py-1.5 text-sm bg-surface border border-ink-600/40 rounded-md" />
        <button onClick={submit} className="btn-ink text-sm px-4 py-1.5">查询</button>
      </div>

      {hint && <p className="text-xs text-cinnabar mb-3">{hint}</p>}
      {loading && <LoadingState />}
      {error && <ErrorState message={error.message} onRetry={submit} />}
      {!data && !loading && !error && <EmptyState title="还没有查询" text="选节点、填目标与事由后点「查询」。" />}

      {data && (
        <section className="panel-ink p-4">
          <p className="text-xs text-text-muted mb-2">{data.nodeId} · {data.targetType} / {data.targetId}{data.stale ? '（快照过期）' : ''}</p>
          <pre className="text-xs text-text-secondary whitespace-pre-wrap leading-relaxed">{data.logSummary.join('\n')}</pre>
        </section>
      )}
    </PageLayout>
  )
}
