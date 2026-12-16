/**
 * 关注关系 API — 与 docs/api-reference.md「关注关系（/follows）」一一对应。
 *
 * 关注是成员之间的单向关系：`memberId` 是公开成员编号 `mem_*`，
 * 不是 `usr_` 账号 ID（公开名录按隐私契约不下发 userId）。
 */

import { del, get, post } from '../client'
import type { PageResult } from '../../types/api'

export type FollowListItem = {
  memberId: string
  displayName: string | null
  followedAt: string | null
}

export type FollowMemberSummary = {
  memberId: string
  displayName: string | null
  followersCount: number
  followingCount: number
  following: boolean
}

export type FollowResult = {
  memberId: string
  following: boolean
  followersCount: number
  followedAt: string | null
}

export const getMyFollowing = (page = 1, pageSize = 20) =>
  get<PageResult<FollowListItem>>('/api/v1/follows/me/following', { params: { page, pageSize } })

export const getMyFollowers = (page = 1, pageSize = 20) =>
  get<PageResult<FollowListItem>>('/api/v1/follows/me/followers', { params: { page, pageSize } })

export const followMember = (memberId: string, idempotencyKey?: string) =>
  post<FollowResult>(`/api/v1/follows/me/following/${encodeURIComponent(memberId)}`,
    idempotencyKey ? { idempotencyKey } : {})

export const unfollowMember = (memberId: string, idempotencyKey?: string) =>
  del<FollowResult>(`/api/v1/follows/me/following/${encodeURIComponent(memberId)}`,
    idempotencyKey ? { idempotencyKey } : undefined)

export const getFollowSummary = (memberId: string) =>
  get<FollowMemberSummary>(`/api/v1/follows/members/${encodeURIComponent(memberId)}`)
