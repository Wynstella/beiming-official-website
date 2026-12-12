/**
 * 指南中心 — 左目录 + 右侧宽卡（2026-12-04 花蝉定的 A 目录 + D 宽卡）
 *
 * 数据来自 `GET /guides/articles`（只返回当前用户可见的已发布条目）。
 * 一次取 100 条按分类成组：分页会把同一章拆到两页上，读者反而找不到顺序。
 * 搜索走接口的 `keyword`，不在本地过滤 —— 本地过滤只能命中已加载的这一页。
 *
 * 版式上跟详情页同一副骨架（左目录常驻），读者从列表点进文章不会"换了个站"。
 */
import { useEffect, useMemo, useRef, useState } from 'react'
import { BookOpen, ChevronRight, Compass, Heart, Package, Search, Server, X } from 'lucide-react'
import { TransitionLink } from '../../components/common/TransitionLink'
import { clearGuideNavTarget, readGuideNav, saveGuideNav } from '../../lib/guideNavMemory'
import { RevealOnScroll } from '../../lib/scrollMotion'
import { PageLayout } from '../../components/layout/PageLayout'
import { LoadingState } from '../../components/feedback/LoadingState'
import { EmptyState } from '../../components/feedback/EmptyState'
import { ErrorState } from '../../components/feedback/ErrorState'
import { TimeDisplay } from '../../components/data-display/TimeDisplay'
import { Seal } from '../../components/common/Seal'
import { GuideSun, GuideTide } from '../../components/guide/GuideWatermark'
import { GuideTitle } from '../../components/guide/GuideTitle'
import { type GuideMark } from '../../lib/guideTitle'
import { leadSentence } from '../../lib/leadText'
import { stripGuideMarks } from '../../lib/guideTitle'
import { useRequest } from '../../hooks/useRequest'
import { getGuides } from '../../api/modules/public'
import { describeApiError } from '../../api/errorMessages'
import { useNavigate } from 'react-router-dom'
import { ROUTES } from '../../constants/routes'
import { useAuth } from '../../hooks/useAuth'
import { GuideSubmitDrawer } from '../../components/guide/GuideSubmitDrawer'
import { MyGuidesDrawer } from '../../components/guide/MyGuidesDrawer'
import { GuideCategoryDrawer } from '../../components/guide/GuideCategoryDrawer'
import { usePageMenu } from '../../hooks/usePageMenu'
import { usePermissions } from '../../hooks/usePermissions'
import type { MenuItem } from '../../components/context-menu/StationMenu'
import { Plus, FolderPlus, Settings2, FileClock } from 'lucide-react'
import type { GuideSummary } from '../../types/domain'
import type { PageResult } from '../../types/api'

/** 指南总量在一屏之内，一次取完才能按分类成组；分页会把同一章拆到两页上。 */
const PAGE_SIZE = 100

/**
 * 每章的图标和一句说明（2026-12-09）。
 *
 * 原来章头只有一枚浅赭色大数字 + 章名，四章并排看下来分不出谁是谁；
 * 花蝉说「单调」，指的就是这个。图标按章的**性质**给（入门用罗盘、
 * 群组服用服务器、整合包用包裹、关于用一颗心），说明只说这一章解决什么问题，
 * 不复述章名。
 */
const CHAPTER_META: Record<string, { icon: typeof Compass; blurb: string }> = {
  基本信息: { icon: Compass, blurb: '进服之前先看这些：客户端、服务器地址、还有服里的规矩。' },
  原版群组服: { icon: Server, blurb: '生电服怎么玩——白名单、假人、机器坐标，以及一堆省事的工具。' },
  整合包服务器: { icon: Package, blurb: '几套整合包各自的玩法，和它们怎么轮换。' },
  关于北冥: { icon: Heart, blurb: '这个服务器是什么，以及几条想对你说的话。' },
}

/** 按分类取章图标；分类名形如「1-基本信息」，先剥掉编号前缀。 */
function chapterIcon(categoryName: string) {
  const { label } = splitCategory(categoryName)
  return CHAPTER_META[label]?.icon ?? BookOpen
}

/**
 * 顺序口径跟着文档站的文件夹走：分类按名称里的数字前缀（1-基本信息、2-原版群组服…），
 * 组内按 slug 里的文件编号（1.1、1.2、2.411…）。后端默认按更新时间排，
 * 一次批量导入后所有文章时间相同，靠它排出来的顺序是乱的。
 */
function categoryRank(name: string): number[] {
  const m = /^(\d+(?:\.\d+)*)/.exec(name.trim())
  return m ? m[1].split('.').map(Number) : [999]
}

/**
 * 显示编号：源仓库文件名是 `2.411 / 2.442 / 2.710` 这种「目录号 + 组号 + 序号」挤成一串的写法，
 * 直接 join('.') 会显示成 2.411，看不出层级。这里按 Beiming-Docs 的目录树还原成多级编号：
 *   2.4-玩家指南   → 2.4.1 ~ 2.4.10
 *   2.440-子服     → 2.44.1、2.44.2
 *   2.450-mod教程  → 2.45.1 ~ 2.45.6
 *   2.460-插件介绍 → 2.46.1、2.46.2
 *   2.710-服务器列表不亮 → 2.7.10
 * 其余章节（1.x / 3.x / 4.x）本来就是规整层级编号，不覆盖。
 */
const ARTICLE_RANK_OVERRIDE: Record<string, number[]> = {
  'guide-vanilla-2-411-coding-allitems': [2, 4, 1],
  'guide-vanilla-2-412-logistics': [2, 4, 2],
  'guide-vanilla-2-413-pearl-cannon': [2, 4, 3],
  'guide-vanilla-2-414-void-exchange': [2, 4, 4],
  'guide-vanilla-2-415-fake-peace': [2, 4, 5],
  'guide-vanilla-2-416-project-plan': [2, 4, 6],
  'guide-vanilla-2-417-machine-coords': [2, 4, 7],
  'guide-vanilla-2-421-tiangong': [2, 4, 8],
  'guide-vanilla-2-431-bot-manage': [2, 4, 9],
  'guide-vanilla-2-432-whitelist-detail': [2, 4, 10],
  'guide-vanilla-2-441-subservers': [2, 44, 1],
  'guide-vanilla-2-442-switch-server': [2, 44, 2],
  'guide-vanilla-2-451-hotkeys': [2, 45, 1],
  'guide-vanilla-2-453-minihud': [2, 45, 2],
  'guide-vanilla-2-454-tweakeroo': [2, 45, 3],
  'guide-vanilla-2-455-litematica': [2, 45, 4],
  'guide-vanilla-2-456-carpet': [2, 45, 5],
  'guide-vanilla-2-452-mods': [2, 45, 6],
  'guide-vanilla-2-461-mcdr-plugin': [2, 46, 1],
  'guide-vanilla-2-462-datapack': [2, 46, 2],
  'guide-vanilla-2-710-cant-connect': [2, 7, 10],
}

function articleRank(slug: string): number[] {
  const override = ARTICLE_RANK_OVERRIDE[slug]
  if (override) return override
  // slug 形如 guide-vanilla-2-411-coding-allitems，取其中最长的一段数字串
  const m = /-(\d+-\d+(?:-\d+)?)(?:-|$)/.exec(slug)
  return m ? m[1].split('-').map(Number) : [999]
}

/** 二级组的显示名，key 是编号第二段（2.4 / 2.44 / 2.45 / 2.46）。 */
const SUBFOLDER_LABELS: Record<number, string> = {
  4: '玩家指南',
  44: '子服',
  45: 'mod教程',
  46: '插件介绍',
}

/** 目录树：单独一篇，或挂在某个二级编号下的文件夹。 */
type TreeLeaf = { item: GuideSummary; rank: number[] }
type TreeNode =
  | { kind: 'article'; item: GuideSummary; rank: number[] }
  | { kind: 'folder'; seg: number; label: string; items: TreeLeaf[] }

/** 把一章的条目整理成「篇 / 组」两层：编号三段且第二段有名字的归进组，其余按单篇放。 */
function buildChapterTree(items: GuideSummary[]): TreeNode[] {
  const nodes: TreeNode[] = []
  for (const item of items) {
    const rank = articleRank(item.slug)
    const seg = rank.length >= 3 ? rank[1] : undefined
    const label = seg === undefined ? undefined : SUBFOLDER_LABELS[seg]
    if (seg !== undefined && label) {
      const last = nodes[nodes.length - 1]
      if (last && last.kind === 'folder' && last.seg === seg) last.items.push({ item, rank })
      else nodes.push({ kind: 'folder', seg, label, items: [{ item, rank }] })
    } else {
      nodes.push({ kind: 'article', item, rank })
    }
  }
  const head = (n: TreeNode) => (n.kind === 'folder' ? n.items[0].rank : n.rank)
  return nodes.sort((a, b) => compareRank(head(a), head(b)))
}

/** 正文渲染用：把树压成一串行，组标题插在组内第一篇之前。 */
type ChapterRow =
  | { kind: 'folder'; seg: number; label: string; count: number }
  | { kind: 'article'; item: GuideSummary; rank: number[] }

function chapterRows(items: GuideSummary[]): ChapterRow[] {
  const rows: ChapterRow[] = []
  for (const node of buildChapterTree(items)) {
    if (node.kind === 'folder') {
      rows.push({ kind: 'folder', seg: node.seg, label: node.label, count: node.items.length })
      for (const leaf of node.items) rows.push({ kind: 'article', item: leaf.item, rank: leaf.rank })
    } else {
      rows.push({ kind: 'article', item: node.item, rank: node.rank })
    }
  }
  return rows
}

function compareRank(a: number[], b: number[]): number {
  for (let i = 0; i < Math.max(a.length, b.length); i += 1) {
    const x = a[i] ?? -1
    const y = b[i] ?? -1
    if (x !== y) return x - y
  }
  return 0
}

/** 分类名保持后端原文（「1-基本信息」）——数字表达章节顺序，去掉反而是信息损失。 */
function categoryLabel(name: string): string {
  return name
}

/**
 * 章节头用「大号章号 + 名称」两段排：37 篇平铺时，读者需要一个能抓住的锚点，
 * 光靠橙色小标题不够。数字从名称里拆出来单独放大，文字部分去掉 `1-` 前缀，
 * 信息一点没少（`1-基本信息` = 章号 1 + 名称「基本信息」）。
 */
function splitCategory(name: string): { no: string; label: string } {
  const m = /^(\d+(?:\.\d+)*)\s*[-－·]?\s*(.*)$/.exec(name.trim())
  if (!m) return { no: '', label: name }
  return { no: m[1], label: m[2] || name }
}

/** 每章一个图标：条目标题自带的 emoji 优先，没有的按所属章补，保证一列下来图标齐整。 */

/**
 * 按文章内容给图标（2026-12-04 花蝉定：A 为主、C 为辅）。
 * 章节图标是一整章一个样，七条并排就是七个同样的图；这里改成按标题里的
 * 动作词挑，下载、规则、备份、找人各认各的。
 */
function markForTitle(title: string): GuideMark {
  const t = stripGuideMarks(title)
  // 顺序 = 先具体后笼统。新加的词必须排在它会被更笼统的规则抢走的位置前面，
  // 例如「编码全物品简单使用守则」要落到 boxes 而不是被「守则→ban」拿走。
  if (/备份|回滚|存档/.test(t)) return 'archive'
  if (/全物品|仓库|备货|后勤|物资|交易/.test(t)) return 'boxes'
  if (/快捷键/.test(t)) return 'keyboard'
  if (/计划书|清单|填写参考/.test(t)) return 'clipboard'
  if (/审核|白名单|申请流程/.test(t)) return 'shield'
  if (/插件|MCDR/.test(t)) return 'plug'
  if (/珍珠炮|炮/.test(t)) return 'crosshair'
  if (/天工谱|谱/.test(t)) return 'scroll'
  if (/庄园/.test(t)) return 'landmark'
  if (/友情提示/.test(t)) return 'heart'
  if (/进不去|怎么办|连不上/.test(t)) return 'help'
  if (/轮换|切换/.test(t)) return 'refresh'
  if (/注册|登录/.test(t)) return 'login'
  if (/数据包/.test(t)) return 'blocks'
  if (/坐标/.test(t)) return 'map'
  if (/投影|建筑|建造/.test(t)) return 'blocks'
  if (/假人|人员|成员|管理/.test(t)) return 'users'
  // Java 必须排在「客户端」前面：「Java 发行版对比及 Minecraft 客户端适用性」
  // 含「客户端」，排在后面会被判成 download（2026-12-09 实测踩到）。
  if (/Java|JVM/.test(t)) return 'coffee'
  if (/下载/.test(t) && /加速|多线程|速度/.test(t)) return 'zap'
  if (/下载|客户端/.test(t)) return 'download'
  if (/规则|准则|服规|守则|禁止/.test(t)) return 'ban'
  // 「群组」不能进这里：「终焉决斗北冥群组服游玩指南」会被判成地图钉，
  // 它是服务器不是地址（2026-12-09 实测踩到）。群组服走下面的 server。
  if (/地址|连接|入群/.test(t)) return 'pin'
  if (/整合包|模组/.test(t)) return 'package'
  if (/服务器|群组服/.test(t)) return 'server'
  if (/关于我们|关于/.test(t)) return 'compass'
  if (/教程|指南|说明/.test(t)) return 'book'
  return 'info'
}

interface Group {
  name: string
  items: GuideSummary[]
}

export function GuideListPage() {
  const [draft, setDraft] = useState('')
  const [keyword, setKeyword] = useState('')
  const [active, setActive] = useState<string>('')
  /** 左栏展开的章与组：从详情页返回时接着上次的展开态。 */
  const [expanded, setExpanded] = useState<Set<string>>(
    () => new Set(readGuideNav()?.expanded ?? []),
  )
  /** 返回时要滚到的那一篇；滚完置空，免得数据刷新又跳一次。 */
  const [restoreId, setRestoreId] = useState<string | null>(
    () => readGuideNav()?.guideId ?? null,
  )
  const { data, loading, error, run } = useRequest<PageResult<GuideSummary>>()
  const sectionRefs = useRef(new Map<string, HTMLElement>())
  const searchRef = useRef<HTMLInputElement>(null)
  const { user } = useAuth()
  /** 投稿抽屉：登录用户都能写，审核仍然在管理员那侧 */
  const [submitOpen, setSubmitOpen] = useState(false)
  const [submitNotice, setSubmitNotice] = useState('')
  /** 右键「新建章节」用的小抽屉 */
  const [categoryOpen, setCategoryOpen] = useState(false)
  /**
   * 「我的投稿」抽屉。入口之前是缺的：稿子存下来就再也找不回来，
   * 被打回也只能干等通知，改不了。
   */
  const [myOpen, setMyOpen] = useState(false)
  const { canAccessAdmin } = usePermissions()
  const navigate = useNavigate()

  /**
   * 右键空白处的动作。和标题栏那两个按钮共用一份定义 —— 菜单项只在这里写一次，
   * 别处要加入口就复用数组，不会出现「右键有、按钮没有」。
   */
  const pageMenu: MenuItem[] = user
    ? [
        {
          kind: 'item',
          label: '新建指南',
          icon: <Plus size={13} />,
          onSelect: () => {
            setSubmitNotice('')
            setSubmitOpen(true)
          },
        },
        {
          kind: 'item',
          label: '我的投稿',
          icon: <FileClock size={13} />,
          onSelect: () => {
            setSubmitNotice('')
            setMyOpen(true)
          },
        },
        ...(canAccessAdmin
          ? ([
              {
                kind: 'item',
                label: '新建章节',
                icon: <FolderPlus size={13} />,
                onSelect: () => setCategoryOpen(true),
              },
              {
                kind: 'item',
                label: '管理章节与文章',
                icon: <Settings2 size={13} />,
                onSelect: () => navigate(ROUTES.ADMIN_GUIDES),
              },
            ] as MenuItem[])
          : []),
      ]
    : []
  usePageMenu(pageMenu)

  useEffect(() => {
    run(() => getGuides({ page: 1, pageSize: PAGE_SIZE, keyword: keyword || undefined }))
  }, [run, keyword])

  /** 按分类归拢，分类之间按编号排，组内按文件编号排；置顶条目浮到组首。 */
  const groups = useMemo<Group[]>(() => {
    const items = data?.items ?? []
    const map = new Map<string, GuideSummary[]>()
    for (const item of items) {
      const key = item.category || '未分类'
      const list = map.get(key)
      if (list) list.push(item)
      else map.set(key, [item])
    }
    return [...map.entries()]
      .sort((a, b) => compareRank(categoryRank(a[0]), categoryRank(b[0])))
      .map(([name, list]) => ({
        name,
        items: [...list].sort((a, b) => {
          if (Boolean(a.pinned) !== Boolean(b.pinned)) return a.pinned ? -1 : 1
          return compareRank(articleRank(a.slug), articleRank(b.slug))
        }),
      }))
  }, [data])

  /**
   * 从详情页返回：数据到齐后滚回刚才点的那篇。
   * 等 80ms 是因为左栏刚展开、行高还在变，立刻滚会差几像素。
   */
  useEffect(() => {
    if (!restoreId || loading || !data) return
    const el = document.querySelector<HTMLElement>(`[data-guide-row="${restoreId}"]`)
    if (!el) {
      setRestoreId(null)
      return
    }
    const timer = window.setTimeout(() => {
      // `instant` 不能省：index.css 里 `html { scroll-behavior: smooth }`，
      // 裸调会被拦成一段平滑滚动，看着像页面自己往下溜。
      el.scrollIntoView({ block: 'center', behavior: 'instant' as ScrollBehavior })
      setRestoreId(null)
      clearGuideNavTarget()
    }, 120)
    return () => window.clearTimeout(timer)
  }, [restoreId, loading, data])

  /**
   * 目录高亮：滚到哪一章就点亮哪一章。
   * 用 IntersectionObserver 而不是 scroll 事件 —— scroll 每次都要重算全部章节位置，
   * 22 篇的章节流下会掉帧。rootMargin 把判定线压到视口上部，感觉才跟得上。
   */
  useEffect(() => {
    if (groups.length === 0) return
    if (typeof IntersectionObserver === 'undefined') return
    setActive((current) => current || groups[0].name)

    const observer = new IntersectionObserver(
      (entries) => {
        const visible = entries
          .filter((entry) => entry.isIntersecting)
          .sort((a, b) => a.boundingClientRect.top - b.boundingClientRect.top)
        if (visible[0]) {
          const name = visible[0].target.getAttribute('data-group')
          if (name) setActive(name)
        }
      },
      { rootMargin: '-96px 0px -66% 0px', threshold: 0 },
    )

    for (const node of sectionRefs.current.values()) observer.observe(node)
    return () => observer.disconnect()
  }, [groups])

  const total = data?.total ?? 0

  const toggleChapter = (name: string) => {
    setExpanded((prev) => {
      const next = new Set(prev)
      if (next.has(name)) next.delete(name)
      else next.add(name)
      return next
    })
  }

  /** 离开列表页前记一笔：展开到哪、点的是哪篇。 */
  const rememberNav = (guideId: string) => {
    saveGuideNav({ expanded: [...expanded], guideId })
  }

  const jumpTo = (name: string) => {
    setActive(name)
    sectionRefs.current.get(name)?.scrollIntoView({ behavior: 'smooth', block: 'start' })
  }

  const resetSearch = () => {
    setDraft('')
    setKeyword('')
  }

  return (
    <PageLayout variant="public">
      <div className="relative">
        <GuideSun />

        <div className="relative">
          <div className="mb-2 flex flex-wrap items-start justify-between gap-4">
            <h1 className="flex items-center gap-2 font-display text-2xl text-indigo">
              <Seal text="指" />
              指南中心
            </h1>
            <div className="flex items-center gap-3">
              {!loading && !error && (
                <span className="mt-2 text-xs text-text-muted">共 {total} 篇</span>
              )}
              {user && (
                <button
                  type="button"
                  className="mt-2 rounded-sm border border-rim px-2.5 py-1 text-[12px] text-text-secondary transition-colors hover:border-indigo hover:text-indigo"
                  onClick={() => {
                    setSubmitNotice('')
                    setMyOpen(true)
                  }}
                >
                  我的投稿
                </button>
              )}
              {user && (
                <button
                  type="button"
                  className="mt-2 rounded-sm border border-rim px-2.5 py-1 text-[12px] text-text-secondary transition-colors hover:border-indigo hover:text-indigo"
                  onClick={() => {
                    setSubmitNotice('')
                    setSubmitOpen(true)
                  }}
                >
                  写指南
                </button>
              )}
            </div>
          </div>
          {/* 同上：粗墨痕换 1px 结构线，别让装饰比标题还重 */}
          <div className="mb-5 h-px w-full bg-[color:var(--guide-rule)]" />
        </div>

        <form
          role="search"
          className="relative mb-6 flex flex-wrap items-center gap-2"
          onSubmit={(event) => {
            event.preventDefault()
            setKeyword(draft.trim())
          }}
        >
          {/* 放大镜和清除按钮都自己做：浏览器的原生件不吃主题色，深色底上是一块突兀的浅灰 */}
          <div className="relative w-full sm:w-80">
            <Search
              size={13}
              aria-hidden="true"
              className="pointer-events-none absolute left-2.5 top-1/2 -translate-y-1/2 text-text-muted"
            />
            <input
              ref={searchRef}
              type="search"
              value={draft}
              onChange={(event) => setDraft(event.target.value)}
              placeholder="搜索标题、正文或标签"
              aria-label="搜索指南"
              className="guide-search w-full border border-rim bg-transparent py-1.5 pl-8 pr-8 text-sm text-text-primary outline-none placeholder:text-text-muted focus:border-indigo"
            />
            {draft && (
              <button
                type="button"
                aria-label="清空搜索框"
                onClick={() => {
                  resetSearch()
                  searchRef.current?.focus()
                }}
                className="absolute right-1.5 top-1/2 -translate-y-1/2 p-1 text-text-muted transition-colors hover:text-ochre"
              >
                <X size={12} />
              </button>
            )}
          </div>
          <button type="submit" className="btn-ink flex items-center gap-1 px-3 py-1.5 text-xs">
            <Search size={13} />
            搜索
          </button>
          {keyword && (
            <button
              type="button"
              onClick={resetSearch}
              className="text-xs text-ochre hover:text-indigo"
            >
              清除
            </button>
          )}
        </form>

        {/* 海面：夹在标题区和正文之间，纯装饰带，不参与布局高度以外的任何事 */}
        <GuideTide className="-mt-3 mb-7" />

        {loading && <LoadingState />}

        {!loading && error && (
          <ErrorState
            message={
              error.code < 0
                ? '网络异常，请检查连接后重试'
                : describeApiError(error.code, error.message)
            }
            onRetry={() =>
              run(() => getGuides({ page: 1, pageSize: PAGE_SIZE, keyword: keyword || undefined }))
            }
          />
        )}

        {!loading && !error && groups.length === 0 && (
          <EmptyState
            title={keyword ? '没有匹配的指南' : '还没有公开指南'}
            text={
              keyword
                ? `没有找到和「${keyword}」相关的条目，换个词试试，或者清除搜索查看全部。`
                : '安装、开服、指令与规则文档发布后会出现在这里。'
            }
            action={
              keyword ? (
                <button onClick={resetSearch} className="btn-ink-ghost px-3 py-1 text-xs">
                  清除搜索
                </button>
              ) : null
            }
          />
        )}

        {!loading && !error && groups.length > 0 && (
          <div className="relative grid gap-8 lg:grid-cols-[260px_minmax(0,1fr)] lg:gap-10">
            {/* 左：全书目录 */}
            <nav aria-label="指南目录" className="hidden lg:block">
              <div className="sticky top-24 max-h-[calc(100vh-7rem)] overflow-y-auto pr-1">
                <p className="mb-3 text-[10px] tracking-[0.18em] text-text-muted">全 书 目 录</p>
                <ul className="space-y-1">
                  {groups.map((group) => {
                    const on = group.name === active
                    const isOpen = expanded.has(group.name)
                    return (
                      <li key={group.name}>
                        <button
                          type="button"
                          onClick={() => {
                            toggleChapter(group.name)
                            jumpTo(group.name)
                          }}
                          aria-expanded={isOpen}
                          aria-current={on ? 'true' : undefined}
                          className={`flex w-full items-center gap-1.5 border-l-2 py-2 pl-2 pr-2 text-left text-[16px] font-medium transition-colors ${
                            on
                              ? 'border-ochre bg-gradient-to-r from-ochre/10 to-transparent text-ochre'
                              : 'border-transparent text-text-secondary hover:text-text-primary'
                          }`}
                        >
                          <ChevronRight
                            aria-hidden="true"
                            className={`h-3.5 w-3.5 shrink-0 transition-transform duration-200 ${isOpen ? 'rotate-90' : ''}`}
                          />
                          {/* 2026-12-09：目录里也认得出是哪一章，不用读字。 */}
                          {(() => {
                            const Icon = chapterIcon(group.name)
                            return <Icon aria-hidden="true" className="h-3.5 w-3.5 shrink-0" strokeWidth={1.8} />
                          })()}
                          <span className="flex-1 truncate">{categoryLabel(group.name)}</span>
                          <span className="shrink-0 text-[10px] tabular-nums text-text-muted">
                            {group.items.length}
                          </span>
                        </button>
                        {isOpen && (
                          <ul className="mb-1 ml-[7px] space-y-0.5 border-l border-[color:var(--guide-rule)] pl-2.5">
                            {buildChapterTree(group.items).map((node) => {
                              if (node.kind === 'folder') {
                                const fkey = `${group.name}:${node.seg}`
                                const fOpen = expanded.has(fkey)
                                return (
                                  <li key={fkey}>
                                    <button
                                      type="button"
                                      onClick={() => toggleChapter(fkey)}
                                      aria-expanded={fOpen}
                                      className="flex w-full items-center gap-1 py-1.5 text-left text-[15px] font-medium text-text-secondary transition-colors hover:text-text-primary"
                                    >
                                      <ChevronRight
                                        aria-hidden="true"
                                        className={`h-3 w-3 shrink-0 text-ochre/70 transition-transform duration-200 ${fOpen ? 'rotate-90' : ''}`}
                                      />
                                      <span className="shrink-0 text-[11px] tabular-nums text-ochre/80">
                                        2.{node.seg}
                                      </span>
                                      <span className="flex-1 truncate">{node.label}</span>
                                      <span className="shrink-0 text-[10px] tabular-nums text-text-muted">
                                        {node.items.length}
                                      </span>
                                    </button>
                                    {fOpen && (
                                      <ul className="mb-1 ml-2 space-y-px border-l border-[color:var(--guide-rule)] pl-2.5">
                                        {node.items.map(({ item, rank }) => (
                                          <li key={item.guideId}>
                                            <TransitionLink
                                              to={ROUTES.GUIDE_DETAIL.replace(':id', item.guideId)}
                                              state={{ title: item.title }}
                                              onNavigate={() => rememberNav(item.guideId)}
                                              className="flex items-baseline gap-1.5 py-1.5 text-[13.5px] leading-snug text-text-secondary transition-colors hover:text-indigo"
                                            >
                                              <span className="shrink-0 text-[10px] tabular-nums text-text-muted">
                                                {rank.join('.')}
                                              </span>
                                              <span className="line-clamp-2">{stripGuideMarks(item.title)}</span>
                                            </TransitionLink>
                                          </li>
                                        ))}
                                      </ul>
                                    )}
                                  </li>
                                )
                              }
                              return (
                                <li key={node.item.guideId}>
                                  <TransitionLink
                                    to={ROUTES.GUIDE_DETAIL.replace(':id', node.item.guideId)}
                                    state={{ title: node.item.title }}
                                    onNavigate={() => rememberNav(node.item.guideId)}
                                    className="flex items-baseline gap-1.5 py-2 text-[15px] leading-snug text-text-secondary transition-colors hover:text-indigo"
                                  >
                                    <span className="shrink-0 text-[11px] tabular-nums text-text-muted">
                                      {node.rank.join('.')}
                                    </span>
                                    <span className="line-clamp-2">{stripGuideMarks(node.item.title)}</span>
                                  </TransitionLink>
                                </li>
                              )
                            })}
                          </ul>
                        )}
                      </li>
                    )
                  })}
                </ul>
              </div>
            </nav>

            {/* 右：宽卡，一章一段。2026-12-09 起每章自带一张纸面卡（panel-ink）：
                页面底色是更深的宣纸，正文落在这张纸上，才有「底 / 面」层次；
                章与章之间留 32px，翻章时视线有停顿。 */}
            <div className="min-w-0 space-y-8">
              {groups.map((group) => {
                const { no, label } = splitCategory(group.name)
                return (
                <section
                  key={group.name}
                  id={`category-${group.name}`}
                  data-group={group.name}
                  ref={(node) => {
                    if (node) sectionRefs.current.set(group.name, node)
                    else sectionRefs.current.delete(group.name)
                  }}
                  className="panel-ink overflow-hidden scroll-mt-24 px-5 py-6 sm:px-7"
                >
                  {/* 章节头：图标块 + 章名 + 一句说明。
                      2026-12-09 花蝉说指南「单调」——原来只有一枚浅赭色大数字，
                      四章并排看下来没有辨识度；补一枚章节图标和一句它是干什么的。
                      章与章之间拉到 56px，翻章时视线有停顿。 */}
                  <div className="-mx-5 -mt-6 mb-5 flex items-start gap-3.5 border-b border-[color:var(--guide-rule)] bg-ochre/[0.055] px-5 py-4 sm:-mx-7 sm:px-7">
                    {(() => {
                      const Icon = chapterIcon(group.name)
                      return (
                        <span
                          aria-hidden="true"
                          className="flex h-11 w-11 shrink-0 items-center justify-center rounded-lg bg-ochre/[0.09] text-ochre"
                        >
                          <Icon size={20} strokeWidth={1.6} />
                        </span>
                      )
                    })()}
                    <div className="min-w-0 flex-1">
                      <div className="flex flex-wrap items-baseline gap-2.5">
                        {no && (
                          <span aria-hidden="true" className="font-display text-[12px] tabular-nums text-ochre/50">
                            {no}
                          </span>
                        )}
                        <h2 className="font-display text-[22px] leading-tight text-text-primary">{label}</h2>
                        <span className="text-[11px] tabular-nums text-text-muted">{group.items.length} 篇</span>
                      </div>
                      {CHAPTER_META[label]?.blurb && (
                        <p className="mt-1 text-[12px] leading-relaxed text-text-secondary">
                          {CHAPTER_META[label].blurb}
                        </p>
                      )}
                    </div>
                  </div>
                  <div>
                    {chapterRows(group.items).map((row, rowIndex) => {
                      if (row.kind === 'folder') {
                        return (
                          <p
                            key={`folder-${row.seg}`}
                            className="mt-7 mb-1 flex items-baseline gap-2 pl-[5.625rem] text-[12px] font-medium tracking-[0.1em] text-ochre/80"
                          >
                            <span className="tabular-nums">2.{row.seg}</span>
                            <span>{row.label}</span>
                            <span className="text-[10px] tracking-normal text-text-muted">
                              {row.count} 篇
                            </span>
                          </p>
                        )
                      }
                      const g = row.item
                      // 编号取自编号表（1.1 / 2.4.1 / 2.44.1 …）：条目前面有一个固定宽度的坐标，
                      // 眼睛才有地方落，不至于顺着一列同构的标题往下滑。
                      const num = row.rank[0] === 999 ? '' : row.rank.join('.')
                      // C 只作用在每章第一条：整章都做成大卡反而没了主线
                      const isLead = rowIndex === 0
                      return (
                      // 同排错开 60ms：整列一起淡入会像「整页闪了一下」，错开才读得出是逐条进来。
                      // 长列表只对前 6 条给延迟，再往后延迟叠起来会让人等。
                      <RevealOnScroll key={g.guideId} delay={(rowIndex % 6) * 60}>
                      <TransitionLink
                        to={ROUTES.GUIDE_DETAIL.replace(':id', g.guideId)}
                        state={{ title: g.title }}
                        onNavigate={() => rememberNav(g.guideId)}
                        className={`group block min-h-[5.75rem] border-b border-[color:var(--guide-rule)] px-1 py-4 transition-colors hover:bg-ink/[0.03] ${
                          isLead ? 'border-t-0' : ''
                        }`}
                      >
                        <div
                          data-guide-row={g.guideId}
                          className="flex max-w-[44rem] items-baseline justify-between gap-4"
                        >
                          <div className="flex min-w-0 items-center gap-3">
                            {num && (
                              <span
                                aria-hidden="true"
                                className="w-10 shrink-0 whitespace-nowrap text-[10px] tabular-nums text-text-muted"
                              >
                                {num}
                              </span>
                            )}
                            {/* 共享元素：这个标题会原地放大成详情页标题。名字带 guideId，一次只匹配被点的那条。 */}
                            <GuideTitle
                              raw={g.title}
                              fallbackMark={markForTitle(g.title)}
                              iconBox
                              style={{ viewTransitionName: `guide-title-${g.guideId}` }}
                              className={`${isLead ? 'text-[19px] font-semibold leading-snug' : 'text-[15px] leading-snug'} text-text-primary transition-colors group-hover:text-indigo`}
                            />
                          </div>
                          <div className="flex shrink-0 items-baseline gap-2">
                            {g.pinned && (
                              <span className="border border-ochre/50 px-1.5 py-0.5 text-[10px] text-ochre">
                                置顶
                              </span>
                            )}
                            {/* 日期挪到标题同一行：单独一行会让每条多出一行灰字，
                                三十几条叠起来就是一片灰，看不出条目边界。 */}
                            <span className="hidden text-[10px] tabular-nums text-text-muted sm:inline">
                              <TimeDisplay iso={g.updatedAt} />
                            </span>
                          </div>
                        </div>
                        {g.summary && (
                          <p className={`${isLead ? 'mt-2 text-[13px]' : 'mt-1.5 text-xs'} max-w-[44rem] leading-relaxed text-text-secondary ${num ? 'pl-[5.625rem]' : ''}`}>
                            {leadSentence(g.summary)}
                          </p>
                        )}
                        <div className={`mt-1.5 flex max-w-[44rem] flex-wrap items-center gap-2 text-[10px] text-text-muted ${num ? 'pl-[5.625rem]' : ''}`}>
                          <span className="sm:hidden">
                            <TimeDisplay iso={g.updatedAt} />
                          </span>
                          {g.tags?.slice(0, 3).map((tag) => (
                            <span key={tag} className="border border-[color:var(--guide-rule)] px-1.5 py-0.5">
                              {tag}
                            </span>
                          ))}
                          {g.degraded && <span className="text-ochre">内容可能已过时</span>}
                        </div>
                      </TransitionLink>
                      </RevealOnScroll>
                      )
                    })}
                  </div>
                </section>
                )
              })}
            </div>
          </div>
        )}
      </div>
      {submitNotice && (
        <div className="mx-auto mt-6 max-w-3xl rounded-sm border border-jade/40 bg-jade/5 px-3 py-2 text-[12.5px] text-jade">
          {submitNotice}
        </div>
      )}

      {categoryOpen && (
        <GuideCategoryDrawer
          onClose={() => setCategoryOpen(false)}
          onDone={(message) => {
            setCategoryOpen(false)
            setSubmitNotice(message)
            void run(() => getGuides({ page: 1, pageSize: PAGE_SIZE, keyword: keyword || undefined }))
          }}
        />
      )}

      {myOpen && (
        <MyGuidesDrawer
          onClose={() => setMyOpen(false)}
          onNotice={(message) => {
            setMyOpen(false)
            setSubmitNotice(message)
          }}
        />
      )}

      {submitOpen && (
        <GuideSubmitDrawer
          onClose={() => setSubmitOpen(false)}
          onDone={(message) => {
            setSubmitOpen(false)
            setSubmitNotice(message)
          }}
        />
      )}
    </PageLayout>
  )
}
