/**
 * 阅卷人申请卡片 —— 放在考核台里（花蝉 2026-12-14 定）。
 *
 * <p>规则原话：「考核通过且通过了 3 个周观察期转正的成员，可以在用户的考核台前台
 * 申请成为阅卷人帮助阅卷」。
 *
 * <p>三种状态各有一副面孔：
 * <ul>
 *   <li><b>不够格</b>：不装作可以点，直接把差在哪写出来（还没转正 / 已经是阅卷人）；</li>
 *   <li><b>没申请</b>：一个理由输入框 + 每周可投入小时数，提上去就进待审；</li>
 *   <li><b>已提交</b>：显示状态与时间线；「已通过、待服主授权」要单独说清楚，
 *       否则用户会以为批了就能用，实际还要服主给角色。</li>
 * </ul>
 *
 * <p>资格判定由后端 `/reviewers/me/eligibility` 算，前端不自己推 ——
 * 观察期是不是真的过完，只有后端知道。
 */
import { useCallback, useEffect, useState } from 'react'
import { BadgeCheck, Clock3, Send, ShieldCheck, X } from 'lucide-react'
import { InkStroke } from '../../components/common/InkStroke'
import {
  getMyReviewerApplication,
  submitReviewerApplication,
  withdrawReviewerApplication,
  type ReviewerApplication,
  type ReviewerEligibility,
} from '../../api/modules/account'
import { ApiError } from '../../types/api'
import { describeApiError } from '../../api/errorMessages'

interface Props {
  /** 已有申请时由父级控制是否展示（考核台自己判断不方便） */
  onStatusChange?: (application: ReviewerApplication | null) => void
}

const STATUS_TONE: Record<string, string> = {
  PENDING_REVIEW: 'text-ochre',
  UNDER_REVIEW: 'text-ochre',
  APPROVED_PENDING_GRANT: 'text-indigo',
  ACTIVE: 'text-indigo',
  REJECTED: 'text-cinnabar',
  WITHDRAWN: 'text-text-muted',
  REVOKED: 'text-cinnabar',
}

function fmtDate(value?: string | null): string {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return '—'
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(
    date.getDate(),
  ).padStart(2, '0')}`
}

export function ReviewerApplicationCard({ onStatusChange }: Props) {
  const [loading, setLoading] = useState(true)
  const [application, setApplication] = useState<ReviewerApplication | null>(null)
  const [eligibility, setEligibility] = useState<ReviewerEligibility | null>(null)
  const [motivation, setMotivation] = useState('')
  const [weeklyHours, setWeeklyHours] = useState('')
  const [formOpen, setFormOpen] = useState(false)
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')

  const load = useCallback(async () => {
    setLoading(true)
    setError('')
    try {
      const result = await getMyReviewerApplication()
      setApplication(result.application)
      setEligibility(result.eligibility)
      onStatusChange?.(result.application)
    } catch (e) {
      setError(
        e instanceof ApiError
          ? describeApiError(e.code, e.message)
          : '阅卷人申请状态加载失败，稍后可重试。',
      )
    } finally {
      setLoading(false)
    }
  }, [onStatusChange])

  useEffect(() => {
    void load()
  }, [load])

  const submit = async () => {
    const text = motivation.trim()
    if (text.length < 10) {
      setError('申请理由至少写 10 个字 —— 服主要靠这段话判断你适不适合批别人的卷。')
      return
    }
    setSubmitting(true)
    setError('')
    try {
      const hours = weeklyHours.trim() ? Number(weeklyHours.trim()) : undefined
      const created = await submitReviewerApplication({
        motivation: text,
        weeklyHours: Number.isFinite(hours) ? hours : undefined,
      })
      setApplication(created)
      setFormOpen(false)
      setMotivation('')
      setWeeklyHours('')
      setNotice('申请已提交，等服主审核。')
      onStatusChange?.(created)
    } catch (e) {
      setError(
        e instanceof ApiError
          ? describeApiError(e.code, e.message)
          : '提交失败，请稍后重试。',
      )
    } finally {
      setSubmitting(false)
    }
  }

  const withdraw = async () => {
    if (!window.confirm('确定撤回这次申请？撤回后可以重新提交。')) return
    setSubmitting(true)
    setError('')
    try {
      const updated = await withdrawReviewerApplication()
      setApplication(updated)
      setNotice('已撤回。')
      onStatusChange?.(updated)
    } catch (e) {
      setError(
        e instanceof ApiError ? describeApiError(e.code, e.message) : '撤回失败，请稍后重试。',
      )
    } finally {
      setSubmitting(false)
    }
  }

  if (loading) {
    return (
      <section className="border border-ink/15 bg-rice-50 px-5 py-4">
        <p className="text-xs text-text-muted">正在查阅卷人申请状态…</p>
      </section>
    )
  }

  // 已经是阅卷人：这条卡片就不必再出现了，让考核台干净一点
  if (eligibility?.alreadyReviewer && !application) return null

  const pending =
    application &&
    ['PENDING_REVIEW', 'UNDER_REVIEW', 'APPROVED_PENDING_GRANT', 'ACTIVE'].includes(
      application.status,
    )
  const canApplyAgain =
    application && ['REJECTED', 'WITHDRAWN', 'REVOKED'].includes(application.status)

  return (
    <section className="border border-ink/15 bg-rice-50">
      <header className="flex items-baseline justify-between border-b border-ink/10 px-5 py-3">
        <div className="flex items-baseline gap-2">
          <ShieldCheck size={14} className="text-ochre" />
          <h3 className="font-display text-sm text-indigo">申请成为阅卷人</h3>
        </div>
        {application && (
          <span className={`text-[11px] ${STATUS_TONE[application.status] ?? 'text-text-muted'}`}>
            {application.statusLabel}
          </span>
        )}
      </header>

      <div className="px-5 py-4">
        {error && (
          <p role="alert" className="mb-3 border-l-2 border-cinnabar bg-cinnabar/5 px-2 py-1.5 text-[11px] text-cinnabar">
            {error}
          </p>
        )}
        {notice && !error && (
          <p className="mb-3 border-l-2 border-ochre bg-ochre/5 px-2 py-1.5 text-[11px] text-ochre">
            {notice}
          </p>
        )}

        {/* 已提交：显示进度而不是表单 */}
        {pending && application && (
          <div className="space-y-3">
            <p className="text-xs leading-relaxed text-text-secondary">
              {application.status === 'APPROVED_PENDING_GRANT'
                ? '服主已同意你的申请。最后一步是服主在用户管理里授予你阅卷权限，通常很快。'
                : application.status === 'ACTIVE'
                  ? '你已经是阅卷人了，可以在「阅卷」里批改新人的试卷。'
                  : '申请已提交，等服主审核。'}
            </p>
            <dl className="grid grid-cols-2 gap-x-4 gap-y-1.5 text-[11px]">
              <dt className="text-text-muted">提交时间</dt>
              <dd className="text-text-secondary">{fmtDate(application.submittedAt ?? application.createdAt)}</dd>
              <dt className="text-text-muted">每周可投入</dt>
              <dd className="text-text-secondary">
                {application.weeklyHours == null ? '未填' : `${application.weeklyHours} 小时`}
              </dd>
              {application.reviewedAt && (
                <>
                  <dt className="text-text-muted">审核时间</dt>
                  <dd className="text-text-secondary">{fmtDate(application.reviewedAt)}</dd>
                </>
              )}
              {application.reviewComment && (
                <>
                  <dt className="text-text-muted">服主留言</dt>
                  <dd className="col-span-1 text-text-secondary">{application.reviewComment}</dd>
                </>
              )}
            </dl>
            {application.status === 'PENDING_REVIEW' && (
              <button
                onClick={() => void withdraw()}
                disabled={submitting}
                className="flex items-center gap-1 border border-rim bg-surface px-2.5 py-1 text-[11px] text-text-secondary hover:border-cinnabar hover:text-cinnabar disabled:opacity-50"
              >
                <X size={11} />
                撤回申请
              </button>
            )}
          </div>
        )}

        {/* 不够格：说清楚差在哪 */}
        {!pending && eligibility && !eligibility.eligible && (
          <div className="flex items-start gap-2">
            <Clock3 size={13} className="mt-0.5 shrink-0 text-text-muted" />
            <div>
              <p className="text-xs leading-relaxed text-text-secondary">{eligibility.reason}</p>
              {eligibility.probationPassedAt && (
                <p className="mt-1 text-[11px] text-text-muted">
                  转正时间：{fmtDate(eligibility.probationPassedAt)}
                </p>
              )}
            </div>
          </div>
        )}

        {/* 可以申请 */}
        {!pending && eligibility?.eligible && (
          <div className="space-y-3">
            {!formOpen ? (
              <>
                <p className="text-xs leading-relaxed text-text-secondary">
                  你已通过考核、完成 3 周观察期。愿意抽时间帮新人批卷的话，可以在这里申请。
                </p>
                <button
                  onClick={() => setFormOpen(true)}
                  className="flex items-center gap-1.5 bg-ochre-deep px-3 py-1.5 text-xs text-rice-50 hover:bg-ochre"
                >
                  <BadgeCheck size={13} />
                  申请成为阅卷人
                </button>
              </>
            ) : (
              <div className="space-y-3">
                <label className="block">
                  <span className="mb-1 block text-[11px] text-text-muted">
                    为什么想当阅卷人？（至少 10 字）
                  </span>
                  <textarea
                    value={motivation}
                    onChange={(e) => setMotivation(e.target.value)}
                    rows={4}
                    className="w-full resize-y border border-rim bg-surface px-2.5 py-2 text-xs leading-relaxed
                      text-text-primary outline-none placeholder:text-text-muted focus:border-indigo"
                    placeholder="比如：我熟悉服规，愿意每周花几小时批卷，帮新人尽快进服。"
                  />
                </label>
                <label className="block">
                  <span className="mb-1 block text-[11px] text-text-muted">
                    每周大概能投入多少小时？（可不填）
                  </span>
                  <input
                    value={weeklyHours}
                    onChange={(e) => setWeeklyHours(e.target.value.replace(/[^\d]/g, ''))}
                    inputMode="numeric"
                    className="w-24 border border-rim bg-surface px-2.5 py-1.5 text-xs text-text-primary
                      outline-none focus:border-indigo"
                    placeholder="例如 3"
                  />
                </label>
                <div className="flex items-center gap-2">
                  <button
                    onClick={() => void submit()}
                    disabled={submitting}
                    className="flex items-center gap-1.5 bg-ochre-deep px-3 py-1.5 text-xs text-rice-50 hover:bg-ochre disabled:opacity-60"
                  >
                    <Send size={12} />
                    {submitting ? '提交中…' : '提交申请'}
                  </button>
                  <button
                    onClick={() => {
                      setFormOpen(false)
                      setError('')
                    }}
                    className="text-xs text-text-muted hover:text-indigo"
                  >
                    先不申请
                  </button>
                </div>
              </div>
            )}
          </div>
        )}

        {/* 被驳回过 / 撤回 / 撤销：允许重新申请 */}
        {canApplyAgain && eligibility?.eligible && !formOpen && (
          <button
            onClick={() => setFormOpen(true)}
            className="mt-2 text-[11px] text-ochre hover:text-indigo"
          >
            重新申请
          </button>
        )}
      </div>

      <div className="px-5 pb-3">
        <InkStroke />
        <p className="mt-2 text-[10px] leading-relaxed text-text-muted">
          阅卷人只能批改试卷，不能放人进服 —— 最终白名单仍由服主决定。
        </p>
      </div>
    </section>
  )
}
