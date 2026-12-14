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

// A sink node is offered only while an active Data storage of its type exists, and the node's label
// is that storage's name. Provide one storage per type so every sink node is offered.
const storageNames: Record<string, string> = {
  FROST: 'Mein Sensordaten-Speicher',
  POSTGIS: 'Mein Geodaten-Speicher',
  NGSI_LD: 'Mein NGSI-Speicher',
}

vi.mock('../../_hooks/use-dataset-storages', () => ({
  useDatasetStorages: () => ({
    activeDataSinkOfType: (type: string) => (storageNames[type] ? { name: storageNames[type] } : undefined),
  }),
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
      Speicher: ['Mein Sensordaten-Speicher', 'Mein Geodaten-Speicher', 'Mein NGSI-Speicher'],
    })
  })

  it('does not offer the NGSI-LD storage when the platform has NGSI-LD switched off', () => {
    vi.mocked(usePlatformFeatures).mockReturnValue({ isNgsiLdEnabled: false })
    renderPalette()

    expect(visibleItemsByCategory().Speicher).toEqual(['Mein Sensordaten-Speicher', 'Mein Geodaten-Speicher'])
  })
})
