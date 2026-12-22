import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { NextIntlClientProvider } from 'next-intl'
import { toast } from 'sonner'
import { beforeAll, beforeEach, describe, expect, it, vi } from 'vitest'

import { mockApiError } from '@/__mocks__/errors/apiError.mock'
import messages from '@/messages/de.json'
import { MAX_DESCRIPTION_LENGTH, MAX_NAME_LENGTH } from '@/types/common'
import { type DataSink, DATASINK_TYPES, type DataSinkTable } from '@/types/datasinks'

import { DataStorageModal } from './DataStorageModal'

const { mockMutateAsync, mockUpdateAsync, mockMutationState } = vi.hoisted(() => ({
  mockMutateAsync: vi.fn(),
  mockUpdateAsync: vi.fn(),
  mockMutationState: { isPending: false },
}))

const { mockPipelines } = vi.hoisted(() => ({ mockPipelines: { data: [] as object[] | undefined, isError: false } }))
vi.mock('@/app/services/api/pipelines/clientRequests', () => ({
  PIPELINES_QUERY_KEY: 'pipelines',
  useGetPipelines: () => ({ data: mockPipelines.data && { data: mockPipelines.data }, isError: mockPipelines.isError }),
}))

const { mockLayers } = vi.hoisted(() => ({ mockLayers: { data: [] as object[] | undefined } }))
vi.mock('@/app/services/api/datasets/layers/clientRequests', () => ({
  LAYERS_QUERY_KEY: 'layers',
  useGetLayers: () => ({ data: mockLayers.data && { data: mockLayers.data } }),
}))

const { latestDataSinks } = vi.hoisted(() => ({ latestDataSinks: { current: [] as unknown[] } }))
vi.mock('@/app/services/api/datasets/datasinks/clientRequests', () => ({
  DATASINKS_QUERY_KEY: 'datasinks',
  dataSinksQueryOptions: (datasetId: string) => ({
    queryKey: ['datasinks', datasetId],
    queryFn: () => Promise.resolve({ data: latestDataSinks.current }),
  }),
  useCreateDataSink: () => ({ mutateAsync: mockMutateAsync, isPending: mockMutationState.isPending }),
  useUpdateDataSink: () => ({ mutateAsync: mockUpdateAsync, isPending: false }),
}))

// The Data structure picker lists three Data structures with one version each: Weather (root class
// WeatherObserved), Flat (no root class) and Parking (root class ParkingSpot).
const WEATHER_URN = 'urn:core:platform:civitas:datastructure:common:00000000-0000-4000-8000-000000000001:1.0.0'
const { DATA_STRUCTURES } = vi.hoisted(() => {
  const withRoot = (title: string, rootClass: string) => ({
    title,
    type: 'object',
    properties: { [rootClass.toLowerCase()]: { $ref: `#/$defs/${rootClass}` } },
    $defs: { [rootClass]: { type: 'object', properties: { value: { type: 'number' } } } },
  })
  return {
    DATA_STRUCTURES: [
      {
        id: 'ds-weather',
        name: 'Weather',
        versionId: 'v-1',
        version: '1.0',
        model: withRoot('Weather', 'WeatherObserved'),
      },
      {
        id: 'ds-flat',
        name: 'Flat',
        versionId: 'v-2',
        version: '2.0',
        model: { title: 'Flat', type: 'object', properties: { value: { type: 'number' } } },
      },
      {
        id: 'ds-parking',
        name: 'Parking',
        versionId: 'v-3',
        version: '3.0',
        model: {
          title: 'ParkingSpot',
          type: 'object',
          properties: { value: { type: 'number' } },
          $defs: { ParkingSpot: { title: 'ParkingSpot', type: 'object', properties: { value: { type: 'number' } } } },
        },
      },
      {
        id: 'ds-feature',
        name: 'Feature',
        versionId: 'v-4',
        version: '4.0',
        model: withRoot('Feature', 'Feature'),
      },
      {
        id: 'ds-unloadable',
        name: 'Unloadable',
        versionId: 'v-5',
        version: '5.0',
        model: withRoot('Unloadable', 'Unloadable'),
        isLoadFailing: true,
      },
    ],
  }
})
const urnOf = (versionId: string) =>
  versionId === 'v-1' ? WEATHER_URN : `urn:core:platform:civitas:datastructure:common:${versionId}:1.0.0`

vi.mock('@/app/services/api/datastructures/clientRequests', () => ({
  useGetDatastructures: () => ({
    data: {
      data: DATA_STRUCTURES.map(({ id, name, versionId, version }) => ({
        id,
        name,
        description: '',
        type: 'CUSTOM',
        dataStructureVersions: [
          {
            id: versionId,
            version,
            modelUrn: urnOf(versionId),
            description: '',
            dataStructureVersionStatus: 'AVAILABLE',
          },
        ],
        createdAt: '2026-01-01',
        modifiedAt: '2026-01-01',
      })),
      totalElements: DATA_STRUCTURES.length,
    },
    isFetching: false,
  }),
}))

vi.mock('@/app/services/api/datastructures/versions/clientRequests', () => ({
  useGetDatastructureVersion: ({ versionId, isEnabled }: { versionId: string; isEnabled: boolean }) => {
    const dataStructure = DATA_STRUCTURES.find(ds => ds.versionId === versionId)
    const isLoadFailing = !!dataStructure && 'isLoadFailing' in dataStructure
    return {
      isError: isEnabled && isLoadFailing,
      refetch: vi.fn(),
      data:
        isEnabled && dataStructure && !isLoadFailing
          ? {
              data: {
                id: dataStructure.versionId,
                version: dataStructure.version,
                dataStructureVersionStatus: 'AVAILABLE',
                dataStructure: { id: dataStructure.id, name: dataStructure.name, type: 'CUSTOM' },
                model: dataStructure.model,
              },
            }
          : undefined,
    }
  },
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

vi.mock('sonner', () => ({
  toast: { success: vi.fn(), error: vi.fn() },
}))

const DATASET_ID = 'ds-1'
const texts = messages.dataStorages
const DATA_LOSS_TITLE = 'Provisionierte Tabelle entfernen?'
const onClose = vi.fn()
let queryClient: QueryClient

const renderModal = (
  dataSinkType: keyof typeof DATASINK_TYPES = DATASINK_TYPES.FROST,
  onCreated?: (dataSink: DataSink) => void,
  editProps: {
    dataSink?: DataSink
    isNewEntityTypeAppended?: boolean
    isNewTableAppended?: boolean
    canPickDataStructures?: boolean
  } = {},
) =>
  render(
    <QueryClientProvider client={queryClient}>
      <NextIntlClientProvider locale="de" messages={messages}>
        <DataStorageModal
          datasetId={DATASET_ID}
          dataSinkType={dataSinkType}
          onClose={onClose}
          onCreated={onCreated}
          {...editProps}
        />
      </NextIntlClientProvider>
    </QueryClientProvider>,
  )

const entityTypeMenuName = (number: number) => texts.modal.entityTypeActions.replace('{number}', String(number))
const tableMenuName = (number: number) => texts.modal.tableActions.replace('{number}', String(number))
const removeEntityTypeButtonName = (number: number) => texts.modal.removeEntityType.replace('{number}', String(number))
const removeTableButtonName = (number: number) => texts.modal.removeTable.replace('{number}', String(number))
const removeVia = async (menuName: string) => {
  await userEvent.click(screen.getByRole('button', { name: menuName }))
  await userEvent.click(screen.getByRole('menuitem', { name: texts.modal.remove }))
}
const confirmRemovalIn = (dialog: HTMLElement) =>
  userEvent.click(within(dialog).getByRole('button', { name: texts.modal.remove }))

beforeAll(() => {
  Element.prototype.hasPointerCapture = vi.fn(() => false)
  Element.prototype.scrollIntoView = vi.fn()
})

const nameField = () => screen.getByRole('textbox', { name: /^Name\s*\*$/ })
const descriptionField = () => screen.getByRole('textbox', { name: /^Beschreibung/ })
const createButton = () => screen.getByRole('button', { name: texts.modal.create })
const cancelButton = () => screen.getByRole('button', { name: 'Abbrechen' })

const submitWithName = async (name: string) => {
  await userEvent.type(nameField(), name)
  await userEvent.click(createButton())
}

describe('DataStorageModal', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mockPipelines.data = []
    mockPipelines.isError = false
    mockLayers.data = []
    mockMutationState.isPending = false
    mockMutateAsync.mockResolvedValue({ data: { id: 'sink-1' } })
    mockUpdateAsync.mockResolvedValue({ data: { id: 'sink-ngsi' } })
    queryClient = new QueryClient()
  })

  it('shows the type in the title and the API it is for as subtitle', () => {
    renderModal(DATASINK_TYPES.NGSI_LD)
    expect(screen.getByRole('heading', { name: 'NGSI-Speicher erstellen' })).toBeInTheDocument()
    expect(screen.getByText(texts.typeSubtitles.NGSI_LD)).toBeInTheDocument()
  })

  it('requires a name and sends nothing without one', async () => {
    renderModal()
    await submitWithName('   ')
    expect(await screen.findByText(messages.common.errors.nameRequired)).toBeInTheDocument()
    expect(mockMutateAsync).not.toHaveBeenCalled()
  })

  it('limits the name and the description to their maximum lengths', () => {
    renderModal()
    expect(nameField()).toHaveAttribute('maxLength', String(MAX_NAME_LENGTH))
    expect(descriptionField()).toHaveAttribute('maxLength', String(MAX_DESCRIPTION_LENGTH))
  })

  it('creates the storage of its type with the trimmed name and description, then closes', async () => {
    renderModal()
    await userEvent.type(nameField(), '  Test Storage 1  ')
    await userEvent.type(descriptionField(), '  Holds sensor data  ')
    await userEvent.click(createButton())

    await waitFor(() => expect(onClose).toHaveBeenCalled())
    expect(mockMutateAsync).toHaveBeenCalledWith({
      datasetId: DATASET_ID,
      data: { dataSinkType: DATASINK_TYPES.FROST, name: 'Test Storage 1', description: 'Holds sensor data' },
    })
    expect(toast.success).toHaveBeenCalledWith(texts.messages.createSuccess)
  })

  it('reports the created storage once to onCreated', async () => {
    const createdStorage = { id: 'sink-1', dataSinkType: DATASINK_TYPES.FROST, name: 'Test Storage 1' } as DataSink
    mockMutateAsync.mockResolvedValue({ data: createdStorage })
    const onCreated = vi.fn()
    renderModal(DATASINK_TYPES.FROST, onCreated)
    await submitWithName('Test Storage 1')

    await waitFor(() => expect(onClose).toHaveBeenCalled())
    expect(onCreated).toHaveBeenCalledTimes(1)
    expect(onCreated).toHaveBeenCalledWith(createdStorage)
  })

  it('does not report a storage to onCreated when creating it fails', async () => {
    mockMutateAsync.mockRejectedValue(mockApiError(500, 'boom'))
    const onCreated = vi.fn()
    renderModal(DATASINK_TYPES.FROST, onCreated)
    await submitWithName('Test Storage 1')

    await waitFor(() => expect(toast.error).toHaveBeenCalled())
    expect(onCreated).not.toHaveBeenCalled()
  })

  it('sends no description when the user leaves it empty', async () => {
    renderModal()
    await submitWithName('Test Storage 1')
    await waitFor(() => expect(mockMutateAsync).toHaveBeenCalled())
    expect(mockMutateAsync.mock.calls[0][0].data.description).toBeUndefined()
  })

  it('sends nothing when the user cancels', async () => {
    renderModal()
    await userEvent.type(nameField(), 'Test Storage 1')
    await userEvent.click(cancelButton())
    expect(onClose).toHaveBeenCalled()
    expect(mockMutateAsync).not.toHaveBeenCalled()
  })

  it('reports an existing storage of the type, reloads the list and stays open', async () => {
    const invalidateQueries = vi.spyOn(queryClient, 'invalidateQueries')
    mockMutateAsync.mockRejectedValue(
      mockApiError(
        409,
        'This dataset already has a FROST Data storage',
        'urn:civitas:error:UNIQUE_CONSTRAINT_VIOLATION',
      ),
    )
    renderModal()
    await submitWithName('Test Storage 1')

    await waitFor(() =>
      expect(toast.error).toHaveBeenCalledWith('Dieser Datensatz hat bereits einen Sensordaten-Speicher.'),
    )
    expect(invalidateQueries).toHaveBeenCalledWith({ queryKey: ['datasinks', DATASET_ID] })
    expect(onClose).not.toHaveBeenCalled()
    expect(screen.getByTestId('dataStorageModal')).toBeInTheDocument()
  })

  it.each([
    [
      'a dataset that is no draft',
      mockApiError(400, '', 'urn:civitas:error:DATASET_NOT_EDITABLE'),
      messages.pipelineEditor.header.notDraftError,
    ],
    [
      'a dataset that is being processed',
      mockApiError(409, '', 'urn:civitas:error:SAGA_IN_FLIGHT'),
      messages.pipelineEditor.header.sagaInFlightError,
    ],
    ['any other error', mockApiError(500, 'boom'), texts.messages.createError],
  ])('reports %s and stays open', async (_case, error, expectedText) => {
    mockMutateAsync.mockRejectedValue(error)
    renderModal()
    await submitWithName('Test Storage 1')

    await waitFor(() => expect(toast.error).toHaveBeenCalledWith(expectedText))
    expect(onClose).not.toHaveBeenCalled()
    expect(screen.getByTestId('dataStorageModal')).toBeInTheDocument()
  })

  it('cannot be cancelled while the storage is being created', () => {
    mockMutationState.isPending = true
    renderModal()
    expect(cancelButton()).toBeDisabled()
    expect(createButton()).toBeDisabled()
  })

  it('closes on Escape and on the close button', async () => {
    renderModal()
    await userEvent.keyboard('{Escape}')
    expect(onClose).toHaveBeenCalledTimes(1)

    await userEvent.click(screen.getByRole('button', { name: 'Close' }))
    expect(onClose).toHaveBeenCalledTimes(2)
  })

  it('does not close on Escape or the close button while the storage is being created', async () => {
    mockMutationState.isPending = true
    renderModal()
    await userEvent.keyboard('{Escape}')
    await userEvent.click(screen.getByRole('button', { name: 'Close' }))
    expect(onClose).not.toHaveBeenCalled()
  })
})

describe('DataStorageModal — NGSI-LD entity types', () => {
  const entityTypeFields = () => screen.getAllByRole('textbox', { name: /^Entitätstyp/ })
  // Named after its label, then its value: "Datenstruktur * Datenstruktur wählen".
  const dataStructureButtons = () =>
    screen.getAllByRole('button', { name: new RegExp(`^${messages.dataStructurePicker.label} `) })
  const saveButton = () => screen.getByRole('button', { name: texts.modal.saveChanges })

  const pickDataStructure = async (row: number, versionLabel: string, blockIndex = 0) => {
    await userEvent.click(dataStructureButtons()[blockIndex])
    const picker = await screen.findByRole('dialog', { name: messages.dataStructurePicker.select })
    await userEvent.click(within(picker).getAllByTestId('expanderCell')[row].querySelector('button')!)
    await userEvent.click(
      within(picker).getByRole('checkbox', { name: `Select datastructure Version ${versionLabel}` }),
    )
    await userEvent.click(within(picker).getByTestId('confirmButton'))
  }
  const pickWeatherDataStructure = (blockIndex = 0) => pickDataStructure(0, '1.0', blockIndex)
  const pickFlatDataStructure = (blockIndex = 0) => pickDataStructure(1, '2.0', blockIndex)
  const pickParkingDataStructure = (blockIndex = 0) => pickDataStructure(2, '3.0', blockIndex)

  const savedNgsiLdStorage = (): DataSink =>
    ({
      id: 'sink-ngsi',
      dataSetId: DATASET_ID,
      name: 'Test Storage 1',
      description: 'Holds weather data',
      pipelineIds: [],
      dataSinkType: DATASINK_TYPES.NGSI_LD,
      status: 'PROVISIONED',
      inUseByPipeline: false,
      inUseByLayer: false,
      configuration: {
        tables: [],
        entityTypes: [
          {
            id: 'et-1',
            dataSinkId: 'sink-ngsi',
            entityType: 'ParkingSpot',
            element: 'urn:test:element:parking',
            dataStructureVersion: {
              id: 'v-parking',
              version: '2.0',
              description: null,
              dataStructureVersionStatus: 'AVAILABLE',
              dataStructureId: 'ds-parking',
              createdAt: '2026-01-01',
              modifiedAt: '2026-01-01',
            },
            status: 'PROVISIONED',
            createdAt: '2026-01-01',
            modifiedAt: '2026-01-01',
          },
        ],
      },
      createdAt: '2026-01-01',
      modifiedAt: '2026-01-01',
    }) as DataSink

  beforeEach(() => {
    vi.clearAllMocks()
    mockPipelines.data = []
    mockPipelines.isError = false
    mockLayers.data = []
    mockMutationState.isPending = false
    mockMutateAsync.mockResolvedValue({ data: { id: 'sink-ngsi' } })
    mockUpdateAsync.mockResolvedValue({ data: { id: 'sink-ngsi' } })
    latestDataSinks.current = []
    queryClient = new QueryClient()
  })

  it('starts an NGSI-LD storage with one empty entity type block and no remove button', () => {
    renderModal(DATASINK_TYPES.NGSI_LD)
    expect(screen.getByRole('heading', { name: new RegExp(`^${texts.modal.entityTypes}`) })).toBeInTheDocument()
    expect(entityTypeFields()).toHaveLength(1)
    expect(screen.queryByRole('button', { name: removeEntityTypeButtonName(1) })).not.toBeInTheDocument()
  })

  it('shows no entity type section for a sensor storage', () => {
    renderModal(DATASINK_TYPES.FROST)
    expect(screen.queryByRole('textbox', { name: /^Entitätstyp/ })).not.toBeInTheDocument()
  })

  it('adds a block per click and lets the user remove a new block again', async () => {
    renderModal(DATASINK_TYPES.NGSI_LD)
    await userEvent.click(screen.getByRole('button', { name: texts.modal.addEntityType }))
    expect(entityTypeFields()).toHaveLength(2)

    await userEvent.click(screen.getByRole('button', { name: removeEntityTypeButtonName(2) }))
    expect(entityTypeFields()).toHaveLength(1)
  })

  it('moves the focus into a new block and back to the add button after a removal', async () => {
    renderModal(DATASINK_TYPES.NGSI_LD)
    const addButton = screen.getByRole('button', { name: texts.modal.addEntityType })
    await userEvent.click(addButton)
    await waitFor(() => expect(dataStructureButtons()[1]).toHaveFocus())

    await userEvent.click(screen.getByRole('button', { name: removeEntityTypeButtonName(2) }))
    expect(addButton).toHaveFocus()
  })

  it('suggests the root class of the chosen Data structure as the entity type', async () => {
    renderModal(DATASINK_TYPES.NGSI_LD)
    await pickWeatherDataStructure()

    await waitFor(() => expect(entityTypeFields()[0]).toHaveValue('WeatherObserved'))
    expect(screen.getByRole('button', { name: /Weather · Version 1.0/ })).toBeInTheDocument()
  })

  it('suggests nothing for a Data structure without a valid root class', async () => {
    renderModal(DATASINK_TYPES.NGSI_LD)
    await pickFlatDataStructure()

    await waitFor(() => expect(screen.getByRole('button', { name: /Flat · Version 2.0/ })).toBeInTheDocument())
    expect(entityTypeFields()[0]).toHaveValue('')
  })

  it('replaces its own suggestion when another Data structure is chosen', async () => {
    renderModal(DATASINK_TYPES.NGSI_LD)
    await pickWeatherDataStructure()
    await waitFor(() => expect(entityTypeFields()[0]).toHaveValue('WeatherObserved'))

    await pickParkingDataStructure()
    await waitFor(() => expect(entityTypeFields()[0]).toHaveValue('ParkingSpot'))
  })

  it('clears its own suggestion when the next Data structure has no valid root class', async () => {
    renderModal(DATASINK_TYPES.NGSI_LD)
    await pickWeatherDataStructure()
    await waitFor(() => expect(entityTypeFields()[0]).toHaveValue('WeatherObserved'))
    expect(screen.getByRole('heading', { name: 'WeatherObserved' })).toBeInTheDocument()

    await pickFlatDataStructure()
    await waitFor(() => expect(entityTypeFields()[0]).toHaveValue(''))
  })

  it('names the Data storage in the subtitle of the Data structure picker', async () => {
    renderModal(DATASINK_TYPES.NGSI_LD)
    await userEvent.click(dataStructureButtons()[0])
    expect(await screen.findByText('in NGSI-Speicher')).toBeInTheDocument()
  })

  it('derives the entity type from the Data structure in a field that takes no focus', async () => {
    renderModal(DATASINK_TYPES.NGSI_LD)
    expect(entityTypeFields()[0]).toBeDisabled()
    expect(entityTypeFields()[0]).toHaveAttribute('placeholder', texts.modal.entityTypeNamePlaceholder)
    expect(screen.getByText(texts.modal.entityTypeDerivedHint)).toBeInTheDocument()

    await pickWeatherDataStructure()
    await waitFor(() => expect(entityTypeFields()[0]).toHaveValue('WeatherObserved'))
    expect(entityTypeFields()[0]).toBeDisabled()
  })

  it('creates the storage with its entity types', async () => {
    renderModal(DATASINK_TYPES.NGSI_LD)
    await userEvent.type(nameField(), 'Test Storage 1')
    await pickWeatherDataStructure()
    await waitFor(() => expect(entityTypeFields()[0]).toHaveValue('WeatherObserved'))
    await userEvent.click(createButton())

    await waitFor(() => expect(mockMutateAsync).toHaveBeenCalled())
    expect(mockMutateAsync).toHaveBeenCalledWith({
      datasetId: DATASET_ID,
      data: {
        dataSinkType: DATASINK_TYPES.NGSI_LD,
        name: 'Test Storage 1',
        description: undefined,
        configuration: { entityTypes: [{ entityType: 'WeatherObserved', element: WEATHER_URN }] },
      },
    })
  })

  it('needs a Data structure for each new entity type', async () => {
    renderModal(DATASINK_TYPES.NGSI_LD)
    await userEvent.type(nameField(), 'Test Storage 1')
    await userEvent.type(entityTypeFields()[0], 'WeatherObserved')
    await userEvent.click(createButton())

    expect(await screen.findByText(messages.common.errors.required)).toBeInTheDocument()
    const dataStructureButton = dataStructureButtons()[0]
    expect(dataStructureButton).toHaveAttribute('aria-invalid', 'true')
    expect(dataStructureButton).toHaveAccessibleDescription(messages.common.errors.required)
    expect(dataStructureButton).toHaveFocus()
    expect(mockMutateAsync).not.toHaveBeenCalled()
  })

  it('names the Data structure button after its label and its value', () => {
    renderModal(DATASINK_TYPES.NGSI_LD)
    expect(dataStructureButtons()[0]).toHaveAccessibleName(
      `${messages.dataStructurePicker.label} * ${messages.dataStructurePicker.select}`,
    )
  })

  it.each([
    ['without a valid root class', () => pickFlatDataStructure(), texts.modal.entityTypeNotDerivable],
    [
      'whose root class is a term of the NGSI-LD core context',
      () => pickDataStructure(3, '4.0'),
      texts.modal.entityTypeNotDerivable,
    ],
  ])('rejects a Data structure %s right away and before sending', async (_case, pick, message) => {
    renderModal(DATASINK_TYPES.NGSI_LD)
    await userEvent.type(nameField(), 'Test Storage 1')
    await pick()
    expect(await screen.findByText(message)).toBeInTheDocument()
    await userEvent.click(createButton())

    expect(await screen.findByText(message)).toBeInTheDocument()
    expect(dataStructureButtons()[0]).toHaveAccessibleDescription(expect.stringContaining(message))
    expect(dataStructureButtons()[0]).toHaveFocus()
    expect(mockMutateAsync).not.toHaveBeenCalled()
  })

  it('says at the Data structure field when its version cannot be loaded', async () => {
    renderModal(DATASINK_TYPES.NGSI_LD)
    await userEvent.type(nameField(), 'Test Storage 1')
    await pickDataStructure(4, '5.0')

    expect(await screen.findByText(texts.modal.dataStructureLoadError)).toBeInTheDocument()
    expect(screen.queryByText(texts.modal.entityTypeNotDerivable)).not.toBeInTheDocument()
    await userEvent.click(createButton())
    expect(dataStructureButtons()[0]).toHaveAccessibleDescription(
      expect.stringContaining(texts.modal.dataStructureLoadError),
    )
    expect(dataStructureButtons()[0]).toHaveFocus()
    expect(mockMutateAsync).not.toHaveBeenCalled()
  })

  it('shows the refusal of a core context term at its block and stays open', async () => {
    mockMutateAsync.mockRejectedValue(
      mockApiError(
        400,
        "entityType 'WeatherObserved' is a term of the NGSI-LD core context; choose another name",
        'urn:civitas:error:INVALID_INPUT',
      ),
    )
    renderModal(DATASINK_TYPES.NGSI_LD)
    await userEvent.type(nameField(), 'Test Storage 1')
    await pickWeatherDataStructure()
    await waitFor(() => expect(entityTypeFields()[0]).toHaveValue('WeatherObserved'))
    await userEvent.click(createButton())

    expect(await screen.findByText(texts.messages.entityTypeCoreTerm)).toBeInTheDocument()
    expect(entityTypeFields()[0]).toHaveAccessibleDescription(
      expect.stringContaining(texts.messages.entityTypeCoreTerm),
    )
    expect(dataStructureButtons()[0]).toHaveFocus()
    expect(onClose).not.toHaveBeenCalled()
  })

  it('reports a refused entity type name that matches no block as a message', async () => {
    mockMutateAsync.mockRejectedValue(
      mockApiError(
        400,
        'entityType must start with a letter and contain only letters, digits and underscores, at most 63 characters',
        'urn:civitas:error:INVALID_INPUT',
      ),
    )
    renderModal(DATASINK_TYPES.NGSI_LD)
    await userEvent.type(nameField(), 'Test Storage 1')
    await pickWeatherDataStructure()
    await waitFor(() => expect(entityTypeFields()[0]).toHaveValue('WeatherObserved'))
    await userEvent.click(createButton())

    await waitFor(() => expect(toast.error).toHaveBeenCalledWith(texts.messages.entityTypeInvalid))
    expect(onClose).not.toHaveBeenCalled()
  })

  describe('edit mode', () => {
    it('shows the saved entity types read-only and the name and description editable', () => {
      renderModal(DATASINK_TYPES.NGSI_LD, undefined, { dataSink: savedNgsiLdStorage() })
      expect(screen.getByRole('heading', { name: 'NGSI-Speicher bearbeiten' })).toBeInTheDocument()
      expect(nameField()).toBeEnabled()
      expect(nameField()).toHaveValue('Test Storage 1')
      expect(descriptionField()).toBeEnabled()
      expect(entityTypeFields()).toHaveLength(1)
      expect(entityTypeFields()[0]).toHaveValue('ParkingSpot')
      expect(entityTypeFields()[0]).toBeDisabled()
      expect(screen.queryByRole('button', { name: entityTypeMenuName(1) })).not.toBeInTheDocument()
      expect(dataStructureButtons()[0]).toBeDisabled()
      expect(dataStructureButtons()[0]).not.toHaveAccessibleName(
        expect.stringContaining(messages.dataStructurePicker.select),
      )
    })

    it('appends an empty block when asked to', () => {
      renderModal(DATASINK_TYPES.NGSI_LD, undefined, { dataSink: savedNgsiLdStorage(), isNewEntityTypeAppended: true })
      expect(entityTypeFields()).toHaveLength(2)
      expect(dataStructureButtons()[1]).toBeEnabled()
      expect(entityTypeFields()[1]).toHaveValue('')
    })

    it('saves the whole configuration with the saved entity type by id and the new one without', async () => {
      const onCreated = vi.fn()
      renderModal(DATASINK_TYPES.NGSI_LD, onCreated, { dataSink: savedNgsiLdStorage(), isNewEntityTypeAppended: true })
      await pickWeatherDataStructure(1)
      await waitFor(() => expect(entityTypeFields()[1]).toHaveValue('WeatherObserved'))
      await userEvent.click(saveButton())

      await waitFor(() => expect(mockUpdateAsync).toHaveBeenCalled())
      expect(mockUpdateAsync).toHaveBeenCalledWith({
        datasetId: DATASET_ID,
        dataSinkId: 'sink-ngsi',
        data: {
          dataSinkType: DATASINK_TYPES.NGSI_LD,
          name: 'Test Storage 1',
          description: 'Holds weather data',
          configuration: {
            tables: [],
            entityTypes: [
              { id: 'et-1', entityType: 'ParkingSpot', element: 'urn:test:element:parking' },
              { entityType: 'WeatherObserved', element: WEATHER_URN },
            ],
          },
        },
        isDataLossConfirmed: false,
      })
      expect(mockMutateAsync).not.toHaveBeenCalled()
      expect(toast.success).toHaveBeenCalledWith(texts.messages.updateSuccess)
      expect(onClose).toHaveBeenCalled()
      expect(onCreated).not.toHaveBeenCalled()
    })

    it('shows an entity type that another user added meanwhile at its block', async () => {
      mockUpdateAsync.mockRejectedValue(
        mockApiError(
          409,
          "This Data storage already has the entity type 'WeatherObserved'",
          'urn:civitas:error:UNIQUE_CONSTRAINT_VIOLATION',
        ),
      )
      renderModal(DATASINK_TYPES.NGSI_LD, undefined, { dataSink: savedNgsiLdStorage(), isNewEntityTypeAppended: true })
      await pickWeatherDataStructure(1)
      await waitFor(() => expect(entityTypeFields()[1]).toHaveValue('WeatherObserved'))
      await userEvent.click(saveButton())

      expect(await screen.findByText(texts.messages.entityTypeExists)).toBeInTheDocument()
      expect(entityTypeFields()[1]).toHaveAccessibleDescription(
        expect.stringContaining(texts.messages.entityTypeExists),
      )
      expect(onClose).not.toHaveBeenCalled()
    })

    it('keeps an entity type that another user saved after the modal opened in the update', async () => {
      const latest = savedNgsiLdStorage()
      latest.configuration.entityTypes.push({
        ...latest.configuration.entityTypes[0],
        id: 'et-new',
        entityType: 'WeatherObserved',
        element: WEATHER_URN,
      })
      latestDataSinks.current = [latest]
      renderModal(DATASINK_TYPES.NGSI_LD, undefined, { dataSink: savedNgsiLdStorage() })
      await userEvent.clear(nameField())
      await userEvent.type(nameField(), 'Test Storage 2')
      await userEvent.click(saveButton())

      await waitFor(() => expect(mockUpdateAsync).toHaveBeenCalled())
      expect(mockUpdateAsync.mock.calls[0][0].data.configuration.entityTypes).toEqual([
        { id: 'et-1', entityType: 'ParkingSpot', element: 'urn:test:element:parking' },
        { id: 'et-new', entityType: 'WeatherObserved', element: WEATHER_URN },
      ])
    })

    it('saves a changed name and description', async () => {
      renderModal(DATASINK_TYPES.NGSI_LD, undefined, { dataSink: savedNgsiLdStorage() })
      await userEvent.clear(nameField())
      await userEvent.type(nameField(), '  Test Storage 2  ')
      await userEvent.clear(descriptionField())
      await userEvent.click(saveButton())

      await waitFor(() => expect(mockUpdateAsync).toHaveBeenCalled())
      expect(mockUpdateAsync.mock.calls[0][0].data).toMatchObject({ name: 'Test Storage 2', description: undefined })
    })

    it('checks a changed name like a new one', async () => {
      renderModal(DATASINK_TYPES.NGSI_LD, undefined, { dataSink: savedNgsiLdStorage() })
      await userEvent.clear(nameField())
      await userEvent.click(saveButton())

      expect(await screen.findByText(messages.common.errors.nameRequired)).toBeInTheDocument()
      expect(mockUpdateAsync).not.toHaveBeenCalled()
    })

    it('names the pipelines that use a saved entity type', () => {
      mockPipelines.data = [
        { id: 'p-1', name: 'Test Pipeline 1', model: { nodes: [{ id: 'n-1', kind: 'sink', entityTypeId: 'et-1' }] } },
      ]
      renderModal(DATASINK_TYPES.NGSI_LD, undefined, { dataSink: savedNgsiLdStorage() })
      expect(screen.getByRole('button', { name: texts.usage.inUse })).toHaveAccessibleDescription(
        expect.stringContaining('Pipeline Test Pipeline 1'),
      )
      expect(screen.queryByRole('button', { name: entityTypeMenuName(1) })).not.toBeInTheDocument()
    })

    it('reports a refused change of a storage scheduled for deletion with the update message', async () => {
      mockUpdateAsync.mockRejectedValue(
        mockApiError(409, 'The Data storage is scheduled for deletion', 'urn:civitas:error:RESOURCE_IN_USE'),
      )
      renderModal(DATASINK_TYPES.NGSI_LD, undefined, { dataSink: savedNgsiLdStorage() })
      await userEvent.click(saveButton())

      await waitFor(() => expect(toast.error).toHaveBeenCalledWith(texts.messages.updateError))
    })

    it('reports a failed save with the update message', async () => {
      mockUpdateAsync.mockRejectedValue(mockApiError(500, 'boom'))
      renderModal(DATASINK_TYPES.NGSI_LD, undefined, { dataSink: savedNgsiLdStorage(), isNewEntityTypeAppended: true })
      await pickWeatherDataStructure(1)
      await waitFor(() => expect(entityTypeFields()[1]).toHaveValue('WeatherObserved'))
      await userEvent.click(saveButton())

      await waitFor(() => expect(toast.error).toHaveBeenCalledWith(texts.messages.updateError))
      expect(onClose).not.toHaveBeenCalled()
    })
  })
})

describe('DataStorageModal — Geospatial tables', () => {
  const dataStructureButtons = () =>
    screen.getAllByRole('button', { name: new RegExp(`^${messages.dataStructurePicker.label} `) })
  const tableNameFields = () => screen.getAllByRole('textbox', { name: new RegExp(`^${texts.modal.mainTableName}`) })
  const saveButton = () => screen.getByRole('button', { name: texts.modal.saveChanges })

  const pickWeather = async (blockIndex = 0) => {
    await userEvent.click(dataStructureButtons()[blockIndex])
    const picker = await screen.findByRole('dialog', { name: messages.dataStructurePicker.select })
    await userEvent.click(within(picker).getAllByTestId('expanderCell')[0].querySelector('button')!)
    await userEvent.click(within(picker).getByRole('checkbox', { name: 'Select datastructure Version 1.0' }))
    await userEvent.click(within(picker).getByTestId('confirmButton'))
    await waitFor(() => expect(within(picker).queryByTestId('confirmButton')).not.toBeInTheDocument())
  }

  const fillTable = async (blockIndex: number, name: string) => {
    await pickWeather(blockIndex)
    await userEvent.type(tableNameFields()[blockIndex], name)
  }

  const table = (id: string, name: string, status: DataSink['status'] = 'PROVISIONED') => ({
    id,
    dataSetId: DATASET_ID,
    dataSinkId: 'sink-geo',
    name,
    element: `urn:test:element:${name}` as string | undefined,
    status,
    inUseByLayer: false,
    createdAt: '2026-01-01',
    modifiedAt: '2026-01-01',
  })

  const savedGeoStorage = (): DataSink =>
    ({
      id: 'sink-geo',
      dataSetId: DATASET_ID,
      name: 'Test Storage 1',
      pipelineIds: [],
      dataSinkType: DATASINK_TYPES.POSTGIS,
      status: 'PROVISIONED',
      inUseByPipeline: false,
      inUseByLayer: false,
      configuration: {
        tables: [table('table-1', 'roads'), table('table-gone', 'rivers', 'SCHEDULED_FOR_DELETION')],
        entityTypes: [],
      },
      createdAt: '2026-01-01',
      modifiedAt: '2026-01-01',
    }) as DataSink

  beforeEach(() => {
    vi.clearAllMocks()
    mockPipelines.data = []
    mockPipelines.isError = false
    mockLayers.data = []
    mockMutationState.isPending = false
    mockMutateAsync.mockResolvedValue({ data: { id: 'sink-geo' } })
    mockUpdateAsync.mockResolvedValue({ data: { id: 'sink-geo' } })
    latestDataSinks.current = []
    queryClient = new QueryClient()
  })

  it('starts a Geospatial storage with one empty table block and no remove button', () => {
    renderModal(DATASINK_TYPES.POSTGIS)
    expect(screen.getByRole('heading', { name: new RegExp(`^${texts.modal.tables}\\s*\\*$`) })).toBeInTheDocument()
    expect(screen.getByText(texts.modal.newTableTitle)).toBeInTheDocument()
    expect(tableNameFields()).toHaveLength(1)
    expect(screen.queryByRole('button', { name: removeTableButtonName(1) })).not.toBeInTheDocument()
  })

  it('names the block after its table, not after the chosen Data structure', async () => {
    renderModal(DATASINK_TYPES.POSTGIS)
    await pickWeather()
    expect(screen.getByRole('heading', { name: texts.modal.newTableTitle })).toBeInTheDocument()

    await userEvent.type(tableNameFields()[0], 'stations')
    expect(screen.getByRole('heading', { name: 'stations' })).toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Weather' })).not.toBeInTheDocument()
  })

  it('rejects a name that breaks the rule for main table names', async () => {
    renderModal(DATASINK_TYPES.POSTGIS)
    await userEvent.type(nameField(), 'Test Storage 1')
    await fillTable(0, '1stations')
    await userEvent.click(createButton())

    expect(await screen.findByText(texts.modal.mainTableNameInvalid)).toBeInTheDocument()
    expect(mockMutateAsync).not.toHaveBeenCalled()
  })

  it('rejects a name that another block of the modal has', async () => {
    renderModal(DATASINK_TYPES.POSTGIS)
    await userEvent.type(nameField(), 'Test Storage 1')
    await fillTable(0, 'stations')
    await userEvent.click(screen.getByRole('button', { name: texts.modal.addTable }))
    await fillTable(1, 'stations')
    await userEvent.click(createButton())

    expect(await screen.findByText(texts.modal.mainTableNameTaken)).toBeInTheDocument()
    expect(tableNameFields()[1]).toHaveAccessibleDescription(expect.stringContaining(texts.modal.mainTableNameTaken))
    expect(mockMutateAsync).not.toHaveBeenCalled()
  })

  it('creates the storage with all its tables in one request', async () => {
    renderModal(DATASINK_TYPES.POSTGIS)
    await userEvent.type(nameField(), 'Test Storage 1')
    await fillTable(0, 'stations')
    await userEvent.click(screen.getByRole('button', { name: texts.modal.addTable }))
    await fillTable(1, 'sensors')
    await userEvent.click(createButton())

    await waitFor(() => expect(mockMutateAsync).toHaveBeenCalledTimes(1))
    expect(mockMutateAsync).toHaveBeenCalledWith({
      datasetId: DATASET_ID,
      data: {
        dataSinkType: DATASINK_TYPES.POSTGIS,
        name: 'Test Storage 1',
        description: undefined,
        configuration: {
          tables: [
            { name: 'stations', element: WEATHER_URN },
            { name: 'sensors', element: WEATHER_URN },
          ],
        },
      },
    })
    expect(onClose).toHaveBeenCalled()
  })

  it.each([
    [
      'two tables of the list with one name',
      mockApiError(400, "Two tables of the list are named 'stations'", 'urn:civitas:error:INVALID_INPUT'),
    ],
    [
      'a name the dataset already has',
      mockApiError(409, "This dataset already has a table 'stations'", 'urn:civitas:error:UNIQUE_CONSTRAINT_VIOLATION'),
    ],
  ])('shows the refusal of %s at the block and stays open', async (_case, error) => {
    mockMutateAsync.mockRejectedValue(error)
    renderModal(DATASINK_TYPES.POSTGIS)
    await userEvent.type(nameField(), 'Test Storage 1')
    await fillTable(0, 'stations')
    await userEvent.click(createButton())

    expect(await screen.findByText(texts.modal.mainTableNameTaken)).toBeInTheDocument()
    expect(tableNameFields()[0]).toHaveAccessibleDescription(expect.stringContaining(texts.modal.mainTableNameTaken))
    expect(tableNameFields()[0]).toHaveFocus()
    expect(onClose).not.toHaveBeenCalled()
  })

  it('reports the created storage once to onCreated', async () => {
    const createdStorage = { id: 'sink-geo', dataSinkType: DATASINK_TYPES.POSTGIS, name: 'Test Storage 1' } as DataSink
    mockMutateAsync.mockResolvedValue({ data: createdStorage })
    const onCreated = vi.fn()
    renderModal(DATASINK_TYPES.POSTGIS, onCreated)
    await userEvent.type(nameField(), 'Test Storage 1')
    await fillTable(0, 'stations')
    await userEvent.click(createButton())

    await waitFor(() => expect(onClose).toHaveBeenCalled())
    expect(onCreated).toHaveBeenCalledTimes(1)
    expect(onCreated).toHaveBeenCalledWith(createdStorage)
  })

  it('offers a remove button on each block while there is more than one, and removes the chosen block', async () => {
    renderModal(DATASINK_TYPES.POSTGIS)
    await userEvent.type(tableNameFields()[0], 'stations')
    await userEvent.click(screen.getByRole('button', { name: texts.modal.addTable }))
    await userEvent.type(tableNameFields()[1], 'sensors')
    expect(screen.getByRole('button', { name: removeTableButtonName(1) })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: removeTableButtonName(2) })).toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: removeTableButtonName(1) }))
    expect(tableNameFields()).toHaveLength(1)
    expect(tableNameFields()[0]).toHaveValue('sensors')
    expect(screen.queryByRole('button', { name: removeTableButtonName(1) })).not.toBeInTheDocument()
  })

  it('moves the focus into a new block and back to the add button after a removal', async () => {
    renderModal(DATASINK_TYPES.POSTGIS)
    const addButton = screen.getByRole('button', { name: texts.modal.addTable })
    await userEvent.click(addButton)
    await waitFor(() => expect(dataStructureButtons()[1]).toHaveFocus())

    await userEvent.click(screen.getByRole('button', { name: removeTableButtonName(2) }))
    expect(addButton).toHaveFocus()
  })

  it('sends nothing when the user cancels', async () => {
    renderModal(DATASINK_TYPES.POSTGIS)
    await fillTable(0, 'stations')
    await userEvent.click(cancelButton())
    expect(onClose).toHaveBeenCalled()
    expect(mockMutateAsync).not.toHaveBeenCalled()
  })

  describe('edit mode', () => {
    it('locks a provisioned table and shows one scheduled for deletion apart and read-only', () => {
      renderModal(DATASINK_TYPES.POSTGIS, undefined, { dataSink: savedGeoStorage() })
      expect(tableNameFields()).toHaveLength(1)
      expect(tableNameFields()[0]).toHaveValue('roads')
      expect(tableNameFields()[0]).toBeDisabled()
      expect(dataStructureButtons()[0]).toBeDisabled()
      const scheduled = screen.getByTestId('scheduledTableBlock-table-gone')
      expect(scheduled).toHaveTextContent('rivers')
      expect(scheduled).toHaveTextContent(texts.status.SCHEDULED_FOR_DELETION)
      expect(screen.getByRole('button', { name: texts.modal.addTable })).toBeEnabled()
    })

    it('names the Data structure and its version under a table scheduled for deletion', () => {
      const dataSink = savedGeoStorage()
      dataSink.configuration.tables[1].dataStructureVersion = {
        id: 'v-1',
        dataStructureId: 'ds-weather',
      } as DataSinkTable['dataStructureVersion']
      renderModal(DATASINK_TYPES.POSTGIS, undefined, { dataSink })

      const scheduled = screen.getByTestId('scheduledTableBlock-table-gone')
      expect(within(scheduled).getByRole('heading', { name: 'rivers' })).toBeInTheDocument()
      expect(scheduled).toHaveTextContent('Weather · Version 1.0')
    })

    it('appends an empty table block when asked to', () => {
      renderModal(DATASINK_TYPES.POSTGIS, undefined, { dataSink: savedGeoStorage(), isNewTableAppended: true })
      expect(tableNameFields()).toHaveLength(2)
      expect(tableNameFields()[1]).toBeEnabled()
      expect(tableNameFields()[1]).toHaveValue('')
      expect(dataStructureButtons()[1]).toBeEnabled()
    })

    it('keeps the name of a table scheduled for deletion reserved', async () => {
      renderModal(DATASINK_TYPES.POSTGIS, undefined, { dataSink: savedGeoStorage() })
      await userEvent.click(screen.getByRole('button', { name: texts.modal.addTable }))
      await fillTable(1, 'rivers')
      await userEvent.click(saveButton())

      expect(await screen.findByText(texts.modal.mainTableNameTaken)).toBeInTheDocument()
      expect(mockUpdateAsync).not.toHaveBeenCalled()
    })

    it('saves the active saved tables by id and the new one without, and no table scheduled for deletion', async () => {
      renderModal(DATASINK_TYPES.POSTGIS, undefined, { dataSink: savedGeoStorage() })
      await userEvent.click(screen.getByRole('button', { name: texts.modal.addTable }))
      await fillTable(1, 'stations')
      await userEvent.click(saveButton())

      await waitFor(() => expect(mockUpdateAsync).toHaveBeenCalled())
      expect(mockUpdateAsync.mock.calls[0][0].data.configuration).toEqual({
        tables: [
          { id: 'table-1', name: 'roads', element: 'urn:test:element:roads' },
          { name: 'stations', element: WEATHER_URN },
        ],
        entityTypes: [],
      })
    })

    it('lets the user remove a single new block', async () => {
      renderModal(DATASINK_TYPES.POSTGIS, undefined, { dataSink: savedGeoStorage() })
      await userEvent.click(screen.getByRole('button', { name: texts.modal.addTable }))

      await userEvent.click(screen.getByRole('button', { name: removeTableButtonName(2) }))
      expect(tableNameFields()).toHaveLength(1)
      expect(tableNameFields()[0]).toHaveValue('roads')
    })

    it('rejects a new name that an active saved table has, ignoring case', async () => {
      renderModal(DATASINK_TYPES.POSTGIS, undefined, { dataSink: savedGeoStorage() })
      await userEvent.click(screen.getByRole('button', { name: texts.modal.addTable }))
      await fillTable(1, 'roads')
      await userEvent.click(saveButton())

      expect(await screen.findByText(texts.modal.mainTableNameTaken)).toBeInTheDocument()
      expect(tableNameFields()[1]).toHaveAccessibleDescription(expect.stringContaining(texts.modal.mainTableNameTaken))
      expect(mockUpdateAsync).not.toHaveBeenCalled()
    })

    it('starts a storage without tables with no block and saves it without tables', async () => {
      const dataSink = savedGeoStorage()
      dataSink.configuration.tables = []
      renderModal(DATASINK_TYPES.POSTGIS, undefined, { dataSink })
      expect(screen.queryByRole('textbox', { name: new RegExp(`^${texts.modal.mainTableName}`) })).toBeNull()
      expect(screen.getByRole('heading', { name: new RegExp(`^${texts.modal.tables}$`) })).toBeInTheDocument()

      await userEvent.click(screen.getByRole('button', { name: texts.modal.addTable }))
      await userEvent.click(screen.getByRole('button', { name: removeTableButtonName(1) }))
      expect(screen.queryByRole('textbox', { name: new RegExp(`^${texts.modal.mainTableName}`) })).toBeNull()
      await userEvent.click(saveButton())

      await waitFor(() => expect(mockUpdateAsync).toHaveBeenCalled())
      expect(mockUpdateAsync.mock.calls[0][0].data.configuration).toEqual({ tables: [], entityTypes: [] })
    })

    it('lets the user choose a Data structure for a saved table without one and sends it with the id', async () => {
      const dataSink = savedGeoStorage()
      dataSink.configuration.tables = [{ ...table('table-1', 'roads'), element: undefined }]
      renderModal(DATASINK_TYPES.POSTGIS, undefined, { dataSink })
      expect(tableNameFields()[0]).toBeDisabled()
      expect(dataStructureButtons()[0]).toBeEnabled()
      expect(dataStructureButtons()[0]).toHaveAccessibleName(
        `${messages.dataStructurePicker.label} * ${messages.dataStructurePicker.select}`,
      )

      await userEvent.click(saveButton())
      expect(await screen.findByText(messages.common.errors.required)).toBeInTheDocument()
      expect(dataStructureButtons()[0]).toHaveFocus()
      expect(mockUpdateAsync).not.toHaveBeenCalled()

      await pickWeather()
      await userEvent.click(saveButton())
      await waitFor(() => expect(mockUpdateAsync).toHaveBeenCalled())
      expect(mockUpdateAsync.mock.calls[0][0].data.configuration.tables).toEqual([
        { id: 'table-1', name: 'roads', element: WEATHER_URN },
      ])
    })

    describe('changing and removing saved tables', () => {
      const configuredStorage = (overrides: Partial<ReturnType<typeof table>> = {}): DataSink => {
        const dataSink = savedGeoStorage()
        dataSink.configuration.tables = [
          { ...table('table-1', 'roads'), ...overrides },
          table('table-2', 'lakes', 'CONFIGURED'),
        ]
        return dataSink
      }

      describe('with a table that another user saved after the modal opened', () => {
        const withParks = () => {
          const latest = configuredStorage()
          latest.configuration.tables.push(table('table-new', 'parks', 'CONFIGURED'))
          return latest
        }

        it('keeps that table in the update', async () => {
          latestDataSinks.current = [withParks()]
          renderModal(DATASINK_TYPES.POSTGIS, undefined, { dataSink: configuredStorage() })
          await userEvent.click(saveButton())

          await waitFor(() => expect(mockUpdateAsync).toHaveBeenCalled())
          expect(mockUpdateAsync.mock.calls[0][0].data.configuration.tables).toEqual([
            { id: 'table-1', name: 'roads', element: 'urn:test:element:roads' },
            { id: 'table-2', name: 'lakes', element: 'urn:test:element:lakes' },
            { id: 'table-new', name: 'parks', element: 'urn:test:element:parks' },
          ])
        })

        it('does not bring back a table the user removed', async () => {
          latestDataSinks.current = [withParks()]
          renderModal(DATASINK_TYPES.POSTGIS, undefined, { dataSink: configuredStorage() })
          await removeVia(tableMenuName(2))
          await userEvent.click(saveButton())

          await waitFor(() => expect(mockUpdateAsync).toHaveBeenCalled())
          expect(mockUpdateAsync.mock.calls[0][0].data.configuration.tables.map((t: { id: string }) => t.id)).toEqual([
            'table-1',
            'table-new',
          ])
        })
      })

      it('renames a table that is not provisioned and sends it with its id', async () => {
        renderModal(DATASINK_TYPES.POSTGIS, undefined, { dataSink: configuredStorage() })
        await userEvent.clear(tableNameFields()[1])
        await userEvent.type(tableNameFields()[1], 'ponds')
        await userEvent.click(saveButton())

        await waitFor(() => expect(mockUpdateAsync).toHaveBeenCalled())
        expect(mockUpdateAsync.mock.calls[0][0].data.configuration.tables).toEqual([
          { id: 'table-1', name: 'roads', element: 'urn:test:element:roads' },
          { id: 'table-2', name: 'ponds', element: 'urn:test:element:lakes' },
        ])
      })

      it('checks a changed name of a saved table but not an unchanged one', async () => {
        const dataSink = configuredStorage()
        dataSink.configuration.tables[1] = table('table-2', 'Legacy_Lakes', 'CONFIGURED')
        renderModal(DATASINK_TYPES.POSTGIS, undefined, { dataSink })
        await userEvent.click(saveButton())
        await waitFor(() => expect(mockUpdateAsync).toHaveBeenCalledTimes(1))

        await userEvent.type(tableNameFields()[1], 'X')
        await userEvent.click(saveButton())
        expect(await screen.findByText(texts.modal.mainTableNameInvalid)).toBeInTheDocument()
        expect(mockUpdateAsync).toHaveBeenCalledTimes(1)
      })

      it('removes a table that is not provisioned without asking', async () => {
        renderModal(DATASINK_TYPES.POSTGIS, undefined, { dataSink: configuredStorage() })
        await removeVia(tableMenuName(2))
        expect(screen.getByRole('button', { name: texts.modal.addTable })).toHaveFocus()
        await userEvent.click(saveButton())

        await waitFor(() => expect(mockUpdateAsync).toHaveBeenCalled())
        expect(mockUpdateAsync.mock.calls[0][0]).toMatchObject({
          isDataLossConfirmed: false,
          data: { configuration: { tables: [{ id: 'table-1', name: 'roads', element: 'urn:test:element:roads' }] } },
        })
      })

      describe('when a removed table was provisioned meanwhile', () => {
        const removalNotConfirmed = () =>
          mockApiError(409, 'Confirm the data loss', 'urn:civitas:error:REMOVAL_NOT_CONFIRMED', {
            removal: { dataSinks: [], tables: [{ id: 'table-2', name: 'lakes' }], layers: [], apis: [] },
          })

        const removeLakesAndSave = async () => {
          mockUpdateAsync.mockRejectedValueOnce(removalNotConfirmed())
          renderModal(DATASINK_TYPES.POSTGIS, undefined, { dataSink: configuredStorage() })
          await removeVia(tableMenuName(2))
          await userEvent.click(saveButton())
          return screen.findByRole('dialog', { name: DATA_LOSS_TITLE })
        }

        it('asks for the data loss and saves again with the confirmation', async () => {
          const invalidateQueries = vi.spyOn(queryClient, 'invalidateQueries')
          const dialog = await removeLakesAndSave()

          expect(dialog).toHaveTextContent(
            'Die gespeicherten Daten der Tabelle lakes werden bei der nächsten Freigabe gelöscht.',
          )
          expect(invalidateQueries).toHaveBeenCalledWith({ queryKey: ['datasinks', DATASET_ID] })
          await confirmRemovalIn(dialog)

          await waitFor(() => expect(mockUpdateAsync).toHaveBeenCalledTimes(2))
          expect(mockUpdateAsync.mock.calls[1][0]).toMatchObject({ isDataLossConfirmed: true })
          await waitFor(() => expect(onClose).toHaveBeenCalled())
          expect(toast.error).not.toHaveBeenCalled()
        })

        it('saves nothing more when the user keeps the data', async () => {
          const dialog = await removeLakesAndSave()
          await userEvent.click(within(dialog).getByRole('button', { name: 'Abbrechen' }))

          await waitFor(() => expect(screen.getByTestId('confirmButton')).toHaveFocus())
          expect(mockUpdateAsync).toHaveBeenCalledTimes(1)
          expect(onClose).not.toHaveBeenCalled()
          expect(toast.error).not.toHaveBeenCalled()
        })
      })

      it('asks when the user removes a provisioned table and saves without another question', async () => {
        renderModal(DATASINK_TYPES.POSTGIS, undefined, { dataSink: configuredStorage() })
        await removeVia(tableMenuName(1))

        const dialog = await screen.findByRole('dialog', { name: DATA_LOSS_TITLE })
        expect(dialog).toHaveTextContent(
          'Die gespeicherten Daten der Tabelle roads werden bei der nächsten Freigabe gelöscht.',
        )
        await confirmRemovalIn(dialog)
        await waitFor(() => expect(tableNameFields()).toHaveLength(1))
        await waitFor(() => expect(screen.getByRole('button', { name: texts.modal.addTable })).toHaveFocus())
        expect(mockUpdateAsync).not.toHaveBeenCalled()

        await userEvent.click(saveButton())
        await waitFor(() => expect(mockUpdateAsync).toHaveBeenCalledTimes(1))
        expect(screen.queryByRole('dialog', { name: DATA_LOSS_TITLE })).not.toBeInTheDocument()
        expect(mockUpdateAsync.mock.calls[0][0]).toMatchObject({
          isDataLossConfirmed: true,
          data: { configuration: { tables: [{ id: 'table-2', name: 'lakes', element: 'urn:test:element:lakes' }] } },
        })
      })

      it('reserves the name of a removed provisioned table before the save', async () => {
        renderModal(DATASINK_TYPES.POSTGIS, undefined, { dataSink: configuredStorage() })
        await removeVia(tableMenuName(1))
        await confirmRemovalIn(await screen.findByRole('dialog', { name: DATA_LOSS_TITLE }))
        await waitFor(() => expect(tableNameFields()).toHaveLength(1))

        await userEvent.click(screen.getByRole('button', { name: texts.modal.addTable }))
        await fillTable(1, 'roads')
        await userEvent.click(saveButton())

        expect(await screen.findByText(texts.modal.mainTableNameTaken)).toBeInTheDocument()
        expect(tableNameFields()[1]).toHaveAccessibleDescription(
          expect.stringContaining(texts.modal.mainTableNameTaken),
        )
        expect(mockUpdateAsync).not.toHaveBeenCalled()
      })

      it('keeps the name of a removed table that is not provisioned free', async () => {
        renderModal(DATASINK_TYPES.POSTGIS, undefined, { dataSink: configuredStorage() })
        await removeVia(tableMenuName(2))
        await userEvent.click(screen.getByRole('button', { name: texts.modal.addTable }))
        await fillTable(1, 'lakes')
        await userEvent.click(saveButton())

        await waitFor(() => expect(mockUpdateAsync).toHaveBeenCalled())
        expect(screen.queryByText(texts.modal.mainTableNameTaken)).not.toBeInTheDocument()
      })

      it('keeps the table when the user cancels and asks again only for a new removal', async () => {
        renderModal(DATASINK_TYPES.POSTGIS, undefined, { dataSink: configuredStorage() })
        await removeVia(tableMenuName(1))
        const dialog = await screen.findByRole('dialog', { name: DATA_LOSS_TITLE })
        await userEvent.click(within(dialog).getByRole('button', { name: 'Abbrechen' }))

        await waitFor(() => expect(screen.getByRole('button', { name: tableMenuName(1) })).toHaveFocus())
        expect(tableNameFields()).toHaveLength(2)
        await userEvent.click(screen.getByRole('button', { name: tableMenuName(1) }))
        await userEvent.keyboard('{Escape}')
        await waitFor(() => expect(screen.queryByRole('menu')).not.toBeInTheDocument())
        expect(screen.queryByRole('dialog', { name: DATA_LOSS_TITLE })).not.toBeInTheDocument()

        await userEvent.click(saveButton())
        await waitFor(() => expect(mockUpdateAsync).toHaveBeenCalled())
        expect(mockUpdateAsync.mock.calls[0][0]).toMatchObject({ isDataLossConfirmed: false })
        expect(mockUpdateAsync.mock.calls[0][0].data.configuration.tables).toHaveLength(2)
      })

      it('blocks the removal of a table that a pipeline uses and names the pipeline', async () => {
        mockPipelines.data = [
          { id: 'p-1', name: 'Test Pipeline 1', model: { nodes: [{ id: 'n-1', kind: 'sink', tableId: 'table-2' }] } },
        ]
        renderModal(DATASINK_TYPES.POSTGIS, undefined, { dataSink: configuredStorage() })
        expect(screen.getByRole('button', { name: texts.usage.inUse })).toHaveAccessibleDescription(
          expect.stringContaining('Pipeline Test Pipeline 1'),
        )
        expect(dataStructureButtons()[1]).toBeDisabled()
        await userEvent.click(screen.getByRole('button', { name: tableMenuName(2) }))
        expect(screen.getByRole('menuitem', { name: texts.modal.remove })).toHaveAttribute('aria-disabled', 'true')
      })

      describe('with Layers', () => {
        const storageWithLayers = () => {
          const dataSink = configuredStorage({ inUseByLayer: true })
          dataSink.configuration.tables[1].inUseByLayer = true
          return dataSink
        }

        beforeEach(() => {
          mockLayers.data = [
            { id: 'layer-1', tableId: 'table-1', title: 'Test Layer 1' },
            { id: 'layer-2', tableId: 'table-2', title: 'Test Layer 2' },
            { id: 'layer-3', tableId: 'table-2', title: 'Test Layer 3' },
          ]
        })

        it('names the Layers when the user removes their table and reloads them after the save', async () => {
          const invalidateQueries = vi.spyOn(queryClient, 'invalidateQueries')
          renderModal(DATASINK_TYPES.POSTGIS, undefined, { dataSink: storageWithLayers() })
          await removeVia(tableMenuName(2))

          const dialog = await screen.findByRole('dialog', { name: texts.modal.layerLossTitle })
          expect(dialog).toHaveTextContent('Die API-Layer Test Layer 2, Test Layer 3 werden beim Speichern gelöscht.')
          expect(dialog).not.toHaveTextContent('Test Layer 1')
          expect(dialog).not.toHaveTextContent('gespeicherten Daten')
          await confirmRemovalIn(dialog)
          await waitFor(() => expect(tableNameFields()).toHaveLength(1))
          await userEvent.click(saveButton())

          await waitFor(() => expect(mockUpdateAsync).toHaveBeenCalled())
          expect(mockUpdateAsync.mock.calls[0][0]).toMatchObject({
            isDataLossConfirmed: false,
            data: { configuration: { tables: [{ id: 'table-1' }] } },
          })
          await waitFor(() => expect(invalidateQueries).toHaveBeenCalledWith({ queryKey: ['layers', DATASET_ID] }))
        })

        it('names the lost data and the Layers of a provisioned table in one question', async () => {
          renderModal(DATASINK_TYPES.POSTGIS, undefined, { dataSink: storageWithLayers() })
          await removeVia(tableMenuName(1))

          const dialog = await screen.findByRole('dialog', { name: DATA_LOSS_TITLE })
          expect(dialog).toHaveTextContent('Die gespeicherten Daten der Tabelle roads werden')
          expect(dialog).toHaveTextContent('Der API-Layer Test Layer 1 wird beim Speichern gelöscht.')
        })

        it('still asks when the Layers are not loaded', async () => {
          mockLayers.data = undefined
          renderModal(DATASINK_TYPES.POSTGIS, undefined, { dataSink: storageWithLayers() })
          await removeVia(tableMenuName(2))

          const dialog = await screen.findByRole('dialog', { name: texts.modal.layerLossTitle })
          expect(dialog).toHaveTextContent('Die API-Layer der Tabelle werden beim Speichern gelöscht.')
        })
      })

      it('blocks the removal and the Data structure of a saved table while the pipelines load', async () => {
        mockPipelines.data = undefined
        renderModal(DATASINK_TYPES.POSTGIS, undefined, { dataSink: configuredStorage() })
        expect(dataStructureButtons()[1]).toBeDisabled()
        expect(screen.queryByText(texts.modal.pipelinesLoadError)).not.toBeInTheDocument()
        await userEvent.click(screen.getByRole('button', { name: tableMenuName(2) }))
        expect(screen.getByRole('menuitem', { name: texts.modal.remove })).toHaveAttribute('aria-disabled', 'true')
      })

      it('blocks the removal and the Data structure of a saved table and says why when the pipelines fail to load', async () => {
        mockPipelines.data = undefined
        mockPipelines.isError = true
        renderModal(DATASINK_TYPES.POSTGIS, undefined, { dataSink: configuredStorage() })
        expect(screen.getByText(texts.modal.pipelinesLoadError)).toBeInTheDocument()
        expect(dataStructureButtons()[1]).toBeDisabled()
        await userEvent.click(screen.getByRole('button', { name: tableMenuName(2) }))
        expect(screen.getByRole('menuitem', { name: texts.modal.remove })).toHaveAttribute('aria-disabled', 'true')
      })

      it('offers no new table and no Data structure choice without the right to read Data structures', () => {
        renderModal(DATASINK_TYPES.POSTGIS, undefined, { dataSink: configuredStorage(), canPickDataStructures: false })
        expect(screen.queryByRole('button', { name: texts.modal.addTable })).not.toBeInTheDocument()
        expect(dataStructureButtons()[1]).toBeDisabled()
        expect(tableNameFields()[1]).toBeEnabled()
      })

      describe('with a saved table that another user removed after the modal opened', () => {
        const reloadButton = () => screen.getByRole('button', { name: messages.common.errors.tryAgain })

        it.each([
          ['deleted', [table('table-1', 'roads')]],
          ['scheduled for deletion', [table('table-1', 'roads'), table('table-2', 'lakes', 'SCHEDULED_FOR_DELETION')]],
        ])('saves nothing while the table is %s and reloads the storage on request', async (_case, latestTables) => {
          const latest = configuredStorage()
          latest.configuration.tables = latestTables
          latestDataSinks.current = [latest]
          renderModal(DATASINK_TYPES.POSTGIS, undefined, { dataSink: configuredStorage() })
          await userEvent.click(saveButton())

          expect(await screen.findByText(texts.modal.changedMeanwhile)).toBeInTheDocument()
          expect(mockUpdateAsync).not.toHaveBeenCalled()
          expect(saveButton()).toBeDisabled()

          await userEvent.click(reloadButton())
          await waitFor(() => expect(tableNameFields()).toHaveLength(1))
          expect(screen.queryByText(texts.modal.changedMeanwhile)).not.toBeInTheDocument()
          await userEvent.click(saveButton())

          await waitFor(() => expect(mockUpdateAsync).toHaveBeenCalled())
          expect(mockUpdateAsync.mock.calls[0][0].data.configuration.tables).toEqual([
            { id: 'table-1', name: 'roads', element: 'urn:test:element:roads' },
          ])
        })

        it('offers the reload when the backend refuses a change to a table that changed meanwhile', async () => {
          mockUpdateAsync.mockRejectedValue(
            mockApiError(
              409,
              'The table is provisioned; its name and Data structure version can no longer change. Add a new table instead',
              'urn:civitas:error:RESOURCE_IN_USE',
            ),
          )
          renderModal(DATASINK_TYPES.POSTGIS, undefined, { dataSink: configuredStorage() })
          await userEvent.click(saveButton())

          expect(await screen.findByText(texts.modal.changedMeanwhile)).toBeInTheDocument()
          expect(reloadButton()).toBeInTheDocument()
          expect(toast.error).not.toHaveBeenCalled()
          expect(onClose).not.toHaveBeenCalled()
        })
      })

      it('reports the refusal of an unconfirmed data loss as a message', async () => {
        mockUpdateAsync.mockRejectedValue(
          mockApiError(
            409,
            'This request deletes the stored data of the tables roads; set confirmDataLoss=true to proceed',
            'urn:civitas:error:REMOVAL_NOT_CONFIRMED',
          ),
        )
        renderModal(DATASINK_TYPES.POSTGIS, undefined, { dataSink: configuredStorage() })
        await userEvent.click(saveButton())

        await waitFor(() => expect(toast.error).toHaveBeenCalledWith(texts.messages.updateError))
        expect(onClose).not.toHaveBeenCalled()
      })

      it('reports a table that a pipeline selected meanwhile', async () => {
        const invalidateQueries = vi.spyOn(queryClient, 'invalidateQueries')
        mockUpdateAsync.mockRejectedValue(
          mockApiError(
            409,
            'Cannot remove table lakes: a sink node selects it; remove it from its Pipelines first',
            'urn:civitas:error:RESOURCE_IN_USE',
          ),
        )
        renderModal(DATASINK_TYPES.POSTGIS, undefined, { dataSink: configuredStorage() })
        await removeVia(tableMenuName(2))
        await userEvent.click(saveButton())

        await waitFor(() => expect(toast.error).toHaveBeenCalledWith(texts.modal.tableInUse))
        expect(invalidateQueries).toHaveBeenCalledWith({ queryKey: ['pipelines', DATASET_ID] })
        expect(onClose).not.toHaveBeenCalled()
      })
    })
  })
})
