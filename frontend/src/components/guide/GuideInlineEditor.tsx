/**
 * 指南页内编辑器 —— 详情页右上「编辑」后原地替换正文区。
 *
 * 做它的原因：指南正文长，塞进 480 宽的抽屉里没法写；跳到后台又离得太远。
 * 原地改：左边是编辑区（正文带预览切换），右边是状态流转与版本历史，
 * 保存或取消后回到阅读态，滚动位置不动。
 *
 * 所有写操作都要 reason，统一进审计。
 */
import { useCallback, useEffect, useRef, useState } from 'react'
import {
  getAdminGuide,
  listGuideVersions,
  patchAdminGuide,
  restoreGuideVersion,
  transitionAdminGuide,
  type AdminGuideArticle,
  type GuideTransition,
  type GuideVersionItem,
} from '../../api/modules/guideAdmin'
import { StatusTransitionPanel, type TransitionAction } from '../admin/StatusTransitionPanel'
import { Prose } from '../content/Prose'
import { MarkdownToolbar } from '../content/MarkdownToolbar'
import { stripGuideMarks } from '../../lib/guideTitle'

const STATUS_LABEL: Record<string, string> = {
  DRAFT: '草稿',
  PENDING_REVIEW: '待审核',
  APPROVED: '已通过',
  PUBLISHED: '已发布',
  OFFLINE: '已下线',
  NEEDS_CHANGES: '待修改',
  REJECTED: '已驳回',
  ARCHIVED: '已归档',
}

function actionsFor(status: string, canAdmin: boolean): TransitionAction[] {
  const list: TransitionAction[] = []
  if (['DRAFT', 'NEEDS_CHANGES', 'REJECTED'].includes(status)) {
    list.push({ key: 'submit-review', label: '提交审核', tone: 'primary' })
  }
  if (status === 'PENDING_REVIEW') {
    list.push({ key: 'approve', label: '审核通过', tone: 'primary' })
    list.push({ key: 'reject', label: '驳回' })
    list.push({ key: 'request-changes', label: '要求修改', needOpinion: true })
  }
  if (canAdmin && status === 'APPROVED') {
    list.push({ key: 'publish', label: '发布', tone: 'primary' })
  }
  if (canAdmin && status === 'PUBLISHED') {
    list.push({ key: 'offline', label: '下线' })
  }
  if (['DRAFT', 'REJECTED', 'NEEDS_CHANGES', 'OFFLINE'].includes(status)) {
    list.push({ key: 'archive', label: '归档', tone: 'danger' })
  }
  return list
}

function errorMessage(error: unknown): string {
  if (error && typeof error === 'object' && 'message' in error) {
    return String((error as { message?: unknown }).message ?? '操作失败')
  }
  return '操作失败'
}

interface Props {
  guideId: string
  initialTitle: string
  initialSummary: string
  initialBody: string
  canAdmin: boolean
  onCancel: () => void
  /** 保存或流转成功后回到阅读态并重新拉一次公开详情 */
  onSaved: () => void
}

export function GuideInlineEditor({
  guideId,
  initialTitle,
  initialSummary,
  initialBody,
  canAdmin,
  onCancel,
  onSaved,
}: Props) {
  const [article, setArticle] = useState<AdminGuideArticle | null>(null)
  const [versions, setVersions] = useState<GuideVersionItem[]>([])

  const [title, setTitle] = useState(initialTitle)
  const [summary, setSummary] = useState(initialSummary)
  const [body, setBody] = useState(initialBody)
  const bodyRef = useRef<HTMLTextAreaElement | null>(null)

  const [reason, setReason] = useState('')
  const [publicComment, setPublicComment] = useState('')

  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [notice, setNotice] = useState<string | null>(null)

  const refresh = useCallback(async () => {
    try {
      setArticle(await getAdminGuide(guideId))
    } catch {
      /* 拿不到后台视图不影响编辑，只是状态区空着 */
    }
    try {
      const history = await listGuideVersions(guideId)
      setVersions(history.items ?? [])
    } catch {
      setVersions([])
    }
  }, [guideId])

  useEffect(() => {
    void refresh()
  }, [refresh])

  const status = article?.status ?? ''

  const run = async (process: () => Promise<unknown>, done: string) => {
    if (!reason.trim()) {
      setError('先填操作理由，所有写操作都要进审计')
      return
    }
    setBusy(true)
    setError(null)
    setNotice(null)
    try {
      await process()
      setNotice(done)
      await refresh()
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setBusy(false)
    }
  }

  const save = () => {
    if (!title.trim()) {
      setError('标题不能为空')
      return
    }
    if (title.trim().length < 2) {
      setError('标题至少 2 个字')
      return
    }
    if (!body.trim()) {
      setError('正文不能为空，后端会拒绝保存')
      return
    }
    void run(
      () =>
        patchAdminGuide(guideId, {
          title: title.trim(),
          // 空串要照传：传 undefined 会被 JSON 丢掉，后端 containsKey("summary") 为 false，
          // 摘要原样留着 —— 用户以为清空了，其实没改。
          summary: summary.trim(),
          body,
          reason: reason.trim(),
        }),
      '已保存，公开页刷新后可见',
    )
  }

  const transition = (key: string) => {
    const action = actionsFor(status, canAdmin).find((item) => item.key === key)
    if (!action) return
    if (action.needOpinion && !publicComment.trim()) {
      setError('「要求修改」要给读者一句说明（publicComment）')
      return
    }
    void run(
      () =>
        transitionAdminGuide(guideId, key as GuideTransition, {
          reason: reason.trim(),
          ...(action.needOpinion ? { publicComment: publicComment.trim() } : {}),
        }),
      `已${action.label}`,
    )
  }

  const restore = (version: number) => {
    void run(() => restoreGuideVersion(guideId, version, reason.trim()), `已回到第 ${version} 版，记得再保存一次正文`)
  }

  return (
    <div className="relative grid gap-8 xl:grid-cols-[minmax(0,1fr)_280px]">
      <div className="min-w-0">
        <div className="mb-6 flex flex-wrap items-center gap-2">
          <button
            type="button"
            className="btn-ink px-3 py-1 text-[12.5px] disabled:opacity-40"
            disabled={busy}
            onClick={save}
          >
            保存草稿
          </button>
          <button
            type="button"
            className="rounded-sm border border-rim px-3 py-1 text-[12.5px] text-text-secondary hover:border-indigo hover:text-indigo disabled:opacity-40"
            disabled={busy}
            onClick={onSaved}
          >
            完成
          </button>
          <button
            type="button"
            className="ml-auto text-[12.5px] text-text-muted hover:text-oxblood"
            onClick={onCancel}
          >
            取消编辑
          </button>
          {article && (
            <span className="text-[11.5px] text-text-muted">
              {STATUS_LABEL[status] ?? status} · 第 {article.currentVersion} 版
            </span>
          )}
        </div>

        <label className="mb-3 block">
          <span className="text-[11px] tracking-[0.14em] text-text-muted">标题</span>
          <input
            className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 font-display text-lg text-indigo outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-indigo-light/70"
            value={stripGuideMarks(title)}
            onChange={(event) => setTitle(event.target.value)}
            placeholder="例如：如何下载客户端并进入服务器"
          />
        </label>

        <label className="mb-3 block">
          <span className="text-[11px] tracking-[0.14em] text-text-muted">摘要（可选）</span>
          <textarea
            className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[13px] leading-relaxed"
            rows={2}
            value={summary}
            onChange={(event) => setSummary(event.target.value)}
            placeholder="一两句话说明这篇讲什么"
          />
        </label>

        <div className="mb-2 flex items-baseline justify-between">
          <span className="text-[11px] tracking-[0.14em] text-text-muted">正文（Markdown）</span>
          <span className="text-[11px] text-text-muted">{body.length} 字</span>
        </div>
        <div className="grid gap-4 lg:grid-cols-2">
          <div className="min-w-0">
            <MarkdownToolbar value={body} onChange={setBody} textareaRef={bodyRef} disabled={busy} />
            <textarea
              ref={bodyRef}
              className="min-h-[420px] w-full rounded-sm border border-rim bg-transparent px-3 py-2 font-mono text-[13px] leading-[1.7]"
              value={body}
              onChange={(event) => setBody(event.target.value)}
              placeholder="# 小标题&#10;&#10;正文用 Markdown 写，右边同步看排版。"
            />
          </div>
          <div className="min-w-0">
            <span className="mb-1 block text-[11px] tracking-[0.14em] text-text-muted">实时预览</span>
            <div className="min-h-[420px] max-h-[640px] overflow-auto rounded-sm border border-rim px-3 py-2 text-sm leading-[1.8] text-text-secondary">
              {body.trim() ? <Prose text={body} /> : '还没有内容'}
            </div>
          </div>
        </div>
      </div>

      <aside className="space-y-5">
        <StatusTransitionPanel
          statusLabel={(STATUS_LABEL[status] ?? status) || '读取中'}
          actions={actionsFor(status, canAdmin)}
          reason={reason}
          onReasonChange={setReason}
          reasonPlaceholder="例如：更正下载链接"
          opinion={publicComment}
          onOpinionChange={setPublicComment}
          busy={busy}
          error={error}
          notice={notice}
          onAction={transition}
          hint="保存正文和状态流转是两步：先保存，再做状态流转。"
        />

        <section>
          <h3 className="mb-2 text-[11px] tracking-[0.14em] text-text-muted">版本历史</h3>
          {versions.length === 0 && <p className="text-[12px] text-text-muted">还没有历史版本。</p>}
          <ul className="space-y-1.5">
            {versions.slice(0, 6).map((version) => (
              <li key={version.version} className="rounded-sm border border-rim px-2 py-1.5 text-[12px]">
                <div className="flex items-baseline justify-between gap-2">
                  <span className="text-text-secondary">第 {version.version} 版</span>
                  <button
                    type="button"
                    className="text-[11.5px] text-indigo hover:underline disabled:opacity-40"
                    disabled={busy}
                    onClick={() => restore(version.version)}
                  >
                    以此为底稿
                  </button>
                </div>
                <p className="mt-0.5 line-clamp-2 text-[11.5px] text-text-muted">
                  {version.reason || version.sourceAction}
                </p>
              </li>
            ))}
          </ul>
        </section>
      </aside>
    </div>
  )
}
