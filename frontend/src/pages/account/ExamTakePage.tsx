/**
 * 独立答题界面 —— `/exam/take/:sessionId`（2026-12-14）
 *
 * <p>为什么单独一页：原来答题块长在 `ExamPage`（1100+ 行）里，跟进度条、开考、
 * 结果、阅卷队列混在一个滚动页里。考生滚着滚着就能看到「下一步要做什么」，
 * 卷子本身反而没有分量。花蝉 2026-12-14：「做题界面需要单独的考试界面」。
 *
 * <p>这一页的规矩：
 * <ul>
 *   <li>**没有顶栏侧栏**（`bare` 路由），只有卷子、倒计时、交卷；</li>
 *   <li>中途刷新要确认 —— 刷新会丢未保存的选项，但草稿每题改动都自动存，</li>
 *   <li>交卷前必须二次确认，列出未答题数；交完直接回考核台看结果。</li>
 * </ul>
 *
 * <p>答题数据与考核台同源：`GET /exams/me/sessions/{id}/paper` 拿卷，
 * `PUT /exams/me/sessions/{id}/answers` 存草稿，`POST .../submit` 交卷。
 * 答案不在前端判分 —— 试卷响应本来就不下发 `correctOptionIds`。
 */
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useNavigate, useParams } from 'react-router-dom'
import { AlertTriangle, Check, ChevronLeft, ChevronRight, Clock, Send } from 'lucide-react'
import { LoadingState } from '../../components/feedback/LoadingState'
import { ErrorState } from '../../components/feedback/ErrorState'
import { InkStroke } from '../../components/common/InkStroke'
import { useRequest } from '../../hooks/useRequest'
import {
  getExamPaper,
  getMyExamSessions,
  saveExamAnswers,
  submitExam,
} from '../../api/modules/account'
import { ApiError } from '../../types/api'
import { describeApiError } from '../../api/errorMessages'
import { ROUTES } from '../../constants/routes'

const DIRECTION_LABEL: Record<string, string> = {
  GENERAL: '通用守则卷',
  REDSTONE: '红石向',
  BUILDING: '建筑向',
  LATE_GAME: '后勤向',
  TRAINEE: '见习',
}

const TYPE_LABEL: Record<string, string> = {
  SINGLE_CHOICE: '单选',
  MULTIPLE_CHOICE: '多选',
  TRUE_FALSE: '判断',
  SHORT_TEXT: '简答',
}

interface ExamOption {
  optionId?: string
  id?: string
  text?: string
  content?: string
}

interface ExamQuestion {
  questionId: string
  type?: string
  stem?: string
  options?: ExamOption[]
  score?: number
}

interface ExamPaper {
  sessionId?: string
  paperId?: string
  questions?: ExamQuestion[]
  items?: ExamQuestion[]
  timeLimitMinutes?: number
  passScore?: number
  reviewDirection?: string
  /** 这张卷实际考什么方向（后端算好）：通用卷恒为 GENERAL，方向卷才是意向方向。 */
  paperDirection?: string
  startedAt?: string
  expiresAt?: string
  status?: string
  /** 已存的草稿答案（后端 answer_snapshot）；重新进卷面时用它回填，别让考生从头再答一遍。 */
  answers?: SavedAnswer[]
  /** 上次存草稿的时间；null/缺省 = 从没存过。 */
  lastSavedAt?: string | null
}

interface SavedAnswer {
  questionId?: string
  selectedOptionIds?: string[]
  textAnswer?: string | null
}

interface AnswerState {
  selectedOptionIds: string[]
  textAnswer: string
}

const emptyAnswer = (): AnswerState => ({ selectedOptionIds: [], textAnswer: '' })

function optionIdOf(option: ExamOption): string {
  return String(option.optionId ?? option.id ?? '')
}

function optionTextOf(option: ExamOption): string {
  return String(option.text ?? option.content ?? '')
}

function isAnswered(question: ExamQuestion, answer: AnswerState): boolean {
  if (question.type === 'SHORT_TEXT') return answer.textAnswer.trim().length > 0
  return answer.selectedOptionIds.length > 0
}

function newIdempotencyKey(): string {
  const c = globalThis.crypto as Crypto | undefined
  if (c && typeof c.randomUUID === 'function') return c.randomUUID()
  return `key-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`
}

/** 倒计时。`expiresAt` 由后端按「开始时间 + 模板限时」算好，前端不再自己加。 */
function useCountdown(expiresAt?: string) {
  const [left, setLeft] = useState<number | null>(null)

  useEffect(() => {
    if (!expiresAt) {
      setLeft(null)
      return
    }
    const target = Date.parse(expiresAt)
    if (!Number.isFinite(target)) {
      setLeft(null)
      return
    }
    const tick = () => setLeft(Math.max(0, Math.floor((target - Date.now()) / 1000)))
    tick()
    const timer = window.setInterval(tick, 1000)
    return () => window.clearInterval(timer)
  }, [expiresAt])

  if (left == null) return { left: null, text: null as string | null, urgent: false }
  const mm = String(Math.floor(left / 60)).padStart(2, '0')
  const ss = String(left % 60).padStart(2, '0')
  return { left, text: `${mm}:${ss}`, urgent: left <= 300 }
}

export function ExamTakePage() {
  const { sessionId } = useParams<{ sessionId: string }>()
  const navigate = useNavigate()

  const { data, loading, error, run } = useRequest<ExamPaper>()
  const [answers, setAnswers] = useState<Record<string, AnswerState>>({})
  const [active, setActive] = useState(0)
  const [saving, setSaving] = useState(false)
  const [submitting, setSubmitting] = useState(false)
  const [confirmOpen, setConfirmOpen] = useState(false)
  const [notice, setNotice] = useState('')
  const [failure, setFailure] = useState('')
  const dirty = useRef(false)

  const questions = useMemo(() => data?.questions ?? data?.items ?? [], [data])
  const { text: clockText, left: clockLeft, urgent } = useCountdown(data?.expiresAt)

  useEffect(() => {
    if (!sessionId) return
    run(() => getExamPaper(sessionId) as Promise<ExamPaper>)
  }, [run, sessionId])

  // 草稿回填：后端 paper 带 answers（answer_snapshot），重新进卷面 / 刷新后先给考生把
  // 已经答过的题填回去。只在第一次拿到 data 时做一次（dirty 之后不再覆盖用户正在改的答案）。
  const restored = useRef(false)
  useEffect(() => {
    if (restored.current || !data) return
    const saved = data.answers
    if (!Array.isArray(saved) || saved.length === 0) {
      restored.current = true
      return
    }
    const next: Record<string, AnswerState> = {}
    for (const item of saved) {
      if (!item?.questionId) continue
      next[item.questionId] = {
        selectedOptionIds: Array.isArray(item.selectedOptionIds) ? item.selectedOptionIds : [],
        textAnswer: item.textAnswer ?? '',
      }
    }
    restored.current = true
    setAnswers(next)
    setNotice(data.lastSavedAt ? '已恢复上次没交的作答' : '')
  }, [data])

  // 刷新/关页前拦一下：草稿是每题改动就存，但可能正在输入简答
  useEffect(() => {
    const warn = (event: BeforeUnloadEvent) => {
      if (!dirty.current) return
      event.preventDefault()
      event.returnValue = ''
    }
    window.addEventListener('beforeunload', warn)
    return () => window.removeEventListener('beforeunload', warn)
  }, [])

  const setAnswer = useCallback((questionId: string, next: AnswerState) => {
    dirty.current = true
    setAnswers((current) => ({ ...current, [questionId]: next }))
  }, [])

  const toggleOption = (question: ExamQuestion, optionId: string) => {
    const current = answers[question.questionId] ?? emptyAnswer()
    if (question.type === 'MULTIPLE_CHOICE') {
      const picked = current.selectedOptionIds.includes(optionId)
        ? current.selectedOptionIds.filter((id) => id !== optionId)
        : [...current.selectedOptionIds, optionId]
      setAnswer(question.questionId, { ...current, selectedOptionIds: picked })
      return
    }
    setAnswer(question.questionId, { ...current, selectedOptionIds: [optionId] })
  }

  const answerPayload = useCallback(
    () =>
      questions
        .map((question) => {
          const answer = answers[question.questionId] ?? emptyAnswer()
          if (question.type === 'SHORT_TEXT') {
            return answer.textAnswer.trim()
              ? { questionId: question.questionId, textAnswer: answer.textAnswer.trim() }
              : null
          }
          return answer.selectedOptionIds.length
            ? { questionId: question.questionId, selectedOptionIds: answer.selectedOptionIds }
            : null
        })
        .filter(Boolean),
    [answers, questions],
  )

  /** 存草稿。失败不影响继续答，只在角落提示 —— 不能因为存不上就把人拦在卷面上。 */
  const flushDraft = useCallback(async () => {
    if (!sessionId || !dirty.current) return
    setSaving(true)
    try {
      await saveExamAnswers(sessionId, {
        answers: answerPayload(),
        idempotencyKey: newIdempotencyKey(),
      })
      dirty.current = false
      setNotice('已自动保存')
      window.setTimeout(() => setNotice(''), 1500)
    } catch {
      setNotice('草稿没存上，交卷时会再试一次')
    } finally {
      setSaving(false)
    }
  }, [sessionId, answerPayload])

  // 每 20 秒自动存一次：答题中途关标签也不至于全丢
  useEffect(() => {
    const timer = window.setInterval(() => void flushDraft(), 20_000)
    return () => window.clearInterval(timer)
  }, [flushDraft])

  const unanswered = questions.filter(
    (question) => !isAnswered(question, answers[question.questionId] ?? emptyAnswer()),
  )

  const doSubmit = async () => {
    if (!sessionId) return
    setSubmitting(true)
    setFailure('')
    try {
      await flushDraft()
      await submitExam(sessionId, {
        answers: answerPayload(),
        idempotencyKey: newIdempotencyKey(),
      })
      dirty.current = false
      // 交完直接回考核台：结果、下一步、要不要考方向卷都在那页
      navigate(`${ROUTES.EXAM}?submitted=${encodeURIComponent(sessionId)}`, { replace: true })
    } catch (e: unknown) {
      setFailure(
        e instanceof ApiError
          ? describeApiError(e.code, e.message)
          : '交卷失败，请稍后重试。答案已经保存，别关页面。',
      )
      setConfirmOpen(false)
    } finally {
      setSubmitting(false)
    }
  }

  const backToExam = () => {
    if (dirty.current && !window.confirm('还有改动没保存，确定离开？')) return
    navigate(ROUTES.EXAM)
  }

  if (loading) {
    return (
      <div className="min-h-screen bg-paper-bg flex items-center justify-center">
        <LoadingState text="正在取卷…" />
      </div>
    )
  }

  if (error) {
    return (
      <div className="min-h-screen bg-paper-bg flex flex-col items-center justify-center gap-4 p-6">
        <ErrorState
          message={
            error.code < 0
              ? '网络异常，请检查连接后重试'
              : describeApiError(error.code, error.message)
          }
          onRetry={() => sessionId && run(() => getExamPaper(sessionId) as Promise<ExamPaper>)}
        />
        <button onClick={backToExam} className="text-xs text-ochre hover:text-indigo">
          返回考核台
        </button>
      </div>
    )
  }

  if (!questions.length) {
    return (
      <div className="min-h-screen bg-paper-bg flex flex-col items-center justify-center gap-3 p-6">
        <p className="text-sm text-text-secondary">这张卷子还没有题目。</p>
        <button onClick={backToExam} className="text-xs text-ochre hover:text-indigo">
          返回考核台
        </button>
      </div>
    )
  }

  const question = questions[Math.min(active, questions.length - 1)]
  const answer = answers[question.questionId] ?? emptyAnswer()
  const answeredCount = questions.filter((item) =>
    isAnswered(item, answers[item.questionId] ?? emptyAnswer()),
  ).length
  const doneRatio = Math.round((answeredCount / questions.length) * 100)

  return (
    <div className="min-h-screen bg-paper-bg">
      {/* 顶栏：只有卷面信息，没有任何导航 —— 考试的时候不该能点走 */}
      <header className="sticky top-0 z-10 border-b border-ink/10 bg-paper-bg/95 backdrop-blur">
        <div className="mx-auto flex max-w-4xl items-center gap-4 px-6 py-3">
          <div className="min-w-0">
            <p className="text-[10px] tracking-[0.2em] text-text-muted">考试作答</p>
            <p className="truncate font-display text-sm text-indigo">
              {DIRECTION_LABEL[data?.paperDirection ?? data?.reviewDirection ?? ''] ?? data?.paperDirection ?? data?.reviewDirection ?? '考核'}
            </p>
          </div>

          <div className="ml-auto flex items-center gap-3">
            <div
              className={`flex items-center gap-1.5 px-2.5 py-1 text-xs tabular-nums ${
                urgent ? 'text-cinnabar' : 'text-text-secondary'
              }`}
              aria-label={clockText ? `剩余 ${clockText}` : '不限时'}
            >
              <Clock size={13} />
              {clockText ?? '不限时'}
            </div>
            <span className="text-xs text-text-muted tabular-nums">
              {answeredCount}/{questions.length}
            </span>
            <button
              onClick={() => setConfirmOpen(true)}
              className="flex items-center gap-1.5 bg-ochre-deep px-3 py-1.5 text-xs text-rice-50 hover:bg-ochre"
            >
              <Send size={13} />
              交卷
            </button>
          </div>
        </div>
        <div className="h-0.5 bg-ink/10">
          <div
            className="h-full bg-ochre transition-[width] duration-300"
            style={{ width: `${doneRatio}%` }}
            role="progressbar"
            aria-valuenow={doneRatio}
            aria-valuemin={0}
            aria-valuemax={100}
          />
        </div>
      </header>

      <main className="mx-auto max-w-4xl px-6 py-8">
        {failure && (
          <div
            role="alert"
            className="mb-4 border-l-2 border-cinnabar bg-cinnabar/5 px-3 py-2 text-xs text-cinnabar"
          >
            {failure}
          </div>
        )}

        {/* 题目区 */}
        <section className="border border-ink/15 bg-rice-50">
          <div className="flex items-baseline justify-between border-b border-ink/10 px-5 py-3">
            <div className="flex items-baseline gap-2">
              <span className="font-display text-lg text-indigo tabular-nums">
                第 {active + 1} 题
              </span>
              <span className="text-[10px] tracking-[0.16em] text-text-muted">
                / 共 {questions.length} 题
              </span>
            </div>
            <div className="flex items-center gap-2 text-[10px] text-text-muted">
              {question.type && (
                <span className="border border-rim px-1.5 py-0.5 text-ochre">
                  {TYPE_LABEL[question.type] ?? question.type}
                </span>
              )}
              {typeof question.score === 'number' && <span>{question.score} 分</span>}
            </div>
          </div>

          <div className="px-5 py-5">
            <p className="whitespace-pre-line text-sm leading-relaxed text-text-primary">
              {question.stem ?? '（题干缺失）'}
            </p>

            <div className="mt-5 space-y-2">
              {question.type === 'SHORT_TEXT' ? (
                <textarea
                  value={answer.textAnswer}
                  onChange={(e) =>
                    setAnswer(question.questionId, { ...answer, textAnswer: e.target.value })
                  }
                  rows={7}
                  placeholder="在这里作答…"
                  aria-label="简答作答"
                  className="w-full resize-y border border-rim bg-surface px-3 py-2 text-sm
                    leading-relaxed text-text-primary outline-none placeholder:text-text-muted
                    focus:border-indigo"
                />
              ) : (
                (question.options ?? []).map((option) => {
                  const oid = optionIdOf(option)
                  const picked = answer.selectedOptionIds.includes(oid)
                  return (
                    <button
                      key={oid}
                      type="button"
                      onClick={() => toggleOption(question, oid)}
                      aria-pressed={picked}
                      className={`flex w-full items-start gap-3 border px-3 py-2.5 text-left text-sm transition-colors ${
                        picked
                          ? 'border-indigo bg-indigo/5 text-text-primary'
                          : 'border-rim bg-surface text-text-secondary hover:border-indigo/40'
                      }`}
                    >
                      <span
                        className={`mt-0.5 grid h-4 w-4 shrink-0 place-items-center border ${
                          picked ? 'border-indigo bg-indigo text-rice-50' : 'border-rim'
                        }`}
                        aria-hidden
                      >
                        {picked && <Check size={11} />}
                      </span>
                      <span className="flex-1 leading-relaxed">{optionTextOf(option)}</span>
                    </button>
                  )
                })
              )}
            </div>

            {question.type === 'MULTIPLE_CHOICE' && (
              <p className="mt-3 text-[11px] text-text-muted">多选题：可以选多个。</p>
            )}
          </div>

          <div className="flex items-center justify-between border-t border-ink/10 px-5 py-3">
            <button
              onClick={() => setActive((i) => Math.max(0, i - 1))}
              disabled={active === 0}
              className="flex items-center gap-1 text-xs text-ochre hover:text-indigo
                disabled:cursor-not-allowed disabled:opacity-40"
            >
              <ChevronLeft size={14} />
              上一题
            </button>
            <span className="text-[10px] text-text-muted">
              {saving ? '保存中…' : notice}
            </span>
            {active === questions.length - 1 ? (
              <button
                onClick={() => setConfirmOpen(true)}
                className="flex items-center gap-1 text-xs text-ochre hover:text-indigo"
              >
                交卷
                <Send size={13} />
              </button>
            ) : (
              <button
                onClick={() => setActive((i) => Math.min(questions.length - 1, i + 1))}
                className="flex items-center gap-1 text-xs text-ochre hover:text-indigo"
              >
                下一题
                <ChevronRight size={14} />
              </button>
            )}
          </div>
        </section>

        {/* 题号跳转：长卷子不用一题题翻 */}
        <nav className="mt-5 flex flex-wrap gap-1.5" aria-label="题号跳转">
          {questions.map((item, index) => {
            const done = isAnswered(item, answers[item.questionId] ?? emptyAnswer())
            const current = index === active
            return (
              <button
                key={item.questionId}
                onClick={() => setActive(index)}
                aria-current={current ? 'true' : undefined}
                className={`h-7 w-7 text-[11px] tabular-nums ${
                  current
                    ? 'bg-indigo text-rice-50'
                    : done
                      ? 'border border-ochre/50 bg-ochre/10 text-ochre'
                      : 'border border-rim bg-surface text-text-muted hover:border-indigo/40'
                }`}
              >
                {index + 1}
              </button>
            )
          })}
        </nav>

        <div className="mt-6">
          <InkStroke />
          <p className="mt-3 text-[11px] leading-relaxed text-text-muted">
            选项改动会自动存草稿。交卷后客观题立刻判分，简答题由阅卷人批阅。
            {clockLeft != null && clockLeft <= 300 && clockLeft > 0 && ' 剩余不足 5 分钟，注意时间。'}
            {/* 归零后后端会拒收（43927），这里把话说清楚，别让人以为是页面卡住 */}
            {clockLeft != null && clockLeft <= 0 && ' 考试时间已到，答卷不能再提交，请找管理员重新发卷。'}
          </p>
        </div>
      </main>

      {confirmOpen && (
        <div className="fixed inset-0 z-20 grid place-items-center bg-ink/50 px-4">
          <div className="w-full max-w-sm border border-ink/20 bg-rice-50 p-5">
            <div className="flex items-start gap-2">
              {unanswered.length > 0 ? (
                <AlertTriangle size={16} className="mt-0.5 shrink-0 text-cinnabar" />
              ) : (
                <Check size={16} className="mt-0.5 shrink-0 text-indigo" />
              )}
              <div>
                <p className="font-display text-sm text-indigo">确认交卷？</p>
                <p className="mt-1 text-xs leading-relaxed text-text-secondary">
                  {unanswered.length > 0
                    ? `还有 ${unanswered.length} 题没答（第 ${unanswered
                        .map((item) => questions.indexOf(item) + 1)
                        .slice(0, 8)
                        .join('、')}${unanswered.length > 8 ? ' 等' : ''} 题）。交卷后不能再改。`
                    : '全部题目都答了。交卷后不能再改。'}
                </p>
              </div>
            </div>
            <div className="mt-4 flex justify-end gap-2">
              <button
                onClick={() => setConfirmOpen(false)}
                className="border border-rim bg-surface px-3 py-1.5 text-xs text-text-secondary hover:border-indigo/40"
              >
                再检查一下
              </button>
              <button
                onClick={() => void doSubmit()}
                disabled={submitting}
                className="bg-ochre-deep px-3 py-1.5 text-xs text-rice-50 hover:bg-ochre disabled:opacity-60"
              >
                {submitting ? '交卷中…' : '确认交卷'}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  )
}

/** 供测试与考核台复用：从会话列表里挑出还在进行中的那一场。 */
export async function resolveActiveSessionId(): Promise<string | null> {
  const current = (await getCurrentExamSessionSafe()) as { sessionId?: string } | null
  return current?.sessionId ?? null
}

async function getCurrentExamSessionSafe(): Promise<unknown> {
  try {
    const list = (await getMyExamSessions({ page: 1, pageSize: 5 })) as {
      items?: Array<{ sessionId?: string; status?: string }>
    }
    return (list?.items ?? []).find((item) => item.status === 'IN_PROGRESS') ?? null
  } catch {
    return null
  }
}
