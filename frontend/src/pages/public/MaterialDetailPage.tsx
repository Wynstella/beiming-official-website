/**
 * 素材详情 — 单份素材的大图/附件、说明、授权信息
 *
 * 后端接口一直是好的（`GET /materials/{materialId}` 与 `/by-slug/{slug}` 都通），
 * 缺的只是这一层界面：列表页的卡片之前是死的，点了没地方去。
 *
 * 字段口径：`publicAssetUrl` 是后端给的直链，前端不再拼路径；
 * 详情独有的是 `description` / `assets[]` / `license`，列表项没有。
 */
import { useEffect } from 'react'
import { Link, useParams } from 'react-router-dom'
import { ArrowLeft, Download, ExternalLink, FileText } from 'lucide-react'
import { PageLayout } from '../../components/layout/PageLayout'
import { LoadingState } from '../../components/feedback/LoadingState'
import { EmptyState } from '../../components/feedback/EmptyState'
import { ErrorState } from '../../components/feedback/ErrorState'
import { Seal } from '../../components/common/Seal'
import { InkStroke } from '../../components/common/InkStroke'
import { useRequest } from '../../hooks/useRequest'
import { getMaterialDetail } from '../../api/modules/public'
import { describeApiError } from '../../api/errorMessages'
import type { MaterialDetail } from '../../types/domain'

const KIND_LABEL: Record<string, string> = {
  IMAGE: '图片',
  VIDEO: '视频',
  BUILD_SCREENSHOT: '建筑截图',
  PROJECT_RECORD: '项目记录',
  EVENT_MEMORY: '活动留影',
  DOCUMENT_ATTACHMENT: '文档附件',
  OTHER: '其他',
}

const LICENSE_LABEL: Record<string, string> = {
  ORIGINAL: '原创',
  CC_BY: 'CC BY（署名）',
  CC_BY_SA: 'CC BY-SA（署名-相同方式共享）',
  CC_BY_NC: 'CC BY-NC（署名-非商业）',
  PUBLIC_DOMAIN: '公有领域',
  OTHER: '其他授权',
}

function formatSize(bytes?: number): string {
  if (typeof bytes !== 'number' || bytes <= 0) return ''
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(0)} KB`
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`
}

function isImage(mime?: string, name?: string): boolean {
  if (mime?.startsWith('image/')) return true
  return /\.(png|jpe?g|gif|webp|avif|svg)$/i.test(name ?? '')
}

function isVideo(mime?: string, name?: string): boolean {
  if (mime?.startsWith('video/')) return true
  return /\.(mp4|webm|mov|m4v)$/i.test(name ?? '')
}

export function MaterialDetailPage() {
  const { materialId } = useParams<{ materialId: string }>()
  const { data, loading, error, run } = useRequest<MaterialDetail>()

  useEffect(() => {
    if (!materialId) return
    run(() => getMaterialDetail(materialId))
  }, [run, materialId])

  const back = (
    <Link to="/materials" className="text-xs text-ochre hover:text-indigo inline-flex items-center gap-1">
      <ArrowLeft size={13} />
      返回素材精选
    </Link>
  )

  if (!materialId) {
    return (
      <PageLayout variant="public">
        <EmptyState title="没有指定素材" text="请从素材列表点进来。" action={back} />
      </PageLayout>
    )
  }

  if (loading) {
    return (
      <PageLayout variant="public">
        <LoadingState />
      </PageLayout>
    )
  }

  if (error) {
    return (
      <PageLayout variant="public">
        <ErrorState
          message={
            error.code < 0 ? '网络异常，请检查连接后重试' : describeApiError(error.code, error.message)
          }
          onRetry={() => run(() => getMaterialDetail(materialId))}
        />
        <div className="mt-4">{back}</div>
      </PageLayout>
    )
  }

  if (!data) return null

  const primary = data.assets.find((a) => isImage(a.mimeType, a.displayName)) ?? data.assets[0]

  return (
    <PageLayout variant="public">
      <div className="mb-3">{back}</div>

      <div className="flex items-start justify-between gap-4 flex-wrap mb-2">
        <h1 className="font-display text-2xl text-indigo flex items-center gap-2">
          <Seal text="素" />
          {data.title || '未命名素材'}
        </h1>
        {data.featured && <span className="text-xs text-ochre mt-2">★ 精选</span>}
      </div>
      <InkStroke className="mb-6" />

      <div className="grid grid-cols-1 lg:grid-cols-[minmax(0,1fr)_260px] gap-6 items-start">
        <div className="min-w-0">
          {primary?.publicAssetUrl ? (
            isVideo(primary.mimeType, primary.displayName) ? (
              <video
                src={primary.publicAssetUrl}
                controls
                className="w-full border border-rim bg-surface-light"
              />
            ) : (
              <img
                src={primary.publicAssetUrl}
                alt={data.title}
                className="w-full border border-rim bg-surface-light object-contain"
              />
            )
          ) : (
            <div className="w-full aspect-video bg-surface-light border border-rim flex items-center justify-center">
              <span className="font-display text-4xl text-indigo/50">
                {data.title.trim().charAt(0) || '素'}
              </span>
            </div>
          )}

          {data.description && (
            <section className="mt-6">
              <h2 className="font-display text-lg text-ochre mb-2">说明</h2>
              <p className="text-sm text-text-secondary leading-relaxed whitespace-pre-line">
                {data.description}
              </p>
            </section>
          )}

          {data.assets.length > 1 && (
            <section className="mt-6">
              <h2 className="font-display text-lg text-ochre mb-2">
                附件（{data.assets.length}）
              </h2>
              <ul className="space-y-1.5">
                {data.assets.map((asset) => (
                  <li
                    key={asset.assetId}
                    className="flex items-center gap-2 text-xs text-text-secondary border border-rim bg-surface px-2.5 py-1.5"
                  >
                    <FileText size={13} className="text-indigo shrink-0" />
                    <span className="truncate flex-1">{asset.displayName || asset.assetId}</span>
                    {formatSize(asset.fileSizeBytes) && (
                      <span className="text-text-muted shrink-0">{formatSize(asset.fileSizeBytes)}</span>
                    )}
                    {asset.publicAssetUrl && (
                      <a
                        href={asset.publicAssetUrl}
                        target="_blank"
                        rel="noreferrer"
                        className="text-ochre hover:text-indigo shrink-0"
                        aria-label={`打开附件 ${asset.displayName}`}
                      >
                        <Download size={13} />
                      </a>
                    )}
                  </li>
                ))}
              </ul>
            </section>
          )}
        </div>

        <aside className="space-y-3">
          <div className="panel-ink p-3 space-y-2 text-xs">
            <Row label="作者" value={data.authorName || '—'} />
            <Row label="类型" value={KIND_LABEL[data.kind ?? ''] ?? data.kind ?? '—'} />
            <Row label="分类" value={data.category || '—'} />
            {data.publishedAt && <Row label="发布" value={data.publishedAt.slice(0, 10)} />}
            {data.visibleUntil && <Row label="可见至" value={data.visibleUntil.slice(0, 10)} />}
          </div>

          {data.license && (
            <div className="panel-ink p-3 space-y-2 text-xs">
              <p className="text-ochre font-display">授权</p>
              <Row
                label="协议"
                value={LICENSE_LABEL[data.license.licenseType ?? ''] ?? data.license.licenseType ?? '—'}
              />
              {data.license.creditText && <Row label="署名" value={data.license.creditText} />}
              <Row label="可改编" value={data.license.allowDerivativeUse ? '是' : '否'} />
              {data.license.sourceUrl && (
                <a
                  href={data.license.sourceUrl}
                  target="_blank"
                  rel="noreferrer"
                  className="text-ochre hover:text-indigo inline-flex items-center gap-1"
                >
                  原始出处 <ExternalLink size={11} />
                </a>
              )}
            </div>
          )}

          {data.tags && data.tags.length > 0 && (
            <div className="flex flex-wrap gap-1.5">
              {data.tags.map((tag) => (
                <span key={tag} className="text-[10px] px-1.5 py-0.5 border border-rim text-text-muted">
                  {tag}
                </span>
              ))}
            </div>
          )}
        </aside>
      </div>
    </PageLayout>
  )
}

function Row({ label, value }: { label: string; value: string }) {
  return (
    <div className="flex items-start justify-between gap-2">
      <span className="text-text-muted shrink-0">{label}</span>
      <span className="text-text-primary text-right break-all">{value}</span>
    </div>
  )
}
