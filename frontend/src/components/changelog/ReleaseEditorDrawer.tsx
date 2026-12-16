/**
 * 更新日志编辑抽屉 —— 新建和修改共用。
 *
 * 用抽屉而不是新页面：字段虽比公告多（多了版本、类型、分组树），但仍然是
 * 「在一张纸上写完就关」，跳页面会丢掉列表的滚动位置和筛选状态。
 *
 * 两处刻意加的结构约束：
 *   组最多 3 组、每组最多 10 条。不是拍脑袋限额 —— 再多就不是「一次更新说明」
 *   了，是要认真排版的发版通告，那种东西该在后台慢慢写。
 *
 * 校验顺序按后端来的，先拦格式、再拦结构、最后拦审计理由。
 */
import { useMemo, useRef, useState } from 'react'
import { SideDrawer } from '../common/SideDrawer'
import { MarkdownToolbar } from '../content/MarkdownToolbar'
import { Prose } from '../content/Prose'
import {
  isValidSlug,
  type AdminChangelogRelease,
  type ChangelogGroup,
  type ChangelogGroupType,
  type ChangelogImpact,
  type ChangelogReleaseType,
  type ChangelogVisibility,
} from '../../api/modules/changelogAdmin'

export interface ReleaseEditorPayload {
  slug: string
  versionName: string
  title: string
  summary?: string
  body?: string
  type: ChangelogReleaseType
  impactLevel: ChangelogImpact
  visibility: ChangelogVisibility
  groups: ChangelogGroup[]
  reason: string
  securityPublicSummary?: string
}

interface Props {
  onClose: () => void
  onSubmit: (payload: ReleaseEditorPayload) => void
  busy?: boolean
  error?: string | null
  /** 有值是编辑，没值是新建 */
  initial?: AdminChangelogRelease
}

const TYPE_OPTIONS: Array<{ value: ChangelogReleaseType; label: string }> = [
  { value: 'SERVER_VERSION', label: '服务端版本' },
  { value: 'PLUGIN_CHANGE', label: '插件变动' },
  { value: 'RULE_CHANGE', label: '规则变动' },
  { value: 'RESOURCE_PACK', label: '资源包' },
  { value: 'MAP_UPDATE', label: '地图更新' },
  { value: 'MAINTENANCE', label: '维护' },
  { value: 'SECURITY', label: '安全修复' },
  { value: 'OTHER', label: '其他' },
]

const GROUP_OPTIONS: Array<{ value: ChangelogGroupType; label: string }> = [
  { value: 'ADDED', label: '新增' },
  { value: 'CHANGED', label: '调整' },
  { value: 'FIXED', label: '修复' },
  { value: 'PERFORMANCE', label: '性能' },
  { value: 'REMOVED', label: '移除' },
  { value: 'DEPRECATED', label: '即将弃用' },
  { value: 'SECURITY', label: '安全' },
  { value: 'KNOWN_ISSUE', label: '已知问题' },
]

const IMPACT_OPTIONS: Array<{ value: ChangelogImpact; label: string }> = [
  { value: 'LOW', label: '轻微' },
  { value: 'MEDIUM', label: '一般' },
  { value: 'HIGH', label: '重要' },
  { value: 'CRITICAL', label: '紧急' },
]

const VISIBILITY_OPTIONS: Array<{ value: ChangelogVisibility; label: string }> = [
  { value: 'PUBLIC', label: '公开' },
  { value: 'MEMBER_ONLY', label: '仅成员' },
  { value: 'STAFF_ONLY', label: '仅管理' },
]

function GroupHeading({ text, hint }: { text: string; hint?: string }) {
  return (
    <div className="flex items-baseline gap-2 border-b border-rim/50 pb-1">
      <span className="font-display text-[12.5px] tracking-[0.18em] text-indigo/80">{text}</span>
      {hint ? <span className="text-[11px] text-text-muted">{hint}</span> : null}
    </div>
  )
}

const MAX_GROUPS = 3
const MAX_ITEMS_PER_GROUP = 10

type DraftItem = { title: string; description: string }
type DraftGroup = { type: ChangelogGroupType; items: DraftItem[] }

function emptyGroup(): DraftGroup {
  return { type: 'ADDED', items: [{ title: '', description: '' }] }
}

function fromInitial(initial?: AdminChangelogRelease): DraftGroup[] {
  if (!initial?.groups?.length) return [emptyGroup()]
  return initial.groups.map((group) => ({
    type: group.type,
    items: group.items?.length
      ? group.items.map((item) => ({ title: item.title ?? '', description: item.description ?? '' }))
      : [{ title: '', description: '' }],
  }))
}

export function ReleaseEditorDrawer({ onClose, onSubmit, busy = false, error, initial }: Props) {
  const editing = Boolean(initial)

  const [slug, setSlug] = useState(initial?.slug ?? '')
  const [versionName, setVersionName] = useState(initial?.versionName ?? '')
  const [title, setTitle] = useState(initial?.title ?? '')
  const [summary, setSummary] = useState(initial?.summary ?? '')
  const [body, setBody] = useState(initial?.body ?? '')
  const releaseBodyRef = useRef<HTMLTextAreaElement | null>(null)
  const [type, setType] = useState<ChangelogReleaseType>(initial?.type ?? 'SERVER_VERSION')
  const [impactLevel, setImpactLevel] = useState<ChangelogImpact>(initial?.impactLevel ?? 'MEDIUM')
  const [visibility, setVisibility] = useState<ChangelogVisibility>(initial?.visibility ?? 'PUBLIC')
  const [securitySummary, setSecuritySummary] = useState(initial?.securityPublicSummary ?? '')
  const [groups, setGroups] = useState<DraftGroup[]>(() => fromInitial(initial))
  const [reason, setReason] = useState('')
  const [localError, setLocalError] = useState<string | null>(null)

  const message = localError ?? error ?? null

  const filledGroupCount = useMemo(
    () => groups.filter((group) => group.items.some((item) => item.title.trim())).length,
    [groups],
  )

  function patchGroup(index: number, patch: Partial<DraftGroup>) {
    setGroups((prev) => prev.map((group, i) => (i === index ? { ...group, ...patch } : group)))
  }

  function patchItem(groupIndex: number, itemIndex: number, patch: Partial<DraftItem>) {
    setGroups((prev) =>
      prev.map((group, gi) =>
        gi !== groupIndex
          ? group
          : { ...group, items: group.items.map((item, ii) => (ii === itemIndex ? { ...item, ...patch } : item)) },
      ),
    )
  }

  function addGroup() {
    if (groups.length >= MAX_GROUPS) return
    setGroups((prev) => [...prev, emptyGroup()])
  }

  function removeGroup(index: number) {
    if (groups.length <= 1) return
    setGroups((prev) => prev.filter((_, i) => i !== index))
  }

  function addItem(groupIndex: number) {
    setGroups((prev) =>
      prev.map((group, gi) =>
        gi !== groupIndex || group.items.length >= MAX_ITEMS_PER_GROUP
          ? group
          : { ...group, items: [...group.items, { title: '', description: '' }] },
      ),
    )
  }

  function removeItem(groupIndex: number, itemIndex: number) {
    setGroups((prev) =>
      prev.map((group, gi) =>
        gi !== groupIndex || group.items.length <= 1
          ? group
          : { ...group, items: group.items.filter((_, ii) => ii !== itemIndex) },
      ),
    )
  }

  function handleSubmit() {
    // 顺序照后端来：格式 → 结构 → 审计理由
    if (!slug.trim()) {
      setLocalError('slug 不能空，它是这条发布的网址标识')
      return
    }
    if (!isValidSlug(slug.trim())) {
      setLocalError('slug 只用小写字母、数字和连字符，比如 v1-8-0')
      return
    }
    if (!title.trim()) {
      setLocalError('版本标题不能空')
      return
    }
    if (!versionName.trim()) {
      setLocalError('版本号不能空，比如 v1.8.0')
      return
    }
    if (filledGroupCount === 0) {
      setLocalError('至少要有一组变更，且每组至少要有一条写了标题的条目')
      return
    }
    if (type === 'SECURITY' && !securitySummary.trim()) {
      setLocalError('安全公告要有一句对外说明，只说修了哪类问题，不写细节')
      return
    }
    if (!reason.trim()) {
      setLocalError('操作理由不能空，它会进审计')
      return
    }

    setLocalError(null)
    // 空条目是「点了加一条但没填」，直接丢掉，别把空壳交给后端
    const cleaned = groups
      .map((group) => ({
        type: group.type,
        items: group.items.filter((item) => item.title.trim()),
      }))
      .filter((group) => group.items.length > 0)

    onSubmit({
      slug: slug.trim(),
      versionName: versionName.trim(),
      title: title.trim(),
      summary: summary.trim() || undefined,
      body: body.trim() || undefined,
      type,
      impactLevel,
      visibility,
      groups: cleaned,
      reason: reason.trim(),
      securityPublicSummary: type === 'SECURITY' ? securitySummary.trim() : undefined,
    })
  }

  return (
    <SideDrawer
      title={editing ? '编辑更新日志' : '新建更新日志'}
      description={editing ? '改完保存，状态不变' : '管理员建好即已通过，直接发布即可；HELPER 建的仍需审核'}
      widthClass="max-w-[720px]"
      onClose={onClose}
    >
      <div className="min-h-0 min-w-0 flex-1 space-y-4 overflow-y-auto px-5 py-4">
        {/*
          分段小标题不是装饰：一屏十几个字段全平铺，眼睛没有落脚点，
          填到一半会不知道自己进到哪一段了。
        */}
        <GroupHeading text="标识" hint="slug 是网址后缀，建完不能再改" />
        <div className="space-y-3 rounded-sm border border-rim/40 px-3 py-3">
        <div className="grid grid-cols-2 gap-3">
          <label className="block">
            <span className="text-[11px] tracking-[0.14em] text-text-muted">slug</span>
            <input
              className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[13px]"
              value={slug}
              onChange={(event) => setSlug(event.target.value)}
              placeholder="v1-8-0"
              disabled={editing}
            />
          </label>
          <label className="block">
            <span className="text-[11px] tracking-[0.14em] text-text-muted">版本号</span>
            <input
              className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[13px]"
              value={versionName}
              onChange={(event) => setVersionName(event.target.value)}
              placeholder="v1.8.0"
            />
          </label>
        </div>

        <label className="block">
          <span className="text-[11px] tracking-[0.14em] text-text-muted">版本标题</span>
          <input
            aria-label="版本标题"
            className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[13px]"
            value={title}
            onChange={(event) => setTitle(event.target.value)}
            placeholder="秋季版本更新"
          />
        </label>
        </div>

        <GroupHeading text="版本属性" />
        <div className="grid grid-cols-1 gap-3 sm:grid-cols-3 xl:grid-cols-3">
          <label className="block">
            <span className="text-[11px] tracking-[0.14em] text-text-muted">版本类型</span>
            <select
              aria-label="版本类型"
              className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[13px]"
              value={type}
              onChange={(event) => setType(event.target.value as ChangelogReleaseType)}
            >
              {TYPE_OPTIONS.map((option) => (
                <option key={option.value} value={option.value}>{option.label}</option>
              ))}
            </select>
          </label>
          <label className="block">
            <span className="text-[11px] tracking-[0.14em] text-text-muted">影响程度</span>
            <select
              className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[13px]"
              value={impactLevel}
              onChange={(event) => setImpactLevel(event.target.value as ChangelogImpact)}
            >
              {IMPACT_OPTIONS.map((option) => (
                <option key={option.value} value={option.value}>{option.label}</option>
              ))}
            </select>
          </label>
          <label className="block">
            <span className="text-[11px] tracking-[0.14em] text-text-muted">可见范围</span>
            <select
              className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[13px]"
              value={visibility}
              onChange={(event) => setVisibility(event.target.value as ChangelogVisibility)}
            >
              {VISIBILITY_OPTIONS.map((option) => (
                <option key={option.value} value={option.value}>{option.label}</option>
              ))}
            </select>
          </label>
        </div>

        {/* 只有安全类型才要这句：别的类型摆着只是让人犹豫 */}
        {type === 'SECURITY' ? (
          <label className="block rounded-sm border border-oxblood/30 bg-oxblood/[0.04] px-3 py-2">
            <span className="text-[11px] tracking-[0.14em] text-oxblood">对外安全说明</span>
            <input
              aria-label="对外安全说明"
              className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[13px]"
              value={securitySummary}
              onChange={(event) => setSecuritySummary(event.target.value)}
              placeholder="修了一处权限判断，涉及成员面板，没有数据外泄"
            />
            <span className="mt-1 block text-[11px] text-text-muted">
              对外只说修了哪类问题，别写复现步骤和代码位置
            </span>
          </label>
        ) : null}

        <GroupHeading text="说明" hint="摘要显示在列表卡片上，正文只在详情里" />
        <label className="block">
          <span className="text-[11px] tracking-[0.14em] text-text-muted">摘要</span>
          <input
            className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[13px]"
            value={summary}
            onChange={(event) => setSummary(event.target.value)}
            placeholder="一句话说清这个版本做了什么"
          />
        </label>

        <label className="block">
          <span className="text-[11px] tracking-[0.14em] text-text-muted">正文说明（可选）</span>
          <div className="mt-1 grid gap-3 sm:grid-cols-2">
            <div className="min-w-0">
              <MarkdownToolbar value={body} onChange={setBody} textareaRef={releaseBodyRef} />
              <textarea
                ref={releaseBodyRef}
                className="min-h-[96px] w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 font-mono text-[13px]"
                value={body}
                onChange={(event) => setBody(event.target.value)}
                placeholder="想多写一点的放这里，列表里不显示；右边同步看排版"
              />
            </div>
            <div className="min-w-0">
              <span className="mb-1 block text-[11px] tracking-[0.14em] text-text-muted">实时预览</span>
              <div className="min-h-[96px] max-h-[240px] overflow-auto rounded-sm border border-rim px-3 py-2 text-[13px] leading-relaxed text-text-secondary">
                {body.trim() ? <Prose text={body} /> : '还没有内容'}
              </div>
            </div>
          </div>
        </label>

        {/* 变更分组 */}
        <section className="space-y-2">
          <div className="flex items-center justify-between">
            <span className="text-[11px] tracking-[0.14em] text-text-muted">
              变更内容 · 第 {groups.length} 组，最多 {MAX_GROUPS} 组
            </span>
            {groups.length < MAX_GROUPS ? (
              <button type="button" className="btn-ink-ghost text-[12px]" onClick={addGroup}>
                加一组
              </button>
            ) : null}
          </div>

          {groups.map((group, groupIndex) => (
            <div key={groupIndex} className="rounded-sm border border-rim/70 px-3 py-2">
              <div className="flex items-center justify-between gap-2">
                <select
                  className="rounded-sm border border-rim bg-transparent px-2 py-1 text-[12.5px]"
                  value={group.type}
                  onChange={(event) => patchGroup(groupIndex, { type: event.target.value as ChangelogGroupType })}
                >
                  {GROUP_OPTIONS.map((option) => (
                    <option key={option.value} value={option.value}>{option.label}</option>
                  ))}
                </select>
                {groups.length > 1 ? (
                  <button
                    type="button"
                    className="text-[12px] text-oxblood/80"
                    onClick={() => removeGroup(groupIndex)}
                  >
                    删除这组
                  </button>
                ) : null}
              </div>

              <div className="mt-2 space-y-2">
                {group.items.map((item, itemIndex) => (
                  <div key={itemIndex} className="space-y-1">
                    <div className="flex items-center gap-2">
                      <input
                        aria-label={`条目 ${itemIndex + 1}`}
                        className="w-full rounded-sm border border-rim bg-transparent px-2 py-1 text-[13px]"
                        value={item.title}
                        onChange={(event) => patchItem(groupIndex, itemIndex, { title: event.target.value })}
                        placeholder="这一条改了什么"
                      />
                      {group.items.length > 1 ? (
                        <button
                          type="button"
                          className="shrink-0 text-[12px] text-text-muted"
                          onClick={() => removeItem(groupIndex, itemIndex)}
                        >
                          去掉
                        </button>
                      ) : null}
                    </div>
                    <input
                      className="w-full rounded-sm border border-rim/60 bg-transparent px-2 py-1 text-[12.5px]"
                      value={item.description}
                      onChange={(event) => patchItem(groupIndex, itemIndex, { description: event.target.value })}
                      placeholder="说明这条改了什么，玩家能看懂的话"
                    />
                  </div>
                ))}
              </div>

              {group.items.length < MAX_ITEMS_PER_GROUP ? (
                <button
                  type="button"
                  className="mt-2 text-[12px] text-text-muted"
                  onClick={() => addItem(groupIndex)}
                >
                  加一条
                </button>
              ) : null}
            </div>
          ))}
        </section>

        <GroupHeading text="审计" hint="理由会进审计日志，之后能查到是谁为什么改的" />
        <label className="block">
          <span className="text-[11px] tracking-[0.14em] text-text-muted">操作理由（必填）</span>
          <input
            className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[13px]"
            value={reason}
            onChange={(event) => setReason(event.target.value)}
            placeholder="为什么建这个版本，会进审计"
          />
        </label>

        {message ? <p className="text-[12.5px] text-oxblood">{message}</p> : null}

        <button
          type="button"
          disabled={busy}
          className="btn-ink w-full px-3 py-1.5 text-[13px] disabled:opacity-40"
          onClick={handleSubmit}
        >
          {editing ? '保存修改' : '创建版本'}
        </button>
      </div>
    </SideDrawer>
  )
}
