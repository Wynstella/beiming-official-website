/**
 * 我的邀请码 — 用户侧只读视图（2026-12-03）。
 *
 * 数据来自 `GET /auth/me/invitations`，只返回当前账号**自己发出**的码，
 * 不是注册时要填的那张码。发码权限仍在 ADMIN / OWNER 手里：普通 USER 的
 * 列表恒为空，所以页面必须把「谁能发码」写清楚，不能让玩家以为这里能发码。
 *
 * 早期发放的码可能没有明文（code = null），此时只展示 codePrefix，并明确
 * 标出「完整码不可见」，不把前缀拼成可复制的完整码。
 */

import { useEffect, useMemo, useState } from 'react'
import { Link } from 'react-router-dom'
import { Check, ChevronDown, Copy } from 'lucide-react'
import { PageLayout } from '../../components/layout/PageLayout'
import { LoadingState } from '../../components/feedback/LoadingState'
import { EmptyState } from '../../components/feedback/EmptyState'
import { ErrorState } from '../../components/feedback/ErrorState'
import { TimeDisplay } from '../../components/data-display/TimeDisplay'
import { Pagination } from '../../components/data-display/Pagination'
import { Seal } from '../../components/common/Seal'
import { InkStroke } from '../../components/common/InkStroke'
import { useRequest } from '../../hooks/useRequest'
import { usePagination } from '../../hooks/usePagination'
import { getMyInvitationUsageRecords, getMyInvitations } from '../../api/modules/account'
import { describeApiError } from '../../api/errorMessages'
import { ROUTES } from '../../constants/routes'
import type {
  InvitationPage,
  InvitationStatus,
  InvitationUsageRecordPage,
  InvitationView,
} from '../../types/view-models'

/** 使用记录每页条数。开得小一点，展开区不会把整页撑长。 */
const RECORDS_PAGE_SIZE = 10

const STATUS_LABEL: Record<InvitationStatus, string> = {
  ACTIVE: '可用',
  DISABLED: '已停用',
  EXPIRED: '已过期',
  EXHAUSTED: '已用尽',
}

/**
 * 状态徽标配色：可用=青玉、已过期=赭黄、已停用=朱砂、已用尽=中性灰。
 * 用尽不是错误也不是成功，只是额度归零，所以给中性色，不用强调色。
 */
const STATUS_TONE: Record<InvitationStatus, string> = {
  ACTIVE: 'border-rim bg-jade/15 text-jade',
  DISABLED: 'border-rim bg-cinnabar/15 text-cinnabar',
  EXPIRED: 'border-rim bg-ochre/15 text-ochre',
  EXHAUSTED: 'border-rim bg-ink-700 text-text-muted',
}

const TYPE_LABEL: Record<string, string> = {
  PLAYER: '玩家邀请码',
  ADMIN: '管理员邀请码',
}

function StatusBadge({ status }: { status: InvitationStatus }) {
  return (
    <span className={`inline-block shrink-0 rounded-sm border px-2 py-0.5 text-[11px] ${STATUS_TONE[status] ?? 'border-rim text-text-muted'}`}>
      {STATUS_LABEL[status] ?? status}
    </span>
  )
}

/** 额度：文本 + 进度条。maxUses 为 0 时后端数据异常，进度给 0 不除零。 */
function QuotaBar({ usedCount, maxUses }: { usedCount: number; maxUses: number }) {
  const percent = maxUses > 0 ? Math.min(100, Math.round((usedCount / maxUses) * 100)) : 0
  return (
    <div>
      <div className="flex items-center justify-between gap-3 text-xs">
        <span className="text-text-secondary">已用 {usedCount} / {maxUses}</span>
        <span className="text-text-muted">剩余 {Math.max(0, maxUses - usedCount)} 次</span>
      </div>
      <div
        role="progressbar"
        aria-label="使用额度"
        aria-valuemin={0}
        aria-valuemax={100}
        aria-valuenow={percent}
        className="mt-1.5 h-1.5 overflow-hidden rounded-full bg-ink/10"
      >
        <div
          className={`h-full rounded-full ${percent >= 100 ? 'bg-ink-600' : 'bg-jade'}`}
          style={{ width: `${percent}%` }}
        />
      </div>
    </div>
  )
}

function InvitationCard({ invitation, expanded, onToggle }: {
  invitation: InvitationView
  expanded: boolean
  onToggle: () => void
}) {
  const [copied, setCopied] = useState(false)

  const copyCode = async () => {
    if (!invitation.code) return
    try {
      await navigator.clipboard.writeText(invitation.code)
      setCopied(true)
      window.setTimeout(() => setCopied(false), 1500)
    } catch {
      // 剪贴板被浏览器拒绝时保持原样：码本身仍是可选中的文本，用户可手动复制。
    }
  }

  return (
    <article className="panel-ink mb-3 p-4">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="min-w-0">
          <div className="flex flex-wrap items-center gap-2">
            {invitation.code ? (
              <span className="break-all font-mono text-sm text-text-primary">{invitation.code}</span>
            ) : (
              <>
                <span className="break-all font-mono text-sm text-text-primary">{invitation.codePrefix}</span>
                <span className="text-xs text-text-muted">完整码不可见</span>
              </>
            )}
            {invitation.code && (
              <button
                type="button"
                onClick={() => void copyCode()}
                className="inline-flex items-center gap-1 rounded-sm border border-rim px-2 py-0.5 text-[11px] text-text-secondary transition-colors hover:text-ochre"
              >
                {copied ? <Check className="h-3 w-3" strokeWidth={1.8} /> : <Copy className="h-3 w-3" strokeWidth={1.8} />}
                {copied ? '已复制' : '复制'}
              </button>
            )}
          </div>
          <p className="mt-1 text-xs text-text-muted">
            {TYPE_LABEL[invitation.type] ?? invitation.type}
            {!invitation.code && ' · 早期发放的码只保留了前缀'}
          </p>
        </div>
        <StatusBadge status={invitation.status} />
      </div>

      <div className="mt-3 grid gap-3 border-t border-rim pt-3 sm:grid-cols-2">
        <div>
          <QuotaBar usedCount={invitation.usedCount} maxUses={invitation.maxUses} />
        </div>
        <dl className="grid gap-1 text-xs">
          <div className="flex items-baseline justify-between gap-3">
            <dt className="text-text-muted">创建时间</dt>
            <dd><TimeDisplay iso={invitation.createdAt} /></dd>
          </div>
          <div className="flex items-baseline justify-between gap-3">
            <dt className="text-text-muted">有效期</dt>
            <dd>
              {invitation.expiresAt
                ? <TimeDisplay iso={invitation.expiresAt} />
                : <span className="text-text-secondary">长期有效</span>}
            </dd>
          </div>
          {invitation.status === 'DISABLED' && invitation.disabledAt && (
            <div className="flex items-baseline justify-between gap-3">
              <dt className="text-text-muted">停用时间</dt>
              <dd><TimeDisplay iso={invitation.disabledAt} /></dd>
            </div>
          )}
        </dl>
      </div>

      <button
        type="button"
        onClick={onToggle}
        aria-expanded={expanded}
        className="mt-3 inline-flex items-center gap-1 text-xs text-ochre underline-offset-2 hover:underline"
      >
        使用记录
        <ChevronDown
          className={`h-3.5 w-3.5 transition-transform ${expanded ? 'rotate-180' : ''}`}
          strokeWidth={1.8}
        />
      </button>
    </article>
  )
}

function UsageRecords({ invitationId }: { invitationId: string }) {
  const { data, loading, error, run } = useRequest<InvitationUsageRecordPage>()
  const [page, setPage] = useState(1)

  useEffect(() => {
    run(() => getMyInvitationUsageRecords(invitationId, page, RECORDS_PAGE_SIZE))
  }, [invitationId, page, run])

  if (loading) return <LoadingState />
  if (error) {
    return <p className="text-xs text-cinnabar">使用记录加载失败，请稍后重试。</p>
  }

  const records = data?.items ?? []
  if (records.length === 0) {
    return <p className="text-xs text-text-muted">还没有人使用这个码</p>
  }

  return (
    <>
      <ul className="space-y-2">
        {records.map((record, index) => (
          <li
            key={`${record.publicId}-${record.registeredAt}-${index}`}
            className="flex flex-wrap items-baseline justify-between gap-x-3 gap-y-1 text-xs"
          >
            <span className="break-all font-mono text-text-secondary">{record.publicId}</span>
            <span className="flex items-baseline gap-2 text-text-muted">
              {record.status ? <span>{record.status}</span> : null}
              <TimeDisplay iso={record.registeredAt} />
            </span>
          </li>
        ))}
      </ul>
      {(data?.total ?? 0) > RECORDS_PAGE_SIZE && (
        <Pagination page={page} pageSize={RECORDS_PAGE_SIZE} total={data?.total ?? 0} onChange={setPage} />
      )}
    </>
  )
}

export function InvitationsPage() {
  const { page, pageSize, goTo } = usePagination()
  const { data, loading, error, run } = useRequest<InvitationPage>()
  const [expandedId, setExpandedId] = useState<string | null>(null)

  // 能到这里就一定有发码权：路由用 `ProtectedRoute requiredRole="ADMIN"`，
  // 侧栏也按同一条件过滤（2026-12-15 花蝉定「收掉」），玩家看不到这个入口。
  // 所以空态只有一种 —— 「你还没发过码」，不再有「你不会有码」那种分叉。

  useEffect(() => {
    run(() => getMyInvitations(page, pageSize))
  }, [page, pageSize, run])

  const items = useMemo(() => data?.items ?? [], [data])
  const total = data?.total ?? 0

  return (
    <PageLayout variant="account">
      <div className="mb-6">
        <div className="mb-2 flex items-center gap-3">
          <Seal text="邀" />
          <h1 className="font-display text-2xl text-indigo">我的邀请码</h1>
        </div>
        <InkStroke />
        <p className="mt-3 text-sm text-text-secondary">
          邀请码用于新成员注册，仅服主与管理员可以发放：管理员可发放玩家邀请码，管理员邀请码只有服主可以发放。
          本页只列出你本人发出的码，不是注册时填写的那张码。
        </p>
      </div>

      {loading && <LoadingState />}

      {!loading && error && (
        <ErrorState
          message={
            error.code === 41000 || error.code === 41001 || error.code === 41002
              ? '登录状态已失效，请重新登录后再看邀请码。'
              : error.code < 0
                ? '网络异常，请检查连接后重试'
                : describeApiError(error.code, error.message)
          }
          onRetry={
            error.code === 41000 || error.code === 41001 || error.code === 41002
              ? undefined
              : () => run(() => getMyInvitations(page, pageSize))
          }
        />
      )}

      {!loading && !error && items.length === 0 && (
        <EmptyState
          title="还没有发放过邀请码"
          text="你发出的邀请码会显示在这里，包括码本身、使用额度与有效期。发放新码请前往邀请码管理。"
          action={(
            <Link to={ROUTES.ADMIN_INVITATIONS} className="text-xs text-ochre underline-offset-2 hover:underline">
              前往邀请码管理
            </Link>
          )}
        />
      )}

      {!loading && !error && items.length > 0 && (
        <>
          <section aria-label="邀请码列表">
            {items.map((invitation) => (
              <div key={invitation.id}>
                <InvitationCard
                  invitation={invitation}
                  expanded={expandedId === invitation.id}
                  onToggle={() => setExpandedId((current) => (current === invitation.id ? null : invitation.id))}
                />
                {expandedId === invitation.id && (
                  <div className="-mt-1 mb-4 border-t border-rim px-4 pt-3">
                    <UsageRecords invitationId={invitation.id} />
                  </div>
                )}
              </div>
            ))}
          </section>
          {total > pageSize && (
            <Pagination page={page} pageSize={pageSize} total={total} onChange={goTo} />
          )}
        </>
      )}
    </PageLayout>
  )
}
