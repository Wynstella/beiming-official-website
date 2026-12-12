/**
 * 把弹层挂到 body，同时把主题带走。
 *
 * 两个约束同时成立才不能用裸 createPortal：
 *
 * 1. **不能留在原位**。`AppShell` 给根节点加了 `isolate`（为了压住背景水墨层），
 *    抽屉原本渲染在里面，`z-50` 只是那个层叠上下文里的最高 —— 外面的 sticky
 *    导航（z-40）照样压在遮罩上面，弹窗开着导航还是亮的、还能点。
 *
 * 2. **不能裸挂 body**。`.paper-light` 是挂在 AppShell 根节点上的，纸色主题
 *    的全部变量（surface 三档、rim、text-muted…）都在那一条类里。裸 Portal
 *    到 body 就脱离了它，弹窗会掉回默认深色主题 —— 纸色页面上弹出一个深灰框，
 *    2026-12-13 实测就是这样。
 *
 * 所以这里先看一眼页面当前是不是纸色主题，再把它补到 Portal 的包装层上。
 * 用 `display: contents` 让包装层不参与布局，只负责传递 CSS 变量。
 */
import { useEffect, useState, type ReactNode } from 'react'
import { createPortal } from 'react-dom'

export function PortalLayer({ children }: { children: ReactNode }) {
  const [paper, setPaper] = useState(false)

  useEffect(() => {
    setPaper(document.querySelector('.paper-light') !== null)
  }, [])

  /*
   * 锁住背景滚动（花蝉 2026-12-13 提的「两根滚动条」）：
   * 弹层自带滚动区，背景页面同时还能滚的时候，滚轮到底会「穿透」到背后那张页，
   * 视线和操作都会错位。
   * 用 overflow 而不是 position:fixed —— 后者会让页面跳回顶部，
   * 关掉弹层之后用户找不回原来的位置。
   */
  useEffect(() => {
    const previous = document.body.style.overflow
    document.body.style.overflow = 'hidden'
    return () => {
      document.body.style.overflow = previous
    }
  }, [])

  return createPortal(
    <div className={paper ? 'paper-light contents' : 'contents'}>{children}</div>,
    document.body,
  )
}
