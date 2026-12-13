import { describe, it, expect, vi, beforeEach } from 'vitest'
import { render, screen, fireEvent } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { OnlineMapPage } from './OnlineMapPage'

const provider = {
  providerId: 'provider-blue-main', displayName: 'Blue Main', healthStatus: 'ONLINE',
  publicBaseUrl: 'https://maps.example.com/blue-main', embedUrl: 'https://maps.example.com/blue-main/embed',
}
const world = {
  worldId: 'world-overworld', providerId: 'provider-blue-main', worldName: 'overworld',
  dimension: 'OVERWORLD', displayName: 'Overworld',
  bounds: { minX: -1000, maxX: 1000, minZ: -1000, maxZ: 1000 },
}
const layerA = { layerId: 'layer-main', worldId: 'world-overworld', displayName: '主图层', toggleable: true, defaultVisible: true }
const layerB = { layerId: 'layer-hidden', worldId: 'world-overworld', displayName: '隐藏层', toggleable: true, defaultVisible: false }
const marker = {
  markerId: 'marker-main', worldId: 'world-overworld', layerId: 'layer-main',
  title: 'Spawn', summary: 'Spawn point', position: { x: 0, y: 64, z: 0 },
}
const hiddenMarker = { markerId: 'marker-hidden', worldId: 'world-overworld', layerId: 'layer-hidden', title: '暗点' }
const region = {
  regionId: 'region-main', worldId: 'world-overworld', layerId: 'layer-main',
  title: 'Spawn Region', points: [{ x: 0, z: 0 }, { x: 20, z: 0 }, { x: 20, z: 20 }],
}

const getMapProviders = vi.fn(async () => [provider])
const getMapWorlds = vi.fn(async () => [world])
const getMapLayers = vi.fn(async () => [layerA, layerB])
const getMapMarkers = vi.fn(async () => [marker, hiddenMarker])
const getMapRegions = vi.fn(async () => [region])

vi.mock('../../api/modules/public', () => ({
  getMapProviders: () => getMapProviders(),
  getMapWorlds: () => getMapWorlds(),
  getMapLayers: () => getMapLayers(),
  getMapMarkers: () => getMapMarkers(),
  getMapRegions: () => getMapRegions(),
}))

const renderPage = () => render(<MemoryRouter><OnlineMapPage /></MemoryRouter>)

describe('在线地图', () => {
  beforeEach(() => {
    getMapProviders.mockImplementation(async () => [provider])
    getMapWorlds.mockImplementation(async () => [world])
    getMapLayers.mockImplementation(async () => [layerA, layerB])
    getMapMarkers.mockImplementation(async () => [marker, hiddenMarker])
    getMapRegions.mockImplementation(async () => [region])
  })

  it('按世界切页，并列出该世界的地标与区域', async () => {
    renderPage()
    expect(await screen.findByRole('tab', { name: /Overworld/ })).toBeTruthy()
    // 地标名同时出现在画布 title 和侧栏清单里
    expect(screen.getAllByText('Spawn').length).toBeGreaterThan(0)
    expect(screen.getByText(/共 1 个地标 · 1 个区域/)).toBeTruthy()
  })

  it('defaultVisible=false 的图层默认隐藏，里头的 marker 不进画布', async () => {
    renderPage()
    await screen.findByRole('tab', { name: /Overworld/ })

    const hiddenCheckbox = screen.getByRole('checkbox', { name: /隐藏层/ }) as HTMLInputElement
    expect(hiddenCheckbox.checked).toBe(false)
    expect(screen.queryByText('暗点')).toBeNull()
  })

  it('勾上原本隐藏的图层，里头的 marker 就出现了', async () => {
    renderPage()
    await screen.findByRole('tab', { name: /Overworld/ })

    fireEvent.click(screen.getByRole('checkbox', { name: /隐藏层/ }))

    expect(await screen.findByText('暗点')).toBeTruthy()
  })

  it('接口全挂时给错误态，而不是空白页', async () => {
    const boom = async () => { throw new Error('503') }
    getMapProviders.mockImplementation(boom as never)
    getMapWorlds.mockImplementation(boom as never)
    getMapLayers.mockImplementation(boom as never)
    getMapMarkers.mockImplementation(boom as never)
    getMapRegions.mockImplementation(boom as never)

    renderPage()
    expect(await screen.findByText(/地图暂时打不开/)).toBeTruthy()
  })

  it('没有世界时给空态，不渲染空画布', async () => {
    getMapWorlds.mockImplementation(async () => [])
    renderPage()
    expect(await screen.findByText('还没有可看的世界')).toBeTruthy()
    expect(screen.queryByRole('img', { name: '世界俯视图' })).toBeNull()
  })

  it('某一路接口挂了要明说是哪一路，不能装成「这里本来就没有」', async () => {
    getMapMarkers.mockImplementation((async () => {
      throw new Error('400 invalid pagination')
    }) as never)
    renderPage()

    await screen.findByRole('tab', { name: /Overworld/ })
    // 提示条必须点名「地标」，而不是让用户以为这个服一个地标都没有
    expect(await screen.findByRole('status')).toHaveTextContent(/地标没取到/)
    // 区域仍然正常渲染（分片降级互不牵连）
    expect(screen.getByText(/1 个区域/)).toBeTruthy()
  })
})
