/**
 * 官网首页 — 全屏视差滚动，中式水墨风
 */

import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { LoadingState } from '../../components/feedback/LoadingState'
import { PublicNav } from '../../components/layout/PublicNav'
import { WaterDropSidebar } from '../../components/layout/WaterDropSidebar'
import { AuthBook } from '../../components/auth/AuthBook'
import { EmptyState } from '../../components/feedback/EmptyState'
import { TimeDisplay } from '../../components/data-display/TimeDisplay'
import { useRequest } from '../../hooks/useRequest'
import { useAuthStore } from '../../store/authStore'
import * as pub from '../../api/modules/public'
import { ROUTES } from '../../constants/routes'
import { img } from '../../constants/images'
import type { ServerStatusSummary, ContentSummary, GuideSummary, ResourceSummary, MemberSummary, ActivitySummary, ChangelogSummary } from '../../types/domain'
import type { PageResult } from '../../types/api'

// ═══════════════════════════════════════════════
// 视差区块容器
// ═══════════════════════════════════════════════

function ParallaxSection({
  bgImage,
  children,
  className = '',
  id,
}: {
  bgImage: string
  children: React.ReactNode
  className?: string
  id?: string
}) {
  const isGradient = bgImage.includes('gradient') || bgImage.startsWith('url(')
  return (
    <section
      id={id}
      className={`relative min-h-screen flex items-center bg-fixed bg-cover bg-center ${className}`}
      style={{
        backgroundImage: isGradient ? bgImage : `url(${bgImage})`,
        backgroundAttachment: 'fixed',
      }}
    >
      <div className="absolute inset-0 bg-ink-900/50" />
      <div className="relative z-10 max-w-6xl mx-auto px-6 w-full py-24">
        {children}
      </div>
    </section>
  )
}

// ═══════════════════════════════════════════════
// Hero 首屏
// ═══════════════════════════════════════════════

function HeroSection() {
  const { data, run } = useRequest<ServerStatusSummary>()
  const [copied, setCopied] = useState(false)

  useEffect(() => { run(() => pub.getServerOverview()) }, [run])

  const lines = data?.lines ?? []
  /**
   * 首屏入口地址的选取顺序（2026-12-13，花蝉给了 5 条真线路之后改）：
   *   1. 后台标了 `primary` 的那条 —— 运营说了算；
   *   2. 当前在线的第一条；
   *   3. 列表第一条（可能是上游判为「未找到对应MC服务器」的地址1，但此刻没得选）。
   * 原来只取「在线优先 else 第一条」，5 条线里有离线时就可能把访客送到一条挂掉的线路。
   */
  const primaryLine = lines.find((l) => l.primary)
  const address = (primaryLine ?? lines.find((l) => l.online) ?? lines[0])?.address ?? ''
  const online = data?.online ?? false

  /**
   * 复制地址（花蝉 2026-11-30 选「布局 B」：首屏照游戏服官网的做法，
   * 第一眼就回答「我该怎么进来」）。
   *
   * 原来首屏只有「新手入门 / 加入社区」两个按钮，地址藏在 /status 里 ——
   * 一个想进来玩的人得先点进状态页、找到线路表、手动选中地址。
   */
  const copyAddress = async () => {
    if (!address) return
    try {
      await navigator.clipboard.writeText(address)
      setCopied(true)
      window.setTimeout(() => setCopied(false), 1800)
    } catch {
      // http + 非 localhost 时 clipboard 不可用，退回到让人自己选。
      window.prompt('复制服务器地址', address)
    }
  }

  return (
    <section
      className="relative min-h-screen flex items-center justify-center bg-cover bg-center"
      style={{
        backgroundImage: `url(${img('heroBg')})`,
        backgroundAttachment: 'fixed',
      }}
    >
      <div className="absolute inset-0 bg-gradient-to-b from-ink-900/70 via-ink-900/40 to-ink-900/70" />
      {/* 中央再压一层：背景是灰瓦和深色木结构，金色副标题直接压上去会糊成一片（实测截图对比度不足）。 */}
      <div
        className="absolute inset-0"
        style={{ background: 'radial-gradient(ellipse 62% 52% at 50% 42%, rgba(8, 12, 18, .66), rgba(8, 12, 18, .30) 46%, transparent 76%)' }}
      />
      <div className="relative z-10 text-center w-full px-6 py-24">
        {/* 标题底（2026-12-08 初版）曾被做成一块半透明矩形墨牌；同日花蝉看到截图后指出
            「黑框太明显，与背景不协调」—— 灰瓦背景上出现硬边方块，比原来更抢眼。
            现在改成：不加任何底形，用三层文字阴影把字从纹理里剥出来，
            只把已经存在的中央压暗椭圆稍微加浓、放宽过渡，让它自然成大面积的暗，
            看不出边界，也就没有「框」。 */}
        <h1 className="font-calligraphy text-7xl md:text-9xl text-rice-50 tracking-[0.2em]">
          <span
            className="inline-block pl-[0.2em]"
            style={{
              // 没有底形，只靠阴影把字从灰瓦纹理里剥出来：近距定形、中距压暗、远距柔化。
              textShadow:
                '0 1px 3px rgba(0, 0, 0, .70), 0 6px 26px rgba(0, 0, 0, .85), 0 0 70px rgba(0, 0, 0, .65)',
            }}
          >
            北冥
          </span>
        </h1>
        <p
          className="font-display font-medium text-ochre-ink text-xl md:text-2xl mt-6 tracking-widest"
          style={{ textShadow: '0 2px 14px rgba(0, 0, 0, .85)' }}
        >
          山水之间，自有江湖
        </p>

        {/* 地址条：状态、地址、复制全在这一条里。
            原来「当前离线」飘在条外、复制按钮又和下面的主按钮重复一次 —— 实测被指出「两个入口抢第二重点」。
            2026-12-01 花蝉：没有地址就整块不出现 —— 「服务器尚未开放」摆在首屏正中间太突兀，
            空状态不该占首屏最贵的位置，等真有线路了它自己会冒出来。 */}
        {address && (
          <div className="mt-9 mx-auto max-w-[26rem]">
            <div className="panel-ink px-4 py-3 flex items-center gap-3 text-left">
              <span className={`h-2 w-2 rounded-full shrink-0 ${online ? 'bg-indigo' : 'bg-cinnabar'}`} />
              <div className="min-w-0 flex-1">
                <p className="font-mono text-sm text-text-primary truncate">{address}</p>
                <p className="text-[11px] text-text-muted mt-1">
                  {online
                    ? `在线 · ${data?.playerCount ?? 0}/${data?.maxPlayers ?? 0} 人 · ${data?.version ?? ''}`
                    : data?.statusKnown
                      ? '当前离线'
                      // 探测跑过但一条都没通：跟「还没采集」不是一回事，不能糊成一句话。
                      // 文案只说「我们查了、没确认到」，不替服务器下「连不上」的结论。
                      : data?.degradeReasons?.includes('NO_REACHABLE_TARGET')
                        ? '无法确认状态 · 探测未连通'
                        // 采集端还没接入时我们只知道「有这条地址」，并不知道它现在能不能连。
                        // 写「服务器可连接」就是替游戏服下结论——没数据就不下结论。
                        : '地址已公布 · 实时状态待采集'}
                </p>
              </div>
              <button
                type="button"
                onClick={copyAddress}
                className="shrink-0 px-3 py-1.5 text-xs rounded-md border border-ink-600/50 text-ochre
                  hover:border-indigo hover:text-indigo transition-colors"
              >
                {copied ? '已复制' : '复制'}
              </button>
            </div>
          </div>
        )}

        <div className="mt-6 flex gap-3 justify-center items-center flex-wrap">
          {/* 没有地址时不给「加入服务器」——离线还鼓励人进服，逻辑上说不通。 */}
          {address ? (
            <button type="button" onClick={copyAddress} className="btn-ink text-sm">
              {copied ? '地址已复制' : '复制地址，加入服务器'}
            </button>
          ) : (
            <Link to={ROUTES.SERVER_STATUS} className="btn-ink text-sm">查看服务器状态</Link>
          )}
          {/* 两个 CTA 同级（2026-12-08）：实心 vs 纯文字让人以为「新手入门」不是按钮。
              换成同尺寸描边按钮，宽度、内距、字重都与主按钮对齐。 */}
          <Link to={ROUTES.GUIDES} className="btn-ink-outline text-sm">新手入门</Link>
        </div>
      </div>
    </section>
  )
}

// ═══════════════════════════════════════════════
// 服务器状态
// ═══════════════════════════════════════════════

function StatusBlock() {
  const { data, loading, run } = useRequest<ServerStatusSummary>()

  useEffect(() => { run(() => pub.getServerOverview()) }, [run])

  return (
    <ParallaxSection bgImage={img('bgStatus')} id="status">
      <div className="panel-ink p-8 max-w-2xl mx-auto text-center">
        <h2 className="font-display text-3xl text-indigo mb-8 tracking-widest">服务器状态</h2>
        {loading && <LoadingState />}
        {data && (
          <div className="flex items-center justify-center gap-12">
            <div className="text-center">
              {/* 未知态用赭黄而非朱红：没有快照只说明没采到数，不能判成「挂了」。 */}
              <div className={`w-5 h-5 mx-auto mb-2 rounded-full ${
                data.online
                  ? 'bg-jade shadow-[0_0_12px_var(--color-jade-glow)]'
                  : data.statusKnown
                    ? 'bg-cinnabar shadow-[0_0_12px_var(--color-danger-glow)]'
                    : 'bg-ochre shadow-[0_0_12px_rgba(184,115,51,0.8)]'
              }`} />
              <span className="font-display text-2xl">
                {data.online ? '在线' : data.statusKnown ? '离线' : '暂无数据'}
              </span>
            </div>
            {data.online && (
              <>
                <div className="text-center">
                  <p className="font-display text-3xl text-ochre">{data.playerCount}</p>
                  <p className="text-xs text-text-muted mt-1">当前玩家</p>
                </div>
                <div className="text-center">
                  <p className="font-display text-2xl text-text-primary">{data.version}</p>
                  <p className="text-xs text-text-muted mt-1">游戏版本</p>
                </div>
              </>
            )}
          </div>
        )}
        {data?.online && (
          <p className="text-sm text-text-muted mt-4 italic">"{data.motd}"</p>
        )}
      </div>
    </ParallaxSection>
  )
}

// ═══════════════════════════════════════════════
// 公告
// ═══════════════════════════════════════════════

function AnnounceBlock() {
  const { data, loading, run } = useRequest<PageResult<ContentSummary>>()

  useEffect(() => { run(() => pub.getContentItems({ pageSize: 4 })) }, [run])

  return (
    <ParallaxSection bgImage={img('bgAnnounce')} id="announce">
      <div className="text-center mb-10">
        <h2 className="font-display text-3xl text-ochre tracking-widest">公告</h2>
        <p className="text-text-muted text-sm mt-2">ANNOUNCEMENTS</p>
      </div>
      {loading && <LoadingState />}
      {!loading && !data?.items.length && <EmptyState text="暂无公告" />}
      <div className="grid grid-cols-1 md:grid-cols-2 gap-4 max-w-4xl mx-auto">
        {data?.items.map((item) => (
          <Link
            key={item.contentId}
            to={`/announcements/${item.contentId}`}
            className="block panel-ink p-5 hover:border-indigo group"
          >
            <h3 className="font-display text-sm text-text-primary group-hover:text-indigo transition-colors">{item.title}</h3>
            {item.publishedAt && (
              <p className="text-xs text-text-muted mt-2"><TimeDisplay iso={item.publishedAt} /></p>
            )}
          </Link>
        ))}
      </div>
    </ParallaxSection>
  )
}

// ═══════════════════════════════════════════════
// 指南 + 资源
// ═══════════════════════════════════════════════

function GuidesResourcesBlock() {
  const { data: guides, loading: gLoading, run: gRun } = useRequest<PageResult<GuideSummary>>()
  const { data: resources, loading: rLoading, run: rRun } = useRequest<PageResult<ResourceSummary>>()

  useEffect(() => { gRun(() => pub.getGuides({ pageSize: 4 })) }, [gRun])
  useEffect(() => { rRun(() => pub.getResources({ pageSize: 4 })) }, [rRun])

  return (
    <ParallaxSection bgImage={img('bgHero')} id="guides">
      <div className="grid grid-cols-1 md:grid-cols-2 gap-12">
        {/* 指南 */}
        <div>
          <div className="mb-6">
            <h2 className="font-display text-2xl text-indigo tracking-widest">指南中心</h2>
            <p className="text-text-muted text-xs mt-1">GUIDES</p>
          </div>
          {gLoading && <LoadingState />}
          {!gLoading && !guides?.items?.length && <EmptyState text="暂无指南" />}
          <div className="flex flex-col gap-2">
            {guides?.items.map((g) => (
              <Link key={g.guideId} to={`/guides/${g.guideId}`}
                className="border-l-2 border-ink-600/30 pl-4 py-2 hover:border-indigo transition-colors group rounded-r-md">
                <span className="text-sm text-text-secondary group-hover:text-text-primary">{g.title}</span>
                <span className="text-xs text-text-muted ml-2">{g.category}</span>
              </Link>
            ))}
          </div>
        </div>

        {/* 资源。id 必须留：未登录首页顶栏有「资源」这个 #resources 锚点，
            删了它就是一条点了不动的死链（2026-12-02 实测 scrollY 恒为 0）。
            区块 id 在 ParallaxSection 上，锚点滚到这里会顶到视差层顶部，scroll-mt 留出顶栏高度。 */}
        <div id="resources" className="scroll-mt-24">
          <div className="mb-6">
            <h2 className="font-display text-2xl text-ochre tracking-widest">资源下载</h2>
            <p className="text-text-muted text-xs mt-1">RESOURCES</p>
          </div>
          {rLoading && <LoadingState />}
          {!rLoading && !resources?.items?.length && <EmptyState text="暂无资源" />}
          <div className="grid grid-cols-2 gap-2">
            {resources?.items.map((r) => (
              <Link key={r.resourceId} to={`/resources/${r.resourceId}`}
                className="block panel-ink p-3 hover:border-indigo text-center group">
                <p className="font-display text-xs text-text-primary group-hover:text-indigo">{r.title}</p>
                <p className="text-xs text-text-muted mt-1">{r.category}</p>
              </Link>
            ))}
          </div>
        </div>
      </div>
    </ParallaxSection>
  )
}

// ═══════════════════════════════════════════════
// 成员展示
// ═══════════════════════════════════════════════

function MembersBlock() {
  const { data, loading, run } = useRequest<PageResult<MemberSummary>>()

  useEffect(() => { run(() => pub.getMembers({ pageSize: 8 })) }, [run])

  return (
    <ParallaxSection bgImage={img('bgMembers')} id="members">
      <div className="text-center mb-10">
        <h2 className="font-display text-3xl text-indigo tracking-widest">社区成员</h2>
        <p className="text-text-muted text-sm mt-2">COMMUNITY MEMBERS</p>
      </div>
      {loading && <LoadingState />}
      {!loading && !data?.items.length && <EmptyState text="暂无成员" />}
      <div className="flex flex-wrap justify-center gap-4 max-w-4xl mx-auto">
        {data?.items.map((m) => (
          <div key={m.memberId} className="w-32 text-center">
            <div className="w-16 h-16 mx-auto rounded-full border border-indigo bg-surface-light flex items-center justify-center mb-2">
              <span className="font-display text-2xl text-indigo">{m.displayName[0]}</span>
            </div>
            <p className="font-display text-xs text-text-primary truncate">{m.displayName}</p>
            {m.minecraftName && <p className="text-xs text-indigo truncate">{m.minecraftName}</p>}
          </div>
        ))}
      </div>
    </ParallaxSection>
  )
}

// ═══════════════════════════════════════════════
// 活动 + 更新
// ═══════════════════════════════════════════════

function ActivityChangelogBlock() {
  const { data: activities, loading: aLoading, run: aRun } = useRequest<PageResult<ActivitySummary>>()
  const { data: changelogs, loading: cLoading, run: cRun } = useRequest<PageResult<ChangelogSummary>>()

  useEffect(() => { aRun(() => pub.getActivities({ pageSize: 3 })) }, [aRun])
  useEffect(() => { cRun(() => pub.getChangelogReleases({ pageSize: 3 })) }, [cRun])

  return (
    <ParallaxSection bgImage={img('texScene')}>
      <div className="grid grid-cols-1 md:grid-cols-2 gap-12">
        <div>
          <div className="mb-6">
            <h2 className="font-display text-2xl text-indigo tracking-widest">近期活动</h2>
            <p className="text-text-muted text-xs mt-1">EVENTS</p>
          </div>
          {aLoading && <LoadingState />}
          {!aLoading && !activities?.items?.length && <EmptyState text="暂无活动" />}
          {activities?.items.map((a) => (
            <Link key={a.activityId} to={`/activities/${a.activityId}`}
              className="flex items-center justify-between border-l-2 border-ink-600/30 pl-4 py-2 mb-1 hover:border-indigo transition-colors rounded-r-md">
              <span className="text-sm text-text-secondary">{a.title}</span>
              {a.registrationOpen && <span className="text-xs text-jade">报名中</span>}
            </Link>
          ))}
        </div>

        <div>
          <div className="mb-6">
            <h2 className="font-display text-2xl text-ochre tracking-widest">版本更新</h2>
            <p className="text-text-muted text-xs mt-1">CHANGELOG</p>
          </div>
          {cLoading && <LoadingState />}
          {!cLoading && !changelogs?.items?.length && <EmptyState text="暂无更新" />}
          {changelogs?.items?.map((c) => (
            <Link key={c.releaseId} to={`/changelog/${c.releaseId}`}
              className="flex items-center gap-3 border-l-2 border-ink-600/30 pl-4 py-2 mb-1 hover:border-indigo transition-colors rounded-r-md">
              <span className="font-display text-sm text-ochre">{c.versionName}</span>
              <span className="text-sm text-text-secondary">{c.title}</span>
            </Link>
          ))}
        </div>
      </div>

      <div className="text-center mt-12 pt-8 border-t border-ink-600/30">
        <Link to={ROUTES.CALENDAR} className="font-display text-indigo text-sm hover:text-ochre transition-colors tracking-widest">
          查看完整日程 →
        </Link>
      </div>
    </ParallaxSection>
  )
}

// ═══════════════════════════════════════════════
// 页脚
// ═══════════════════════════════════════════════

function FooterBlock() {
  return (
    <footer className="bg-surface-dark border-t border-ink-600/30 py-12 text-center">
      <p className="font-calligraphy text-3xl text-indigo tracking-widest mb-2">北冥</p>
      <p className="text-xs text-text-muted">BEIMING SERVER</p>
      <div className="flex justify-center gap-6 mt-4 text-xs text-text-muted">
        <Link to={ROUTES.GUIDES} className="hover:text-indigo">指南</Link>
        <Link to={ROUTES.BOARDS} className="hover:text-indigo">社区</Link>
        <Link to={ROUTES.CHANGELOG} className="hover:text-indigo">更新日志</Link>
      </div>
      <p className="text-xs text-text-muted mt-6">© 2026 Beiming Server</p>
    </footer>
  )
}

// ═══════════════════════════════════════════════
// 首页
// ═══════════════════════════════════════════════

export function HomePage() {
  // 登录 / 注册是同一本活页册子的两页（花蝉 2026-11-28 定的）
  const [authOpen, setAuthOpen] = useState(false)
  const [authPage, setAuthPage] = useState<'login' | 'register'>('login')
  const openLogin = () => { setAuthPage('login'); setAuthOpen(true) }
  const isAuthenticated = useAuthStore((s) => s.isAuthenticated)

  return (
    <div className="bg-surface-dark">
      {/* 首页不走 AppShell（它自己就是整页视差），所以跳过链接要在这里单独挂一份。
          键盘用户进来第一下 Tab 就能跳过顶栏那 5 个锚点。 */}
      <a href="#main-content" className="skip-link">跳到主内容</a>
      {/*
        顶栏分两种（花蝉 2026-11-29：登录后只有点名字才能离开首页，太绕）：
        - 未登录：保留这一版精简锚点。未登录本来就只能待在这一屏（2026-11-28 定的），
          那 5 个 `#section` 是首页内部的跳转，够用，也不该把别的页面入口亮出来。
        - 已登录：换成 PublicNav 的完整 11 项真实路由。原来那版全是页内锚点
          （href="#status"），点「公告」只是在首页里滚动，**根本去不了公告页** ——
          唯一的出口是点自己的名字。那不是导航，那是个死胡同。
      */}
      {isAuthenticated ? (
        <>
          <PublicNav variant="overlay" />
          {/* 侧栏也一起挂上：否则「首页」和「其他页」仍是两种世界，
              从一个页面滑到另一个，右侧会突然多出一条胶囊。
              key 用 pathname 保持和 AppShell 里一致的重置语义。 */}
          <WaterDropSidebar />
        </>
      ) : (
        <nav className="fixed top-0 left-0 right-0 z-50 h-14 flex items-center justify-between px-6 bg-ink-900/70 backdrop-blur border-b border-ink-600/20">
          <Link to={ROUTES.HOME} className="font-display text-indigo text-lg tracking-wider">北冥</Link>
          <div className="flex items-center gap-4 text-xs font-body text-text-muted">
            <a href="#status" className="hover:text-indigo">状态</a>
            <a href="#announce" className="hover:text-indigo">公告</a>
            <a href="#guides" className="hover:text-indigo">指南</a>
            <a href="#resources" className="hover:text-indigo">资源</a>
            <a href="#members" className="hover:text-indigo">成员</a>
            <button onClick={openLogin} className="hover:text-ochre">登录</button>
          </div>
        </nav>
      )}
      <AuthBook
        open={authOpen}
        page={authPage}
        onClose={() => setAuthOpen(false)}
        onSwitchToPage={setAuthPage}
      />
      {/* 之前整页没有 main landmark，读屏器只能从头念到尾，也没法「跳到主内容」。
          tabIndex={-1} 是被 href="#main-content" 聚焦所必需：没有它浏览器只滚动、焦点不动。 */}
      <main id="main-content" tabIndex={-1}>
        <HeroSection />
        <StatusBlock />
        <AnnounceBlock />
        <GuidesResourcesBlock />
        <MembersBlock />
        <ActivityChangelogBlock />
      </main>
      <FooterBlock />
    </div>
  )
}
