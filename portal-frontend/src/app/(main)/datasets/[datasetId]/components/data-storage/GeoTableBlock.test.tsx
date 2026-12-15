import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { NextIntlClientProvider } from 'next-intl'
import { useForm, type UseFormReturn } from 'react-hook-form'
import { beforeAll, describe, expect, it, vi } from 'vitest'

import { Form } from '@/components/ui/form'
import messages from '@/messages/de.json'
import { type DataStorageFormValues, MAX_MAIN_TABLE_NAME_LENGTH } from '@/types/datasinks'

import { GeoTableBlock } from './GeoTableBlock'

const STATIONS_URN = 'urn:core:platform:civitas:datastructure:common:00000000-0000-4000-8000-000000000002:1.0.0'

vi.mock('@/app/services/api/datastructures/clientRequests', () => ({
  useGetDatastructures: () => ({
    data: {
      data: [
        {
          id: 'ds-stations',
          name: 'Stations',
          description: '',
          type: 'CUSTOM',
          dataStructureVersions: [
            {
              id: 'v-1',
              version: '3.0.0',
              modelUrn: 'urn:core:platform:civitas:datastructure:common:00000000-0000-4000-8000-000000000002:1.0.0',
              description: '',
              dataStructureVersionStatus: 'AVAILABLE',
            },
          ],
          createdAt: '2026-01-01',
          modifiedAt: '2026-01-01',
        },
      ],
      totalElements: 1,
    },
    isFetching: false,
  }),
}))

vi.mock('@/app/services/api/datastructures/versions/clientRequests', () => ({
  useGetDatastructureVersion: ({ versionId, isEnabled }: { versionId: string; isEnabled: boolean }) => ({
    data:
      isEnabled && versionId === 'v-1'
        ? {
            data: {
              id: 'v-1',
              version: '3.0.0',
              dataStructureVersionStatus: 'AVAILABLE',
              dataStructure: { id: 'ds-stations', name: 'Stations', type: 'CUSTOM' },
            },
          }
        : undefined,
  }),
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

beforeAll(() => {
  Element.prototype.hasPointerCapture = vi.fn(() => false)
  Element.prototype.scrollIntoView = vi.fn()
})

const texts = messages.dataStorages.modal
let form: UseFormReturn<DataStorageFormValues>

const Harness = () => {
  form = useForm<DataStorageFormValues>({
    defaultValues: {
      name: 'Test Storage 1',
      description: '',
      entityTypes: [],
      tables: [{ dataStructureVersionKey: '', element: '', name: '' }],
    },
  })
  return (
    <Form {...form}>
      <GeoTableBlock
        form={form}
        index={0}
        isSaved={false}
        isDataStructureSaved={false}
        isDisabled={false}
        storageTitle="Test Storage 1"
      />
    </Form>
  )
}

const renderBlock = () =>
  render(
    <QueryClientProvider client={new QueryClient()}>
      <NextIntlClientProvider locale="de" messages={messages}>
        <Harness />
      </NextIntlClientProvider>
    </QueryClientProvider>,
  )

const dataStructureButton = () =>
  screen.getByRole('button', { name: new RegExp(`^${messages.dataStructurePicker.label} `) })
const tableNameField = () => screen.getByRole('textbox', { name: new RegExp(`^${texts.mainTableName}`) })

describe('GeoTableBlock', () => {
  it('sets the Data structure version and its model URN that the user picks', async () => {
    renderBlock()
    expect(dataStructureButton()).toHaveAccessibleName(
      `${messages.dataStructurePicker.label} * ${messages.dataStructurePicker.select}`,
    )

    await userEvent.click(dataStructureButton())
    const picker = await screen.findByRole('dialog', { name: messages.dataStructurePicker.select })
    expect(within(picker).getByText('in Test Storage 1')).toBeInTheDocument()
    await userEvent.click(within(picker).getByTestId('expanderCell').querySelector('button')!)
    await userEvent.click(within(picker).getByRole('checkbox', { name: 'Select datastructure Version 3.0.0' }))
    await userEvent.click(within(picker).getByRole('button', { name: messages.dataStructurePicker.apply }))

    await waitFor(() => expect(dataStructureButton()).toHaveAccessibleName(/Stations · Version 3\.0\.0/))
    expect(form.getValues('tables.0')).toMatchObject({
      dataStructureVersionKey: 'ds-stations/v-1',
      element: STATIONS_URN,
    })
    expect(screen.getByRole('heading', { name: 'Stations' })).toBeInTheDocument()
  })

  it('counts the characters of the main table name up to the maximum', async () => {
    renderBlock()
    expect(screen.getByText(`0/${MAX_MAIN_TABLE_NAME_LENGTH}`)).toBeInTheDocument()

    await userEvent.type(tableNameField(), 'stations')
    expect(screen.getByText(`8/${MAX_MAIN_TABLE_NAME_LENGTH}`)).toBeInTheDocument()
    expect(tableNameField()).toHaveAttribute('maxLength', String(MAX_MAIN_TABLE_NAME_LENGTH))
  })

  it('shows the hint for the main table name below its input', () => {
    renderBlock()
    const hint = screen.getByText(texts.mainTableNameHint)
    expect(tableNameField().compareDocumentPosition(hint)).toBe(Node.DOCUMENT_POSITION_FOLLOWING)
    expect(tableNameField()).toHaveAccessibleDescription(texts.mainTableNameHint)
  })

  it('says below the inputs that the tables are created from the Data structure', () => {
    renderBlock()
    const blockHint = screen.getByText(texts.tablesHint)
    expect(tableNameField().compareDocumentPosition(blockHint)).toBe(Node.DOCUMENT_POSITION_FOLLOWING)
  })
})
