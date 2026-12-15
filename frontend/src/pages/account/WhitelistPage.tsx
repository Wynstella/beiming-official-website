/**
 * 白名单申请页。
 *
 * 两种视图：
 * - 玩家：提交申请 + 申请进度时间轴。时间轴完全按后端 status 推导，
 *   不为「好看」补任何后端没有的步骤；没有申请就显示空状态。
 * - 服主 / 管理员 / 协助者：待审核与已通过两段，并给出去审核台的入口。
 *
 * 流程（花蝉 2026-11-27 定）：考核通过后才来这里申请；整合包服自动放行，
 * 原版生电服要管理员人工审核。界面上「已通过」与「等待审核」必须说清楚，
 * 否则玩家会以为提交完就进服了。
 */

import { useEffect, useMemo, useRef, useState } from 'react'
import { Link } from 'react-router-dom'
import { PageLayout } from '../../components/layout/PageLayout'
import { LoadingState } from '../../components/feedback/LoadingState'
import { EmptyState } from '../../components/feedback/EmptyState'
import { TimeDisplay } from '../../components/data-display/TimeDisplay'
import { FormField } from '../../components/forms/FormField'
import { Seal } from '../../components/common/Seal'
import { InkStroke } from '../../components/common/InkStroke'
import { useRequest } from '../../hooks/useRequest'
import { useAuthStore } from '../../store/authStore'
import {
  createWhitelistApplication,
  getAdminWhitelistApplications,
  getMyExamSessions,
  getMyWhitelistApplications,
  supplementWhitelist,
} from '../../api/modules/account'
import { describeApiError } from '../../api/errorMessages'
import { ApiError } from '../../types/api'
import { ROUTES } from '../../constants/routes'
import { notify } from '../../notify/notifyStore'
import {
  WHITELIST_STATUS_LABELS,
  WHITELIST_STATUS_TONE,
} from '../../constants/admission'
import type {
  ExamSessionPage,
  WhitelistApplicationPage,
  WhitelistApplicationView,
  WhitelistStatus,
} from '../../types/view-models'

/** 服型：决定考核内容与绑定是否强制。GUEST = 其他服游客（2026-12-15 补，与 onboarding 对齐）。 */
type ServerType = 'SURVIVAL' | 'MODPACK' | 'GUEST'

/**
 * 申请表草稿 —— **只存本机**（花蝉 2026-12-15 定：草稿仅存在对方设备上，不用存服务器）。
 *
 * 背景：填完游戏昵称/QQ 昵称/申请说明，被提示「先去考核」、点「前往考核」跳走，
 * 回来全空。用户报的就是这个。
 *
 * 存 `localStorage` 而不是后端，是有意的：
 * - 后端 whitelist 有 `DRAFT` 状态常量，但**没有写入路径**（`createApplication` 一进来
 *   就置 `PENDING_REVIEW`），要加草稿得改状态机、动契约和一批稳定测试；
 * - 草稿本质是「还没提交的私人物」，换设备不需要带走。
 *
 * key 带 userId，避免同一台设备上多个账号串稿。字段就是表单那几项，
 * 不存 `exams`/`passedExam` 这类服务端派生值（那些每次进页面都会重新拉）。
 */
const DRAFT_FIELDS = ['serverType', 'platform', 'mcName', 'qqNick', 'note'] as const
type DraftField = (typeof DRAFT_FIELDS)[number]
type Draft = Record<DraftField, string>

const draftKey = (userId?: string) => `beiming:whitelist-draft:${userId || 'anonymous'}`

function readDraft(userId?: string): Partial<Draft> {
  try {
    const raw = window.localStorage.getItem(draftKey(userId))
    if (!raw) return {}
    const parsed = JSON.parse(raw) as Partial<Draft>
    const out: Partial<Draft> = {}
    for (const field of DRAFT_FIELDS) {
      const value = parsed[field]
      if (typeof value === 'string') out[field] = value
    }
    return out
  } catch {
    // 存储被禁、配额满、或手改坏了的 JSON —— 一律当没草稿，不能因此打不开页面。
    return {}
  }
}

function clearDraft(userId?: string) {
  try {
    window.localStorage.removeItem(draftKey(userId))
  } catch {
    /* 清不掉也不影响主流程 */
  }
}

/**
 * 平台下拉。顺序就是业务优先级（正版 > LittleSkin > 北冥皮肤站），
 * 后端 MinecraftIdentityResolver.Platform 的枚举顺序与此一致，改一处要改两处。
 */
const PLATFORMS = [
  { value: 'MOJANG', label: '正版（Microsoft）' },
  { value: 'LITTLESKIN', label: 'LittleSkin' },
  { value: 'BEIMING', label: '北冥皮肤站' },
] as const

const SERVER_TYPES: { value: ServerType; title: string; hint: string }[] = [
  {
    value: 'MODPACK',
    title: '整合包服',
    hint: '填完信息并通过服规考核后自动放行，无需管理员审核；游戏账号建议填',
  },
  {
    value: 'SURVIVAL',
    title: '原版生电服',
    hint: '需通过生电服服规考核，再由管理员人工审核；游戏账号必填',
  },
  {
    value: 'GUEST',
    title: '其他服游客',
    hint: '通用卷之后考一张见习方向卷，再由管理员人工审核；白名单时长由管理员选定',
  },
]

type StepState = 'done' | 'current' | 'failed' | 'pending' | 'skipped'

interface TimelineStep {
  label: string
  hint: string
  state: StepState
  at?: string | null
}

const STEP_DOT: Record<StepState, string> = {
  done: 'bg-jade',
  current: 'bg-ochre',
  failed: 'bg-cinnabar',
  pending: 'bg-ink-600',
  skipped: 'bg-ink-700',
}

const STEP_TEXT: Record<StepState, string> = {
  done: 'text-text-primary',
  current: 'text-ochre',
  failed: 'text-cinnabar',
  pending: 'text-text-muted',
  skipped: 'text-text-muted',
}

/**
 * 从 status 推导时间轴。
 *
 * 四个节点固定为「提交申请 → 审核中 → 补充材料 → 审核结果」：
 * 补充材料不是每条申请都会走到，没走到就标成「未涉及」，而不是隐藏，
 * 否则时间轴会随着状态变化忽长忽短，玩家反而看不出自己处在哪一步。
 */
function buildTimeline(application: WhitelistApplicationView): TimelineStep[] {
  const status: WhitelistStatus = application.status ?? 'DRAFT'
  const supplement = application.supplementRequest ?? null
  const submittedAt = application.submittedAt ?? (status === 'DRAFT' ? null : application.createdAt)

  const submit: TimelineStep = status === 'DRAFT'
    ? { label: '提交申请', hint: '尚未提交', state: 'current' }
    : { label: '提交申请', hint: '已提交', state: 'done', at: submittedAt }

  let review: TimelineStep
  switch (status) {
    case 'DRAFT':
      review = { label: '审核中', hint: '提交后进入审核队列', state: 'pending' }
      break
    case 'PENDING_REVIEW':
      review = { label: '审核中', hint: '等待管理员受理', state: 'current' }
      break
    case 'UNDER_REVIEW':
      review = { label: '审核中', hint: '管理员正在审核', state: 'current' }
      break
    case 'NEEDS_SUPPLEMENT':
      review = { label: '审核中', hint: '已提出补充要求', state: 'done', at: application.reviewedAt }
      break
    case 'SUPPLEMENT_SUBMITTED':
      review = { label: '审核中', hint: '材料已补交，等待复审', state: 'current', at: application.reviewedAt }
      break
    case 'APPROVAL_BLOCKED':
      review = { label: '审核中', hint: '成员档案激活失败，等待人工处理', state: 'current', at: application.reviewedAt }
      break
    case 'APPROVED':
    case 'REJECTED':
      review = { label: '审核中', hint: '审核完成', state: 'done', at: application.reviewedAt }
      break
    case 'WITHDRAWN':
      review = { label: '审核中', hint: '申请已撤回', state: 'done', at: application.withdrawnAt }
      break
    case 'REMOVED':
      review = { label: '审核中', hint: '白名单已移除', state: 'done', at: application.reviewedAt }
      break
    default:
      review = { label: '审核中', hint: '等待处理', state: 'pending' }
  }

  let supplementStep: TimelineStep
  if (status === 'NEEDS_SUPPLEMENT') {
    supplementStep = {
      label: '补充材料',
      hint: supplement?.publicComment || '请按管理员说明补充材料',
      state: 'current',
      at: supplement?.requestedAt ?? application.reviewedAt,
    }
  } else if (status === 'SUPPLEMENT_SUBMITTED') {
    supplementStep = {
      label: '补充材料',
      hint: '材料已补交',
      state: 'done',
      at: supplement?.submittedAt ?? application.reviewedAt,
    }
  } else if (supplement) {
    supplementStep = {
      label: '补充材料',
      hint: supplement.submittedAt ? '材料已补交' : '已提出补充要求',
      state: supplement.submittedAt ? 'done' : 'current',
      at: supplement.submittedAt ?? supplement.requestedAt,
    }
  } else {
    supplementStep = { label: '补充材料', hint: '未涉及', state: 'skipped' }
  }

  let result: TimelineStep
  switch (status) {
    case 'APPROVED':
      result = { label: '审核结果', hint: '已通过', state: 'done', at: application.approvedAt ?? application.reviewedAt }
      break
    case 'REJECTED':
      result = { label: '审核结果', hint: '未通过', state: 'failed', at: application.rejectedAt ?? application.reviewedAt }
      break
    case 'WITHDRAWN':
      result = { label: '审核结果', hint: '已撤回', state: 'skipped', at: application.withdrawnAt }
      break
    case 'REMOVED':
      result = { label: '审核结果', hint: '已移出白名单', state: 'failed', at: application.reviewedAt }
      break
    case 'APPROVAL_BLOCKED':
      result = { label: '审核结果', hint: '待人工处理', state: 'pending' }
      break
    case 'DRAFT':
      result = { label: '审核结果', hint: '提交后生成', state: 'pending' }
      break
    default:
      result = { label: '审核结果', hint: '等待审核结果', state: 'pending' }
  }

  return [submit, review, supplementStep, result]
}

function StatusPill({ status }: { status?: WhitelistStatus }) {
  if (!status) return null
  return (
    <span className={`inline-block shrink-0 rounded-sm px-2 py-0.5 text-[11px] ${WHITELIST_STATUS_TONE[status]}`}>
      {WHITELIST_STATUS_LABELS[status]}
    </span>
  )
}

function ApplicationTimeline({ application }: { application: WhitelistApplicationView }) {
  const steps = buildTimeline(application)
  return (
    <ol className="mt-4 grid gap-3 md:grid-cols-4">
      {steps.map((step) => (
        <li key={step.label} className="min-w-0 border-t border-ink/15 pt-2 md:border-t-0 md:border-l md:pl-3">
          <div className="flex items-center gap-2">
            <span className={`h-2 w-2 shrink-0 rounded-full ${STEP_DOT[step.state]}`} aria-hidden="true" />
            <span className={`text-xs font-medium ${STEP_TEXT[step.state]}`}>{step.label}</span>
          </div>
          <p className={`mt-1 break-words text-xs ${STEP_TEXT[step.state]}`}>{step.hint}</p>
          {step.at && <p className="mt-1 text-[11px] text-text-muted"><TimeDisplay iso={step.at} /></p>}
        </li>
      ))}
    </ol>
  )
}

/**
 * 管理员列表中的一行：申请人 + 提交时间 +（已通过段）审批人与审批时间。
 * 字段来自 `/whitelist/admin/applications`，不给就退回短 ID，不编造名字。
 */
function AdminApplicationRow({ application, showReviewer }: {
  application: WhitelistApplicationView
  showReviewer?: boolean
}) {
  const approvedAt = application.approvedAt ?? application.reviewedAt ?? null
  return (
    <div className="panel-ink p-3 mb-2 flex items-start justify-between gap-3">
      <div className="min-w-0">
        <p className="truncate text-sm text-text-primary">
          {application.displayNameSnapshot || `申请 #${application.applicationId?.slice(0, 8)}`}
          {application.minecraftBindingSnapshot?.minecraftId
            ? ` · ${application.minecraftBindingSnapshot.minecraftId}`
            : ''}
        </p>
        <p className="text-xs text-text-muted">
          提交 <TimeDisplay iso={application.submittedAt ?? application.createdAt} />
          {showReviewer && application.reviewerDisplayNameSnapshot
            ? ` · 审批人 ${application.reviewerDisplayNameSnapshot}`
            : ''}
          {showReviewer && approvedAt ? <> · <TimeDisplay iso={approvedAt} /></> : null}
        </p>
      </div>
      <StatusPill status={application.status} />
    </div>
  )
}

export function WhitelistPage() {
  // user 要放在最前面：下面的管理员数据 useEffect 依赖它（原先在 130 行后才取，会报 TDZ）。
  const { user } = useAuthStore()
  const { data: applications, loading: listLoading, run } = useRequest<WhitelistApplicationPage>()
  const { data: pendingApps, loading: pendingLoading, run: runPending } = useRequest<WhitelistApplicationPage>()
  const { data: approvedApps, loading: approvedLoading, run: runApproved } = useRequest<WhitelistApplicationPage>()
  const { data: exams, loading: examsLoading, error: examsError, run: runExams } = useRequest<ExamSessionPage>()
  const [serverType, setServerType] = useState<ServerType>('MODPACK')
  const [platform, setPlatform] = useState<string>('MOJANG')
  const [mcName, setMcName] = useState('')
  const [qqNick, setQqNick] = useState('')
  const [note, setNote] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [feedback, setFeedback] = useState<{ tone: 'ok' | 'warn'; text: string } | null>(null)
  const [supplementNote, setSupplementNote] = useState('')
  const [supplementing, setSupplementing] = useState(false)

  /**
   * 本机草稿：进页面先读回来（花蝉 2026-12-15 定，只存本机、不落服务器）。
   *
   * 放在挂载时读一次，不要写成「每次 user 变化都读」——那会在登录态刷新时
   * 把用户正在敲的内容覆盖回去。`user?.id` 取不到（未登录/接口抖动）时按
   * `anonymous` 存，也不能因此丢字。
   */
  const draftUserId = user?.userId
  useEffect(() => {
    const draft = readDraft(draftUserId)
    if (draft.serverType) setServerType(draft.serverType as ServerType)
    if (draft.platform) setPlatform(draft.platform)
    if (draft.mcName) setMcName(draft.mcName)
    if (draft.qqNick) setQqNick(draft.qqNick)
    if (draft.note) setNote(draft.note)
    // 只在挂载（或换账号）时读一次 —— 依赖 draftUserId 而不是整个 user。
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [draftUserId])

  /**
   * 每次输入变化就落本机，不等「保存」按钮 —— 用户报的原话就是「无法及时保存草稿」。
   * 写空值时也照写：玩家清空某个字段，本机草稿要跟着变，否则下次又被填回来。
   *
   * ⚠ 提交成功那一刻有个竞态：`handleCreate` 里先 `clearDraft()` 再 `setMcName('')`
   * 等三个 setter，而这三个 setter 会让本 effect 再跑一遍 —— 把刚清掉的草稿
   * **又按空字段写回去**，下次进页面就是一份看着像是没提交过的空稿（`serverType`
   * 还留着、名字全空）。`submittedRef` 就是堵这个：一旦提交成功，本 effect 停止写盘，
   * 直到玩家重新动输入才解除。
   */
  const submittedRef = useRef(false)
  useEffect(() => {
    // 提交成功后被清空的那一轮：三个 setter 都写到空值 → 跳过。
    // 但只要玩家重新填出任何内容，就自动解除拦截，草稿照常落本机
    // （他可能想再来一份申请，或者换个服型重填）。
    if (submittedRef.current) {
      if (mcName.trim() || qqNick.trim() || note.trim()) submittedRef.current = false
      else return
    }
    try {
      const draft: Draft = { serverType, platform, mcName, qqNick, note }
      window.localStorage.setItem(draftKey(draftUserId), JSON.stringify(draft))
    } catch {
      // 隐私模式 / 配额满：写不进去也不能让页面炸，主流程照旧可提交。
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [serverType, platform, mcName, qqNick, note, draftUserId])

  useEffect(() => { run(() => getMyWhitelistApplications()) }, [run])
  // 创建申请必须带一次已通过的考核 sessionId（后端 400/40001 强校验）。
  // 不先取考核记录，玩家填完表单只会拿到一个看不懂的字段错误。
  useEffect(() => { runExams(() => getMyExamSessions()) }, [runExams])

  // 管理员视图：待审（三个在审状态）与已通过两段，各自走一次真接口。
  useEffect(() => {
    if (!user || (user.role !== 'OWNER' && user.role !== 'ADMIN' && user.role !== 'HELPER')) return
    runPending(async () => {
      const pages = await Promise.all(
        ['PENDING_REVIEW', 'UNDER_REVIEW', 'SUPPLEMENT_SUBMITTED'].map(
          (status) => getAdminWhitelistApplications({ status, pageSize: 20 }),
        ),
      )
      return { ...(pages[0] as WhitelistApplicationPage), items: pages.flatMap((p) => p?.items ?? []) }
    })
    runApproved(() => getAdminWhitelistApplications({ status: 'APPROVED', pageSize: 20 }))
  }, [user, runPending, runApproved])

  const isSurvival = serverType === 'SURVIVAL'
  // 生电服必须填游戏昵称；整合包可以不填
  const nameMissing = isSurvival && !mcName.trim()

  /**
   * 取最近一次已通过的考核。
   *
   * ⚠ 2026-12-15 真 bug（生电服永远提交不了）：
   * 后端建申请时要 `examSessionId`，且**生电服**还会再验一次
   * `directionExamPassed(userId, reviewDirection)` —— 只认**方向卷**（`stage=DIRECTION`）
   * 的 PASSED；拿通用卷那场的 PASSED 会被 `409/44010 direction exam not passed` 挡回。
   * 而这里的 `passedExam` 以前**不按 stage 过滤**，只要有 PASSED 就当通过：
   * 页面写「服规考核已通过，可以提交申请」、按钮可点，点下去永远 44010 ——
   * 和「前往考核」互相挡，形成死循环。
   *
   * 口径按服型分：整合包（MODPACK）只考通用卷，认 GENERAL；生电（SURVIVAL）认 DIRECTION。
   * 没有 `stage` 字段的老数据按 DIRECTION 处理（缺省语义与后端一致）。
   */
  const passedExam = useMemo(() => {
    const passed = (exams?.items ?? []).filter((session) => {
      const isPassed =
        session.result === 'PASSED'
        || session.status === 'AUTO_PASSED'
        || session.status === 'MANUAL_PASSED'
      if (!isPassed) return false
      const stage = session.stage ?? 'DIRECTION'
      // 整合包只考通用卷（GENERAL）；生电与游客都认方向卷（DIRECTION）。
      // 游客的方向卷由后端 directionExamPassed(userId, TRAINEE) 复核，这里只按 stage 过滤。
      return serverType === 'MODPACK' ? stage === 'GENERAL' : stage === 'DIRECTION'
    })
    return [...passed].sort(
      (left, right) => new Date(right.createdAt).getTime() - new Date(left.createdAt).getTime(),
    )[0] ?? null
  }, [exams, serverType])

  const handleCreate = async () => {
    if (!passedExam) {
      // 分服型说话：生电缺的是方向卷，整合包缺的是通用卷 —— 别再笼统说「服规考核」。
      setFeedback({
        tone: 'warn',
        text: isSurvival
          ? '还没通过方向考核，请先完成方向卷后再提交申请。'
          : serverType === 'GUEST'
            ? '还没通过见习方向卷，请先完成见习方向卷后再提交申请。'
            : '还没通过通用测试，请先完成通用卷后再提交申请。',
      })
      return
    }
    if (nameMissing) { setFeedback({ tone: 'warn', text: '原版生电服需要填写游戏昵称。' }); return }
    setSubmitting(true)
    setFeedback(null)
    try {
      const created = await createWhitelistApplication({
        examSessionId: passedExam.sessionId,
        serverType,
        minecraftPlatform: platform,
        minecraftName: mcName.trim() || undefined,
        qqGroupNickname: qqNick.trim() || undefined,
        // 申请说明走后端已有的 materials（TEXT 材料），审核台在详情里直接可读。
        materials: note.trim()
          ? [{ type: 'TEXT', title: '申请说明', content: note.trim() }]
          : undefined,
      }) as { status?: WhitelistStatus } | undefined
      // B 方案：整合包服考核通过会当场给白名单；生电服仍要人工审核。
      // 必须按返回状态说清楚，否则玩家会以为还要排队等。
      setFeedback(created?.status === 'APPROVED'
        ? { tone: 'ok', text: '申请已通过，白名单已发放，可以直接进服。' }
        : { tone: 'ok', text: '申请已提交，已进入待审核队列，审核结果会显示在下方进度中。' })
      // 申请已经落地，本机草稿就该清掉 —— 不然下次进页面会把旧内容又填回来，
      // 玩家会以为上次没提交成功。
      // submittedRef 要先置位再清：清完之后三个 setter 会触发自动保存 effect，
      // 不挡住的话它立刻把空字段写回去，草稿等于没清。
      submittedRef.current = true
      clearDraft(draftUserId)
      setMcName('')
      setQqNick('')
      setNote('')
      notify.toast(created?.status === 'APPROVED' ? '白名单已发放，可以进服了' : '申请已提交，等人工复核')
      await run(() => getMyWhitelistApplications())
    } catch (e) {
      setFeedback({
        tone: 'warn',
        text: e instanceof ApiError ? describeApiError(e.code, e.message) : '提交失败，请稍后重试。',
      })
    } finally {
      setSubmitting(false)
    }
  }

  const hint = useMemo(() => SERVER_TYPES.find((t) => t.value === serverType)?.hint ?? '', [serverType])

  // 服主 / 超管 / 管理员都不该看到「新建申请」：
  // OWNER 是花蝉本人，ADMIN 是服主直接指派的超管（免审核），
  // HELPER 是协助审核的人 —— 三类账号本来就是放行的（2026-12-01 花蝉定的规格）。
  const isStaff = user?.role === 'OWNER' || user?.role === 'ADMIN' || user?.role === 'HELPER'

  const mine = applications?.items ?? []
  // 最新一条放在进度区；接口默认按创建时间倒序，这里再排一次，不依赖后端顺序。
  const latest = useMemo(
    () => [...mine].sort((a, b) => new Date(b.createdAt).getTime() - new Date(a.createdAt).getTime())[0] ?? null,
    [mine],
  )
  const history = latest ? mine.filter((item) => item.applicationId !== latest.applicationId) : mine

  const handleSupplement = async () => {
    if (!latest) return
    const content = supplementNote.trim()
    if (!content) {
      setFeedback({ tone: 'warn', text: '请填写需要补充的说明。' })
      return
    }
    setSupplementing(true)
    setFeedback(null)
    try {
      // 后端 supplement 要求 materials 非空，每项要有 title 与 content；
      // 这里固定用一条 TEXT 材料，标题取 4 个字以满足后端 2–80 字的限制。
      await supplementWhitelist(latest.applicationId, {
        materials: [{ type: 'TEXT', title: '补充说明', content }],
      })
      setSupplementNote('')
      setFeedback({ tone: 'ok', text: '补充材料已提交，等待复审。' })
      await run(() => getMyWhitelistApplications())
    } catch (e) {
      setFeedback({
        tone: 'warn',
        text: e instanceof ApiError ? describeApiError(e.code, e.message) : '补充材料提交失败，请稍后重试。',
      })
    } finally {
      setSupplementing(false)
    }
  }

  return (
    <PageLayout variant="account">
      <div className="mb-6">
        <div className="flex items-center gap-3 mb-2">
          <Seal text="白" />
          <h1 className="font-display text-2xl text-indigo">{isStaff ? '白名单' : '白名单申请'}</h1>
        </div>
        <InkStroke />
      </div>

      {isStaff ? (
        <>
          <p className="panel-ink mb-6 px-4 py-3 text-xs text-text-secondary">
            管理员账号本身就在白名单里，不需要申请。给玩家录入白名单请走「后台 → 白名单录入」，审核已有申请请到
            <Link to={ROUTES.ADMIN_APPROVALS} className="ml-1 text-ochre underline-offset-2 hover:underline">入服审核</Link>。
          </p>

          <section className="mb-6">
            <h2 className="mb-2 font-display text-sm text-ochre">
              待审核的申请{pendingApps?.items?.length ? `（${pendingApps.items.length}）` : ''}
            </h2>
            {pendingLoading && <LoadingState />}
            {!pendingLoading && !pendingApps?.items?.length && <EmptyState text="没有待审核的申请" />}
            {pendingApps?.items?.map((a) => (
              <AdminApplicationRow key={a.applicationId} application={a} />
            ))}
          </section>

          <section>
            <h2 className="mb-2 font-display text-sm text-ochre">
              已通过的申请{approvedApps?.items?.length ? `（${approvedApps.items.length}）` : ''}
            </h2>
            {approvedLoading && <LoadingState />}
            {!approvedLoading && !approvedApps?.items?.length && <EmptyState text="还没有通过的申请" />}
            {approvedApps?.items?.map((a) => (
              <AdminApplicationRow key={a.applicationId} application={a} showReviewer />
            ))}
          </section>
        </>
      ) : (
        <>
          <div className="panel-ink p-4 mb-6 space-y-4">
            <h2 className="font-display text-sm text-ochre">新建申请</h2>

            <FormField label="我要进">
              <div className="flex gap-2">
                {SERVER_TYPES.map((t) => (
                  <button
                    key={t.value}
                    type="button"
                    onClick={() => setServerType(t.value)}
                    className={`btn-ink text-xs ${serverType === t.value ? '' : 'opacity-50'}`}
                  >
                    {t.title}
                  </button>
                ))}
              </div>
              <p className="text-xs text-text-muted mt-1">{hint}</p>
            </FormField>

            <div className="flex flex-wrap items-end gap-3">
              <FormField label="登录平台">
                <select
                  value={platform}
                  onChange={(e) => setPlatform(e.target.value)}
                  className="bg-surface-dark border border-ink-600 text-text-primary px-3 py-1 text-sm rounded-md outline-none focus:border-indigo"
                >
                  {PLATFORMS.map((p) => (
                    <option key={p.value} value={p.value}>{p.label}</option>
                  ))}
                </select>
              </FormField>
              <FormField label={isSurvival ? '游戏昵称（必填）' : '游戏昵称（建议填）'}>
                <input
                  type="text"
                  value={mcName}
                  onChange={(e) => setMcName(e.target.value)}
                  placeholder="3-16 位字母数字下划线"
                  className="bg-surface-dark border border-ink-600 text-text-primary px-3 py-1 text-sm rounded-md outline-none focus:border-indigo w-56"
                />
              </FormField>
              <FormField label="QQ 群昵称">
                <input
                  type="text"
                  value={qqNick}
                  onChange={(e) => setQqNick(e.target.value)}
                  placeholder="方便管理员核对"
                  className="bg-surface-dark border border-ink-600 text-text-primary px-3 py-1 text-sm rounded-md outline-none focus:border-indigo w-40"
                />
              </FormField>
            </div>

            <FormField label="申请说明（可选）">
              <textarea
                value={note}
                onChange={(e) => setNote(e.target.value)}
                rows={3}
                maxLength={2000}
                placeholder="简要说明想加入的服型与理由，审核时会看到这段内容。"
                className="w-full rounded-md border border-ink-600 bg-surface-dark px-3 py-2 text-sm text-text-primary outline-none focus:border-indigo"
              />
            </FormField>

            <p className={`text-xs ${passedExam ? 'text-jade' : 'text-ochre'}`}>
              {examsLoading
                ? '正在核对考核记录…'
                : examsError
                  ? '考核记录加载失败，请刷新页面后重试。'
                  : passedExam
                    ? '服规考核已通过，可以提交申请。'
                    : isSurvival
                      ? '尚未通过服规考核（生电服需要方向卷通过）。'
                      : serverType === 'GUEST'
                        ? '尚未通过服规考核（游客需要见习方向卷通过）。'
                        : '尚未通过服规考核（整合包服需要通用卷通过）。'}
              {!examsLoading && !examsError && !passedExam && (
                <Link to={ROUTES.MY_EXAMS} className="ml-1 underline underline-offset-2 hover:text-ochre">
                  前往考核
                </Link>
              )}
            </p>

            {/* 提交按钮单独一行右对齐，避免与输入框挤在同一行。 */}
            <div className="flex justify-end">
              <button
                onClick={handleCreate}
                disabled={submitting || examsLoading || !passedExam}
                className="rounded-full bg-ochre/12 px-5 py-1.5 text-xs font-medium text-ochre
                  transition-colors hover:bg-ochre/20 disabled:opacity-50"
              >
                {submitting ? '提交中…' : '提交申请'}
              </button>
            </div>

            {feedback && (
              <p
                role="status"
                aria-live="polite"
                className={`text-xs ${feedback.tone === 'warn' ? 'text-cinnabar' : 'text-jade'}`}
              >
                {feedback.text}
              </p>
            )}
          </div>

          <section className="mb-6">
            <h2 className="mb-2 font-display text-sm text-ochre">申请进度</h2>
            {listLoading && <LoadingState />}
            {!listLoading && !latest && (
              <EmptyState
                title="还没有提交过申请"
                text="提交后这里会显示审核进度：提交申请、审核中、补充材料、审核结果。"
              />
            )}
            {latest && (
              <div className="panel-ink p-4">
                <div className="flex items-start justify-between gap-3">
                  <div className="min-w-0">
                    <p className="text-sm text-text-primary">申请 #{latest.applicationId.slice(0, 8)}</p>
                    <p className="mt-1 text-xs text-text-muted">
                      提交 <TimeDisplay iso={latest.submittedAt ?? latest.createdAt} />
                    </p>
                  </div>
                  <StatusPill status={latest.status} />
                </div>

                <ApplicationTimeline application={latest} />

                {latest.reviewComment && (
                  <p className="mt-4 whitespace-pre-wrap border-t border-ink/15 pt-3 text-xs text-text-secondary">
                    {latest.status === 'REJECTED' ? '未通过原因：' : latest.status === 'NEEDS_SUPPLEMENT' ? '补充要求：' : '审核意见：'}
                    {latest.reviewComment}
                  </p>
                )}

                {latest.status === 'NEEDS_SUPPLEMENT' && (
                  <div className="mt-4 border-t border-ink/15 pt-3">
                    <label className="block text-xs text-text-muted">
                      补充说明
                      <textarea
                        value={supplementNote}
                        onChange={(event) => setSupplementNote(event.target.value)}
                        rows={3}
                        maxLength={2000}
                        placeholder="按管理员的补充要求填写说明或材料内容。"
                        className="mt-1 w-full rounded-md border border-ink-600 bg-surface-dark px-3 py-2 text-sm text-text-primary outline-none focus:border-indigo"
                      />
                    </label>
                    <button
                      type="button"
                      onClick={() => void handleSupplement()}
                      disabled={supplementing}
                      className="mt-2 rounded-full bg-ochre/12 px-5 py-1.5 text-xs font-medium text-ochre transition-colors hover:bg-ochre/20 disabled:opacity-50"
                    >
                      {supplementing ? '提交中…' : '提交补充材料'}
                    </button>
                  </div>
                )}
              </div>
            )}
          </section>

          {history.length > 0 && (
            <section>
              <h2 className="mb-2 font-display text-sm text-ochre">历史申请</h2>
              {history.map((application) => (
                <div key={application.applicationId} className="panel-ink p-3 mb-2 flex items-center justify-between gap-3">
                  <div className="min-w-0">
                    <p className="text-sm text-text-primary">申请 #{application.applicationId.slice(0, 8)}</p>
                    <p className="text-xs text-text-muted">
                      <TimeDisplay iso={application.submittedAt ?? application.createdAt} />
                    </p>
                  </div>
                  <StatusPill status={application.status} />
                </div>
              ))}
            </section>
          )}
        </>
      )}
    </PageLayout>
  )
}
