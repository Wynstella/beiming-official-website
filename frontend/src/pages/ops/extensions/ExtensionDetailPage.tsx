/**
 * 单个扩展模块的列表 + 详情抽屉。
 * 列由数据第一行的 key 派生，详情原样展示全部字段——各模块字段不同，不做强行归一。
 */

import { useCallback, useEffect, useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { PageLayout } from '../../../components/layout/PageLayout'
import { LoadingState } from '../../../components/feedback/LoadingState'
import { ErrorState } from '../../../components/feedback/ErrorState'
import { EmptyState } from '../../../components/feedback/EmptyState'
import { Seal } from '../../../components/common/Seal'
import { InkStroke } from '../../../components/common/InkStroke'
import { DataTable } from '../../../components/data-display/DataTable'
import { Pagination } from '../../../components/data-display/Pagination'
import { get } from '../../../api/client'
import { findModule, labelOf } from './registry'

type Row = Record<string, unknown>
type Page<T> = { items: T[]; page: number; pageSize: number; total: number }

function cellText(value: unknown): string {
  if (value == null) return '—'
  if (typeof value === 'object') return JSON.stringify(value).slice(0, 60)
  return String(value).slice(0, 80)
}

function columnsOf(items: Row[]): string[] {
  if (items.length === 0) return []
  const keys = Object.keys(items[0])
  const preferred = keys.filter((key) => ['status', 'enabled', 'name', 'displayName', 'createdAt', 'updatedAt'].includes(key))
  return [...new Set([...preferred, ...keys])].slice(0, 6)
}

export function ExtensionDetailPage() {
  const { module: moduleKey } = useParams()
  const module = findModule(moduleKey)
  const [page, setPage] = useState(1)
  const [data, setData] = useState<Page<Row> | null>(null)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<Error | null>(null)
  const [selected, setSelected] = useState<Row | null>(null)

  const load = useCallback(() => {
    if (!module) return
    setLoading(true)
    setError(null)
    get<Page<Row>>(`${module.base}${module.listPath}`, { params: { page, pageSize: 20 } })
      .then((result) => setData(result))
      .catch((cause: unknown) => setError(cause instanceof Error ? cause : new Error('读取失败')))
      .finally(() => setLoading(false))
  }, [module, page])

  useEffect(() => {
    load()
  }, [load])

  if (!module) {
    return (
      <PageLayout variant="ops">
        <EmptyState title="没有这个模块" text="地址里的模块名不认识，回上一页重选。" />
      </PageLayout>
    )
  }

  const columns = data ? columnsOf(data.items) : []

  return (
    <PageLayout variant="ops">
      <div className="mb-6">
        <div className="flex items-center gap-3 mb-2">
          <Seal text="扩" />
          <h1 className="font-display text-2xl text-indigo">{module.name}</h1>
        </div>
        <InkStroke />
        <p className="text-xs text-text-muted mt-2">
          <Link to="/ops/extensions" className="underline hover:text-indigo">← 返回扩展列表</Link>
          <span className="ml-3">只读：列表与字段详情，写操作未接。</span>
        </p>
        <p className="text-xs text-ochre mt-1">
          当前部署下这些模块的业务接口会返回 401 bad token：六个扩展各自带独立鉴权桩，主后端签发的会话不被接受。
          要打通得统一它们的鉴权委派，属独立一件事，未在页面里遮掩。
        </p>
      </div>

      {loading && <LoadingState />}
      {error && <ErrorState message={error.message} onRetry={load} />}
      {data && data.items.length === 0 && <EmptyState title="暂无数据" text="该模块还没有任何记录。" />}

      {data && data.items.length > 0 && (
        <>
          <DataTable<Row>
            rowKey={(row) => String(row.id ?? row.name ?? Math.random())}
            data={data.items}
            columns={columns.map((key) => ({
              key,
              header: labelOf(key),
              render: (row: Row) => <span className="text-xs text-text-secondary">{cellText(row[key])}</span>,
            }))}
          />
          <Pagination page={data.page} pageSize={data.pageSize} total={data.total} onChange={setPage} />
          <div className="mt-3">
            <button
              onClick={() => setSelected(data.items[0])}
              className="btn-ink-ghost text-xs px-3 py-1"
            >
              查看第一条的全部字段
            </button>
          </div>
        </>
      )}

      {selected && (
        <section className="panel-ink p-4 mt-4">
          <div className="flex items-center justify-between mb-2">
            <h2 className="font-display text-sm text-indigo">字段详情</h2>
            <button onClick={() => setSelected(null)} className="text-xs text-text-muted hover:text-ochre">关闭</button>
          </div>
          <dl className="grid gap-x-6 gap-y-1 md:grid-cols-2">
            {Object.entries(selected).map(([key, value]) => (
              <div key={key} className="flex gap-2 text-xs">
                <dt className="text-text-muted w-32 shrink-0">{labelOf(key)}</dt>
                <dd className="text-text-secondary break-all">{cellText(value)}</dd>
              </div>
            ))}
          </dl>
        </section>
      )}
    </PageLayout>
  )
}
