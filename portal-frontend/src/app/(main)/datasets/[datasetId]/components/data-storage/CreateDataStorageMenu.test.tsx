import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { NextIntlClientProvider } from 'next-intl'
import { createRef } from 'react'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import messages from '@/messages/de.json'
import { DataSink, DATASINK_STATUS, DATASINK_TYPES, DataSinkType } from '@/types/datasinks'

import { CreateDataStorageMenu } from './CreateDataStorageMenu'

const { mockMutateAsync } = vi.hoisted(() => ({ mockMutateAsync: vi.fn() }))

vi.mock('@/app/services/api/datasets/datasinks/clientRequests', () => ({
  DATASINKS_QUERY_KEY: 'datasinks',
  useCreateDataSink: () => ({ mutateAsync: mockMutateAsync, isPending: false }),
  useUpdateDataSink: () => ({ mutateAsync: vi.fn(), isPending: false }),
}))

vi.mock('sonner', () => ({
  toast: { success: vi.fn(), error: vi.fn() },
}))

let mockNgsiLdEnabled = true
vi.mock('@/hooks/use-platform-features', () => ({
  usePlatformFeatures: () => ({ isNgsiLdEnabled: mockNgsiLdEnabled }),
}))

let mockCanReadDatastructures = true
vi.mock('@/hooks/use-dataset-permissions', () => ({
  useDatasetPermissionsById: () => ({ canReadDatastructures: mockCanReadDatastructures }),
}))

// The NGSI-LD modal shows an entity type block with a Data structure picker.
vi.mock('@/app/services/api/datastructures/clientRequests', () => ({
  useGetDatastructures: () => ({ data: undefined, isFetching: false }),
}))
vi.mock('@/app/services/api/datastructures/versions/clientRequests', () => ({
  useGetDatastructureVersion: () => ({ data: undefined }),
}))
vi.mock('@/hooks/use-permissions', () => ({
  usePermissions: () => ({ hasPermission: () => true }),
}))
vi.mock('@/hooks/use-query-params', () => ({
  useQueryParams: () => ({ getApiRequestParams: () => new URLSearchParams() }),
}))
vi.mock('next/navigation', () => ({
  useRouter: () => ({ push: vi.fn(), replace: vi.fn() }),
  useSearchParams: () => new URLSearchParams(),
  usePathname: () => '/',
}))

const texts = messages.dataStorages
const titleRef = createRef<HTMLHeadingElement>()

const storage = (dataSinkType: DataSinkType, status: DataSink['status'] = DATASINK_STATUS.CONFIGURED) =>
  ({ id: `${dataSinkType}-1`, dataSinkType, status, name: 'Storage 1' }) as DataSink

const menu = (dataSinks: DataSink[]) => (
  <QueryClientProvider client={new QueryClient()}>
    <NextIntlClientProvider locale="de" messages={messages}>
      <h4 ref={titleRef} tabIndex={-1}>
        Storages
      </h4>
      <CreateDataStorageMenu datasetId="ds-1" dataSinks={dataSinks} fallbackFocusRef={titleRef} variant="header" />
    </NextIntlClientProvider>
  </QueryClientProvider>
)

const renderMenu = (dataSinks: DataSink[] = []) => render(menu(dataSinks))

const menuButton = () => screen.queryByRole('button', { name: texts.createButton })
const openMenu = () => userEvent.click(menuButton()!)
const menuItem = (type: DataSinkType) => screen.queryByRole('menuitem', { name: new RegExp(`^${texts.types[type]}`) })
const modalTitle = (type: DataSinkType) =>
  screen.queryByRole('heading', { name: texts.modal.createTitle.replace('{type}', texts.types[type]) })

describe('CreateDataStorageMenu', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mockNgsiLdEnabled = true
    mockCanReadDatastructures = true
    mockMutateAsync.mockResolvedValue({ data: { id: 'sink-1' } })
  })

  it('offers every type with its subtitle, in this order, while the Dataset has no storage', async () => {
    renderMenu()
    await openMenu()
    expect(screen.getByText(texts.selectType)).toBeInTheDocument()
    expect(screen.getAllByRole('menuitem').map(item => item.textContent)).toEqual([
      `${texts.types.FROST}${texts.typeSubtitles.FROST}`,
      `${texts.types.POSTGIS}${texts.typeSubtitles.POSTGIS}`,
      `${texts.types.NGSI_LD}${texts.typeSubtitles.NGSI_LD}`,
    ])
  })

  it('offers only the types the Dataset has no storage of', async () => {
    renderMenu([storage(DATASINK_TYPES.FROST)])
    await openMenu()
    expect(menuItem(DATASINK_TYPES.FROST)).not.toBeInTheDocument()
    expect(menuItem(DATASINK_TYPES.NGSI_LD)).toBeInTheDocument()
  })

  it('does not offer a type whose storage is scheduled for deletion', async () => {
    renderMenu([storage(DATASINK_TYPES.FROST, DATASINK_STATUS.SCHEDULED_FOR_DELETION)])
    await openMenu()
    expect(menuItem(DATASINK_TYPES.FROST)).not.toBeInTheDocument()
  })

  it('offers the NGSI type only while the NGSI-LD feature is on', async () => {
    mockNgsiLdEnabled = false
    renderMenu()
    await openMenu()
    expect(menuItem(DATASINK_TYPES.FROST)).toBeInTheDocument()
    expect(menuItem(DATASINK_TYPES.NGSI_LD)).not.toBeInTheDocument()
  })

  it('offers the Geospatial and the NGSI type only with the right to read Data structures', async () => {
    mockCanReadDatastructures = false
    renderMenu()
    await openMenu()
    expect(menuItem(DATASINK_TYPES.FROST)).toBeInTheDocument()
    expect(menuItem(DATASINK_TYPES.POSTGIS)).not.toBeInTheDocument()
    expect(menuItem(DATASINK_TYPES.NGSI_LD)).not.toBeInTheDocument()
  })

  it('hides the button when no type is left', () => {
    renderMenu([storage(DATASINK_TYPES.FROST), storage(DATASINK_TYPES.POSTGIS), storage(DATASINK_TYPES.NGSI_LD)])
    expect(menuButton()).not.toBeInTheDocument()
  })

  it('hides the button when the only offered type exists and Data structures may not be read', () => {
    mockCanReadDatastructures = false
    renderMenu([storage(DATASINK_TYPES.FROST)])
    expect(menuButton()).not.toBeInTheDocument()
  })

  it('opens the create modal for the selected type and closes it on cancel', async () => {
    renderMenu()
    await openMenu()
    await userEvent.click(menuItem(DATASINK_TYPES.NGSI_LD)!)
    expect(modalTitle(DATASINK_TYPES.NGSI_LD)).toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: 'Abbrechen' }))
    expect(modalTitle(DATASINK_TYPES.NGSI_LD)).not.toBeInTheDocument()
  })

  it('moves the focus to the fallback when the last type was created and the button disappears', async () => {
    mockCanReadDatastructures = false
    const { rerender } = renderMenu()
    await openMenu()
    await userEvent.click(menuItem(DATASINK_TYPES.FROST)!)
    await userEvent.type(screen.getByRole('textbox', { name: /^Name/ }), 'Test Storage 1')
    await userEvent.click(screen.getByRole('button', { name: texts.modal.create }))
    await waitFor(() => expect(modalTitle(DATASINK_TYPES.FROST)).not.toBeInTheDocument())

    rerender(menu([storage(DATASINK_TYPES.FROST)]))

    expect(menuButton()).not.toBeInTheDocument()
    await waitFor(() => expect(titleRef.current).toHaveFocus())
  })

  it('moves the focus to the fallback when the modal closes after the button disappeared', async () => {
    mockCanReadDatastructures = false
    const { rerender } = renderMenu()
    await openMenu()
    await userEvent.click(menuItem(DATASINK_TYPES.FROST)!)
    rerender(menu([storage(DATASINK_TYPES.FROST)]))
    expect(menuButton()).not.toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: 'Abbrechen' }))

    await waitFor(() => expect(titleRef.current).toHaveFocus())
  })
})
