/**
 * 个人档案页 — 先看后改（2026-12-01 重做）
 *
 * 结构取自 Vercel 账户页的三段式（概览 / 活动 / 设置），字段对齐 Wynncraft
 * 的玩家档案（在线状态 · 所在服 · 最近上线 · 总时长），因为 MC 玩家进个人页
 * 最想知道的不是「表单怎么填」，而是「我在这儿是什么样」。
 *
 * 硬约束（docs/api-reference.md）：qqVerified 恒为 false；emailVerified 自
 * 2026-12-01 起是真实状态（SMTP 发码校验通过才 true）。界面必须如实显示，
 * 不许用绿勾掩盖。Minecraft 是「认领」不是「验证」。
 */

import { useEffect, useMemo, useRef, useState } from 'react'
import { PageLayout } from '../../components/layout/PageLayout'
import { LoadingState } from '../../components/feedback/LoadingState'
import { FormField } from '../../components/forms/FormField'
import { useRequest } from '../../hooks/useRequest'
import {
  getMyProfile, uploadAvatar, updateContacts, getMe, sendEmailCode, verifyEmailCode,
  updateDisplayName, updateMyProfile, getMyPlaySessions,
} from '../../api/modules/account'
import type { PlaySession, PlaySessionsView } from '../../api/modules/account'
import { useCurrentUser } from '../../hooks/useCurrentUser'
import { useAuthStore } from '../../store/authStore'
import { Link, useSearchParams } from 'react-router-dom'
import { ROUTES } from '../../constants/routes'
import { usePermissions } from '../../hooks/usePermissions'
import { ApiError } from '../../types/api'
import type { ProfileView } from '../../types/view-models'

const MAX_AVATAR_BYTES = 2 * 1024 * 1024

/** 身份中文名，与顶栏账户下拉共用同一套口径。 */
const ROLE_LABEL: Record<string, string> = {
  OWNER: '服主',
  ADMIN: '管理员',
  HELPER: '协助者',
  USER: '玩家',
}

/** 生电准入方向中文名，与 onboarding 选项同一套口径。 */
const DIRECTION_LABEL: Record<string, string> = {
  GENERAL: '通用',
  REDSTONE: '红石',
  BUILDING: '建筑',
  // 2026-12-08 花蝉定：生电四个方向是红石/建筑/后勤/见习。
  // LATE_GAME 这个后端枚举值不变（题库模板叫「生电服准入考核·后勤向」），
  // 只把显示名从「后期」改成「后勤」。
  LATE_GAME: '后勤',
  TRAINEE: '见习',
  COMMUNITY: '交流',
}

function fmtDuration(seconds: number | null | undefined): string {
  if (!seconds || seconds < 60) return '不到 1 分钟'
  const hours = Math.floor(seconds / 3600)
  const minutes = Math.round((seconds % 3600) / 60)
  if (hours === 0) return `${minutes} 分钟`
  if (minutes === 0) return `${hours} 小时`
  return `${hours} 小时 ${minutes} 分`
}

function fmtClock(iso: string): string {
  const d = new Date(iso)
  return `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`
}

function sameDay(a: Date, b: Date): boolean {
  return a.getFullYear() === b.getFullYear() && a.getMonth() === b.getMonth() && a.getDate() === b.getDate()
}

/** 今天 / 昨天 / 8 月 14 日 —— 玩家读起来比 2026-08-14 快。 */
function dayLabel(iso: string): string {
  const d = new Date(iso)
  const now = new Date()
  if (sameDay(d, now)) return '今天'
  const yesterday = new Date(now)
  yesterday.setDate(now.getDate() - 1)
  if (sameDay(d, yesterday)) return '昨天'
  return `${d.getMonth() + 1} 月 ${d.getDate()} 日`
}

/** 卡片小标题：统一的大写小字，和左栏导航的视觉层级对齐。 */
function CardTitle({ children }: { children: string }) {
  return (
    <h2 className="text-[11px] font-semibold uppercase tracking-[0.12em] text-text-secondary">{children}</h2>
  )
}

/** 一行「标题 + 值」，账号信息卡统一用它，避免每处各写一遍 flex。
 *  2026-12-08：原来是 flex justify-between（标签左、值右对齐），值随标签长度左右浮动，
 *  一列看下来值不从同一条竖线起。改成固定标签列宽的 grid，值统一从同一条竖线起。
 *  2026-12-09：右栏只有 237px，6.5rem 的标签列占掉近一半，「生电服方向」到「未填写」
 *  中间空出 50px，整张卡看着左边挤、右边空。收到 5rem（最长标签 70px 刚好放得下），
 *  gap 16→12，值起点从 120px 提前到 92px，仍保持跨行对齐。 */
function InfoRow({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div className="grid grid-cols-[5rem_minmax(0,1fr)] items-baseline gap-3 py-2 text-sm">
      <dt className="text-text-muted">{label}</dt>
      <dd className="min-w-0 break-all text-text-primary">{children}</dd>
    </div>
  )
}

export function ProfilePage() {
  const user = useCurrentUser()
  const setUser = useAuthStore((s) => s.setUser)
  /** HELPER+ 才显示「进入管理」按钮（与 router.tsx /admin 的 requiredRole 同口径）。 */
  const { hasRole } = usePermissions()
  const canEnterAdmin = hasRole('HELPER')
  const { data, loading, run } = useRequest<ProfileView>()
  const { data: plays, loading: playsLoading, run: runPlays } = useRequest<PlaySessionsView>()

  const fileRef = useRef<HTMLInputElement>(null)
  /** 头像格式提示：只在打开选择器那一刻出现，选完/取消后收起。 */
  const [avatarHint, setAvatarHint] = useState(false)
  const [busy, setBusy] = useState(false)
  const [msg, setMsg] = useState('')
  const [email, setEmail] = useState('')
  /** 验证码是否已发出（发出后才显示输入框）。 */
  const [codeSent, setCodeSent] = useState(false)
  const [code, setCode] = useState('')
  /** 昵称与简介的内联编辑：进页面是只读文本，点「编辑」才变输入框。 */
  const [editingName, setEditingName] = useState(false)
  const [draftName, setDraftName] = useState('')
  const [editingBio, setEditingBio] = useState(false)
  const [draftBio, setDraftBio] = useState('')
  /** 准入方向与整合包标签：同样只读态，点「编辑」才展开。 */
  const [editingIdentity, setEditingIdentity] = useState(false)
  const [draftDirection, setDraftDirection] = useState('')
  const [draftTags, setDraftTags] = useState('')
  const [identityBusy, setIdentityBusy] = useState(false)
  /** 游玩记录默认只铺 10 场，多了折起来 —— 老玩家几十场会把页面拖成一条长带。 */
  const [showAllPlays, setShowAllPlays] = useState(false)

  useEffect(() => { run(() => getMyProfile()) }, [run])
  useEffect(() => { runPlays(() => getMyPlaySessions(1, 20)) }, [runPlays])

  // 进页面必须重新拉一次 /auth/me：登录态里的 user 是登录那一刻的快照，
  // 联系方式（qqNumber/email）在别的设备或后台改过就显示不出来。
  // 2026-12-01 的「存了看不见」就是只刷了 profile、没刷 user。
  useEffect(() => {
    getMe().then(setUser).catch(() => { /* 拉不到就沿用快照，不挡页面 */ })
  }, [setUser])

  // 只在服务端值变化时回填，不会打断正在输入的内容。
  useEffect(() => { setEmail(user?.email ?? '') }, [user?.email])
  useEffect(() => { setDraftBio(data?.bio ?? '') }, [data?.bio])

  const fail = (e: unknown, fallback: string) => setMsg(e instanceof ApiError ? e.message : fallback)

  /** 头像/联系方式都挂在 profile 与 auth 两处，改完两边一起刷。 */
  const refreshBoth = async () => {
    await run(() => getMyProfile())
    setUser(await getMe())
  }

  /** 保存准入方向与整合包标签：逗号/空格分隔，最多 3 个，服务端再校验一次。 */
  const saveIdentity = async () => {
    setIdentityBusy(true)
    setMsg('')
    try {
      const tags = draftTags.split(/[,，\s]+/).map((t) => t.trim()).filter(Boolean).slice(0, 3)
      await updateMyProfile({
        reason: '更新准入方向与整合包服标签',
        reviewDirection: draftDirection || null,
        modpackTags: tags,
      })
      await run(() => getMyProfile())
      setEditingIdentity(false)
      setMsg('已保存')
    } catch (e) {
      fail(e, '保存失败，请稍后重试')
    } finally {
      setIdentityBusy(false)
    }
  }

  /**
   * 打开头像选择器。点开这一下才显示格式要求：选择器本身用 accept 过滤类型，
   * 页面上的提示只是补一句大小上限（服务端仍按魔术字节和 2 MB 复核）。
   */
  const openAvatarPicker = () => {
    setAvatarHint(true)
    fileRef.current?.click()
  }

  /**
   * 从顶栏头像点进来（`/me/profile?avatar=1`）时直接把选择器拉开。
   *
   * 不做这一步的话，点头像只是把人送到个人信息页，还得自己再找「更换头像」——
   * 入口藏在第二次点击后面，用户会以为点了没反应。
   * 参数用完就删掉，刷新页面不该再弹一次。
   */
  const [searchParams, setSearchParams] = useSearchParams()
  // 只认一次：删掉参数会触发重渲染，没有这个标记就会被反复触发或反复取消。
  const avatarAutoOpened = useRef(false)
  useEffect(() => {
    if (avatarAutoOpened.current) return
    if (searchParams.get('avatar') !== '1') return
    avatarAutoOpened.current = true
    // 故意不 clearTimeout：这里要的正是「参数消费掉之后照样弹这一下」。
    // 之前把 timer 写进 cleanup，setSearchParams 一变就把它取消了，选择器永远不出现。
    window.setTimeout(() => openAvatarPicker(), 120)
    const next = new URLSearchParams(searchParams)
    next.delete('avatar')
    setSearchParams(next, { replace: true })
    // openAvatarPicker 每轮渲染都是新引用，放进依赖会重复触发。
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [searchParams, setSearchParams])

  const handleFile = async (file?: File) => {
    if (!file) { setAvatarHint(false); return }
    if (file.size > MAX_AVATAR_BYTES) {
      setMsg('头像不能超过 2 MB')
      if (fileRef.current) fileRef.current.value = ''
      return
    }
    setBusy(true)
    try {
      await uploadAvatar(file)
      // 到这里文件已经在服务端了。下面那句提示必须先落下去：
      // refreshBoth 里任何一个请求（getMyProfile / getMe）抛错都会掉进 catch 显示「上传失败」，
      // 而头像其实早传好了 —— 2026-12-01 花蝉连报三次「上传不了头像」就是这个假失败。
      setMsg('头像已更新')
      window.dispatchEvent(new CustomEvent('beiming:avatar-updated'))
      try {
        await refreshBoth()
      } catch {
        /* 刷新失败不影响上传结果，页面下次进入会自己重新取 */
      }
    } catch (e) {
      fail(e, '上传失败')
    } finally {
      setBusy(false)
      setAvatarHint(false)
      if (fileRef.current) fileRef.current.value = ''
    }
  }

  const handleSaveName = async () => {
    const next = draftName.trim()
    if (!next) { setMsg('昵称不能为空'); return }
    if (next.length > 24) { setMsg('昵称最多 24 个字'); return }
    setBusy(true)
    try {
      await updateDisplayName(next)
      setMsg('昵称已更新')
      setEditingName(false)
      window.dispatchEvent(new CustomEvent('beiming:profile-updated'))
      try { await refreshBoth() } catch { /* 刷新失败不影响保存结果 */ }
    } catch (e) {
      fail(e, '昵称保存失败')
    } finally {
      setBusy(false)
    }
  }

  const handleSaveBio = async () => {
    if (draftBio.length > 1000) { setMsg('简介最多 1000 字'); return }
    setBusy(true)
    try {
      await updateMyProfile({ bio: draftBio, reason: '用户更新简介' })
      setMsg('简介已更新')
      setEditingBio(false)
      try { await refreshBoth() } catch { /* 刷新失败不影响保存结果 */ }
    } catch (e) {
      fail(e, '简介保存失败')
    } finally {
      setBusy(false)
    }
  }

  const handleSaveContacts = async () => {
    // 花蝉 2026-12-01：不要 QQ 号了，只绑 QQ 邮箱。
    const body: { email?: string; reason?: string } = { reason: '用户更新联系方式' }
    if (email.trim()) body.email = email.trim()
    if (!body.email) {
      setMsg('请填邮箱')
      return
    }
    setBusy(true)
    try {
      await updateContacts(body)
      setMsg('联系方式已保存（未验证）')
      // 刷新单独一层：档案接口可能因档案未建/会话抖动抛错，
      // 但保存本身已经成功，不能把它报成「保存失败」（2026-11-30 的假失败）。
      try { await refreshBoth() } catch { /* 刷新失败不影响保存结果 */ }
    } catch (e) {
      fail(e, '保存失败')
    } finally {
      setBusy(false)
    }
  }

  /**
   * 发邮箱验证码。走真 SMTP：后端没配通道会回 43121「mail channel not configured」，
   * 这里如实显示，不假装发出去了。
   */
  const handleSendCode = async () => {
    const target = email.trim()
    if (!target) { setMsg('先填 QQ 邮箱'); return }
    setBusy(true)
    try {
      await sendEmailCode(target)
      setCodeSent(true)
      setMsg('验证码已发到 ' + target + '，10 分钟内有效')
    } catch (e) {
      fail(e, '发送验证码失败')
    } finally {
      setBusy(false)
    }
  }

  /** 校验验证码；通过后后端把 email_verified 置 true。 */
  const handleVerifyCode = async () => {
    const target = email.trim()
    if (!/^\d{6}$/.test(code.trim())) { setMsg('验证码是 6 位数字'); return }
    setBusy(true)
    try {
      await verifyEmailCode(target, code.trim())
      setMsg('邮箱已验证')
      setCodeSent(false)
      setCode('')
      try { await refreshBoth() } catch { /* 刷新失败不影响验证结果 */ }
    } catch (e) {
      fail(e, '验证失败')
    } finally {
      setBusy(false)
    }
  }

  const avatarUrl = data?.avatarUrl ?? null
  /**
   * 首屏标题的取值顺序：档案快照 → 账号显示名 → 用户名。
   *
   * <p>第三档只是兜底，不是常态：`username` 同时是登录名与 MC 昵称（产品决定，
   * 只有 `[A-Za-z0-9_]`），拿它当标题会把中文用户显示成一串英文 id —— 2026-11-26
   * 已经踩过一次。正常路径前两档必有一档命中。
   */
  const displayName = data?.displayName || user?.displayName || user?.username || '未命名'
  const roleLabel = user?.role ? (ROLE_LABEL[user.role] ?? user.role) : '成员'
  /** 对外展示 ID（丙午-0001）；老账号没有 publicId 时回落到内部 usr_ 主键。 */
  const accountId = user?.publicId || user?.userId || ''
  const summary = plays?.summary
  /** 按天分组：同一天的多场会话收在一个日子里，读起来像时间轴。 */
  const dayGroups = useMemo(() => {
    const groups = new Map<string, PlaySession[]>()
    for (const session of plays?.sessions ?? []) {
      const key = dayLabel(session.joinedAt)
      const bucket = groups.get(key)
      if (bucket) bucket.push(session)
      else groups.set(key, [session])
    }
    return [...groups.entries()]
  }, [plays?.sessions])

  const playTotal = dayGroups.reduce((n, [, list]) => n + list.length, 0)
  const visibleDayGroups = useMemo(() => {
    if (showAllPlays || playTotal <= 10) return dayGroups
    const out: typeof dayGroups = []
    let kept = 0
    for (const [day, list] of dayGroups) {
      if (kept >= 10) break
      out.push([day, list.slice(0, 10 - kept)])
      kept += list.length
    }
    return out
  }, [dayGroups, playTotal, showAllPlays])

  return (
    <PageLayout variant="account">
      <div className="mb-5 flex flex-wrap items-start justify-between gap-3">
        <div>
          <h1 className="font-display text-xl text-text-primary">个人档案</h1>
          <p className="mt-1 text-xs text-text-secondary">这是其他玩家在成员名录和社区里看到的你。</p>
        </div>
        {/* 2026-12-08 花蝉：后台入口只放在顶栏账户下拉里不合适 ——
            经常用的功能该有个明面上的按钮。这里按 HELPER+ 显示，
            与 router.tsx 的 requiredRole 同口径。
            2026-12-09 花蝉：描边太弱、看不出是按钮，文案也改成「管理后台」。
            用 btn-ink 而不是赭石实心：赭石底配深字实测只有 3:1，达不到正文 4.5:1；
            btn-ink 是靛蓝底 + 宣纸白（6.91:1），也是项目里既定的主按钮。 */}
        {canEnterAdmin && (
          <Link to={ROUTES.ADMIN} className="btn-ink shrink-0 text-xs">
            管理后台
          </Link>
        )}
      </div>

      {loading && <LoadingState />}

      {/* 一、英雄区：先讲清「你是谁、你现在在不在」 */}
      <section className="panel-ink p-card">
        <div className="flex flex-col gap-5 sm:flex-row sm:items-start">
          <div className="flex flex-col items-center gap-2 sm:items-start">
            {/* 整张头像就是热区：点图和点按钮走同一条路（2026-12-02 花蝉定）。 */}
            <button
              type="button"
              disabled={busy}
              onClick={openAvatarPicker}
              aria-label={avatarUrl ? '更换头像' : '上传头像'}
              title={avatarUrl ? '更换头像' : '上传头像'}
              className="rounded-full transition-opacity hover:opacity-85 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ochre/50 disabled:opacity-60"
            >
              {avatarUrl ? (
                <img
                  src={avatarUrl}
                  alt="我的头像"
                  className="h-20 w-20 rounded-full border border-ink/15 object-cover"
                />
              ) : (
                <span className="grid h-20 w-20 place-items-center rounded-full border border-dashed border-ink/25 text-[11px] text-text-muted">
                  点击上传
                </span>
              )}
            </button>
            <button
              type="button"
              disabled={busy}
              onClick={openAvatarPicker}
              className="text-[11px] text-text-secondary underline decoration-dotted underline-offset-4 transition-colors hover:text-indigo-ink disabled:opacity-50"
            >
              {avatarUrl ? '更换头像' : '上传头像'}
            </button>
            {/* 格式说明只在打开选择器那一刻出现，不在页面上常驻（他嫌丑）。 */}
            {avatarHint && (
              <span className="text-[10px] text-text-muted">
                支持 PNG、JPG、GIF、WebP，单个不超过 2 MB
              </span>
            )}
          </div>

          <div className="min-w-0 flex-1">
            {editingName ? (
              <div className="flex flex-wrap items-center gap-2">
                <input
                  value={draftName}
                  onChange={(e) => setDraftName(e.target.value)}
                  maxLength={24}
                  placeholder="1–24 个字"
                  className="min-w-0 flex-1 rounded-md border border-ink/15 bg-transparent px-3 py-1.5
                    font-display text-lg text-text-primary placeholder:text-text-muted
                    focus:border-indigo/50 focus:outline-none"
                />
                <button
                  type="button"
                  disabled={busy}
                  onClick={handleSaveName}
                  className="rounded-full bg-ochre/12 px-3 py-1 text-xs text-ochre hover:bg-ochre/20 disabled:opacity-50"
                >
                  保存
                </button>
                <button
                  type="button"
                  onClick={() => { setEditingName(false); setDraftName(displayName) }}
                  className="rounded-full border border-ink/15 px-3 py-1 text-xs text-text-secondary hover:border-ink/30"
                >
                  取消
                </button>
              </div>
            ) : (
              <div className="flex flex-wrap items-center gap-2">
                <h2 className="font-display text-2xl text-text-primary">{displayName}</h2>
                <span className="rounded-full border border-ochre/45 bg-ochre/10 px-2 py-0.5 text-[10px] tracking-wider text-ochre">
                  {roleLabel}
                </span>
                {summary?.playingNow && (
                  <span className="inline-flex items-center gap-1.5 rounded-full border border-jade/40 bg-jade/10 px-2 py-0.5 text-[10px] text-jade">
                    <i className="h-1.5 w-1.5 rounded-full bg-jade" />
                    正在「{summary.playingNow.serverName}」游玩
                  </span>
                )}
                <button
                  type="button"
                  onClick={() => { setEditingName(true); setDraftName(displayName) }}
                  className="text-[11px] text-text-secondary underline decoration-dotted underline-offset-4 transition-colors hover:text-indigo-ink"
                >
                  改昵称
                </button>
              </div>
            )}

            <p className="mt-1 text-xs text-text-muted">
              @{user?.username ?? '—'}
              {data?.groupName ? ` · ${data.groupName}` : ''}
            </p>

            {editingBio ? (
              <div className="mt-3">
                <textarea
                  value={draftBio}
                  onChange={(e) => setDraftBio(e.target.value)}
                  rows={3}
                  maxLength={1000}
                  placeholder="一句话介绍自己，比如常玩的服、爱做什么"
                  className="w-full resize-none rounded-md border border-ink/15 bg-transparent px-3 py-2
                    text-sm leading-relaxed text-text-primary placeholder:text-text-muted
                    focus:border-indigo/50 focus:outline-none"
                />
                <div className="mt-2 flex items-center gap-2">
                  <button
                    type="button"
                    disabled={busy}
                    onClick={handleSaveBio}
                    className="rounded-full bg-ochre/12 px-3 py-1 text-xs text-ochre hover:bg-ochre/20 disabled:opacity-50"
                  >
                    保存
                  </button>
                  <button
                    type="button"
                    onClick={() => { setEditingBio(false); setDraftBio(data?.bio ?? '') }}
                    className="rounded-full border border-ink/15 px-3 py-1 text-xs text-text-secondary hover:border-ink/30"
                  >
                    取消
                  </button>
                  <span className="ml-auto text-[10px] text-text-muted">{draftBio.length} / 1000</span>
                </div>
              </div>
            ) : (
              <p className="mt-3 max-w-[52ch] text-sm leading-relaxed text-text-secondary">
                {data?.bio || <span className="text-text-muted">还没有写简介</span>}
                <button
                  type="button"
                  onClick={() => setEditingBio(true)}
                  className="ml-2 text-[11px] text-text-secondary underline decoration-dotted underline-offset-4 transition-colors hover:text-indigo-ink"
                >
                  {data?.bio ? '编辑' : '写一句'}
                </button>
              </p>
            )}
          </div>
        </div>

        <input
          ref={fileRef}
          type="file"
          accept="image/png,image/jpeg,image/gif,image/webp"
          className="hidden"
          onChange={(e) => handleFile(e.target.files?.[0])}
        />
        {msg && <p className="mt-3 text-xs text-cinnabar">{msg}</p>}
      </section>

      {/* 二、指标条：四个数字，再多就成报表了 */}
      <div className="mt-4 grid grid-cols-2 gap-px overflow-hidden rounded-xl border border-ink/10 bg-ink/10 sm:grid-cols-4">
        <div className="bg-surface px-4 py-3">
          <p className="text-[10px] tracking-wider text-text-muted">总游玩</p>
          <p className="mt-1 font-display text-xl text-text-primary">
            {playsLoading ? '—' : fmtDuration(summary?.totalSeconds)}
          </p>
        </div>
        <div className="bg-surface px-4 py-3">
          <p className="text-[10px] tracking-wider text-text-muted">累计上线</p>
          <p className="mt-1 font-display text-xl text-text-primary">
            {playsLoading ? '—' : `${summary?.sessionCount ?? 0} 次`}
          </p>
        </div>
        <div className="bg-surface px-4 py-3">
          <p className="text-[10px] tracking-wider text-text-muted">最近一次</p>
          <p className="mt-1 font-display text-xl text-text-primary">
            {playsLoading ? '—' : (summary?.lastPlayedAt ? dayLabel(summary.lastPlayedAt) : '还没玩过')}
          </p>
        </div>
        <div className="bg-surface px-4 py-3">
          <p className="text-[10px] tracking-wider text-text-muted">官网状态</p>
          <p className="mt-1 font-display text-xl text-text-primary">
            {/* 2026-12-09 花蝉：这里只说「人在不在官网上」，不掺游戏在不在线 ——
                游戏在线是另一件事，昵称旁边那个绿点讲。 */}
            {data?.onlineNow ? <span className="text-jade">在线</span> : <span className="text-text-secondary">离线</span>}
          </p>
        </div>
      </div>

      <div className="mt-4 grid gap-4 lg:grid-cols-[1.5fr_1fr]">
        {/* 三、游玩记录 */}
        <div className="flex flex-col gap-4">
          <section className="panel-ink p-card">
            <div className="flex items-baseline justify-between">
              <CardTitle>游玩记录</CardTitle>
              {!!plays?.total && <span className="text-[10px] text-text-muted">共 {plays.total} 条</span>}
            </div>

            {playsLoading && <p className="mt-4 text-xs text-text-muted">正在读取…</p>}

            {!playsLoading && !plays?.sessions?.length && (
              <div className="mt-4 rounded-lg border border-dashed border-ink/15 px-4 py-6 text-center">
                <p className="text-xs leading-relaxed text-text-secondary">
                  还没有游玩记录。
                  <br />
                  生存服的游玩时长由游戏内 fzsd 数据包上报，官网只负责接收与展示。
                </p>
              </div>
            )}

            {!!dayGroups.length && (
              <div className="mt-4 space-y-5">
                {visibleDayGroups.map(([day, sessions]) => {
                  const totalSeconds = sessions.reduce((sum, s) => sum + (s.durationSeconds ?? 0), 0)
                  return (
                    <div key={day}>
                      <div className="flex items-center gap-2">
                        <span className="rounded-full bg-ink/[0.06] px-2 py-0.5 text-[11px] font-medium tracking-wider text-text-secondary">
                          {day}
                        </span>
                        <span className="h-px flex-1 bg-ink/10" />
                        {totalSeconds > 0 && (
                          <span className="font-display text-xs tabular-nums text-text-primary">
                            {fmtDuration(totalSeconds)}
                          </span>
                        )}
                      </div>
                      <div className="mt-2 space-y-1.5">
                        {sessions.map((session) => {
                          const online = !session.leftAt
                          return (
                            // 一场一行：左侧状态点、中间服务器与时间段、右侧时长。
                            // 不用边框（纸上画线太硬），靠极浅底色区分；在线那场淡绿底。
                            // 状态点用 mt 对齐首行文字，而不是整行垂直居中 —— 两行文字时点会显得下沉。
                            <div
                              key={session.sessionId}
                              className={`flex items-start gap-3 rounded-lg px-3.5 py-3 transition-colors ${
                                online ? 'bg-jade/[0.08]' : 'bg-ink/[0.035] hover:bg-ink/[0.06]'
                              }`}
                            >
                              <span
                                className={`mt-[7px] h-1.5 w-1.5 shrink-0 rounded-full ${online ? 'bg-jade' : 'bg-text-muted/40'}`}
                                aria-hidden="true"
                              />
                              <div className="min-w-0 flex-1">
                                <p className="truncate text-sm text-text-primary">{session.serverName}</p>
                                <p className="mt-0.5 text-[11px] tabular-nums text-text-muted">
                                  {fmtClock(session.joinedAt)} — {online ? '现在' : fmtClock(session.leftAt!)}
                                </p>
                              </div>
                              <span
                                className={`shrink-0 self-center font-display text-sm tabular-nums ${
                                  online ? 'text-jade' : 'text-text-secondary'
                                }`}
                              >
                                {online ? '进行中' : fmtDuration(session.durationSeconds)}
                              </span>
                            </div>
                          )
                        })}
                      </div>
                    </div>
                  )
                })}
                {playTotal > 10 && (
                  <div className="pt-1 text-center">
                    <button
                      type="button"
                      onClick={() => setShowAllPlays((v) => !v)}
                      className="text-xs text-text-secondary underline decoration-dotted underline-offset-4 transition-colors hover:text-indigo-ink"
                    >
                      {showAllPlays ? '收起' : `显示全部 ${playTotal} 场`}
                    </button>
                  </div>
                )}
              </div>
            )}

          </section>

          <section className="panel-ink p-card">
            <CardTitle>我的方向</CardTitle>
            <dl className="mt-2 divide-y divide-ink/10">
              <InfoRow label="生电服方向">
                {data?.reviewDirection
                  ? <span className="text-indigo-ink">{DIRECTION_LABEL[data.reviewDirection] ?? data.reviewDirection}</span>
                  : <span className="text-text-muted">未填写</span>}
              </InfoRow>
              <InfoRow label="整合包服">
                {data?.modpackTags?.length
                  ? <span className="flex flex-wrap gap-1.5">{data.modpackTags.map((t) => (
                      <span key={t} className="rounded border border-ink/15 px-1.5 py-0.5 text-[11px] text-text-secondary">{t}</span>
                    ))}</span>
                  : <span className="text-text-muted">未填写</span>}
              </InfoRow>
            </dl>
            <p className="mt-3 text-[10px] leading-relaxed text-text-muted">
              两项都可以不填：只玩生电就选方向，只玩整合包就写标签，两个都玩就都填，都不玩留空即可。
            </p>
            {data?.memberId && !editingIdentity && (
              <button
                type="button"
                onClick={() => {
                  setDraftDirection(data.reviewDirection ?? '')
                  setDraftTags((data.modpackTags ?? []).join('，'))
                  setEditingIdentity(true)
                }}
                className="mt-3 text-xs text-text-secondary underline decoration-dotted underline-offset-4 transition-colors hover:text-indigo-ink"
              >
                编辑
              </button>
            )}
            {data?.memberId && editingIdentity && (
              <div className="mt-3 grid gap-3">
                <label className="grid gap-1 text-[11px] text-text-secondary">
                  生电服方向
                  <select
                    value={draftDirection}
                    onChange={(e) => setDraftDirection(e.target.value)}
                    className="rounded-md border border-ink/15 bg-transparent px-2.5 py-1.5 text-sm text-text-primary focus:border-indigo/50 focus:outline-none"
                  >
                    <option value="">暂不填</option>
                    {Object.entries(DIRECTION_LABEL).map(([value, label]) => (
                      <option key={value} value={value}>{label}</option>
                    ))}
                  </select>
                </label>
                <label className="grid gap-1 text-[11px] text-text-secondary">
                  整合包服（最多 3 个，逗号分隔）
                  <input
                    value={draftTags}
                    onChange={(e) => setDraftTags(e.target.value)}
                    placeholder="愚者服，终焉决斗"
                    className="rounded-md border border-ink/15 bg-transparent px-2.5 py-1.5 text-sm text-text-primary placeholder:text-text-muted focus:border-indigo/50 focus:outline-none"
                  />
                </label>
                <div className="flex items-center gap-3">
                  <button
                    type="button"
                    onClick={saveIdentity}
                    disabled={identityBusy}
                    className="rounded-md border border-ochre/40 px-3 py-1.5 text-xs text-ochre transition-colors hover:bg-ochre/10 disabled:opacity-50"
                  >
                    {identityBusy ? '保存中…' : '保存'}
                  </button>
                  <button
                    type="button"
                    onClick={() => setEditingIdentity(false)}
                    className="text-xs text-text-muted transition-colors hover:text-text-secondary"
                  >
                    取消
                  </button>
                </div>
              </div>
            )}
            {!data?.memberId && (
              <p className="mt-3 text-[10px] leading-relaxed text-text-muted">
                考核通过、建立成员档案后，就能在这里填方向和标签。
              </p>
            )}
          </section>
        </div>
        {/* 四、账号信息 */}
        <div className="flex flex-col gap-4">
          <section className="panel-ink p-card">
            <CardTitle>账号</CardTitle>
            <dl className="mt-2 divide-y divide-ink/10">
              <InfoRow label="用户名">{user?.username ?? '—'}</InfoRow>
              <InfoRow label="身份">{roleLabel}</InfoRow>
              <InfoRow label="账号 ID">
                <span className="flex min-w-0 items-center gap-1.5">
                  <span
                    className="truncate font-mono text-xs text-text-primary"
                    title={accountId}
                  >{accountId || '—'}</span>
                  {!!accountId && (
                    <button
                      type="button"
                      onClick={() => {
                        void navigator.clipboard?.writeText(accountId)
                        setMsg('账号 ID 已复制')
                      }}
                      className="shrink-0 rounded-full border border-ink/15 px-1.5 py-0.5 text-[9px]
                        text-text-muted transition-colors hover:border-ochre/45 hover:text-ochre"
                    >
                      复制
                    </button>
                  )}
                </span>
              </InfoRow>
            </dl>
          </section>

          <section className="panel-ink p-card">
            <CardTitle>游戏账号</CardTitle>
            <dl className="mt-2 divide-y divide-ink/10">
              <InfoRow label="Minecraft">
                {user?.minecraftName
                  ? <span className="text-indigo-ink">{user.minecraftName}</span>
                  : <Link to="/me/security" className="text-text-secondary transition-colors hover:text-indigo-ink">
                      未认领，去认领 ›
                    </Link>}
              </InfoRow>
              {data?.groupName && <InfoRow label="成员组">{data.groupName}</InfoRow>}
            </dl>
            <p className="mt-3 text-[10px] leading-relaxed text-text-muted">
              Minecraft 账号在「账号安全」页登记。官网只记录你填写的名字，不做游戏内验证。
            </p>
          </section>
        </div>
      </div>

      {/* 五、联系方式：保留原有的真实验证流程，位置下移 */}
      <section className="panel-ink mt-4 p-card">
        <CardTitle>联系方式</CardTitle>
        <p className="mt-2 text-[11px] leading-relaxed text-text-secondary">
          用于登录、找回账号和接收通知。填写 QQ 邮箱后获取验证码，验证通过即生效。
        </p>

        <div className="mt-4 grid gap-3">
          <FormField label="QQ 邮箱">
            <div className="flex items-center gap-2">
              <input
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                placeholder="example@qq.com"
                className="flex-1 rounded-md border border-ink/15 bg-transparent px-3 py-2 text-sm
                  text-text-primary placeholder:text-text-muted focus:border-indigo/50 focus:outline-none"
              />
              <button
                type="button"
                disabled={busy}
                onClick={handleSendCode}
                className="shrink-0 rounded-full border border-ochre/45 px-3 py-1.5 text-xs text-ochre
                  transition-colors hover:border-ochre/75 hover:bg-ochre/10 disabled:opacity-50"
              >
                {codeSent ? '重新发送' : '发送验证码'}
              </button>
            </div>
          </FormField>
          {codeSent && (
            <FormField label="邮箱验证码">
              <div className="flex items-center gap-2">
                <input
                  value={code}
                  onChange={(e) => setCode(e.target.value)}
                  placeholder="6 位数字"
                  inputMode="numeric"
                  maxLength={6}
                  className="flex-1 rounded-md border border-ink/15 bg-transparent px-3 py-2 text-sm
                    text-text-primary placeholder:text-text-muted focus:border-indigo/50 focus:outline-none"
                />
                <button
                  type="button"
                  disabled={busy}
                  onClick={handleVerifyCode}
                  className="shrink-0 rounded-full bg-ochre/12 px-4 py-1.5 text-xs font-medium text-ochre
                    transition-colors hover:bg-ochre/20 disabled:opacity-50"
                >
                  验证
                </button>
              </div>
            </FormField>
          )}
        </div>

        <div className="mt-4 flex flex-wrap items-center gap-3 text-sm">
          <button
            type="button"
            disabled={busy}
            onClick={handleSaveContacts}
            className="rounded-full bg-ochre/12 px-4 py-1.5 text-xs font-medium text-ochre
              transition-colors hover:bg-ochre/20 disabled:opacity-50"
          >
            保存
          </button>
          {user?.email && (
            <span className={user.emailVerified ? 'text-[11px] text-indigo-ink' : 'text-[11px] text-text-muted'}>
              当前邮箱：{user.email}（{user.emailVerified ? '已验证' : '未验证'}）
            </span>
          )}
        </div>

        {msg && <p className="mt-3 text-xs text-cinnabar">{msg}</p>}
      </section>

      {/* 六、安全与偏好：只放入口，不在这页堆表单 */}
      <section className="panel-ink mt-4 p-card">
        <CardTitle>安全与偏好</CardTitle>
        <div className="mt-2 divide-y divide-ink/10">
          <a href="/me/security" className="flex items-center gap-3 py-3 text-sm text-text-primary hover:text-ochre">
            <span className="min-w-0 flex-1">
              <span className="block">密码与登录设备</span>
              <span className="block text-[10px] text-text-muted">改密码、查看并退出其他设备的登录</span>
            </span>
            <span className="text-text-muted">›</span>
          </a>
          <a href="/me/notifications" className="flex items-center gap-3 py-3 text-sm text-text-primary hover:text-ochre">
            <span className="min-w-0 flex-1">
              <span className="block">通知</span>
              <span className="block text-[10px] text-text-muted">白名单结果、考核提醒、社区回复</span>
            </span>
            <span className="text-text-muted">›</span>
          </a>
        </div>
      </section>
    </PageLayout>
  )
}
