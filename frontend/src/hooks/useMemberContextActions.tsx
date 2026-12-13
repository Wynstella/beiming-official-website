/**
 * 成员名录的右键动作：查看公开档案 / 发私信 / 复制主页链接（2026-12-08，私信 2026-12-13）。
 *
 * 菜单本体归 StationMenu，这里只决定「右键落在哪个成员上」和「点了做什么」。
 * 「发私信」只在登录后出现——未登录点进去也只会被拦回登录页。
 */
import { useEffect, useRef } from 'react'
import { Copy, MessageSquare, UserRound } from 'lucide-react'
import { useStationMenu } from '../components/context-menu/StationMenu'
import { ROUTES } from '../constants/routes'
import { useAuthStore } from '../store/authStore'
import type { MemberSummary } from '../types/domain'

interface MemberContextOptions {
  members: MemberSummary[]
  navigate: (path: string) => void
  onNotice: (text: string) => void
}

/** 成员详情的站内路径——`ROUTES.MEMBER_DETAIL` 是带参数的模式串，不能直接拼。 */
export function memberPath(memberId: string) {
  return `${ROUTES.MEMBERS}/${encodeURIComponent(memberId)}`
}

export function useMemberContextActions({ members, navigate, onNotice }: MemberContextOptions) {
  const { register } = useStationMenu()
  const signedIn = Boolean(useAuthStore((state) => state.user))

  // resolver 里读 ref：成员列表翻页/搜索一变就得重注册，不如注册一次读最新值
  const membersRef = useRef(members)
  membersRef.current = members
  const navigateRef = useRef(navigate)
  navigateRef.current = navigate
  const noticeRef = useRef(onNotice)
  noticeRef.current = onNotice
  const signedInRef = useRef(signedIn)
  signedInRef.current = signedIn

  useEffect(() => {
    return register((event) => {
      const element = (event.target as HTMLElement | null)?.closest('[data-member-id]') as HTMLElement | null
      const memberId = element?.dataset.memberId
      if (!memberId) return null
      const member = membersRef.current.find((item) => item.memberId === memberId)
      if (!member) return null

      const openProfile = () => navigateRef.current(memberPath(memberId))
      const openMessages = () => navigateRef.current(`${ROUTES.MESSAGES}?peer=${encodeURIComponent(memberId)}`)
      const copyLink = async () => {
        const url = `${window.location.origin}${memberPath(memberId)}`
        try {
          await navigator.clipboard.writeText(url)
          noticeRef.current('已复制档案链接')
        } catch {
          // http + 非 localhost 时 clipboard 不可用，退回让人自己选
          window.prompt('复制档案链接', url)
        }
      }

      return [
        { kind: 'group', label: member.displayName },
        {
          kind: 'item',
          label: '查看公开档案',
          icon: <UserRound size={14} />,
          onSelect: openProfile,
        },
        ...(signedInRef.current
          ? [{
              kind: 'item' as const,
              label: '发私信',
              icon: <MessageSquare size={14} />,
              onSelect: openMessages,
            }]
          : []),
        {
          kind: 'item',
          label: '复制档案链接',
          icon: <Copy size={14} />,
          onSelect: copyLink,
        },
      ]
    })
  }, [register])
}
