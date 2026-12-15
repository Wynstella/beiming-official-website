/**
 * 白名单页（2026-12-02 花蝉定）：
 *   - 服主 / 管理员：看到「待审核的申请」+「已通过的申请（含审批人、审批时间）」两段
 *   - 普通玩家：看到申请表单，不调管理员接口
 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, cleanup, within, fireEvent, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import type { ExamSessionView, WhitelistApplicationView } from '../../types/view-models'

interface FakePage {
  items: WhitelistApplicationView[]
  page: number
  pageSize: number
  total: number
}

interface FakeExamPage {
  items: ExamSessionView[]
  page: number
  pageSize: number
  total: number
}

const pendingPage: FakePage = {
  items: [{
    applicationId: 'app-1',
    displayNameSnapshot: '新人甲',
    minecraftBindingSnapshot: { minecraftId: 'NewbieA' },
    status: 'PENDING_REVIEW',
    submittedAt: '2026-12-02T09:00:00Z',
    createdAt: '2026-12-02T08:00:00Z',
  }],
  page: 1, pageSize: 20, total: 1,
}

const approvedPage: FakePage = {
  items: [{
    applicationId: 'app-2',
    displayNameSnapshot: '老玩家乙',
    status: 'APPROVED',
    submittedAt: '2026-12-01T09:00:00Z',
    reviewedAt: '2026-12-01T12:00:00Z',
    approvedAt: '2026-12-01T12:00:00Z',
    reviewerDisplayNameSnapshot: '白玖',
    createdAt: '2026-12-01T08:00:00Z',
  }],
  page: 1, pageSize: 20, total: 1,
}

const emptyPage: FakePage = { items: [], page: 1, pageSize: 20, total: 0 }

/** 普通玩家自己的一条已通过申请，用来验时间轴。 */
const myApprovedPage: FakePage = {
  items: [{
    applicationId: 'app-mine-1',
    status: 'APPROVED',
    createdAt: '2026-12-01T08:00:00Z',
    submittedAt: '2026-12-01T09:00:00Z',
    reviewedAt: '2026-12-01T12:00:00Z',
    approvedAt: '2026-12-01T12:00:00Z',
  }],
  page: 1, pageSize: 20, total: 1,
}

const getMyWhitelistApplications = vi.fn(async (): Promise<FakePage> => emptyPage)
const getMyExamSessions = vi.fn(async (): Promise<FakeExamPage> => ({ items: [], page: 1, pageSize: 20, total: 0 }))
const supplementWhitelist = vi.fn(async (_applicationId: string, _body: unknown) => ({}))
const createWhitelistApplication = vi.fn(async (_body: unknown) => ({ status: 'PENDING_REVIEW' }))
const getAdminWhitelistApplications = vi.fn(async (params?: Record<string, unknown>) =>
  params?.status === 'APPROVED'
    ? approvedPage
    : params?.status === 'PENDING_REVIEW'
      ? pendingPage
      : emptyPage)

vi.mock('../../api/modules/account', () => ({
  getMyWhitelistApplications: () => getMyWhitelistApplications(),
  getAdminWhitelistApplications: (params?: Record<string, unknown>) => getAdminWhitelistApplications(params),
  getMyExamSessions: () => getMyExamSessions(),
  createWhitelistApplication: (body: unknown) => createWhitelistApplication(body),
  supplementWhitelist: (applicationId: string, body: unknown) => supplementWhitelist(applicationId, body),
}))

let currentUser: { role: string; userId?: string } | null = { role: 'USER', userId: 'usr_1' }
vi.mock('../../store/authStore', () => ({
  useAuthStore: () => ({ user: currentUser }),
}))

import { WhitelistPage } from './WhitelistPage'

describe('WhitelistPage 双视图', () => {
  beforeEach(() => {
    cleanup()
    // 本机草稿会跨用例残留 —— 每条用例都从干净的存储开始，
    // 否则上一条写进去的 Steve_01 会漏到下一条，断言对象就不是本用例的输入。
    window.localStorage.clear()
    getMyWhitelistApplications.mockClear()
    getAdminWhitelistApplications.mockClear()
    // ⚠ getMyExamSessions 也必须重置：它用 mockResolvedValueOnce，
    // 只 mockClear() 清不掉「下次返回」的队列，上一条的 PASSED 会漏给下一条。
    getMyExamSessions.mockReset()
    getMyExamSessions.mockResolvedValue({ items: [], page: 1, pageSize: 20, total: 0 })
    createWhitelistApplication.mockClear()
  })

  it('普通玩家只看到申请表单，不调管理员接口', async () => {
    currentUser = { role: 'USER', userId: 'usr_1' }
    render(<MemoryRouter><WhitelistPage /></MemoryRouter>)
    expect(await screen.findByText('新建申请')).toBeTruthy()
    expect(screen.queryByText(/待审核的申请/)).toBeNull()
    expect(getAdminWhitelistApplications).not.toHaveBeenCalled()
  })

  it('管理员看到待审与已通过两段，已通过那段带审批人', async () => {
    currentUser = { role: 'OWNER' }
    render(<MemoryRouter><WhitelistPage /></MemoryRouter>)
    expect(await screen.findByText(/待审核的申请/)).toBeTruthy()
    expect(await screen.findByText(/已通过的申请/)).toBeTruthy()
    expect(await screen.findByText(/老玩家乙/)).toBeTruthy()
    expect(screen.getByText(/审批人 白玖/)).toBeTruthy()
    expect(getAdminWhitelistApplications).toHaveBeenCalled()
  })

  it('普通玩家的申请进度按状态渲染「提交 → 审核 → 补材料 → 结果」四步', async () => {
    currentUser = { role: 'USER', userId: 'usr_1' }
    getMyWhitelistApplications.mockResolvedValueOnce(myApprovedPage)
    render(<MemoryRouter><WhitelistPage /></MemoryRouter>)

    expect(await screen.findByText('申请进度')).toBeTruthy()
    // 「提交申请」同时是表单按钮，断言必须限定在时间轴这个列表里。
    const timeline = screen.getByRole('list')
    expect(within(timeline).getByText('提交申请')).toBeTruthy()
    expect(within(timeline).getByText('审核中')).toBeTruthy()
    expect(within(timeline).getByText('补充材料')).toBeTruthy()
    expect(within(timeline).getByText('审核结果')).toBeTruthy()
    expect(within(timeline).getByText('审核完成')).toBeTruthy()
    // 没有补材料记录时该节点必须标成「未涉及」，不能凭空编一步。
    expect(within(timeline).getByText('未涉及')).toBeTruthy()
  })

  it('提交申请时带上最近一次已通过的考核 sessionId', async () => {
    currentUser = { role: 'USER', userId: 'usr_1' }
    getMyExamSessions.mockResolvedValueOnce({
      items: [{
        sessionId: 'sess-passed-1',
        stage: 'GENERAL',
        status: 'AUTO_PASSED',
        result: 'PASSED',
        createdAt: '2026-12-01T10:00:00Z',
      }],
      page: 1,
      pageSize: 20,
      total: 1,
    })
    render(<MemoryRouter><WhitelistPage /></MemoryRouter>)

    expect(await screen.findByText('服规考核已通过，可以提交申请。')).toBeTruthy()
    // 整合包服只考通用卷，GENERAL 的 PASSED 就够 —— 这一条别被下面生电的口径改坏。
    fireEvent.click(screen.getByRole('button', { name: '提交申请' }))

    await waitFor(() => expect(createWhitelistApplication).toHaveBeenCalled())
    const body = createWhitelistApplication.mock.calls[0][0] as Record<string, unknown>
    expect(body.examSessionId).toBe('sess-passed-1')
  })

  /**
   * 2026-12-15 真 bug：生电服申请时后端要 `directionExamPassed(userId, reviewDirection)`
   * —— 只认**方向卷**（stage=DIRECTION）的 PASSED，拿通用卷那场的 PASSED 会被
   * `409/44010 direction exam not passed` 挡回去。而前端 `passedExam` 以前**不按 stage 过滤**，
   * 于是页面写「服规考核已通过，可以提交申请」、按钮可点，点下去永远 44010。
   * 这条用例钉住「生电只认方向卷」。
   */
  it('生电服：只有通用卷 PASSED 时不能当成已通过，按钮禁用', async () => {
    currentUser = { role: 'USER', userId: 'usr_1' }
    getMyExamSessions.mockResolvedValueOnce({
      items: [{
        sessionId: 'sess-general-1',
        stage: 'GENERAL',
        status: 'AUTO_PASSED',
        result: 'PASSED',
        createdAt: '2026-12-01T10:00:00Z',
      }],
      page: 1, pageSize: 20, total: 1,
    })
    render(<MemoryRouter><WhitelistPage /></MemoryRouter>)

    // 默认服型是整合包，先切成原版生电服
    await waitFor(() => expect(screen.getByRole('button', { name: '原版生电服' })).toBeInTheDocument())
    fireEvent.click(screen.getByRole('button', { name: '原版生电服' }))

    // 文案按服型说清缺的是哪张卷（改文案后别再断言笼统那句）
    expect(await screen.findByText(/尚未通过服规考核（生电服需要方向卷通过）/)).toBeTruthy()
    const submit = screen.getByRole('button', { name: '提交申请' }) as HTMLButtonElement
    expect(submit.disabled).toBe(true)
    expect(createWhitelistApplication).not.toHaveBeenCalled()
  })

  it('生电服：方向卷 PASSED 才算通过，提交时带的是方向卷 sessionId', async () => {
    currentUser = { role: 'USER', userId: 'usr_1' }
    getMyExamSessions.mockResolvedValueOnce({
      items: [
        { sessionId: 'sess-general-2', stage: 'GENERAL', status: 'AUTO_PASSED', result: 'PASSED', createdAt: '2026-12-01T10:00:00Z' },
        { sessionId: 'sess-direction-2', stage: 'DIRECTION', status: 'AUTO_PASSED', result: 'PASSED', createdAt: '2026-12-02T10:00:00Z' },
      ],
      page: 1, pageSize: 20, total: 2,
    })
    render(<MemoryRouter><WhitelistPage /></MemoryRouter>)

    await waitFor(() => expect(screen.getByRole('button', { name: '原版生电服' })).toBeInTheDocument())
    fireEvent.click(screen.getByRole('button', { name: '原版生电服' }))

    expect(await screen.findByText('服规考核已通过，可以提交申请。')).toBeTruthy()
    // 生电服强制填游戏昵称 —— 不填会在 handleCreate 里被拦下，测试就测不到 sessionId。
    fireEvent.change(screen.getByPlaceholderText('3-16 位字母数字下划线'), { target: { value: 'SteveDir' } })
    fireEvent.click(screen.getByRole('button', { name: '提交申请' }))

    await waitFor(() => expect(createWhitelistApplication).toHaveBeenCalled())
    const body = createWhitelistApplication.mock.calls[0][0] as Record<string, unknown>
    // 不能把通用卷那场递过去 —— 后端按 handoff 的 stage 再验一次，通用卷必被 44010。
    expect(body.examSessionId).toBe('sess-direction-2')
  })

  /**
   * 2026-12-15 花蝉定：申请表草稿只存**本机**（localStorage），不落服务器。
   * 背景：填完游戏昵称/QQ 昵称/申请说明，被提示「先去考核」、点「前往考核」跳走，
   * 回来全空 —— 用户报的就是这个。
   */
  it('申请表的输入会存进本机草稿，重新进入时自动填回', async () => {
    currentUser = { role: 'USER', userId: 'usr_1' }
    getMyExamSessions.mockResolvedValueOnce({ items: [], page: 1, pageSize: 20, total: 0 })
    render(<MemoryRouter><WhitelistPage /></MemoryRouter>)

    const nick = (await screen.findByPlaceholderText('3-16 位字母数字下划线')) as HTMLInputElement
    const qq = screen.getByPlaceholderText('方便管理员核对') as HTMLInputElement
    const note = screen.getByPlaceholderText(/简要说明想加入的服型与理由/) as HTMLTextAreaElement

    fireEvent.change(nick, { target: { value: 'Steve_01' } })
    fireEvent.change(qq, { target: { value: '小明' } })
    fireEvent.change(note, { target: { value: '想进生电服学机器' } })

    // 立刻落本机，不用等「保存」按钮（用户报的就是「无法及时保存」）
    await waitFor(() => {
      const raw = window.localStorage.getItem('beiming:whitelist-draft:usr_1')
      expect(raw).toBeTruthy()
      const parsed = JSON.parse(raw as string) as Record<string, string>
      expect(parsed.mcName).toBe('Steve_01')
      expect(parsed.qqNick).toBe('小明')
      expect(parsed.note).toBe('想进生电服学机器')
    })

    // 重新进入（模拟切页回来）—— 三个输入应该已经被填回
    cleanup()
    getMyExamSessions.mockResolvedValue({ items: [], page: 1, pageSize: 20, total: 0 })
    render(<MemoryRouter><WhitelistPage /></MemoryRouter>)
    const nick2 = (await screen.findByPlaceholderText('3-16 位字母数字下划线')) as HTMLInputElement
    await waitFor(() => expect(nick2.value).toBe('Steve_01'))
    expect((screen.getByPlaceholderText('方便管理员核对') as HTMLInputElement).value).toBe('小明')
    expect((screen.getByPlaceholderText(/简要说明想加入的服型与理由/) as HTMLTextAreaElement).value)
      .toBe('想进生电服学机器')
  })

  it('提交成功后清掉本机草稿，不把过期内容留到下一次', async () => {
    currentUser = { role: 'USER', userId: 'usr_1' }
    getMyExamSessions.mockResolvedValueOnce({
      items: [{ sessionId: 'sess-dir-3', stage: 'DIRECTION', status: 'AUTO_PASSED', result: 'PASSED', createdAt: '2026-12-02T10:00:00Z' }],
      page: 1, pageSize: 20, total: 1,
    })
    render(<MemoryRouter><WhitelistPage /></MemoryRouter>)
    await waitFor(() => expect(screen.getByRole('button', { name: '原版生电服' })).toBeInTheDocument())
    fireEvent.click(screen.getByRole('button', { name: '原版生电服' }))

    const nick3 = (await screen.findByPlaceholderText('3-16 位字母数字下划线')) as HTMLInputElement
    fireEvent.change(nick3, { target: { value: 'Steve_02' } })
    await waitFor(() => expect(window.localStorage.getItem('beiming:whitelist-draft:usr_1')).toBeTruthy())

    fireEvent.click(screen.getByRole('button', { name: '提交申请' }))
    await waitFor(() => expect(createWhitelistApplication).toHaveBeenCalled())
    await waitFor(() => expect(window.localStorage.getItem('beiming:whitelist-draft:usr_1')).toBeNull())
  })

  /**
   * 2026-12-15 真 bug：onboarding 可选 GUEST，但 WhitelistPage 只有 MODPACK | SURVIVAL，
   * 游客填不了申请。方案 A：加 GUEST 选项，认 stage=DIRECTION 的 PASSED（后端复核 TRAINEE）。
   */
  it('游客服型可选，方向卷 PASSED 才可提交，且提交时 serverType=GUEST', async () => {
    currentUser = { role: 'USER', userId: 'usr_1' }
    getMyExamSessions.mockResolvedValueOnce({
      items: [
        { sessionId: 'sess-guest-dir', stage: 'DIRECTION', status: 'AUTO_PASSED', result: 'PASSED', createdAt: '2026-12-02T10:00:00Z' },
      ],
      page: 1, pageSize: 20, total: 1,
    })
    render(<MemoryRouter><WhitelistPage /></MemoryRouter>)
    await waitFor(() => expect(screen.getByRole('button', { name: /其他服游客/ })).toBeInTheDocument())
    fireEvent.click(screen.getByRole('button', { name: /其他服游客/ }))
    expect(await screen.findByText('服规考核已通过，可以提交申请。')).toBeTruthy()
    fireEvent.click(screen.getByRole('button', { name: '提交申请' }))
    await waitFor(() => expect(createWhitelistApplication).toHaveBeenCalled())
    const body = createWhitelistApplication.mock.calls[0][0] as Record<string, unknown>
    expect(body.serverType).toBe('GUEST')
    expect(body.examSessionId).toBe('sess-guest-dir')
  })

  it('游客服型：只有通用卷 PASSED 不算通过，按钮禁用', async () => {
    currentUser = { role: 'USER', userId: 'usr_1' }
    getMyExamSessions.mockResolvedValueOnce({
      items: [
        { sessionId: 'sess-general-g', stage: 'GENERAL', status: 'AUTO_PASSED', result: 'PASSED', createdAt: '2026-12-01T10:00:00Z' },
      ],
      page: 1, pageSize: 20, total: 1,
    })
    render(<MemoryRouter><WhitelistPage /></MemoryRouter>)
    await waitFor(() => expect(screen.getByRole('button', { name: /其他服游客/ })).toBeInTheDocument())
    fireEvent.click(screen.getByRole('button', { name: /其他服游客/ }))
    expect(await screen.findByText(/尚未通过服规考核（游客需要见习方向卷通过）/)).toBeTruthy()
    const submit = screen.getByRole('button', { name: '提交申请' }) as HTMLButtonElement
    expect(submit.disabled).toBe(true)
  })
})
