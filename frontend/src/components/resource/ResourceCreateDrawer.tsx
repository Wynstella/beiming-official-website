/**
 * 新建资源抽屉 —— 资源列表页「新建资源」打开。
 *
 * 建出来即 APPROVED（管理后台免审直发），上架只需一步发布；公开页的下载按钮
 * 只在有「启用版本」时出现，所以建完记得去详情页加第一个版本。
 */
import { useState } from 'react'
import { SideDrawer } from '../common/SideDrawer'
import { createResource, type AdminResource } from '../../api/modules/resourceAdmin'

interface Props {
  onClose: () => void
  onCreated: (resource: AdminResource) => void
}

/** 与 ResourceListPage 的 RESOURCE_TYPE_LABEL / VISIBILITY_LABEL 保持同一套枚举 */
const TYPES: { value: string; label: string }[] = [
  { value: 'CLIENT_PACK', label: '客户端整合' },
  { value: 'RESOURCE_PACK', label: '资源包' },
  { value: 'SHADER_PACK', label: '光影包' },
  { value: 'MAP_FILE', label: '地图存档' },
  { value: 'RULE_DOCUMENT', label: '规则文档' },
  { value: 'ACTIVITY_RESOURCE', label: '活动资源' },
  { value: 'GUIDE_ATTACHMENT', label: '指南附件' },
  { value: 'OTHER', label: '其他' },
]
const VISIBILITIES = [
  { value: 'PUBLIC', label: '公开' },
  { value: 'AUTHENTICATED', label: '需登录' },
  { value: 'MEMBER_ONLY', label: '仅成员' },
  { value: 'ADMIN_ONLY', label: '仅管理员' },
]

function errorMessage(error: unknown): string {
  if (error && typeof error === 'object') {
    const code = (error as { code?: number }).code
    if (code === 43611) return '这个 slug 已经被别的资源占用了，换一个。'
    if ('message' in error) return String((error as { message?: unknown }).message ?? '新建失败')
  }
  return '新建失败'
}

export function ResourceCreateDrawer({ onClose, onCreated }: Props) {
  const [title, setTitle] = useState('')
  const [slug, setSlug] = useState('')
  const [type, setType] = useState('CLIENT_PACK')
  const [visibility, setVisibility] = useState('PUBLIC')
  const [summary, setSummary] = useState('')
  const [description, setDescription] = useState('')
  const [reason, setReason] = useState('')
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const submit = async () => {
    setError(null)
    if (title.trim().length < 2) {
      setError('资源名称至少 2 个字')
      return
    }
    if (!/^[a-z0-9/-]{3,120}$/.test(slug.trim())) {
      setError('slug 只能用小写字母、数字、斜杠和短横线，3~120 位')
      return
    }
    if (!reason.trim()) {
      setError('要填新建原因，会进审计记录')
      return
    }
    setSaving(true)
    try {
      const created = await createResource({
        title: title.trim(),
        slug: slug.trim(),
        type,
        visibility,
        summary: summary.trim() || undefined,
        description: description.trim() || undefined,
        reason: reason.trim(),
      })
      onCreated(created)
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setSaving(false)
    }
  }

  return (
    <SideDrawer title="新建资源" description="建好即已通过（管理员免审），加好可用版本后可发布上架。" onClose={onClose}>
      <div className="space-y-3">
        <label className="block">
          <span className="text-[11px] text-text-muted">资源名称</span>
          <input
            className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[13px]"
            value={title}
            onChange={(event) => setTitle(event.target.value)}
            placeholder="例如：北冥整合包 v2"
          />
        </label>

        <label className="block">
          <span className="text-[11px] text-text-muted">slug（地址里用）</span>
          <input
            className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[13px]"
            value={slug}
            onChange={(event) => setSlug(event.target.value)}
            placeholder="beiming-modpack-v2"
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
                <option key={item.value} value={item.value}>{item.label}</option>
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
                <option key={item.value} value={item.value}>{item.label}</option>
              ))}
            </select>
          </label>
        </div>

        <label className="block">
          <span className="text-[11px] text-text-muted">一句话简介</span>
          <input
            className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[13px]"
            value={summary}
            onChange={(event) => setSummary(event.target.value)}
            placeholder="列表里显示的那一行"
          />
        </label>

        <label className="block">
          <span className="text-[11px] text-text-muted">详细说明</span>
          <textarea
            className="mt-1 h-24 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[12.5px]"
            value={description}
            onChange={(event) => setDescription(event.target.value)}
            placeholder="安装方式、适配版本、注意事项"
          />
        </label>

        <label className="block">
          <span className="text-[11px] text-text-muted">新建原因（进审计）</span>
          <input
            className="mt-1 w-full rounded-sm border border-rim bg-transparent px-2 py-1.5 text-[13px]"
            value={reason}
            onChange={(event) => setReason(event.target.value)}
            placeholder="例如：整理整合包资源"
          />
        </label>

        {error && <p className="text-[12.5px] text-oxblood">{error}</p>}

        <div className="flex items-center gap-2 pt-1">
          <button type="button" className="btn-ink px-4 py-1.5 text-[12.5px] disabled:opacity-50" disabled={saving} onClick={() => void submit()}>
            {saving ? '创建中…' : '创建资源'}
          </button>
          <button type="button" className="btn-ink-ghost px-3 py-1.5 text-[12.5px]" onClick={onClose}>
            取消
          </button>
        </div>
      </div>
    </SideDrawer>
  )
}
