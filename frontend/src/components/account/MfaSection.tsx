import { useEffect, useState } from 'react'
import { FormField } from '../forms/FormField'
import { disableMfa, enableMfa, getMfaStatus, setupMfa, type MfaStatus } from '../../api/modules/account'
import { ApiError } from '../../types/api'

/** 账号安全页里的两步验证卡片：状态 → 设置 → 确认 → 恢复码；已开启可关闭。 */
export function MfaSection() {
  const [status, setStatus] = useState<MfaStatus | null>(null)
  const [secret, setSecret] = useState('')
  const [uri, setUri] = useState('')
  const [code, setCode] = useState('')
  const [recoveryCodes, setRecoveryCodes] = useState<string[]>([])
  const [password, setPassword] = useState('')
  const [busy, setBusy] = useState(false)
  const [message, setMessage] = useState('')
  const [error, setError] = useState('')

  useEffect(() => {
    getMfaStatus()
      .then((view) => {
        setStatus(view)
        if (view.pendingSetup) setMessage('上次设置还没确认，继续输入验证器里的 6 位数字即可。')
      })
      .catch(() => setError('两步验证状态读取失败。'))
  }, [])

  async function startSetup() {
    setBusy(true)
    setError('')
    try {
      const result = await setupMfa()
      setSecret(result.secret)
      setUri(result.otpauthUri)
      setMessage('把这个密钥加进验证器（Google Authenticator、1Password 都行），再填下面 6 位数字。')
    } catch (e) {
      setError(e instanceof ApiError ? e.message : '生成密钥失败，请稍后重试。')
    } finally {
      setBusy(false)
    }
  }

  async function confirmEnable(event: React.FormEvent) {
    event.preventDefault()
    if (busy) return
    setBusy(true)
    setError('')
    try {
      const result = await enableMfa(code.trim())
      setRecoveryCodes(result.recoveryCodes)
      setStatus({ enabled: true, pendingSetup: false, recoveryCodesRemaining: result.recoveryCodes.length })
      setSecret('')
      setUri('')
      setCode('')
      setMessage('两步验证已开启。恢复码只显示这一次，请存到密码管理器里。')
    } catch (e) {
      setError(e instanceof ApiError ? e.message : '动态码不对，再试一次。')
    } finally {
      setBusy(false)
    }
  }

  async function confirmDisable(event: React.FormEvent) {
    event.preventDefault()
    if (busy) return
    setBusy(true)
    setError('')
    try {
      await disableMfa(password, code.trim())
      setStatus({ enabled: false, pendingSetup: false, recoveryCodesRemaining: 0 })
      setPassword('')
      setCode('')
      setRecoveryCodes([])
      setMessage('两步验证已关闭，之后登录只用密码。')
    } catch (e) {
      setError(e instanceof ApiError ? e.message : '关闭失败，检查密码和动态码。')
    } finally {
      setBusy(false)
    }
  }

  return (
    <section className="panel-glass p-5 mb-5">
      <div className="flex items-center justify-between gap-3 mb-2">
        <h2 className="font-display text-sm text-ochre">两步验证</h2>
        {status && (
          <span className={`text-[11px] px-2 py-0.5 border ${status.enabled ? 'border-jade/50 text-jade' : 'border-indigo/20 text-muted'}`}>
            {status.enabled ? '已开启' : '未开启'}
          </span>
        )}
      </div>
      <p className="text-xs text-muted mb-3">
        开启后，登录密码通过还要再填一次验证器里的 6 位数字。恢复码用于换手机时登录，只显示一次。
      </p>

      {message && <p className="text-xs text-jade mb-2">{message}</p>}
      {error && <p className="text-xs text-cinnabar mb-2">{error}</p>}

      {status && !status.enabled && (
        <div className="flex flex-col gap-3 max-w-sm">
          {!secret && (
            <button type="button" onClick={startSetup} disabled={busy} className="btn-ink text-xs self-start">
              {busy ? '生成中…' : '开启两步验证'}
            </button>
          )}
          {secret && (
            <form onSubmit={confirmEnable} className="flex flex-col gap-3">
              <div className="text-xs break-all panel-ink p-3">
                <p className="text-muted mb-1">密钥（手动输入用）</p>
                <code className="text-ink">{secret}</code>
                <p className="text-muted mt-2 mb-1">或在验证器里打开</p>
                <code className="text-ink break-all">{uri}</code>
              </div>
              <FormField label="验证器里的 6 位数字">
                <input
                  value={code}
                  onChange={(e) => setCode(e.target.value.replace(/\D/g, '').slice(0, 6))}
                  inputMode="numeric"
                  autoComplete="one-time-code"
                  className="w-full"
                />
              </FormField>
              <button type="submit" disabled={busy || code.length !== 6} className="btn-ink text-xs self-start">
                {busy ? '确认中…' : '确认开启'}
              </button>
            </form>
          )}
        </div>
      )}

      {status?.enabled && (
        <form onSubmit={confirmDisable} className="flex flex-col gap-3 max-w-sm">
          {recoveryCodes.length > 0 && (
            <div className="text-xs panel-ink p-3">
              <p className="text-muted mb-1">恢复码（只显示这一次）</p>
              <div className="grid grid-cols-2 gap-1">
                {recoveryCodes.map((item) => <code key={item} className="text-ink">{item}</code>)}
              </div>
            </div>
          )}
          <p className="text-xs text-muted">剩余恢复码 {status.recoveryCodesRemaining} 个。要关闭两步验证，输入当前密码和一个动态码。</p>
          <FormField label="当前密码">
            <input type="password" value={password} onChange={(e) => setPassword(e.target.value)} className="w-full" required />
          </FormField>
          <FormField label="动态码或恢复码">
            <input value={code} onChange={(e) => setCode(e.target.value.trim())} className="w-full" required />
          </FormField>
          <button type="submit" disabled={busy} className="btn-ink-ghost text-xs self-start">
            {busy ? '关闭中…' : '关闭两步验证'}
          </button>
        </form>
      )}
    </section>
  )
}
