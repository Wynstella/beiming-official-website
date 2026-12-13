/** 指南详情页 */
import { useEffect, useState, type ReactNode } from 'react'
import { useParams, useLocation } from 'react-router-dom'
import { BackNav } from '../../components/content/BackNav'
import { PageLayout } from '../../components/layout/PageLayout'
import { GuideChannelsCard } from '../../components/guide/GuideChannelsCard'
import { LoadingState } from '../../components/feedback/LoadingState'
import { ErrorState } from '../../components/feedback/ErrorState'
import { TimeDisplay } from '../../components/data-display/TimeDisplay'
import { GuideSun } from '../../components/guide/GuideWatermark'
import { GuideInlineEditor } from '../../components/guide/GuideInlineEditor'
import { stripGuideMarks } from '../../lib/guideTitle'
import { Prose } from '../../components/content/Prose'
import { useRequest } from '../../hooks/useRequest'
import { useDocumentMeta } from '../../app/useDocumentMeta'
import { useAuth } from '../../hooks/useAuth'
import { describeApiError } from '../../api/errorMessages'
import { ApiError } from '../../types/api'
import { getGuideDetail } from '../../api/modules/public'
import { submitGuideFeedback } from '../../api/modules/guideAdmin'
import { ROUTES } from '../../constants/routes'
import type { GuideDetailView } from '../../types/view-models'
import { useActiveAnchor } from '../../lib/scrollMotion'

const FEEDBACK_TYPES = [
  { value: 'OUTDATED', label: '内容过时' },
  { value: 'BROKEN_LINK', label: '链接失效' },
  { value: 'UNCLEAR_STEP', label: '步骤不清楚' },
  { value: 'WRONG_COMMAND', label: '命令写错' },
  { value: 'OTHER', label: '其他' },
]

function describeError(error: unknown): string {
  if (error instanceof ApiError) return describeApiError(error.code, error.message)
  return '提交失败，请稍后重试。'
}

/** 页边注的一行：左标签用小字距，右取值用正文色 */
function NoteRow({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div className="py-[5px]">
      <div className="text-[10.5px] tracking-[0.14em] text-text-muted">{label}</div>
      <div className="text-[11.5px] leading-relaxed text-text-secondary">{children}</div>
    </div>
  )
}

/**
 * 「提修正建议」—— 相当于给这份文档提个 PR。
 *
 * 平时只占一行小字，点开才展开表单：它是页脚的补充动作，不该比正文还响。
 * 两种提法：说一句哪里不对（message），或把改好的正文贴上来（suggestedBody），
 * 管理员在后台并排比对，采纳时一次应用成新版本。
 * 无论哪种都不直接改正文 —— 正文改动要走版本、留审计、7 天内可撤回，这个权力只在管理员手上。
 */
function GuideFeedbackSection({ guideId, currentBody }: { guideId: string; currentBody: string }) {
  const { isAuthenticated } = useAuth()
  const [open, setOpen] = useState(false)
  const [type, setType] = useState('OUTDATED')
  const [message, setMessage] = useState('')
  const [anchor, setAnchor] = useState('')
  const [suggestedBody, setSuggestedBody] = useState('')
  const [editing, setEditing] = useState(false)
  const [busy, setBusy] = useState(false)
  const [done, setDone] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const shell = 'mt-16 border-t border-rim pt-4'

  if (!open) {
    return (
      <div id="guide-feedback" className={shell}>
        <button
          type="button"
          onClick={() => setOpen(true)}
          className="text-xs text-text-muted underline decoration-dotted underline-offset-4 transition-colors hover:text-ochre"
        >
          这篇有错？提个修正建议
        </button>
      </div>
    )
  }

  if (!isAuthenticated) {
    return (
      <div id="guide-feedback" className={shell}>
        <p className="text-xs text-text-muted">
          登录后可以给这篇指南提修正建议。
          <button
            type="button"
            onClick={() => setOpen(false)}
            className="ml-3 text-text-muted underline decoration-dotted underline-offset-4 hover:text-ochre"
          >
            收起
          </button>
        </p>
      </div>
    )
  }

  if (done) {
    return (
      <div id="guide-feedback" className={shell}>
        <p className="text-xs text-jade">已提交。管理员处理完会通知你。</p>
      </div>
    )
  }

  const submit = async () => {
    const bodyText = suggestedBody.trim()
    if (!bodyText && !message.trim()) {
      setError('写一句哪里不对，或者直接把改好的正文贴上来。')
      return
    }
    setBusy(true)
    setError(null)
    try {
      await submitGuideFeedback(guideId, {
        type,
        message: message.trim() || (bodyText ? '提交了修改稿' : ''),
        anchor: anchor.trim() || undefined,
        suggestedBody: bodyText || undefined,
      })
      setDone(true)
    } catch (err) {
      setError(describeError(err))
    } finally {
      setBusy(false)
    }
  }

  const field =
    'border border-rim bg-transparent px-2.5 py-1.5 text-xs text-text-secondary outline-none placeholder:text-text-muted/70 focus:border-ochre/60'

  return (
    <div id="guide-feedback" className={shell}>
      <div className="mb-3 flex items-baseline justify-between">
        <p className="text-xs text-text-secondary">提个修正建议</p>
        <button
          type="button"
          onClick={() => setOpen(false)}
          className="text-[11px] text-text-muted hover:text-ochre"
        >
          收起
        </button>
      </div>

      <div className="flex flex-col gap-2">
        <div className="flex flex-wrap gap-2">
          <select
            className={field}
            value={type}
            onChange={(event) => setType(event.target.value)}
          >
            {FEEDBACK_TYPES.map((option) => (
              <option key={option.value} value={option.value}>{option.label}</option>
            ))}
          </select>
          <input
            className={`min-w-[10rem] flex-1 ${field}`}
            placeholder="哪一节？（可选）"
            value={anchor}
            onChange={(event) => setAnchor(event.target.value)}
          />
        </div>

        <textarea
          className={`min-h-[4.5rem] ${field}`}
          placeholder="哪里不对、应该是什么样"
          value={message}
          onChange={(event) => setMessage(event.target.value)}
        />

        {editing ? (
          <div>
            <div className="mb-1 flex items-baseline justify-between gap-3">
              <p className="text-[11px] leading-relaxed text-text-muted">
                下面是整篇正文，改完提交即是修改稿，管理员会拿它和当前版本对比。
              </p>
              <button
                type="button"
                className="shrink-0 text-[11px] text-text-muted hover:text-oxblood"
                onClick={() => { setEditing(false); setSuggestedBody('') }}
              >
                收起
              </button>
            </div>
            <textarea
              className="min-h-[20rem] w-full border border-rim bg-transparent px-2.5 py-1.5 font-mono text-[11px] leading-relaxed text-text-secondary outline-none focus:border-ochre/60"
              value={suggestedBody}
              onChange={(event) => setSuggestedBody(event.target.value)}
              spellCheck={false}
            />
            <p className="mt-1 text-[11px] text-text-muted">{suggestedBody.length} 字符</p>
          </div>
        ) : (
          <button
            type="button"
            className="self-start text-[11px] text-text-muted underline decoration-dotted underline-offset-4 hover:text-ochre"
            onClick={() => {
              setSuggestedBody(currentBody)
              setEditing(true)
            }}
          >
            或者直接改一版提上来
          </button>
        )}

        {error && <p className="text-xs text-oxblood">{error}</p>}

        <div className="flex flex-wrap items-baseline gap-3">
          <button
            type="button"
            className="text-xs text-ochre underline decoration-ochre/40 underline-offset-4 transition-colors hover:decoration-ochre disabled:opacity-50"
            disabled={busy}
            onClick={() => void submit()}
          >
            {busy ? '提交中…' : suggestedBody.trim() ? '提交修改稿' : '提交建议'}
          </button>
          <span className="text-[11px] text-text-muted">提交后由管理员审核，不会直接改正文</span>
        </div>
      </div>
    </div>
  )
}

export function GuideDetailPage() {
  const { id } = useParams<{ id: string }>()
  const { user } = useAuth()
  const [editing, setEditing] = useState(false)
  const location = useLocation()
  /**
   * 从列表点进来时，标题已经随 state 传过来了 —— 新页面一挂载就能拿到。
   * 共享元素过渡就是靠这个：如果等接口回来再渲染标题，
   * startViewTransition 拍新快照时标题还不存在，过渡会退化成整页淡入。
   */
  const initialTitle = (location.state as { title?: string } | null)?.title
  const { data, loading, error, run } = useRequest<GuideDetailView>()

  useDocumentMeta(data ? { title: `${data.title} · 北冥`, description: data.summary, type: 'article' } : null)
  useEffect(() => { if (id) run(() => getGuideDetail(id)) }, [run, id])

  const body = data?.body || data?.content || ''
  const hasToc = Boolean(data?.toc?.length)
  // 目录高亮只看章节标题在文档里的位置，不看用户点了谁。
  const tocIds = (data?.toc ?? []).map((item) => item.anchor || item.title)
  const activeAnchor = useActiveAnchor(tocIds)

  // 后端摘要常常就是正文里的一段话，两处一起出现会读起来像重复写了一遍
  const normalize = (value: string) => value.replace(/[^\u4e00-\u9fa5a-zA-Z0-9]/g, '')
  const plainBody = normalize(body)
  const showSummary = Boolean(data?.summary) && !plainBody.includes(normalize(data?.summary ?? ''))

  // 三栏：左目录、中正文、右页边注。没有目录时不留空列，页边注在 lg 以上直接顶到右边。
  const canEdit = (user?.role === 'ADMIN' || user?.role === 'OWNER') && Boolean(data?.guideId)

  const gridCols = hasToc
    ? 'lg:grid lg:grid-cols-[176px_minmax(0,1fr)] lg:gap-10 xl:grid-cols-[176px_minmax(0,1fr)_172px] xl:gap-12'
    : 'lg:grid lg:grid-cols-1 lg:gap-10 xl:grid-cols-[minmax(0,1fr)_172px] xl:gap-12'

  return (
    <PageLayout variant="public">
      <div className="relative">
        {/* 装饰只铺页面顶部 360px，正文往下读不会再遇到动的图形 */}
        <GuideSun scale={0.72} quiet />

        {/* 胶囊必须挂在这个全高容器上：sticky 只在自己父级的范围内粘，
            塞进下面那个只包标题的 div 里就只粘得住 40 来像素（实测）。 */}
        <BackNav to={ROUTES.GUIDES} label="指南" />

        <div className="relative">
          {loading && <LoadingState />}

          {!loading && error && (
            <ErrorState
              message={
                error.code === 43900
                  ? '这篇指南不存在，或还没有公开。'
                  : error.code === 41000 || error.code === 41001
                    ? '这篇指南需要登录后才能查看。'
                    : error.code < 0
                      ? '网络异常，请检查连接后重试'
                      : describeApiError(error.code, error.message)
              }
              onRetry={() => id && run(() => getGuideDetail(id))}
            />
          )}

          {!loading && !error && !editing && (initialTitle || data?.title) && (
            <div className="mb-2 flex items-start justify-between gap-4">
              <h1
                style={{ viewTransitionName: `guide-title-${id ?? 'unknown'}` }}
                className="min-w-0 font-display text-2xl leading-snug text-indigo"
              >
                {stripGuideMarks(initialTitle ?? data?.title ?? '')}
              </h1>
              {canEdit && (
                <button
                  type="button"
                  className="mt-1 shrink-0 rounded-sm border border-rim px-3 py-1 text-[12.5px] text-text-secondary hover:border-indigo hover:text-indigo"
                  onClick={() => setEditing(true)}
                >
                  编辑
                </button>
              )}
            </div>
          )}
        </div>

        {!loading && !error && data && editing && data.guideId && (
          <GuideInlineEditor
            guideId={data.guideId}
            initialTitle={stripGuideMarks(data.title)}
            initialSummary={data.summary ?? ''}
            initialBody={body}
            canAdmin={canEdit}
            onCancel={() => setEditing(false)}
            onSaved={() => {
              setEditing(false)
              if (id) run(() => getGuideDetail(id))
            }}
          />
        )}

        {!loading && !error && data && !editing && (
          <div className={`relative ${gridCols}`}>
            {/* 左：章节目录 */}
            {hasToc && (
              <nav className="hidden lg:block">
                <div className="sticky top-[136px] border-r border-rim pr-4">
                  <p className="mb-3 text-[10.5px] tracking-[0.18em] text-text-muted">本篇章节</p>
                  <ul className="space-y-3">
                    {data.toc.map((item, index) => {
                      // anchor 是后端算出来的标题原文，Prose 给 <h2>/<h3> 加的 id 也是同一份文本
                      const anchor = item.anchor || item.title
                      // 目录只要认得出的短标题：标题里带的「（xxx）」是解释，留在正文那边
                      // 目录也剥掉彩色 emoji：一篇文章的标题里常见五六种糖果色小图，
                      // 摆在窄目录里就是一列花花绿绿的贴纸，跟水墨风不搭（花蝉 17:17 反馈）
                      const plain = stripGuideMarks(item.title)
                      const label = plain.replace(/（[^）]*）/g, '').trim() || plain
                      return (
                        <li
                          key={`${item.title}-${index}`}
                          title={item.title}
                          className={`text-[14px] leading-relaxed ${item.level && item.level > 2 ? 'pl-4' : ''} ${
                            activeAnchor === anchor ? 'text-ochre' : 'text-text-secondary'
                          }`}
                        >
                          <a
                            href={`#${anchor}`}
                            aria-current={activeAnchor === anchor ? 'location' : undefined}
                            className={`transition-colors hover:text-ochre ${
                              activeAnchor === anchor ? '-ml-2 border-l-2 border-ochre pl-2' : ''
                            }`}
                          >
                            {label}
                          </a>
                        </li>
                      )
                    })}
                  </ul>
                  <p className="mt-5 text-[10.5px] text-text-muted">
                    本篇共 {data.toc.length} 节
                  </p>
                </div>
              </nav>
            )}

          {/* 中：正文 */}
          <article className="min-w-0">
            {/* 标题下原来是一条 32px 高的实心墨痕（InkStroke），横在标题和正文之间，
                比正文还重；阅读页的装饰不能盖过内容，改成一条 1px 结构线。 */}
            <div className="mb-6 h-px w-full bg-[color:var(--guide-rule)]" />
            {/* 海面只铺在顶部一次；往下读长正文不会再遇到动的图形 */}

            {/* 窄屏把信息收成一行；宽屏这些内容在右侧页边注里 */}
            <div className="mb-4 flex flex-wrap items-center gap-x-3 gap-y-1 text-[11px] text-text-muted xl:hidden">
              {data.pinned && (
                <span className="px-1.5 py-0.5 border border-ochre/50 text-ochre">置顶</span>
              )}
              {data.category && <span>{data.category}</span>}
              {data.audience && <span>面向 {data.audience}</span>}
              {data.visibility && data.visibility !== 'PUBLIC' && (
                <span className="px-1.5 py-0.5 border border-rim text-ochre">
                  {data.visibility === 'AUTHENTICATED'
                    ? '需登录'
                    : data.visibility === 'MEMBER_ONLY'
                      ? '仅成员'
                      : data.visibility}
                </span>
              )}
              <span>更新于 <TimeDisplay iso={data.updatedAt} /></span>
              {data.verifiedAt && (
                <span>核对于 <TimeDisplay iso={data.verifiedAt} /></span>
              )}
              {data.maintainerName && <span>维护人 {data.maintainerName}</span>}
              {data.degraded && <span className="text-ochre">内容可能已过时</span>}
            </div>

            {showSummary && data.summary && (
              <p className="mb-5 border-l-2 border-ochre/40 pl-3 text-sm leading-relaxed text-text-secondary">
                {data.summary}
              </p>
            )}

            <div className="max-w-[80ch] text-sm leading-[1.8] text-text-secondary">
              {body ? <Prose text={body} /> : '暂无内容'}
            </div>

            {data.commandEntries.length > 0 && (
              <section id="指令速查" className="mt-10">
                <h2 className="font-display text-base text-ochre mb-2">指令速查</h2>
                <div className="overflow-x-auto">
                  <table className="w-full text-sm">
                    <thead>
                      <tr className="border-b border-rim text-left text-[11px] text-text-muted">
                        <th className="py-2 pr-3 font-normal">指令</th>
                        <th className="py-2 pr-3 font-normal">用法</th>
                        <th className="py-2 font-normal">权限</th>
                      </tr>
                    </thead>
                    <tbody>
                      {data.commandEntries.map((entry) => (
                        <tr key={entry.command} className="border-b border-rim/50">
                          <td className="py-2 pr-3 font-mono text-xs text-text-primary">{entry.command}</td>
                          <td className="py-2 pr-3 text-text-secondary">{entry.usage ?? '—'}</td>
                          <td className="py-2 text-xs text-text-muted">{entry.permissionHint ?? '—'}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </section>
            )}

            {data.tags?.length ? (
              <div className="mt-6 flex flex-wrap gap-2">
                {data.tags.map((tag) => (
                  <span key={tag} className="px-2 py-0.5 border border-rim text-[10px] text-text-muted">
                    {tag}
                  </span>
                ))}
              </div>
            ) : null}

            <GuideFeedbackSection guideId={id ?? ''} currentBody={body} />
          </article>

          {/* 右：页边注 —— 只放读这篇时可能用到的信息，不撑成卡片 */}
          <aside className="hidden xl:block">
            <div className="sticky top-24 space-y-8 border-l border-rim pl-4">
              <div>
                <p className="mb-2 text-[11px] font-medium tracking-[0.18em] text-text-secondary">信 息</p>
                <NoteRow label="分 类">{data.category ?? '未分类'}</NoteRow>
                <NoteRow label="更 新"><TimeDisplay iso={data.updatedAt} /></NoteRow>
                {data.verifiedAt && (
                  <NoteRow label="校 对"><TimeDisplay iso={data.verifiedAt} /></NoteRow>
                )}
                {data.maintainerName && <NoteRow label="维 护">{data.maintainerName}</NoteRow>}
                {data.visibility && data.visibility !== 'PUBLIC' && (
                  <NoteRow label="可 见">
                    {data.visibility === 'AUTHENTICATED'
                      ? '需登录'
                      : data.visibility === 'MEMBER_ONLY'
                        ? '仅成员'
                        : data.visibility}
                  </NoteRow>
                )}
                {data.degraded && (
                  <p className="mt-2 text-[11.5px] text-ochre">内容可能已过时</p>
                )}
              </div>

              <div>
                <p className="mb-2 text-[11px] font-medium tracking-[0.18em] text-text-secondary">本 页</p>
                <ul className="space-y-2 text-[12px]">
                  {data.commandEntries.length > 0 && (
                    <li>
                      <a href="#指令速查" className="text-text-secondary transition-colors hover:text-ochre">指令速查</a>
                    </li>
                  )}
                  <li>
                    <a href="#guide-feedback" className="text-text-secondary transition-colors hover:text-ochre">提个修正建议</a>
                  </li>
                </ul>
              </div>

              {data.tags?.length ? (
                <div>
                  <p className="mb-2 text-[11px] font-medium tracking-[0.18em] text-text-secondary">标 签</p>
                  <div className="flex flex-wrap gap-1.5">
                    {data.tags.map((tag) => (
                      <span key={tag} className="border border-rim px-1.5 py-0.5 text-[10px] text-text-muted">
                        {tag}
                      </span>
                    ))}
                  </div>
                </div>
              ) : null}

              <div className="border-t border-rim/70 pt-3">
                <p className="text-[11px] leading-relaxed text-text-muted">
                  正文改动要走版本审核，只有管理员能编辑。有错就在页脚提一句。
                </p>
              </div>
            </div>
          </aside>
        </div>
        )}
      </div>

      {/* 交流入口放正文最底部：读完整篇指南的人，才是真卡住了的人 */}
      <GuideChannelsCard />
    </PageLayout>
  )
}
