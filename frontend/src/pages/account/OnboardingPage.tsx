/**
 * 入服流程页 —— 只呈现「现在走到哪一步、这一步要做什么、点哪个按钮」。
 *
 * 2026-12-08 重写（花蝉指出的三件事）：
 *
 * ① 「点保存显示 application not found」——不是网络错，是**顺序错**。
 *    旧版无论走到哪一步都把「选择服型与方向 + 保存选择」整块摆在页面上，
 *    而还没登记（applicationId 为 null）时后端 `direction()` 第一行
 *    `requireCurrent(user)` 直接抛 `404 43800 application not found`。
 *    用户看到的就是点一下、绿字报错。
 *    新版按后端 steps 链**只给当前该做的那一件事**，没到那步就没有那个按钮。
 *
 * ② 视觉/交互——旧版是一张卡里堆按钮 + 原生 select，看不出进展也没有层级。
 *    改成左侧竖引导线（步骤 + 状态）+ 右侧只展开当前步，与考核台（ExamPage）
 *    同一套「二加一」骨架，全站口径一致。
 *
 * ③ 方向——花蝉 2026-12-08 定：原版生电服只有四个方向
 *    红石 / 建筑 / 后勤 / 见习。其中 LATE_GAME 的后端枚举值不动（题库模板
 *    叫「生电服准入考核·后勤向」，一直就是后勤），只把前端标签从「后期」改成
 *    「后勤」，并补上各自职责。GENERAL（通用）不再是生电服的方向 ——
 *    它是整合包服走的，选整合包时自动提交 GENERAL。
 */

import { useCallback, useEffect, useMemo, useState } from 'react'
import { Link } from 'react-router-dom'
import { PageLayout } from '../../components/layout/PageLayout'
import { LoadingState } from '../../components/feedback/LoadingState'
import { Seal } from '../../components/common/Seal'
import { InkStroke } from '../../components/common/InkStroke'
import { useRequest } from '../../hooks/useRequest'
import {
  getOnboardingProgress,
  startOnboarding,
  confirmProfile,
  confirmRules,
  chooseDirection,
  advanceOnboarding,
  bindMinecraft,
} from '../../api/modules/account'
import { ApiError } from '../../types/api'
import { FormField } from '../../components/forms/FormField'
import { ROUTES } from '../../constants/routes'
import { DOC_SERVER_RULES } from '../../constants/rulesContent'
import { newIdempotencyKey } from '../../utils/idempotency'
import type { OnboardingProgressView } from '../../types/view-models'

type ServerType = 'SURVIVAL' | 'MODPACK' | 'GUEST'

/**
 * 生电服方向 —— 只有四个（花蝉 2026-12-08 定）。
 *
 * `value` 必须与后端 `OnboardingModule.DIRECTIONS` 一致，不能自己编：
 * 后端认 `REDSTONE / BUILDING / LATE_GAME / TRAINEE` 四个生电方向，
 * 另有 `GENERAL` 专供整合包服（选整合包时前端自动提交，不在此列表中）。
 *
 * `desc` 是花蝉口述的职责分工，别改写成更「专业」的说法 —— 这是他定的分工。
 */
const DIRECTIONS = [
  {
    value: 'REDSTONE',
    label: '红石',
    desc: '设计与优化机器，负责维修与原理层面的问题。',
  },
  {
    value: 'BUILDING',
    label: '建筑',
    desc: '长期规划与建造，负责服内建筑与环境。',
  },
  {
    value: 'LATE_GAME',
    label: '后勤',
    desc: '备货、建造实装机器、配套工程 —— 让机器真正跑起来的人。',
  },
  {
    value: 'TRAINEE',
    label: '见习',
    desc: '最低准入门槛，没有生电基础、想跟着学的新手从这里开始。',
  },
  {
    value: 'COMMUNITY',
    label: '交流',
    desc: '不专攻某一项技术，主要参与群内交流、协助新人、整理分享 —— 花蝉 2026-12-14 新加的第五个方向。',
  },
] as const

const SERVER_TYPES: { value: ServerType; title: string; hint: string }[] = [
  {
    value: 'MODPACK',
    title: '整合包服',
    hint: '只需遵守基本友好合作守则，题目较少；过了通用测试即自动放行白名单。',
  },
  {
    value: 'SURVIVAL',
    title: '原版生电服',
    hint: '需通过生电服服规考核与方向考核，申请时游戏账号必填。',
  },
  {
    value: 'GUEST',
    title: '其他服游客',
    hint: '只是来北冥看看、串门交流的玩家。做一份基础见习问卷即可申请，管理员审核后给 1 天到永久的白名单。',
  },
]

/**
 * 绑定游戏内 ID 用的平台下拉 —— 与账号安全页同一套（顺序：正版 > LittleSkin > 北冥 > 离线）。
 * 后端 `PUT /api/v1/auth/me/minecraft-binding` 的 Platform 枚举就是这四个。
 */
const MC_PLATFORMS = [
  { value: 'MOJANG', label: 'Mojang 正版' },
  { value: 'LITTLESKIN', label: 'LittleSkin 外置登录' },
  { value: 'BEIMING', label: '北冥皮肤站' },
  { value: 'OFFLINE', label: '离线服' },
] as const

/** 后端步骤 key → 人话。只在会停在上面的几步。 */
const STEP_LABELS: Record<string, string> = {
  ACCOUNT_READY: '注册账号',
  MINECRAFT_BOUND: '绑定游戏内 ID',
  PROFILE_CONFIRMED: '确认个人资料',
  RULES_CONFIRMED: '确认服务器守则',
  GENERAL_EXAM_PASSED: '通用测试',
  DIRECTION_SELECTED: '选择服型与方向',
  EXAM_READY: '方向考核',
  WHITELIST_READY: '入服申请与白名单',
}

const stepLabel = (key?: string | null) => (key ? STEP_LABELS[key] ?? key : '——')

/**
 * 服务器守则正文在官方文档站，前端没有独立的 /rules 路由。
 * 后端 `rules.guideRoute` 返回的是 "/rules" —— 那个地址点下去就是 404。
 * 用 constants/rulesContent.ts 里那份（它也是登录页「入服须知」用的同一地址），
 * 别在这里另写一份，免得两处漂移。
 */
const RULES_DOC_URL = DOC_SERVER_RULES

const STATUS_LABELS: Record<string, string> = {
  NOT_STARTED: '尚未开始',
  IN_PROGRESS: '进行中',
  SUBMITTED: '已提交',
  READY_FOR_EXAM: '待考核',
  WAITING_EXAM: '待考核',
  BLOCKED: '已冻结',
  COMPLETED: '已完成',
  CANCELLED: '已取消',
}

export function OnboardingPage() {
  const { data, loading, error, run } = useRequest<OnboardingProgressView>()
  const [serverType, setServerType] = useState<ServerType>('SURVIVAL')
  const [direction, setDirection] = useState<string>('REDSTONE')
  const [busy, setBusy] = useState(false)
  /** 成功用 jade、失败用 cinnabar —— 旧版一律 text-jade，报错看着像成功。 */
  const [msg, setMsg] = useState<{ tone: 'ok' | 'err'; text: string } | null>(null)
  /** 绑定游戏内 ID 的内嵌表单（2026-12-15 方案 A：MINECRAFT_BOUND 步骤要有前端 UI）。 */
  const [mcName, setMcName] = useState('')
  const [mcPlatform, setMcPlatform] = useState<(typeof MC_PLATFORMS)[number]['value']>('MOJANG')
  const [bindMsg, setBindMsg] = useState('')

  const refresh = useCallback(() => {
    run(() => getOnboardingProgress())
  }, [run])

  useEffect(() => {
    refresh()
  }, [refresh])

  const stepDone = useCallback(
    (key: string) =>
      (data?.steps ?? []).find((step) => step.key === key)?.status === 'COMPLETED',
    [data?.steps],
  )

  const hasApplication = Boolean(data?.applicationId)
  // 后端 progress 恒返回 8 条步骤；拿不到 MINECRAFT_BOUND 这一条（老载荷/局部 mock）时不拦人，
  // 按「已绑定」处理，别把老用户挡在绑定表单上。
  const boundStep = (data?.steps ?? []).find((step) => step.key === 'MINECRAFT_BOUND')
  const boundDone = boundStep ? boundStep.status === 'COMPLETED' : true
  const profileDone = stepDone('PROFILE_CONFIRMED')
  const rulesDone = stepDone('RULES_CONFIRMED')
  const generalDone = stepDone('GENERAL_EXAM_PASSED')
  /** DIRECTION_SELECTED 完成 = 已选过服型与方向（后端在保存后置 COMPLETED）。 */
  const directionDone = stepDone('DIRECTION_SELECTED')

  /**
   * 当前该做的这一步。顺序与后端 `OnboardingModule.steps()` 完全一致 ——
   * 这里硬排一遍是因为后端给的是 8 条线，玩家看不出「哪条是我现在要动的」。
   */
  const memberExists = data?.nextAction?.step === 'MEMBER_EXISTS'
  const phase = useMemo(() => {
    // 已是成员（后端 nextAction.step=MEMBER_EXISTS，2026-12-16）：入服流程已走完，
    // 不能再给「开始登记」之类入口——点了必然吃 409/43812。
    if (memberExists) return 'done' as const
    if (!hasApplication) return 'start' as const
    // 2026-12-15：MINECRAFT_BOUND 原来没有前端步骤 —— 未绑定用户直接看到「确认个人资料」，
    // 点下去吃 409/43813。绑定放在这一步内嵌完成（走 PUT /auth/me/minecraft-binding）。
    if (!boundDone) return 'bind' as const
    if (!profileDone) return 'profile' as const
    if (!rulesDone) return 'rules' as const
    if (!generalDone) return 'exam' as const
    if (!directionDone) return 'direction' as const
    return 'done' as const
  }, [memberExists, hasApplication, boundDone, profileDone, rulesDone, generalDone, directionDone])

  /** 左侧引导线的五段 —— 与右栏五个 phase 一一对应，名字必须一致。 */
  const timeline = useMemo(
    () => [
      {
        key: 'start',
        label: '准入登记',
        done: hasApplication,
        note: hasApplication ? '已登记' : '第一步',
      },
      {
        key: 'bind',
        label: '绑定游戏内 ID',
        done: boundDone,
        note: boundDone ? '已绑定' : hasApplication ? '待完成' : '先完成上一步',
      },
      {
        key: 'profile',
        label: '确认个人资料',
        done: profileDone,
        note: profileDone ? '已确认' : hasApplication ? '待完成' : '先完成上一步',
      },
      {
        key: 'rules',
        label: '确认服务器守则',
        done: rulesDone,
        note: rulesDone ? '已确认' : profileDone ? '待完成' : '先完成上一步',
      },
      {
        key: 'exam',
        label: '通用测试',
        done: generalDone,
        // 通用卷允许在登记完成前就考（历史数据里有这种人），所以「已通过」可能
        // 早于前面的步骤出现。说清「可提前考」，免得玩家以为流程错乱。
        note: generalDone ? '已通过（可提前考）' : rulesDone ? '待参加' : '可提前参加',
      },
      {
        key: 'split',
        label: '选服型与方向',
        done: directionDone,
        note: directionDone ? '已选择' : generalDone ? '待选择' : '通过通用测试后开放',
      },
    ],
    [hasApplication, boundDone, profileDone, rulesDone, generalDone, directionDone],
  )

  /**
   * phase → 左栏哪一条高亮。
   * 注意：`done`（全部走完）时停在最后一条，不回绕 —— 回绕会让人以为又要重选。
   */
  const currentTimelineKey =
    phase === 'start'
      ? 'start'
      : phase === 'bind'
        ? 'bind'
        : phase === 'profile'
        ? 'profile'
        : phase === 'rules'
          ? 'rules'
          : phase === 'exam'
            ? 'exam'
            : 'split'

  const currentIndex = Math.max(
    0,
    timeline.findIndex((t) => t.key === currentTimelineKey),
  )

  const busyWrap = async (fn: () => Promise<unknown>, okText: string) => {
    setBusy(true)
    setMsg(null)
    try {
      await fn()
      setMsg({ tone: 'ok', text: okText })
      refresh()
    } catch (e) {
      // 后端的 message 是英文（"application not found"）——照原样显示，别瞎猜中文，
      // 但要标成错误色，不能像旧版那样绿油油地写着像成功。
      setMsg({ tone: 'err', text: e instanceof Error ? e.message : '操作失败' })
    } finally {
      setBusy(false)
    }
  }

  const handleStart = () =>
    busyWrap(() => startOnboarding(), '准入登记已建立，下一步绑定游戏内 ID。')

  /**
   * 绑定游戏内 ID（2026-12-15）：复用账号安全页同一个接口 `PUT /auth/me/minecraft-binding`。
   * 昵称规则与 Minecraft 一致：3-16 位字母数字下划线；不合格本地拦下，不浪费一次请求。
   */
  const handleBind = async () => {
    setBindMsg('')
    const name = mcName.trim()
    if (!/^[A-Za-z0-9_]{3,16}$/.test(name)) {
      setBindMsg('游戏昵称需 3-16 位，只能用字母、数字、下划线')
      return
    }
    setBusy(true)
    try {
      await bindMinecraft({ minecraftName: name, minecraftPlatform: mcPlatform })
      setMcName('')
      setMsg({ tone: 'ok', text: '游戏内 ID 已绑定。' })
      refresh()
    } catch (e) {
      // 43102 = 该平台查不到这个名字；把后端原因带出来，别只说「绑定失败」
      setBindMsg(e instanceof ApiError ? e.message : '绑定失败，请稍后重试')
    } finally {
      setBusy(false)
    }
  }

  const handleConfirmProfile = () =>
    busyWrap(
      () => confirmProfile({ confirmed: true, idempotencyKey: newIdempotencyKey() }),
      '个人资料已确认。',
    )

  const handleConfirmRules = () =>
    busyWrap(
      () =>
        confirmRules({
          confirmed: true,
          ruleContentId: data?.rules?.ruleContentId ?? 'rule-current',
          ruleVersion: data?.rules?.ruleVersion ?? '',
          idempotencyKey: newIdempotencyKey(),
        }),
      '服务器守则已确认。',
    )

  /**
   * 保存服型与方向。
   *
   * ⚠ 2026-12-15 真 bug：`PATCH /me/direction` **只保存选择、不改状态**，把流程推到
   * `READY_FOR_EXAM` 的唯一动作是 `POST /me/advance`。旧代码只调 direction，
   * 全仓没有任何地方调 advance —— onboarding 永远停在 `IN_PROGRESS`，
   * 方向卷那一步的步骤链也永远不前进，玩家走到「前往考核」就卡死。
   *
   * 两步不能合并成一个接口（后端把它们分开是有意的：direction 可以重选、advance 是锁定），
   * 所以这里顺序调，方向存失败就不 advance（免得把半截状态推给后端）。
   */
  const handleChooseDirection = () =>
    busyWrap(
      async () => {
        // 2026-12-15 方案 A：游客（GUEST）方向固定为见习 TRAINEE，不显示五个方向让游客挑；
        // 后端 PATCH /me/direction 对 GUEST + 非 TRAINEE 回 400/40001。
        await chooseDirection({
          reviewDirection:
            serverType === 'MODPACK' ? 'GENERAL' : serverType === 'GUEST' ? 'TRAINEE' : direction,
          serverType,
          idempotencyKey: newIdempotencyKey(),
        })
        // 方向存成功后才推进；这一步会把服型锁定、状态转 READY_FOR_EXAM
        // （整合包是 READY_FOR_WHITELIST，可以直接去交申请）。
        await advanceOnboarding()
      },
      serverType === 'MODPACK'
        ? '已保存。整合包服通过通用测试即放行白名单。'
        : serverType === 'GUEST'
          ? '已保存。接下来完成见习方向卷，再等管理员审核。'
          : '已保存。接下来完成方向考核。',
    )

  const currentHint = SERVER_TYPES.find((t) => t.value === serverType)?.hint ?? ''

  /** 左栏圆点：已完成＝实心玉色、当前＝赭石带光环、未开放＝空心灰。 */
  const dotTone = (done: boolean, isCurrent: boolean) =>
    done
      ? 'border-jade bg-jade'
      : isCurrent
        ? 'border-ochre bg-ochre ring-4 ring-ochre/15'
        : 'border-ink/20 bg-surface'

  const cardTone = (active: boolean) =>
    active
      ? 'border-ochre bg-ochre/[0.07]'
      : 'border-ink/12 hover:border-ink/25 hover:bg-ink/[0.03]'

  return (
    <PageLayout variant="account">
      <div className="mb-6">
        <div className="mb-2 flex items-center gap-3">
          <Seal text="入" />
          <h1 className="font-display text-2xl text-indigo">入服流程</h1>
        </div>
        <InkStroke />
      </div>

      {loading && !data && <LoadingState text="正在读取入服进度…" />}
      {error && !data && (
        <div className="panel-ink p-4">
          <p className="text-sm text-cinnabar">
            读取进度失败：{error instanceof Error ? error.message : '请稍后重试'}
          </p>
          <button type="button" onClick={refresh} className="btn-ink mt-3 text-xs">
            重试
          </button>
        </div>
      )}

      {data && (
        <>
          <div className="mb-3 flex flex-wrap items-baseline justify-between gap-2">
            <p className="text-sm text-text-primary">
              当前进度：
              <span className="font-display text-indigo">
                {timeline[currentIndex]?.label ?? stepLabel(data.currentStep)}
              </span>
              <span className="ml-2 text-xs text-text-muted">
                {STATUS_LABELS[data.status ?? ''] ?? data.status ?? '——'}
              </span>
            </p>
            <p className="text-xs text-text-muted">
              第 {currentIndex + 1} 步 / 共 {timeline.length} 步
            </p>
          </div>

          <section className="panel-ink relative overflow-hidden p-5">
            <span
              aria-hidden="true"
              className="pointer-events-none absolute -right-1 -bottom-7 select-none font-display text-[104px] leading-none text-ink/[0.035]"
            >
              入
            </span>

            <div className="grid gap-6 lg:grid-cols-[240px_1fr] lg:gap-10">
              {/* 左：竖引导线。 */}
              <ol className="relative">
                {timeline.map((item, index) => {
                  const isCurrent = item.key === currentTimelineKey
                  return (
                    <li
                      key={item.key}
                      className={`relative pl-6 ${index === timeline.length - 1 ? '' : 'pb-6'}`}
                    >
                      {index !== timeline.length - 1 && (
                        <span
                          aria-hidden="true"
                          className="absolute left-[5px] top-[18px] bottom-0 w-px bg-ink/15"
                        />
                      )}
                      <span
                        aria-hidden="true"
                        className={`absolute left-0 top-[6px] h-[11px] w-[11px] rounded-full border-2 ${dotTone(item.done, isCurrent)}`}
                      />
                      <p
                        className={`text-sm ${
                          isCurrent
                            ? 'font-display font-medium text-text-primary'
                            : item.done
                              ? 'text-text-secondary'
                              : 'text-text-muted'
                        }`}
                      >
                        {item.label}
                      </p>
                      <p
                        className={`mt-0.5 text-[11px] ${
                          isCurrent ? 'text-ochre' : item.done ? 'text-jade' : 'text-text-muted'
                        }`}
                      >
                        {item.note}
                      </p>
                    </li>
                  )
                })}
              </ol>

              {/* 右：只放当前这一步的说明与唯一主操作。 */}
              <div className="min-w-0">
                <p className="text-[11px] tracking-[0.18em] text-ochre">第 {currentIndex + 1} 步</p>

                {phase === 'start' && (
                  <>
                    <h2 className="mt-2 font-display text-lg text-text-primary">建立准入登记</h2>
                    <p className="mt-2 max-w-prose text-[13.5px] leading-[2.2] text-text-secondary">
                      登记不涉及人工审核，提交后立即生效 —— 之后才能确认资料、参加通用测试。
                      此前点任何「保存」都会失败，因为系统里还没有你的申请记录。
                    </p>
                    <button
                      type="button"
                      onClick={handleStart}
                      disabled={busy}
                      className="btn-ink mt-5 text-sm disabled:opacity-40"
                    >
                      {busy ? '正在建立…' : '开始准入登记'}
                    </button>
                  </>
                )}

                {phase === 'bind' && (
                  <>
                    <h2 className="mt-2 font-display text-lg text-text-primary">绑定游戏内 ID</h2>
                    <p className="mt-2 max-w-prose text-[13.5px] leading-[2.2] text-text-secondary">
                      选平台、填游戏昵称，服务端会按平台去查 UUID。绑定完成后才能确认个人资料。
                    </p>
                    <div className="mt-4 flex flex-wrap items-end gap-3">
                      <FormField label="平台">
                        <select
                          value={mcPlatform}
                          onChange={(e) =>
                            setMcPlatform(e.target.value as (typeof MC_PLATFORMS)[number]['value'])
                          }
                          className="bg-surface-dark border border-ink-600 text-text-primary px-3 py-1 text-sm rounded-md outline-none focus:border-indigo"
                        >
                          {MC_PLATFORMS.map((p) => (
                            <option key={p.value} value={p.value}>{p.label}</option>
                          ))}
                        </select>
                      </FormField>
                      <FormField label="游戏昵称">
                        <input
                          type="text"
                          value={mcName}
                          onChange={(e) => setMcName(e.target.value)}
                          placeholder="3-16 位字母数字下划线"
                          className="bg-surface-dark border border-ink-600 text-text-primary px-3 py-1 text-sm rounded-md outline-none focus:border-indigo w-56"
                        />
                      </FormField>
                      <button
                        type="button"
                        onClick={() => void handleBind()}
                        disabled={busy}
                        className="btn-ink text-sm disabled:opacity-40"
                      >
                        {busy ? '绑定中…' : '绑定游戏内 ID'}
                      </button>
                    </div>
                    {bindMsg && (
                      <p role="status" className="mt-3 text-xs text-cinnabar">{bindMsg}</p>
                    )}
                    <p className="mt-3 text-[11px] text-text-muted">
                      绑定错了？之后可在
                      <Link to={ROUTES.SECURITY} className="mx-1 underline underline-offset-2 hover:text-indigo">
                        账号安全
                      </Link>
                      里解绑重绑。
                    </p>
                  </>
                )}

                {phase === 'profile' && (
                  <>
                    <h2 className="mt-2 font-display text-lg text-text-primary">确认个人资料</h2>
                    <p className="mt-2 max-w-prose text-[13.5px] leading-[2.2] text-text-secondary">
                      确认两件事：显示名、绑定的游戏内 ID。进服以这份为准。
                    </p>
                    <dl className="mt-4 space-y-1.5 rounded-md bg-ink/[0.03] px-4 py-3 text-xs">
                      <div className="flex justify-between gap-4">
                        <dt className="text-text-muted">显示名</dt>
                        <dd className="text-text-primary">{data.displayNameSnapshot ?? '——'}</dd>
                      </div>
                      <div className="flex justify-between gap-4">
                        <dt className="text-text-muted">游戏内 ID</dt>
                        <dd className="text-text-primary">
                          {data.minecraftBindingSnapshot?.minecraftId ?? '——'}
                        </dd>
                      </div>
                    </dl>
                    <div className="mt-5 flex flex-wrap items-center gap-4">
                      <button
                        type="button"
                        onClick={handleConfirmProfile}
                        disabled={busy}
                        className="btn-ink text-sm disabled:opacity-40"
                      >
                        {busy ? '提交中…' : '确认并继续'}
                      </button>
                      <Link
                        to={ROUTES.PROFILE}
                        className="text-xs text-text-muted underline-offset-2 hover:text-indigo hover:underline"
                      >
                        资料有误？去个人档案修改
                      </Link>
                    </div>
                  </>
                )}

                {phase === 'rules' && (
                  <>
                    <h2 className="mt-2 font-display text-lg text-text-primary">
                      阅读并确认服务器守则
                    </h2>
                    <p className="mt-2 max-w-prose text-[13.5px] leading-[2.2] text-text-secondary">
                      这是加入服务器前必须确认的规则。没读完就确认，之后违规一样按服规处理。
                    </p>
                    <div className="mt-4 flex flex-wrap items-center gap-3">
                      <a
                        href={RULES_DOC_URL}
                        target="_blank"
                        rel="noreferrer"
                        className="font-display text-xs text-indigo underline-offset-2 hover:underline"
                      >
                        先读一遍《{data.rules?.ruleTitle ?? '服务器规则'}》→
                      </a>
                      <span className="text-[11px] text-text-muted">
                        版本 {data.rules?.ruleVersion ?? '——'}
                      </span>
                    </div>
                    {/* 后端这份 guideRoute 给的是 "/rules"，前端没有这个路由 ——
                        直接 <Link to> 就是点一下 404。所以固定走官方文档，
                        别信后端给的跳转地址（知识库 2026-12-02 targetRoute 那一条）。 */}
                    <button
                      type="button"
                      onClick={handleConfirmRules}
                      disabled={busy}
                      className="btn-ink mt-5 text-sm disabled:opacity-40"
                    >
                      {busy ? '提交中…' : '我已读并同意'}
                    </button>
                  </>
                )}

                {phase === 'exam' && (
                  <>
                    <h2 className="mt-2 font-display text-lg text-text-primary">参加通用测试</h2>
                    <p className="mt-2 max-w-prose text-[13.5px] leading-[2.2] text-text-secondary">
                      客观题，提交后即时判分。原版生电服与整合包服共用同一套通用卷 ——
                      通过之后才按服型分流：整合包直接放行白名单，生电还要考方向卷。
                    </p>
                    <Link to={ROUTES.EXAM} className="btn-ink mt-5 inline-block text-sm">
                      去考核台 →
                    </Link>
                  </>
                )}

                {phase === 'direction' && (
                  <>
                    <h2 className="mt-2 font-display text-lg text-text-primary">
                      选择服务器与方向
                    </h2>
                    <p className="mt-2 max-w-prose text-[13.5px] leading-[2.2] text-text-secondary">
                      这一步决定之后考哪套卷、进哪个服，保存后不能自行更改 ——
                      所以请按你的实际方向选，别为了好考而选。
                    </p>

                    <p className="mt-5 text-xs uppercase tracking-wider text-text-muted">我要进</p>
                    <div className="mt-2 grid gap-2 sm:grid-cols-2">
                      {SERVER_TYPES.map((t) => {
                        const active = serverType === t.value
                        return (
                          <button
                            key={t.value}
                            type="button"
                            onClick={() => setServerType(t.value)}
                            aria-pressed={active}
                            className={`rounded-md border px-3 py-2.5 text-left transition-colors ${cardTone(active)}`}
                          >
                            <span
                              className={`block font-display text-sm ${
                                active ? 'text-ochre' : 'text-text-primary'
                              }`}
                            >
                              {t.title}
                            </span>
                          </button>
                        )
                      })}
                    </div>
                    {currentHint && (
                      <p className="mt-2 text-[11px] leading-relaxed text-text-muted">
                        {currentHint}
                      </p>
                    )}

                    {serverType === 'MODPACK' ? (
                      <p className="mt-5 rounded-md bg-ink/[0.03] px-4 py-3 text-xs leading-relaxed text-text-secondary">
                        整合包服不分方向，走通用卷即可。红石 / 建筑 / 后勤 / 见习是原版生电服的方向。
                      </p>
                    ) : serverType === 'GUEST' ? (
                      <p className="mt-5 rounded-md bg-ink/[0.03] px-4 py-3 text-xs leading-relaxed text-text-secondary">
                        其他服游客方向固定为「见习」：通用卷之后考一张基础见习方向卷，再由管理员人工审核，
                        通过后给 1 天到永久的白名单。不需要选方向。
                      </p>
                    ) : (
                      <>
                        <p className="mt-5 text-xs uppercase tracking-wider text-text-muted">
                          游玩方向
                        </p>
                        <div className="mt-2 grid gap-2 sm:grid-cols-2">
                          {DIRECTIONS.map((d) => {
                            const active = direction === d.value
                            return (
                              <button
                                key={d.value}
                                type="button"
                                onClick={() => setDirection(d.value)}
                                aria-pressed={active}
                                className={`rounded-md border px-3 py-2.5 text-left transition-colors ${cardTone(active)}`}
                              >
                                <span
                                  className={`block font-display text-sm ${
                                    active ? 'text-ochre' : 'text-text-primary'
                                  }`}
                                >
                                  {d.label}
                                </span>
                                <span className="mt-1 block text-[11px] leading-relaxed text-text-muted">
                                  {d.desc}
                                </span>
                              </button>
                            )
                          })}
                        </div>
                        <p className="mt-3 text-[11px] leading-relaxed text-text-muted">
                          所有方向审核通过后都有 3 周观察期，期满按实际参与情况判断是否转正。
                        </p>
                      </>
                    )}

                    <button
                      type="button"
                      onClick={handleChooseDirection}
                      disabled={busy}
                      className="btn-ink mt-5 text-sm disabled:opacity-40"
                    >
                      {busy ? '保存中…' : '保存选择'}
                    </button>
                  </>
                )}

                {phase === 'done' && (
                  <>
                    <h2 className="mt-2 font-display text-lg text-text-primary">入服流程已完成</h2>
                    <p className="mt-2 max-w-prose text-[13.5px] leading-[2.2] text-text-secondary">
                      你的服型与方向已记录。生电服通过方向考核后进入人工评审；
                      审核通过后开始 3 周观察期，期满按实际表现判断是否转正。
                    </p>
                    <div className="mt-5 flex flex-wrap items-center gap-3">
                      <Link to={ROUTES.MY_WHITELIST} className="btn-ink text-sm">
                        查看入服申请 →
                      </Link>
                      <Link
                        to={ROUTES.EXAM}
                        className="text-sm text-indigo underline-offset-2 hover:underline"
                      >
                        查看考核记录
                      </Link>
                    </div>
                  </>
                )}

                {msg && (
                  <p
                    role="status"
                    className={`mt-4 text-xs ${msg.tone === 'ok' ? 'text-jade' : 'text-cinnabar'}`}
                  >
                    {msg.text}
                  </p>
                )}
              </div>
            </div>
          </section>
        </>
      )}
    </PageLayout>
  )
}
