/**
 * 考核页（2026-12-02）：
 *   - 所有人：自己的考核记录 + 注册记录
 *   - 阅卷人（OWNER / ADMIN / HELPER）：额外一段「待批阅的新人试卷」
 *   - ADMIN / OWNER：点开待批阅试卷可以打分、写评语、提交阅卷结果
 *
 * 数据都来自真接口：自己的走 `/exams/me/sessions`，待批阅走 `/exams/admin/sessions`，
 * 阅卷详情走 `/exams/admin/sessions/{id}`，提交走 `.../manual-review`。
 * 这里**不造任何示例数据**——没记录就显示空状态。
 *
 * 权限差异：后端 manual-review 只放行 ADMIN、OWNER。HELPER 能看试卷但不能提交，
 * 界面照实写成只读，不给一个点了必然 403 的按钮。
 */

import { useEffect, useMemo, useRef, useState } from 'react'
import { Link } from 'react-router-dom'
import { PageLayout } from '../../components/layout/PageLayout'
import { LoadingState } from '../../components/feedback/LoadingState'
import { EmptyState } from '../../components/feedback/EmptyState'
import { ErrorState } from '../../components/feedback/ErrorState'
import { Pagination } from '../../components/data-display/Pagination'
import { TimeDisplay } from '../../components/data-display/TimeDisplay'
import { Seal } from '../../components/common/Seal'
import { InkStroke } from '../../components/common/InkStroke'
import { ReviewerApplicationCard } from './ReviewerApplicationCard'
import { useRequest } from '../../hooks/useRequest'
import { useCurrentUser } from '../../hooks/useCurrentUser'
import { usePagination } from '../../hooks/usePagination'
import {
  createExamSession,
  getCurrentExamSession,
  getCurrentWhitelistApplication,
  getExamPaper,
  getMyExamSessions,
  saveExamAnswers,
  submitExam,
  getOnboardingProgress } from '../../api/modules/account'
import { newIdempotencyKey } from '../../utils/idempotency'
import { ROUTES } from '../../constants/routes'
import { notify } from '../../notify/notifyStore'
import { describeApiError } from '../../api/errorMessages'
import { EXAM_STATUS_LABELS, EXAM_STATUS_TONE } from '../../constants/admission'
import { ApiError } from '../../types/api'
import type { WhitelistProbationView } from '../../types/view-models'
import type {
  ExamAnswerView,
  ExamSessionPage,
  ExamSessionView,
  ExamStatus,
} from '../../types/view-models'

/**
 * 考生侧试卷（`GET /exams/me/sessions/{id}/paper`）。
 * 公开响应不会带 correctOptionIds / referenceAnswer，所以这里也不声明，
 * 避免有人顺手在答题界面里把答案渲染出来。
 */
interface ExamPaperQuestion {
  questionId: string
  type?: string
  stem?: string
  score?: number
  options?: { optionId: string; text?: string }[]
}

interface ExamPaperView {
  sessionId?: string
  paperId?: string
  timeLimitMinutes?: number
  passScore?: number
  questions?: ExamPaperQuestion[]
  /** 某些版本的响应把题目放在 items 里，读取时两种都认。 */
  items?: ExamPaperQuestion[]
  answers?: ExamAnswerView[]
  savedAnswers?: ExamAnswerView[]
}

/** 需要人工批改的两个状态：初次交卷待阅 / 补交后待阅。 */

/**
 * 生电准入方向的中文名，与 ProfilePage / OnboardingPage 同一套口径。
 * LATE_GAME 的后端枚举值不动，显示名是「后勤」（花蝉 2026-12-08 定）。
 */
const DIRECTION_LABELS: Record<string, string> = {
  GENERAL: '通用',
  REDSTONE: '红石',
  BUILDING: '建筑',
  LATE_GAME: '后勤',
  TRAINEE: '见习',
  COMMUNITY: '交流',
}

/** 服型中文名。`serverType` 一直是前端读过但没拆开显示的字段。 */
const SERVER_TYPE_LABELS: Record<string, string> = {
  SURVIVAL: '原版生电服',
  MODPACK: '整合包服',
  GUEST: '其他服游客',
}


const QUESTION_TYPE_LABELS: Record<string, string> = {
  SINGLE_CHOICE: '单选',
  MULTIPLE_CHOICE: '多选',
  TRUE_FALSE: '判断',
  SHORT_TEXT: '简答',
}

function StatusPill({ status }: { status?: ExamStatus }) {
  if (!status) return null
  return (
    <span className={`shrink-0 rounded-sm px-2 py-0.5 text-[11px] ${EXAM_STATUS_TONE[status]}`}>
      {EXAM_STATUS_LABELS[status]}
    </span>
  )
}

function SessionRow({ session, showCandidate, onReview }: {
  session: ExamSessionView
  showCandidate?: boolean
  onReview?: () => void
}) {
  const score = session.scoreSummary
  return (
    <div className="panel-ink p-3 mb-2 flex items-center justify-between gap-3">
      <div className="min-w-0">
        <p className="truncate text-sm text-text-primary">
          {showCandidate && session.displayNameSnapshot ? `${session.displayNameSnapshot} · ` : ''}
          {session.title ?? session.direction ?? '考试'}
        </p>
        <p className="text-xs text-text-muted">
          <TimeDisplay iso={session.createdAt} />
          {score?.totalScore != null
            ? <> · 总分 {score.totalScore}{score.passScore != null ? ` / 及格 ${score.passScore}` : ''}</>
            : null}
        </p>
      </div>
      <div className="flex shrink-0 items-center gap-2">
        <StatusPill status={session.status} />
        {onReview && (
          <button
            type="button"
            onClick={onReview}
            className="rounded-full bg-ochre/12 px-3 py-1 text-xs text-ochre transition-colors hover:bg-ochre/20"
          >
            批阅
          </button>
        )}
      </div>
    </div>
  )
}




interface ExamPageProps {
  /**
   * 独立页模式（`/exam`，顶栏「考核台」进来的那一页）。
   *
   * 2026-12-06 花蝉提的：「考核台应该有独立的页面，不能复用个人信息页」。
   * 独立页不再渲染「注册记录」卡（账号 ID / 注册时间 / 当前身份属于个人档案），
   * 也不套 `AccountLayout`；`/me/exams` 仍走个人中心壳、保留那张卡。
   */
  standalone?: boolean
}

export function ExamPage({ standalone = false }: ExamPageProps = {}) {
  const user = useCurrentUser()
  /** 邀请码管理入口：ADMIN+ 可见（能发邀请码的最高档是 ADMIN）。与阅卷无关，别跟着阅卷一起删。 */
  const canManageInvites = user?.role === 'OWNER' || user?.role === 'ADMIN'
  /**
   * 协助者及以上：能进阅卷台和审核台。
   * 2026-12-13 花蝉打回时点名要的：「阅卷台的进入按钮呢？进入审核页面的按钮呢？」
   * 阅卷从这页拆走之后必须在这儿给门，否则管理员得自己去后台侧边栏里翻。
   */
  const isHelper = user?.role === 'OWNER' || user?.role === 'ADMIN' || user?.role === 'HELPER'

  const { page, pageSize, goTo } = usePagination()
  const { data, loading, error: listError, run } = useRequest<ExamSessionPage>()


  useEffect(() => { run(() => getMyExamSessions({ page, pageSize })) }, [run, page, pageSize])


  // ── 考生侧：进行中考试 / 开始考试 / 答题 ──
  const [currentSession, setCurrentSession] = useState<ExamSessionView | null>(null)
  const [currentChecked, setCurrentChecked] = useState(false)
  const [paper, setPaper] = useState<ExamPaperView | null>(null)
  const [answers, setAnswers] = useState<
    Record<string, { selectedOptionIds: string[]; textAnswer: string }>
  >({})
  const [examBusy, setExamBusy] = useState(false)
  const [starting, setStarting] = useState(false)
  const [submittingPaper, setSubmittingPaper] = useState(false)
  const [examError, setExamError] = useState('')
  const [examNotice, setExamNotice] = useState('')

  // 进度链要两份数据：当前入服申请 + 最近一场考核（花蝉 2026-12-05 要的六态）。
  /**
   * 2026-12-13：`reviewDirection` / `serverType` 其实一直在后端响应里（WhitelistModule.view()
   * 下发了它们），只是这里类型没声明、也没读 —— 所以「报考方向」那一格永远说不出方向，
   * 玩家看着就像「根本没有选方向这回事」。补上类型并真正读出来。
   */
  const [application, setApplication] = useState<{
    applicationId?: string
    status?: string
    probation?: WhitelistProbationView | null
    serverType?: string
    reviewDirection?: string
  } | null>(null)
  const [applicationChecked, setApplicationChecked] = useState(false)
  const [recentSession, setRecentSession] = useState<ExamSessionView | null>(null)
  /**
   * onboarding 的步骤链是三步模型的唯一依据（2026-12-06）：
   * ACCOUNT_READY → MINECRAFT_BOUND → PROFILE_CONFIRMED → RULES_CONFIRMED
   * → GENERAL_EXAM_PASSED → DIRECTION_SELECTED → EXAM_READY → WHITELIST_READY。
   * 界面上的「三步」是这三段，别自己另编一套判据。
   */
  const [onboarding, setOnboarding] = useState<{
    steps?: Array<{ key?: string; status?: string }>
    reviewDirection?: string | null
    serverType?: string | null
    nextAction?: { step?: string; label?: string } | null
  } | null>(null)

  const refreshProgress = () => {
    getCurrentWhitelistApplication()
      .then((raw) =>
        setApplication(
          (raw as {
            applicationId?: string
            status?: string
            probation?: WhitelistProbationView | null
            serverType?: string
            reviewDirection?: string
          } | null) ?? null,
        ),
      )
      .catch(() => setApplication(null))
      .finally(() => setApplicationChecked(true))
    getMyExamSessions({ page: 1, pageSize: 1, sort: 'createdAt_desc' })
      .then((page) => setRecentSession(page.items?.[0] ?? null))
      .catch(() => setRecentSession(null))
    // 步骤链单独拉：拿不到就当「还没登记」，不要用考核记录去猜登记状态。
    getOnboardingProgress()
      .then((raw) => setOnboarding((raw as typeof onboarding) ?? null))
      .catch(() => setOnboarding(null))
  }

  const refreshCurrent = () => {
    // 没有进行中考试时后端返回 404/43900，这属于正常情况，不当错误展示。
    getCurrentExamSession()
      .then((raw) => setCurrentSession(raw ? (raw as ExamSessionView) : null))
      .catch(() => setCurrentSession(null))
      .finally(() => setCurrentChecked(true))
  }

  useEffect(() => {
    refreshCurrent()
    refreshProgress()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  const paperQuestions = paper?.questions ?? paper?.items ?? []

  /**
   * 三步模型（花蝉 2026-12-06 定的「二加一」）：左栏引导线，点开才出清单。
   * 分段照 onboarding 真实步骤链归并，不另编：
   *   ① 准入登记 = ACCOUNT_READY / MINECRAFT_BOUND / PROFILE_CONFIRMED / RULES_CONFIRMED
   *   ② 通用测试 = GENERAL_EXAM_PASSED
   *   ③ 服务器分流 = DIRECTION_SELECTED / EXAM_READY / WHITELIST_READY
   * 每步的清单项直接读步骤状态，所以清单里的勾不会和真实进度打架。
   */
  const stepStatus = (key: string) =>
    (onboarding?.steps ?? []).find((step) => step.key === key)?.status
  const stepDone = (key: string) => stepStatus(key) === 'COMPLETED'

  /** 通用测试是否已过：既认步骤链，也认考核记录（老账号没有步骤链时靠这条）。 */
  const generalPassed =
    stepDone('GENERAL_EXAM_PASSED') ||
    (recentSession?.stage === 'GENERAL' && recentSession?.result === 'PASSED')

  /** 整合包玩家选完方向就完事，生电还要方向卷。服型从申请里读。 */
  /**
   * 服型优先取 onboarding：真机 2026-12-13 抓到「方向已选，页面还写报考志愿 未选」——
   * 因为此前只读「白名单申请」，而 onboarding 的申请记录（app-xxx）跟白名单申请是两份数据。
   * onboarding 的 progress 一直带着 reviewDirection / serverType，先用它，再回落申请。
   */
  const serverType = application?.serverType ?? onboarding?.serverType ?? ''
  /**
   * 考生报的方向。空串 = 还没选（后端在 DIRECTION_SELECTED 之前给 profile 的默认值）。
   * GENERAL 是整合包/未分流玩家的通用方向，不算具体方向，按「未选」处理。
   */
  const reviewDirection = application?.reviewDirection ?? ''
  /**
   * 方向中文名。GENERAL 是整合包/未分流玩家的通用值，不算具体方向，按「未选」处理。
   * 这两个常量必须定义在 steps 之前 —— steps 的分流清单要用它们。
   */
  const directionName =
    reviewDirection && reviewDirection !== 'GENERAL'
      ? DIRECTION_LABELS[reviewDirection] ?? reviewDirection
      : ''
  const directionChosen = Boolean(directionName)
  /**
   * 后端的 EXAM_READY / WHITELIST_READY 只会返回 AVAILABLE / LOCKED，
   * **从不返回 COMPLETED**（见 OnboardingModule.steps()），所以这两项不能用
   * `status === 'COMPLETED'` 判完成，否则分流那步永远是「没完成」。
   * 改用它们各自真实的结果来源：方向卷成绩、白名单申请状态。
   */
  const whitelistStatus = (application as { status?: string } | null)?.status ?? ''
  const whitelistGranted = ['APPROVED', 'PASSED', 'WHITELISTED'].includes(whitelistStatus)
  const directionExamPassed = recentSession?.stage === 'DIRECTION' && recentSession?.result === 'PASSED'
  const directionSelected = stepDone('DIRECTION_SELECTED')

  const steps = useMemo(() => {
    const registrationItems = [
      { key: 'ACCOUNT_READY', label: '注册账号', done: stepDone('ACCOUNT_READY') },
      { key: 'MINECRAFT_BOUND', label: '绑定游戏内 ID', done: stepDone('MINECRAFT_BOUND') },
      { key: 'PROFILE_CONFIRMED', label: '确认个人资料', done: stepDone('PROFILE_CONFIRMED') },
      { key: 'RULES_CONFIRMED', label: '阅读并确认服务器守则', done: stepDone('RULES_CONFIRMED') },
    ]
    const registrationDone = registrationItems.every((item) => item.done)

    const generalItems = [
      { key: 'GENERAL_EXAM_PASSED', label: '通过通用测试（客观题，即时判分）', done: generalPassed },
    ]

    /**
     * 分流这一步不按 serverType 拆成两套清单：onboarding 的 progress 接口不返回服型，
     * 服型只写在申请记录里，还没申请的新玩家读不到——按它分叉会让清单忽多忽少。
     * 所以固定三项，措辞不预设服型；服型已知时才把最后一项说细。
     */
    const splitItems = [
      {
        key: 'DIRECTION_SELECTED',
        // 已选就把方向写进清单，别只留一个空钩 —— 这一项存在的意义就是让人确认自己报的哪一路。
        label: directionChosen ? `选择服务器与方向（${directionName}）` : '选择服务器与方向',
        done: directionSelected,
      },
      {
        key: 'EXAM_READY',
        label: '完成该服型要求的考核',
        done: directionExamPassed || stepDone('EXAM_READY'),
      },
      {
        key: 'WHITELIST_READY',
        label: serverType === 'MODPACK' ? '白名单自动同步' : serverType === 'SURVIVAL' ? '人工评审与白名单' : '取得白名单',
        done: whitelistGranted,
      },
    ]
    /**
     * 分流这一步的提示只说「现在缺什么」，不能把服型规则当成当前状态写。
     * 之前写成「整合包放行」，玩家其实还没选方向、也没拿到白名单 —— 那是假的。
     */
    const splitHint = !generalPassed
      ? '通过测试后开放'
      : !directionSelected
        ? '待选方向'
        // 已选就报名字，别笼统说「待方向考核」——考生要知道自己在等哪份卷。
        : serverType === 'MODPACK'
          ? (whitelistGranted ? '已放行' : '白名单同步中')
          : (directionExamPassed ? '待人工评审' : '待方向考核')

    return [
      {
        key: 'registration',
        label: '准入登记',
        items: registrationItems,
        done: registrationDone,
        current: !registrationDone,
        locked: false,
        hint: registrationDone ? '已完成' : '待完成',
      },
      {
        key: 'general',
        label: '通用测试',
        items: generalItems,
        done: generalPassed,
        current: registrationDone && !generalPassed,
        locked: !registrationDone,
        hint: generalPassed ? '已通过' : registrationDone ? '待参加' : '完成登记后开放',
      },
      {
        key: 'split',
        label: '服务器分流',
        items: splitItems,
        done: splitItems.every((item) => item.done),
        current: generalPassed && !splitItems.every((item) => item.done),
        locked: !generalPassed,
        hint: splitHint,
      },
    ]
  }, [onboarding, generalPassed, serverType, directionSelected, directionExamPassed, whitelistGranted, directionChosen, directionName])

  /** 当前步：第一个没完成的。全做完了就停在最后一步。 */
  const currentStepIndex = Math.max(0, steps.findIndex((step) => !step.done))

  /**
   * 2026-12-13：这一步到底该点哪儿。
   * 原来行动卡不看当前步，只要没在考试就甩一个「开始考试」——
   * 结果卡在「准入登记 待完成」的人也被推去考试，点下去当然开不出卷。
   * 考核台是入服考核的前台，按钮必须指向当前这一步该做的事。
   */
  /**
   * 当前步该说的一句话。
   * ⚠ 2026-12-13 重排时误删过这一段，结果「待阅卷 / 没通过 / 要求补交」全没了说明，
   *   考生只看到一张卡不知道在等什么。别再因为「它只是一句文案」就顺手删。
   */
  const stageNote = (() => {
    const step = steps[currentStepIndex]
    if (currentSession) return '卷子在你手上，点下面的「继续答题」回去作答。交卷后自动判分，需要人工复核的题目由评审员批阅。'
    const status = recentSession?.status ?? ''
    if (status === 'PENDING_MANUAL_REVIEW' || status === 'SUPPLEMENT_SUBMITTED') {
      return '客观题已经判完，问答题在等管理员或协助者批阅。批阅完成后结果会出现在下面的考核记录里。'
    }
    if (status === 'NEEDS_SUPPLEMENT') {
      return '管理员要求补充作答，回到这份卷子补交就行。'
    }
    if (recentSession?.result === 'FAILED') {
      // 2026-12-15 方案 B：通用卷全客观、自动判分，没过直接重考；只有方向卷才要管理员放行。
      // 以前不分轮次，通用卷没过也写「需要管理员放行」——和实际行为相反。
      // 老数据没有 stage 字段时按方向卷处理（与后端缺省语义一致），所以只认显式 GENERAL。
      const generalRound = recentSession.stage === 'GENERAL'
      if (generalRound) {
        return '客观题，原版生电与整合包共用同一套卷。提交后即时判分；未通过可立即重新参加，无需申请。'
      }
      return recentSession.retakeAuthorized
        ? '管理员已经放行，可以重新开始考试。'
        : '这次没有通过，评分意见已经公布。需要管理员放行后才能重考，现在点也不会发卷。'
    }
    if (step?.key === 'registration') {
      return '确认服务器守则并绑定游戏内 ID。这一步没有人工审核，提交后立即生效，随后即可参加通用测试。'
    }
    if (step?.key === 'general') {
      return '客观题，原版生电与整合包共用同一套卷。提交后即时判分；未通过可立即重新参加，无需申请。'
    }
    return '通过通用测试后按所选服务器分流：整合包服务器直接取得白名单；原版生电服务器另需方向考核与基础考核，由评审员人工批阅。'
  })()

  const nextAction = (() => {
    // 已是成员（后端 onboarding.nextAction.step=MEMBER_EXISTS，2026-12-16 漏洞 B）：
    // 入服流程已经走完，不能再给「开始考试」——点了必然吃 409/43911。
    if (onboarding?.nextAction?.step === 'MEMBER_EXISTS') {
      return { kind: 'member' as const, label: '查看我的档案' }
    }
    const key = steps[currentStepIndex]?.key
    // 这一步该干的事，按「离得最近的阻碍」排序，而不是按「有没有申请」一刀切。
    // 通用测试和选方向都在 onboarding 里办，跟入服申请无关 —— 先判它们，
    // 否则通用卷过了、还没选方向的玩家会被推去填申请，而申请根本没挡着他。
    if (key === 'general') return { kind: 'exam' as const, label: '开始考试' }
    if (key === 'split' && !directionSelected) return { kind: 'onboarding' as const, label: '去选服型与方向' }
    if (!application?.applicationId) return { kind: 'apply' as const, label: '去填「入服申请」' }
    if (key === 'registration') return { kind: 'onboarding' as const, label: '去完成准入登记' }
    return { kind: 'exam' as const, label: '开始考试' }
  })()

  /** 考籍条用：已走完几步 / 报考志愿。 */
  const doneStepCount = steps.filter((step) => step.done).length
  /**
   * 报考志愿 = 服型 + 方向。以前这里只判了服型，方向字段压根没读，
   * 于是不管你选红石还是建筑，这一格都写「原版生电服」——方向等于没展示过。
   * 整合包的 GENERAL 是「通用」，不是某个具体方向，不拼在后面免得读成「整合包服 · 通用」。
   */
  const serverTypeLabel = SERVER_TYPE_LABELS[serverType] ?? ''
  const directionLabel = serverTypeLabel
    ? directionName
      ? `${serverTypeLabel} · ${directionName}`
      : serverTypeLabel
    : directionName || '未选'





  /** 没过且没放行：按钮直接禁用，别等人点了才吃 409/43916。 */
  const retakeBlocked =
    !currentSession && recentSession?.result === 'FAILED' && !recentSession.retakeAuthorized

  const answeredCount = paperQuestions.filter((question) => {
    const value = answers[question.questionId]
    if (!value) return false
    return question.type === 'SHORT_TEXT'
      ? value.textAnswer.trim().length > 0
      : value.selectedOptionIds.length > 0
  }).length

  const fillAnswers = (next: ExamPaperView) => {
    const initial: Record<string, { selectedOptionIds: string[]; textAnswer: string }> = {}
    for (const answer of next.answers ?? next.savedAnswers ?? []) {
      initial[answer.questionId] = {
        selectedOptionIds: answer.selectedOptionIds ?? [],
        textAnswer: answer.textAnswer ?? '',
      }
    }
    setAnswers(initial)
  }

  const openPaper = async (sessionId: string) => {
    setExamBusy(true)
    setExamError('')
    setExamNotice('')
    try {
      const next = (await getExamPaper(sessionId)) as ExamPaperView
      setPaper(next)
      fillAnswers(next)
    } catch (e) {
      setExamError(e instanceof ApiError ? describeApiError(e.code, e.message) : '试卷加载失败，请稍后重试。')
    } finally {
      setExamBusy(false)
    }
  }

  const startExam = async () => {
    setStarting(true)
    setExamError('')
    setExamNotice('')
    try {
      // 两轮制：通用守则卷先考（所有人），过了才轮到方向卷。后端对显式传 stage 的请求强校验顺序，
      // 所以这里必须按 onboarding 的真实进度选轮次，不能一律按方向出卷。
      const onboarding = (await getOnboardingProgress()) as { steps?: Array<{ key?: string; status?: string }> } | null
      const generalDone = (onboarding?.steps ?? [])
        .some((step) => step.key === 'GENERAL_EXAM_PASSED' && step.status === 'COMPLETED')
      const stage = generalDone ? 'DIRECTION' : 'GENERAL'
      /**
       * 方向卷的 `applicationId` 必须是 **onboarding 申请号**（`app-`）。
       *
       * ⚠ 2026-12-15 真 bug：旧代码取的是 `GET /whitelist/me/applications/current` 的
       * `applicationId`（形如 `wl-1008`），而后端 handoff 第一行就是
       * `if (!applicationId.startsWith("app-")) throw 409/43910 onboarding not ready`。
       * 于是方向卷**永远开不出来**；同时白名单申请又要 exam PASSED 才让交，
       * 两边互相挡 → 「前往考核 ⇄ 填申请」死循环（真容器实测：传 `wl-1011` 恒 43910）。
       */
      const onboardingId = (onboarding as { applicationId?: string | null } | null)?.applicationId ?? ''
      if (stage === 'DIRECTION' && !onboardingId) {
        setExamError('方向考核需要先在「入服申请」里完成登记并选定服型与方向。先去办那一步，再回来考。')
        return
      }
      /**
       * 通用卷不带 `applicationId`：它是注册后第一件事，与入服申请无关
       * （花蝉 2026-11-27：「开始考试……不需要有入服申请」）。
       */
      const created = (await createExamSession({
        ...(stage === 'DIRECTION' && onboardingId ? { applicationId: onboardingId } : {}),
        stage,
        idempotencyKey: newIdempotencyKey(),
      })) as ExamSessionView
      setCurrentSession(created)
      await openPaper(created.sessionId)
    } catch (e) {
      setExamError(e instanceof ApiError ? describeApiError(e.code, e.message) : '创建考试失败，请稍后重试。')
    } finally {
      setStarting(false)
    }
  }

  const toggleOption = (questionId: string, optionId: string, multiple: boolean) => {
    setExamError('')
    // 标记「有未保存的改动」，自动保存定时器据此决定要不要发。
    dirty.current = true
    setAnswers((current) => {
      const previous = current[questionId] ?? { selectedOptionIds: [], textAnswer: '' }
      const selected = previous.selectedOptionIds
      const nextIds = multiple
        ? selected.includes(optionId)
          ? selected.filter((id) => id !== optionId)
          : [...selected, optionId]
        : [optionId]
      return { ...current, [questionId]: { ...previous, selectedOptionIds: nextIds } }
    })
  }

  const answerPayload = () =>
    Object.entries(answers).map(([questionId, value]) => ({
      questionId,
      ...(value.textAnswer.trim() ? { textAnswer: value.textAnswer } : {}),
      ...(value.selectedOptionIds.length ? { selectedOptionIds: value.selectedOptionIds } : {}),
    }))

  /**
   * 答案自动存服务器（花蝉 2026-12-15 定：「考试内容答题内容可以存，以免答案丢失」）。
   *
   * 以前这里**只有手动「保存草稿」**，考生答了半小时切页/刷新就全没了。
   * 逐题作答后 `dirty` 置位，定时器每 20 秒把有变化的答案推一次
   * （`PUT /exams/me/sessions/{id}/answers`，落 `exam_sessions.answer_snapshot`，
   * 重进卷面由 `paperView.answers` 回填）。
   *
   * 三条必须守住的：
   * ① 只在 `IN_PROGRESS` 且确实改过（`dirty`）时发，不做空转；
   * ② 失败不打扰考生 —— 存不上只在角落说一句，绝不能把人拦在卷面上；
   * ③ 自动保存**不碰** `examBusy`：那是切页/交卷的忙碌态，会被这里误锁。
   */
  const dirty = useRef(false)
  const autoSaveNoticeRef = useRef<number | null>(null)
  /**
   * 定时器闭包会一直看到首帧的 `answers`（初始 `{}`），所以用 ref 同步最新值。
   * 不加这一层，自动保存每次都在发空答案 —— 界面看着「已自动保存」，
   * 服务器那边却把考生刚写的答案覆盖成空数组，比不存还糟。
   */
  const answersRef = useRef(answers)
  answersRef.current = answers
  const payloadOfRef = () =>
    Object.entries(answersRef.current).map(([questionId, value]) => ({
      questionId,
      ...(value.textAnswer.trim() ? { textAnswer: value.textAnswer } : {}),
      ...(value.selectedOptionIds.length ? { selectedOptionIds: value.selectedOptionIds } : {}),
    }))

  useEffect(() => {
    if (!currentSession || !paper) return
    if (currentSession.status && currentSession.status !== 'IN_PROGRESS') return
    const timer = window.setInterval(() => {
      if (!dirty.current) return
      // 清位放在最前：即使这次失败也不会连发两次同一份内容（下一轮还会再试）。
      dirty.current = false
      void saveExamAnswers(currentSession.sessionId, {
        answers: payloadOfRef(),
        idempotencyKey: newIdempotencyKey(),
      })
        .then(() => {
          setExamError('')
          setExamNotice('答案已自动保存')
          if (autoSaveNoticeRef.current) window.clearTimeout(autoSaveNoticeRef.current)
          autoSaveNoticeRef.current = window.setTimeout(() => setExamNotice(''), 1500)
        })
        .catch(() => {
          // 存不上不打断作答：置回 dirty，下一轮重试；提示走角落，不进 examError。
          dirty.current = true
        })
    }, 20000)
    return () => window.clearInterval(timer)
    // answers 不进依赖：定时器要拿最新的答案，但它本身不该因每次敲字重建。
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [currentSession, paper])

  // 离开页面前尽量把最后一点改动推上去（best-effort，不 await）。
  useEffect(() => {
    const onHide = () => {
      if (!dirty.current || !currentSession) return
      dirty.current = false
      void saveExamAnswers(currentSession.sessionId, {
        answers: payloadOfRef(),
        idempotencyKey: newIdempotencyKey(),
      })
    }
    window.addEventListener('beforeunload', onHide)
    document.addEventListener('visibilitychange', onHide)
    return () => {
      window.removeEventListener('beforeunload', onHide)
      document.removeEventListener('visibilitychange', onHide)
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [currentSession])

  const saveDraft = async () => {
    if (!currentSession) return
    setExamBusy(true)
    setExamError('')
    setExamNotice('')
    try {
      await saveExamAnswers(currentSession.sessionId, {
        answers: answerPayload(),
        idempotencyKey: newIdempotencyKey(),
      })
      setExamNotice('草稿已保存，可以关掉页面稍后继续。')
    } catch (e) {
      setExamError(e instanceof ApiError ? describeApiError(e.code, e.message) : '草稿保存失败，请稍后重试。')
    } finally {
      setExamBusy(false)
    }
  }

  const submitPaper = async () => {
    if (!currentSession) return
    const unanswered = paperQuestions.filter((question) => {
      const value = answers[question.questionId]
      if (!value) return true
      return question.type === 'SHORT_TEXT'
        ? value.textAnswer.trim().length === 0
        : value.selectedOptionIds.length === 0
    })
    const tip =
      unanswered.length > 0
        ? `还有 ${unanswered.length} 道题没作答，提交后不能再修改。确定提交吗？`
        : '提交后不能再修改，确定提交吗？'
    if (typeof window !== 'undefined' && !window.confirm(tip)) return

    setSubmittingPaper(true)
    setExamError('')
    setExamNotice('')
    try {
      // 答案要跟交卷一起递：后端按 body.answers 判分，只给 sessionId 会被当空答案拒掉。
      await submitExam(currentSession.sessionId, {
        answers: answerPayload(),
        idempotencyKey: newIdempotencyKey(),
      })
      setPaper(null)
      setCurrentSession(null)
      setExamNotice('试卷已提交。判分完成后，结果会出现在下面的考核记录里。')
      // 页内提示留着（判分是后面的事），右下再给一条「刚刚做成了」的回执
      notify.toast('试卷已提交，判分结果会出现在考核记录里')
      refreshCurrent()
      refreshProgress()
      void run(() => getMyExamSessions({ page, pageSize }))
    } catch (e) {
      setExamError(e instanceof ApiError ? describeApiError(e.code, e.message) : '提交失败，请稍后重试。')
    } finally {
      setSubmittingPaper(false)
    }
  }

  return (
    <PageLayout variant="account">
      <div className={standalone ? 'mx-auto w-full max-w-4xl' : undefined}>
      <div className="mb-6">
        <div className="flex items-center gap-3 mb-2">
          <Seal text="考" />
          <h1 className="font-display text-2xl text-indigo">{standalone ? '考核台' : '考核'}</h1>
          {/* 工作入口。2026-12-13 花蝉打回：「阅卷台的进入按钮呢？进入审核页面的按钮呢？
              发起聊天的按钮呢？」—— 考核台是协助者每天要开的页，干活的门得在这儿。
              邀请码沿用 2026-12-08 的口径，ADMIN+ 可见。 */}
          <div className="ml-auto flex shrink-0 flex-wrap items-center gap-2">
            {isHelper && (
              <Link
                to={ROUTES.ADMIN_EXAMS}
                className="rounded px-2 py-1 text-[11.5px] text-indigo/85 transition-colors hover:bg-indigo/10 hover:text-indigo"
              >
                阅卷台
              </Link>
            )}
            {isHelper && (
              <Link
                to={ROUTES.ADMIN_APPROVALS}
                className="rounded px-2 py-1 text-[11.5px] text-indigo/85 transition-colors hover:bg-indigo/10 hover:text-indigo"
              >
                审核台
              </Link>
            )}
            <Link
              to={ROUTES.MESSAGES}
              className="rounded px-2 py-1 text-[11.5px] text-text-muted transition-colors hover:text-text-primary"
            >
              发起聊天
            </Link>
            {canManageInvites && (
              <Link
                to={ROUTES.ADMIN_INVITATIONS}
                className="rounded px-2 py-1 text-[11.5px] text-ochre/85 transition-colors hover:bg-ochre/10 hover:text-ochre"
              >
                邀请码管理
              </Link>
            )}
          </div>
        </div>
        <InkStroke />
        <p className="mt-3 text-xs text-text-secondary">
          {standalone
            ? '准入考核的进度、答卷与批阅结果都在这里。'
            : '这里记录你的准入考核进度与批阅结果。'}
        </p>
      </div>

      {!standalone && (
      <section className="panel-ink p-4 mb-4">
        <h2 className="font-display text-sm text-ochre">注册记录</h2>
        <dl className="mt-2 divide-y divide-ink/10 text-sm">
          <div className="flex items-baseline justify-between gap-4 py-2">
            <dt className="text-text-muted">账号 ID</dt>
            <dd className="font-mono text-xs text-text-primary">{user?.publicId || user?.userId || '—'}</dd>
          </div>
          <div className="flex items-baseline justify-between gap-4 py-2">
            <dt className="text-text-muted">注册时间</dt>
            <dd className="text-text-primary">
              {user?.createdAt ? <TimeDisplay iso={user.createdAt} /> : '—'}
            </dd>
          </div>
          <div className="flex items-baseline justify-between gap-4 py-2">
            <dt className="text-text-muted">当前身份</dt>
            <dd className="text-text-primary">{user?.role ?? '—'}</dd>
          </div>
        </dl>
      </section>
      )}

      {/* ── 报考信息 + 三段进度（2026-12-13 重排）：
          原来是四格考籍条 + 一张「左三步、右当前步」的大表格，两层都在讲「走到哪」，
          信息重复、版面也被表格撑满。合成一条：上面一行志愿与战绩，下面三段进度，
          当前这一段点亮，其余压暗 —— 一眼知道走了多远、现在卡在哪儿。 ── */}
      <section className="mb-3 overflow-hidden rounded-lg border border-ink/15 bg-paper-bg">
        <div className="flex flex-wrap items-baseline justify-between gap-x-6 gap-y-1 px-5 py-3">
          <div className="flex items-baseline gap-2">
            <span className="text-[10px] tracking-[0.16em] text-text-muted">报考志愿</span>
            <span className="font-display text-[15px] text-text-primary">{directionLabel}</span>
          </div>
          <div className="flex items-baseline gap-4 text-[11px] text-text-muted">
            <span>{applicationChecked ? `已完成 ${doneStepCount} / ${steps.length} 步` : '读取中…'}</span>
            <span>{data?.total ? `考核 ${data.total} 场` : '尚无考核'}</span>
          </div>
        </div>

        <ol className="grid grid-cols-3 border-t border-ink/10">
          {steps.map((step, index) => {
            const isCurrent = index === currentStepIndex && !step.done
            return (
              <li
                key={step.key}
                className={[
                  'px-4 py-3',
                  index > 0 ? 'border-l border-ink/10' : '',
                  isCurrent ? 'bg-ochre/[0.08]' : '',
                ].join(' ')}
              >
                <div className="flex items-center gap-2">
                  <span
                    className={`font-display text-[13px] ${
                      step.done ? 'text-jade' : isCurrent ? 'text-ochre' : 'text-text-muted'
                    }`}
                  >
                    {['一', '二', '三'][index]}
                  </span>
                  <span
                    className={`truncate text-[12.5px] ${
                      step.done
                        ? 'text-text-muted'
                        : isCurrent
                          ? 'font-medium text-text-primary'
                          : 'text-text-secondary'
                    }`}
                  >
                    {step.label}
                  </span>
                  {step.done && <span className="shrink-0 text-[11px] text-jade">✓</span>}
                </div>
                <p
                  className={`mt-1 pl-6 text-[11px] leading-5 ${
                    isCurrent ? 'text-ochre' : 'text-text-muted'
                  }`}
                >
                  {step.done ? '已走完' : step.hint}
                </p>
              </li>
            )
          })}
        </ol>
      </section>

      {/* ── 当前这一步：整页的主角（2026-12-13 重排）。
          原来是「左三步 + 右当前步」的档案表格，稳是稳，但三步清单全摊在一屏，
          当前步反而被淹掉。改成只展开当前这一步，其余交给上面的进度条一句话交代。 ── */}
      <section className="mb-0 overflow-hidden rounded-t-lg border border-ink/15 bg-paper-bg">
        {!applicationChecked ? (
          <LoadingState text="正在读取考核进度…" />
        ) : (
          <>
            <div className="border-b border-ink/10 px-6 pb-4 pt-5">
              <p className="font-display text-[11px] tracking-[0.2em] text-ochre">
                第 {Math.min(currentStepIndex + 1, steps.length)} 步 / 共 {steps.length} 步 · 当前办理
              </p>
              <h2 className="mt-2 font-display text-2xl text-indigo">
                {steps[currentStepIndex]?.label ?? '准入考核'}
              </h2>
              <p className="mt-2 text-[13px] leading-7 text-text-secondary">{stageNote}</p>
            </div>

            <ul className="space-y-2 px-6 py-4">
              {(steps[currentStepIndex]?.items ?? []).map((item) => (
                <li key={item.key} className="flex items-start gap-3 text-[13px] leading-7">
                  <span
                    aria-hidden="true"
                    className={`mt-[9px] h-[10px] w-[10px] shrink-0 rounded-sm border ${
                      item.done ? 'border-jade bg-jade' : 'border-ink/25'
                    }`}
                  />
                  <span className={item.done ? 'text-text-muted line-through' : 'text-text-primary'}>
                    {item.label}
                  </span>
                  <span
                    className={`ml-auto shrink-0 text-[11px] ${item.done ? 'text-jade' : 'text-text-muted'}`}
                  >
                    {item.done ? '已完成' : '未完成'}
                  </span>
                </li>
              ))}
            </ul>
          </>
        )}
      </section>


      {/* ── 观察期卡（花蝉 2026-12-08 定的业务规则）：审核通过后的 3 周观察期。
           阶段由后端按时间算（stage），前端只管按 stage 显示，不自己算日期。
           只在「已通过审核」后才出现 —— 没通过的人不该看到这张卡。 ── */}
      {whitelistGranted && application?.probation && application.probation.stage !== 'NOT_STARTED' && (
        <section className="panel-ink mb-4 overflow-hidden">
          <div className="flex flex-wrap items-baseline justify-between gap-2 border-b border-ink/20 px-5 py-3.5">
            <h2 className="font-display text-sm text-indigo">观察期</h2>
            <span className="text-[11px] text-text-muted">通过审核后 3 周，到期由协助者判定是否转正</span>
          </div>
          <div className="px-5 py-4">
            {application.probation.stage === 'ON_PROBATION' && (
              <div className="flex flex-wrap items-center gap-x-6 gap-y-2">
                <p className="text-[13px] text-text-secondary">
                  你正在观察期内，还有{' '}
                  <span className="font-display text-lg text-ochre">{application.probation.daysLeft}</span>{' '}
                  天到期。
                </p>
                {application.probation.dueAt && (
                  <p className="text-[12px] text-text-muted">
                    到期日 <TimeDisplay iso={application.probation.dueAt} />
                  </p>
                )}
              </div>
            )}
            {application.probation.stage === 'DUE' && (
              <p className="text-[13px] leading-7 text-text-secondary">
                观察期已满
                {application.probation.daysOverdue ? `（超期 ${application.probation.daysOverdue} 天）` : ''}
                ，正在等协助者判定是否转正。系统不会自动转正，这一刀由人下。
              </p>
            )}
            {application.probation.stage === 'PASSED' && (
              <p className="text-[13px] leading-7 text-jade">
                观察期已结束，你已转正。
                {application.probation.decidedAt && (
                  <span className="text-text-muted">
                    {' '}（<TimeDisplay iso={application.probation.decidedAt} /> 判定）
                  </span>
                )}
              </p>
            )}
            {application.probation.stage === 'FAILED' && (
              <p className="text-[13px] leading-7 text-cinnabar">
                观察期未通过，本次准入资格已失效。如需再次申请，请联系协助者。
              </p>
            )}
          </div>
        </section>
      )}

      {/* ── 阅卷人申请（花蝉 2026-12-14 定）：考核通过 + 3 周观察期转正后可自荐。
           挂在观察期卡后面：还没走到这一步的人不需要看到「申请当阅卷人」。 ── */}
      {whitelistGranted && <div className="mb-4"><ReviewerApplicationCard /></div>}

      {/* 行动卡：深墨底承托「现在能不能点」，与纸面卡拉开层级 */}
      <section className="mb-3 overflow-hidden rounded-b-lg border border-t-0 border-ink/15 bg-indigo px-6 py-5 text-rice-50">
        {!currentChecked && <p className="text-xs text-rice-50/70">正在检查是否有进行中的考试…</p>}

        {currentChecked && !currentSession && !paper && (
          <div className="flex flex-wrap items-center justify-between gap-4">
            <div className="min-w-0">
              <p className="text-[11px] tracking-[0.18em] text-rice-50/60">下一步</p>
              <p className="mt-1.5 font-display text-lg">
                {nextAction.kind === 'member'
                  ? '已经是成员了'
                  : nextAction.kind === 'apply'
                    ? '先填一份入服申请'
                    : nextAction.kind === 'onboarding'
                      ? nextAction.label.replace('去', '')
                      : retakeBlocked
                        ? '等管理员放行后再考'
                        : '可以开始这次考核了'}
              </p>
              <p className="mt-1 text-xs leading-relaxed text-rice-50/75">
                {nextAction.kind === 'member'
                  ? '准入流程已经走完，不用再考一次。'
                  : nextAction.kind === 'apply'
                    ? '方向和服型都定在申请里，之后才是考试。'
                    : nextAction.kind === 'onboarding'
                      ? '在「入服申请」那边办，办完回来这里会自动接着走。'
                      : retakeBlocked
                        ? '上一次没通过，需要管理员放行；现在点也不会发卷。'
                        : steps[currentStepIndex]?.key === 'general'
                          ? '客观题，交卷即时判分。不用等入服申请，现在就能考。'
                          : '交卷先自动判分，需要人工复核的题由评审批阅。'}
              </p>
            </div>
            {nextAction.kind === 'exam' ? (
              <button
                type="button"
                onClick={() => void startExam()}
                disabled={starting || retakeBlocked}
                title={retakeBlocked ? '这次没通过，要等管理员放行才能重考' : undefined}
                className="shrink-0 rounded-md bg-rice-50 px-5 py-2 font-display text-sm text-indigo transition-opacity hover:opacity-90 disabled:opacity-40"
              >
                {starting ? '正在创建…' : '开始考试'}
              </button>
            ) : (
              <Link
                to={
                  nextAction.kind === 'member'
                    ? ROUTES.PROFILE
                    : nextAction.kind === 'apply'
                      ? ROUTES.MY_WHITELIST
                      : ROUTES.ONBOARDING
                }
                className="shrink-0 rounded-md bg-rice-50 px-5 py-2 font-display text-sm text-indigo transition-opacity hover:opacity-90"
              >
                {nextAction.label}　→
              </Link>
            )}
          </div>
        )}

        {currentSession && !paper && (
          <div className="flex flex-wrap items-center justify-between gap-4">
            {/* 2026-12-08：原来这里又写一遍「进行中的考核 + 卷名」，与上方考籍登记表右栏
                的标题完全重复。行动卡只留「什么时候开始/截止 + 按钮」，标题交给上面那张表。 */}
            <div className="min-w-0">
              <p className="text-[11px] tracking-[0.18em] text-rice-50/60">答题窗口</p>
              <p className="mt-1.5 font-display text-lg">
                开始于 <TimeDisplay iso={currentSession.createdAt} />
              </p>
              <p className="mt-1 text-xs text-rice-50/75">
                {currentSession.expiresAt
                  ? <>截止 <TimeDisplay iso={currentSession.expiresAt} /> · 到点自动收卷</>
                  : '不限时，交卷为止'}
              </p>
            </div>
            <div className="flex shrink-0 items-center gap-2">
              <StatusPill status={currentSession.status} />
              <button
                type="button"
                onClick={() => void openPaper(currentSession.sessionId)}
                className="rounded-md bg-rice-50 px-5 py-2 font-display text-sm text-indigo transition-opacity hover:opacity-90"
              >
                继续答题
              </button>
            </div>
          </div>
        )}

        {examError && <p className="mt-3 text-xs text-cinnabar">{examError}</p>}
        {examNotice && (
          <p role="status" className="mt-3 rounded-md bg-rice-50/15 px-3 py-2 text-xs text-rice-50">
            {examNotice}
          </p>
        )}

        {paper && currentSession && (
          <div className="panel-ink mt-3 p-4">
            <div className="flex items-start justify-between gap-3">
              <div>
                <h3 className="font-display text-sm text-ochre">
                  答题 · {currentSession.title ?? currentSession.direction ?? '准入考核'}
                </h3>
                <p className="mt-1 text-xs text-text-muted">
                  {paper.timeLimitMinutes ? `限时 ${paper.timeLimitMinutes} 分钟` : '不限时'}
                  {paper.passScore != null ? ` · 及格 ${paper.passScore} 分` : ''}
                  {' · '}共 {paperQuestions.length} 题
                </p>
              </div>
              <button
                type="button"
                onClick={() => setPaper(null)}
                className="text-xs text-text-secondary underline hover:text-text-primary"
              >
                收起
              </button>
            </div>

            {examBusy && <LoadingState />}

            {!examBusy && paperQuestions.length === 0 && (
              <EmptyState
                title="这份试卷还没有题目"
                text="模板可能还没发布题目，请联系管理员确认后再开始考试。"
              />
            )}

            <div className="mt-3 space-y-4">
              {paperQuestions.map((question, index) => {
                const value = answers[question.questionId] ?? { selectedOptionIds: [], textAnswer: '' }
                const isShort = question.type === 'SHORT_TEXT'
                const multiple = question.type === 'MULTIPLE_CHOICE'
                return (
                  <div key={question.questionId} className="rounded-sm border border-ink/20 p-3">
                    <div className="flex items-start justify-between gap-3">
                      <p className="text-sm text-text-primary">
                        {index + 1}. {question.stem ?? '题干缺失'}
                      </p>
                      <span className="shrink-0 text-[11px] text-text-muted">
                        {QUESTION_TYPE_LABELS[question.type ?? ''] ?? question.type ?? '题目'} · {question.score ?? 0} 分
                      </span>
                    </div>

                    {isShort ? (
                      <textarea
                        value={value.textAnswer}
                        onChange={(event) => {
                          const textAnswer = event.target.value
                          // 简答题也要标脏，否则只在选择题上起作用。
                          dirty.current = true
                          setAnswers((current) => ({
                            ...current,
                            [question.questionId]: { ...value, textAnswer },
                          }))
                          setExamError('')
                        }}
                        rows={4}
                        maxLength={2000}
                        aria-label={`第 ${index + 1} 题作答`}
                        placeholder="写下你的答案（可保存草稿，交卷前都能改）"
                        className="mt-2 w-full rounded-md border border-ink-600 bg-surface-dark px-3 py-2 text-sm text-text-primary outline-none focus:border-indigo"
                      />
                    ) : (
                      <div className="mt-2 space-y-1">
                        {(question.options ?? []).map((option) => (
                          <label
                            key={option.optionId}
                            className="flex items-start gap-2 text-sm text-text-secondary"
                          >
                            <input
                              type={multiple ? 'checkbox' : 'radio'}
                              name={`exam-${question.questionId}`}
                              checked={value.selectedOptionIds.includes(option.optionId)}
                              onChange={() => toggleOption(question.questionId, option.optionId, multiple)}
                              className="mt-1"
                            />
                            <span>{option.text ?? option.optionId}</span>
                          </label>
                        ))}
                        {(question.options ?? []).length === 0 && (
                          <p className="text-xs text-text-muted">这道题还没有选项，请联系管理员。</p>
                        )}
                      </div>
                    )}
                  </div>
                )
              })}
            </div>

            <div className="mt-4 flex flex-wrap items-center gap-3 border-t border-ink/20 pt-3">
              <button
                type="button"
                onClick={() => void saveDraft()}
                disabled={examBusy || submittingPaper}
                className="rounded-full border border-ink/30 bg-rice-50 px-4 py-1.5 text-xs text-ink-800 transition-colors hover:bg-rice-100 disabled:opacity-50"
              >
                保存草稿
              </button>
              <button
                type="button"
                onClick={() => void submitPaper()}
                disabled={examBusy || submittingPaper}
                className="rounded-full bg-ochre px-5 py-2 text-xs font-semibold text-rice-50 shadow-sm transition-colors hover:bg-ochre-ink hover:text-rice-50 disabled:opacity-60"
              >
                {submittingPaper ? '提交中…' : '提交试卷'}
              </button>
              <span className="text-xs text-text-muted">
                已答 {answeredCount} / {paperQuestions.length} 题。交卷后不能再修改，未批阅的简答题会进入人工阅卷。
              </span>
            </div>
          </div>
        )}
      </section>

      <div className="grid gap-3 lg:grid-cols-[1fr_340px]">
        <section className="panel-ink p-5">
          <h2 className="font-display text-sm text-indigo">考试须知</h2>
          <ol className="mt-3 space-y-2.5">
            {[
              ['一', '时长与题量以卷面为准，自发卷起计时；中途离开、断线都不暂停。'],
              ['二', '在线作答，一次交卷，交卷后不能修改；没作答的题按 0 分计。'],
              ['三', '客观题自动判分，主观题由管理员或协助者复核后出结果。'],
              ['四', '未通过可看批阅意见；重考要等管理员放行，放行后即可再考。'],
            ].map(([no, text]) => (
              <li key={no} className="flex gap-3 text-xs leading-7 text-text-secondary">
                <span className="shrink-0 font-display text-ochre">{no}</span>
                <span>{text}</span>
              </li>
            ))}
          </ol>
          <p className="mt-3 rounded-md bg-cinnabar/[0.07] px-3 py-2 text-[11px] leading-relaxed text-cinnabar">
            作弊、代考、泄露题目的，本次成绩作废，并按服规处理。
          </p>
        </section>

        <section className="panel-ink p-4">
          <h2 className="mb-3 flex items-baseline justify-between gap-2 font-display text-sm text-indigo">
            我的考核记录
            {data?.total ? <em className="font-sans text-[11px] not-italic text-text-muted">共 {data.total} 场</em> : null}
          </h2>
        {loading && <LoadingState />}

        {!loading && listError && (
          <ErrorState
            message={
              listError.code === 41000 || listError.code === 41001 || listError.code === 41002
                ? '登录状态已失效，请重新登录后再看考核记录。'
                : listError.code < 0
                  ? '网络异常，请检查连接后重试'
                  : describeApiError(listError.code, listError.message)
            }
            onRetry={
              listError.code === 41000 || listError.code === 41001 || listError.code === 41002
                ? undefined
                : () => run(() => getMyExamSessions({ page, pageSize }))
            }
          />
        )}

        {!loading && !listError && !data?.items?.length && (
          <EmptyState
            title="还没有考核记录"
            text="开始一场考核并交卷后，这里会显示判分结果与批阅意见。"
            action={
              <Link to={ROUTES.MY_EXAMS} className="text-xs text-ochre underline-offset-2 hover:underline">
                回到页面顶部开始考试
              </Link>
            }
          />
        )}

        {!loading && !listError && data?.items?.map((session) => (
          <SessionRow key={session.sessionId} session={session} />
        ))}

        {!loading && !listError && data && data.total > pageSize && (
          <Pagination page={page} pageSize={pageSize} total={data.total} onChange={goTo} />
        )}
        </section>
      </div>

      </div>
    </PageLayout>
  )
}
