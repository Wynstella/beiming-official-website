/**
 * 「我的投稿」抽屉 —— 指南页右侧，用户看自己的稿都到哪一步了。
 *
 * 为什么要有这一层：投稿抽屉一直只有 create，用户存了草稿就再也摸不到它
 * （后端 `/guides/me/articles` 的列表和 PATCH 一直是通的，只是没入口）。
 * 投出去的稿在审核里被驳回，人也只能干等通知，改不了。
 *
 * 状态机跟后端一致：草稿 / 需修改 / 已驳回 这三种自己能改也能提交，
 * 待审核之后就只能等管理员 —— 这里不给任何越权的按钮。
 *
 * 编辑时直接把列表换成 GuideSubmitDrawer（它自带抽屉壳），
 * 不用两个侧栏叠着 —— 叠起来宽度要算两遍，焦点也会飘。
 */
import { useCallback, useEffect, useState } from 'react'
import { SideDrawer } from '../common/SideDrawer'
import { GuideSubmitDrawer, type EditableGuide } from './GuideSubmitDrawer'
import { listMyGuides, submitMyGuide } from '../../api/modules/guideAdmin'
import type { AdminGuideArticle } from '../../api/modules/guideAdmin'

interface Props {
  onClose: () => void
  /** 提示语回给页面（页面有统一的 submitNotice 条） */
  onNotice: (message: string) => void
}

/** 后端状态 → 人话 + 能不能自己动 */
const STATUS_VIEW: Record<string, { label: string; tone: string; editable: boolean }> = {
  DRAFT: { label: '草稿', tone: 'text-text-muted', editable: true },
  PENDING_REVIEW: { label: '待审核', tone: 'text-ochre', editable: false },
  NEEDS_CHANGES: { label: '需修改', tone: 'text-oxblood', editable: true },
  REJECTED: { label: '已驳回', tone: 'text-oxblood', editable: true },
  APPROVED: { label: '已通过', tone: 'text-jade', editable: false },
  PUBLISHED: { label: '已发布', tone: 'text-jade', editable: false },
  OFFLINE: { label: '已下线', tone: 'text-text-muted', editable: false },
  ARCHIVED: { label: '已归档', tone: 'text-text-muted', editable: false },
}

function viewOf(status: string) {
  return STATUS_VIEW[status] ?? { label: status, tone: 'text-text-muted', editable: false }
}

function whenText(value?: string | null) {
  if (!value) return ''
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return ''
  return `${date.getMonth() + 1} 月 ${date.getDate()} 日`
}

export function MyGuidesDrawer({ onClose, onNotice }: Props) {
  const [items, setItems] = useState<AdminGuideArticle[]>([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [editing, setEditing] = useState<EditableGuide | null>(null)
  const [busyId, setBusyId] = useState<string | null>(null)

  const load = useCallback(async () => {
    setLoading(true)
    setError(null)
    try {
      const payload = await listMyGuides()
      setItems(payload.items ?? [])
    } catch (err) {
      const message =
        err && typeof err === 'object' && 'message' in err
          ? String((err as { message?: unknown }).message ?? '读不到投稿')
          : '读不到投稿'
      setError(message)
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    void load()
  }, [load])

  const submitOne = async (article: AdminGuideArticle) => {
    setBusyId(article.guideId)
    setError(null)
    try {
      await submitMyGuide(article.guideId, '从「我的投稿」重新提交')
      onNotice(`《${article.title}》已重新提交审核`)
      await load()
    } catch (err) {
      const message =
        err && typeof err === 'object' && 'message' in err
          ? String((err as { message?: unknown }).message ?? '提交失败')
          : '提交失败'
      setError(message)
    } finally {
      setBusyId(null)
    }
  }

  if (editing) {
    return (
      <GuideSubmitDrawer
        article={editing}
        onClose={() => setEditing(null)}
        onDone={(message) => {
          setEditing(null)
          onNotice(message)
          void load()
        }}
      />
    )
  }

  return (
    <SideDrawer
      title="我的投稿"
      description="草稿和被退回的稿子可以在这里接着改，改完重新提交审核。"
      onClose={onClose}
    >
      {error && <p className="mb-3 text-[12.5px] text-oxblood">{error}</p>}

      {loading ? (
        <p className="py-8 text-center text-[13px] text-text-muted">读取中…</p>
      ) : items.length === 0 ? (
        <div className="py-10 text-center">
          <p className="text-[13px] text-text-muted">还没有投过稿。</p>
          <p className="mt-1 text-[12px] text-text-muted">回到指南页点「写指南」就行。</p>
        </div>
      ) : (
        <ul className="space-y-2">
          {items.map((article) => {
            const view = viewOf(article.status)
            return (
              <li
                key={article.guideId}
                className="rounded-sm border border-rim px-3.5 py-3"
              >
                <div className="flex items-start justify-between gap-3">
                  <span className="min-w-0 flex-1 truncate text-[13.5px] leading-snug text-text">
                    {article.title}
                  </span>
                  {/* 状态做成胶囊：和标题同一行时，纯文字容易被当成标题的一部分 */}
                  <span
                    className={`shrink-0 rounded-full border border-rim px-2 py-0.5 text-[11px] leading-none ${view.tone}`}
                  >
                    {view.label}
                  </span>
                </div>
                <div className="mt-2 flex items-center justify-between gap-3">
                  <span className="text-[11px] text-text-muted">
                    {article.category?.name ? `${article.category.name} · ` : ''}
                    {whenText(article.updatedAt)}
                  </span>
                  {view.editable && (
                    <span className="flex shrink-0 gap-2">
                      <button
                        type="button"
                        className="text-[11.5px] text-text-muted hover:text-text"
                        onClick={() =>
                          setEditing({
                            guideId: article.guideId,
                            title: article.title,
                            body: article.body ?? '',
                            summary: article.summary ?? '',
                            type: article.type,
                            // `/me/articles` 不返回顶层 categoryId，只给 category.categoryId；
                            // 只读 article.categoryId 会变成 undefined，编辑抽屉回退到第一个分类，
                            // 一保存就把章节悄悄改掉了。
                            categoryId: article.categoryId ?? article.category?.categoryId ?? undefined,
                            status: article.status,
                          })
                        }
                      >
                        修改
                      </button>
                      <button
                        type="button"
                        className="text-[11.5px] text-ochre hover:text-text disabled:opacity-50"
                        disabled={busyId === article.guideId}
                        onClick={() => void submitOne(article)}
                      >
                        提交审核
                      </button>
                    </span>
                  )}
                </div>
              </li>
            )
          })}
        </ul>
      )}
      {/* 只有一两条时下面空一大片，给个终点，别让人以为还在加载 */}
      {!loading && items.length > 0 && (
        <p className="pt-4 text-center text-[11.5px] text-text-muted">没有更多了</p>
      )}
    </SideDrawer>
  )
}
