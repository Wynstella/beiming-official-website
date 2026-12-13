/**
 * 指南页底部的「交流入口」卡片（2026-12-14）。
 *
 * 数据来自 `GET /api/v1/guides/external-channels`（实调 200）：
 * 每个渠道有 type（QQ_GROUP / OOPZ / DISCORD…）、entryUrl、purpose、rules、joinCondition、entryHint。
 *
 * 三条约束：
 * 1. 只显示 `visibility=PUBLIC` 且 `status=ENABLED` 的——归档/停用的渠道不该出现在公开页。
 * 2. 接口挂了整块**不渲染**，不留一个空壳卡片：指南正文还能看，页脚少一块不碍事。
 * 3. 不硬编码群号。群号是管理员在后台维护的数据，前端只照实渲染；没有 entryUrl 就只显示文字提示。
 */
import { useEffect, useState } from 'react'
import { ExternalLink, MessagesSquare } from 'lucide-react'
import { getExternalChannels } from '../../api/modules/public'

interface Channel {
  channelId?: string
  slug?: string
  name?: string
  type?: string
  purpose?: string
  entryUrl?: string
  entryHint?: string
  joinCondition?: string
  rules?: string[]
  status?: string
  visibility?: string
  sortOrder?: number
}

const TYPE_LABEL: Record<string, string> = {
  QQ_GROUP: 'QQ 群',
  OOPZ: 'Oopz',
  DISCORD: 'Discord',
  KOOK: 'KOOK',
  TEAMSPEAK: 'TeamSpeak',
  OTHER: '其他',
}

export function GuideChannelsCard() {
  const [channels, setChannels] = useState<Channel[]>([])
  /** 取失败要吭声。静默不渲染等于告诉玩家「这个项目没有交流群」，那是撒谎。 */
  const [failed, setFailed] = useState(false)

  useEffect(() => {
    let alive = true
    getExternalChannels()
      .then((raw) => {
        if (!alive) return
        const items = ((raw as { items?: Channel[] })?.items ?? []) as Channel[]
        setChannels(
          items
            .filter((c) => (c.visibility ?? 'PUBLIC') === 'PUBLIC' && (c.status ?? 'ENABLED') === 'ENABLED')
            .sort((a, b) => (a.sortOrder ?? 0) - (b.sortOrder ?? 0)),
        )
      })
      .catch(() => {
        if (alive) {
          setChannels([])
          setFailed(true)
        }
      })
    return () => {
      alive = false
    }
  }, [])

  // 真的一个渠道都没登记：不占版面（这种「本来就没有」和「取不到」要分开处理）
  if (channels.length === 0 && !failed) return null

  return (
    <section className="mt-10 border-t border-rim pt-6">
      <h2 className="mb-1 flex items-center gap-2 font-display text-sm text-ochre">
        <MessagesSquare size={15} /> 有疑问？来群里问
      </h2>
      <p className="mb-4 text-[12px] text-text-muted">
        指南写得再细也总会有没覆盖到的，直接开口问最快。
      </p>

      {failed && channels.length === 0 && (
        <p role="status" className="text-[12.5px] text-text-faint">
          交流入口暂时取不到，稍后刷新看看。
        </p>
      )}

      <div className="grid gap-3 sm:grid-cols-2">
        {channels.map((channel) => {
          const key = channel.channelId ?? channel.slug ?? channel.name ?? ''
          const label = TYPE_LABEL[channel.type ?? ''] ?? channel.type ?? '交流入口'
          return (
            <div key={key} className="panel-ink flex flex-col p-4">
              <div className="flex items-baseline justify-between gap-2">
                <span className="text-[14px] font-medium text-text-primary">{channel.name}</span>
                <span className="shrink-0 rounded border border-rim px-1.5 py-0.5 text-[10.5px] text-text-faint">
                  {label}
                </span>
              </div>

              {channel.purpose && (
                <p className="mt-1 text-[12px] leading-relaxed text-text-muted">{channel.purpose}</p>
              )}

              <dl className="mt-2 space-y-1 text-[11.5px] text-text-faint">
                {channel.entryHint && (
                  <div className="flex gap-1.5">
                    <dt className="shrink-0">怎么进</dt>
                    <dd className="text-text-muted">{channel.entryHint}</dd>
                  </div>
                )}
                {channel.joinCondition && (
                  <div className="flex gap-1.5">
                    <dt className="shrink-0">前提</dt>
                    <dd className="text-text-muted">{channel.joinCondition}</dd>
                  </div>
                )}
                {channel.rules && channel.rules.length > 0 && (
                  <div className="flex gap-1.5">
                    <dt className="shrink-0">群规</dt>
                    <dd className="text-text-muted">{channel.rules.join(' · ')}</dd>
                  </div>
                )}
              </dl>

              {channel.entryUrl && (
                <a
                  href={channel.entryUrl}
                  target="_blank"
                  rel="noreferrer noopener"
                  className="mt-3 inline-flex items-center gap-1 self-start text-[12.5px] text-indigo underline-offset-2 hover:underline"
                >
                  进去看看 <ExternalLink size={12} />
                </a>
              )}
            </div>
          )
        })}
      </div>
    </section>
  )
}
