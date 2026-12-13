import { useEffect } from 'react'

/**
 * 详情页运行时 meta：标题、描述、og / twitter 三件套。
 *
 * 站点是 SPA，服务端只发 index.html 的静态 meta；执行 JS 的爬虫（Google、Bing）
 * 能看到这里的写入，不执行 JS 的抓取器只认 /sitemap.xml 与 /feed.xml。
 * 两件事都要做，但不要在这层假装 SSR。
 */

const DEFAULT_TITLE = '北冥 · 原版生存服务器'
const DEFAULT_DESCRIPTION = '北冥是一个长期运行的原版生存服务器。服务器状态、新手入服指南、成员名录、社区板块与活动日历都在这里。'
const DEFAULT_IMAGE = '/og.png'

type DocMeta = {
  title?: string | null
  description?: string | null
  type?: 'article' | 'website'
}

function setMeta(selector: string, attr: 'content' | 'href', value: string) {
  let el = document.head.querySelector<HTMLMetaElement | HTMLLinkElement>(selector)
  if (!el) {
    if (selector.startsWith('link')) {
      el = document.createElement('link')
    } else {
      el = document.createElement('meta')
      const nameMatch = selector.match(/\[name="([^"]+)"\]/)
      const propMatch = selector.match(/\[property="([^"]+)"\]/)
      if (nameMatch) el.setAttribute('name', nameMatch[1])
      if (propMatch) el.setAttribute('property', propMatch[1])
    }
    document.head.appendChild(el)
  }
  el.setAttribute(attr, value)
}

export function useDocumentMeta(meta: DocMeta | null) {
  const title = meta?.title ?? null
  const description = meta?.description ?? null
  const type = meta?.type ?? 'article'

  useEffect(() => {
    if (!title) return
    const url = window.location.href
    const desc = description || DEFAULT_DESCRIPTION

    document.title = title
    setMeta('meta[name="description"]', 'content', desc)
    setMeta('meta[property="og:title"]', 'content', title)
    setMeta('meta[property="og:description"]', 'content', desc)
    setMeta('meta[property="og:url"]', 'content', url)
    setMeta('meta[property="og:type"]', 'content', type)
    setMeta('meta[property="og:image"]', 'content', DEFAULT_IMAGE)
    setMeta('meta[name="twitter:title"]', 'content', title)
    setMeta('meta[name="twitter:description"]', 'content', desc)
    setMeta('meta[name="twitter:image"]', 'content', DEFAULT_IMAGE)

    return () => {
      document.title = DEFAULT_TITLE
      setMeta('meta[name="description"]', 'content', DEFAULT_DESCRIPTION)
      setMeta('meta[property="og:title"]', 'content', DEFAULT_TITLE)
      setMeta('meta[property="og:description"]', 'content', DEFAULT_DESCRIPTION)
      setMeta('meta[property="og:url"]', 'content', window.location.origin + '/')
      setMeta('meta[property="og:type"]', 'content', 'website')
      setMeta('meta[name="twitter:title"]', 'content', DEFAULT_TITLE)
      setMeta('meta[name="twitter:description"]', 'content', DEFAULT_DESCRIPTION)
    }
  }, [title, description, type])
}
