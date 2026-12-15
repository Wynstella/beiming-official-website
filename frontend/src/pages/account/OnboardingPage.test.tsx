/**
 * 入服流程页测试（按 phase 只展开当前步）：
 *   - 未登记（applicationId=null）→ 显示「开始准入登记」，不发保存请求
 *   - 已登记但资料未确认 → 显示「确认并继续」，调 confirmProfile
 *   - 资料确认但守则未确认 → 显示「我已读并同意」，调 confirmRules
 *   - 选完方向 → 保存后必须紧接着 advance（否则流程永远停在 IN_PROGRESS）
 *   - 读进度失败 → 显示错误态 + 重试按钮
 *
 * 核心回归点：旧版无论哪一步都摆「保存选择」，未登记时点就 404 application not found。
 * 新版必须按 phase 只给当前该做的那一件事。
 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, cleanup, fireEvent, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'

const STEP = (key: string, status: string) => ({ key, label: key, status })

const getOnboardingProgress = vi.fn(async () => ({
  currentStep: 'ACCOUNT_READY',
  status: 'NOT_STARTED',
  applicationId: null as string | null,
  steps: [STEP('ACCOUNT_READY', 'COMPLETED')],
}))
const startOnboarding = vi.fn(async () => ({ applicationId: 'app-1' }))
const confirmProfile = vi.fn(async (_b: unknown) => ({}))
const confirmRules = vi.fn(async (_b: unknown) => ({}))
const chooseDirection = vi.fn(async (_b: unknown) => ({}))
const advanceOnboarding = vi.fn(async (_b?: unknown) => ({}))

vi.mock('../../api/modules/account', () => ({
  getOnboardingProgress: () => getOnboardingProgress(),
  startOnboarding: () => startOnboarding(),
  confirmProfile: (b: unknown) => confirmProfile(b),
  confirmRules: (b: unknown) => confirmRules(b),
  chooseDirection: (b: unknown) => chooseDirection(b),
  advanceOnboarding: (b?: unknown) => advanceOnboarding(b),
}))

import { OnboardingPage } from './OnboardingPage'

function renderPage() {
  return render(
    <MemoryRouter>
      <OnboardingPage />
    </MemoryRouter>,
  )
}

describe('OnboardingPage 入服流程', () => {
  beforeEach(() => {
    cleanup()
    getOnboardingProgress.mockClear()
    getOnboardingProgress.mockImplementation(async () => ({
      currentStep: 'ACCOUNT_READY',
      status: 'NOT_STARTED',
      applicationId: null,
      steps: [STEP('ACCOUNT_READY', 'COMPLETED')],
    }))
    startOnboarding.mockClear()
    startOnboarding.mockImplementation(async () => ({ applicationId: 'app-1' }))
    confirmProfile.mockClear()
    confirmProfile.mockImplementation(async () => ({}))
    confirmRules.mockClear()
    confirmRules.mockImplementation(async () => ({}))
    chooseDirection.mockClear()
    chooseDirection.mockImplementation(async () => ({}))
    advanceOnboarding.mockClear()
    advanceOnboarding.mockImplementation(async () => ({}))
  })

  it('未登记时只显示「开始准入登记」，不出现保存方向按钮', async () => {
    renderPage()
    await waitFor(() => expect(screen.getByText('建立准入登记')).toBeInTheDocument())
    expect(screen.getByRole('button', { name: '开始准入登记' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /确认并继续/ })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /我已读并同意/ })).not.toBeInTheDocument()
  })

  it('点开始准入登记调 startOnboarding', async () => {
    renderPage()
    await waitFor(() => expect(screen.getByRole('button', { name: '开始准入登记' })).toBeInTheDocument())
    fireEvent.click(screen.getByRole('button', { name: '开始准入登记' }))
    await waitFor(() => expect(startOnboarding).toHaveBeenCalledTimes(1))
  })

  it('已登记但资料未确认 → 显示「确认并继续」，点了调 confirmProfile', async () => {
    getOnboardingProgress.mockImplementation(async () => ({
      currentStep: 'PROFILE_CONFIRMED',
      status: 'IN_PROGRESS',
      applicationId: 'app-1',
      displayNameSnapshot: '新玩家',
      minecraftBindingSnapshot: { minecraftId: 'Steve_01' },
      steps: [STEP('ACCOUNT_READY', 'COMPLETED')],
    }))
    renderPage()
    await waitFor(() => expect(screen.getByRole('button', { name: '确认并继续' })).toBeInTheDocument())
    fireEvent.click(screen.getByRole('button', { name: '确认并继续' }))
    await waitFor(() => expect(confirmProfile).toHaveBeenCalledTimes(1))
  })

  it('资料已确认但守则未确认 → 显示「我已读并同意」，点了调 confirmRules', async () => {
    getOnboardingProgress.mockImplementation(async () => ({
      currentStep: 'RULES_CONFIRMED',
      status: 'IN_PROGRESS',
      applicationId: 'app-1',
      displayNameSnapshot: '新玩家',
      rules: { ruleContentId: 'rule-1', ruleVersion: 'v3', ruleTitle: '服务器守则' },
      steps: [STEP('PROFILE_CONFIRMED', 'COMPLETED')],
    }))
    renderPage()
    await waitFor(() => expect(screen.getByRole('button', { name: '我已读并同意' })).toBeInTheDocument())
    fireEvent.click(screen.getByRole('button', { name: '我已读并同意' }))
    await waitFor(() => expect(confirmRules).toHaveBeenCalledTimes(1))
  })

  it('读进度失败 → 显示错误态与重试按钮', async () => {
    getOnboardingProgress.mockImplementation(async () => {
      throw new Error('boom')
    })
    renderPage()
    await waitFor(() => expect(screen.getByText(/读取进度失败/)).toBeInTheDocument())
    expect(screen.getByRole('button', { name: '重试' })).toBeInTheDocument()
  })

  /**
   * 2026-12-15 真 bug：`PATCH /me/direction` 只保存方向、不改状态，把流程推到
   * READY_FOR_EXAM 的唯一动作是 `POST /me/advance`。前端以前**只调 direction**，
   * advance 在全仓零调用点 —— onboarding 永远停在 IN_PROGRESS，方向卷那一步的
   * 步骤链也永远不前进。这条用例把「保存完必须接着 advance」钉住。
   */
  it('保存方向后必须紧接着调 advance，否则流程停在 IN_PROGRESS', async () => {
    getOnboardingProgress.mockImplementation(async () => ({
      currentStep: 'DIRECTION_SELECTED',
      status: 'IN_PROGRESS',
      applicationId: 'app-1',
      reviewDirection: 'REDSTONE',
      serverType: 'SURVIVAL',
      displayNameSnapshot: '新玩家',
      rules: { ruleContentId: 'rule-1', ruleVersion: 'v3', ruleTitle: '服务器守则' },
      steps: [
        STEP('ACCOUNT_READY', 'COMPLETED'),
        STEP('MINECRAFT_BOUND', 'COMPLETED'),
        STEP('PROFILE_CONFIRMED', 'COMPLETED'),
        STEP('RULES_CONFIRMED', 'COMPLETED'),
        STEP('GENERAL_EXAM_PASSED', 'COMPLETED'),
        STEP('DIRECTION_SELECTED', 'AVAILABLE'),
      ],
    }))
    renderPage()
    await waitFor(() => expect(screen.getByRole('button', { name: '保存选择' })).toBeInTheDocument())
    fireEvent.click(screen.getByRole('button', { name: '保存选择' }))

    await waitFor(() => expect(chooseDirection).toHaveBeenCalledTimes(1))
    await waitFor(() => expect(advanceOnboarding).toHaveBeenCalledTimes(1))
    // 顺序也要对：先存方向，再推进；反过来 advance 会因为 reviewDirection 为空而 43811。
    expect(chooseDirection.mock.invocationCallOrder[0])
      .toBeLessThan(advanceOnboarding.mock.invocationCallOrder[0])
  })

  it('方向保存失败时不要继续 advance（避免把半截状态推给后端）', async () => {
    getOnboardingProgress.mockImplementation(async () => ({
      currentStep: 'DIRECTION_SELECTED',
      status: 'IN_PROGRESS',
      applicationId: 'app-1',
      displayNameSnapshot: '新玩家',
      rules: { ruleContentId: 'rule-1', ruleVersion: 'v3', ruleTitle: '服务器守则' },
      steps: [
        STEP('PROFILE_CONFIRMED', 'COMPLETED'),
        STEP('RULES_CONFIRMED', 'COMPLETED'),
        STEP('GENERAL_EXAM_PASSED', 'COMPLETED'),
        STEP('DIRECTION_SELECTED', 'AVAILABLE'),
      ],
    }))
    chooseDirection.mockImplementation(async () => {
      throw new Error('direction locked')
    })
    renderPage()
    await waitFor(() => expect(screen.getByRole('button', { name: '保存选择' })).toBeInTheDocument())
    fireEvent.click(screen.getByRole('button', { name: '保存选择' }))

    await waitFor(() => expect(screen.getByText('direction locked')).toBeInTheDocument())
    expect(advanceOnboarding).not.toHaveBeenCalled()
  })
})
