import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { NextIntlClientProvider } from 'next-intl'
import { beforeAll, describe, expect, it, vi } from 'vitest'

import messages from '@/messages/de.json'
import { type DataSink, DATASINK_STATUS, DATASINK_TYPES } from '@/types/datasinks'

import { DataStorageMenu } from './DataStorageMenu'

vi.mock('@/app/services/api/datasets/datasinks/clientRequests', () => ({
  DATASINKS_QUERY_KEY: 'datasinks',
  useCreateDataSink: () => ({ mutateAsync: vi.fn(), isPending: false }),
  useUpdateDataSink: () => ({ mutateAsync: vi.fn(), isPending: false }),
}))

vi.mock('@/hooks/use-dataset-permissions', () => ({
  useDatasetPermissionsById: () => ({ canReadDatastructures: true }),
}))

vi.mock('@/app/services/api/pipelines/clientRequests', () => ({
  PIPELINES_QUERY_KEY: 'pipelines',
  useGetPipelines: () => ({ data: { data: [] } }),
}))

beforeAll(() => {
  Element.prototype.hasPointerCapture = vi.fn(() => false)
  Element.prototype.scrollIntoView = vi.fn()
})

const texts = messages.dataStorages

const storage = {
  id: 'sink-frost',
  dataSetId: 'dataset-1',
  name: 'Test Storage 1',
  description: 'Holds sensor data',
  pipelineIds: [],
  dataSinkType: DATASINK_TYPES.FROST,
  status: DATASINK_STATUS.PROVISIONED,
  inUseByPipeline: false,
  inUseByLayer: false,
  configuration: { tables: [], entityTypes: [] },
  createdAt: '2026-01-01',
  modifiedAt: '2026-01-01',
} satisfies DataSink

const renderMenu = () =>
  render(
    <QueryClientProvider client={new QueryClient()}>
      <NextIntlClientProvider locale="de" messages={messages}>
        <DataStorageMenu datasetId="dataset-1" dataSink={storage} />
      </NextIntlClientProvider>
    </QueryClientProvider>,
  )

const menuButton = () => screen.getByRole('button', { name: 'Aktionen für Test Storage 1' })

describe('DataStorageMenu', () => {
  it('opens the edit modal of the storage filled with its values', async () => {
    renderMenu()
    await userEvent.click(menuButton())
    await userEvent.click(screen.getByRole('menuitem', { name: texts.actions.edit }))

    expect(screen.getByRole('heading', { name: 'Sensordaten-Speicher bearbeiten' })).toBeInTheDocument()
    expect(screen.getByRole('textbox', { name: /^Name\s*\*$/ })).toHaveValue('Test Storage 1')
    expect(screen.getByRole('textbox', { name: /^Beschreibung/ })).toHaveValue('Holds sensor data')
  })

  it('gives the focus back to the menu button when the modal closes', async () => {
    renderMenu()
    await userEvent.click(menuButton())
    await userEvent.click(screen.getByRole('menuitem', { name: texts.actions.edit }))
    await userEvent.click(screen.getByRole('button', { name: 'Abbrechen' }))

    expect(menuButton()).toHaveFocus()
  })
})
