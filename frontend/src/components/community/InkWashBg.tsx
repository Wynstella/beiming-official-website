/**
 * 社区浅色主题下的水墨晕染背景
 * 包含：宣纸底纹、墨色/赭石/黛蓝晕染、边角水墨山形装饰
 *
 * `strength`：`page`（默认，社区页常驻用，极淡）｜`stage`（登录页等无正文的整屏场景，
 * 墨团加深一档才看得出来 —— 登录页 2026-12-10 花蝉要求「背景要看得见，只做虚化」）。
 */
export function InkWashBg({ strength = 'page' }: { strength?: 'page' | 'stage' }) {
  const stage = strength === 'stage'
  return (
    // ⚠ 层级：不能用 -z-10。
    // 父容器（AppShell 的 min-h-screen）带着不透明的 bg-surface-dark，负 z-index 会被
    // 画在**父容器背景之后**，整层纹理等于从没显示过 —— 像素实测纯背景区 std=0.00（纯色）。
    // 改成 z-0 叠在背景色之上，再由 .paper-light nav 与 main 的 z-10 压在它上面。
    <div className="fixed inset-0 z-0 overflow-hidden pointer-events-none">
      {/* 宣纸纹理。
          0.08 的 turbulence 噪声在米白底上几乎看不出来（实测像素差 <2 级），
          观感就是「一张纯色米黄」而不是纸。提到 0.14 并把 baseFrequency 降到 0.62，
          颗粒变粗一点才出得来「纤维」感；再叠一层极淡的斜向纤维线，避免只剩均匀噪点。 */}
      <svg
        className="absolute inset-0 w-full h-full opacity-[0.14]"
        xmlns="http://www.w3.org/2000/svg"
      >
        <filter id="paper-noise" x="0" y="0" width="100%" height="100%">
          <feTurbulence
            type="fractalNoise"
            baseFrequency="0.62"
            numOctaves="4"
            stitchTiles="stitch"
          />
          <feColorMatrix type="saturate" values="0" />
        </filter>
        <rect width="100%" height="100%" filter="url(#paper-noise)" />
      </svg>

      {/* 纤维线：宣纸的「帘纹」，极淡的斜向细线 */}
      <div
        className="absolute inset-0"
        style={{
          opacity: 0.05,
          backgroundImage:
            'repeating-linear-gradient(92deg, rgba(120,100,70,0.55) 0 1px, transparent 1px 7px)',
        }}
      />

      {/* 浓墨晕染 blob */}
      <div
        className={`ink-blob w-[44rem] h-[44rem] -top-24 -left-24 ${stage ? 'ink-blob-stage bg-indigo/40' : 'bg-indigo/20'}`}
        style={{ animationDelay: '0s' }}
      />
      <div
        className={`ink-blob w-[36rem] h-[36rem] top-[25%] -right-24 ${stage ? 'ink-blob-stage bg-ochre/28' : 'bg-ochre/15'}`}
        style={{ animationDelay: '-7s' }}
      />
      <div
        className={`ink-blob w-[52rem] h-[52rem] -bottom-32 left-[15%] ${stage ? 'ink-blob-stage bg-ink-600/26' : 'bg-ink-600/10'}`}
        style={{ animationDelay: '-14s' }}
      />

      {/* 右下角淡墨山形 */}
      <svg
        viewBox="0 0 400 300"
        className="absolute -bottom-10 -right-10 w-[28rem] h-[21rem] text-ink-600/10"
        preserveAspectRatio="xMidYMid slice"
      >
        <path
          d="M0,300 C60,240 120,220 180,260 C240,300 300,200 400,180 L400,300 Z"
          fill="currentColor"
        />
      </svg>

      {/* 左上角水墨笔触 */}
      <svg
        viewBox="0 0 300 200"
        className="absolute -top-10 -left-10 w-[20rem] h-[14rem] text-ink-600/8 rotate-12"
        preserveAspectRatio="xMidYMid slice"
      >
        <path
          d="M0,0 C80,40 160,20 300,60 L300,0 Z"
          fill="currentColor"
        />
      </svg>
    </div>
  )
}
