/**
 * 素材精选 — 精选条 + 全部公开素材
 *
 * 后端 `GET /materials` 返回的封面在 `coverAsset.publicAssetUrl`、作者在 `author.displayName`，
 * 已由 api/modules/public.ts 的 `mapMaterial` 归一。精选条走 `GET /materials/featured`
 * （返回 `{ items }`，没有 total），失败时静默降级，不影响主列表。
 */
import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { Search } from 'lucide-react'
import { PageLayout } from '../../components/layout/PageLayout'
import { LoadingState } from '../../components/feedback/LoadingState'
import { EmptyState } from '../../components/feedback/EmptyState'
import { ErrorState } from '../../components/feedback/ErrorState'
import { Pagination } from '../../components/data-display/Pagination'
import { Seal } from '../../components/common/Seal'
import { InkStroke } from '../../components/common/InkStroke'
import { useRequest } from '../../hooks/useRequest'
import { usePagination } from '../../hooks/usePagination'
import { getFeaturedMaterials, getMaterialCategories, getMaterials } from '../../api/modules/public'
import { describeApiError } from '../../api/errorMessages'
import type { MaterialSummary } from '../../types/domain'
import type { PageResult } from '../../types/api'
import { leadSentence } from '../../lib/leadText'

const KIND_OPTIONS = [
  { value: '', label: '全部类型' },
  { value: 'IMAGE', label: '图片' },
  { value: 'VIDEO', label: '视频' },
  { value: 'BUILD_SCREENSHOT', label: '建筑截图' },
  { value: 'PROJECT_RECORD', label: '项目记录' },
  { value: 'EVENT_MEMORY', label: '活动留影' },
  { value: 'DOCUMENT_ATTACHMENT', label: '文档附件' },
  { value: 'OTHER', label: '其他' },
] as const

const KIND_LABEL: Record<string, string> = Object.fromEntries(
  KIND_OPTIONS.filter((option) => option.value).map((option) => [option.value, option.label]),
)

function Cover({ material, className }: { material: MaterialSummary; className?: string }) {
  const [broken, setBroken] = useState(false)
  if (!material.coverUrl || broken) {
    return (
      <div
        className={`${className ?? ''} bg-surface-light border border-rim flex items-center justify-center`}
      >
        <span className="font-display text-2xl text-indigo/60">
          {material.title.trim().charAt(0) || '素'}
        </span>
      </div>
    )
  }
  return (
    <img
      src={material.coverUrl}
      alt={material.title}
      loading="lazy"
      className={`${className ?? ''} object-cover`}
      onError={() => setBroken(true)}
    />
  )
}

function MetaLine({ material }: { material: MaterialSummary }) {
  return (
    <div className="flex items-center gap-2 text-[10px] text-text-muted flex-wrap">
      {material.kind && (
        <span className="px-1.5 py-0.5 border border-rim text-ochre">
          {KIND_LABEL[material.kind] ?? material.kind}
        </span>
      )}
      {material.category && <span>{material.category}</span>}
      {material.licenseType && <span>· {material.licenseType}</span>}
    </div>
  )
}

export function MaterialListPage() {
  const [draft, setDraft] = useState('')
  const [keyword, setKeyword] = useState('')
  const [kind, setKind] = useState('')
  const [categoryId, setCategoryId] = useState('')
  const [categories, setCategories] = useState<{ categoryId: string; name: string }[]>([])
  const { page, pageSize, goTo, reset } = usePagination({ defaultPageSize: 12 })
  const { data, loading, error, run } = useRequest<PageResult<MaterialSummary>>()
  const { data: featured, run: runFeatured } = useRequest<MaterialSummary[]>()

  useEffect(() => {
    getMaterialCategories()
      .then(setCategories)
      .catch(() => setCategories([]))
    runFeatured(() => getFeaturedMaterials())
  }, [runFeatured])

  useEffect(() => {
    run(() =>
      getMaterials({
        page,
        pageSize,
        keyword: keyword || undefined,
        kind: kind || undefined,
        categoryId: categoryId || undefined,
      }),
    )
  }, [run, page, pageSize, keyword, kind, categoryId])

  const submitSearch = (event: React.FormEvent) => {
    event.preventDefault()
    const next = draft.trim()
    if (next === keyword) return
    setKeyword(next)
    reset()
  }

  const clearFilters = () => {
    setDraft('')
    setKeyword('')
    setKind('')
    setCategoryId('')
    reset()
  }

  const filtered = Boolean(keyword || kind || categoryId)
  const featuredShown = (featured ?? []).filter(
    (material, index, all) => all.findIndex((m) => m.materialId === material.materialId) === index,
  )

  return (
    <PageLayout variant="public">
      <div className="flex items-start justify-between gap-4 flex-wrap mb-2">
        <h1 className="font-display text-2xl text-indigo flex items-center gap-2">
          <Seal text="素" />
          素材精选
        </h1>
        {data && <span className="text-xs text-text-muted mt-2">共 {data.total} 份公开素材</span>}
      </div>
      <InkStroke className="mb-6" />

      {featuredShown.length > 0 && (
        <section className="mb-8">
          <h2 className="font-display text-lg text-ochre mb-3">精选</h2>
          <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-3">
            {featuredShown.slice(0, 3).map((material) => (
              <Link
                key={material.materialId}
                to={`/materials/${material.materialId}`}
                className="panel-ink overflow-hidden block hover:border-indigo transition-colors"
              >
                <Cover material={material} className="w-full aspect-video" />
                <div className="p-3">
                  <p className="text-sm text-text-primary truncate">{material.title}</p>
                  <p className="text-xs text-text-muted mt-0.5 truncate">{material.authorName}</p>
                  <div className="mt-2">
                    <MetaLine material={material} />
                  </div>
                </div>
              </Link>
            ))}
          </div>
        </section>
      )}

      <div className="flex flex-wrap items-center gap-2 mb-4">
        <form onSubmit={submitSearch} role="search" className="flex gap-2">
          <input
            type="search"
            value={draft}
            onChange={(e) => setDraft(e.target.value)}
            placeholder="搜索素材标题"
            aria-label="搜索素材"
            className="bg-surface border border-rim text-text-primary px-3 py-1.5 text-sm w-52
              placeholder:text-text-muted focus:border-indigo outline-none"
          />
          <button type="submit" className="btn-ink text-xs px-3 py-1.5 flex items-center gap-1">
            <Search size={13} />
            搜索
          </button>
        </form>
        <select
          value={kind}
          onChange={(e) => {
            setKind(e.target.value)
            reset()
          }}
          aria-label="按类型筛选"
          className="bg-surface border border-rim text-text-primary px-2 py-1.5 text-xs outline-none focus:border-indigo"
        >
          {KIND_OPTIONS.map((option) => (
            <option key={option.value || 'all'} value={option.value}>
              {option.label}
            </option>
          ))}
        </select>
        <select
          value={categoryId}
          onChange={(e) => {
            setCategoryId(e.target.value)
            reset()
          }}
          aria-label="按分类筛选"
          className="bg-surface border border-rim text-text-primary px-2 py-1.5 text-xs outline-none focus:border-indigo"
        >
          <option value="">全部分类</option>
          {categories.map((category) => (
            <option key={category.categoryId} value={category.categoryId}>
              {category.name}
            </option>
          ))}
        </select>
        {filtered && (
          <button onClick={clearFilters} className="text-xs text-ochre hover:text-indigo">
            清除筛选
          </button>
        )}
      </div>

      {loading && <LoadingState />}

      {!loading && error && (
        <ErrorState
          message={
            error.code < 0
              ? '网络异常，请检查连接后重试'
              : describeApiError(error.code, error.message)
          }
          onRetry={() =>
            run(() =>
              getMaterials({
                page,
                pageSize,
                keyword: keyword || undefined,
                kind: kind || undefined,
                categoryId: categoryId || undefined,
              }),
            )
          }
        />
      )}

      {!loading && !error && !data?.items.length && (
        <EmptyState
          title={filtered ? '没有匹配的素材' : '还没有公开素材'}
          text={
            filtered
              ? '换个关键词或类型再试，也可以清除筛选查看全部。'
              : '玩家投稿的图片、视频与建筑截图通过审核后，会出现在这里。'
          }
          action={
            filtered ? (
              <button onClick={clearFilters} className="btn-ink-ghost text-xs px-3 py-1">
                清除筛选
              </button>
            ) : null
          }
        />
      )}

      {!loading && !error && data && data.items.length > 0 && (
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4 gap-3">
          {data.items.map((material) => (
            <Link
              key={material.materialId}
              to={`/materials/${material.materialId}`}
              className="panel-ink overflow-hidden block hover:border-indigo transition-colors"
            >
              <Cover material={material} className="w-full aspect-video" />
              <div className="p-3">
                <div className="flex items-start justify-between gap-2">
                  <p className="text-sm text-text-primary truncate">{material.title}</p>
                  {material.featured && <span className="text-[10px] text-ochre shrink-0">★ 精选</span>}
                </div>
                <p className="text-xs text-text-muted mt-0.5 truncate">{material.authorName}</p>
                {material.summary && (
                  <p className="text-xs text-text-muted mt-1">{leadSentence(material.summary)}</p>
                )}
                <div className="mt-2">
                  <MetaLine material={material} />
                </div>
              </div>
            </Link>
          ))}
        </div>
      )}

      {!loading && !error && data && data.total > pageSize && (
        <Pagination page={page} pageSize={pageSize} total={data.total} onChange={goTo} />
      )}
    </PageLayout>
  )
}
