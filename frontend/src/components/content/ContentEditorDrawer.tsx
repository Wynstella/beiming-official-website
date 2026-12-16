/**
 * 内容编辑器抽屉 —— 公告 / 更新日志 / 日历事件共用。
 *
 * 三块的字段不一样（公告有 slug 和分类，日历有起止时间），所以这里只收
 * 「文本三件套 + 状态流转 + 审计理由」，各板块自己的字段用 extraFields 传进来。
 *
 * 保存和状态流转是两个动作，不合并：后台新建（管理员免审）直接落 APPROVED，
 * 之后「发布」是单独一步；编辑已有内容时只保存，状态不变。
 */
import { useRef, useState, type ReactNode } from 'react'
import { SideDrawer } from '../common/SideDrawer'
import { StatusTransitionPanel, type TransitionAction } from '../admin/StatusTransitionPanel'
import { Prose } from './Prose'
import { MarkdownToolbar } from './MarkdownToolbar'

const STATUS_LABEL: Record<string, string> = {
  DRAFT: '草稿',
  PENDING_REVIEW: '待审核',
  APPROVED: '已通过',
  PUBLISHED: '已发布',
  OFFLINE: '已下线',
  NEEDS_CHANGES: '待修改',
  REJECTED: '已驳回',
  ARCHIVED: '已归档',
  DELETED: '已删除',
}

export function contentStatusLabel(status: string): string {
  return STATUS_LABEL[status] ?? status
}

interface Props {
  /** 抽屉标题，比如「编辑公告」 */
  title: string
  subtitle?: string
  status: string
  actions: TransitionAction[]
  /** 保存按钮文案，新建时写具体对象（创建公告 / 创建日程） */
  saveLabel?: string
  busy?: boolean
  error?: string | null
  notice?: string | null
  onClose: () => void
  onSave: (payload: {
    title: string
    summary: string
    body: string
    reason: string
    /** 只有传了 categoryOptions 才有意义 */
    categoryId?: string
  }) => void
  onAction: (key: string, payload: { reason: string; reviewOpinion: string }) => void
  /** 标题/摘要/正文之外，这个板块自己的字段 */
  extraFields?: ReactNode
  /** 新建时不显示状态流转 */
  showTransitions?: boolean
  /**
   * 可选的「适用范围」分类（公告用：全服通告 / 原版群组服 / 整合包服务器）。
   * 不传就不渲染这个下拉 —— 日历不用分类，别塞一个空框进去。
   */
  categoryOptions?: Array<{ categoryId: string; name: string }>
  initial?: { title?: string; summary?: string; body?: string; categoryId?: string }
}

export function ContentEditorDrawer({
  title,
  subtitle,
  status,
  actions,
  saveLabel = '保存',
  busy = false,
  error,
  notice,
  onClose,
  onSave,
  onAction,
  extraFields,
  showTransitions = true,
  categoryOptions,
  initial,
}: Props) {
  const [formTitle, setFormTitle] = useState(initial?.title ?? '')
  const [summary, setSummary] = useState(initial?.summary ?? '')
  const [body, setBody] = useState(initial?.body ?? '')
  const [reason, setReason] = useState('')
  const [reviewOpinion, setReviewOpinion] = useState('')
  const bodyRef = useRef<HTMLTextAreaElement | null>(null)
  const [categoryId, setCategoryId] = useState(initial?.categoryId ?? '')

  return (
    <SideDrawer
      title={title}
      description={subtitle ?? (status ? `当前状态：${contentStatusLabel(status)}` : undefined)}
      onClose={onClose}
      widthClass="max-w-[720px]"
    >
      <div className="space-y-4">
        <label className="block">
          <span className="text-[11px] tracking-[0.14em] text-text-muted">标题</span>
          <input
            className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[13.5px]"
            value={formTitle}
            onChange={(event) => setFormTitle(event.target.value)}
            placeholder="这条内容的标题"
          />
        </label>

        {!!categoryOptions?.length && (
          <label className="block">
            <span className="text-[11px] tracking-[0.14em] text-text-muted">适用范围</span>
            <select
              className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[13px]"
              value={categoryId}
              onChange={(event) => setCategoryId(event.target.value)}
            >
              <option value="">未指定（全站可见）</option>
              {categoryOptions.map((item) => (
                <option key={item.categoryId} value={item.categoryId}>
                  {item.name}
                </option>
              ))}
            </select>
          </label>
        )}

        <label className="block">
          <span className="text-[11px] tracking-[0.14em] text-text-muted">摘要（可选）</span>
          <textarea
            className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[13px] leading-relaxed"
            rows={2}
            value={summary}
            onChange={(event) => setSummary(event.target.value)}
            placeholder="列表里显示的一两句话"
          />
        </label>

        {extraFields}

        <div>
          <div className="mb-1 flex items-baseline justify-between">
            <span className="text-[11px] tracking-[0.14em] text-text-muted">正文（Markdown）</span>
            <span className="text-[11px] text-text-muted">{body.length} 字</span>
          </div>
          <div className="grid gap-3 sm:grid-cols-2">
            <div className="min-w-0">
              <MarkdownToolbar value={body} onChange={setBody} textareaRef={bodyRef} disabled={busy} />
              <textarea
                ref={bodyRef}
                className="min-h-[240px] w-full rounded-sm border border-rim bg-transparent px-3 py-2 font-mono text-[13px] leading-[1.7]"
                value={body}
                onChange={(event) => setBody(event.target.value)}
                placeholder="正文用 Markdown 写，右边同步看排版"
              />
            </div>
            <div className="min-w-0">
              <span className="mb-1 block text-[11px] tracking-[0.14em] text-text-muted">实时预览</span>
              <div className="min-h-[240px] max-h-[420px] overflow-auto rounded-sm border border-rim px-3 py-2 text-[13px] leading-relaxed text-text-secondary">
                {body.trim() ? <Prose text={body} /> : '还没有内容'}
              </div>
            </div>
          </div>
        </div>

        {showTransitions && (
          <StatusTransitionPanel
            statusLabel={contentStatusLabel(status)}
            actions={actions}
            reason={reason}
            onReasonChange={setReason}
            reasonPlaceholder="例如：更正正文 / 审核通过"
            opinion={reviewOpinion}
            onOpinionChange={setReviewOpinion}
            busy={busy}
            error={error}
            notice={notice}
            onAction={(key) => onAction(key, { reason, reviewOpinion })}
            hint="驳回、要求修改这类动作要填审核意见，会随通知发给作者。"
          />
        )}

        {!showTransitions && (
          <>
            {error && (
              <p className="rounded-sm border border-oxblood/40 px-2 py-1.5 text-[12.5px] text-oxblood">{error}</p>
            )}
            {notice && <p className="text-[12.5px] text-jade">{notice}</p>}
            <label className="block">
              <span className="text-[11px] tracking-[0.14em] text-text-muted">操作理由（必填）</span>
              <input
                className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[13px]"
                value={reason}
                onChange={(event) => setReason(event.target.value)}
                placeholder="为什么新建这条内容，会进审计"
              />
            </label>
            {/* 按钮排在理由框后面：理由必填，放在提交按钮下方必有一次「点了没反应」。 */}
            <button
              type="button"
              disabled={busy}
              className="btn-ink w-full px-3 py-1.5 text-[13px] disabled:opacity-40"
              onClick={() => onSave({ title: formTitle, summary, body, reason, categoryId })}
            >
              {saveLabel}
            </button>
          </>
        )}

        {/* 走状态流转时（showTransitions），保存正文的按钮单独放回顶部 —— 那种场景下
            理由框在 StatusTransitionPanel 里，和流转动作挨在一起才对。 */}
        {showTransitions && (
          <button
            type="button"
            disabled={busy}
            className="btn-ink w-full px-3 py-1.5 text-[13px] disabled:opacity-40"
            onClick={() => onSave({ title: formTitle, summary, body, reason, categoryId })}
          >
            {saveLabel}
          </button>
        )}
      </div>
    </SideDrawer>
  )
}
