/**
 * 注册页内容 —— 活页手册的第二页。
 *
 * 只是「页内容」，不带遮罩、不带外框：外框（固定杆 + 翻页动画）由 AuthBook 负责。
 * 字段顺序、校验、报错、邀请码等行为与原来的注册弹窗完全一致，只改承载方式。
 */

import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { useAuth } from '../../hooks/useAuth'
import { register, sendRegisterEmailCode } from '../../api/modules/account'
import { ApiError } from '../../types/api'
import { describeApiError } from '../../api/errorMessages'
import { img } from '../../constants/images'
import { ROUTES } from '../../constants/routes'

/**
 * 与后端 AuthModule.validatePassword 对齐的密码判定。
 * 数出现了几类字符：大写、小写、数字、其他符号；要求至少两类。
 * 「abc123」「Abcdef」「abcd!@」都合法；纯数字「123456」和纯字母「abcdef」被拒。
 * 规则来自花蝉 2026-11-26：下限 6 位，任意两类字符即可。
 */
/**
 * 返回密码不合规的具体原因；合规时返回空串。
 * 抽出来是为了「边输边提示」和「提交校验」用同一套判断，
 * 不会出现输入时显示绿色、提交却说不行的情况。
 */
function getPasswordIssue(password: string): string {
  if (password.length === 0) return ''
  if (password.length < 6) return `还差 ${6 - password.length} 位（至少 6 位）`
  if (password.length > 128) return '太长了，最多 128 位'
  const classes = [
    /[A-Z]/.test(password),
    /[a-z]/.test(password),
    /\d/.test(password),
    /[^A-Za-z0-9]/.test(password),
  ].filter(Boolean).length
  if (classes < 2) return '只有一类字符，再加数字、符号或大小写任意一种'
  return ''
}

function isPasswordAcceptable(password: string): boolean {
  return password.length >= 6 && password.length <= 128 && getPasswordIssue(password) === ''
}


interface RegisterPageContentProps {
  onClose: () => void
  onSwitchToLogin: () => void
}

export function RegisterPageContent({ onClose, onSwitchToLogin }: RegisterPageContentProps) {
  const { login: setLogin } = useAuth()
  const navigate = useNavigate()
  // 昵称提到第一位：社区里显示的中文名字
  const [displayName, setDisplayName] = useState('')
  // 用户名即游戏昵称，同一份数据，不再分两个字段
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [invitationCode, setInvitationCode] = useState('')
  // 花蝉 2026-12-01：注册时就绑 QQ 邮箱，以后可以用邮箱登录
  const [email, setEmail] = useState('')
  const [emailCode, setEmailCode] = useState('')
  const [codeSent, setCodeSent] = useState(false)
  const [sendingCode, setSendingCode] = useState(false)
  const [error, setError] = useState('')
  // 记录是哪一类错误，用来把对应的输入框标红（报错条在最上面，
  // 光有文字的话用户不知道是哪一格出的问题）
  const [errorField, setErrorField] = useState<'' | 'displayName' | 'username' | 'password' | 'invitation' | 'email'>('')
  const [ok, setOk] = useState('')
  const [loading, setLoading] = useState(false)

  // 密码规则不合规时的具体说明；为空串表示没问题。
  // 和提交时的校验共用同一套判断，避免「输入时说过、提交又说不过」。
  const passwordIssue = getPasswordIssue(password)
  // 用户名即 MC 昵称，规则同 Minecraft：3-16 位字母数字下划线
  const nameIssue =
    username.length === 0
      ? ''
      : !/^[A-Za-z0-9_]{3,16}$/.test(username)
        ? '游戏昵称需 3-16 位，只能用字母、数字、下划线'
        : ''

  // 注册前发验证码：后端 /auth/email/code 不需要登录态
  const handleSendCode = async () => {
    setError('')
    setErrorField('')
    const trimmed = email.trim()
    if (!/^[1-9][0-9]{4,11}@qq\.com$/.test(trimmed)) {
      setErrorField('email')
      setError('邮箱要填 QQ 邮箱，格式如 12345678@qq.com')
      return
    }
    setSendingCode(true)
    try {
      await sendRegisterEmailCode(trimmed)
      setCodeSent(true)
    } catch (e) {
      setErrorField('email')
      // 43122 = 60 秒内重复请求。说明上一条码已经发出去了，
      // 这时候必须把验证码输入框放出来，否则用户手里的码没地方填。
      if (e instanceof ApiError && e.code === 43122) {
        setCodeSent(true)
      }
      setError(e instanceof ApiError ? describeApiError(e.code, e.message) : '验证码发送失败，请稍后重试')
    } finally {
      setSendingCode(false)
    }
  }

  const handleSubmit = async (e: React.FormEvent) => {
      e.preventDefault()
      setError('')
      setErrorField('')
      // 昵称（中文）—— 社区里显示的名字，后端 2-24 位必填
      const trimmedDisplay = displayName.trim()
      if (trimmedDisplay.length < 2 || trimmedDisplay.length > 24) {
        setErrorField('displayName')
        setError('昵称需 2-24 个字（可填中文）')
        return
      }
      // 用户名 = 游戏昵称，规则与 Minecraft 一致（3-16 位字母数字下划线）。
      // 后端 username 规则宽到 32 位，但这里收紧到 MC 的 16 位，因为二者是同一个值。
      if (!/^[A-Za-z0-9_]{3,16}$/.test(username)) {
        setErrorField('username')
        setError('游戏昵称需 3-16 位，只能用字母、数字、下划线')
        return
      }
      if (!isPasswordAcceptable(password)) {
        setErrorField('password')
        setError('密码需 6-128 位，且至少包含两类字符（字母、数字、符号任选两类）')
        return
      }
      if (invitationCode.trim().length === 0) {
        setErrorField('invitation')
        setError('请填写邀请码')
        return
      }
      // 邮箱必填且必须已验证（花蝉 2026-12-01：注册就绑邮箱，以后能用邮箱登录）
      const trimmedEmail = email.trim()
      if (!/^[1-9][0-9]{4,11}@qq\.com$/.test(trimmedEmail)) {
        setErrorField('email')
        setError('邮箱要填 QQ 邮箱，格式如 12345678@qq.com')
        return
      }
      if (!/^\d{6}$/.test(emailCode.trim())) {
        setErrorField('email')
        setError('请填写邮箱收到的 6 位验证码')
        return
      }
      setLoading(true)
      try {
        // 后端 register 直接返回 accessToken，用不着让用户再登录一次。
        // 游戏账号不在注册阶段绑定（花蝉 2026-11-27 定）：注册时填名字只是声称，
        // 服务端查得到名字存在，并不等于这个人拥有它。绑定挪到个人中心再走验证。
        const result = await register({
          username,
          displayName: trimmedDisplay,
          password,
          invitationCode: invitationCode.trim(),
          email: trimmedEmail,
          emailCode: emailCode.trim(),
        })
        // 一次性邀请码已经用掉了，清掉避免重复提交时撞「邀请码已用尽」
        setInvitationCode('')
        setPassword('')
        setLogin(result.token, result.user)
        // 弹窗别立刻消失：先说一句再关。否则用户会觉得「点了没反应」，
        // 分不清是成功了还是页面卡住。800ms 够读完这行字。
        //
        // 2026-12-15：注册完直接进「入服流程」（/me/onboarding），不再关册回首页。
        // 此前首页没有任何 onboarding 入口，新玩家注册完就迷路，唯一路径是
        // 侧栏「考核」→考核台→下一步卡片→「去完成准入登记」。
        setOk('注册成功，正在进入…')
        window.setTimeout(() => {
          onClose()
          setOk('')
          navigate(ROUTES.ONBOARDING, { replace: true })
        }, 800)
      } catch (e) {
        // 必须把后端的具体原因带出来（邀请码已用尽 / 用户名已占用 / 网络不通），
        // 只说「请稍后重试」等于什么都没说 —— 2026-11-26 花蝉验收时指出的。
        if (e instanceof ApiError) {
          // 按错误码反推是哪个字段的问题，好把那一格标红
          const isInvitation = [43101, 43112, 43113, 43114].includes(e.code)
          setErrorField(isInvitation ? 'invitation' : '')
          setError(describeApiError(e.code, e.message))
        } else {
          setErrorField('')
          setError('注册失败，请稍后重试')
        }
      } finally {
        setLoading(false)
      }
    }

  return (
    <div className="px-8 pt-7 pb-5">
        <img src={img('logo')} alt="" className="auth-logo absolute right-3 top-3" />

        <h2 className="text-xl font-display font-bold text-paper-ink">注册</h2>
        <p className="text-sm text-paper-muted mt-1 mb-6">创建你的北冥账号</p>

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
        {ok && <p className="text-sm mb-4 px-3 py-2 rounded-md" style={{ color: 'var(--color-jade-deep)', background: 'var(--color-jade-tint)' }}>{ok}</p>}

        <form onSubmit={handleSubmit} className="flex flex-col gap-4">
          <input
            type="text"
            value={displayName}
            onChange={(e) => setDisplayName(e.target.value)}
            placeholder="昵称（2-24 个字，中文即可）"
            className="auth-input-light"
            style={errorField === 'displayName' ? { borderColor: 'var(--color-danger)', boxShadow: '0 0 0 1px var(--color-danger-ring)' } : undefined}
            aria-invalid={errorField === 'displayName'}
            required
          />

          <div className="flex flex-col gap-1">
            <input
              type="text"
              value={username}
              onChange={(e) => setUsername(e.target.value)}
              placeholder="游戏昵称（3-16 位，字母/数字/下划线）"
              className="auth-input-light"
              style={
                (username.length > 0 && nameIssue) || errorField === 'username'
                  ? { borderColor: 'var(--color-danger)', boxShadow: '0 0 0 1px var(--color-danger-ring)' }
                  : undefined
              }
              aria-invalid={(username.length > 0 && !!nameIssue) || errorField === 'username'}
              required
            />
            <span className="text-xs" style={{ color: nameIssue ? 'var(--color-danger)' : 'var(--color-paper-muted)' }}>
              {nameIssue || '这个昵称同时是你的登录名和游戏账号名'}
            </span>
          </div>

          <div className="flex flex-col gap-1">
            <input
              type="password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              placeholder="密码（至少 6 位，含两类字符）"
              className="auth-input-light"
              style={
                (password.length > 0 && passwordIssue) || errorField === 'password'
                  ? { borderColor: 'var(--color-danger)', boxShadow: '0 0 0 1px var(--color-danger-ring)' }
                  : undefined
              }
              aria-invalid={(password.length > 0 && !!passwordIssue) || errorField === 'password'}
              aria-describedby="pwd-hint"
              required
            />
            <span
              id="pwd-hint"
              className="text-xs"
              style={{
                color: password.length === 0 ? 'var(--color-paper-muted)' : passwordIssue ? 'var(--color-danger)' : 'var(--color-jade-deep)',
              }}
            >
              {password.length === 0
                ? '至少 6 位，字母 / 数字 / 符号任选两类'
                : passwordIssue
                  ? passwordIssue
                  : '密码可用'}
            </span>
          </div>
          <div className="flex flex-col gap-1">
            <div className="flex gap-2">
              <input
                type="text"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                placeholder="QQ 邮箱（如 12345678@qq.com）"
                className="auth-input-light flex-1"
                style={errorField === 'email' ? { borderColor: 'var(--color-danger)', boxShadow: '0 0 0 1px var(--color-danger-ring)' } : undefined}
                aria-invalid={errorField === 'email'}
                required
              />
              <button
                type="button"
                onClick={handleSendCode}
                disabled={sendingCode}
                className="shrink-0 px-3 text-xs rounded-md border"
                style={{ borderColor: 'var(--color-indigo-border)', color: 'var(--color-indigo)' }}
              >
                {sendingCode ? '发送中…' : codeSent ? '重新发送' : '发送验证码'}
              </button>
            </div>
            <span className="text-xs" style={{ color: 'var(--color-paper-muted)' }}>
              {codeSent ? '验证码已发出，10 分钟内有效' : '注册要绑邮箱，以后可以用邮箱登录'}
            </span>
          </div>

          {codeSent && (
            <input
              type="text"
              value={emailCode}
              onChange={(e) => setEmailCode(e.target.value)}
              placeholder="邮箱验证码（6 位数字）"
              inputMode="numeric"
              maxLength={6}
              className="auth-input-light"
              style={errorField === 'email' ? { borderColor: 'var(--color-danger)', boxShadow: '0 0 0 1px var(--color-danger-ring)' } : undefined}
              required
            />
          )}

          <input
            type="text"
            value={invitationCode}
            onChange={(e) => setInvitationCode(e.target.value)}
            placeholder="邀请码（如 PLAYER-CODE-1）"
            className="auth-input-light"
            style={errorField === 'invitation' ? { borderColor: 'var(--color-danger)', boxShadow: '0 0 0 1px var(--color-danger-ring)' } : undefined}
            aria-invalid={errorField === 'invitation'}
            required
          />

          <button type="submit" disabled={loading} className="btn-auth-light mt-2">
            {loading ? '注册中...' : '注册'}
          </button>
        </form>

        <p className="text-sm text-paper-muted text-center mt-4">
          已有账号？{' '}
          <button type="button" onClick={onSwitchToLogin} className="font-medium hover:underline" style={{ color: 'var(--color-indigo)' }}>登录</button>
        </p>
    </div>
  )
}
