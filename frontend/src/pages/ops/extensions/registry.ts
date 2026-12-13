/**
 * 六个扩展模块的统一描述。
 *
 * 字段名各不相同（provider / policy / rule / route / image），所以不强行归一：
 * 每模块只声明「叫什么、根路径、汇总端点、列表端点」，列由数据本身派生，
 * 详情抽屉原样展示全部 key-value，避免在配置里猜字段名。
 */

export type ExtensionModule = {
  key: string
  name: string
  description: string
  base: string
  summaryPath: string
  listPath: string
}

export const EXTENSION_MODULES: ExtensionModule[] = [
  {
    key: 'cloudreve', name: 'Cloudreve 同步', description: '云盘提供方、文件、分享与同步任务',
    base: '/api/v1/cloudreve-sync', summaryPath: '/ops/summary', listPath: '/shares',
  },
  {
    key: 'backup', name: '备份恢复', description: '备份域、策略、作业与恢复点',
    base: '/api/v1/backup-recovery', summaryPath: '/ops/summary', listPath: '/policies',
  },
  {
    key: 'alerting', name: '告警', description: '数据源、规则、告警与静默',
    base: '/api/v1/alerting', summaryPath: '/ops/summary', listPath: '/rules',
  },
  {
    key: 'plugin', name: '插件集成', description: '提供方、实例、能力点与事件',
    base: '/api/v1/plugin-integration', summaryPath: '/admin/ops/summary', listPath: '/admin/instances',
  },
  {
    key: 'cross-notify', name: '跨端通知', description: '提供方、模板映射与投递路由',
    base: '/api/v1/cross-platform-notification', summaryPath: '/admin/ops/summary', listPath: '/admin/routes',
  },
  {
    key: 'image-market', name: '镜像市场', description: '镜像、版本与兼容配置',
    base: '/api/v1/ops-image-market', summaryPath: '/admin/ops/summary', listPath: '/admin/images',
  },
]

export function findModule(key: string | undefined): ExtensionModule | undefined {
  return EXTENSION_MODULES.find((item) => item.key === key)
}

/** 常见字段的中文名；没列到的 key 原样显示。 */
export const FIELD_LABELS: Record<string, string> = {
  id: 'ID', status: '状态', enabled: '启用', name: '名称', displayName: '名称',
  createdAt: '创建时间', updatedAt: '更新时间', provider: '提供方', providerId: '提供方',
  policyId: '策略', jobId: '作业', ruleId: '规则', routeId: '路由', imageId: '镜像',
  shareId: '分享', version: '版本', severity: '级别', storageMode: '存储模式', gaps: '缺口',
  service: '服务', port: '端口', authMode: '认证模式', lastEventAt: '最近事件', lastRunAt: '最近执行',
}

export function labelOf(key: string): string {
  return FIELD_LABELS[key] ?? key
}
