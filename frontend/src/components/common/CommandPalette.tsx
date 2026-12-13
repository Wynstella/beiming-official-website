/**
 * Cmd+K / Ctrl+K 命令面板（2026-12-14）。
 *
 * 两段数据：
 * 1. **跳转**：内置一份页面清单，纯本地匹配，敲字立刻有结果，不依赖网络。
 * 2. **搜索**：输入 2 个字以上才打 `GET /api/v1/search`（Lucene 中文单双字 + 拼音索引），
 *    结果按组展示，点一条就直接跳到它的 `url`。
 *
 * 几个刻意的选择：
 * - 不做 WebSocket、不预加载索引，输入防抖 220ms 再说。
 * - 后端搜索挂了就只显示跳转结果，并在底部写明「搜索没连上」，别假装搜过了没命中。
 * - Esc / 点遮罩 / 选中一条，都关面板；打开时锁 body 滚动。
 * - 「最近搜过」存 localStorage，最多 5 条，只用来一键重搜，不做自动补全。
 */
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { CornerDownLeft, Search, X } from 'lucide-react'
import { ROUTES } from '../../constants/routes'
import { searchSite, type SearchHit } from '../../api/modules/search'

interface JumpItem {
  label: string
  to: string
  keywords: string
}

/** 可跳转的页面。关键词只写用户可能打的字，不写英文缩写。 */
const JUMPS: JumpItem[] = [
  { label: '服务器状态', to: ROUTES.SERVER_STATUS, keywords: '服务器 状态 在线 延迟 故障' },
  { label: '新手指南', to: ROUTES.GUIDES, keywords: '指南 新手 教程 怎么玩 规则' },
  { label: '在线地图', to: ROUTES.MAP, keywords: '地图 坐标 地标 出生点' },
  { label: '社区板块', to: ROUTES.BOARDS, keywords: '社区 论坛 板块 帖子 讨论' },
  { label: '成员名录', to: ROUTES.MEMBERS, keywords: '成员 名录 玩家 谁' },
  { label: '公告', to: ROUTES.ANNOUNCEMENTS, keywords: '公告 通知 通告' },
  { label: '更新日志', to: ROUTES.CHANGELOG, keywords: '更新 日志 版本 改动' },
  { label: '活动', to: ROUTES.ACTIVITIES, keywords: '活动 报名' },
  { label: '日历', to: ROUTES.CALENDAR, keywords: '日历 日程 安排 关注' },
  { label: '资源下载', to: ROUTES.RESOURCES, keywords: '资源 下载 整合包 材质 模组' },
  { label: '素材库', to: ROUTES.MATERIALS, keywords: '素材 图片 截图 精选' },
  { label: '个人档案', to: ROUTES.PROFILE, keywords: '个人 档案 我的 账号' },
  { label: '我的内容', to: ROUTES.MY_CONTENT, keywords: '我的 内容 收藏 书签 帖子' },
  { label: '我的工单', to: ROUTES.MY_TICKETS, keywords: '工单 申诉 反馈 举报 问题' },
  { label: '账号安全', to: ROUTES.SECURITY, keywords: '安全 密码 两步验证 绑定' },
  { label: '通知', to: ROUTES.NOTIFICATIONS, keywords: '通知 消息 提醒' },
  { label: '考核', to: ROUTES.MY_EXAMS, keywords: '考核 考试 测试 分数' },
  { label: '我的白名单', to: ROUTES.MY_WHITELIST, keywords: '白名单 申请 进服 审核' },
]

const RECENT_KEY = 'beiming.cmdk.recent'
const RECENT_MAX = 5

function readRecent(): string[] {
  try {
    const raw = localStorage.getItem(RECENT_KEY)
    const list = raw ? (JSON.parse(raw) as unknown) : []
    return Array.isArray(list) ? list.filter((x): x is string => typeof x === 'string').slice(0, RECENT_MAX) : []
  } catch {
    return []
  }
}

function writeRecent(term: string) {
  const list = readRecent().filter((x) => x !== term)
  list.unshift(term)
  try {
    localStorage.setItem(RECENT_KEY, JSON.stringify(list.slice(0, RECENT_MAX)))
  } catch {
    // localStorage 满了或被禁，忽略：最近搜索只是顺手，不能因为写不进去就炸掉面板
  }
}

export function CommandPalette() {
  const navigate = useNavigate()
  const [open, setOpen] = useState(false)
  const [term, setTerm] = useState('')
  const [cursor, setCursor] = useState(0)
  const [hits, setHits] = useState<SearchHit[]>([])
  const [searching, setSearching] = useState(false)
  /** 搜索失败。false 表示「搜过了，真没结果」，不能用同一个空数组表达两种事。 */
  const [searchFailed, setSearchFailed] = useState(false)
  const inputRef = useRef<HTMLInputElement>(null)

  const trimmed = term.trim()

  // 全局快捷键
  useEffect(() => {
    const onKey = (event: KeyboardEvent) => {
      if ((event.metaKey || event.ctrlKey) && event.key.toLowerCase() === 'k') {
        event.preventDefault()
        setOpen((v) => !v)
        return
      }
      if (event.key === 'Escape') setOpen(false)
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [])

  // 打开时聚焦 + 锁滚动
  useEffect(() => {
    if (!open) return
    const prev = document.body.style.overflow
    document.body.style.overflow = 'hidden'
    const timer = window.setTimeout(() => inputRef.current?.focus(), 30)
    return () => {
      document.body.style.overflow = prev
      window.clearTimeout(timer)
    }
  }, [open])

  // 关的时候把状态清干净，下次打开是空的
  useEffect(() => {
    if (open) return
    setTerm('')
    setCursor(0)
    setHits([])
    setSearchFailed(false)
  }, [open])

  // 防抖搜索
  useEffect(() => {
    if (!open) return
    if (trimmed.length < 2) {
      setHits([])
      setSearchFailed(false)
      setSearching(false)
      return
    }
    let alive = true
    setSearching(true)
    const timer = window.setTimeout(() => {
      searchSite(trimmed, 8)
        .then((result) => {
          if (!alive) return
          const flat: SearchHit[] = []
          for (const group of result?.groups ?? []) {
            for (const item of group.items ?? []) flat.push(item)
          }
          setHits(flat.slice(0, 8))
          setSearchFailed(false)
        })
        .catch(() => {
          if (!alive) return
          setHits([])
          setSearchFailed(true)
        })
        .finally(() => {
          if (alive) setSearching(false)
        })
    }, 220)
    return () => {
      alive = false
      window.clearTimeout(timer)
    }
  }, [trimmed, open])

  const jumpMatches = useMemo(() => {
    if (!trimmed) return JUMPS
    return JUMPS.filter((item) => `${item.label} ${item.keywords}`.toLowerCase().includes(trimmed.toLowerCase()))
  }, [trimmed])

  const rows = useMemo(() => {
    const list: Array<{ key: string; label: string; hint?: string; act: () => void }> = []
    for (const jump of jumpMatches) {
      list.push({ key: `jump-${jump.to}`, label: jump.label, hint: '页面', act: () => navigate(jump.to) })
    }
    for (const hit of hits) {
      if (!hit.url) continue
      list.push({
        key: `hit-${hit.id ?? hit.url}`,
        label: hit.title || hit.url,
        hint: hit.summary || hit.categoryName || '搜索结果',
        act: () => navigate(hit.url as string),
      })
    }
    return list
  }, [jumpMatches, hits, navigate])

  const choose = useCallback(
    (index: number) => {
      const row = rows[index]
      if (!row) return
      if (trimmed.length >= 2) writeRecent(trimmed)
      setOpen(false)
      row.act()
    },
    [rows, trimmed],
  )

  const onKeyDown = (event: React.KeyboardEvent<HTMLInputElement>) => {
    if (event.key === 'ArrowDown') {
      event.preventDefault()
      setCursor((c) => (rows.length === 0 ? 0 : (c + 1) % rows.length))
    } else if (event.key === 'ArrowUp') {
      event.preventDefault()
      setCursor((c) => (rows.length === 0 ? 0 : (c - 1 + rows.length) % rows.length))
    } else if (event.key === 'Enter') {
      event.preventDefault()
      if (rows.length > 0) {
        choose(Math.min(cursor, rows.length - 1))
      } else if (trimmed) {
        writeRecent(trimmed)
        setOpen(false)
        navigate(`${ROUTES.SEARCH}?q=${encodeURIComponent(trimmed)}`)
      }
    }
  }

  if (!open) return null

  const recent = readRecent()

  return (
    <div
      className="fixed inset-0 z-[120] flex items-start justify-center bg-ink-900/40 px-4 pt-[12vh]"
      onClick={() => setOpen(false)}
      role="presentation"
    >
      <div
        className="w-full max-w-[580px] overflow-hidden rounded-lg border border-rim bg-surface shadow-2xl"
        onClick={(event) => event.stopPropagation()}
        role="dialog"
        aria-modal="true"
        aria-label="命令面板"
      >
        <div className="flex items-center gap-2 border-b border-rim px-3 py-2.5">
          <Search size={16} className="shrink-0 text-text-faint" />
          <input
            ref={inputRef}
            value={term}
            onChange={(event) => {
              setTerm(event.target.value)
              setCursor(0)
            }}
            onKeyDown={onKeyDown}
            placeholder="想去哪，或者搜点什么…"
            className="min-w-0 flex-1 bg-transparent text-[14px] text-text-primary outline-none placeholder:text-text-faint"
            aria-label="命令面板输入"
          />
          {term && (
            <button
              type="button"
              onClick={() => setTerm('')}
              className="shrink-0 text-text-faint hover:text-text-primary"
              aria-label="清空"
            >
              <X size={14} />
            </button>
          )}
          <kbd className="shrink-0 rounded border border-rim px-1.5 py-0.5 text-[10.5px] text-text-faint">Esc</kbd>
        </div>

        {/* 搜索挂了要单独吭声：本地页面还在，光靠空态会把「接口挂了」讲成「没搜到」 */}
        {searchFailed && trimmed.length >= 2 && (
          <p role="status" className="border-b border-rim bg-amber-50/60 px-3 py-1.5 text-[11.5px] text-amber-800">
            全文搜索没连上，下面只有页面跳转结果。稍后再试。
          </p>
        )}

        <div className="max-h-[58vh] overflow-y-auto">
          {rows.length === 0 ? (
            <div className="px-4 py-6 text-center text-[13px] text-text-muted">
              {searching ? (
                '搜索中…'
              ) : searchFailed ? (
                <>
                  搜索没连上。下面这些**页面**还是能跳的：
                  <span className="mt-1 block text-[12px] text-text-faint">换个词，或者直接去搜索页</span>
                </>
              ) : trimmed.length > 0 && trimmed.length < 2 ? (
                '再多打一个字就能全文搜索。'
              ) : (
                '没找到对得上的页面，回车去搜索页全文搜。'
              )}
            </div>
          ) : (
            <ul className="py-1">
              {rows.map((row, index) => (
                <li key={row.key}>
                  <button
                    type="button"
                    onMouseEnter={() => setCursor(index)}
                    onClick={() => choose(index)}
                    className={`flex w-full items-baseline gap-2 px-3 py-2 text-left transition-colors ${
                      index === cursor ? 'bg-indigo/10' : 'hover:bg-surface-light'
                    }`}
                  >
                    <span className="min-w-0 flex-1 truncate text-[13.5px] text-text-primary">{row.label}</span>
                    {row.hint && (
                      <span className="max-w-[52%] truncate text-[11.5px] text-text-faint">{row.hint}</span>
                    )}
                    {index === cursor && <CornerDownLeft size={12} className="shrink-0 text-text-faint" />}
                  </button>
                </li>
              ))}
            </ul>
          )}
        </div>

        <div className="flex items-center justify-between border-t border-rim px-3 py-1.5 text-[10.5px] text-text-faint">
          <span className="flex items-center gap-2">
            <span>↑↓ 选</span>
            <span>回车 去</span>
            {searching && <span className="text-ochre">搜索中…</span>}
          </span>
          {trimmed.length < 2 && recent.length > 0 && (
            <span className="flex items-center gap-1.5">
              最近：
              {recent.slice(0, 3).map((word) => (
                <button
                  key={word}
                  type="button"
                  className="text-indigo underline-offset-2 hover:underline"
                  onClick={() => setTerm(word)}
                >
                  {word}
                </button>
              ))}
            </span>
          )}
        </div>
      </div>
    </div>
  )
}
