/**
 * 登录 / 注册卡 —— 一张宣纸，墨迹渗开换页（花蝉 2026-12-08 推翻重做）
 *
 * 为什么推翻 v9「活页本 + 撕纸 + 上沿圆孔」：
 *   · 撕纸、圆孔、两张纸叠着翻 = 剪映模板 / PPT 的语言，做出来就是「加了特效」；
 *   · 全站是水墨 + 纸面，登录卡用文具语言，跟站点不在一个世界；
 *   · 墨渗不需要物理可信度：墨本来就不规则，2D 做得越不规则越像真；
 *     纸撕需要厚度和纤维，2D 越做越假。
 *
 * 现在：
 *   · 卡片是「一叠纸」：底下两张递暗的纸错位露边（不是两张完全重合）；
 *   · 登录↔注册用「一团墨从卡片上沿渗下来」盖住当前页，墨退时露出另一页；
 *   · 墨不是一块纯黑：浓墨核 + 淡墨晕 + 边缘积墨圈 + 飞白（见 index.css .bm-ink-blob）。
 *
 * 踩过的坑（别再改回去）：
 *   · 墨团本体必须是大圆（900px）再 scale，不能做成 1px 靠放大 ——
 *     SVG 滤镜区域按元素盒算，1px 的滤镜区只有 1.6px，墨边整片被裁掉。
 *   · 飞白遮罩不能用文档里的 <mask>（0×0 的 svg 里 mask 渲染尺寸为 0，等于没有），
 *     必须用自包含的 data URI。
 *   · 卡片必须 overflow:hidden，否则墨会渗出卡片外。
 *   · 表单字段、校验、提交、路由、接口一律没动。
 */

import { useEffect, useLayoutEffect, useRef, useState } from 'react'
import { LoginPageContent } from './LoginPageContent'
import { RegisterPageContent } from './RegisterPageContent'

export type AuthPage = 'login' | 'register'

interface AuthBookProps {
  open: boolean
  page: AuthPage
  onClose: () => void
  onSwitchToPage: (page: AuthPage) => void
}

/**
 * 墨渗满整张卡的总窗口（ms）。2~3 团错峰起跑，晚的团也在这个窗口内铺完。
 * 2026-12-14 花蝉反馈「切换很卡、不够平滑」：实测 4x CPU 降速下
 * 点击→动画播完要 1.0~1.1s（设计 980ms + 掉帧延迟）。等待感主要来自
 * 「必须先铺满才换页」，所以两段一起收：560→420、420→320，总 980→740ms。
 */
const INK_IN_MS = 420
/** 墨被纸吸走、露出另一页（ms） */
const INK_OUT_MS = 320
/** 着墨点数量：2~3 个（花蝉 2026-12-10：卡片内部随机多点着墨，不再固定从上沿渗） */
const INK_MIN_POINTS = 2
const INK_MAX_POINTS = 3

/**
 * 一团墨里的一个「墨核」。
 *
 * 花蝉 2026-12-10：墨不能是纯圆 —— 真墨落纸是一小滴浓核先渗，再沿纸纤维
 * 分叉、被纤维挡住的地方积成深边，所以轮廓一定是好几个大小不一的核
 * 相互咬合出来的，不是把一个圆等比放大。
 */
interface InkLobe {
  /** 相对团圆心的偏移（以团径为 1） */
  ox: number
  oy: number
  /** 本核的基准直径（px）。放大到头约 1.6 倍，既盖得住卡，滤镜栅格也不会被拉糊 */
  size: number
  /** 浓度（主核满墨，副核淡一档） */
  weight: number
  /** 起跑延迟（ms）：主核先落，副核晚 40~130ms */
  delay: number
  /** 用哪一套噪声（0/1/2）—— 三个 seed，边缘不重复 */
  seed: number
  /** 盖满整卡要放到的 scale */
  cover: number
  /** 长轴/短轴比，0.88~1.12，扩散时不是一个正圆 */
  squash: number
  /** 扩散过程中的微转（deg） */
  spin: number
}

/**
 * 一团墨（一个着墨点），内含 2~3 个墨核。
 *
 * 花蝉 2026-12-10 定：不固定从顶部开始，卡片内部随机 2~3 个着墨点；
 * 先慢后快（墨刚触纸只洇开一点点，后半程才铺满）；先重墨后轻墨（第一团最深、先落，
 * 后两团依次变淡、稍晚起跑）。
 */
interface InkPlume {
  /** 圆心在卡片内的相对位置（0~1） */
  x: number
  y: number
  /** 这团墨的基准直径（px） */
  size: number
  /** 起始浓度：1 / 0.84 / 0.68 —— 先重后轻 */
  weight: number
  /** 起跑延迟（ms）：0 / 90 / 180 —— 重墨先落 */
  delay: number
  /** 2~3 个墨核，轮廓由它们咬合出来 */
  lobes: InkLobe[]
}

export function AuthBook({ open, page, onClose, onSwitchToPage }: AuthBookProps) {
  const [scale, setScale] = useState(1)
  const [plumes, setPlumes] = useState<InkPlume[]>([])
  const cardRef = useRef<HTMLDivElement>(null)
  /** 墨核元素，key = `${团序号}-${核序号}` */
  const lobeEls = useRef<Record<string, HTMLDivElement | null>>({})
  const rafRef = useRef<number | null>(null)
  /** 墨盖满之后要换到的那一页 */
  const pendingRef = useRef<AuthPage | null>(null)
  /** 换页回调走 ref：它每次渲染都是新函数，进 effect 依赖会让动画重跑 */
  const switchPageRef = useRef(onSwitchToPage)
  switchPageRef.current = onSwitchToPage
  /** 墨渗进行中就别再响应点击（连点会把两段动画叠在一起） */
  const busyRef = useRef(false)

  const stopRaf = () => {
    if (rafRef.current !== null) {
      cancelAnimationFrame(rafRef.current)
      rafRef.current = null
    }
  }

  useEffect(() => () => stopRaf(), [])

  // 卡片比视口高时整体缩小，别把纸顶出屏幕
  useLayoutEffect(() => {
    if (!open) return
    const measure = () => {
      const el = cardRef.current
      if (!el) return
      const need = el.offsetHeight / (scale || 1) + 72
      setScale(Math.max(0.72, Math.min(1, window.innerHeight / need)))
    }
    measure()
    const t = window.setTimeout(measure, 160)
    return () => window.clearTimeout(t)
  }, [open, page])

  useEffect(() => {
    if (!open) {
      stopRaf()
      busyRef.current = false
      pendingRef.current = null
      setPlumes([])
    }
  }, [open])

  useEffect(() => {
    if (!open) return
    const prev = document.body.style.overflow
    document.body.style.overflow = 'hidden'
    return () => { document.body.style.overflow = prev }
  }, [open])

  /**
   * 随机 2~3 个着墨点，每个点 2~3 个墨核。
   * 主核落在着墨点上、最浓最先；副核偏出去 0~45% 团径、更小更淡、晚 40~130ms ——
   * 它们咬合出来的轮廓自然不是圆，扩散时还会互相追着长。
   */
  const buildPlumes = (): InkPlume[] => {
    const card = cardRef.current
    const w = card?.clientWidth ?? 520
    const h = card?.clientHeight ?? 600
    const span = INK_MAX_POINTS - INK_MIN_POINTS + 1
    const count = INK_MIN_POINTS + Math.floor(Math.random() * span)
    const list: InkPlume[] = []

    for (let i = 0; i < count; i += 1) {
      // 落在卡内 24%~76%：贴着边会像「从边缝漏进来」，不像落墨
      const x = 0.24 + Math.random() * 0.52
      const y = 0.24 + Math.random() * 0.52
      // 2026-12-11：团径从 760 收到 620 —— 花蝉说「颜色太重」，大面积淡墨只会更像灰雾，
      // 收面积、保住浓度，读起来才是「一笔墨」而不是「整块暗纱」。
      const size = 620 - i * 70
      const weight = 1 - i * 0.16
      const delay = i * 90
      // 2026-12-11：一颗核就是一个带 SVG 滤镜 + 遮罩的合成层，3 颗太贵（换页卡顿）。
      // 固定 2 颗 —— 主核 + 一颗副核，咬合出来的轮廓依旧不规则。
      const lobeCount = 2
      const lobes: InkLobe[] = []

      for (let j = 0; j < lobeCount; j += 1) {
        const main = j === 0
        // 副核朝随机方向偏出去，两个副核不会叠在同一边
        const angle = (Math.PI * 2 * j) / Math.max(1, lobeCount) + Math.random() * 1.2
        const dist = main ? 0 : 0.18 + Math.random() * 0.27
        const ox = Math.cos(angle) * dist
        const oy = Math.sin(angle) * dist
        const cx = x * w + ox * size
        const cy = y * h + oy * size
        // 基准直径按「盖满这张卡要走多远」倒推：放大到头约 1.5~1.8 倍。
        // 不能拿 200px 的小盒去放大 6 倍 —— SVG 滤镜按元素盒栅格化，会整片糊。
        // 2026-12-11：上限从 1500 降到 1000 —— 每颗核的滤镜纹理随直径平方涨，
        // 1500px 的核一颗就几十 MB，六七颗同时扩散会把 GPU 拖到掉帧。
        const reach = Math.max(
          Math.hypot(cx, cy),
          Math.hypot(w - cx, cy),
          Math.hypot(cx, h - cy),
          Math.hypot(w - cx, h - cy),
        )
        const base = Math.min(1000, Math.max(430, (reach * 2) / 1.55))
        lobes.push({
          ox,
          oy,
          size: base,
          // 副核比主核淡，但仍在同一团里 —— 咬合处会叠出一道深边，像积墨
          weight: weight * (main ? 1 : 0.5 + Math.random() * 0.28),
          delay: delay + (main ? 0 : 40 + Math.random() * 90),
          seed: j % 3,
          cover: (reach / (base / 2)) * 1.06,
          squash: 0.88 + Math.random() * 0.24,
          spin: (Math.random() - 0.5) * 34,
        })
      }

      list.push({ x, y, size, weight, delay, lobes })
    }
    return list
  }

  const switchTo = (next: AuthPage) => {
    if (next === page || busyRef.current) return

    const reduce = window.matchMedia('(prefers-reduced-motion: reduce)').matches
    if (reduce) {
      onSwitchToPage(next)
      return
    }

    busyRef.current = true
    stopRaf()
    pendingRef.current = next
    setPlumes(buildPlumes())
  }

  /**
   * 墨团挂载后跑两段：
   *   ① 错峰铺开 —— 每团从自己的着墨点向外渗，先慢后快（t²）；
   *   ② 盖满换页 —— 墨把整张卡遮住的那一瞬换页，用户看不见；
   *      再被纸吸走：一边向外洇一边淡出。
   */
  useEffect(() => {
    if (plumes.length === 0) return
    // 摊平成一维：每个墨核走自己的曲线，谁先落、谁长多快都不一样
    const lobes = plumes.flatMap((p, i) =>
      p.lobes.map((lobe, j) => ({ lobe, key: `${i}-${j}` })),
    )
    const t0 = performance.now()

    const seep = () => {
      const now = performance.now() - t0
      let done = true
      lobes.forEach(({ lobe, key }) => {
        const el = lobeEls.current[key]
        if (!el) return
        // 每个核按「自己还剩多少时间」算进度，全部在 INK_IN_MS 这一刻同时收尾。
        // 2026-12-14 修正：原来 span 是全局的 INK_IN_MS - lastDelay，主核（delay 0）
        // 240ms 就铺满并静止，却要干等最晚的核到 420ms —— 实测主核停在峰值不动 267ms，
        // 用户感知就是「卡一下再猛散」。现在每核 span = INK_IN_MS - 自己的 delay，
        // 整体再无空转，渗开全程都在动。
        const span = Math.max(1, INK_IN_MS - lobe.delay)
        const t = Math.min(1, Math.max(0, (now - lobe.delay) / span))
        if (t < 1) done = false
        // 慢-快-慢：墨刚触纸先落下一个小浓点（不是从零长），中段铺开最快，
        // 快到边界时被纸纤维拦住再收住（末尾慢）。
        // 2026-12-14 修正两处：
        //  ① 原来用 t²，末端斜率 2（最快），下一段吸收起手斜率 0 —— 接缝是尖点。
        //     改 smoothstep，两端斜率都为 0，与吸收段严丝合缝。
        //  ② 纯 smoothstep 的前 100ms 几乎不走字，点击后出现明显空白段
        //     （实测 18~130ms 共 12 帧零变化）。给 12% 的起手底数，
        //     墨触纸先落一滴可见的小核，再往外渗。
        const eased = 0.12 + 0.88 * (t * t * (3 - 2 * t))
        const sx = lobe.cover * eased
        // 长短轴不同 + 一路微微转：扩散不是一个正圆等比放大
        const sy = sx * lobe.squash
        // 壳是 0×0 的，居中由内层的负 left/top 完成，这里只负责转和缩放
        el.style.transform =
          `rotate(${(lobe.spin * t).toFixed(2)}deg) ` +
          `scale(${sx.toFixed(4)}, ${sy.toFixed(4)})`
        // 重墨一上来就浓，轻墨随扩散渐显
        el.style.opacity = String(Math.min(1, lobe.weight * (0.62 + 0.38 * t)))
      })
      if (!done) {
        rafRef.current = requestAnimationFrame(seep)
        return
      }

      // 墨完全盖住才换页 —— 用户看不见这一下
      const target = pendingRef.current
      if (target) switchPageRef.current(target)

      // 第二段：墨被纸吸走，一边继续向外洇一边淡出
      const t1 = performance.now()
      const absorb = () => {
        const u = Math.min(1, (performance.now() - t1) / INK_OUT_MS)
        // 平滑起手：原来 1-(1-u)³ 在 u=0 时斜率是 3（一上来就最快），
        // 而渗开用的 t² 在 t=1 时斜率是 2（末端也最快）—— 两段在换页点
        // 速度从「正向最大」直接翻成「反向最大」，中间是个尖角，
        // 视觉上就是「膨到最快那一下猛地一缩」。改成 smoothstep（两端斜率都是 0）
        // 后接缝处速度归零，进去出来都顺。
        const eased = u * u * (3 - 2 * u)
        lobes.forEach(({ lobe, key }) => {
          const el = lobeEls.current[key]
          if (!el) return
          const sx = lobe.cover * (1 + 0.32 * eased)
          const sy = sx * lobe.squash
          el.style.transform =
            `rotate(${lobe.spin.toFixed(2)}deg) ` +
            `scale(${sx.toFixed(4)}, ${sy.toFixed(4)})`
          el.style.opacity = String(Math.max(0, lobe.weight * (1 - eased)))
        })
        if (u < 1) {
          rafRef.current = requestAnimationFrame(absorb)
          return
        }
        setPlumes([])
        pendingRef.current = null
        busyRef.current = false
      }
      rafRef.current = requestAnimationFrame(absorb)
    }
    rafRef.current = requestAnimationFrame(seep)
    // plumes 只在换页时整批替换，switchPageRef 指向最新回调，不需要别的依赖
     
  }, [plumes])

  if (!open) return null

  const faceStyle = (active: boolean): React.CSSProperties =>
    active ? {} : { visibility: 'hidden', pointerEvents: 'none' }

  return (
    <div className="fixed inset-0 z-50 flex overflow-y-auto py-6">
      <div className="auth-backdrop" onClick={onClose} />

      {/* 墨边位移滤镜不在这里定义了 —— 2026-12-11 提到 components/common/InkFilters，
          由 App.tsx 挂一次。原来写在这儿的版本只有登录/注册页能找到 filter，
          别处引用 url(#bm-ink-displace-*) 会指空，墨退化成光边圆。 */}

      <div
        className="bm-book mx-auto my-auto"
        style={scale !== 1 ? { transform: `scale(${scale})` } : undefined}
      >
        {/* 一叠纸：底下两张递暗、错位露边 */}
        <div className="bm-sheet-under bm-sheet-under-1" aria-hidden="true" />
        <div className="bm-sheet-under bm-sheet-under-2" aria-hidden="true" />

        <div className="bm-card" ref={cardRef}>
          <div className="bm-face" style={faceStyle(page === 'login')} aria-hidden={page !== 'login'}>
            <LoginPageContent onClose={onClose} onSwitchToRegister={() => switchTo('register')} />
          </div>
          <div className="bm-face" style={faceStyle(page === 'register')} aria-hidden={page !== 'register'}>
          <RegisterPageContent onClose={onClose} onSwitchToLogin={() => switchTo('login')} />
        </div>
      </div>

      {/* 墨层（2026-12-11 花蝉）：从卡里搬到 bm-book 上 —— 卡是 overflow:hidden 的，
          墨永远出不了卡边。放到书这一层，才能「染到卡片边角以外」，但盒子只多出一圈 56px，
          再远就收住，不会把整页染脏。
          只在换页那约 1 秒出现。
            每个着墨点是 n 个大小/位置/浓度不同的墨核，轮廓由它们咬合出来，不是圆。 */}
        <div className="bm-ink" data-on={plumes.length > 0 ? 'true' : 'false'} aria-hidden="true">
          {plumes.map((p, i) => (
            <div
              key={i}
              className="bm-ink-plume"
              style={{
                left: `${p.x * 100}%`,
                top: `${p.y * 100}%`,
                width: p.size,
                height: p.size,
                marginLeft: -p.size / 2,
                marginTop: -p.size / 2,
              }}
            >
              {p.lobes.map((l, j) => (
                /* 2026-12-14：每个着墨核拆成「动的壳 + 静的画」两层。
                   原因（实测）：滤镜和遮罩挂在同一个元素上、那个元素又在被逐帧 scale 时，
                   浏览器每帧都要按新尺寸重新栅格化一遍 feTurbulence+feDisplacementMap ——
                   一颗核动画期间约 1200×1400 CSS px，DPR 3 下就是 4000 设备像素宽，
                   4~6 颗同时跑，帧率直接从 40fps 掉到 12fps（p90 83ms）。
                   把 transform/opacity 挪到外层 0×0 的壳上，壳只做合成，
                   里面的内核尺寸固定、滤镜只需栅格化一次。
                   同一份视觉，4x CPU 降速下 p90 83ms → 9ms，掉帧 5 → 0。 */
                <div
                  key={j}
                  ref={(el) => { lobeEls.current[`${i}-${j}`] = el }}
                  className="bm-ink-scale"
                  style={{
                    left: `${50 + l.ox * 100}%`,
                    top: `${50 + l.oy * 100}%`,
                    opacity: 0,
                    transform: 'scale(0, 0)',
                  }}
                >
                  <div
                    className={`bm-ink-lobe bm-ink-lobe--${l.seed}`}
                    style={{
                      width: l.size,
                      height: l.size,
                      left: -l.size / 2,
                      top: -l.size / 2,
                    }}
                  />
                </div>
              ))}
            </div>
            ))}
          </div>
      </div>
    </div>
  )
}
