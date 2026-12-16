/**
 * 考核页双视图（2026-12-02 花蝉定）：
 *   - 普通玩家只看自己的考核记录，**不应**去调阅卷人接口
 *   - 阅卷人（OWNER / ADMIN / HELPER）必须多出「待批阅的新人试卷」一段
 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, cleanup, fireEvent, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'

const mySessions = {
  items: [{ sessionId: 's-1', title: '生存服考核', status: 'AUTO_PASSED', createdAt: '2026-12-01T10:00:00Z' }],
  page: 1,
  pageSize: 20,
  total: 1,
}

const pendingSessions = {
  items: [{ sessionId: 's-2', displayNameSnapshot: '新人甲', status: 'PENDING_MANUAL_REVIEW', createdAt: '2026-12-02T09:00:00Z' }],
  page: 1,
  pageSize: 20,
  total: 1,
}

const getMyExamSessions = vi.fn(
  async (_params?: Record<string, unknown>): Promise<Record<string, unknown>> => mySessions,
)
const getAdminExamSessions = vi.fn(async (params?: Record<string, unknown>) => {
  // 2026-12-03：组件改成一次请求带逗号分隔的多个状态（PENDING_MANUAL_REVIEW,SUPPLEMENT_SUBMITTED），
  // 这里按集合判断，别再全等 —— 否则一条都匹配不上，待阅卷队列永远是空的。
  const statuses = String(params?.status ?? '').split(',')
  return statuses.includes('PENDING_MANUAL_REVIEW') ? pendingSessions : { ...pendingSessions, items: [] }
})

const currentSession = {
  sessionId: 's-live',
  title: '生存服考核',
  status: 'IN_PROGRESS',
  createdAt: '2026-12-04T01:00:00Z',
  expiresAt: '2026-12-04T02:00:00Z',
}

const paper = {
  sessionId: 's-live',
  timeLimitMinutes: 60,
  passScore: 60,
  questions: [
    {
      questionId: 'q-1',
      type: 'SINGLE_CHOICE',
      stem: '末影箱能否被活塞推动？',
      score: 5,
      options: [
        { optionId: 'o-1', text: '能' },
        { optionId: 'o-2', text: '不能' },
      ],
    },
    { questionId: 'q-2', type: 'SHORT_TEXT', stem: '简述红石中继器的作用。', score: 10 },
  ],
}

const getCurrentExamSession = vi.fn(async () => null as unknown)
const getExamPaper = vi.fn(async (_sessionId: string) => paper)
const saveExamAnswers = vi.fn(async (_sessionId: string, _body: unknown) => ({}))
const submitExam = vi.fn(async (_sessionId: string, _body?: unknown) => ({}))
const createExamSession = vi.fn(async (_body: unknown) => currentSession)
const getCurrentWhitelistApplication = vi.fn(async (): Promise<Record<string, unknown> | null> => ({ applicationId: 'app-1' }))
/**
 * 三步模型的唯一依据（2026-12-06）。默认给「登记全部完成、通用测试待参加」，
 * 各用例按需再改；这个 mock 缺了会直接抛「No export defined」，整个文件全红。
 */
/** 默认进度：登记全部完成、通用测试待参加。工厂函数 —— 每个用例都拿一份新的，
 *  否则某条用例 mockResolvedValue 覆盖过之后，mockClear() 清不掉，会漏到后面所有用例。 */
const defaultOnboardingSteps = () => ({
  steps: [
    { key: 'ACCOUNT_READY', status: 'COMPLETED' },
    { key: 'MINECRAFT_BOUND', status: 'COMPLETED' },
    { key: 'PROFILE_CONFIRMED', status: 'COMPLETED' },
    { key: 'RULES_CONFIRMED', status: 'COMPLETED' },
    { key: 'GENERAL_EXAM_PASSED', status: 'AVAILABLE' },
    { key: 'DIRECTION_SELECTED', status: 'LOCKED' },
    { key: 'EXAM_READY', status: 'LOCKED' },
    { key: 'WHITELIST_READY', status: 'LOCKED' },
  ],
})

const getOnboardingProgress = vi.fn(async (): Promise<{
  applicationId?: string | null
  steps: Array<{ key: string; status: string }>
}> => defaultOnboardingSteps())

vi.mock('../../api/modules/account', () => ({
  getMyExamSessions: (params?: Record<string, unknown>) => getMyExamSessions(params),
  getAdminExamSessions: (params?: Record<string, unknown>) => getAdminExamSessions(params),
  getCurrentExamSession: () => getCurrentExamSession(),
  getExamPaper: (sessionId: string) => getExamPaper(sessionId),
  saveExamAnswers: (sessionId: string, body: unknown) => saveExamAnswers(sessionId, body),
  submitExam: (sessionId: string, body?: unknown) => submitExam(sessionId, body),
  createExamSession: (body: unknown) => createExamSession(body),
  getCurrentWhitelistApplication: () => getCurrentWhitelistApplication(),
  getOnboardingProgress: () => getOnboardingProgress(),
}))

let currentRole: 'USER' | 'HELPER' = 'USER'
vi.mock('../../hooks/useCurrentUser', () => ({
  useCurrentUser: () => ({
    userId: 'usr_1',
    publicId: '丙午-0001',
    role: currentRole,
    username: 'tester',
    createdAt: '2026-11-24T10:00:00Z',
  }),
}))

import { ExamPage } from './ExamPage'

describe('ExamPage 双视图', () => {
  beforeEach(() => {
    cleanup()
    getMyExamSessions.mockClear()
    getAdminExamSessions.mockClear()
    getCurrentExamSession.mockClear()
    getExamPaper.mockClear()
    saveExamAnswers.mockClear()
    submitExam.mockClear()
    createExamSession.mockClear()
    getCurrentExamSession.mockResolvedValue(null)
    getCurrentWhitelistApplication.mockResolvedValue({ applicationId: 'app-1' })
    getMyExamSessions.mockResolvedValue(mySessions)
    // 注意：mockClear() 只清调用记录，清不掉 mockResolvedValue。
    // 某个用例用 mockResolvedValue 改过默认值后，不清实现就会漏给后面所有用例。
    getOnboardingProgress.mockReset()
    getOnboardingProgress.mockResolvedValue(defaultOnboardingSteps())
  })

  // 2026-12-13 真 bug：「报考方向」那一格读的是 serverType，方向字段从没被读过。
  // 于是玩家不管选红石还是建筑，看到的永远是「原版生电服」——方向等于没展示过。
  it('报考方向显示申请里选的方向，不能只写服型', async () => {
    currentRole = 'USER'
    getCurrentWhitelistApplication.mockResolvedValue({
      applicationId: 'app-1',
      serverType: 'SURVIVAL',
      reviewDirection: 'BUILDING',
    })
    render(<MemoryRouter><ExamPage /></MemoryRouter>)

    // 服型 · 方向，两段都在
    expect(await screen.findByText('原版生电服 · 建筑')).toBeTruthy()
    // 只写服型的那版会渲染出单独的「原版生电服」，这条断言把它挡在门外
    expect(screen.queryByText('原版生电服')).toBeNull()
  })

  it('还没选方向时不编一个方向出来', async () => {
    currentRole = 'USER'
    getCurrentWhitelistApplication.mockResolvedValue({
      applicationId: 'app-1',
      serverType: 'SURVIVAL',
      reviewDirection: 'GENERAL',
    })
    render(<MemoryRouter><ExamPage /></MemoryRouter>)

    // GENERAL 是未分流的通用值，不是「红石/建筑」里的任何一个，只能显示服型
    expect(await screen.findByText('原版生电服')).toBeTruthy()
    expect(screen.queryByText(/原版生电服 · /)).toBeNull()
  })

  it('普通玩家不请求阅卷人接口，也看不到待批阅段', async () => {
    currentRole = 'USER'
    render(<MemoryRouter><ExamPage /></MemoryRouter>)
    expect(await screen.findByText('生存服考核')).toBeTruthy()
    expect(screen.getByText('我的考核记录')).toBeTruthy()
    expect(screen.queryByText(/待批阅的新人试卷/)).toBeNull()
    expect(getAdminExamSessions).not.toHaveBeenCalled()
  })

  it('没有考核记录时，三步引导线照常显示，记录区给空态', async () => {
    currentRole = 'USER'
    getMyExamSessions.mockResolvedValue({ items: [], page: 1, pageSize: 10, total: 0 })
    render(<MemoryRouter><ExamPage /></MemoryRouter>)

    // 2026-12-06 起三卡（当前阶段 / 成绩概览 / 重考）已撤，改成「二加一」：
    // 三段进度 + 当前这一步的大卡。空态要验的是「结构还在、没有假成绩」。
    expect(await screen.findByText(/当前办理/)).toBeTruthy()
    expect(screen.getAllByText('准入登记').length).toBeGreaterThan(0)
    expect(screen.getAllByText('通用测试').length).toBeGreaterThan(0)
    expect(screen.getAllByText('服务器分流').length).toBeGreaterThan(0)
    // 不许出现编造的成绩
    expect(screen.queryByText('成绩概览')).toBeNull()
  })

  // 2026-12-13：阅卷从考核台拆走了（花蝉：「管理员可以有个单独的阅卷台模块页面」）。
  // 考核台从此只做考生自己的一件事，别人的卷子一律在 /admin/exams 处理。
  it('阅卷人在考核台也看不到别人的卷子，待批阅归后台阅卷台', async () => {
    currentRole = 'HELPER'
    render(<MemoryRouter><ExamPage /></MemoryRouter>)
    expect(await screen.findByText('我的考核记录')).toBeTruthy()
    expect(screen.queryByText(/待批阅的新人试卷/)).toBeNull()
    expect(screen.queryByText(/新人甲/)).toBeNull()
    // 连队列接口都不该再请求 —— 它在考生页里已经没有任何用途
    expect(getAdminExamSessions).not.toHaveBeenCalled()
  })

  it('注册记录里显示对外账号 ID，不是内部 usr_ 主键', async () => {
    currentRole = 'USER'
    render(<MemoryRouter><ExamPage /></MemoryRouter>)
    expect(await screen.findByText('丙午-0001')).toBeTruthy()
  })

  it('独立页模式（/exam）：标题是考核台，不出现个人信息页的注册记录', async () => {
    currentRole = 'USER'
    getCurrentWhitelistApplication.mockResolvedValue(null)
    render(<MemoryRouter><ExamPage standalone /></MemoryRouter>)

    expect(await screen.findByRole('heading', { name: '考核台' })).toBeTruthy()
    expect(screen.queryByText('注册记录')).toBeNull()
    expect(screen.queryByText('丙午-0001')).toBeNull()
    // 考核本体还在：三段进度与当前步大卡不能因为独立页被砍掉
    expect(await screen.findByText(/当前办理/)).toBeTruthy()
    expect(screen.getAllByText('准入登记').length).toBeGreaterThan(0)
    // 停在第 2 步（通用测试待参加）：这一步不需要入服申请，直接给开考入口
    expect(screen.getByRole('button', { name: '开始考试' })).toBeTruthy()
  })

  // 2026-12-13 真 bug：通用卷开考被 applicationId 卡死。花蝉的原话是
  // 「开始考试……不需要有入服申请」，可后端 createSession 一上来就强制要求，
  // 于是没有申请的玩家连通用测试都开不了 —— 考核台只能显示一个开不出卷的按钮。
  it('通用测试不需要入服申请：没有申请也给「开始考试」', async () => {
    currentRole = 'USER'
    getCurrentWhitelistApplication.mockResolvedValue(null)
    render(<MemoryRouter><ExamPage /></MemoryRouter>)

    expect(await screen.findByRole('button', { name: '开始考试' })).toBeTruthy()
    // 不该再出现「先填申请」这种把通用测试挡在门外的话
    expect(screen.queryByText(/先填一份入服申请/)).toBeNull()
  })

  // 对照：停在第 1 步（登记没做完）时，申请还不存在，就该先指路去填
  it('停在第 1 步且没有申请：指路去填申请，不给开考', async () => {
    currentRole = 'USER'
    getCurrentWhitelistApplication.mockResolvedValue(null)
    getOnboardingProgress.mockResolvedValue({
      steps: [
        { key: 'ACCOUNT_READY', status: 'COMPLETED' },
        { key: 'MINECRAFT_BOUND', status: 'BLOCKED' },
        { key: 'PROFILE_CONFIRMED', status: 'LOCKED' },
        { key: 'RULES_CONFIRMED', status: 'LOCKED' },
        { key: 'GENERAL_EXAM_PASSED', status: 'LOCKED' },
        { key: 'DIRECTION_SELECTED', status: 'LOCKED' },
        { key: 'EXAM_READY', status: 'LOCKED' },
        { key: 'WHITELIST_READY', status: 'LOCKED' },
      ],
    })
    render(<MemoryRouter><ExamPage /></MemoryRouter>)

    expect(await screen.findByText(/先填一份入服申请/)).toBeTruthy()
    expect(screen.queryByRole('button', { name: '开始考试' })).toBeNull()
    expect(screen.getByRole('link', { name: /去填「入服申请」/ })).toBeTruthy()
  })

  /**
   * 2026-12-15 真 bug：方向卷永远开不出来。
   *
   * `POST /exams/me/sessions` 的 `applicationId` 要的是 **onboarding 申请号**（`app-`），
   * 后端 handoff 第一行就 `if (!applicationId.startsWith("app-")) throw 409/43910`。
   * 旧代码取的是 `GET /whitelist/me/applications/current` 的 `applicationId`（形如 `wl-1008`），
   * 于是每次都撞 `43910 onboarding not ready`；而白名单申请又要 `passExam` 才让交，
   * 两边互相挡，形成「前往考核 ⇄ 填申请」死循环（2026-12-15 真容器实测确认）。
   */
  it('方向卷的 applicationId 取 onboarding 的 app- 号，不能拿白名单的 wl- 号', async () => {
    currentRole = 'USER'
    // 通用卷已过 → 这一次会按 DIRECTION 出卷
    getOnboardingProgress.mockResolvedValue({
      applicationId: 'app-a919807a',
      steps: [
        { key: 'ACCOUNT_READY', status: 'COMPLETED' },
        { key: 'MINECRAFT_BOUND', status: 'COMPLETED' },
        { key: 'PROFILE_CONFIRMED', status: 'COMPLETED' },
        { key: 'RULES_CONFIRMED', status: 'COMPLETED' },
        { key: 'GENERAL_EXAM_PASSED', status: 'COMPLETED' },
        { key: 'DIRECTION_SELECTED', status: 'COMPLETED' },
        { key: 'EXAM_READY', status: 'AVAILABLE' },
        { key: 'WHITELIST_READY', status: 'LOCKED' },
      ],
    })
    // 白名单那份给的是 wl- 号：混用会 43910
    getCurrentWhitelistApplication.mockResolvedValue({ applicationId: 'wl-1011', serverType: 'SURVIVAL' })
    render(<MemoryRouter><ExamPage /></MemoryRouter>)

    fireEvent.click(await screen.findByRole('button', { name: '开始考试' }))
    await waitFor(() => expect(createExamSession).toHaveBeenCalled())

    const body = createExamSession.mock.calls[0][0] as Record<string, unknown>
    expect(body.stage).toBe('DIRECTION')
    expect(body.applicationId).toBe('app-a919807a')
    expect(body.applicationId).not.toBe('wl-1011')
  })

  /**
   * 2026-12-15 花蝉定：「考试内容答题内容可以存，以免答案丢失」。
   * 以前只有手动「保存草稿」按钮 —— 答到一半切页/刷新，答案全没。
   * 这条钉住「作答后 20 秒内自动推一次到服务器」。
   */
  it('作答后 20 秒自动把答案存到服务器，不用手动点保存草稿', async () => {
    currentRole = 'USER'
    getCurrentExamSession.mockResolvedValueOnce(currentSession)
    // waitFor 在 fake timers 下不会自己推进，配 shouldAdvanceTime 让它跟真实时钟走；
    // 定时器本身用 advanceTimersByTime 手动推。
    vi.useFakeTimers({ shouldAdvanceTime: true })
    try {
      render(<MemoryRouter><ExamPage /></MemoryRouter>)

      fireEvent.click(await screen.findByRole('button', { name: '继续答题' }))
      expect(await screen.findByText(/末影箱能否被活塞推动/)).toBeTruthy()

      // 还没作答 → 定时器即使到点也不该发（不做空转）
      vi.advanceTimersByTime(20000)
      expect(saveExamAnswers).not.toHaveBeenCalled()

      const radios = screen.getAllByRole('radio')
      fireEvent.click(radios[1])
      await waitFor(() => expect(screen.getByText(/已答 1 \/ 2 题/)).toBeTruthy())

      vi.advanceTimersByTime(20000)
      await waitFor(() => expect(saveExamAnswers).toHaveBeenCalled())
      const [, body] = saveExamAnswers.mock.calls[0] as [string, Record<string, unknown>]
      expect((body.answers as unknown[]).length).toBeGreaterThan(0)
      // 自动保存不能悄悄占用 examBusy（那是切页/交卷的忙碌态）
      expect(screen.getByRole('button', { name: '提交试卷' })).toBeTruthy()
    } finally {
      vi.useRealTimers()
    }
  })

  it('有进行中的考试时继续答题，选完选项提交会调 submitExam', async () => {
    currentRole = 'USER'
    getCurrentExamSession.mockResolvedValueOnce(currentSession)
    const confirmSpy = vi.spyOn(window, 'confirm').mockReturnValue(true)
    render(<MemoryRouter><ExamPage /></MemoryRouter>)

    fireEvent.click(await screen.findByRole('button', { name: '继续答题' }))
    expect(await screen.findByText(/末影箱能否被活塞推动/)).toBeTruthy()
    expect(screen.getByText(/限时 60 分钟/)).toBeTruthy()

    const radios = screen.getAllByRole('radio')
    fireEvent.click(radios[1])
    expect(screen.getByText(/已答 1 \/ 2 题/)).toBeTruthy()

    fireEvent.click(screen.getByRole('button', { name: '提交试卷' }))
    await waitFor(() => expect(submitExam).toHaveBeenCalled())
    // 关键：交卷必须把答案一起递上去。只给 sessionId 会被后端当成空答案，
    // 回 400/40001「填写内容不符合要求」——就是「点提交没反应」的那次事故。
    const [, body] = submitExam.mock.calls[0]
    expect(body).toMatchObject({ answers: expect.any(Array) })
    expect((body as { answers: unknown[] }).answers.length).toBeGreaterThan(0)
    expect(confirmSpy).toHaveBeenCalled()
    confirmSpy.mockRestore()
  })

  it('保存草稿会把已选答案交给后端', async () => {
    currentRole = 'USER'
    getCurrentExamSession.mockResolvedValueOnce(currentSession)
    render(<MemoryRouter><ExamPage /></MemoryRouter>)

    fireEvent.click(await screen.findByRole('button', { name: '继续答题' }))
    await screen.findByText(/末影箱能否被活塞推动/)
    fireEvent.click(screen.getAllByRole('radio')[0])
    fireEvent.click(screen.getByRole('button', { name: '保存草稿' }))

    await waitFor(() =>
      expect(saveExamAnswers).toHaveBeenCalledWith(
        's-live',
        expect.objectContaining({
          answers: [expect.objectContaining({ questionId: 'q-1', selectedOptionIds: ['o-1'] })],
          idempotencyKey: expect.any(String),
        }),
      ),
    )
    expect(await screen.findByText(/草稿已保存/)).toBeTruthy()
  })

  it('记录加载失败时显示网络错误并可重试', async () => {
    currentRole = 'USER'
    getMyExamSessions.mockRejectedValueOnce(new Error('boom'))
    render(<MemoryRouter><ExamPage /></MemoryRouter>)

    expect(await screen.findByText(/网络异常，请检查连接后重试/)).toBeTruthy()
    getMyExamSessions.mockResolvedValueOnce(mySessions)
    fireEvent.click(screen.getByRole('button', { name: '重试' }))
    expect(await screen.findByText('生存服考核')).toBeTruthy()
  })

  // ── 六态进度链（花蝉 2026-12-05）：考生要一眼看到卡在哪，别点完才吃 409 ──

  it('没过且没放行：停在第 5 步，开始考试禁用并写清原因', async () => {
    currentRole = 'USER'
    getMyExamSessions.mockResolvedValue({
      items: [
        {
          sessionId: 's-old',
          status: 'MANUAL_FAILED',
          result: 'FAILED',
          retakeAuthorized: false,
          createdAt: '2026-12-03T10:00:00Z',
        },
      ],
      page: 1,
      pageSize: 1,
      total: 1,
    })
    render(<MemoryRouter><ExamPage /></MemoryRouter>)

    // 新结构里没有「没过等放行」这个阶段名了，状态写在右栏说明与按钮 title 上。
    expect(await screen.findByText(/需要管理员放行后才能重考/)).toBeTruthy()
    const start = screen.getByRole('button', { name: '开始考试' })
    await waitFor(() => expect((start as HTMLButtonElement).disabled).toBe(true))
    expect(createExamSession).not.toHaveBeenCalled()
  })

  it('已经放行：同样这一场，按钮恢复可点', async () => {
    currentRole = 'USER'
    getMyExamSessions.mockResolvedValue({
      items: [
        {
          sessionId: 's-old',
          status: 'MANUAL_FAILED',
          result: 'FAILED',
          retakeAuthorized: true,
          createdAt: '2026-12-03T10:00:00Z',
        },
      ],
      page: 1,
      pageSize: 1,
      total: 1,
    })
    render(<MemoryRouter><ExamPage /></MemoryRouter>)

    expect(await screen.findByText(/管理员已经放行，可以重新开始考试/)).toBeTruthy()
    const start = screen.getByRole('button', { name: '开始考试' })
    expect((start as HTMLButtonElement).disabled).toBe(false)
  })

  it('待阅卷：进度停在「待阅卷」并说明客观题已判完', async () => {
    currentRole = 'USER'
    getMyExamSessions.mockResolvedValue({
      items: [
        {
          sessionId: 's-review',
          status: 'PENDING_MANUAL_REVIEW',
          result: 'PENDING',
          createdAt: '2026-12-04T10:00:00Z',
        },
      ],
      page: 1,
      pageSize: 1,
      total: 1,
    })
    render(<MemoryRouter><ExamPage /></MemoryRouter>)

    expect(await screen.findByText(/问答题在等管理员或协助者批阅/)).toBeTruthy()
    expect(screen.getByRole('button', { name: '开始考试' })).toBeTruthy()
  })

  it('还没登记：停在第 1 步，引导线上只有准入登记是当前步', async () => {
    currentRole = 'USER'
    getCurrentWhitelistApplication.mockResolvedValue(null)
    getMyExamSessions.mockResolvedValue({ items: [], page: 1, pageSize: 1, total: 0 })
    // 一项都没完成 = 刚注册的新号
    getOnboardingProgress.mockResolvedValue({
      steps: [
        { key: 'ACCOUNT_READY', status: 'COMPLETED' },
        { key: 'MINECRAFT_BOUND', status: 'BLOCKED' },
        { key: 'PROFILE_CONFIRMED', status: 'LOCKED' },
        { key: 'RULES_CONFIRMED', status: 'LOCKED' },
        { key: 'GENERAL_EXAM_PASSED', status: 'LOCKED' },
        { key: 'DIRECTION_SELECTED', status: 'LOCKED' },
        { key: 'EXAM_READY', status: 'LOCKED' },
        { key: 'WHITELIST_READY', status: 'LOCKED' },
      ],
    })
    render(<MemoryRouter><ExamPage /></MemoryRouter>)

    // 停在第 1 步：当前步大卡出来、标题是「准入登记」
    expect(await screen.findByText(/当前办理/)).toBeTruthy()
    // 2026-12-13 重排：清单不再「点开才展开」——只展开当前这一步，
    // 所以当前步的四个登记项直接就在页面上
    expect(await screen.findByText('阅读并确认服务器守则')).toBeTruthy()
    expect(screen.getByText('确认个人资料')).toBeTruthy()
  })

/**
 * 进服全流程状态矩阵（2026-12-13 花蝉交办：「模仿用户自己进服之后的所有可能流程进行全量测试」）。
 *
 * 一个玩家从注册到入服会经过这些状态，每一种考核台都必须给出**正确的下一步**：
 * 该考就考、该等就等、该禁就禁，不能出现「看着能点、点了报错」或者「明明该动却没有入口」。
 * 这个 describe 就是那张表的可执行版本。
 */
describe('进服全流程状态矩阵', () => {
  /** 造 onboarding 进度。默认：登记全完成、通用测试待参加（也就是「刚点完守则」那一刻）。 */
  const mkSteps = (over: Record<string, string> = {}) => ({
    steps: Object.entries({
      ACCOUNT_READY: 'COMPLETED',
      MINECRAFT_BOUND: 'COMPLETED',
      PROFILE_CONFIRMED: 'COMPLETED',
      RULES_CONFIRMED: 'COMPLETED',
      GENERAL_EXAM_PASSED: 'AVAILABLE',
      DIRECTION_SELECTED: 'LOCKED',
      EXAM_READY: 'LOCKED',
      WHITELIST_READY: 'LOCKED',
      ...over,
    }).map(([key, status]) => ({ key, status })),
  })

  const mkSessions = (items: Array<Record<string, unknown>>) => ({
    items, page: 1, pageSize: 1, total: items.length,
  })


  // ① 刚注册：什么都没做
  it('① 刚注册：停在准入登记 1/4，按钮去登记而不是去考试', async () => {
    currentRole = 'USER'
    getCurrentWhitelistApplication.mockResolvedValue(null)
    getOnboardingProgress.mockResolvedValue(mkSteps({
      MINECRAFT_BOUND: 'AVAILABLE', PROFILE_CONFIRMED: 'LOCKED',
      RULES_CONFIRMED: 'LOCKED', GENERAL_EXAM_PASSED: 'LOCKED',
    }))
    render(<MemoryRouter><ExamPage /></MemoryRouter>)
    expect(await screen.findByText(/当前办理/)).toBeTruthy()
    expect(screen.getByText('绑定游戏内 ID')).toBeTruthy()
    expect(screen.queryByRole('button', { name: '开始考试' })).toBeNull()
  })

  // ② 绑好 MC，还没确认资料
  it('② 绑定完成：登记推进到 3/4，仍然不给开考', async () => {
    currentRole = 'USER'
    getCurrentWhitelistApplication.mockResolvedValue(null)
    getOnboardingProgress.mockResolvedValue(mkSteps({
      PROFILE_CONFIRMED: 'AVAILABLE', RULES_CONFIRMED: 'LOCKED', GENERAL_EXAM_PASSED: 'LOCKED',
    }))
    render(<MemoryRouter><ExamPage /></MemoryRouter>)
    expect(await screen.findByText('确认个人资料')).toBeTruthy()
    expect(screen.queryByRole('button', { name: '开始考试' })).toBeNull()
  })

  // ③ 登记全做完 —— 这是花蝉截图那一刻
  it('③ 登记完成：第 2 步直接给「开始考试」，不需要入服申请', async () => {
    currentRole = 'USER'
    getCurrentWhitelistApplication.mockResolvedValue(null)
    getOnboardingProgress.mockResolvedValue(mkSteps())
    render(<MemoryRouter><ExamPage /></MemoryRouter>)
    const btn = await screen.findByRole('button', { name: '开始考试' })
    expect(btn).toBeTruthy()
    expect((btn as HTMLButtonElement).disabled).toBe(false)
  })

  // ④ 通用卷在手上
  it('④ 通用卷进行中：给「继续答题」，不再给「开始考试」', async () => {
    currentRole = 'USER'
    getCurrentWhitelistApplication.mockResolvedValue(null)
    getOnboardingProgress.mockResolvedValue(mkSteps({ GENERAL_EXAM_PASSED: 'IN_PROGRESS' }))
    getCurrentExamSession.mockResolvedValue({
      sessionId: 's-g', stage: 'GENERAL', status: 'IN_PROGRESS', result: 'PENDING',
      createdAt: '2026-12-13T10:00:00Z',
    })
    render(<MemoryRouter><ExamPage /></MemoryRouter>)
    expect(await screen.findByRole('button', { name: '继续答题' })).toBeTruthy()
    expect(screen.queryByRole('button', { name: '开始考试' })).toBeNull()
  })

  // ⑤ 通用卷没过（客观题自动判）
  it('⑤ 通用卷没过：说明写清可以直接重考，且给得出开考按钮', async () => {
    currentRole = 'USER'
    getCurrentWhitelistApplication.mockResolvedValue(null)
    getOnboardingProgress.mockResolvedValue(mkSteps())
    getMyExamSessions.mockResolvedValue(mkSessions([
      { sessionId: 's-g1', stage: 'GENERAL', status: 'AUTO_FAILED', result: 'FAILED',
        retakeAuthorized: false, createdAt: '2026-12-13T09:00:00Z' },
    ]))
    render(<MemoryRouter><ExamPage /></MemoryRouter>)
    // 通用卷全客观、自动判分，没过可以直接再来，不需要放行
    expect(await screen.findByRole('button', { name: '开始考试' })).toBeTruthy()
    // 2026-12-15 方案 B：文案不得再写「24 小时后重新参加」——后端没有冷却，口径是立即重考
    expect(screen.getByText(/未通过可立即重新参加/)).toBeInTheDocument()
    expect(screen.queryByText(/24 小时/)).toBeNull()
  })

  // ⑥ 通用卷通过 → 进第 3 步，但还没选方向
  it('⑥ 通用卷通过：进服务器分流，未选方向时只给「去选服型与方向」', async () => {
    currentRole = 'USER'
    getCurrentWhitelistApplication.mockResolvedValue(null)
    getOnboardingProgress.mockResolvedValue(mkSteps({
      GENERAL_EXAM_PASSED: 'COMPLETED',
      DIRECTION_SELECTED: 'AVAILABLE',
      EXAM_READY: 'LOCKED',
    }))
    render(<MemoryRouter><ExamPage /></MemoryRouter>)
    expect(await screen.findByText(/去选服型与方向/)).toBeTruthy()
    expect(screen.queryByRole('button', { name: '开始考试' })).toBeNull()
  })

  // ⑦ 选完方向（生电），方向卷还没考
  it('⑦ 已选生电方向：给方向卷的「开始考试」', async () => {
    currentRole = 'USER'
    getCurrentWhitelistApplication.mockResolvedValue({
      applicationId: 'app-1', serverType: 'SURVIVAL', reviewDirection: 'REDSTONE',
    })
    getOnboardingProgress.mockResolvedValue(mkSteps({
      GENERAL_EXAM_PASSED: 'COMPLETED',
      DIRECTION_SELECTED: 'COMPLETED',
      EXAM_READY: 'AVAILABLE',
    }))
    render(<MemoryRouter><ExamPage /></MemoryRouter>)
    expect(await screen.findByRole('button', { name: '开始考试' })).toBeTruthy()
    expect(await screen.findByText('原版生电服 · 红石')).toBeTruthy()
  })

  // ⑧ 方向卷待人工阅卷
  it('⑧ 方向卷待阅卷：说明客观题已判完、在等人工批', async () => {
    currentRole = 'USER'
    getCurrentWhitelistApplication.mockResolvedValue({
      applicationId: 'app-1', serverType: 'SURVIVAL', reviewDirection: 'REDSTONE',
    })
    getOnboardingProgress.mockResolvedValue(mkSteps({
      GENERAL_EXAM_PASSED: 'COMPLETED', DIRECTION_SELECTED: 'COMPLETED', EXAM_READY: 'AVAILABLE',
    }))
    getMyExamSessions.mockResolvedValue(mkSessions([
      { sessionId: 's-d1', stage: 'DIRECTION', status: 'PENDING_MANUAL_REVIEW', result: 'PENDING',
        createdAt: '2026-12-13T09:00:00Z' },
    ]))
    render(<MemoryRouter><ExamPage /></MemoryRouter>)
    expect(await screen.findByText(/问答题在等管理员或协助者批阅/)).toBeTruthy()
  })

  // ⑨ 要求补充作答
  it('⑨ 要求补交：说明回到那份卷子补交就行', async () => {
    currentRole = 'USER'
    getCurrentWhitelistApplication.mockResolvedValue({
      applicationId: 'app-1', serverType: 'SURVIVAL', reviewDirection: 'REDSTONE',
    })
    getOnboardingProgress.mockResolvedValue(mkSteps({
      GENERAL_EXAM_PASSED: 'COMPLETED', DIRECTION_SELECTED: 'COMPLETED', EXAM_READY: 'AVAILABLE',
    }))
    getMyExamSessions.mockResolvedValue(mkSessions([
      { sessionId: 's-d2', stage: 'DIRECTION', status: 'NEEDS_SUPPLEMENT', result: 'NEEDS_SUPPLEMENT',
        createdAt: '2026-12-13T09:00:00Z' },
    ]))
    render(<MemoryRouter><ExamPage /></MemoryRouter>)
    expect(await screen.findByText(/管理员要求补充作答/)).toBeTruthy()
  })

  // ⑩ 方向卷没过、没放行
  it('⑩ 方向卷没过且没放行：按钮禁用并写清原因', async () => {
    currentRole = 'USER'
    getCurrentWhitelistApplication.mockResolvedValue({
      applicationId: 'app-1', serverType: 'SURVIVAL', reviewDirection: 'REDSTONE',
    })
    getOnboardingProgress.mockResolvedValue(mkSteps({
      GENERAL_EXAM_PASSED: 'COMPLETED', DIRECTION_SELECTED: 'COMPLETED', EXAM_READY: 'AVAILABLE',
    }))
    getMyExamSessions.mockResolvedValue(mkSessions([
      { sessionId: 's-d3', stage: 'DIRECTION', status: 'MANUAL_FAILED', result: 'FAILED',
        retakeAuthorized: false, createdAt: '2026-12-13T09:00:00Z' },
    ]))
    render(<MemoryRouter><ExamPage /></MemoryRouter>)
    expect(await screen.findByText(/需要管理员放行后才能重考/)).toBeTruthy()
  })

  // ⑪ 方向卷没过、已放行
  it('⑪ 已放行重考：按钮恢复可点', async () => {
    currentRole = 'USER'
    getCurrentWhitelistApplication.mockResolvedValue({
      applicationId: 'app-1', serverType: 'SURVIVAL', reviewDirection: 'REDSTONE',
    })
    getOnboardingProgress.mockResolvedValue(mkSteps({
      GENERAL_EXAM_PASSED: 'COMPLETED', DIRECTION_SELECTED: 'COMPLETED', EXAM_READY: 'AVAILABLE',
    }))
    getMyExamSessions.mockResolvedValue(mkSessions([
      { sessionId: 's-d4', stage: 'DIRECTION', status: 'MANUAL_FAILED', result: 'FAILED',
        retakeAuthorized: true, createdAt: '2026-12-13T09:00:00Z' },
    ]))
    render(<MemoryRouter><ExamPage /></MemoryRouter>)
    expect(await screen.findByText(/管理员已经放行，可以重新开始考试/)).toBeTruthy()
  })

  // ⑫ 方向卷通过、还没拿到白名单
  it('⑫ 方向卷通过：第 3 步只剩白名单那项，不再给开考按钮', async () => {
    currentRole = 'USER'
    getCurrentWhitelistApplication.mockResolvedValue({
      applicationId: 'app-1', serverType: 'SURVIVAL', reviewDirection: 'REDSTONE',
    })
    getOnboardingProgress.mockResolvedValue(mkSteps({
      GENERAL_EXAM_PASSED: 'COMPLETED', DIRECTION_SELECTED: 'COMPLETED',
      EXAM_READY: 'COMPLETED', WHITELIST_READY: 'AVAILABLE',
    }))
    getMyExamSessions.mockResolvedValue(mkSessions([
      { sessionId: 's-d5', stage: 'DIRECTION', status: 'MANUAL_PASSED', result: 'PASSED',
        retakeAuthorized: false, createdAt: '2026-12-13T09:00:00Z' },
    ]))
    render(<MemoryRouter><ExamPage /></MemoryRouter>)
    expect(await screen.findByText('人工评审与白名单')).toBeTruthy()
  })

  // ⑬ 白名单已批 —— 全流程走完
  it('⑬ 白名单已批：三步全部走完，不再催人做任何事', async () => {
    currentRole = 'USER'
    getCurrentWhitelistApplication.mockResolvedValue({
      applicationId: 'app-1', serverType: 'SURVIVAL', reviewDirection: 'REDSTONE', status: 'APPROVED',
    })
    getOnboardingProgress.mockResolvedValue(mkSteps({
      GENERAL_EXAM_PASSED: 'COMPLETED', DIRECTION_SELECTED: 'COMPLETED',
      EXAM_READY: 'COMPLETED', WHITELIST_READY: 'COMPLETED',
    }))
    getMyExamSessions.mockResolvedValue(mkSessions([
      { sessionId: 's-d6', stage: 'DIRECTION', status: 'MANUAL_PASSED', result: 'PASSED',
        retakeAuthorized: false, createdAt: '2026-12-13T09:00:00Z' },
    ]))
    render(<MemoryRouter><ExamPage /></MemoryRouter>)
    expect(await screen.findByText(/已完成 3 \/ 3 步/)).toBeTruthy()
    expect(screen.queryByRole('button', { name: '开始考试' })).toBeNull()
  })

  // ⑭ 整合包玩家：选完方向就自动白名单，不该被推去考方向卷
  it('⑭ 整合包玩家：白名单那项写「自动同步」，不写人工评审', async () => {
    currentRole = 'USER'
    getCurrentWhitelistApplication.mockResolvedValue({
      applicationId: 'app-1', serverType: 'MODPACK', reviewDirection: 'GENERAL',
    })
    getOnboardingProgress.mockResolvedValue(mkSteps({
      GENERAL_EXAM_PASSED: 'COMPLETED', DIRECTION_SELECTED: 'COMPLETED', EXAM_READY: 'AVAILABLE',
    }))
    render(<MemoryRouter><ExamPage /></MemoryRouter>)
    expect(await screen.findByText('白名单自动同步')).toBeTruthy()
  })

  // ⑮ 已入服的人再进来：后端会 409/43911，页面不该还给开考按钮
  it('⑮ 已入服：按钮禁用，别让人白点一次', async () => {
    currentRole = 'USER'
    getCurrentWhitelistApplication.mockResolvedValue({
      applicationId: 'app-1', serverType: 'SURVIVAL', reviewDirection: 'REDSTONE', status: 'APPROVED',
    })
    getOnboardingProgress.mockResolvedValue(mkSteps({
      GENERAL_EXAM_PASSED: 'COMPLETED', DIRECTION_SELECTED: 'COMPLETED', EXAM_READY: 'AVAILABLE',
    }))
    render(<MemoryRouter><ExamPage /></MemoryRouter>)
    const btns = screen.queryAllByRole('button', { name: '开始考试' })
    expect(btns.length === 0 || (btns[0] as HTMLButtonElement).disabled).toBe(true)
  })

  // ⑯ 已是成员（后端口径 MEMBER_EXISTS）：不给开考按钮，给「查看我的档案」
  it('⑯ 已是成员：nextAction=MEMBER_EXISTS 时没有开考按钮，改给档案入口', async () => {
    currentRole = 'USER'
    getCurrentWhitelistApplication.mockResolvedValue({
      applicationId: 'app-1', serverType: 'MODPACK', reviewDirection: 'GENERAL', status: 'APPROVED',
    })
    getOnboardingProgress.mockResolvedValue({
      ...mkSteps({ GENERAL_EXAM_PASSED: 'COMPLETED', DIRECTION_SELECTED: 'COMPLETED' }),
      nextAction: { step: 'MEMBER_EXISTS', label: 'Member profile exists' },
    } as never)
    render(<MemoryRouter><ExamPage /></MemoryRouter>)
    expect(await screen.findByText('已经是成员了')).toBeTruthy()
    expect(screen.queryByRole('button', { name: '开始考试' })).toBeNull()
    expect(screen.getByRole('link', { name: /查看我的档案/ }).getAttribute('href')).toBe('/me/profile')
  })
})
})
