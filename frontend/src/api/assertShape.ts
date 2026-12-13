/**
 * 接口字段的轻量运行时断言（2026-12-14）。
 *
 * <p>为什么需要：这一轮有两个 bug 是同一类 —— **页面读的字段名和后端给的不一样**，
 * 两个字段都是 `undefined`，于是渲染成一排 `—` / `UNKNOWN` / `0`，
 * 看起来像「数据本来就是这样」，而不是「我读错了」。
 *
 * <ul>
 *   <li>状态页快照：读 `capturedAt` / `overallStatus`，后端实际是 `checkedAt` / `status`；</li>
 *   <li>地图地标：`pageSize=200` 超上限 100 → 400 → 被 `allSettled` 静默降级成「0 个地标」。</li>
 * </ul>
 *
 * <p>共同根因是前端对「接口契约」没有任何校验，错了就静默 `undefined`。
 * 这个工具只做一件事：**必填字段缺失时大声说出来**（开发期 `console.error` + 返回缺失清单），
 * 生产期只 `console.warn` 一次，绝不阻断渲染 —— 字段缺失不该让页面白屏。
 *
 * <p>刻意做得很轻：不做类型系统、不做递归深校验、不引第三方库。
 * 它抓的是「字段名拼错 / 后端改名」这种最常见也最贵的错误。
 */

/** 断言策略：开发期大声、生产期小声。Vite 里 `import.meta.env.DEV` 在构建时就被替换掉。 */
const isDev = (): boolean => {
  try {
    return Boolean((import.meta as unknown as { env?: { DEV?: boolean } }).env?.DEV)
  } catch {
    return false
  }
}

export type ShapeViolation = {
  /** 出问题的接口路径或映射函数名，方便顺着查 */
  where: string
  /** 缺失（或类型不符）的字段名 */
  missing: string[]
}

const reported = new Set<string>()

/**
 * 校验一个对象（或对象数组）必须带哪些字段。
 *
 * @param value  接口返回的对象 / 数组。`null` / `undefined` 直接跳过（空数据是另一种情况）
 * @param keys   必填字段名
 * @param where  出处标签，例如 `'map/markers'`、`'server-status/snapshots'`
 * @returns 违规信息；没问题返回 `null`
 *
 * @example
 * ```ts
 * const bad = assertShape(raw, ['checkedAt', 'status'], 'server-status/snapshots')
 * if (bad) console.warn(...)  // 字段名读错了，别让它静默变成 '—'
 * ```
 */
export function assertShape<T extends Record<string, unknown>>(
  value: T | T[] | null | undefined,
  keys: readonly string[],
  where: string,
): ShapeViolation | null {
  if (value == null) return null
  const rows: T[] = Array.isArray(value) ? value : [value]
  if (rows.length === 0) return null

  // 只看第一行：同批数据字段一致，逐行报会把 console 刷爆
  const first = rows[0]
  if (typeof first !== 'object' || first === null) return null

  const missing = keys.filter((k) => first[k as keyof T] === undefined)
  if (missing.length === 0) return null

  const violation: ShapeViolation = { where, missing }
  const tag = `${where}:${missing.join(',')}`
  // 同一个问题只喊一次，列表滚屏时不至于刷屏
  if (reported.has(tag)) return violation
  reported.add(tag)

  if (isDev()) {
    console.error(
      `[接口字段不符] ${where} 缺少字段：${missing.join('、')}。` +
        `这通常是前端读错了字段名，或者后端改了契约 —— 静默 undefined 会把「读错」伪装成「数据就是这样」。`,
      { sample: first, expected: keys },
    )
  } else {
    console.warn(`[接口字段不符] ${where} 缺少 ${missing.join('、')}`)
  }
  return violation
}

/** 测试用：清掉「只喊一次」的去重记录。 */
export function resetShapeReports(): void {
  reported.clear()
}
