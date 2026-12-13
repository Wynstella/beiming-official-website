import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen } from '@testing-library/react'
import { GuideChannelsCard } from './GuideChannelsCard'

const qq = {
  channelId: 'channel-qq', name: 'Player QQ Group', type: 'QQ_GROUP', purpose: 'player group',
  entryUrl: 'https://example.com/qq', entryHint: '群号 123456', joinCondition: '先看群规',
  rules: ['友好聊天', '不发广告'], status: 'ENABLED', visibility: 'PUBLIC', sortOrder: 20,
}
const oopz = {
  channelId: 'channel-oopz', name: 'Oopz Channel', type: 'OOPZ', purpose: 'voice chat',
  entryUrl: 'https://example.com/oopz', status: 'ENABLED', visibility: 'PUBLIC', sortOrder: 10,
}
const archived = {
  channelId: 'channel-old', name: '停用的群', type: 'QQ_GROUP', status: 'ARCHIVED',
  visibility: 'PUBLIC', entryUrl: 'https://example.com/old',
}

const getExternalChannels = vi.fn(async () => ({ items: [qq, oopz, archived] }))
vi.mock('../../api/modules/public', () => ({
  getExternalChannels: () => getExternalChannels(),
}))

describe('指南页交流入口', () => {
  beforeEach(() => {
    getExternalChannels.mockImplementation(async () => ({ items: [qq, oopz, archived] }))
  })

  it('列出启用的渠道，带上类型标签和进群方式', async () => {
    render(<GuideChannelsCard />)

    expect(await screen.findByText('有疑问？来群里问')).toBeTruthy()
    expect(screen.getByText('Player QQ Group')).toBeTruthy()
    expect(screen.getByText('QQ 群')).toBeTruthy()
    expect(screen.getByText('群号 123456')).toBeTruthy()
    expect(screen.getByText('友好聊天 · 不发广告')).toBeTruthy()
  })

  it('停用/归档的渠道不显示', async () => {
    render(<GuideChannelsCard />)
    await screen.findByText('Player QQ Group')

    expect(screen.queryByText('停用的群')).toBeNull()
  })

  it('按 sortOrder 排（Oopz 在 QQ 群前面）', async () => {
    render(<GuideChannelsCard />)
    await screen.findByText('Player QQ Group')

    const names = screen.getAllByText(/^(Oopz Channel|Player QQ Group)$/).map((el) => el.textContent)
    expect(names[0]).toBe('Oopz Channel')
  })

  it('接口挂了要明说，不能装作「这个项目没有群」', async () => {
    getExternalChannels.mockImplementation((async () => {
      throw new Error('502')
    }) as never)
    render(<GuideChannelsCard />)

    expect(await screen.findByRole('status')).toHaveTextContent(/交流入口暂时取不到/)
  })

  it('没有渠道时不渲染', async () => {
    getExternalChannels.mockImplementation(async () => ({ items: [] }))
    const { container } = render(<GuideChannelsCard />)

    await new Promise((r) => setTimeout(r, 30))
    expect(container.textContent).toBe('')
  })
})
