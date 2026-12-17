import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { NextIntlClientProvider } from 'next-intl'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { usePlatformFeatures } from '@/hooks/use-platform-features'
import messages from '@/messages/de.json'
import { DATASINK_STATUS } from '@/types/datasinks'

import { ReadOnlyProvider } from '../../_hooks/use-pipeline-read-only'
import { PipelinePalette } from './PipelinePalette'

const { mockAddStorageNodeAtCentre, mockMutateAsync, mockPermissions, mockEditor } = vi.hoisted(() => ({
  mockAddStorageNodeAtCentre: vi.fn(),
  mockMutateAsync: vi.fn(),
  mockPermissions: { canEditDataStorages: false, canReadDatastructures: true },
  mockEditor: { pipeline: {} as object | null },
}))

vi.mock('@/hooks/use-platform-features', () => ({
  usePlatformFeatures: vi.fn(),
}))

vi.mock('next/navigation', () => ({
  useParams: () => ({ datasetId: 'ds-1' }),
}))

vi.mock('@/hooks/use-dataset-permissions', () => ({
  useDatasetPermissionsById: () => mockPermissions,
}))

vi.mock('../../_hooks/use-active-pipeline', () => ({
  useActivePipeline: () => ({ pipeline: mockEditor.pipeline, addStorageNodeAtCentre: mockAddStorageNodeAtCentre }),
}))

vi.mock('@/app/services/api/datasets/datasinks/clientRequests', () => ({
  DATASINKS_QUERY_KEY: 'datasinks',
  useCreateDataSink: () => ({ mutateAsync: mockMutateAsync, isPending: false }),
  useUpdateDataSink: () => ({ mutateAsync: vi.fn(), isPending: false }),
}))

vi.mock('sonner', () => ({
  toast: { success: vi.fn(), error: vi.fn() },
}))

// A sink node is offered only while an active Data storage of its type exists, and the node's label
// is that storage's name.
const ALL_STORAGE_NAMES: Record<string, string> = {
  FROST: 'Mein Sensordaten-Speicher',
  POSTGIS: 'Mein Geodaten-Speicher',
  NGSI_LD: 'Mein NGSI-Speicher',
}
let mockStorageNames: Record<string, string> = ALL_STORAGE_NAMES
let mockIsStorageListLoaded = true

vi.mock('../../_hooks/use-dataset-storages', () => ({
  useDatasetStorages: () => ({
    dataSinks: Object.entries(mockStorageNames).map(([type, name]) => ({
      id: `${type}-1`,
      dataSinkType: type,
      status: DATASINK_STATUS.CONFIGURED,
      name,
    })),
    activeDataSinkOfType: (type: string) => (mockStorageNames[type] ? { name: mockStorageNames[type] } : undefined),
    isLoaded: mockIsStorageListLoaded,
  }),
}))

const texts = messages.dataStorages

const renderPalette = (isReadOnly = false) =>
  render(
    <QueryClientProvider client={new QueryClient()}>
      <NextIntlClientProvider locale="de" messages={messages}>
        <ReadOnlyProvider isReadOnly={isReadOnly}>
          <PipelinePalette />
        </ReadOnlyProvider>
      </NextIntlClientProvider>
    </QueryClientProvider>,
  )

const categoryHeaders = () => screen.getAllByRole('button').filter(button => button.textContent !== texts.createButton)

const visibleItemsByCategory = () =>
  Object.fromEntries(
    categoryHeaders().map(header => [
      header.textContent,
      [...(header.parentElement?.querySelectorAll('[draggable]') ?? [])].map(
        item => item.lastElementChild?.firstElementChild?.textContent,
      ),
    ]),
  )

const createStorageButton = () => screen.queryByRole('button', { name: texts.createButton })

describe('PipelinePalette', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    vi.mocked(usePlatformFeatures).mockReturnValue({ isNgsiLdEnabled: true })
    mockPermissions.canEditDataStorages = false
    mockStorageNames = ALL_STORAGE_NAMES
    mockIsStorageListLoaded = true
    mockEditor.pipeline = { id: 'pipeline-1', nodes: [], edges: [] }
    mockMutateAsync.mockResolvedValue({ data: { id: 'sink-1', dataSinkType: 'FROST' } })
  })

  it('offers exactly start, end, cron, dataSource, mapping and the storage nodes, grouped by category', () => {
    renderPalette()

    expect(visibleItemsByCategory()).toEqual({
      Allgemein: ['Pipeline Start', 'Pipeline Ende'],
      Trigger: ['Geplanter Trigger'],
      Quellen: ['Datenquelle'],
      Transformation: ['Mapping'],
      Senken: ['Mein Sensordaten-Speicher', 'Mein Geodaten-Speicher', 'Mein NGSI-Speicher'],
    })
  })

  it('does not offer the NGSI-LD storage when the platform has NGSI-LD switched off', () => {
    vi.mocked(usePlatformFeatures).mockReturnValue({ isNgsiLdEnabled: false })
    renderPalette()

    expect(visibleItemsByCategory().Senken).toEqual(['Mein Sensordaten-Speicher', 'Mein Geodaten-Speicher'])
  })

  it('shows the sinks category even while the Dataset has no storage', () => {
    mockStorageNames = {}
    renderPalette()

    expect(visibleItemsByCategory().Senken).toEqual([])
  })

  describe('create storage menu', () => {
    beforeEach(() => {
      mockPermissions.canEditDataStorages = true
      mockStorageNames = { POSTGIS: 'Mein Geodaten-Speicher' }
    })

    it('shows the menu in the sinks category with the right to edit storages', () => {
      renderPalette()
      const sinksCategory = categoryHeaders().find(header => header.textContent === 'Senken')?.parentElement
      expect(sinksCategory).toContainElement(createStorageButton())
    })

    it('hides the menu without the right to edit storages', () => {
      mockPermissions.canEditDataStorages = false
      renderPalette()
      expect(createStorageButton()).not.toBeInTheDocument()
    })

    it('hides the menu in read-only mode', () => {
      renderPalette(true)
      expect(createStorageButton()).not.toBeInTheDocument()
    })

    it('hides the menu while the storage list is not loaded', () => {
      mockIsStorageListLoaded = false
      renderPalette()
      expect(createStorageButton()).not.toBeInTheDocument()
    })

    it('hides the menu while no pipeline is open', () => {
      mockEditor.pipeline = null
      renderPalette()
      expect(createStorageButton()).not.toBeInTheDocument()
    })

    it('adds the node of the created storage in the centre of the canvas', async () => {
      renderPalette()
      await userEvent.click(createStorageButton()!)
      await userEvent.click(screen.getByRole('menuitem', { name: new RegExp(`^${texts.types.FROST}`) }))
      await userEvent.type(screen.getByRole('textbox', { name: /^Name/ }), 'Test Storage 1')
      await userEvent.click(screen.getByRole('button', { name: texts.modal.create }))

      await waitFor(() => expect(mockAddStorageNodeAtCentre).toHaveBeenCalledWith('FROST'))
      expect(mockAddStorageNodeAtCentre).toHaveBeenCalledTimes(1)
    })
  })
})
