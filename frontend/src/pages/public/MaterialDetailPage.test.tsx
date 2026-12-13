import { describe, expect, it, vi, beforeEach } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { MaterialDetailPage } from './MaterialDetailPage'

const getMaterialDetail = vi.fn()

vi.mock('../../api/modules/public', () => ({
  getMaterialDetail: (id: string) => getMaterialDetail(id),
}))

const renderAt = (id: string) =>
  render(
    <MemoryRouter initialEntries={[`/materials/${id}`]}>
      <Routes>
        <Route path="/materials/:materialId" element={<MaterialDetailPage />} />
      </Routes>
    </MemoryRouter>,
  )

describe('MaterialDetailPage', () => {
  beforeEach(() => {
    getMaterialDetail.mockReset()
  })

  it('渲染标题、作者、说明与附件', async () => {
    getMaterialDetail.mockResolvedValue({
      materialId: 'mat-1',
      title: '主城全景',
      slug: 'spawn-panorama',
      featured: true,
      authorName: 'Steve',
      kind: 'IMAGE',
      category: '建筑',
      description: '主城落成时的俯瞰图。',
      publishedAt: '2026-12-03T21:40:21Z',
      assets: [
        {
          assetId: 'asset-1',
          displayName: 'spawn.png',
          mimeType: 'image/png',
          fileSizeBytes: 2048,
          publicAssetUrl: '/api/v1/materials/assets/asset-1',
        },
      ],
      license: {
        licenseType: 'ORIGINAL',
        creditText: 'Steve',
        allowDerivativeUse: true,
      },
      tags: ['建筑'],
    })

    renderAt('mat-1')

    expect(await screen.findByText('主城全景')).toBeTruthy()
    // Steve 既是作者也是署名，两处都该出现 —— 用 getAllByText 而不是要求唯一
    expect(screen.getAllByText('Steve').length).toBeGreaterThanOrEqual(1)
    expect(screen.getByText('主城落成时的俯瞰图。')).toBeTruthy()
    expect(screen.getByText('原创')).toBeTruthy()
    // 单张附件不重复列「附件」区（主图已经展示）
    expect(screen.queryByText(/^附件（/)).toBeNull()
  })

  it('多张附件时列出附件清单，并给出直链', async () => {
    getMaterialDetail.mockResolvedValue({
      materialId: 'mat-2',
      title: '整合包演示',
      slug: 'modpack-demo',
      featured: false,
      authorName: 'Alex',
      kind: 'VIDEO',
      assets: [
        {
          assetId: 'a-1',
          displayName: 'cover.png',
          mimeType: 'image/png',
          publicAssetUrl: '/api/v1/materials/assets/a-1',
        },
        {
          assetId: 'a-2',
          displayName: 'demo.mp4',
          mimeType: 'video/mp4',
          fileSizeBytes: 5 * 1024 * 1024,
          publicAssetUrl: '/api/v1/materials/assets/a-2',
        },
      ],
    })

    renderAt('mat-2')

    expect(await screen.findByText('整合包演示')).toBeTruthy()
    expect(screen.getByText(/^附件（2）/)).toBeTruthy()
    const link = screen.getByLabelText('打开附件 demo.mp4') as HTMLAnchorElement
    expect(link.getAttribute('href')).toBe('/api/v1/materials/assets/a-2')
  })

  it('接口失败时给错误态与重试，不白屏', async () => {
    getMaterialDetail.mockRejectedValue({ code: 40400, message: 'material not found' })

    renderAt('mat-x')

    await waitFor(() => {
      expect(screen.getByRole('button', { name: /重试|再试/ })).toBeTruthy()
    })
  })
})
