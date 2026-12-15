/**
 * 用户中心布局 — 左侧身份卡 + 导航，右侧内容（方案 A，花蝉 2026-12-01 选定）。
 *
 * 为什么放在布局层而不是 ProfilePage 里：
 * 左栏导航要跳到「账号安全」「通知」等其它 /me 页面，如果只写在档案页里，
 * 一点过去左栏就没了，视觉直接断层。挂在路由之外后，切页只换右半边。
 *
 * pathname 由 router 传入而不是 useLocation：AppShell 的注释里记着，
 * 壳内 useLocation 拿到的是首次导航的路径，不会跟着路由更新（2026-11-29 实测）。
 */

import { useEffect, useState } from 'react'
import type { ReactNode } from 'react'
import { Link } from 'react-router-dom'
import {
  User, ShieldCheck, Bell, ClipboardCheck, ClipboardList, Gamepad2, Ticket, FileText, MessageSquare, LifeBuoy,
} from 'lucide-react'
import { ROUTES } from '../../constants/routes'
import { useCurrentUser } from '../../hooks/useCurrentUser'
import { getMyProfile } from '../../api/modules/account'
import { cn } from '../../utils/cn'

/**
 * 用户中心导航。只放真实注册过的 /me 路由，不放 onboarding —— 那是一次性流程页，不是常驻入口。
 *
 * `issueOnly`：只有具备发码权的角色才显示。后端的 `createInvitation` 只放行
 * ADMIN / OWNER，普通 USER 的 `GET /me/invitations` 恒为空——把这个入口摆给玩家，
 * 他能看到的只有一句「没有可显示的邀请码」，看起来就像功能坏了（2026-12-15 花蝉定：收掉）。
 * 判据必须与 `ProtectedRoute requiredRole="ADMIN"` 一致，否则会出现「菜单点得到、进去 403」。
 */
const NAV: { label: string; to: string; icon: typeof User; issueOnly?: boolean }[] = [
  { label: '个人档案', to: ROUTES.PROFILE, icon: User },
  { label: '我的内容', to: ROUTES.MY_CONTENT, icon: FileText },
  { label: '账号安全', to: ROUTES.SECURITY, icon: ShieldCheck },
  { label: '私信', to: ROUTES.MESSAGES, icon: MessageSquare },
  { label: '我的工单', to: ROUTES.MY_TICKETS, icon: LifeBuoy },
  { label: '通知', to: ROUTES.NOTIFICATIONS, icon: Bell },
  { label: '考核', to: ROUTES.MY_EXAMS, icon: ClipboardCheck },
  { label: '白名单', to: ROUTES.MY_WHITELIST, icon: ClipboardList },
  { label: '邀请码', to: ROUTES.MY_INVITATIONS, icon: Ticket, issueOnly: true },
  { label: '游玩记录', to: ROUTES.MY_ATTENDANCE, icon: Gamepad2 },
]

interface AccountLayoutProps {
  pathname: string
  children: ReactNode
}

export function AccountLayout({ pathname, children }: AccountLayoutProps) {
  const user = useCurrentUser()
  const [avatarUrl, setAvatarUrl] = useState<string | null>(null)

  // 头像只在这里取一次：/auth/me 不带 avatarUrl，而左栏在所有 /me 页面共用，
  // 挂在布局上就只发一次请求，不用每个页面各求一遍。
  useEffect(() => {
    let alive = true
    const load = () => {
      getMyProfile()
        .then((profile) => { if (alive) setAvatarUrl(profile.avatarUrl ?? null) })
        .catch(() => { /* 没档案的账号照样能进页面，头像缺省用首字母 */ })
    }
    load()
    window.addEventListener('beiming:avatar-updated', load)
    return () => {
      alive = false
      window.removeEventListener('beiming:avatar-updated', load)
    }
  }, [])

  const name = user?.username ?? '未登录'
  const initial = name.slice(0, 1).toUpperCase()

  // 能发码才显示「邀请码」。和 `ProtectedRoute requiredRole="ADMIN"` 是同一个档次
  // （OWNER rank 3 > ADMIN rank 2），HELPER 恰好不够 —— 它能进后台审核，但没有发码权。
  const canIssue = user?.role === 'OWNER' || user?.role === 'ADMIN'
  const visibleNav = NAV.filter((item) => !item.issueOnly || canIssue)

  return (
    <div className="mx-auto flex w-full max-w-4xl flex-col gap-6 px-4 py-8 lg:flex-row lg:gap-8">
      {/* 用 4xl(896) 不用 5xl(1024)：侧栏展开占右侧 232px，内容再宽输入框右半截会伸到它底下
          （2026-12-01 花蝉提的「部分文本框被遮挡」）。 */}
      {/* 窄屏：横向滚动条，省掉一整套抽屉 */}
      <nav className="flex gap-1.5 overflow-x-auto pb-1 lg:hidden">
        {visibleNav.map(({ label, to, icon: Icon }) => (
          <Link
            key={to}
            to={to}
            className={cn(
              'flex shrink-0 items-center gap-1.5 rounded-full border px-3 py-1.5 text-xs transition-colors',
              pathname === to
                ? 'border-ochre/45 bg-ochre/10 text-ochre'
                : 'border-ink/10 text-text-secondary hover:text-text-primary',
            )}
          >
            <Icon className="h-3.5 w-3.5" strokeWidth={1.6} />
            {label}
          </Link>
        ))}
      </nav>

      <aside className="hidden w-56 shrink-0 lg:block">
        <div className="sticky top-24 space-y-3">
          <div className="panel-ink px-4 py-5 text-center">
            {avatarUrl ? (
              <img
                src={avatarUrl}
                alt=""
                className="mx-auto h-16 w-16 rounded-full border border-ink/15 object-cover"
              />
            ) : (
              <div className="mx-auto grid h-16 w-16 place-items-center rounded-full border border-ink/15 bg-ink/10 font-display text-xl text-text-primary">
                {initial}
              </div>
            )}
            <p className="mt-3 truncate font-display text-base text-text-primary">{name}</p>
            <p className="mt-1 text-[11px] text-text-muted">{user?.role ?? '成员'}</p>
          </div>

          <nav className="panel-ink p-1.5">
            {visibleNav.map(({ label, to, icon: Icon }) => {
              const active = pathname === to
              return (
                <Link
                  key={to}
                  to={to}
                  className={cn(
                    'flex items-center gap-2.5 rounded-md px-3 py-2 text-[13px] transition-colors',
                    active
                      ? 'bg-ochre/12 font-medium text-ochre'
                      : 'text-text-secondary hover:bg-ink/5 hover:text-text-primary',
                  )}
                >
                  <Icon className="h-4 w-4 shrink-0" strokeWidth={1.6} />
                  {label}
                </Link>
              )
            })}
          </nav>
        </div>
      </aside>

      <div className="min-w-0 flex-1">{children}</div>
    </div>
  )
}
