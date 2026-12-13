/**
 * 服务器状态 — 总分状态 + 实例 / 线路 / 故障 / 历史快照
 *
 * 公开契约里 `overallStatus` 是 ONLINE / DEGRADED / OFFLINE / UNKNOWN，
 * 本地目前实测是 UNKNOWN + degraded(NO_RECENT_SNAPSHOT)：库里没有线路，
 * 也还没有采集到快照。页面必须把「没配置」和「没采集到」分开讲清楚，
 * 不能把 UNKNOWN 显示成「离线」，更不能编造在线人数。
 */
import { useEffect, useState } from 'react'
import { PageLayout } from '../../components/layout/PageLayout'
import { LoadingState } from '../../components/feedback/LoadingState'
import { EmptyState } from '../../components/feedback/EmptyState'
import { ErrorState } from '../../components/feedback/ErrorState'
import { TimeDisplay } from '../../components/data-display/TimeDisplay'
import { Seal } from '../../components/common/Seal'
import { InkStroke } from '../../components/common/InkStroke'
import { useRequest } from '../../hooks/useRequest'
import { getServerSnapshots, getServerStatusOverview } from '../../api/modules/public'
import { describeApiError } from '../../api/errorMessages'
import type { ServerStatusOverview, ServerInstanceSummary, ServerLineSummary } from '../../types/domain'
import type { PageResult } from '../../types/api'

const STATUS_META: Record<string, { label: string; tone: string; dot: string; hint: string }> = {
  ONLINE: { label: '运行正常', tone: 'text-jade', dot: 'bg-jade', hint: '服务器在线，数据为最近一次采集结果。' },
  DEGRADED: {
    label: '部分降级',
    tone: 'text-ochre',
    dot: 'bg-ochre',
    hint: '服务器可用，但部分线路或采集链路异常，数据可能略旧。',
  },
  OFFLINE: { label: '离线', tone: 'text-cinnabar', dot: 'bg-cinnabar', hint: '服务器当前不可达。' },
  UNKNOWN: {
    label: '状态未知',
    tone: 'text-text-muted',
    dot: 'bg-text-muted',
    hint: '还没有采集到有效状态，这里显示的不是实时在线情况。',
  },
}

const LINE_STATUS: Record<string, string> = {
  AVAILABLE: '可用',
  DEGRADED: '降级',
  UNAVAILABLE: '不可用',
  UNKNOWN: '未知',
}

const INSTANCE_KIND: Record<string, string> = {
  SURVIVAL: '生存',
  CREATIVE: '创造',
  TEST: '测试',
  LOBBY: '大厅',
  OTHER: '其他',
}

const SEVERITY_LABEL: Record<string, string> = {
  LOW: '低',
  MEDIUM: '中',
  HIGH: '高',
  CRITICAL: '严重',
}

const DEGRADE_REASON: Record<string, string> = {
  NO_RECENT_SNAPSHOT: '还没有采集到有效状态快照',
  STALE_SNAPSHOT: '最近一次状态快照已经过期',
  PRIMARY_INSTANCE_UNAVAILABLE: '主实例暂时不可达',
  ALL_LINES_UNAVAILABLE: '所有线路都不可用',
}

function formatUptime(seconds?: number): string {
  if (!seconds || seconds <= 0) return '—'
  const days = Math.floor(seconds / 86400)
  const hours = Math.floor((seconds % 86400) / 3600)
  if (days > 0) return `${days} 天 ${hours} 小时`
  const minutes = Math.floor((seconds % 3600) / 60)
  return hours > 0 ? `${hours} 小时 ${minutes} 分` : `${minutes} 分`
}

function StatusDot({ tone }: { tone: string }) {
  return <span className={`inline-block w-2.5 h-2.5 rounded-full ${tone}`} aria-hidden="true" />
}

function InstanceCard({ instance }: { instance: ServerInstanceSummary }) {
  const offline = instance.status === 'OFFLINE'
  return (
    <div className="panel-ink p-4">
      <div className="flex items-center justify-between gap-2">
        <p className="font-display text-base text-text-primary">{instance.name}</p>
        <span className={`text-[10px] px-1.5 py-0.5 border border-rim ${offline ? 'text-cinnabar' : 'text-jade'}`}>
          {offline ? '离线' : instance.status === 'DEGRADED' ? '降级' : instance.status === 'ONLINE' ? '在线' : '未知'}
        </span>
      </div>
      <p className="text-[11px] text-text-muted mt-0.5">{INSTANCE_KIND[instance.kind] ?? instance.kind}</p>
      <dl className="grid grid-cols-2 gap-2 mt-3 text-xs">
        <div>
          <dt className="text-text-muted">在线</dt>
          <dd className="text-text-primary">
            {instance.onlinePlayers ?? 0}/{instance.maxPlayers ?? 0}
          </dd>
        </div>
        <div>
          <dt className="text-text-muted">延迟</dt>
          <dd className="text-text-primary">{instance.latencyMs != null ? `${instance.latencyMs} ms` : '—'}</dd>
        </div>
        <div>
          <dt className="text-text-muted">版本</dt>
          <dd className="text-text-primary">{instance.version ?? '—'}</dd>
        </div>
        <div className="col-span-2">
          <dt className="text-text-muted">在线名单</dt>
          <dd className="text-text-primary">
            {instance.playersSupported === false || !instance.players || instance.players.length === 0
              ? <span className="text-text-muted text-[11px]">采集端未接入，暂时拿不到名单</span>
              : (
                <>
                  {instance.players.slice(0, 12).map((player) => player.name).join('、')}
                  {instance.players.length > 12 && (
                    <span className="text-text-muted text-[11px] ml-1">仅显示部分（共 {instance.players.length} 人）</span>
                  )}
                </>
              )}
          </dd>
        </div>
        <div>
          <dt className="text-text-muted">MOTD</dt>
          <dd className="text-text-primary truncate" title={instance.motd}>
            {instance.motd || '—'}
          </dd>
        </div>
      </dl>
    </div>
  )
}

export function ServerStatusPage() {
  const { data, loading, error, run } = useRequest<ServerStatusOverview>()
  const { data: snapshots, loading: snapshotsLoading, error: snapshotsError, run: runSnapshots } =
    useRequest<PageResult<Record<string, unknown>>>()
  const [showHistory, setShowHistory] = useState(false)

  useEffect(() => {
    run(() => getServerStatusOverview())
  }, [run])

  const toggleHistory = () => {
    const next = !showHistory
    setShowHistory(next)
    if (next && !snapshots) runSnapshots(() => getServerSnapshots({ page: 1, pageSize: 10 }))
  }

  const meta = STATUS_META[data?.overallStatus ?? 'UNKNOWN'] ?? STATUS_META.UNKNOWN
  const hasInstances = Boolean(data?.instances.length)
  const hasLines = Boolean(data?.lines.length)

  return (
    <PageLayout variant="public">
      <h1 className="font-display text-2xl text-indigo mb-2 flex items-center gap-2">
        <Seal text="态" />
        服务器状态
      </h1>
      <InkStroke className="mb-6" />

      {loading && <LoadingState />}

      {!loading && error && (
        <ErrorState
          message={
            error.code < 0
              ? '网络异常，请检查连接后重试'
              : describeApiError(error.code, error.message)
          }
          onRetry={() => run(() => getServerStatusOverview())}
        />
      )}

      {!loading && !error && data && (
        <>
          <section className="panel-ink p-5 mb-6" aria-label="总体状态">
            <div className="flex items-center gap-3 flex-wrap">
              <StatusDot tone={meta.dot} />
              <p className={`font-display text-xl ${meta.tone}`}>{meta.label}</p>
              {data.degraded && (
                <span className="text-[10px] px-1.5 py-0.5 border border-ochre/60 text-ochre">
                  数据降级
                </span>
              )}
              {data.lastCheckedAt && (
                <span className="text-xs text-text-muted ml-auto">
                  最近检查 <TimeDisplay iso={data.lastCheckedAt} />
                </span>
              )}
            </div>
            <p className="text-sm text-text-secondary mt-2">{meta.hint}</p>
            {data.degraded && data.degradeReasons.length > 0 && (
              <ul className="mt-2 space-y-0.5">
                {data.degradeReasons.map((reason) => (
                  <li key={reason} className="text-xs text-ochre">
                    · {DEGRADE_REASON[reason] ?? reason}
                  </li>
                ))}
              </ul>
            )}
            {data.motd && <p className="text-xs text-text-muted mt-2">{data.motd}</p>}
          </section>

          {(data.playerCount > 0 || data.maxPlayers > 0) && (
            <section className="grid grid-cols-2 md:grid-cols-4 gap-3 mb-6">
              <div className="panel-ink p-3">
                <p className="text-[11px] text-text-muted">在线玩家</p>
                <p className="font-display text-lg text-text-primary">
                  {data.playerCount}/{data.maxPlayers}
                </p>
              </div>
              <div className="panel-ink p-3">
                <p className="text-[11px] text-text-muted">延迟</p>
                <p className="font-display text-lg text-text-primary">
                  {data.latencyMs != null ? `${data.latencyMs} ms` : '—'}
                </p>
              </div>
              <div className="panel-ink p-3">
                <p className="text-[11px] text-text-muted">运行时长</p>
                <p className="font-display text-lg text-text-primary">{formatUptime(data.uptimeSeconds)}</p>
              </div>
              <div className="panel-ink p-3">
                <p className="text-[11px] text-text-muted">历史峰值</p>
                <p className="font-display text-lg text-text-primary">{data.peakOnlinePlayers || 0}</p>
              </div>
            </section>
          )}

          {data.openOutages.length > 0 && (
            <section className="mb-6">
              <h2 className="font-display text-lg text-cinnabar mb-3">进行中的故障</h2>
              <ul className="space-y-2">
                {data.openOutages.map((outage) => (
                  <li key={outage.outageId} className="panel-ink p-4">
                    <div className="flex items-center gap-2 flex-wrap">
                      <span className="text-xs px-1.5 py-0.5 border border-cinnabar/50 text-cinnabar">
                        {SEVERITY_LABEL[outage.severity] ?? outage.severity}
                      </span>
                      <p className="font-display text-sm text-text-primary">{outage.title}</p>
                      <span className="text-[11px] text-text-muted ml-auto">
                        始于 <TimeDisplay iso={outage.startedAt} />
                      </span>
                    </div>
                    {outage.publicMessage && (
                      <p className="text-xs text-text-secondary mt-1">{outage.publicMessage}</p>
                    )}
                  </li>
                ))}
              </ul>
            </section>
          )}

          {hasInstances ? (
            <section className="mb-6">
              <h2 className="font-display text-lg text-ochre mb-3">实例</h2>
              <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
                {data.instances.map((instance) => (
                  <InstanceCard key={instance.instanceId} instance={instance} />
                ))}
              </div>
            </section>
          ) : (
            <section className="mb-6">
              <h2 className="font-display text-lg text-ochre mb-3">实例</h2>
              <EmptyState
                title="还没有配置服务器实例"
                text="管理员在后台添加实例与采集来源后，这里会显示各服的在线人数、版本与延迟。"
              />
            </section>
          )}

          <section className="mb-6">
            <h2 className="font-display text-lg text-ochre mb-3">线路</h2>
            {hasLines ? (
              <div className="overflow-x-auto">
                <table className="w-full text-sm">
                  <thead>
                    <tr className="text-left text-[11px] text-text-muted border-b border-rim">
                      <th className="py-2 pr-3 font-normal">名称</th>
                      <th className="py-2 pr-3 font-normal">入口地址</th>
                      <th className="py-2 pr-3 font-normal">状态</th>
                      <th className="py-2 pr-3 font-normal">延迟</th>
                      <th className="py-2 font-normal">最近检查</th>
                    </tr>
                  </thead>
                  <tbody>
                    {data.lines.map((line: ServerLineSummary) => (
                      <tr key={line.lineId} className="border-b border-rim/50">
                        <td className="py-2 pr-3 text-text-primary">{line.name}</td>
                        <td className="py-2 pr-3 text-text-secondary font-mono text-xs">
                          {line.entryAddress || '—'}
                        </td>
                        <td
                          className={`py-2 pr-3 text-xs ${
                            line.status === 'AVAILABLE'
                              ? 'text-jade'
                              : line.status === 'UNAVAILABLE'
                                ? 'text-cinnabar'
                                : 'text-ochre'
                          }`}
                        >
                          {LINE_STATUS[line.status] ?? line.status}
                        </td>
                        <td className="py-2 pr-3 text-text-secondary">
                          {line.latencyMs != null ? `${line.latencyMs} ms` : '—'}
                          {line.packetLossPercent != null && line.packetLossPercent > 0
                            ? ` · 丢包 ${line.packetLossPercent}%`
                            : ''}
                        </td>
                        <td className="py-2 text-text-muted text-xs">
                          {line.lastCheckedAt ? <TimeDisplay iso={line.lastCheckedAt} /> : '—'}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            ) : (
              <EmptyState
                title="还没有可用的线路"
                text="线路由管理员在后台维护；配置完成并完成一次探测后，这里会显示各入口的延迟与可用状态。"
              />
            )}
          </section>

          <section>
            <button
              onClick={toggleHistory}
              className="text-xs text-ochre hover:text-indigo"
              aria-expanded={showHistory}
            >
              {showHistory ? '收起历史快照' : '查看历史快照'}
            </button>
            {showHistory && (
              <div className="mt-3">
                {snapshotsLoading && <LoadingState text="正在读取历史快照…" />}
                {!snapshotsLoading && snapshotsError && (
                  <ErrorState
                    message={
                      snapshotsError.code < 0
                        ? '网络异常，请检查连接后重试'
                        : describeApiError(snapshotsError.code, snapshotsError.message)
                    }
                    onRetry={() => runSnapshots(() => getServerSnapshots({ page: 1, pageSize: 10 }))}
                  />
                )}
                {!snapshotsLoading && !snapshotsError && snapshots && snapshots.items.length === 0 && (
                  <p className="text-xs text-text-muted">还没有留下历史快照。</p>
                )}
                {!snapshotsLoading && !snapshotsError && snapshots && snapshots.items.length > 0 && (
                  <ul className="space-y-1">
                    {snapshots.items.map((snapshot, index) => (
                      <li key={String(snapshot.snapshotId ?? index)} className="text-xs text-text-secondary">
                        {String(snapshot.capturedAt ?? snapshot.createdAt ?? '—')} ·{' '}
                        {String(snapshot.overallStatus ?? 'UNKNOWN')} · 在线{' '}
                        {String(snapshot.onlinePlayers ?? 0)}
                      </li>
                    ))}
                  </ul>
                )}
              </div>
            )}
          </section>
        </>
      )}
    </PageLayout>
  )
}
