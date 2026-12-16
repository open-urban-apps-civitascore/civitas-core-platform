import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { NextIntlClientProvider } from 'next-intl'
import { useForm, type UseFormReturn } from 'react-hook-form'
import { beforeAll, describe, expect, it, vi } from 'vitest'

import { Form } from '@/components/ui/form'
import messages from '@/messages/de.json'
import {
  DATASINK_STATUS,
  type DataSinkStatus,
  type DataSinkTable,
  type DataStorageFormValues,
  MAX_MAIN_TABLE_NAME_LENGTH,
} from '@/types/datasinks'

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

const savedTable = (status: DataSinkStatus, overrides: Partial<DataSinkTable> = {}): DataSinkTable => ({
  id: 'table-1',
  dataSetId: 'dataset-1',
  dataSinkId: 'sink-geo',
  name: 'stations',
  element: STATIONS_URN,
  status,
  inUseByLayer: false,
  createdAt: '2026-01-01',
  modifiedAt: '2026-01-01',
  ...overrides,
})

interface HarnessProps {
  table?: DataSinkTable
  pipelineNames?: string[]
  isUsageLoading?: boolean
  canPickDataStructure?: boolean
}

const Harness = (props: HarnessProps) => {
  const { table, pipelineNames = [], isUsageLoading = false, canPickDataStructure = true } = props
  form = useForm<DataStorageFormValues>({
    defaultValues: {
      name: 'Test Storage 1',
      description: '',
      entityTypes: [],
      tables: [
        table
          ? {
              id: table.id,
              name: table.name,
              savedName: table.name,
              element: table.element ?? '',
              dataStructureVersionKey: 'ds-stations/v-1',
            }
          : { dataStructureVersionKey: '', element: '', name: '' },
      ],
    },
  })
  return (
    <Form {...form}>
      <GeoTableBlock
        form={form}
        index={0}
        savedTable={table}
        pipelineNames={pipelineNames}
        isDisabled={false}
        isRemoveBlocked={false}
        isUsageLoading={isUsageLoading}
        canPickDataStructure={canPickDataStructure}
        storageTitle="Test Storage 1"
        onRemove={vi.fn()}
      />
    </Form>
  )
}

const renderBlock = (props: HarnessProps = {}) =>
  render(
    <QueryClientProvider client={new QueryClient()}>
      <NextIntlClientProvider locale="de" messages={messages}>
        <Harness {...props} />
      </NextIntlClientProvider>
    </QueryClientProvider>,
  )

const dataStructureButton = () =>
  screen.getByRole('button', { name: new RegExp(`^${messages.dataStructurePicker.label} `) })
const tableNameField = () => screen.getByRole('textbox', { name: new RegExp(`^${texts.mainTableName}`) })

describe('GeoTableBlock', () => {
  it('returns from the Data structure picker with its back arrow', async () => {
    renderBlock()
    await userEvent.click(dataStructureButton())
    const picker = await screen.findByRole('dialog', { name: messages.dataStructurePicker.select })
    await userEvent.click(within(picker).getByRole('button', { name: messages.common.actions.back }))

    await waitFor(() =>
      expect(screen.queryByRole('dialog', { name: messages.dataStructurePicker.select })).not.toBeInTheDocument(),
    )
    expect(form.getValues('tables.0.dataStructureVersionKey')).toBe('')
  })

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

  describe('saved table', () => {
    it('lets the user change the Data structure and the name of a table that is not provisioned', () => {
      renderBlock({ table: savedTable(DATASINK_STATUS.CONFIGURED) })
      expect(dataStructureButton()).toBeEnabled()
      expect(tableNameField()).toBeEnabled()
      expect(screen.queryByText(messages.dataStorages.status.PROVISIONED)).not.toBeInTheDocument()
    })

    it('locks a provisioned table and marks it in the block', () => {
      renderBlock({ table: savedTable(DATASINK_STATUS.PROVISIONED) })
      expect(dataStructureButton()).toBeDisabled()
      expect(tableNameField()).toBeDisabled()
      expect(screen.getByText(texts.provisionedHint)).toBeInTheDocument()
      expect(screen.getByText(messages.dataStorages.status.PROVISIONED)).toBeInTheDocument()
    })

    it('names the pipelines that use the table and locks its Data structure but not its name', () => {
      renderBlock({ table: savedTable(DATASINK_STATUS.CONFIGURED), pipelineNames: ['Test Pipeline 1'] })
      const usage = screen.getByRole('button', { name: messages.dataStorages.usage.inUse })
      expect(usage).toHaveAccessibleDescription(expect.stringContaining('Pipeline Test Pipeline 1'))
      expect(usage).toHaveAccessibleDescription(expect.stringContaining(texts.tableInUseHint))
      expect(dataStructureButton()).toBeDisabled()
      expect(tableNameField()).toBeEnabled()
    })

    it('explains that Layers use the table and locks its Data structure', () => {
      renderBlock({ table: savedTable(DATASINK_STATUS.CONFIGURED, { inUseByLayer: true }) })
      expect(screen.getByRole('button', { name: messages.dataStorages.usage.inUse })).toHaveAccessibleDescription(
        texts.inUseByLayerHint,
      )
      expect(dataStructureButton()).toBeDisabled()
    })

    it('locks the Data structure while it is unknown whether a pipeline uses the table', () => {
      renderBlock({ table: savedTable(DATASINK_STATUS.CONFIGURED), isUsageLoading: true })
      expect(dataStructureButton()).toBeDisabled()
      expect(tableNameField()).toBeEnabled()
    })

    it('locks the Data structure without the right to read Data structures', () => {
      renderBlock({ table: savedTable(DATASINK_STATUS.CONFIGURED), canPickDataStructure: false })
      expect(dataStructureButton()).toBeDisabled()
    })

    it('shows no usage for a table that nothing uses', () => {
      renderBlock({ table: savedTable(DATASINK_STATUS.CONFIGURED) })
      expect(screen.queryByRole('button', { name: messages.dataStorages.usage.inUse })).not.toBeInTheDocument()
    })
  })
})
