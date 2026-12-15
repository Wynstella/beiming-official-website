/**
 * 路由配置 — 公开页 / 用户中心 / 后台 / 运维四个分区
 */

import { Suspense, lazy, useEffect, useState } from 'react'
import type { ReactNode } from 'react'
import { Routes, Route, useLocation, Navigate } from 'react-router-dom'
import { ROUTES } from '../constants/routes'
import { titleForPath } from './documentTitle'
import { ProtectedRoute } from '../components/layout/ProtectedRoute'
import { AppShell, ShellRoute } from '../components/layout/AppShell'
import { AccountLayout } from '../components/layout/AccountLayout'
import { NotFoundPage } from '../pages/NotFoundPage'
import { isMajorJump, navDirectionOf, type NavDirection } from './navDepth'
import { NavMajorContext } from './NavMajorContext'

// 后台 20 页走懒加载：这些页面约占主包四成，首次进站（公开页）不需要它们。
// 命名导出要 .then 映射成 default，React.lazy 只认 default。
const AdminOverviewPage = lazy(() => import('../pages/admin/AdminOverviewPage').then((m) => ({ default: m.AdminOverviewPage })))
const AdminTodosPage = lazy(() => import('../pages/admin/AdminTodosPage').then((m) => ({ default: m.AdminTodosPage })))
const AdminModulesPage = lazy(() => import('../pages/admin/AdminModulesPage').then((m) => ({ default: m.AdminModulesPage })))
const AdminModuleDetailPage = lazy(() => import('../pages/admin/AdminModuleDetailPage').then((m) => ({ default: m.AdminModuleDetailPage })))
const AdminAuditLogsPage = lazy(() => import('../pages/admin/AdminAuditLogsPage').then((m) => ({ default: m.AdminAuditLogsPage })))
const AdminSettingsPage = lazy(() => import('../pages/admin/AdminSettingsPage').then((m) => ({ default: m.AdminSettingsPage })))
const AdminUsersPage = lazy(() => import('../pages/admin/AdminUsersPage').then((m) => ({ default: m.AdminUsersPage })))
const AdminContentPage = lazy(() => import('../pages/admin/AdminContentPage').then((m) => ({ default: m.AdminContentPage })))
const AdminApprovalsPage = lazy(() => import('../pages/admin/AdminApprovalsPage').then((m) => ({ default: m.AdminApprovalsPage })))
const AdminInvitationsPage = lazy(() => import('../pages/admin/AdminInvitationsPage').then((m) => ({ default: m.AdminInvitationsPage })))
const AdminWhitelistDirectPage = lazy(() => import('../pages/admin/AdminWhitelistDirectPage').then((m) => ({ default: m.AdminWhitelistDirectPage })))
const AdminCommentsPage = lazy(() => import('../pages/admin/AdminCommentsPage').then((m) => ({ default: m.AdminCommentsPage })))
const AdminReportsPage = lazy(() => import('../pages/admin/AdminReportsPage').then((m) => ({ default: m.AdminReportsPage })))
const AdminBoardsPage = lazy(() => import('../pages/admin/AdminBoardsPage').then((m) => ({ default: m.AdminBoardsPage })))
const AdminGuidesPage = lazy(() => import('../pages/admin/AdminGuidesPage').then((m) => ({ default: m.AdminGuidesPage })))
const AdminMaterialsPage = lazy(() => import('../pages/admin/AdminMaterialsPage').then((m) => ({ default: m.AdminMaterialsPage })))
const AdminResourcesPage = lazy(() => import('../pages/admin/AdminResourcesPage').then((m) => ({ default: m.AdminResourcesPage })))
const AdminExamsPage = lazy(() => import('../pages/admin/AdminExamsPage').then((m) => ({ default: m.AdminExamsPage })))
const AdminGuideFeedbackPage = lazy(() => import('../pages/admin/AdminGuideFeedbackPage').then((m) => ({ default: m.AdminGuideFeedbackPage })))
const AdminNotificationsPage = lazy(() => import('../pages/admin/AdminNotificationsPage').then((m) => ({ default: m.AdminNotificationsPage })))

// 公开页
import { HomePage } from '../pages/public/HomePage'
import { SearchPage } from '../pages/public/SearchPage'
import { AnnouncementListPage } from '../pages/public/AnnouncementListPage'
import { AnnouncementDetailPage } from '../pages/public/AnnouncementDetailPage'
import { GuideListPage } from '../pages/public/GuideListPage'
import { GuideDetailPage } from '../pages/public/GuideDetailPage'
import { ResourceListPage } from '../pages/public/ResourceListPage'
import { ResourceDetailPage } from '../pages/public/ResourceDetailPage'
import { ServerStatusPage } from '../pages/public/ServerStatusPage'
import { MemberListPage } from '../pages/public/MemberListPage'
import { MemberDetailPage } from '../pages/public/MemberDetailPage'
import { MaterialListPage } from '../pages/public/MaterialListPage'
import { MaterialDetailPage } from '../pages/public/MaterialDetailPage'
import { OnlineMapPage } from '../pages/public/OnlineMapPage'
import { ActivityListPage } from '../pages/public/ActivityListPage'
import { ActivityDetailPage } from '../pages/public/ActivityDetailPage'
import { CalendarPage } from '../pages/public/CalendarPage'
import { ChangelogPage } from '../pages/public/ChangelogPage'
import { ChangelogDetailPage } from '../pages/public/ChangelogDetailPage'

// 账号
import { LoginPage } from '../pages/account/LoginPage'
import { ProfilePage } from '../pages/account/ProfilePage'
import { NotificationPage } from '../pages/account/NotificationPage'
import { SecurityPage } from '../pages/account/SecurityPage'
import { OnboardingPage } from '../pages/account/OnboardingPage'
import { ExamPage } from '../pages/account/ExamPage'
import { ExamTakePage } from '../pages/account/ExamTakePage'
import { MyContentPage } from '../pages/account/MyContentPage'
import { MyTicketsPage } from '../pages/account/MyTicketsPage'
import { WhitelistPage } from '../pages/account/WhitelistPage'
import { InvitationsPage } from '../pages/account/InvitationsPage'
import { AttendancePage } from '../pages/account/AttendancePage'

// 社区
import { BoardListPage } from '../pages/community/BoardListPage'
import { TopicsPage } from '../pages/community/TopicsPage'
import { TopicPostsPage } from '../pages/community/TopicPostsPage'
import { PostListPage } from '../pages/community/PostListPage'
import { PostDetailPage } from '../pages/community/PostDetailPage'
import { NewPostPage } from '../pages/community/NewPostPage'
import { PollListPage } from '../pages/community/PollListPage'
import { NewPollPage } from '../pages/community/NewPollPage'
import { PollDetailPage } from '../pages/community/PollDetailPage'
import { CommunityModerationPage } from '../pages/community/CommunityModerationPage'

// 后台

// 运维
import { MessagesPage } from '../pages/account/MessagesPage'
import { OpsOverviewPage } from '../pages/ops/OpsOverviewPage'
import { OpsNodesPage } from '../pages/ops/OpsNodesPage'
import { OpsAssetsPage } from '../pages/ops/OpsAssetsPage'
import { OpsNodeDetailPage } from '../pages/ops/OpsNodeDetailPage'
import { OpsTasksPage } from '../pages/ops/OpsTasksPage'
import { OpsTaskNewPage } from '../pages/ops/OpsTaskNewPage'
import { OpsApprovalsPage } from '../pages/ops/OpsApprovalsPage'
import { OpsAuditLogsPage } from '../pages/ops/OpsAuditLogsPage'
import { OpsSummaryPage } from '../pages/ops/OpsSummaryPage'
import { OpsGatewayPage } from '../pages/ops/OpsGatewayPage'
import { OpsFilesPage } from '../pages/ops/OpsFilesPage'
import { OpsLogsPage } from '../pages/ops/OpsLogsPage'
import { ExtensionsPage } from '../pages/ops/extensions/ExtensionsPage'
import { ExtensionDetailPage } from '../pages/ops/extensions/ExtensionDetailPage'

/**
 * 跨路由记住「上一次路径」，据此算出本次换场方向。
 *
 * 为什么放在这一层（AppRouter）：它是唯一一个**跨页面存活、又随路由重渲染**的组件。
 * 放到 ShellRoute 里会被整棵重建，ref 每次初始化成当前路径，永远算不出变化（实测四个跳转全 lateral）。
 *
 * 用的是 React 官方的「渲染期间派生 state」写法（带条件守卫，只在路径真变了才 set）：
 * - 不能在渲染期间写 ref（react-hooks/refs 报错，且 StrictMode 下渲染被丢弃时 ref 已被改脏）；
 * - 不能在 effect 里 setState（react-hooks/set-state-in-effect 报错）。
 * 官方的派生写法承认「渲染期间 setState」，React 会丢弃本次渲染并立刻用新值重跑，
 * 首帧就是正确方向，也不会出现中间态闪烁。
 */
function useNavTransition(pathname: string): { direction: NavDirection; major: boolean } {
  const [state, setState] = useState<{ path: string; direction: NavDirection; major: boolean }>({
    path: pathname,
    direction: 'lateral',
    major: false,
  })
  if (state.path !== pathname) {
    setState({
      path: pathname,
      direction: navDirectionOf(state.path, pathname),
      major: isMajorJump(state.path, pathname),
    })
  }
  if (state.path !== pathname) {
    return { direction: navDirectionOf(state.path, pathname), major: isMajorJump(state.path, pathname) }
  }
  return { direction: state.direction, major: state.major }
}

/**
 * 把页面包进应用壳。
 *
 * 方向必须由 AppRouter 计算后传进来 —— 不能放在 ShellRoute 里用 ref 记「上一次路径」：
 * 每条路由自己带 path 后，切页时 ShellRoute 会被整棵重建，ref 每次初始化成当前路径，
 * 永远算不出「变化」（实测四个跳转全是 lateral）。
 *
 * AppRouter 只在路由变化时重渲染一次，它的 useRef 能跨页面存活，才是记 prev 的正确位置。
 */
/**
 * 无壳路由（2026-12-14）：不包 AppShell / AccountLayout，整页归页面自己管。
 *
 * <p>只给「作答」这种需要独占注意力的场景用 —— 考试时顶栏侧栏全消失，
 * 考生没有别的路可点。花蝉 2026-12-14：「做题界面需要单独的考试界面」。
 * 别拿它做普通页面，否则用户会失去全站导航。
 */
function bare(path: string, element: React.ReactNode) {
  return <Route path={path} element={element} />
}
function shell(path: string, element: React.ReactNode, direction: NavDirection) {
  return (
    <Route
      path={path}
      element={
        <AppShell pathname={path}>
          <ShellRoute direction={direction}>{element}</ShellRoute>
        </AppShell>
      }
    />
  )
}

/**
 * 后台页专用壳：与 shell 相同，只在内容区外再包一层 Suspense。
 * 后台页走 React.lazy，首次进某页要等 chunk；骨架放在 ShellRoute 里面
 * 而不是整棵路由外面 —— 侧栏/顶栏不跟着闪，只内容区占位。
 */
function AdminPageFallback() {
  return (
    <div className="p-6 space-y-4" role="status" aria-label="页面加载中">
      <div className="h-6 w-40 rounded-sm bg-rim animate-pulse" />
      <div className="h-32 rounded-md panel-glass animate-pulse" />
      <div className="h-32 rounded-md panel-glass animate-pulse" />
    </div>
  )
}

function adminShell(path: string, element: React.ReactNode, direction: NavDirection) {
  return (
    <Route
      path={path}
      element={
        <AppShell pathname={path}>
          <ShellRoute direction={direction}>
            <Suspense fallback={<AdminPageFallback />}>{element}</Suspense>
          </ShellRoute>
        </AppShell>
      }
    />
  )
}

/**
 * 用户中心（/me/*）专用壳：左栏在转场容器外面，切页只换右半边。
 * 放里面的话每跳一次「账号安全」左栏都会跟着重建，闪一下。
 */
function shellAccount(path: string, element: React.ReactNode, direction: NavDirection) {
  return (
    <Route
      path={path}
      element={
        <AppShell pathname={path}>
          <AccountLayout pathname={path}>
            <ShellRoute direction={direction}>{element}</ShellRoute>
          </AccountLayout>
        </AppShell>
      }
    />
  )
}

/**
 * 带 `data-ctx-scope` 的内容区：站内右键菜单只在这类区域接管。
 * 包在路由这一层而不是列表组件里，空态、加载态同样是可右键的范围。
 *
 * 2026-12-12 起从社区扩到指南与内容四页（公告 / 更新日志 / 日历）——
 * 这三处右键空白处要能出「新建」。
 */
function ctx(node: ReactNode): ReactNode {
  return <div data-ctx-scope>{node}</div>
}

export function AppRouter() {
  const { pathname } = useLocation()
  const { direction, major } = useNavTransition(pathname)

  // 标签标题跟着路由走。放在这一层而不是每个页面各写一次：
  // 20 多个页面漏一个就会有个标签永远叫「北冥」，一处维护不会有遗漏。
  useEffect(() => {
    document.title = titleForPath(pathname)
  }, [pathname])

  return (
    <NavMajorContext.Provider value={major}>
    <Routes>
      {/* 无壳分支：首页自带全屏视差与固定顶栏；登录页是整屏活页册 */}
      <Route path={ROUTES.HOME} element={<HomePage />} />
      <Route path={ROUTES.LOGIN} element={<LoginPage />} />

      {/* 公开页 */}
      {shell(ROUTES.SEARCH, <SearchPage />, direction)}
      {shell(ROUTES.ANNOUNCEMENTS, ctx(<AnnouncementListPage />), direction)}
      {shell(ROUTES.ANNOUNCEMENT_DETAIL, <AnnouncementDetailPage />, direction)}
      {shell(ROUTES.GUIDES, ctx(<GuideListPage />), direction)}
      {shell(ROUTES.GUIDE_DETAIL, <GuideDetailPage />, direction)}
      {shell(ROUTES.RESOURCES, <ResourceListPage />, direction)}
      {shell(ROUTES.RESOURCE_DETAIL, <ResourceDetailPage />, direction)}
      {shell(ROUTES.SERVER_STATUS, <ServerStatusPage />, direction)}
      {shell(ROUTES.MEMBERS, ctx(<MemberListPage />), direction)}
      {shell(ROUTES.MEMBER_DETAIL, ctx(<MemberDetailPage />), direction)}
      {shell(ROUTES.MATERIALS, <MaterialListPage />, direction)}
      {shell(ROUTES.MATERIAL_DETAIL, <MaterialDetailPage />, direction)}
      {shell(ROUTES.MAP, <OnlineMapPage />, direction)}
      {shell(ROUTES.ACTIVITIES, <ActivityListPage />, direction)}
      {shell(ROUTES.ACTIVITY_DETAIL, <ActivityDetailPage />, direction)}
      {shell(ROUTES.CALENDAR, ctx(<CalendarPage />), direction)}
      {shell(ROUTES.CHANGELOG, ctx(<ChangelogPage />), direction)}
      {shell(ROUTES.CHANGELOG_DETAIL, <ChangelogDetailPage />, direction)}

      {/* 社区 —— 整块带 data-ctx-scope，右键走站内菜单。
          包在路由层而不是列表里：空态、加载态也要能右键，否则空白处又会掉回浏览器菜单。 */}
      {shell(ROUTES.BOARDS, ctx(<BoardListPage />), direction)}
      {shell(ROUTES.BOARD, ctx(<PostListPage />), direction)}
      {shell(ROUTES.TOPICS, ctx(<TopicsPage />), direction)}
      {shell(ROUTES.TOPIC, ctx(<TopicPostsPage />), direction)}
      {shell(ROUTES.POST, ctx(<PostDetailPage />), direction)}
      {shell(ROUTES.NEW_POST, ctx(<ProtectedRoute><NewPostPage /></ProtectedRoute>), direction)}
      {/* 投票：列表公开可看，发起要登录，详情公开（未登录也能看题目和选项）。
          静态段 /new 比 :pollId 先注册 —— React Router 本来就静态优先，写清楚是为了读的人。 */}
      {shell(ROUTES.NEW_POLL, ctx(<ProtectedRoute><NewPollPage /></ProtectedRoute>), direction)}
      {shell(ROUTES.POLL_DETAIL, ctx(<PollDetailPage />), direction)}
      {shell(ROUTES.POLLS, ctx(<PollListPage />), direction)}
      {/* 管理台：静态路径，别被 /community/boards/:boardId 抢走 */}
      {shell(ROUTES.COMMUNITY_MODERATION, ctx(<ProtectedRoute requiredRole="HELPER"><CommunityModerationPage /></ProtectedRoute>), direction)}

      {/* 用户中心 */}
      {/* /me 兜底（2026-12-08）：个人信息真实路径是 /me/profile，但 /me 一直落到 404
          （ROUTES 里没有 ME）。补一条 200 重定向，手输/旧链接都能落地。 */}
      <Route path="/me" element={<Navigate to={ROUTES.PROFILE} replace />} />
      {shellAccount(ROUTES.PROFILE, <ProtectedRoute><ProfilePage /></ProtectedRoute>, direction)}
      {shellAccount(ROUTES.MESSAGES, <ProtectedRoute><MessagesPage /></ProtectedRoute>, direction)}
      {shellAccount(ROUTES.NOTIFICATIONS, <ProtectedRoute><NotificationPage /></ProtectedRoute>, direction)}
      {shellAccount(ROUTES.SECURITY, <ProtectedRoute><SecurityPage /></ProtectedRoute>, direction)}
      {shell(ROUTES.ONBOARDING, <ProtectedRoute><OnboardingPage /></ProtectedRoute>, direction)}
      {shellAccount(ROUTES.MY_CONTENT, <ProtectedRoute><MyContentPage /></ProtectedRoute>, direction)}
      {shellAccount(ROUTES.MY_TICKETS, <ProtectedRoute><MyTicketsPage /></ProtectedRoute>, direction)}
      {shellAccount(ROUTES.MY_EXAMS, <ProtectedRoute><ExamPage /></ProtectedRoute>, direction)}
      {/* 2026-12-06 花蝉：「考核台应该有独立的页面，不能复用个人信息页」—— /exam 走站内普通壳，
          不再套 AccountLayout；/me/exams 仍是个人中心里的记录页。 */}
      {shell(ROUTES.EXAM, <ProtectedRoute><ExamPage standalone /></ProtectedRoute>, direction)}
      {/* 作答页无壳：进去之后没有顶栏侧栏，交卷才回考核台。 */}
      {bare(ROUTES.EXAM_TAKE, <ProtectedRoute><ExamTakePage /></ProtectedRoute>)}
      {shellAccount(ROUTES.MY_WHITELIST, <ProtectedRoute><WhitelistPage /></ProtectedRoute>, direction)}
      {shellAccount(ROUTES.MY_INVITATIONS, <ProtectedRoute requiredRole="ADMIN"><InvitationsPage /></ProtectedRoute>, direction)}
      {shellAccount(ROUTES.MY_ATTENDANCE, <ProtectedRoute><AttendancePage /></ProtectedRoute>, direction)}

      {/* 后台 */}
      {adminShell(ROUTES.ADMIN, <ProtectedRoute requiredRole="HELPER"><AdminOverviewPage /></ProtectedRoute>, direction)}
      {adminShell(ROUTES.ADMIN_TODOS, <ProtectedRoute requiredRole="HELPER"><AdminTodosPage /></ProtectedRoute>, direction)}
      {adminShell(ROUTES.ADMIN_MODULES, <ProtectedRoute requiredRole="HELPER"><AdminModulesPage /></ProtectedRoute>, direction)}
      {adminShell(ROUTES.ADMIN_MODULE, <ProtectedRoute requiredRole="HELPER"><AdminModuleDetailPage /></ProtectedRoute>, direction)}
      {adminShell(ROUTES.ADMIN_AUDIT_LOGS, <ProtectedRoute requiredRole="HELPER"><AdminAuditLogsPage /></ProtectedRoute>, direction)}
      {adminShell(ROUTES.ADMIN_SETTINGS, <ProtectedRoute requiredRole="HELPER"><AdminSettingsPage /></ProtectedRoute>, direction)}
      {adminShell(ROUTES.ADMIN_USERS, <ProtectedRoute requiredRole="HELPER"><AdminUsersPage /></ProtectedRoute>, direction)}
      {adminShell(ROUTES.ADMIN_CONTENT, <ProtectedRoute requiredRole="HELPER"><AdminContentPage /></ProtectedRoute>, direction)}
      {adminShell(ROUTES.ADMIN_APPROVALS, <ProtectedRoute requiredRole="HELPER"><AdminApprovalsPage /></ProtectedRoute>, direction)}
      {adminShell(ROUTES.ADMIN_INVITATIONS, <ProtectedRoute requiredRole="HELPER"><AdminInvitationsPage /></ProtectedRoute>, direction)}
      {adminShell(ROUTES.ADMIN_WHITELIST_DIRECT, <ProtectedRoute requiredRole="ADMIN"><AdminWhitelistDirectPage /></ProtectedRoute>, direction)}
      {adminShell(ROUTES.ADMIN_REPORTS, <ProtectedRoute requiredRole="HELPER"><AdminReportsPage /></ProtectedRoute>, direction)}
      {/* 守卫放 HELPER：侧栏对所有后台角色都显示这个入口，设成 ADMIN 会让 HELPER
          点进去直接 403。新建权限在页面内部按 hasRole('ADMIN') 收窄。 */}
      {adminShell(ROUTES.ADMIN_BOARDS, <ProtectedRoute requiredRole="HELPER"><AdminBoardsPage /></ProtectedRoute>, direction)}
      {/* 静态路径放在参数路径前面，避免 /admin/guides/feedback 被当成某篇指南的 id */}
      {adminShell(ROUTES.ADMIN_GUIDE_FEEDBACK, <ProtectedRoute requiredRole="HELPER"><AdminGuideFeedbackPage /></ProtectedRoute>, direction)}
      {adminShell(ROUTES.ADMIN_GUIDES, <ProtectedRoute requiredRole="HELPER"><AdminGuidesPage /></ProtectedRoute>, direction)}
      {adminShell(ROUTES.ADMIN_MATERIALS, <ProtectedRoute requiredRole="HELPER"><AdminMaterialsPage /></ProtectedRoute>, direction)}
      {adminShell(ROUTES.ADMIN_RESOURCES, <ProtectedRoute requiredRole="HELPER"><AdminResourcesPage /></ProtectedRoute>, direction)}
      {adminShell(ROUTES.ADMIN_EXAMS, <ProtectedRoute requiredRole="HELPER"><AdminExamsPage /></ProtectedRoute>, direction)}
      {adminShell(ROUTES.ADMIN_GUIDE_DETAIL, <ProtectedRoute requiredRole="HELPER"><AdminGuidesPage /></ProtectedRoute>, direction)}
      {adminShell(ROUTES.ADMIN_NOTIFICATIONS, <ProtectedRoute requiredRole="HELPER"><AdminNotificationsPage /></ProtectedRoute>, direction)}
      {adminShell(ROUTES.ADMIN_COMMENTS, <ProtectedRoute requiredRole="HELPER"><AdminCommentsPage /></ProtectedRoute>, direction)}

      {/* 运维 */}
      {shell(ROUTES.OPS, <ProtectedRoute requiredRole="HELPER"><OpsOverviewPage /></ProtectedRoute>, direction)}
      {shell(ROUTES.OPS_NODES, <ProtectedRoute requiredRole="HELPER"><OpsNodesPage /></ProtectedRoute>, direction)}
      {shell(ROUTES.OPS_ASSETS, <ProtectedRoute requiredRole="HELPER"><OpsAssetsPage /></ProtectedRoute>, direction)}
      {shell(ROUTES.OPS_NODE_DETAIL, <ProtectedRoute requiredRole="HELPER"><OpsNodeDetailPage /></ProtectedRoute>, direction)}
      {shell(ROUTES.OPS_TASKS, <ProtectedRoute requiredRole="HELPER"><OpsTasksPage /></ProtectedRoute>, direction)}
      {shell(ROUTES.OPS_TASK_NEW, <ProtectedRoute requiredRole="HELPER"><OpsTaskNewPage /></ProtectedRoute>, direction)}
      {shell(ROUTES.OPS_APPROVALS, <ProtectedRoute requiredRole="HELPER"><OpsApprovalsPage /></ProtectedRoute>, direction)}
      {shell(ROUTES.OPS_AUDIT_LOGS, <ProtectedRoute requiredRole="HELPER"><OpsAuditLogsPage /></ProtectedRoute>, direction)}
      {shell(ROUTES.OPS_SUMMARY, <ProtectedRoute requiredRole="HELPER"><OpsSummaryPage /></ProtectedRoute>, direction)}
      {shell(ROUTES.OPS_GATEWAY, <ProtectedRoute requiredRole="HELPER"><OpsGatewayPage /></ProtectedRoute>, direction)}
      {shell(ROUTES.OPS_FILES, <ProtectedRoute requiredRole="HELPER"><OpsFilesPage /></ProtectedRoute>, direction)}
      {shell(ROUTES.OPS_LOGS, <ProtectedRoute requiredRole="HELPER"><OpsLogsPage /></ProtectedRoute>, direction)}
      {shell(ROUTES.OPS_EXTENSIONS, <ProtectedRoute requiredRole="HELPER"><ExtensionsPage /></ProtectedRoute>, direction)}
      {shell(ROUTES.OPS_EXTENSION_DETAIL, <ProtectedRoute requiredRole="HELPER"><ExtensionDetailPage /></ProtectedRoute>, direction)}

      {/* 兜底：任何没匹配上的地址都落在这里。
          以前没有这条，地址打错时 <Routes> 渲染 null —— 整页空白连顶栏都没有，
          用户以为卡死、也退不回去（点「更新」点进 /changelog/:id 就是这个症状）。 */}
      <Route
        path="*"
        element={
          <AppShell pathname="/">
            <ShellRoute direction="lateral"><NotFoundPage /></ShellRoute>
          </AppShell>
        }
      />
    </Routes>
    </NavMajorContext.Provider>
  )
}
