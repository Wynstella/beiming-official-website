/**
 * 邀请码后台测试：
 *   - CSV 表头与行数必须跟导出的记录一致，不能让管理员以为导了全部却只拿到一页
 *   - 状态筛选要把 status 参数带给后端，而不是在前端本地过滤
 *   - 使用记录走真实存在的 admin 接口，展示注册者对外 ID
 */
import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { render, screen, cleanup, fireEvent, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'

import { ApiError } from '../../types/api'
import type { InvitationRow } from './AdminInvitationsPage'

const rowActive: InvitationRow = {
  id: 'inv_1',
  codePrefix: 'BM-AAAA1111',
  type: 'PLAYER',
  status: 'ACTIVE',
  boundRoles: ['USER'],
  boundPermissions: [],
  maxUses: 10,
  usedCount: 3,
  expiresAt: '2026-12-31T00:00:00Z',
  createdBy: 'usr_owner',
  createdAt: '2026-11-20T08:00:00Z',
  disabledAt: null,
}

const rowExpired: InvitationRow = {
  id: 'inv_2',
  codePrefix: 'BM-BBBB2222',
  type: 'ADMIN',
  status: 'EXPIRED',
  boundRoles: ['ADMIN'],
  boundPermissions: [],
  maxUses: 1,
  usedCount: 0,
  expiresAt: '2026-11-01T00:00:00Z',
  createdBy: 'usr_owner',
  createdAt: '2026-10-01T08:00:00Z',
  disabledAt: null,
}

const getAdminInvitations = vi.fn(async (params?: Record<string, string | number | boolean | undefined>) => {
  if (params?.status === 'EXPIRED') {
    return { items: [rowExpired], page: 1, pageSize: 20, total: 1 }
  }
  return { items: [rowActive, rowExpired], page: 1, pageSize: 20, total: 2 }
})

const getInvitationUsageRecords = vi.fn(async (_invitationId: string, _params?: Record<string, string | number | boolean | undefined>) => ({
  items: [
    { publicId: '丙午-0007', registeredAt: '2026-11-25T09:30:00Z', status: 'ACTIVE' },
  ],
  page: 1,
  pageSize: 100,
  total: 1,
}))

const createInvitation = vi.fn(async (_body: unknown) => ({ rawCode: 'BM-TEST-CODE', invitation: { codePrefix: 'BM-TEST' } }))
const disableInvitation = vi.fn(async (_invitationId: string, _body: unknown) => ({}))

// 列表行的复制走 `/me/invitations` 取明文（admin 接口不给 code，见 docs/api-reference.md）。
// inv_1 是本人发的、有明文；inv_2 模拟「早期缺 code_value 的老码」，code 为 null。
const getMyInvitations = vi.fn(async (_page = 1, _pageSize = 20): Promise<{
  items: unknown[]
  page: number
  pageSize: number
  total: number
}> => ({
  items: [
    { id: 'inv_1', code: 'BM-AAAA1111-FULL', codePrefix: 'BM-AAAA1111', type: 'PLAYER', status: 'ACTIVE', maxUses: 10, usedCount: 3, remainingUses: 7, createdAt: '2026-11-20T08:00:00Z', expiresAt: '2026-12-31T00:00:00Z', disabledAt: null, usedBy: [] },
    { id: 'inv_2', code: null, codePrefix: 'BM-BBBB2222', type: 'ADMIN', status: 'EXPIRED', maxUses: 1, usedCount: 0, remainingUses: 1, createdAt: '2026-10-01T08:00:00Z', expiresAt: '2026-11-01T00:00:00Z', disabledAt: null, usedBy: [] },
  ],
  page: 1,
  pageSize: 20,
  total: 2,
}))

const writeClipboard = vi.fn(async (_text: string) => undefined)

vi.mock('../../api/modules/admin', () => ({
  getAdminInvitations: (params?: Record<string, string | number | boolean | undefined>) => getAdminInvitations(params),
  getInvitationUsageRecords: (invitationId: string, params?: Record<string, string | number | boolean | undefined>) =>
    getInvitationUsageRecords(invitationId, params),
  createInvitation: (body: unknown) => createInvitation(body),
  disableInvitation: (invitationId: string, body: unknown) => disableInvitation(invitationId, body),
}))

vi.mock('../../api/modules/account', () => ({
  getMyInvitations: (page?: number, pageSize?: number) => getMyInvitations(page, pageSize),
}))

import { AdminInvitationsPage } from './AdminInvitationsPage'

function readBlob(blob: Blob): Promise<string> {
  return new Promise((resolve) => {
    const reader = new FileReader()
    reader.onload = () => resolve(String(reader.result))
    reader.readAsText(blob)
  })
}

describe('AdminInvitationsPage 邀请码后台', () => {
  let capturedBlob: Blob | null = null
  let anchorClick: { mockRestore: () => void }

  beforeEach(() => {
    cleanup()
    capturedBlob = null
    getAdminInvitations.mockClear()
    getInvitationUsageRecords.mockClear()
    Object.defineProperty(URL, 'createObjectURL', {
      configurable: true,
      writable: true,
      value: (blob: Blob) => {
        capturedBlob = blob
        return 'blob:test'
      },
    })
    Object.defineProperty(URL, 'revokeObjectURL', {
      configurable: true,
      writable: true,
      value: () => undefined,
    })
    anchorClick = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined)
    // jsdom 没有剪贴板，被测代码调 navigator.clipboard.writeText 会抛。
    getMyInvitations.mockClear()
    writeClipboard.mockClear()
    Object.defineProperty(navigator, 'clipboard', {
      configurable: true,
      writable: true,
      value: { writeText: (text: string) => writeClipboard(text) },
    })
  })

  afterEach(() => {
    anchorClick.mockRestore()
  })

  it('点「导出 CSV」按当前筛选导出全部记录，表头与行数正确', async () => {
    render(<MemoryRouter><AdminInvitationsPage /></MemoryRouter>)
    await screen.findByText('BM-AAAA1111')

    fireEvent.click(screen.getByRole('button', { name: '导出 CSV' }))

    expect(await screen.findByText('已导出 2 条邀请码（当前筛选的全部记录）')).toBeTruthy()
    expect(anchorClick).toHaveBeenCalled()
    expect(capturedBlob).not.toBeNull()

    const text = await readBlob(capturedBlob as Blob)
    const lines = text.replace(/^\uFEFF/, '').trimEnd().split('\r\n')
    expect(lines[0]).toBe('码（前缀）,类型,状态,已用/上限,创建时间,过期时间')
    expect(lines).toHaveLength(3)
    expect(lines[1]).toContain('BM-AAAA1111')
    expect(lines[1]).toContain('3/10')
    expect(lines[2]).toContain('已过期')
  })

  it('状态筛选把 status 参数交给后端，并回到第一页', async () => {
    render(<MemoryRouter><AdminInvitationsPage /></MemoryRouter>)
    await screen.findByText('BM-AAAA1111')

    fireEvent.change(screen.getByLabelText('按状态筛选'), { target: { value: 'EXPIRED' } })

    await waitFor(() => {
      expect(getAdminInvitations).toHaveBeenCalledWith({ page: 1, pageSize: 20, status: 'EXPIRED' })
    })
    expect(await screen.findByText('BM-BBBB2222')).toBeTruthy()
  })

  it('展开使用记录时读取 admin 接口并显示注册者对外 ID', async () => {
    render(<MemoryRouter><AdminInvitationsPage /></MemoryRouter>)
    await screen.findByText('BM-AAAA1111')

    fireEvent.click(screen.getAllByRole('button', { name: '使用记录' })[0])

    await waitFor(() => {
      expect(getInvitationUsageRecords).toHaveBeenCalledWith('inv_1', { page: 1, pageSize: 100 })
    })
    expect(await screen.findByText('丙午-0007')).toBeTruthy()
  })

  it('列表加载失败时显示错误并可重试，不把失败伪装成空列表', async () => {
    getAdminInvitations.mockRejectedValueOnce(new ApiError(42001, 'forbidden'))
    render(<MemoryRouter><AdminInvitationsPage /></MemoryRouter>)

    expect(await screen.findByText(/没有查看邀请码的权限/)).toBeTruthy()
    expect(screen.queryByText('没有符合条件的邀请码')).toBeNull()
  })

  it('网络失败时给出重试按钮，重试后恢复列表', async () => {
    getAdminInvitations.mockRejectedValueOnce(Object.assign(new Error('boom'), { code: -1 }))
    render(<MemoryRouter><AdminInvitationsPage /></MemoryRouter>)

    expect(await screen.findByText(/网络异常/)).toBeTruthy()
    fireEvent.click(screen.getByRole('button', { name: '重试' }))
    expect(await screen.findByText('BM-AAAA1111')).toBeTruthy()
  })

  it('创建成功后显示一次性明文码（rawCode），而不是只说「已创建」', async () => {
    render(<MemoryRouter><AdminInvitationsPage /></MemoryRouter>)
    await screen.findByText('BM-AAAA1111')

    fireEvent.click(screen.getByRole('button', { name: '新建邀请码' }))
    fireEvent.change(screen.getByPlaceholderText('例如：给新加入的成员发码'), {
      target: { value: '给新成员发码' },
    })
    fireEvent.click(screen.getByRole('button', { name: '创建' }))

    expect(await screen.findByText(/BM-TEST-CODE/)).toBeTruthy()
    expect(screen.getByText(/只显示这一次/)).toBeTruthy()
    expect(createInvitation).toHaveBeenCalledWith(
      expect.objectContaining({ type: 'PLAYER', maxUses: 10, reason: '给新成员发码' }),
    )
  })

  /**
   * 2026-12-15 花蝉报：「邀请码界面没办法直接复制已经生成的」。
   *
   * 根因不是少个按钮，是码只活在一行绿色提示文字里（`已生成邀请码：XXX`），
   * 唯一保存方式是手动选中那串字，关掉就再也看不到。
   * 这里钉住「创建成功后有可复制的呈现」。
   */
  it('创建成功后的新码带复制按钮，点一下把明文写进剪贴板', async () => {
    render(<MemoryRouter><AdminInvitationsPage /></MemoryRouter>)
    await screen.findByText('BM-AAAA1111')

    fireEvent.click(screen.getByRole('button', { name: '新建邀请码' }))
    fireEvent.change(screen.getByPlaceholderText('例如：给新加入的成员发码'), {
      target: { value: '给新成员发码' },
    })
    fireEvent.click(screen.getByRole('button', { name: '创建' }))

    const plain = await screen.findByText('BM-TEST-CODE')
    expect(plain).toBeTruthy()

    // 新码卡片上的复制按钮（不是列表里的）
    const copyButtons = screen.getAllByRole('button', { name: /复制/ })
    expect(copyButtons.length).toBeGreaterThan(0)
    fireEvent.click(copyButtons[0])

    await waitFor(() => expect(writeClipboard).toHaveBeenCalledWith('BM-TEST-CODE'))
    expect(await screen.findByText('已复制')).toBeTruthy()
  })

  /**
   * 列表里的码只有前缀（admin 接口不返回明文，安全口径见 docs/api-reference.md），
   * 所以每行的复制必须去 `/me/invitations` 按 id 取明文 —— 那条路只放行 createdBy 本人，
   * 因此「能复制到的」严格等于「自己发出的」，别人的码仍然只有前缀。
   */
  it('列表每行能复制自己发出的码：按 id 从 /me 取明文，不在 admin 接口里塞 code', async () => {
    render(<MemoryRouter><AdminInvitationsPage /></MemoryRouter>)
    await screen.findByText('BM-AAAA1111')

    fireEvent.click(screen.getAllByRole('button', { name: '复制码' })[0])

    await waitFor(() => expect(getMyInvitations).toHaveBeenCalled())
    await waitFor(() => expect(writeClipboard).toHaveBeenCalledWith('BM-AAAA1111-FULL'))
    expect(await screen.findByText('已复制')).toBeTruthy()
    // admin 列表本身不含 code —— 复制能成是因为走了 /me，而不是列表偷偷给了明文
    expect(JSON.stringify(rowActive)).not.toContain('code":')
  })

  it('没有留存明文的码点复制时如实说明，不拿前缀冒充完整码', async () => {
    render(<MemoryRouter><AdminInvitationsPage /></MemoryRouter>)
    await screen.findByText('BM-BBBB2222')

    // 第二行 inv_2 的 /me 数据 code 为 null（早期只存前缀的老码）
    fireEvent.click(screen.getAllByRole('button', { name: '复制码' })[1])

    expect(await screen.findByText(/没有留存明文/)).toBeTruthy()
    expect(writeClipboard).not.toHaveBeenCalled()
  })

  /**
   * 2026-12-15 真机点出来的：后台列表里大部分码是**别人发的**（比如 ADMIN 看 OWNER 发的），
   * 这些码在 `/me` 里根本不存在。原来一律报「早期发放的码只保留了前缀」，
   * 把「你无权拿」说成「系统没存」，管理员会以为数据丢了。两种原因必须分开报。
   */
  it('别人的码点复制时说是「不是你发放的」，不许谎称没存明文', async () => {
    getMyInvitations.mockResolvedValueOnce({ items: [rowExpired], page: 1, pageSize: 100, total: 1 })
    render(<MemoryRouter><AdminInvitationsPage /></MemoryRouter>)
    await screen.findByText('BM-AAAA1111')

    // 第一行 inv_1 不在 /me 列表里（/me 只有 inv_2）
    fireEvent.click(screen.getAllByRole('button', { name: '复制码' })[0])

    expect(await screen.findByText(/不是你发放的/)).toBeTruthy()
    expect(screen.queryByText(/没有留存明文/)).toBeNull()
    expect(writeClipboard).not.toHaveBeenCalled()
  })

  it('去 /me 取明文失败时如实报错，不把前缀当完整码塞进剪贴板', async () => {
    getMyInvitations.mockRejectedValueOnce(new ApiError(43101, 'not found'))
    render(<MemoryRouter><AdminInvitationsPage /></MemoryRouter>)
    await screen.findByText('BM-AAAA1111')

    fireEvent.click(screen.getAllByRole('button', { name: '复制码' })[0])

    expect(await screen.findByText(/复制失败/)).toBeTruthy()
    expect(writeClipboard).not.toHaveBeenCalled()
  })

  it('创建失败时显示可读原因（例如 ADMIN 码需 OWNER）', async () => {
    createInvitation.mockRejectedValueOnce(new ApiError(42102, 'only owner'))
    render(<MemoryRouter><AdminInvitationsPage /></MemoryRouter>)
    await screen.findByText('BM-AAAA1111')

    fireEvent.click(screen.getByRole('button', { name: '新建邀请码' }))
    fireEvent.change(screen.getByPlaceholderText('例如：给新加入的成员发码'), {
      target: { value: '给管理员发码' },
    })
    fireEvent.click(screen.getByRole('button', { name: '创建' }))

    expect(await screen.findByText(/只有 OWNER 才能发放 ADMIN 邀请码/)).toBeTruthy()
  })
})
