/**
 * 登录页内容 —— 活页手册的第一页。
 *
 * 只是「页内容」，不带遮罩、不带外框：外框（固定杆 + 翻页动画）由 AuthBook 负责。
 * 表单字段与校验规则沿用原来的登录弹窗，没有改动。
 */

import { useState } from 'react'
import { useAuth } from '../../hooks/useAuth'
import { login, loginMfa } from '../../api/modules/account'
import { ApiError } from '../../types/api'
import { describeApiError } from '../../api/errorMessages'
import { img } from '../../constants/images'
import { EntryNoticeSheet } from './EntryNoticeSheet'

interface LoginPageContentProps {
  onClose: () => void
  onSwitchToRegister: () => void
}

export function LoginPageContent({ onClose, onSwitchToRegister }: LoginPageContentProps) {
  const { login: setLogin } = useAuth()
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState('')
  const [loading, setLoading] = useState(false)
  // 两步验证第二段：拿到票据后换成 6 位码输入
  const [mfaTicket, setMfaTicket] = useState('')
  const [mfaCode, setMfaCode] = useState('')

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault()
    setError('')
    setLoading(true)
    try {
      const result = await login({ username, password })
      if ('mfaRequired' in result) {
        setMfaTicket(result.mfaTicket)
        return
      }
      setLogin(result.token, result.user)
      onClose()
    } catch (e) {
      setError(e instanceof ApiError ? describeApiError(e.code, e.message) : '登录失败，请稍后重试')
    } finally {
      setLoading(false)
    }
  }

  const handleMfaSubmit = async (e: React.FormEvent) => {
    e.preventDefault()
    setError('')
    setLoading(true)
    try {
      const result = await loginMfa({ mfaTicket, code: mfaCode.trim() })
      setLogin(result.token, result.user)
      onClose()
    } catch (e) {
      setError(e instanceof ApiError ? describeApiError(e.code, e.message) : '动态码校验失败')
    } finally {
      setLoading(false)
    }
  }

  return (
    // 整页撑满卡片高度（卡片高度由注册页决定，登录页内容比它矮 158px）。
    // 2026-12-08：原来提示用 mt-auto 硬贴底，158px 空白全堆在表单和提示之间，
    // 观感「上重下轻、卡片显得过高」。改成表单块在剩余空间里垂直居中 ——
    // 空白分摊到表单上下，提示仍贴底（等高方案不动，避免换页时露底）。
    <div className="flex h-full flex-col px-8 pt-7 pb-5">
        <img src={img('logo')} alt="" className="auth-logo absolute right-3 top-3" />

        <h2 className="text-xl font-display font-bold text-paper-ink">登录</h2>
        <p className="text-sm text-paper-muted mt-1">登录你的北冥账号</p>

        <div className="flex flex-1 flex-col justify-center">
          {error && (
            <div
              key={error}
              className="bm-error-alert text-sm mb-4 px-3 py-2 rounded-md flex items-start gap-2"
              style={{ color: 'var(--color-danger-paper)', background: 'var(--color-danger-tint)', borderLeft: '3px solid var(--color-danger)' }}
              role="alert"
              aria-live="assertive"
            >
              <span aria-hidden="true" className="bm-error-icon shrink-0">!</span>
              <span className="flex-1">{error}</span>
            </div>
          )}

          {mfaTicket ? (
            <form onSubmit={handleMfaSubmit} className="flex flex-col gap-4">
              <p className="text-sm text-paper-muted">这个账号开了两步验证，输入验证器里的 6 位数字。</p>
              <input
                type="text"
                inputMode="numeric"
                autoComplete="one-time-code"
                value={mfaCode}
                onChange={(e) => setMfaCode(e.target.value.replace(/\D/g, '').slice(0, 6))}
                placeholder="6 位动态码"
                className="auth-input-light"
                required
              />
              <button type="submit" disabled={loading || mfaCode.length !== 6} className="btn-auth-light mt-2">
                {loading ? '校验中...' : '验证'}
              </button>
              <button
                type="button"
                onClick={() => { setMfaTicket(''); setMfaCode(''); setError('') }}
                className="text-xs text-paper-muted underline-offset-2 hover:underline"
              >
                返回重新登录
              </button>
            </form>
          ) : (
            <form onSubmit={handleSubmit} className="flex flex-col gap-4">
              <input type="text" value={username} onChange={(e) => setUsername(e.target.value)} placeholder="用户名" className="auth-input-light" required />
              <input type="password" value={password} onChange={(e) => setPassword(e.target.value)} placeholder="密码" className="auth-input-light" required />
              <button type="submit" disabled={loading} className="btn-auth-light mt-2">
                {loading ? '登录中...' : '登录'}
              </button>
            </form>
          )}

          {!mfaTicket && (
            <p className="text-sm text-paper-muted text-center mt-4">
              还没有账号？{' '}
              <button
                type="button"
                onClick={onSwitchToRegister}
                className="font-medium hover:underline"
                style={{ color: 'var(--color-indigo)' }}
              >
                注册
              </button>
            </p>
          )}
        </div>

        {/* 温馨提示：贴底，注册页翻下来时被一起盖住。
            2026-12-08：上方加一道极细分隔线 —— 表单居中后底部那块空白
            不加线就只像「空着」，加线才读成「页脚」。 */}
        <div className="bm-login-tip pt-4">
          <div className="bm-login-tip-rule" aria-hidden="true" />
          <div className="bm-login-tip-head">
            <span className="bm-login-tip-tag">温馨提示</span>
            <span className="bm-login-tip-sub">进服前先看一眼</span>
          </div>
          <EntryNoticeSheet />
        </div>
    </div>
  )
}