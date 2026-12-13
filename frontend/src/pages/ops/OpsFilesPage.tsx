/**
 * 节点文件浏览 — 只读列表。要求 FILE_MANAGE 能力，需要 rootAlias + path 两个输入。
 * 读取内容、写入、删除都不在这里（后者 D5 明确不做）。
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
import { getOpsNodeFiles, getOpsNodes } from '../../api/modules/ops'
import type { OpsFile, OpsNode, PageResult } from '../../api/modules/ops'

type FileListing = { items: OpsFile[]; rootAlias: string; path: string; stale: boolean }

export function OpsFilesPage() {
  const [nodeId, setNodeId] = useState('')
  const [rootAlias, setRootAlias] = useState('mc-config')
  const [path, setPath] = useState('/')
  const [submitted, setSubmitted] = useState(false)
  const [hint, setHint] = useState('')

  const { data: nodes, run: runNodes } = useRequest<PageResult<OpsNode>>()
  const { data, loading, error, run } = useRequest<FileListing>()

  const search = useCallback(() => {
    setHint('')
    if (!nodeId) {
      setHint('先选节点。')
      return
    }
    setSubmitted(true)
    run(() => getOpsNodeFiles(nodeId, { rootAlias, path }))
  }, [nodeId, rootAlias, path, run])

  useEffect(() => {
    runNodes(() => getOpsNodes({ page: 1, pageSize: 100 }))
  }, [runNodes])

  useEffect(() => {
    if (!nodeId && nodes && nodes.items.length > 0) setNodeId(nodes.items[0].nodeId)
  }, [nodes, nodeId])

  return (
    <PageLayout variant="ops">
      <div className="mb-6">
        <div className="flex items-center gap-3 mb-2">
          <Seal text="文" />
          <h1 className="font-display text-2xl text-indigo">节点文件</h1>
        </div>
        <InkStroke />
        <p className="text-xs text-text-muted mt-2">只读。需要 FILE_MANAGE 能力，内容读取与写入不在这一期。</p>
      </div>

      <div className="flex flex-wrap items-center gap-2 mb-4">
        <select value={nodeId} onChange={(e) => setNodeId(e.target.value)} className="px-3 py-1.5 text-sm bg-surface border border-ink-600/40 rounded-md">
          <option value="">选择节点</option>
          {(nodes?.items ?? []).map((node) => (
            <option key={node.nodeId} value={node.nodeId}>{node.displayName}</option>
          ))}
        </select>
        <input value={rootAlias} onChange={(e) => setRootAlias(e.target.value)} placeholder="根别名 rootAlias" className="px-3 py-1.5 text-sm bg-surface border border-ink-600/40 rounded-md" />
        <input value={path} onChange={(e) => setPath(e.target.value)} placeholder="路径 path，例如 /" className="px-3 py-1.5 text-sm bg-surface border border-ink-600/40 rounded-md" />
        <button onClick={search} className="btn-ink text-sm px-4 py-1.5">浏览</button>
      </div>

      {hint && <p className="text-xs text-cinnabar mb-3">{hint}</p>}

      {loading && <LoadingState />}
      {error && <ErrorState message={error.message} onRetry={search} />}
      {!submitted && !loading && !error && <EmptyState title="选择节点与根目录" text="填写 rootAlias 与 path 后点「浏览」。" />}
      {submitted && data && data.items.length === 0 && <EmptyState title="目录为空" text={`${data.rootAlias}:${data.path} 下没有文件。`} />}

      {submitted && data && data.items.length > 0 && (
        <DataTable<OpsFile>
          rowKey={(row) => `${row.rootAlias}:${row.path}`}
          data={data.items}
          columns={[
            { key: 'path', header: '路径', render: (row) => <div><p>{row.name}</p><p className="text-xs text-text-muted">{row.path}</p></div> },
            { key: 'type', header: '类型', render: (row) => <span className="text-xs text-text-muted">{row.type}</span> },
            { key: 'size', header: '大小', render: (row) => <span className="text-xs">{row.sizeBytes == null ? '—' : `${row.sizeBytes} B`}</span> },
            { key: 'editable', header: '可读文本', render: (row) => <span className="text-xs">{row.editableText ? '是' : '否'}</span> },
            { key: 'modified', header: '修改时间', render: (row) => <TimeDisplay iso={row.modifiedAt} /> },
          ]}
        />
      )}
    </PageLayout>
  )
}
