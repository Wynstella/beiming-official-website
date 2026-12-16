/**
 * 新建活动抽屉 —— 列表页右上角「新建活动」打开。
 *
 * 建出来即 APPROVED（管理后台免审直发），发布在详情页的管理抽屉里做。
 * 时间字段用 datetime-local，提交前转成 UTC ISO —— 后端 Instant.parse 只认完整串。
 */
import { useRef, useState } from 'react'
import { SideDrawer } from '../common/SideDrawer'
import { MarkdownToolbar } from '../content/MarkdownToolbar'
import { Prose } from '../content/Prose'
import { createAdminActivity, type AdminActivity } from '../../api/modules/activityAdmin'

interface Props {
  onClose: () => void
  onCreated: (activity: AdminActivity) => void
}

const TYPES = ['BUILD', 'REDSTONE', 'PVE', 'PVP', 'COMMUNITY', 'MAINTENANCE', 'OTHER']
const VISIBILITIES = [
  { value: 'PUBLIC', label: '公开' },
  { value: 'MEMBERS', label: '仅成员' },
]

/** datetime-local → ISO-8601 UTC；空值返回 null */
function toIso(local: string): string | null {
  if (!local) return null
  const date = new Date(local)
  if (Number.isNaN(date.getTime())) return null
  return date.toISOString()
}

function errorMessage(error: unknown): string {
  if (error && typeof error === 'object') {
    const code = (error as { code?: number }).code
    if (code === 49619) return '这个 slug 已经被别的活动占用了，换一个。'
    if (code === 40001) return '时间设置不合理：报名截止要早于开始时间，结束要晚于开始。'
    if ('message' in error) return String((error as { message?: unknown }).message ?? '新建失败')
  }
  return '新建失败'
}

export function ActivityCreateDrawer({ onClose, onCreated }: Props) {
  const [title, setTitle] = useState('')
  const [slug, setSlug] = useState('')
  const [type, setType] = useState('BUILD')
  const [visibility, setVisibility] = useState('PUBLIC')
  const [summary, setSummary] = useState('')
  const [description, setDescription] = useState('')
  const descriptionRef = useRef<HTMLTextAreaElement | null>(null)
  const [startAt, setStartAt] = useState('')
  const [endAt, setEndAt] = useState('')
  const [registrationOpenAt, setRegistrationOpenAt] = useState('')
  const [registrationCloseAt, setRegistrationCloseAt] = useState('')
  const [capacity, setCapacity] = useState('10')
  const [waitlistCapacity, setWaitlistCapacity] = useState('0')
  const [locationText, setLocationText] = useState('')
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const submit = async () => {
    setError(null)
    if (title.trim().length < 2) {
      setError('活动名称至少 2 个字')
      return
    }
    if (!/^[a-z0-9-]{3,120}$/.test(slug.trim())) {
      setError('slug 只能用小写字母、数字和短横线，3~120 位')
      return
    }
    if (!startAt || !endAt) {
      setError('开始和结束时间都要填')
      return
    }
    if (new Date(endAt) <= new Date(startAt)) {
      setError('结束时间要晚于开始时间')
      return
    }
    if (registrationCloseAt && new Date(registrationCloseAt) >= new Date(startAt)) {
      setError('报名截止要早于活动开始时间')
      return
    }
    const cap = Number(capacity)
    if (!Number.isInteger(cap) || cap < 1) {
      setError('名额至少 1 个')
      return
    }

    setSaving(true)
    try {
      const created = await createAdminActivity({
        title: title.trim(),
        slug: slug.trim(),
        type,
        visibility,
        summary: summary.trim() || undefined,
        description: description.trim() || undefined,
        startAt: toIso(startAt),
        endAt: toIso(endAt),
        registrationOpenAt: toIso(registrationOpenAt),
        registrationCloseAt: toIso(registrationCloseAt),
        capacity: cap,
        waitlistCapacity: Number(waitlistCapacity) || 0,
        locationText: locationText.trim() || undefined,
      })
      onCreated(created)
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setSaving(false)
    }
  }

  return (
    <SideDrawer
      title="新建活动"
      description="建好即已通过（管理员免审），去详情页发布即可。"
      onClose={onClose}
      widthClass="max-w-[620px]"
    >
      <div className="space-y-3">
        <label className="block">
          <span className="text-[11px] text-text-muted">活动名称</span>
          <input
            className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[13px]"
            value={title}
            onChange={(event) => setTitle(event.target.value)}
            placeholder="例如：冬季建筑大赛"
          />
        </label>

        <label className="block">
          <span className="text-[11px] text-text-muted">slug（地址里用，小写字母/数字/短横线）</span>
          <input
            className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[13px]"
            value={slug}
            onChange={(event) => setSlug(event.target.value)}
            placeholder="winter-build-2026"
          />
        </label>

        <div className="grid grid-cols-2 gap-3">
          <label className="block">
            <span className="text-[11px] text-text-muted">类型</span>
            <select
              className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[13px]"
              value={type}
              onChange={(event) => setType(event.target.value)}
            >
              {TYPES.map((item) => (
                <option key={item} value={item}>
                  {item}
                </option>
              ))}
            </select>
          </label>
          <label className="block">
            <span className="text-[11px] text-text-muted">可见性</span>
            <select
              className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[13px]"
              value={visibility}
              onChange={(event) => setVisibility(event.target.value)}
            >
              {VISIBILITIES.map((item) => (
                <option key={item.value} value={item.value}>
                  {item.label}
                </option>
              ))}
            </select>
          </label>
        </div>

        <div className="grid grid-cols-2 gap-3">
          <label className="block">
            <span className="text-[11px] text-text-muted">开始时间</span>
            <input
              type="datetime-local"
              className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[13px]"
              value={startAt}
              onChange={(event) => setStartAt(event.target.value)}
            />
          </label>
          <label className="block">
            <span className="text-[11px] text-text-muted">结束时间</span>
            <input
              type="datetime-local"
              className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[13px]"
              value={endAt}
              onChange={(event) => setEndAt(event.target.value)}
            />
          </label>
        </div>

        <div className="grid grid-cols-2 gap-3">
          <label className="block">
            <span className="text-[11px] text-text-muted">报名开放</span>
            <input
              type="datetime-local"
              className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[13px]"
              value={registrationOpenAt}
              onChange={(event) => setRegistrationOpenAt(event.target.value)}
            />
          </label>
          <label className="block">
            <span className="text-[11px] text-text-muted">报名截止</span>
            <input
              type="datetime-local"
              className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[13px]"
              value={registrationCloseAt}
              onChange={(event) => setRegistrationCloseAt(event.target.value)}
            />
          </label>
        </div>

        <div className="grid grid-cols-3 gap-3">
          <label className="block">
            <span className="text-[11px] text-text-muted">名额</span>
            <input
              type="number"
              min={1}
              className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[13px]"
              value={capacity}
              onChange={(event) => setCapacity(event.target.value)}
            />
          </label>
          <label className="block">
            <span className="text-[11px] text-text-muted">候补名额</span>
            <input
              type="number"
              min={0}
              className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[13px]"
              value={waitlistCapacity}
              onChange={(event) => setWaitlistCapacity(event.target.value)}
            />
          </label>
          <label className="block">
            <span className="text-[11px] text-text-muted">地点</span>
            <input
              className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[13px]"
              value={locationText}
              onChange={(event) => setLocationText(event.target.value)}
              placeholder="可选"
            />
          </label>
        </div>

        <label className="block">
          <span className="text-[11px] text-text-muted">一句话摘要</span>
          <input
            className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[13px]"
            value={summary}
            onChange={(event) => setSummary(event.target.value)}
            placeholder="列表里显示的那一行"
          />
        </label>

        <div className="block">
          <span className="text-[11px] text-text-muted">活动说明</span>
          <div className="mt-1 grid gap-3 sm:grid-cols-2">
            <div className="min-w-0">
              <MarkdownToolbar value={description} onChange={setDescription} textareaRef={descriptionRef} />
              <textarea
                ref={descriptionRef}
                className="h-28 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 font-mono text-[12.5px]"
                value={description}
                onChange={(event) => setDescription(event.target.value)}
                placeholder="规则、集合点、注意事项（支持 Markdown，右边同步看排版）"
              />
            </div>
            <div className="min-w-0">
              <span className="mb-1 block text-[11px] text-text-muted">实时预览</span>
              <div className="h-28 max-h-[240px] overflow-auto rounded-sm border border-rim px-3 py-2 text-[12.5px] leading-relaxed text-text-secondary">
                {description.trim() ? <Prose text={description} /> : '还没有内容'}
              </div>
            </div>
          </div>
        </div>

        {error && <p className="text-[12.5px] text-oxblood">{error}</p>}

        <div className="flex items-center gap-2 pt-1">
          <button type="button" className="btn-ink px-4 py-1.5 text-[12.5px] disabled:opacity-50" disabled={saving} onClick={() => void submit()}>
            {saving ? '创建中…' : '创建活动'}
          </button>
          <button type="button" className="btn-ink-ghost px-3 py-1.5 text-[12.5px]" onClick={onClose}>
            取消
          </button>
        </div>
      </div>
    </SideDrawer>
  )
}
