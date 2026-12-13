/**
 * 账号安全页测试：
 *   - 改密码成功 → 显「密码已修改」，请求体带 oldPassword / newPassword
 *   - 改密码失败（ApiError）→ 显示后端 message，不能假报成功
 *   - 绑定游戏昵称前本地校验格式，非法昵称不能把请求发出去
 *   - 绑定成功 → 显「绑定成功」，清空输入
 *   - 已绑定状态 → 出现「解绑」按钮，点了走 unbindMinecraft
 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, cleanup, fireEvent, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { ApiError } from '../../types/api'

const changePassword = vi.fn(async (_body: { oldPassword: string; newPassword: string }) => ({}))
const bindMinecraft = vi.fn(
  async (_body: { minecraftName: string; minecraftPlatform: string }) => ({ ok: true }),
)
const unbindMinecraft = vi.fn(async () => ({ ok: true }))

vi.mock('../../api/modules/account', () => ({
  changePassword: (body: { oldPassword: string; newPassword: string }) => changePassword(body),
  bindMinecraft: (body: { minecraftName: string; minecraftPlatform: string }) => bindMinecraft(body),
  unbindMinecraft: () => unbindMinecraft(),
  getMfaStatus: async () => ({ enabled: false, pendingSetup: false, recoveryCodesRemaining: 0 }),
  setupMfa: async () => ({ secret: 'JBSWY3DPEHPK3PXP', otpauthUri: 'otpauth://totp/x' }),
  enableMfa: async () => ({ enabled: true, recoveryCodes: [] }),
  disableMfa: async () => ({ enabled: false }),
  exportMyData: async () => ({ generatedAt: '2026-12-13T00:00:00Z', userId: 'usr_1', sections: [] }),
}))

let mockUser: Record<string, unknown> | null = { userId: 'usr_1', role: 'USER', username: 'fan', minecraftName: null }
vi.mock('../../hooks/useCurrentUser', () => ({
  useCurrentUser: () => mockUser,
}))

import { SecurityPage } from './SecurityPage'

function renderPage() {
  return render(
    <MemoryRouter>
      <SecurityPage />
    </MemoryRouter>,
  )
}

describe('SecurityPage 账号安全', () => {
  beforeEach(() => {
    cleanup()
    changePassword.mockClear()
    changePassword.mockImplementation(async () => ({}))
    bindMinecraft.mockClear()
    bindMinecraft.mockImplementation(async () => ({ ok: true }))
    unbindMinecraft.mockClear()
    unbindMinecraft.mockImplementation(async () => ({ ok: true }))
    mockUser = { userId: 'usr_1', role: 'USER', username: 'fan', minecraftName: null }
  })

  it('改密码成功后显示「密码已修改」，请求体正确', async () => {
    renderPage()
    // 两个 password input：当前密码在前、新密码在后
    const pwds = document.querySelectorAll('input[type="password"]')
    fireEvent.change(pwds[0], { target: { value: 'OldPass123' } })
    fireEvent.change(pwds[1], { target: { value: 'NewPass456' } })
    fireEvent.click(screen.getByRole('button', { name: '修改密码' }))
    await waitFor(() => expect(changePassword).toHaveBeenCalledTimes(1))
    expect(changePassword.mock.calls[0][0]).toEqual({ oldPassword: 'OldPass123', newPassword: 'NewPass456' })
    await waitFor(() => expect(screen.getByText('密码已修改')).toBeInTheDocument())
  })

  it('改密码失败时显示后端 message，不假报成功', async () => {
    changePassword.mockImplementation(async () => {
      throw new ApiError(40001, '旧密码不正确')
    })
    renderPage()
    const pwds = document.querySelectorAll('input[type="password"]')
    fireEvent.change(pwds[0], { target: { value: 'WrongOld1' } })
    fireEvent.change(pwds[1], { target: { value: 'NewPass456' } })
    fireEvent.click(screen.getByRole('button', { name: '修改密码' }))
    await waitFor(() => expect(screen.getByText('旧密码不正确')).toBeInTheDocument())
    expect(screen.queryByText('密码已修改')).not.toBeInTheDocument()
  })

  it('非法游戏昵称本地拦截，不调绑定接口', async () => {
    renderPage()
    const nameInput = screen.getByPlaceholderText('3-16 位字母、数字或下划线')
    fireEvent.change(nameInput, { target: { value: 'ab' } })
    fireEvent.click(screen.getByRole('button', { name: '绑定' }))
    await waitFor(() =>
      expect(screen.getByText('游戏昵称需 3-16 位，只能用字母、数字、下划线')).toBeInTheDocument(),
    )
    expect(bindMinecraft).not.toHaveBeenCalled()
  })

  it('绑定成功显示「绑定成功」并清空输入', async () => {
    renderPage()
    const nameInput = screen.getByPlaceholderText('3-16 位字母、数字或下划线') as HTMLInputElement
    fireEvent.change(nameInput, { target: { value: 'Steve_01' } })
    fireEvent.click(screen.getByRole('button', { name: '绑定' }))
    await waitFor(() => expect(screen.getByText('绑定成功')).toBeInTheDocument())
    expect(bindMinecraft).toHaveBeenCalledWith({ minecraftName: 'Steve_01', minecraftPlatform: 'MOJANG' })
    expect(nameInput.value).toBe('')
  })

  it('已绑定状态出现「解绑」按钮，点击走 unbindMinecraft', async () => {
    mockUser = {
      userId: 'usr_1',
      role: 'USER',
      username: 'fan',
      minecraftName: 'Steve_01',
      minecraftPlatform: 'MOJANG',
    }
    renderPage()
    expect(screen.queryByPlaceholderText('3-16 位字母、数字或下划线')).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: '解绑' }))
    await waitFor(() => expect(unbindMinecraft).toHaveBeenCalledTimes(1))
    await waitFor(() => expect(screen.getByText('已解绑')).toBeInTheDocument())
  })
})
