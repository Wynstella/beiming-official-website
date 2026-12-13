/**
 * 在线地图 — 世界切页 + 图层开关 + marker/region 俯视图 + 嵌入地址
 *
 * 数据来源（2026-12-14 实调全 200）：
 *   GET /online-map/providers | worlds | layers | markers | regions
 * 注意别用 `GET /online-map/overview`：那条走前缀裸路径，会掉进网关兜底转发返回 502/46210。
 *
 * 没有真实瓦片服务（`/admin/ops/summary` 一直报 REAL_TILE_PROXY_FORBIDDEN），
 * 所以这里按世界 bounds 画一张俯视平面图：region 画多边形、marker 画点，
 * 比例和方位是真的，只是没有贴图。别假装它是完整地图。
 */
import { useEffect, useMemo, useState } from 'react'
import { assertShape } from '../../api/assertShape'
import { Compass, Layers, MapPin } from 'lucide-react'
import { PageLayout } from '../../components/layout/PageLayout'
import { LoadingState } from '../../components/feedback/LoadingState'
import { EmptyState } from '../../components/feedback/EmptyState'
import { ErrorState } from '../../components/feedback/ErrorState'
import { Seal } from '../../components/common/Seal'
import { InkStroke } from '../../components/common/InkStroke'
import {
  getMapLayers,
  getMapMarkers,
  getMapProviders,
  getMapRegions,
  getMapWorlds,
  type MapLayer,
  type MapMarker,
  type MapProvider,
  type MapRegion,
  type MapWorld,
} from '../../api/modules/public'

const DIMENSION_LABEL: Record<string, string> = {
  OVERWORLD: '主世界',
  NETHER: '下界',
  END: '末地',
  CUSTOM: '自定义',
}

/** 世界画布：把 world 坐标等比投到 viewBox，留 8% 边距免得图形贴边被裁。 */
const VB = 1000
const PAD = 80
const SPAN = VB - PAD * 2

function project(x: number, z: number, bounds: MapWorld['bounds']) {
  const minX = bounds?.minX ?? -1000
  const maxX = bounds?.maxX ?? 1000
  const minZ = bounds?.minZ ?? -1000
  const maxZ = bounds?.maxZ ?? 1000
  const w = maxX - minX || 1
  const h = maxZ - minZ || 1
  // Z 轴朝下屏幕外，直接映射即可；不翻转，避免把南北搞反
  return {
    cx: PAD + ((x - minX) / w) * SPAN,
    cy: PAD + ((z - minZ) / h) * SPAN,
  }
}

export function OnlineMapPage() {
  const [providers, setProviders] = useState<MapProvider[]>([])
  const [worlds, setWorlds] = useState<MapWorld[]>([])
  const [layers, setLayers] = useState<MapLayer[]>([])
  const [markers, setMarkers] = useState<MapMarker[]>([])
  const [regions, setRegions] = useState<MapRegion[]>([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [activeWorldId, setActiveWorldId] = useState('')
  const [hiddenLayers, setHiddenLayers] = useState<Set<string>>(() => new Set())
  const [hovered, setHovered] = useState<string>('')
  /** 哪几路没取到。部分成功时必须显式告诉用户，别把报错装成「0 个地标」。 */
  const [failedSources, setFailedSources] = useState<string[]>([])

  useEffect(() => {
    let alive = true
    setLoading(true)
    setError('')
    // 分开取：任何一条挂了都只影响自己那块，不要把整页拖成错误页
    Promise.allSettled([
      getMapProviders(),
      getMapWorlds(),
      getMapLayers(),
      getMapMarkers(),
      getMapRegions(),
    ])
      .then(([p, w, l, m, r]) => {
        if (!alive) return
        const pick = <T,>(res: PromiseSettledResult<T[]>): T[] =>
          res.status === 'fulfilled' ? res.value : []
        const worldList = pick(w)
        setProviders(pick(p))
        setWorlds(worldList)
        setLayers(pick(l))
        // 字段名读错会静默变成「0 个地标」，别让它伪装成「本来就没有」
        assertShape(pick(m), ['markerId', 'worldId'], 'map/markers')
        setMarkers(pick(m))
        assertShape(pick(r), ['regionId', 'worldId'], 'map/regions')
        setRegions(pick(r))
        // 图层默认可见性照后端给的 defaultVisible，不要一律打开
        const hidden = new Set<string>()
        for (const layer of pick(l)) {
          if (layer.defaultVisible === false) hidden.add(layer.layerId)
        }
        setHiddenLayers(hidden)
        setActiveWorldId((prev) => (prev && worldList.some((x) => x.worldId === prev) ? prev : worldList[0]?.worldId ?? ''))
        // 五条全挂才报错；部分成功照常渲染
        // 部分失败要说出来。静默降级会让「接口 400」看起来像「这里本来就没东西」。
        const labels: Array<[PromiseSettledResult<unknown[]>, string]> = [
          [p, '服务商'], [w, '世界'], [l, '图层'], [m, '地标'], [r, '区域'],
        ]
        setFailedSources(labels.filter(([res]) => res.status === 'rejected').map(([, name]) => name))
        const allFailed = [p, w, l, m, r].every((res) => res.status === 'rejected')
        if (allFailed) setError('地图数据暂时取不到，稍后再来看。')
      })
      .catch(() => {
        if (alive) setError('地图数据暂时取不到，稍后再来看。')
      })
      .finally(() => {
        if (alive) setLoading(false)
      })
    return () => {
      alive = false
    }
  }, [])

  const activeWorld = useMemo(
    () => worlds.find((w) => w.worldId === activeWorldId) ?? worlds[0] ?? null,
    [worlds, activeWorldId],
  )

  /** 当前世界的图层：后端允许按 worldId 过滤，这里本地筛，避免再打一次接口。 */
  const worldLayers = useMemo(
    () => layers.filter((l) => !l.worldId || l.worldId === activeWorld?.worldId),
    [layers, activeWorld],
  )
  const worldMarkers = useMemo(
    () => markers.filter((m) => (!m.worldId || m.worldId === activeWorld?.worldId) && !hiddenLayers.has(m.layerId ?? '')),
    [markers, activeWorld, hiddenLayers],
  )
  const worldRegions = useMemo(
    () => regions.filter((r) => (!r.worldId || r.worldId === activeWorld?.worldId) && !hiddenLayers.has(r.layerId ?? '')),
    [regions, activeWorld, hiddenLayers],
  )
  const activeProvider = useMemo(
    () => providers.find((p) => p.providerId === activeWorld?.providerId) ?? providers[0] ?? null,
    [providers, activeWorld],
  )

  const toggleLayer = (layerId: string) => {
    setHiddenLayers((prev) => {
      const next = new Set(prev)
      if (next.has(layerId)) next.delete(layerId)
      else next.add(layerId)
      return next
    })
  }

  if (loading) {
    return (
      <PageLayout>
        <LoadingState text="正在读取地图数据…" />
      </PageLayout>
    )
  }

  if (error && worlds.length === 0) {
    return (
      <PageLayout>
        <ErrorState message={`地图暂时打不开：${error || '稍后再来看看。'}`} />
      </PageLayout>
    )
  }

  return (
    <PageLayout>
      <header className="mb-8">
        <div className="flex items-center gap-3">
          <Seal text="图" />
          <h1 className="font-display text-2xl text-text-primary">在线地图</h1>
        </div>
        <InkStroke className="my-4" />
        <p className="max-w-2xl text-sm leading-relaxed text-text-muted">
          按世界查看出生点、地标和区域。图是俯视平面图，位置和范围是准的，没有贴图——
          真实地形请点下面的服务商地址。
        </p>
      </header>

      {failedSources.length > 0 && (
        <p
          role="status"
          className="mb-4 rounded-md border border-amber-300/60 bg-amber-50/70 px-3 py-2 text-[12.5px] text-amber-800"
        >
          {failedSources.join('、')}没取到，下面这部分可能是空的，不代表真的没有。稍后刷新再试。
        </p>
      )}

      {worlds.length === 0 ? (
        <EmptyState title="还没有可看的世界" text="管理员把世界和地标登记上来之后，这里就会有内容。" />
      ) : (
        <>
          {/* 世界切页：一个世界一个页签，切页不重新请求 */}
          <div role="tablist" aria-label="世界" className="mb-5 flex flex-wrap gap-2">
            {worlds.map((world) => {
              const active = world.worldId === activeWorld?.worldId
              return (
                <button
                  key={world.worldId}
                  role="tab"
                  aria-selected={active}
                  type="button"
                  onClick={() => setActiveWorldId(world.worldId)}
                  className={`rounded-full border px-3.5 py-1.5 text-[13px] transition-colors ${
                    active
                      ? 'border-indigo bg-indigo text-white'
                      : 'border-rim text-text-muted hover:border-indigo/50 hover:text-indigo'
                  }`}
                >
                  {world.displayName || world.worldName || world.worldId}
                  <span className={`ml-1.5 text-[11px] ${active ? 'text-white/70' : 'text-text-faint'}`}>
                    {DIMENSION_LABEL[world.dimension ?? ''] ?? world.dimension ?? ''}
                  </span>
                </button>
              )
            })}
          </div>

          <div className="grid gap-5 lg:grid-cols-[minmax(0,1fr)_280px]">
            {/* 画布 */}
            <section className="panel-ink p-4">
              <div className="mb-3 flex items-center justify-between">
                <h2 className="flex items-center gap-2 font-display text-sm text-ochre">
                  <Compass size={15} /> {activeWorld?.displayName || activeWorld?.worldName}
                </h2>
                <span className="text-[11px] text-text-faint">
                  {activeWorld?.bounds
                    ? `X ${activeWorld.bounds.minX} ~ ${activeWorld.bounds.maxX} · Z ${activeWorld.bounds.minZ} ~ ${activeWorld.bounds.maxZ}`
                    : '范围未知'}
                </span>
              </div>

              <div className="relative overflow-hidden rounded-md border border-rim bg-surface-light">
                <svg viewBox={`0 0 ${VB} ${VB}`} className="block h-auto w-full" role="img" aria-label="世界俯视图">
                  {/* 网格：每 1/8 一格，纯装饰，不做坐标标注以免读成真实比例尺 */}
                  <defs>
                    <pattern id="mapGrid" width={SPAN / 8} height={SPAN / 8} patternUnits="userSpaceOnUse" x={PAD} y={PAD}>
                      <path
                        d={`M ${SPAN / 8} 0 L 0 0 0 ${SPAN / 8}`}
                        fill="none"
                        stroke="rgba(107,123,133,0.18)"
                        strokeWidth="1"
                      />
                    </pattern>
                  </defs>
                  <rect x={PAD} y={PAD} width={SPAN} height={SPAN} fill="url(#mapGrid)" stroke="rgba(107,123,133,0.35)" />

                  {/* 区域：多边形 */}
                  {worldRegions.map((region) => {
                    const pts = (region.points ?? [])
                      .map((pt) => {
                        const { cx, cy } = project(pt.x, pt.z, activeWorld?.bounds)
                        return `${cx},${cy}`
                      })
                      .join(' ')
                    if (!pts) return null
                    const fill = region.styleSummary?.fill ?? '#2f7d50'
                    return (
                      <polygon
                        key={region.regionId}
                        points={pts}
                        fill={fill}
                        fillOpacity={hovered === region.regionId ? 0.35 : 0.18}
                        stroke={fill}
                        strokeWidth="2"
                        onMouseEnter={() => setHovered(region.regionId)}
                        onMouseLeave={() => setHovered('')}
                      >
                        <title>{region.title ?? region.regionId}</title>
                      </polygon>
                    )
                  })}

                  {/* 地标：圆点 + 名称 */}
                  {worldMarkers.map((marker) => {
                    if (!marker.position) return null
                    const { cx, cy } = project(marker.position.x, marker.position.z, activeWorld?.bounds)
                    const color = marker.styleSummary?.color ?? '#B87333'
                    return (
                      <g
                        key={marker.markerId}
                        onMouseEnter={() => setHovered(marker.markerId)}
                        onMouseLeave={() => setHovered('')}
                      >
                        <circle cx={cx} cy={cy} r={hovered === marker.markerId ? 11 : 8} fill={color} fillOpacity="0.9" stroke="#fff" strokeWidth="2">
                          <title>{marker.title ?? marker.markerId}</title>
                        </circle>
                        <text
                          x={cx}
                          y={cy - 16}
                          textAnchor="middle"
                          className="fill-text-primary"
                          style={{ fontSize: 26, fontWeight: 500 }}
                        >
                          {marker.title ?? ''}
                        </text>
                      </g>
                    )
                  })}
                </svg>
              </div>

              <p className="mt-2 text-[11px] text-text-faint">
                共 {worldMarkers.length} 个地标 · {worldRegions.length} 个区域
                {hiddenLayers.size > 0 && ` · ${hiddenLayers.size} 个图层已隐藏`}
              </p>
            </section>

            {/* 侧栏：图层 / 地标清单 / 服务商 */}
            <aside className="space-y-4">
              <section className="panel-ink p-4">
                <h2 className="mb-2 flex items-center gap-2 font-display text-sm text-ochre">
                  <Layers size={15} /> 图层
                </h2>
                {worldLayers.length === 0 ? (
                  <p className="text-[12px] text-text-faint">这个暂时没有分图层。</p>
                ) : (
                  <ul className="space-y-1.5">
                    {worldLayers.map((layer) => {
                      const on = !hiddenLayers.has(layer.layerId)
                      return (
                        <li key={layer.layerId}>
                          <label className="flex cursor-pointer items-center gap-2 text-[13px] text-text-muted">
                            <input
                              type="checkbox"
                              checked={on}
                              disabled={layer.toggleable === false}
                              onChange={() => toggleLayer(layer.layerId)}
                              className="h-3.5 w-3.5 accent-indigo disabled:opacity-50"
                            />
                            <span
                              className="inline-block h-2.5 w-2.5 shrink-0 rounded-full"
                              style={{ backgroundColor: layer.styleSummary?.color ?? '#6B7B85' }}
                            />
                            <span className="truncate">{layer.displayName || layer.layerId}</span>
                          </label>
                        </li>
                      )
                    })}
                  </ul>
                )}
              </section>

              <section className="panel-ink p-4">
                <h2 className="mb-2 flex items-center gap-2 font-display text-sm text-ochre">
                  <MapPin size={15} /> 地标
                </h2>
                {worldMarkers.length === 0 ? (
                  <p className="text-[12px] text-text-faint">这个还没登记地标。</p>
                ) : (
                  <ul className="space-y-2">
                    {worldMarkers.map((marker) => (
                      <li key={marker.markerId} className="text-[13px]">
                        <button
                          type="button"
                          className="w-full text-left hover:text-ochre"
                          onMouseEnter={() => setHovered(marker.markerId)}
                          onMouseLeave={() => setHovered('')}
                        >
                          <span className="font-medium text-text-primary">{marker.title || marker.markerId}</span>
                          {marker.position && (
                            <span className="ml-2 text-[11px] text-text-faint">
                              {marker.position.x}, {marker.position.y}, {marker.position.z}
                            </span>
                          )}
                          {marker.summary && (
                            <span className="mt-0.5 block text-[11.5px] leading-relaxed text-text-muted">{marker.summary}</span>
                          )}
                        </button>
                      </li>
                    ))}
                  </ul>
                )}
              </section>

              {activeProvider && (activeProvider.publicBaseUrl || activeProvider.embedUrl) && (
                <section className="panel-ink p-4">
                  <h2 className="mb-2 font-display text-sm text-ochre">在服务商那边看</h2>
                  <p className="mb-2 text-[12px] text-text-muted">
                    {activeProvider.displayName || activeProvider.providerId}
                    {activeProvider.healthStatus && (
                      <span className={`ml-1.5 ${activeProvider.healthStatus === 'ONLINE' ? 'text-emerald-600' : 'text-amber-600'}`}>
                        {activeProvider.healthStatus}
                      </span>
                    )}
                  </p>
                  <div className="space-y-1.5 text-[12.5px]">
                    {activeProvider.publicBaseUrl && (
                      <a
                        href={activeProvider.publicBaseUrl}
                        target="_blank"
                        rel="noreferrer noopener"
                        className="block break-all text-indigo underline-offset-2 hover:underline"
                      >
                        {activeProvider.publicBaseUrl}
                      </a>
                    )}
                    {activeProvider.embedUrl && (
                      <p className="break-all text-[11px] text-text-faint">嵌入：{activeProvider.embedUrl}</p>
                    )}
                  </div>
                </section>
              )}
            </aside>
          </div>
        </>
      )}
    </PageLayout>
  )
}
