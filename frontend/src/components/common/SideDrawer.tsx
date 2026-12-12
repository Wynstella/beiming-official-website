/**
 * 右侧抽屉外壳 —— 详情页里的管理面板共用这一层。
 *
 * 用法：标题 + 说明 + children，遮罩点击关闭，内层点击不冒泡。
 * 成员档案编辑器、活动/资源的详情管理栏都走它，避免每个页面各写一遍
 * `fixed inset-0` + 遮罩 + 头部。
 *
 * 注意 Tailwind v4 只会为 @theme 里存在的令牌生成类名：写 `bg-surface-raised`
 * 这类不存在的名字不会报错，只是静默不生成，抽屉会变透明。
 */
import type { ReactNode } from 'react'
import { PortalLayer } from './PortalLayer'

interface Props {
  title: string
  description?: string
  onClose: () => void
  /** 抽屉最大宽度，默认 560px；宽表格可以传 max-w-[720px]。 */
  widthClass?: string
  children: ReactNode
}

export function SideDrawer({ title, description, onClose, widthClass = 'max-w-[560px]', children }: Props) {
  /*
   * 走 PortalLayer，不是裸 createPortal —— 两个理由都写在那个组件里：
   * 不挂 body 会被 AppShell 的 `isolate` 关在里面、压不住 sticky 导航；
   * 裸挂 body 又会把 `.paper-light` 丢掉、弹窗掉回深色主题。
   */
  return (
    <PortalLayer>
    <div className="scrim z-50 flex justify-end" onClick={onClose}>
      {/*
        卷轴结构（花蝉 2026-12-13 定）：上下各一根木杆，纸面夹在中间，
        左侧露出 6px 的第二张纸。读作「从一叠纸里抽出这一卷」，
        而不是一块面板贴在页面上。样式全在 index.css 的 .bm-scroll-*。
      */}
      <div
        className={`bm-scroll w-full ${widthClass}`}
        onClick={(event) => event.stopPropagation()}
      >
        <i className="bm-scroll-rod top" aria-hidden="true" />
        <aside className="bm-scroll-paper flex flex-col">
          <span className="bm-scroll-stack" aria-hidden="true" />
          {/*
            标题钉住、只有正文滚。整块一起滚的时候，滚到一半标题就飞走了，
            手指/滚轮没有参照物，这就是之前「上下滚动不顺畅」的来源。
          */}
          <header className="relative flex shrink-0 items-start justify-between gap-3 border-b border-rim/60 px-5 pt-5 pb-3">
            <div>
              <h2 className="font-display text-lg text-text-primary">{title}</h2>
              {description ? <p className="text-[11.5px] text-text-muted mt-1">{description}</p> : null}
            </div>
            <button type="button" className="btn-ink-ghost text-sm" onClick={onClose}>
              关闭
            </button>
          </header>
          <div className="relative min-h-0 flex-1 overflow-y-auto overscroll-contain px-5 py-4 pb-12">
            {children}
          </div>
        </aside>
        <i className="bm-scroll-rod bot" aria-hidden="true" />
      </div>
    </div>
    </PortalLayer>
  )
}
