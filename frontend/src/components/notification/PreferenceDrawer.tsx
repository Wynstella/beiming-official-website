import { useEffect, useState } from 'react'
import {
  getNotificationPreferences,
  updateNotificationPreferences,
  type NotificationPreference,
} from '../../api/modules/account'

const TYPE_LABELS: Record<string, string> = {
  SYSTEM: '系统公告',
  AUDIT: '审核通知',
  WHITELIST: '白名单',
  EXAM: '考核',
  CONTENT: '内容与公告',
  RESOURCE: '资源',
  ATTENDANCE: '游玩记录',
  COMMUNITY: '社区',
  ACTIVITY: '活动',
  OPS: '运维',
}

export function NotificationPreferenceDrawer({ open, onClose }: { open: boolean; onClose: () => void }) {
  const [items, setItems] = useState<NotificationPreference[]>([])
  const [loading, setLoading] = useState(false)
  const [savingType, setSavingType] = useState<string | null>(null)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    if (!open) return
    let cancelled = false
    setLoading(true)
    setError(null)
    getNotificationPreferences()
      .then((view) => {
        if (!cancelled) setItems(view.preferences)
      })
      .catch(() => {
        if (!cancelled) setError('通知设置加载失败，请稍后再试。')
      })
      .finally(() => {
        if (!cancelled) setLoading(false)
      })
    return () => {
      cancelled = true
    }
  }, [open])

  async function toggle(item: NotificationPreference) {
    if (savingType) return
    setSavingType(item.type)
    setError(null)
    try {
      const view = await updateNotificationPreferences([{ type: item.type, inApp: !item.inApp }])
      setItems(view.preferences)
    } catch {
      setError('保存失败，请稍后再试。')
    } finally {
      setSavingType(null)
    }
  }

  if (!open) return null

  return (
    <div className="fixed inset-0 z-50 flex justify-end bg-black/30" onClick={onClose}>
      <aside
        className="h-full w-full max-w-sm panel-glass p-5 overflow-y-auto"
        onClick={(event) => event.stopPropagation()}
        aria-label="通知设置"
      >
        <div className="flex items-start justify-between gap-3 mb-1">
          <h2 className="font-display text-lg text-indigo">哪些消息送到这里</h2>
          <button type="button" className="btn-ink-ghost text-xs" onClick={onClose}>
            收起
          </button>
        </div>
        <p className="text-xs text-muted mb-4">
          关掉的类型不再新建站内消息，已经收到的还在。审核、白名单这类需要处理的通知，建议留着。
        </p>

        {loading && <p className="text-xs text-muted">读取中…</p>}
        {error && <p className="text-xs text-cinnabar mb-2">{error}</p>}

        <ul className="flex flex-col divide-y divide-indigo/10">
          {items.map((item) => (
            <li key={item.type} className="flex items-center justify-between gap-3 py-2.5">
              <span className="text-sm text-ink">{TYPE_LABELS[item.type] ?? item.type}</span>
              <button
                type="button"
                onClick={() => toggle(item)}
                disabled={savingType === item.type}
                aria-pressed={item.inApp}
                className={`text-xs px-2.5 py-1 border transition-colors ${
                  item.inApp
                    ? 'border-jade/50 text-jade bg-jade/10'
                    : 'border-indigo/20 text-muted'
                } disabled:opacity-50`}
              >
                {savingType === item.type ? '保存中…' : item.inApp ? '接收' : '已关闭'}
              </button>
            </li>
          ))}
        </ul>

        {!loading && items.length === 0 && !error && (
          <p className="text-xs text-muted">暂时没有可设置的类型。</p>
        )}
      </aside>
    </div>
  )
}
