/**
 * 登录页 — ProtectedRoute 未登录时的落地页
 * 复用 LoginModal / RegisterModal，登录成功后回跳来源页
 */

import { useEffect, useState } from 'react'
import { useLocation, useNavigate } from 'react-router-dom'
import { AuthBook } from '../../components/auth/AuthBook'
import { InkWashBg } from '../../components/community/InkWashBg'
import { useAuthStore } from '../../store/authStore'
import { ROUTES } from '../../constants/routes'

interface LoginLocationState {
  from?: string
}

export function LoginPage() {
  const navigate = useNavigate()
  const location = useLocation()
  const isAuthenticated = useAuthStore((s) => s.isAuthenticated)
  // 登录 / 注册是同一本活页册子的两页（花蝉 2026-11-28 定的）
  const [mode, setMode] = useState<'login' | 'register'>('login')

  const from = (location.state as LoginLocationState | null)?.from ?? ROUTES.HOME

  // 登录成功后回跳来源页；已在登录态直接访问 /login 也回跳
  // 2026-12-15：注册册不在这里抢跳 —— 注册成功后由 RegisterPageContent 在 800ms
  // 提示之后跳 /me/onboarding；这里若立刻 navigate(from) 会先闪一下首页再被带走。
  useEffect(() => {
    if (isAuthenticated && mode === 'login') {
      navigate(from, { replace: true })
    }
  }, [isAuthenticated, from, navigate, mode])

  const close = () => navigate(from, { replace: true })

  return (
    // relative + isolate：给 InkWashBg 的 z-0 一个层叠上下文，
    // 否则它的 fixed 层会落到父容器背景之后（同 AppShell 那处注释）。
    <div
      className="relative isolate min-h-screen overflow-hidden flex items-center justify-center"
      style={{ backgroundColor: 'var(--color-rice-100)' }}
    >
      {/* 2026-12-10 花蝉：背景要能看见，只做虚化。
          底层铺全站同一套水墨晕染（stage 档，比社区页常驻那层深一档），
          虚化交给 .auth-backdrop 的 backdrop-filter。 */}
      <InkWashBg strength="stage" />
      <AuthBook
        open
        page={mode}
        onClose={close}
        onSwitchToPage={setMode}
      />
    </div>
  )
}