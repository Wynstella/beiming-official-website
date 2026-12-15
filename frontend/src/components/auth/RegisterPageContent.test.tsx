/**
 * 注册页内容测试（2026-12-15）：
 *   - 注册成功后应直接进入「入服流程」(/me/onboarding)，而不是关掉册子回首页
 *   - 成功提示先留 800ms 再跳，避免用户觉得「点了没反应」
 *   - 注册失败时停在原地，不跳走
 */
import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { render, screen, cleanup, fireEvent, act } from '@testing-library/react'
import { MemoryRouter, Routes, Route, useLocation } from 'react-router-dom'

const register = vi.fn(async (_b: unknown) => ({
  token: 't-1',
  user: { userId: 'u-1', role: 'USER', username: 'Steve_01' },
}))
const sendRegisterEmailCode = vi.fn(async (_email: string) => ({ sent: true }))

vi.mock('../../api/modules/account', () => ({
  register: (b: unknown) => register(b),
  sendRegisterEmailCode: (e: string) => sendRegisterEmailCode(e),
}))

const login = vi.fn()
vi.mock('../../hooks/useAuth', () => ({
  useAuth: () => ({ login }),
}))

import { RegisterPageContent } from './RegisterPageContent'

function Landing() {
  const loc = useLocation()
  return <div data-testid="landing">{loc.pathname}</div>
}

const onClose = vi.fn()
const onSwitchToLogin = vi.fn()

function renderPage() {
  return render(
    <MemoryRouter initialEntries={['/login']}>
      <Routes>
        <Route
          path="/login"
          element={<RegisterPageContent onClose={onClose} onSwitchToLogin={onSwitchToLogin} />}
        />
        <Route path="/me/onboarding" element={<Landing />} />
        <Route path="/" element={<Landing />} />
      </Routes>
    </MemoryRouter>,
  )
}

function fillForm() {
  fireEvent.change(screen.getByPlaceholderText('昵称（2-24 个字，中文即可）'), { target: { value: '新玩家' } })
  fireEvent.change(screen.getByPlaceholderText('游戏昵称（3-16 位，字母/数字/下划线）'), { target: { value: 'Steve_01' } })
  fireEvent.change(screen.getByPlaceholderText('密码（至少 6 位，含两类字符）'), { target: { value: 'abc123' } })
  fireEvent.change(screen.getByPlaceholderText('QQ 邮箱（如 12345678@qq.com）'), { target: { value: '12345678@qq.com' } })
  fireEvent.change(screen.getByPlaceholderText('邀请码（如 PLAYER-CODE-1）'), { target: { value: 'PLAYER-CODE-1' } })
}

describe('RegisterPageContent 注册', () => {
  beforeEach(() => {
    cleanup()
    register.mockClear()
    register.mockImplementation(async () => ({
      token: 't-1',
      user: { userId: 'u-1', role: 'USER', username: 'Steve_01' },
    }))
    sendRegisterEmailCode.mockClear()
    login.mockClear()
    onClose.mockClear()
  })

  afterEach(() => {
    vi.useRealTimers()
  })

  it('注册成功后 800ms 关册并跳转到 /me/onboarding（不再回首页）', async () => {
    vi.useFakeTimers()
    renderPage()
    fillForm()
    fireEvent.click(screen.getByRole('button', { name: '发送验证码' }))
    await act(async () => {})
    fireEvent.change(screen.getByPlaceholderText('邮箱验证码（6 位数字）'), { target: { value: '123456' } })

    await act(async () => {
      fireEvent.click(screen.getByRole('button', { name: '注册' }))
    })
    expect(register).toHaveBeenCalledTimes(1)
    expect(login).toHaveBeenCalledTimes(1)

    // 还没到 800ms：册子没关，页面还在注册页
    expect(screen.queryByTestId('landing')).toBeNull()
    expect(screen.getByText('注册成功，正在进入…')).toBeInTheDocument()

    await act(async () => {
      vi.advanceTimersByTime(800)
    })
    expect(onClose).toHaveBeenCalledTimes(1)
    expect(screen.getByTestId('landing')).toHaveTextContent('/me/onboarding')
  })

  it('注册失败时停在注册页，不跳走', async () => {
    vi.useFakeTimers()
    register.mockImplementation(async () => {
      throw new Error('邀请码已用尽')
    })
    renderPage()
    fillForm()
    fireEvent.click(screen.getByRole('button', { name: '发送验证码' }))
    await act(async () => {})
    fireEvent.change(screen.getByPlaceholderText('邮箱验证码（6 位数字）'), { target: { value: '123456' } })

    await act(async () => {
      fireEvent.click(screen.getByRole('button', { name: '注册' }))
    })
    await act(async () => {
      vi.advanceTimersByTime(2000)
    })
    expect(onClose).not.toHaveBeenCalled()
    expect(screen.queryByTestId('landing')).toBeNull()
  })
})
