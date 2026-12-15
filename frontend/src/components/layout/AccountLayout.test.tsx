/**
 * 用户中心侧栏导航的角色过滤（2026-12-15 花蝉定）。
 *
 * 「邀请码」这一项只有能发码的人（OWNER / ADMIN）才该看见。普通 USER 进去
 * 恒为空态 —— 后端 `GET /me/invitations` 只返回自己发出的码，而 `createInvitation`
 * 只放行 ADMIN / OWNER，所以这个入口对玩家纯属误导：它会让人以为功能坏了。
 *
 * 守卫与菜单必须同一条件（都按 ADMIN 档），否则会出现「菜单点得到、进去 403」：
 * `ProtectedRoute` 的 `requiredRole="ADMIN"` 与这里 `canIssue` 是同一个判据。
 */
import { describe, it, expect, beforeEach, vi } from 'vitest'
import { render, screen, cleanup } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'

const getMyProfile = vi.fn(async () => ({ avatarUrl: null }))
vi.mock('../../api/modules/account', () => ({ getMyProfile: () => getMyProfile() }))

let currentUser: { role: string; username?: string } | null = { role: 'USER', username: 'x_chengzi' }
vi.mock('../../store/authStore', () => ({
  useAuthStore: () => ({ user: currentUser }),
}))
vi.mock('../../hooks/useCurrentUser', () => ({
  useCurrentUser: () => currentUser,
}))

import { AccountLayout } from './AccountLayout'

function renderAt(path: string) {
  return render(
    <MemoryRouter>
      <AccountLayout pathname={path}>{null}</AccountLayout>
    </MemoryRouter>,
  )
}

describe('AccountLayout 邀请码入口按角色过滤', () => {
  beforeEach(() => {
    cleanup()
    currentUser = { role: 'USER', username: 'x_chengzi' }
  })

  it('普通用户看不到「邀请码」入口 —— 他没有发码权，进去永远是空态', () => {
    renderAt('/me/profile')
    expect(screen.queryByRole('link', { name: /邀请码/ })).toBeNull()
    // 同侧栏其它项照旧在，不能因为过滤把整列搞空（窄屏与侧栏各一个，故用 getAll）。
    expect(screen.getAllByRole('link', { name: /个人档案/ }).length).toBeGreaterThan(0)
  })

  it('管理员能看到「邀请码」入口', () => {
    currentUser = { role: 'ADMIN', username: 'admin' }
    renderAt('/me/profile')
    expect(screen.getAllByRole('link', { name: /邀请码/ }).length).toBeGreaterThan(0)
  })

  it('服主也能看到「邀请码」入口', () => {
    currentUser = { role: 'OWNER', username: 'owner' }
    renderAt('/me/profile')
    expect(screen.getAllByRole('link', { name: /邀请码/ }).length).toBeGreaterThan(0)
  })

  it('HELPER 看不到 —— 他能进后台审核，但没有发码权', () => {
    currentUser = { role: 'HELPER', username: 'helper' }
    renderAt('/me/profile')
    expect(screen.queryByRole('link', { name: /邀请码/ })).toBeNull()
  })
})
