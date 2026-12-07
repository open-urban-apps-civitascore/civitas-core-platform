import { render, screen } from '@testing-library/react'
import { NextIntlClientProvider } from 'next-intl'
import { describe, expect, it, vi } from 'vitest'

import { usePlatformFeatures } from '@/hooks/use-platform-features'
import messages from '@/messages/de.json'

import { ReadOnlyProvider } from '../../_hooks/use-pipeline-read-only'
import { PipelinePalette } from './PipelinePalette'

vi.mock('@/hooks/use-platform-features', () => ({
  usePlatformFeatures: vi.fn(),
}))

const renderPalette = () =>
  render(
    <NextIntlClientProvider locale="de" messages={messages}>
      <ReadOnlyProvider isReadOnly={false}>
        <PipelinePalette />
      </ReadOnlyProvider>
    </NextIntlClientProvider>,
  )

const visibleItemsByCategory = () =>
  Object.fromEntries(
    screen
      .getAllByRole('button')
      .map(header => [
        header.textContent,
        [...(header.parentElement?.querySelectorAll('[draggable]') ?? [])].map(
          item => item.lastElementChild?.firstElementChild?.textContent,
        ),
      ]),
  )

describe('PipelinePalette', () => {
  it('offers exactly start, end, cron, dataSource, mapping and the storage nodes, grouped by category', () => {
    vi.mocked(usePlatformFeatures).mockReturnValue({ isNgsiLdEnabled: true })
    renderPalette()

    expect(visibleItemsByCategory()).toEqual({
      Allgemein: ['Pipeline Start', 'Pipeline Ende'],
      Trigger: ['Geplanter Trigger'],
      Quellen: ['Datenquelle'],
      Transformation: ['Mapping'],
      Speicher: ['Sensordaten-Speicher', 'Geodaten-Speicher', 'NGSI-LD-Speicher'],
    })
  })

  it('does not offer the NGSI-LD storage when the platform has NGSI-LD switched off', () => {
    vi.mocked(usePlatformFeatures).mockReturnValue({ isNgsiLdEnabled: false })
    renderPalette()

    expect(visibleItemsByCategory().Speicher).toEqual(['Sensordaten-Speicher', 'Geodaten-Speicher'])
  })
})
