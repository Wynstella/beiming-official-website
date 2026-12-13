/**
 * 站点页脚（2026-12-02）。
 *
 * 顶栏改成六项直达之后，原来藏在下拉里的二级页（公告、更新日志、活动、日历、素材库）
 * 就没地方进了。页脚承担这件事：所有页面都能到，且不占顶栏宽度。
 *
 * 只挂在公开页（AppShell 非 staff 分支）；后台有侧栏，不需要重复一份。
 */

import { Link } from 'react-router-dom'
import { ROUTES } from '../../constants/routes'

const COLUMNS: { title: string; items: { label: string; to: string }[] }[] = [
  {
    title: '入服',
    items: [
      { label: '服务器状态', to: ROUTES.SERVER_STATUS },
      { label: '新手指南', to: ROUTES.GUIDES },
    ],
  },
  {
    title: '社区',
    items: [
      { label: '社区板块', to: ROUTES.BOARDS },
      { label: '成员名录', to: ROUTES.MEMBERS },
    ],
  },
  {
    title: '内容',
    items: [
      { label: '公告', to: ROUTES.ANNOUNCEMENTS },
      { label: '更新日志', to: ROUTES.CHANGELOG },
      { label: '活动', to: ROUTES.ACTIVITIES },
      { label: '日历', to: ROUTES.CALENDAR },
    ],
  },
  {
    title: '资源',
    items: [
      { label: '资源下载', to: ROUTES.RESOURCES },
      { label: '素材库', to: ROUTES.MATERIALS },
      { label: '在线地图', to: ROUTES.MAP },
    ],
  },
]

export function SiteFooter() {
  return (
    <footer className="mt-16 border-t border-ink/10">
      <div className="max-w-7xl mx-auto w-full px-4 py-10 grid gap-8 grid-cols-2 lg:grid-cols-4">
        {COLUMNS.map((column) => (
          <div key={column.title}>
            <p className="font-display text-xs tracking-[0.18em] text-ochre">{column.title}</p>
            <ul className="mt-3 space-y-2">
              {column.items.map((item) => (
                <li key={item.to}>
                  <Link
                    to={item.to}
                    className="text-xs text-text-secondary hover:text-text-primary transition-colors"
                  >
                    {item.label}
                  </Link>
                </li>
              ))}
            </ul>
          </div>
        ))}
      </div>
      <div className="border-t border-ink/10">
        <div className="max-w-7xl mx-auto w-full px-4 py-4 flex items-center justify-between text-[11px] text-text-muted">
          <span className="font-calligraphy tracking-[0.22em] text-text-secondary">北冥</span>
          <span>山水之间，自有江湖</span>
        </div>
      </div>
    </footer>
  )
}
