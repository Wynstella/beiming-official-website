/**
 * 公开页顶部导航
 */

import { useEffect, useRef, useState } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { ROUTES } from '../../constants/routes'
import { useAuthStore } from '../../store/authStore'
import { getMyProfile, logout as logoutApi } from '../../api/modules/account'
import { AuthBook } from '../auth/AuthBook'
import { useExamGate } from '../../hooks/useExamGate'
import { usePermissions } from '../../hooks/usePermissions'
import { cn } from '../../utils/cn'
import { ChevronDown } from 'lucide-react'

/**
 * 一级导航。
 *
 * 2026-12-02 花蝉定：六项全部直达，取消「先展开、再点子项」。
 * 2026-12-09 花蝉改口径：页脚那四列里的页面在顶栏根本进不去
 * （公告 / 更新日志 / 活动 / 日历 / 素材库），要能在顶栏看到——
 * 所以补回两个分组下拉，其余五项仍是一级直达。
 *
 * 只有「内容」「资源」是展开式，因为它们各自装着 2–4 个页面；
 * 「资源」组里第一项就是资源下载，等于原来的直达位置。
 */
type NavChild = { label: string; to: string }
type NavItem = { label: string; to?: string; items?: NavChild[] }

const NAV_ITEMS: NavItem[] = [
  { label: '首页', to: ROUTES.HOME },
  { label: '服务器状态', to: ROUTES.SERVER_STATUS },
  { label: '社区', to: ROUTES.BOARDS },
  { label: '成员名录', to: ROUTES.MEMBERS },
  { label: '指南', to: ROUTES.GUIDES },
  {
    label: '内容',
    items: [
      { label: '公告', to: ROUTES.ANNOUNCEMENTS },
      { label: '更新日志', to: ROUTES.CHANGELOG },
      { label: '活动', to: ROUTES.ACTIVITIES },
      { label: '日历', to: ROUTES.CALENDAR },
    ],
  },
  {
    label: '资源',
    items: [
      { label: '资源下载', to: ROUTES.RESOURCES },
      { label: '素材库', to: ROUTES.MATERIALS },
      { label: '在线地图', to: ROUTES.MAP },
    ],
  },
]

/** 账户下拉里显示的身份中文名。枚举四档，界面别直接露英文。 */
const ROLE_LABEL: Record<string, string> = {
  OWNER: '服主',
  ADMIN: '管理员',
  HELPER: '协助者',
  USER: '玩家',
}

/**
 * @param variant solid   —— 普通文档流顶栏（其他页用，下面的内容自然让位）
 * @param variant overlay —— 悬浮在全屏视觉之上（首页 hero 用）：
 *                           fixed + 半透明 + 毛玻璃，不占文档流高度
 *
 * 为什么要这个变体：首页是无壳分支（自带整屏视差，不走 AppShell），
 * 但它原来的顶栏只有 `#status` 这类**页内锚点**，登录后想离开首页
 * 唯一出口是点自己的名字。给首页一个「完整路由 + 悬浮」的顶栏，
 * 就不必为了导航把自己塞进 AppShell（那会把 hero 的整屏打散）。
 */
export function PublicNav({ variant = 'solid', sticky = false }: {
  variant?: 'solid' | 'overlay'
  /**
   * 登录后的页面上「跟着滚」的顶栏（2026-12-02 花蝉：登录态滚动时顶栏滚走了，
   * 未登录首页是固定的，两边不一致）。用 sticky 而不是 fixed：顶栏仍在文档流里，
   * 内容自然让位、不用给 <main> 补 padding，滚到顶就黏住。
   */
  sticky?: boolean
} = {}) {
  const examGate = useExamGate()
  const location = useLocation()
  const navigate = useNavigate()
  const { isAuthenticated, user, clearAuth } = useAuthStore()
  // HELPER 及以上才能进后台（与 router.tsx 里 /admin 的 requiredRole 同口径）
  const { hasRole } = usePermissions()
  const canEnterAdmin = hasRole('HELPER')
  // 登录 / 注册是同一本活页册子的两页（花蝉 2026-11-28 定的）
  const [authOpen, setAuthOpen] = useState(false)
  const [authPage, setAuthPage] = useState<'login' | 'register'>('login')
  /** 顶栏头像。/auth/me 不带 avatarUrl，只能从 /profile/me 取一次 —— 取回来之前仍显示首字母。 */
  const [avatarUrl, setAvatarUrl] = useState<string | null>(null)
  /** 账户下拉里要显示昵称，同样取自 /profile/me；取不到就退回 username。 */
  const [displayName, setDisplayName] = useState<string | null>(null)
  const [menuOpen, setMenuOpen] = useState(false)
  /** 移动端抽屉（2026-12-02）：六项在手机屏上要靠横滑才看得全，收进汉堡里。 */
  const [drawerOpen, setDrawerOpen] = useState(false)
  /**
   * 顶栏滚动态（2026-12-08）：滚过 48px 变矮（is-condensed），向下滚过 160px 收起（is-hidden），
   * 一往上滚立刻放出来。
   *
   * 抄 beiming-ui 的 StickyHeader，但**不套它的组件壳**：nav 自己就是那条顶栏，
   * 外面再包一层 div 会一起打坏 sticky 与 `backdrop-blur-xl` 建立的层叠上下文
   * （下面那条 relative z-40 的注释讲了后果）。所以只把「passive scroll + rAF」搬进来，
   * 改两个类名，DOM 结构一个字不动。
   *
   * 吸附偏移是 0：官网没有公告条，写 72px 会让 nav 悬在半空露一条白。
   */
  const [condensed, setCondensed] = useState(false)
  const [hidden, setHidden] = useState(false)
  const lastScrollY = useRef(0)

  useEffect(() => {
    if (!sticky) return
    if (typeof window.matchMedia === 'function' && window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
      // 减动效：只保留变矮，不收起
      const onScroll = () => setCondensed(window.scrollY > 48)
      onScroll()
      window.addEventListener('scroll', onScroll, { passive: true })
      return () => window.removeEventListener('scroll', onScroll)
    }
    let ticking = false
    const apply = () => {
      ticking = false
      const y = window.scrollY
      const goingDown = y > lastScrollY.current
      if (goingDown && y > 160) setHidden(true)
      else if (!goingDown || y <= 160) setHidden(false)
      setCondensed(y > 48)
      lastScrollY.current = y
    }
    const onScroll = () => {
      if (ticking) return
      ticking = true
      requestAnimationFrame(apply)
    }
    lastScrollY.current = window.scrollY
    apply()
    window.addEventListener('scroll', onScroll, { passive: true })
    return () => window.removeEventListener('scroll', onScroll)
  }, [sticky])

  useEffect(() => {
    if (!isAuthenticated) { setAvatarUrl(null); setDisplayName(null); setMenuOpen(false); return undefined }
    let alive = true
    const load = () => {
      getMyProfile()
        .then((profile) => {
          if (!alive) return
          setAvatarUrl(profile.avatarUrl ?? null)
          setDisplayName(profile.displayName ?? null)
        })
        .catch(() => { /* 无档案或接口异常时退回首字母，不挡导航 */ })
    }
    load()
    // 档案页换完头像要立刻反映到顶栏，否则用户以为没传上（2026-12-01 就是这么被误判的）。
    window.addEventListener('beiming:avatar-updated', load)
    return () => {
      alive = false
      window.removeEventListener('beiming:avatar-updated', load)
    }
  }, [isAuthenticated])

  const openLogin = () => { setAuthPage('login'); setAuthOpen(true) }

  // 换页就收抽屉，否则点完链接弹层还挂在新页面上。
  useEffect(() => {
    setDrawerOpen(false)
  }, [location.pathname])

  // 账户下拉：点面板以外的任何地方都收起，否则展开后会一直挂在那儿挡导航。
  useEffect(() => {
    if (!menuOpen) return undefined
    const onDown = (event: PointerEvent) => {
      const target = event.target as Element | null
      if (target?.closest?.('.bm-account-menu')) return
      setMenuOpen(false)
    }
    document.addEventListener('pointerdown', onDown)
    return () => document.removeEventListener('pointerdown', onDown)
  }, [menuOpen])

  /**
   * 退出登录。后端失败也要清本地态——会话本来就过期时
   * /auth/logout 会报错，不清的话按钮看着像没反应。
   */
  const handleLogout = async () => {
    setMenuOpen(false)
    try {
      await logoutApi()
    } catch {
      /* 忽略：本地清态才是这一步的目的 */
    }
    clearAuth()
    navigate(ROUTES.HOME)
  }

  /** 切换账号 = 先登出，再把登录册子翻到登录页。 */
  const handleSwitchAccount = async () => {
    setMenuOpen(false)
    try {
      await logoutApi()
    } catch {
      /* 同上 */
    }
    clearAuth()
    setAuthPage('login')
    setAuthOpen(true)
  }

  /**
   * 分组下拉（2026-12-09）。
   *
   * 12-01 踩过的坑：hover 展开 + click toggle = 自己关自己。
   * 真实鼠标必然先 hover 再按下，toggle 读到的是「已打开」，于是一点就关。
   * 所以这里 click 只负责「打开」，关闭只走两条路：指针移出整组、点页面别处。
   */
  const [openGroup, setOpenGroup] = useState<string | null>(null)
  const closeGroupTimer = useRef<number | null>(null)

  const clearCloseTimer = () => {
    if (closeGroupTimer.current !== null) {
      window.clearTimeout(closeGroupTimer.current)
      closeGroupTimer.current = null
    }
  }

  /** 按钮与面板之间有一道缝，立刻关会在鼠标移过去的半路闪掉，留 140ms。 */
  const scheduleCloseGroup = () => {
    clearCloseTimer()
    closeGroupTimer.current = window.setTimeout(() => setOpenGroup(null), 140)
  }

  useEffect(() => () => {
    if (closeGroupTimer.current !== null) window.clearTimeout(closeGroupTimer.current)
  }, [])

  // 换了页面就把面板收起来，否则跳转后它还挂在顶栏下
  useEffect(() => {
    setOpenGroup(null)
  }, [location.pathname])

  // 点面板和按钮以外的地方收起
  useEffect(() => {
    if (!openGroup) return undefined
    const onDown = (event: PointerEvent) => {
      const target = event.target as Element | null
      if (target?.closest?.('.bm-nav-drop-wrap')) return
      setOpenGroup(null)
    }
    document.addEventListener('pointerdown', onDown)
    return () => document.removeEventListener('pointerdown', onDown)
  }, [openGroup])

  const isActive = (to: string) => {
    if (location.pathname === to) return true
    if (to === ROUTES.BOARDS && location.pathname.startsWith('/community')) return true
    return false
  }

  return (
    <>
      {/* bm-nav：给浅色主题留一个抓手（.paper-light .bm-nav 会把背景换成半透明米白）。
          不直接写主题类，是因为顶栏自己也该有两种皮肤，不该被外层全权决定。 */}
      <nav
        className={cn(
          // 2026-12-01 花蝉：原来 56px 高、纯色块、右侧一个裸用户名，像后台调试条不像官网。
          // 加高到 72px，背景改成半透明 + 毛玻璃，底部一道极淡的分隔线。
          //
          // ⚠ `relative z-40` 不能省：`backdrop-blur-xl` 会让 nav 自己成为层叠上下文，
          // 而 nav 本身 z-index 是 auto。下拉面板在 nav 内部写着 z-50，也只能跟 nav 一起
          // 呆在根层叠的 auto 档 —— 正文 <main> 在 DOM 里排在后面，就把面板整片盖住了。
          // 真实鼠标点「资源 → 资源下载」时命中的是 main，导航根本不触发，表现为「按钮点不了」
          // （2026-12-02 实测 elementFromPoint 返回 MAIN）。overlay 变体自带 fixed z-50 才没这问题。
          'bm-nav bg-ink-900/75 backdrop-blur-xl border-b border-ink/10',
          condensed && 'is-condensed',
          hidden && 'is-hidden',
          // position 只能有一个来源：三个变体互斥，别叠着写（同属性后写的类不一定赢）
          variant === 'overlay'
            ? 'fixed top-0 left-0 right-0 z-50 bm-nav-overlay'
            : sticky
              ? 'sticky top-0 z-40'
              : 'relative z-40',
        )}
      >
        {/* h-14 + overflow-x-auto：11 个导航项在 768–900px 视口下会被挤到「一个字一行」，
            导致顶栏从 56px 撑到 130px、每个项还只剩 49px 宽（实测）。
            改成不换行 + 允许横向滚动：宁可让窄屏横向滑，也不要把中文竖着排。 */}
        <div className="max-w-7xl mx-auto px-6 flex items-center justify-between h-[72px] bm-nav-inner">
          {/* 品牌区：用和首屏大标题同一套书法字，右侧配一行小字英文 —— 顶栏和中央标题气质才对得上。 */}
          <Link to={ROUTES.HOME} className="flex items-baseline gap-3 shrink-0 whitespace-nowrap group">
            <span className="font-calligraphy text-2xl text-text-primary tracking-[0.22em] group-hover:text-ochre transition-colors">
              北冥
            </span>
            <span className="hidden lg:inline text-[10px] tracking-[0.34em] uppercase text-text-muted">
              Beiming
            </span>
          </Link>

          {/* 三栏（2026-12-08）：原来是「品牌靠左 + 全部东西靠右」，中间一大段空、
              右边 11 项加搜索加账户挤成一坨。改成品牌 / 导航 / 账户三段各自定位。 */}
          <div className="flex flex-1 items-center justify-center gap-1 bm-nav-links min-w-0">
            <div className="hidden lg:flex items-center gap-1">
            {NAV_ITEMS.map((item) => {
              if (!item.items) {
                const to = item.to as string
                const active = isActive(to)
                return (
                  <Link
                    key={to}
                    to={to}
                    aria-current={active ? 'page' : undefined}
                    className={`group relative shrink-0 whitespace-nowrap rounded-sm px-3.5 py-2 text-sm
                      transition-colors duration-150
                      focus:outline-none focus-visible:ring-1 focus-visible:ring-ochre/60
                      ${active
                        ? 'text-text-primary'
                        : 'text-nav-muted hover:text-text-primary hover:bg-ink/[0.06]'}`}
                  >
                    {item.label}
                    {/* 悬停/当前项的下划线：未激活时靠 hover 出现，让「可点」这件事自己说出来
                        （2026-12-07 花蝉报「鼠标移上去没有变化和提示」） */}
                    <span
                      className={`pointer-events-none absolute left-3.5 right-3.5 -bottom-0.5 h-[2px] rounded-full
                        bg-ink transition-transform duration-150 origin-left
                        ${active ? 'scale-x-100' : 'scale-x-0 group-hover:scale-x-100'}`}
                    />
                  </Link>
                )
              }

              /* 分组项（内容 / 资源）：指哪开哪；点也只开不关 —— 见上面 openGroup 的注释。 */
              const groupActive = item.items.some((child) => isActive(child.to))
              const open = openGroup === item.label
              return (
                <div
                  key={item.label}
                  className="bm-nav-drop-wrap relative shrink-0"
                  onPointerEnter={() => {
                    clearCloseTimer()
                    setOpenGroup(item.label)
                  }}
                  onPointerLeave={scheduleCloseGroup}
                >
                  <button
                    type="button"
                    aria-haspopup="true"
                    aria-expanded={open}
                    onClick={() => setOpenGroup(item.label)}
                    onFocus={() => {
                      clearCloseTimer()
                      setOpenGroup(item.label)
                    }}
                    className={`group relative inline-flex items-center gap-1 whitespace-nowrap rounded-sm px-3.5 py-2 text-sm
                      transition-colors duration-150
                      focus:outline-none focus-visible:ring-1 focus-visible:ring-ochre/60
                      ${groupActive
                        ? 'text-text-primary'
                        : 'text-nav-muted hover:text-text-primary hover:bg-ink/[0.06]'}`}
                  >
                    {item.label}
                    <ChevronDown
                      className={`h-3 w-3 transition-transform duration-150 ${open ? 'rotate-180' : ''}`}
                      aria-hidden="true"
                    />
                    <span
                      className={`pointer-events-none absolute left-3.5 right-3.5 -bottom-0.5 h-[2px] rounded-full
                        bg-ink transition-transform duration-150 origin-left
                        ${groupActive ? 'scale-x-100' : 'scale-x-0 group-hover:scale-x-100'}`}
                    />
                  </button>

                  {open && (
                    <div className="bm-nav-drop">
                      <div className="rounded-lg panel-ink border border-ink/10 shadow-xl py-1">
                        {item.items.map((child) => {
                          const childActive = isActive(child.to)
                          return (
                            <Link
                              key={child.to}
                              to={child.to}
                              aria-current={childActive ? 'page' : undefined}
                              onClick={() => setOpenGroup(null)}
                              className={`block px-4 py-2 text-sm transition-colors duration-150
                                focus:outline-none focus-visible:ring-1 focus-visible:ring-ochre/60
                                ${childActive
                                  ? 'bg-ink/[0.08] text-text-primary'
                                  : 'text-text-secondary hover:bg-ink/[0.06] hover:text-text-primary'}`}
                            >
                              {child.label}
                            </Link>
                          )
                        })}
                      </div>
                    </div>
                  )}
                </div>
              )
            })}
            </div>

            {/* 考核入口（2026-12-04）：没考过的人在「资源」右边看到它，
                考过就收走 —— 记录挪到个人中心，那儿也能申请重考。
                协助者以上常驻，因为阅卷台也在这页。 */}
            {examGate.show && (
              <Link
                to={ROUTES.EXAM}
                aria-current={isActive(ROUTES.EXAM) ? 'page' : undefined}
                className={`group relative shrink-0 whitespace-nowrap rounded-sm px-3.5 py-2 text-sm
                  transition-colors duration-150
                  focus:outline-none focus-visible:ring-1 focus-visible:ring-ochre/60
                  ${isActive(ROUTES.EXAM)
                    ? 'text-text-primary'
                    : 'text-nav-muted hover:text-text-primary hover:bg-ink/[0.06]'}`}
              >
                {examGate.reviewer ? '考核台' : '考核'}
                {!examGate.reviewer && !examGate.passed && (
                  <span className="absolute right-1.5 top-1.5 h-1.5 w-1.5 rounded-full bg-ochre" aria-hidden="true" />
                )}
                {/* 2026-12-08：原来这一项完全没有悬停下划线、hover 也不给底色，
                    是顶栏里唯一「移上去没反应」的按钮（花蝉报「交互和顶栏其他按钮不一样」）。
                    现在和 NAV_LINKS 用同一套：未激活靠 group-hover 出现，激活常亮。 */}
                <span
                  className={`pointer-events-none absolute left-3.5 right-3.5 -bottom-0.5 h-[2px] rounded-full
                    bg-ink transition-transform duration-150 origin-left
                    ${isActive(ROUTES.EXAM) ? 'scale-x-100' : 'scale-x-0 group-hover:scale-x-100'}`}
                />
              </Link>
            )}

            {/* 站内搜索入口（2026-12-03）：六个直达项不动，搜索单独一枚图标。
                放在 `hidden lg:flex` 链接容器**外面**，窄屏（抽屉模式）与桌面都能看到；
                不用 Link 是因为它只是把用户送去 /search，不需要作为导航目录的一项参与高亮。 */}
            <button
              type="button"
              onClick={() => navigate(ROUTES.SEARCH)}
              aria-label="搜索"
              title="搜索"
              className="ml-1 inline-flex h-9 w-9 shrink-0 items-center justify-center rounded-lg
                text-text-secondary hover:bg-ink/10 hover:text-text-primary transition-colors
                focus:outline-none focus-visible:ring-1 focus-visible:ring-ochre/60"
            >
              <svg
                width="18"
                height="18"
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                strokeWidth="1.8"
                strokeLinecap="round"
                aria-hidden="true"
              >
                <circle cx="10.5" cy="10.5" r="6.5" />
                <path d="M15.5 15.5 20.5 20.5" />
              </svg>
            </button>

          </div>

          {/* 移动端入口：≤1023px 导航收进抽屉，顶栏只留品牌 + 汉堡 + 账户。
              汉堡从品牌旁挪到右侧（2026-12-08）：原来右手要横跨整条顶栏才够得到。 */}
          <button
            type="button"
            onClick={() => setDrawerOpen((v) => !v)}
            aria-label={drawerOpen ? '关闭导航菜单' : '打开导航菜单'}
            aria-expanded={drawerOpen}
            aria-controls="bm-mobile-drawer"
            className="lg:hidden inline-flex items-center justify-center h-9 w-9 shrink-0 rounded-lg
              text-text-secondary hover:text-text-primary hover:bg-ink/10 transition-colors"
          >
            <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round">
              {drawerOpen ? (
                <>
                  <path d="M6 6l12 12" />
                  <path d="M18 6L6 18" />
                </>
              ) : (
                <>
                  <path d="M4 7h16" />
                  <path d="M4 12h16" />
                  <path d="M4 17h16" />
                </>
              )}
            </svg>
          </button>

          {/* 账户区。原来这里还有个橙色「进入服务器」按钮，2026-12-02 花蝉说没必要——
              服务器状态已经在导航里，CTA 重复；未登录时它还会把人引到需要登录的页面。 */}
          <div className="bm-nav-divider ml-2 pl-4 max-lg:ml-2 max-lg:pl-2 border-l border-ink/10 flex items-center gap-3 shrink-0">
              {isAuthenticated ? (
                // 点头像不再直接跳个人页：先出账户下拉，信息一眼看全，
                // 想改资料再点进去。花蝉 2026-12-01 提的。
                <div className="relative bm-account-menu">
                  <button
                    type="button"
                    onClick={() => setMenuOpen((v) => !v)}
                    aria-haspopup="menu"
                    aria-expanded={menuOpen}
                    className="flex items-center gap-2 h-9 pl-1 pr-2.5 rounded-full
                      hover:bg-ink/10 transition-colors"
                  >
                    {avatarUrl ? (
                      <img
                        src={avatarUrl}
                        alt=""
                        className="h-7 w-7 rounded-full border border-ink/10 object-cover"
                      />
                    ) : (
                      <span className="h-7 w-7 rounded-full bg-ink-700 text-text-primary text-[11px] flex items-center justify-center">
                        {(user?.username ?? '?').slice(0, 1).toUpperCase()}
                      </span>
                    )}
                    <span className="text-xs text-text-secondary max-w-[7rem] truncate">
                      {user?.username ?? '用户中心'}
                    </span>
                    <svg
                      width="10"
                      height="10"
                      viewBox="0 0 12 12"
                      className={cn('text-text-muted shrink-0 transition-transform', menuOpen && 'rotate-180')}
                      aria-hidden="true"
                    >
                      <path d="M2 4.5 6 8.5 10 4.5" fill="none" stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" />
                    </svg>
                  </button>

                  {menuOpen && (
                    <div
                      role="menu"
                      className="bm-account-panel absolute right-0 top-full mt-2 w-[19rem] rounded-xl z-50 overflow-hidden
                        panel-ink shadow-2xl border border-ink/15"
                    >
                      {/* 头像和名字都是入口：头像进去顺手拉开换头像，名字只进个人信息页。
                          原来这块只是静态展示，用户点它没反应，只能绕去菜单里找「修改个人信息」。 */}
                      <div className="flex items-center gap-3 px-4 py-3.5 border-b border-ink/10">
                        <Link
                          to={`${ROUTES.PROFILE}?avatar=1`}
                          onClick={() => setMenuOpen(false)}
                          aria-label="个人信息与更换头像"
                          title="个人信息 · 更换头像"
                          className="shrink-0 rounded-full transition-transform hover:scale-105 focus:outline-none focus-visible:ring-2 focus-visible:ring-ochre"
                        >
                          {avatarUrl ? (
                            <img src={avatarUrl} alt="我的头像" className="h-10 w-10 rounded-full border border-ink/10 object-cover" />
                          ) : (
                            <span className="h-10 w-10 rounded-full bg-ink-700 text-text-primary text-sm flex items-center justify-center">
                              {(user?.username ?? '?').slice(0, 1).toUpperCase()}
                            </span>
                          )}
                        </Link>
                        <Link
                          to={ROUTES.PROFILE}
                          onClick={() => setMenuOpen(false)}
                          className="min-w-0 flex-1 group"
                        >
                          <p className="text-sm text-text-primary truncate group-hover:text-ochre transition-colors">
                            {displayName || user?.username}
                          </p>
                          <p className="text-[11px] text-text-muted truncate">@{user?.username}</p>
                        </Link>
                      </div>

                      <dl className="px-4 py-3 space-y-2 text-[11px] leading-5">
                        <div className="flex gap-3">
                          <dt className="w-9 shrink-0 text-text-muted">ID</dt>
                          {/* 对外只展示干支编号（丙午-0014）。内部 userId 是 usr_xxx 长串，
                              露在界面上既难看也没意义；老账号没写 publicId 时再退回原始 ID。 */}
                          <dd
                            className="flex-1 min-w-0 font-mono text-text-secondary truncate select-all"
                            title={user?.publicId ?? user?.userId}
                          >
                            {user?.publicId ?? user?.userId}
                          </dd>
                        </div>
                        <div className="flex gap-3">
                          <dt className="w-9 shrink-0 text-text-muted">邮箱</dt>
                          <dd className="flex-1 min-w-0 text-text-secondary truncate select-all">
                            {user?.email ? (
                              <>
                                {user.email}
                                <span className={user.emailVerified ? 'ml-1 text-[10px] text-emerald-400' : 'ml-1 text-[10px] text-ochre/80'}>
                                  {user.emailVerified ? '已验证' : '未验证'}
                                </span>
                              </>
                            ) : (
                              <span className="text-text-muted">未绑定</span>
                            )}
                          </dd>
                        </div>
                        <div className="flex gap-3">
                          <dt className="w-9 shrink-0 text-text-muted">身份</dt>
                          <dd className="flex-1 text-ochre">{ROLE_LABEL[user?.role ?? 'USER'] ?? '玩家'}</dd>
                        </div>
                      </dl>

                      <div className="border-t border-ink/10 py-1">
                        {/* 后台入口（2026-12-08）：此前全站只有「邀请码页底部」
                            和搜索页两条路能摸到 /admin，花蝉问「后台是不是只能从
                            邀请码管理进」。账号菜单是用户找后台的第一直觉位置，
                            按 HELPER+ 显示（与 router.tsx 的 requiredRole 一致）。 */}
                        {canEnterAdmin && (
                          <button
                            type="button"
                            role="menuitem"
                            onClick={() => { setMenuOpen(false); navigate(ROUTES.ADMIN) }}
                            className="w-full text-left px-4 py-2 text-xs text-ochre
                              hover:bg-ink/10 transition-colors flex items-center justify-between"
                          >
                            后台管理
                            <span aria-hidden="true">→</span>
                          </button>
                        )}
                        <button
                          type="button"
                          role="menuitem"
                          onClick={() => { setMenuOpen(false); navigate(ROUTES.PROFILE) }}
                          className="w-full text-left px-4 py-2 text-xs text-text-secondary
                            hover:bg-ink/10 hover:text-text-primary transition-colors"
                        >
                          修改个人信息
                        </button>
                        <button
                          type="button"
                          role="menuitem"
                          onClick={handleLogout}
                          className="w-full text-left px-4 py-2 text-xs text-text-secondary
                            hover:bg-ink/10 hover:text-text-primary transition-colors"
                        >
                          退出登录
                        </button>
                        <button
                          type="button"
                          role="menuitem"
                          onClick={handleSwitchAccount}
                          className="w-full text-left px-4 py-2 text-xs text-text-secondary
                            hover:bg-ink/10 hover:text-text-primary transition-colors"
                        >
                          切换账号
                        </button>
                      </div>
                    </div>
                  )}
                </div>
              ) : (
                <button
                  onClick={openLogin}
                  className="h-9 px-4 rounded-md border border-ink/20 text-xs text-text-primary
                    hover:border-ochre hover:text-ochre transition-colors"
                >
                  登录
                </button>
              )}
            </div>
        </div>
      </nav>

      {/* 移动端导航抽屉：整宽浮层贴在顶栏下沿，六项竖排、字号放大到能点准。 */}
      {drawerOpen && (
        <>
          <div
            className="scrim z-30 lg:hidden"
            onClick={() => setDrawerOpen(false)}
            aria-hidden="true"
          />
          <div
            id="bm-mobile-drawer"
            className="lg:hidden fixed left-0 right-0 top-[72px] z-40 panel-ink border-b border-ink/10 shadow-2xl"
          >
            <nav className="px-3 py-2 flex flex-col">
              {NAV_ITEMS.map((item) => {
                if (!item.items) {
                  const to = item.to as string
                  const active = isActive(to)
                  return (
                    <Link
                      key={to}
                      to={to}
                      onClick={() => setDrawerOpen(false)}
                      className={`flex items-center justify-between rounded-lg px-3 py-3 text-sm transition-colors ${
                        active ? 'bg-ink/[0.06] text-text-primary' : 'text-text-secondary hover:bg-ink/[0.04]'
                      }`}
                    >
                      <span>{item.label}</span>
                      <span className="text-text-muted" aria-hidden="true">→</span>
                    </Link>
                  )
                }

                /* 抽屉里不折叠：手机上一层层点开太费劲，组名当小标题、子项直接平铺。 */
                return (
                  <div key={item.label} className="mt-1 first:mt-0">
                    <div className="px-3 pt-2 pb-1 text-[11px] tracking-[0.18em] text-text-muted">
                      {item.label}
                    </div>
                    {item.items.map((child) => {
                      const childActive = isActive(child.to)
                      return (
                        <Link
                          key={child.to}
                          to={child.to}
                          onClick={() => setDrawerOpen(false)}
                          className={`flex items-center justify-between rounded-lg px-5 py-3 text-sm transition-colors ${
                            childActive ? 'bg-ink/[0.06] text-text-primary' : 'text-text-secondary hover:bg-ink/[0.04]'
                          }`}
                        >
                          <span>{child.label}</span>
                          <span className="text-text-muted" aria-hidden="true">→</span>
                        </Link>
                      )
                    })}
                  </div>
                )
              })}
              {examGate.show && (
                <Link
                  to={ROUTES.EXAM}
                  onClick={() => setDrawerOpen(false)}
                  className={`flex items-center justify-between rounded-lg px-3 py-3 text-sm transition-colors ${
                    isActive(ROUTES.EXAM) ? 'bg-ink/[0.06] text-text-primary' : 'text-text-secondary hover:bg-ink/[0.04]'
                  }`}
                >
                  <span>{examGate.reviewer ? '考核台' : '考核'}</span>
                  <span className="text-text-muted" aria-hidden="true">→</span>
                </Link>
              )}
            </nav>
          </div>
        </>
      )}

      <AuthBook
        open={authOpen}
        page={authPage}
        onClose={() => setAuthOpen(false)}
        onSwitchToPage={setAuthPage}
      />
    </>
  )
}
