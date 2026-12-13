/**
 * 发起运维任务 — 写入侧。
 * 高风险（HIGH/CRITICAL）会转成审批单；执行器未接入时，任务不会真被执行，页面如实说明。
 */

import { useEffect, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { PageLayout } from '../../components/layout/PageLayout'
import { Seal } from '../../components/common/Seal'
import { InkStroke } from '../../components/common/InkStroke'
import { useRequest } from '../../hooks/useRequest'
import { createOpsTask, getOpsNodes } from '../../api/modules/ops'
import type { OpsNode, PageResult } from '../../api/modules/ops'

const TASK_GROUPS: { label: string; types: string[] }[] = [
  { label: '容器', types: ['CONTAINER_START', 'CONTAINER_STOP', 'CONTAINER_RESTART', 'CONTAINER_DELETE'] },
  { label: 'MC 实例', types: ['MC_START', 'MC_STOP', 'MC_RESTART'] },
  { label: '虚拟机', types: ['VM_START', 'VM_SHUTDOWN', 'VM_REBOOT', 'VM_FORCE_STOP'] },
  { label: '节点', types: ['NODE_REGISTER', 'NODE_DISABLE', 'NODE_ENABLE', 'NODE_TOKEN_ROTATE'] },
  { label: '文件', types: ['FILE_READ', 'FILE_WRITE', 'FILE_RENAME', 'FILE_MOVE', 'FILE_DELETE'] },
  { label: '日志与备份', types: ['LOG_QUERY', 'BACKUP_CREATE', 'BACKUP_RESTORE'] },
]

const HIGH_RISK = new Set(['CONTAINER_DELETE', 'VM_FORCE_STOP', 'FILE_DELETE', 'NODE_TOKEN_ROTATE', 'BACKUP_RESTORE'])

export function OpsTaskNewPage() {
  const navigate = useNavigate()
  const [nodeId, setNodeId] = useState('')
  const [taskType, setTaskType] = useState('CONTAINER_RESTART')
  const [targetType, setTargetType] = useState('DOCKER_CONTAINER')
  const [targetId, setTargetId] = useState('')
  const [reason, setReason] = useState('')
  const [confirmText, setConfirmText] = useState('')
  const [hint, setHint] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const { data: nodes } = useRequest<PageResult<OpsNode>>()

  useEffect(() => {
    void getOpsNodes({ page: 1, pageSize: 100 }).then((page) => {
      if (page.items.length > 0) setNodeId((current) => current || page.items[0].nodeId)
      return page
    })
  }, [])

  const high = HIGH_RISK.has(taskType)

  const submit = async () => {
    setHint('')
    if (!nodeId) return setHint('先选节点。')
    if (!targetId.trim()) return setHint('目标 ID 必填。')
    if (reason.trim().length < 2) return setHint('事由至少 2 个字。')
    if (high && !confirmText.trim()) return setHint('这是高风险任务，需要在确认框里输入任务类型名。')

    setSubmitting(true)
    try {
      const result = await createOpsTask({
        taskType,
        nodeId,
        targetType,
        targetId: targetId.trim(),
        reason: reason.trim(),
        confirmText: high ? confirmText.trim() : undefined,
      })
      const id = (result as { taskId?: string }).taskId
      navigate(id ? `/ops/tasks` : '/ops/tasks')
    } catch (error) {
      setHint(error instanceof Error ? error.message : '提交失败。')
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <PageLayout variant="ops">
      <div className="mb-6">
        <div className="flex items-center gap-3 mb-2">
          <Seal text="令" />
          <h1 className="font-display text-2xl text-indigo">发起运维任务</h1>
        </div>
        <InkStroke />
        <p className="text-xs text-text-muted mt-2">
          高风险任务会先转成审批单。节点执行器目前未接入：审批通过后任务会以
          <code className="mx-1">EXTERNAL_EXECUTOR_NOT_CONNECTED</code> 结束，不会真的启停任何东西。
        </p>
      </div>

      <section className="panel-ink p-4 max-w-2xl space-y-3">
        <label className="block text-sm">
          <span className="text-xs text-text-muted">任务类型</span>
          <select aria-label="任务类型" value={taskType} onChange={(e) => setTaskType(e.target.value)} className="mt-1 w-full px-3 py-1.5 text-sm bg-surface border border-ink-600/40 rounded-md">
            {TASK_GROUPS.map((group) => (
              <optgroup key={group.label} label={group.label}>
                {group.types.map((type) => <option key={type} value={type}>{type}</option>)}
              </optgroup>
            ))}
          </select>
        </label>

        <label className="block text-sm">
          <span className="text-xs text-text-muted">节点</span>
          <select aria-label="节点" value={nodeId} onChange={(e) => setNodeId(e.target.value)} className="mt-1 w-full px-3 py-1.5 text-sm bg-surface border border-ink-600/40 rounded-md">
            <option value="">选择节点</option>
            {(nodes?.items ?? []).map((node) => <option key={node.nodeId} value={node.nodeId}>{node.displayName}</option>)}
          </select>
        </label>

        <div className="grid grid-cols-2 gap-3">
          <label className="block text-sm">
            <span className="text-xs text-text-muted">目标类型</span>
            <input value={targetType} onChange={(e) => setTargetType(e.target.value)} className="mt-1 w-full px-3 py-1.5 text-sm bg-surface border border-ink-600/40 rounded-md" />
          </label>
          <label className="block text-sm">
            <span className="text-xs text-text-muted">目标 ID</span>
            <input value={targetId} onChange={(e) => setTargetId(e.target.value)} placeholder="containerId / instanceId / vmId" className="mt-1 w-full px-3 py-1.5 text-sm bg-surface border border-ink-600/40 rounded-md" />
          </label>
        </div>

        <label className="block text-sm">
          <span className="text-xs text-text-muted">事由（必填，会进审计）</span>
          <input value={reason} onChange={(e) => setReason(e.target.value)} placeholder="事由（会进审计）" className="mt-1 w-full px-3 py-1.5 text-sm bg-surface border border-ink-600/40 rounded-md" />
        </label>

        {high && (
          <label className="block text-sm">
            <span className="text-xs text-cinnabar">高风险确认：输入 {taskType === 'FILE_DELETE' ? 'DELETE_FILE' : taskType}</span>
            <input value={confirmText} onChange={(e) => setConfirmText(e.target.value)} className="mt-1 w-full px-3 py-1.5 text-sm bg-surface border border-cinnabar/50 rounded-md" />
          </label>
        )}

        {hint && <p className="text-xs text-cinnabar">{hint}</p>}

        <div className="flex gap-2">
          <button onClick={submit} disabled={submitting} className="btn-ink text-sm px-4 py-1.5">{submitting ? '提交中…' : '提交任务'}</button>
          <button onClick={() => navigate('/ops/tasks')} className="btn-ink-ghost text-sm px-4 py-1.5">返回列表</button>
        </div>
      </section>
    </PageLayout>
  )
}
