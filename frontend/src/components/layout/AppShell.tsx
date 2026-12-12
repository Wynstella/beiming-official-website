/**
 * 应用壳 — 顶栏 / 后台侧栏 / 社区墨迹背景都在这里，挂在路由之外。
 *
 * 为什么要上移到路由外：页面各自包壳时，切页 = 旧页整体销毁 + 新页整体挂载，
 * 连顶栏和背景一起重建，观感是「整页闪一下」。壳脱离路由后，切页只换 <main> 里的内容，
 * 顶栏 DOM 节点全程不变（用节点身份 + 探针属性验过，不是靠眼睛）。
 *
 * ── 2026-11-29 实测的坑：壳里的 useLocation 不会随路由更新 ──
 * 把壳写成 `<Route element={<AppShell />}>`（无 path 的 layout route）后，
 * 壳内部 `useLocation()` 读到的**永远是首次导航的 pathname**。实测证据：
 * 在壳里挂个探针记录每次渲染的 pathname，从 /admin 点进 /admin/users 再点回，
 * 序列一直是 ['/admin'] —— 壳一次都没重渲染。
 *
 * 所以壳**不能自己判断「我在哪个分区」**，也不能自己记「上一次在哪」。
 * 解法：每条路由在 router.tsx 用 `shell(path, element, direction)` 单独包一层，
 * 分区由 path 直接算出（不经 useLocation），换场方向由 AppRouter 算好传进来。
 *
 * ⚠ 别把方向计算搬回 ShellRoute：它在切页时被整棵重建，`useRef` 每次初始化成
 * 当前路径，永远算不出「变化」，四个跳转会全判成 lateral（实测过）。
 */

import type { ReactNode } from 'react'
import { useLocation } from 'react-router-dom'
import { PublicNav } from './PublicNav'
import { AdminSidebar } from './AdminSidebar'
import { InkWashBg } from '../community/InkWashBg'
import { PixelWatermark } from '../common/PixelWatermark'
import { WaterDropSidebar } from './WaterDropSidebar'
import { SiteFooter } from './SiteFooter'
import { PageErrorBoundary } from './PageErrorBoundary'
import { useState } from 'react'
import { useAuthStore } from '../../store/authStore'
import { cn } from '../../utils/cn'
import type { NavDirection } from '../../app/navDepth'

/** 走后台侧栏布局的路由前缀（admin 与 ops 共用同一套壳） */
const STAFF_PREFIXES = ['/admin', '/ops']

function isStaffPath(pathname: string) {
  return STAFF_PREFIXES.some((prefix) => pathname === prefix || pathname.startsWith(`${prefix}/`))
}

/**
 * 内容区换场容器。
 *
 * 必须挂在**带 path 的路由**里（见文件头那条坑），这样 pathname 变化时它才会重渲染。
 *
 * key 取 pathname：同路径只有 query 变化时不重挂（筛选/翻页不该当成换页）。
 *
 * 只做入场、不做出场。出场要延迟卸载就得自己写状态机；而「离场短于入场」的价值
 * 主要在消掉空白帧，纯入场本来就没有空白帧。入场起点不从 opacity:0 起——
 * 从 0 起顶栏下方会先空一下，比没有动画更刺眼。
 */
export function ShellRoute({ direction, children }: { direction: NavDirection; children: ReactNode }) {
  // direction 由 AppRouter 算好传进来（见 router.tsx 的 shell() 注释）：
  // 本组件在切页时会被整棵重建，自己用 ref 记 prev 是记不住的。
  const { pathname } = useLocation()

  return (
    <>
      {/* 2026-12-01 花蝉：水墨擦过太晃眼，停用。换页只做内容层 5–10px 淡入。 */}
      <div key={pathname} className={cn('content-swap', `content-swap--${direction}`)}>
      {/* 边界挂在这一层：页面写错只白这一块，顶栏/侧栏还在，用户点得走。
          挂在 AppShell 外层就没用了 —— 那时整棵壳跟着一起被卸载，又回到「退不回去」。 */}
      <PageErrorBoundary>{children}</PageErrorBoundary>
      </div>
    </>
  )
}

/**
 * 应用壳。路径由**每条带 path 的路由自己传进来**（`<ShellRoute>` 外面），
 * 壳只负责「长什么样」，不负责「我在哪」。
 */
export function AppShell({ pathname, children }: { pathname: string; children: ReactNode }) {
  const staff = isStaffPath(pathname)
  // 后台菜单抽屉状态；换页自动收起（用渲染期派生，避免 effect 里 setState）
  const [navOpen, setNavOpen] = useState(false)
  const [navPath, setNavPath] = useState(pathname)
  if (navPath !== pathname) {
    setNavPath(pathname)
    setNavOpen(false)
  }
  // 水滴侧栏只在**已登录**的公开页出现；后台已经有 AdminSidebar，不再叠一层。
  const isAuthenticated = useAuthStore((state) => state.isAuthenticated)
  const showWaterDrop = isAuthenticated && !staff
  /**
   * 浅色水墨主题的适用范围（花蝉 2026-11-29 定的）：
   * **登录后的公开页全部用宣纸浅色**，不再只限社区。
   *
   * 判据用「已登录」而不是一个个路径白名单 —— 白名单每加一页就得记得回来补，
   * 漏一页就出现「同一次浏览里两种皮肤」。
   *
   * 为什么后台（/admin /ops）仍然保持深色：那是运维界面，密排表格和高亮状态色
   * 在深底上对比更好，且 AdminSidebar 自成一套。要统一时单独一轮改，别顺手。
   *
   * 未登录时仍用深色 —— 首页那屏是整页视差视觉，浅色会塌掉。
   */
  const paper = isAuthenticated && !staff

  if (staff) {
    return (
      <div className="min-h-screen bg-surface-dark flex flex-col relative isolate">
      {/* 键盘用户第一个 Tab 就能跳过顶栏与侧栏。href 指向 main 的 id，
          main 必须同时有 tabIndex={-1} —— 否则浏览器只滚过去、焦点还留在原地。 */}
      <a href="#main-content" className="skip-link">跳到主内容</a>
        <PixelWatermark pathname={pathname} />
        <PublicNav />
        <div className="flex flex-1 min-h-0">
          <AdminSidebar open={navOpen} onClose={() => setNavOpen(false)} />
          {/* 窄屏抽屉的遮罩：点空白关菜单，和公开区那一套保持一致 */}
          {navOpen && (
            <button
              type="button"
              aria-label="关闭后台菜单"
              className="scrim z-30 lg:hidden"
              onClick={() => setNavOpen(false)}
            />
          )}
          {/* min-w-0：flex 子项默认 min-width:auto，宽表格会把整列顶宽，加它才真的能内滚 */}
          <main id="main-content" tabIndex={-1} className="flex-1 min-w-0 p-4 overflow-auto relative z-10">
            <button
              type="button"
              onClick={() => setNavOpen(true)}
              aria-expanded={navOpen}
              aria-controls="bm-admin-drawer"
              className="lg:hidden mb-3 flex items-center gap-2 rounded-md border border-ink-600/30 px-3 py-1.5 text-sm text-text-secondary"
            >
              <span aria-hidden>☰</span> 后台菜单
            </button>
            {children}
          </main>
        </div>
      </div>
    )
  }

  return (
    /* relative + isolate：给 InkWashBg 的 z-0 建立层叠上下文，
       否则它会跑到父容器背景之后（见 InkWashBg 顶部的层级说明）。 */
    <div className={cn('min-h-screen bg-surface-dark flex flex-col relative isolate', paper && 'paper-light')}>
      {/* 键盘用户第一个 Tab 就能跳过顶栏与侧栏。href 指向 main 的 id，
          main 必须同时有 tabIndex={-1} —— 否则浏览器只滚过去、焦点还留在原地。 */}
      <a href="#main-content" className="skip-link">跳到主内容</a>
      {/* 墨迹晕染：社区原本就有，现在登录后的整片公开区都铺上，浅色纸才有层次 */}
      {paper && <InkWashBg />}
      {/* 像素水印：压在内容之下（main 是 z-10），只在余光里给质地。
          传 pathname 而不是让组件自己 useLocation —— 壳里的 useLocation 不随路由更新
          （见文件头那条坑），传进来才是当前页的真实路径。 */}
      <PixelWatermark pathname={pathname} />
      {/* sticky：登录后滚动时顶栏留在顶上，与未登录首页一致（2026-12-02 花蝉要求） */}
      <PublicNav sticky />
      {/* key=pathname：切页时组件重挂，抽屉状态自然重置（比在 effect 里 setState 干净，也避开 react-hooks/set-state-in-effect） */}
      {showWaterDrop && <WaterDropSidebar key={pathname} />}
      {/* 侧栏在右侧且是覆盖式；正文右侧留出收起态宽度（64 + 16 偏移 + 8 余量），
          避免最右侧内容被压住。左侧不留 —— 侧栏已经不在左边了。 */}
      <main id="main-content" tabIndex={-1} className={cn('flex-1 max-w-7xl mx-auto w-full p-4 relative z-10', showWaterDrop && 'pr-24')}>
        {children}
      </main>
      {/* 页脚承接顶栏不再承载的二级入口（公告/更新日志/活动/日历/素材库），2026-12-02 */}
      <SiteFooter />
    </div>
  )
}
