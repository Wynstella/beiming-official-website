/**
 * 独立答题页 `/exam/take/:sessionId`（2026-12-16 接上入口）。
 *
 * 这一页从 2026-12-14 写好起就挂在路由上，但全仓没有任何 navigate 入口 —— 等于没做。
 * ExamPage 那边把开考 / 继续答题都改成跳到这里，考核台不再内嵌卷面。
 * 这里钉住：取卷渲染、作答、20 秒自动存、交卷带答案、交卷回考核台、出错可重试与返回。
 */
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, cleanup, fireEvent, waitFor } from '@testing-library/react'
import { MemoryRouter, Routes, Route, useLocation } from 'react-router-dom'

const paper = {
  sessionId: 's-live',
  paperDirection: 'GENERAL',
  timeLimitMinutes: 60,
  passScore: 60,
  expiresAt: new Date(Date.now() + 3600_000).toISOString(),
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

const getExamPaper = vi.fn(async (_sessionId: string) => paper)
const saveExamAnswers = vi.fn(async (_sessionId: string, _body: unknown) => ({}))
const submitExam = vi.fn(async (_sessionId: string, _body?: unknown) => ({}))

vi.mock('../../api/modules/account', () => ({
  getExamPaper: (sessionId: string) => getExamPaper(sessionId),
  saveExamAnswers: (sessionId: string, body: unknown) => saveExamAnswers(sessionId, body),
  submitExam: (sessionId: string, body?: unknown) => submitExam(sessionId, body),
}))

import { ExamTakePage } from './ExamTakePage'

function Landing() {
  const loc = useLocation()
  return <div data-testid="landing">{loc.pathname + loc.search}</div>
}

function renderTake() {
  return render(
    <MemoryRouter initialEntries={['/exam/take/s-live']}>
      <Routes>
        <Route path="/exam/take/:sessionId" element={<ExamTakePage />} />
        <Route path="/exam" element={<Landing />} />
      </Routes>
    </MemoryRouter>,
  )
}

describe('ExamTakePage 独立答题页', () => {
  beforeEach(() => {
    cleanup()
    getExamPaper.mockReset()
    saveExamAnswers.mockReset()
    submitExam.mockReset()
    getExamPaper.mockResolvedValue(paper)
    saveExamAnswers.mockResolvedValue({})
    submitExam.mockResolvedValue({})
  })

  it('按路由上的 sessionId 取卷并渲染第一题', async () => {
    renderTake()
    expect(await screen.findByText(/末影箱能否被活塞推动/)).toBeTruthy()
    expect(getExamPaper).toHaveBeenCalledWith('s-live')
    // 卷头写的是这张卷实际考的方向（通用），不是意向方向
    expect(screen.getByText('通用守则卷')).toBeTruthy()
  })

  it('单选作答后 20 秒自动把答案存到服务器', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    try {
      renderTake()
      expect(await screen.findByText(/末影箱能否被活塞推动/)).toBeTruthy()

      // 没作答不空转
      vi.advanceTimersByTime(20000)
      expect(saveExamAnswers).not.toHaveBeenCalled()

      fireEvent.click(screen.getByRole('button', { name: /不能/ }))
      await waitFor(() => expect(screen.getByText('1/2')).toBeTruthy())

      vi.advanceTimersByTime(20000)
      await waitFor(() => expect(saveExamAnswers).toHaveBeenCalled())
      const [sid, body] = saveExamAnswers.mock.calls[0] as [string, Record<string, unknown>]
      expect(sid).toBe('s-live')
      expect(body.answers).toEqual(
        expect.arrayContaining([expect.objectContaining({ questionId: 'q-1', selectedOptionIds: ['o-2'] })]),
      )
    } finally {
      vi.useRealTimers()
    }
  })

  it('交卷前二次确认，确认后把答案一起递上去并回考核台', async () => {
    renderTake()
    await screen.findByText(/末影箱能否被活塞推动/)
    fireEvent.click(screen.getByRole('button', { name: /不能/ }))

    fireEvent.click(screen.getByRole('button', { name: /交卷/ }))
    // 确认弹窗列未答题数：第 2 题还没答
    expect(await screen.findByText(/还有 1 题没答/)).toBeTruthy()

    fireEvent.click(screen.getByRole('button', { name: '确认交卷' }))
    await waitFor(() => expect(submitExam).toHaveBeenCalled())
    const [sid, body] = submitExam.mock.calls[0] as [string, Record<string, unknown>]
    expect(sid).toBe('s-live')
    expect((body.answers as unknown[]).length).toBeGreaterThan(0)
    await waitFor(() => expect(screen.getByTestId('landing').textContent).toBe('/exam'))
  })

  it('取卷失败给重试与「返回考核台」', async () => {
    getExamPaper.mockRejectedValueOnce(new Error('boom'))
    renderTake()
    expect(await screen.findByText(/网络异常，请检查连接后重试/)).toBeTruthy()
    expect(screen.getByRole('button', { name: '返回考核台' })).toBeTruthy()
  })
})
