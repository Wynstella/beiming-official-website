/**
 * 运维扩展 — 六张模块卡。只读：健康、版本、存储模式、缺口数与关键计数。
 */

import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { PageLayout } from '../../../components/layout/PageLayout'
import { Seal } from '../../../components/common/Seal'
import { InkStroke } from '../../../components/common/InkStroke'
import { get } from '../../../api/client'
import { EXTENSION_MODULES } from './registry'

type CardState = {
  key: string
  health?: { service?: string; status?: string; version?: string }
  summary?: Record<string, unknown>
  error?: string
}

function countEntries(summary: Record<string, unknown>): [string, number][] {
  return Object.entries(summary)
    .filter(([, value]) => typeof value === 'number')
    .slice(0, 4) as [string, number][]
}

export function ExtensionsPage() {
  const [cards, setCards] = useState<CardState[]>(EXTENSION_MODULES.map((item) => ({ key: item.key })))

  useEffect(() => {
    let cancelled = false
    Promise.all(EXTENSION_MODULES.map(async (module): Promise<CardState> => {
      try {
        const health = await get<{ service?: string; status?: string; version?: string }>(`${module.base}/health`)
        let summary: Record<string, unknown> | undefined
        try {
          summary = await get<Record<string, unknown>>(`${module.base}${module.summaryPath}`)
        } catch {
          summary = undefined
        }
        return { key: module.key, health: health as CardState['health'], summary }
      } catch (error) {
        return { key: module.key, error: error instanceof Error ? error.message : '读取失败' }
      }
    })).then((result) => {
      if (!cancelled) setCards(result)
    })
    return () => { cancelled = true }
  }, [])

  return (
    <PageLayout variant="ops">
      <div className="mb-6">
        <div className="flex items-center gap-3 mb-2">
          <Seal text="扩" />
          <h1 className="font-display text-2xl text-indigo">运维扩展</h1>
        </div>
        <InkStroke />
        <p className="text-xs text-text-muted mt-2">
          六个扩展模块共用一套骨架。当前只读：列表与详情可用，启停/归档等写操作还没接。
        </p>
      </div>

      <div className="grid gap-4 md:grid-cols-2 xl:grid-cols-3">
        {EXTENSION_MODULES.map((module) => {
          const card = cards.find((item) => item.key === module.key)
          return (
            <Link key={module.key} to={`/ops/extensions/${module.key}`} className="panel-ink p-4 block hover:border-indigo/40">
              <div className="flex items-baseline justify-between mb-1">
                <h2 className="font-display text-base text-indigo">{module.name}</h2>
                {card?.health?.status && (
                  <span className={`text-xs ${card.health.status === 'READY' ? 'text-jade' : 'text-cinnabar'}`}>{card.health.status}</span>
                )}
              </div>
              <p className="text-xs text-text-muted mb-2">{module.description}</p>

              {card?.error && <p className="text-xs text-cinnabar">读取失败：{card.error}</p>}
              {!card?.error && !card?.health && <p className="text-xs text-text-muted">读取中…</p>}

              {card?.health && (
                <p className="text-xs text-text-secondary">版本 {card.health.version ?? '—'}</p>
              )}
              {card?.summary && (
                <>
                  <p className="text-xs text-text-muted mt-1">存储 {String(card.summary.storageMode ?? '—')}</p>
                  <div className="flex flex-wrap gap-2 mt-2">
                    {countEntries(card.summary).map(([key, value]) => (
                      <span key={key} className="px-2 py-0.5 text-xs border border-ink-600/40 rounded-sm text-text-secondary">
                        {key} {value}
                      </span>
                    ))}
                  </div>
                  {Array.isArray(card.summary.gaps) && card.summary.gaps.length > 0 && (
                    <p className="text-xs text-ochre mt-2">缺口 {card.summary.gaps.length} 项</p>
                  )}
                </>
              )}
            </Link>
          )
        })}
      </div>
    </PageLayout>
  )
}
