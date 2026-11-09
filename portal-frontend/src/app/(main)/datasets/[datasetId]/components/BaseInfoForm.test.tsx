import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { FormProvider, useForm } from 'react-hook-form'
import { vi } from 'vitest'

import { useGetCurrentUser } from '@/app/services/api/users/clientRequests'
import { DatasetPermissionSubject } from '@/hooks/use-dataset-permissions'
import { PERMISSION_NAMES, PermissionName } from '@/types/currentUser'
import { DATASET_STATUS_TYPES, DatasetFormDraft } from '@/types/datasets'

import { BaseInfoForm } from './BaseInfoForm'

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
}))

vi.mock('@/hooks/use-mobile', () => ({
  useIsMobile: () => false,
}))

vi.mock('@/app/services/api/users/clientRequests', () => ({
  useGetCurrentUser: vi.fn(),
}))

// Lets the user edit the dataset and move it into every pool.
const MOVE_PERMISSIONS: PermissionName[] = [
  PERMISSION_NAMES.DATASET_UPDATE,
  PERMISSION_NAMES.DATASET_CREATE,
  PERMISSION_NAMES.DATAPOOL_UPDATE,
]

const mockAssignments = (
  assignments: { scopeType: string; scopeId: string | null; permissions: PermissionName[] }[],
) => {
  vi.mocked(useGetCurrentUser).mockReturnValue({
    data: {
      username: 'test',
      email: 'test@test.com',
      title: 'MR' as const,
      firstName: 'Test',
      lastName: 'User',
      assignments,
    },
  } as ReturnType<typeof useGetCurrentUser>)
}

const mockCurrentUser = (
  permissions: PermissionName[],
  scopeType: 'TENANT' | 'DATAPOOL' = 'TENANT',
  scopeId: string | null = null,
  tenantPermissions: PermissionName[] = MOVE_PERMISSIONS,
) =>
  mockAssignments([
    { scopeType, scopeId, permissions },
    { scopeType: 'TENANT', scopeId: null, permissions: tenantPermissions },
  ])

const mockedDatapoolOptions = [
  { value: 'datapool-1', label: 'Datapool 1' },
  { value: 'datapool-2', label: 'Datapool 2' },
]

const mockedDataset: DatasetPermissionSubject = {
  id: '1',
  dataSetStatus: DATASET_STATUS_TYPES.DRAFT,
  datapool: { id: 'datapool-1', name: 'Datapool 1' },
}

const TestWrapper = ({ isReadOnly = true, isLoading = false }: { isReadOnly?: boolean; isLoading?: boolean }) => {
  const form = useForm<DatasetFormDraft>({
    defaultValues: {
      id: '1',
      name: 'Dataset 1',
      description: 'Description',
      openDataAccess: false,
      datapoolId: 'datapool-1',
    },
  })
  return (
    <FormProvider {...form}>
      <BaseInfoForm
        form={form}
        isReadOnly={isReadOnly}
        isLoading={isLoading}
        datapoolOptions={mockedDatapoolOptions}
        dataset={mockedDataset}
      />
    </FormProvider>
  )
}

describe('BaseInfoForm', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mockCurrentUser([PERMISSION_NAMES.DATAPOOL_READ], 'DATAPOOL', 'datapool-1')
  })

  it('renders the section title', () => {
    render(<TestWrapper />)
    expect(screen.getByText('overview.info.title')).toBeInTheDocument()
  })

  it('shows a loading spinner instead of fields when isLoading is true', () => {
    render(<TestWrapper isLoading={true} />)
    expect(screen.getByText('loading')).toBeInTheDocument()
    expect(screen.queryByTestId('nameTextField')).not.toBeInTheDocument()
  })

  it('shows fields when isLoading is false', () => {
    render(<TestWrapper isLoading={false} />)
    expect(screen.queryByText('loading')).not.toBeInTheDocument()
    expect(screen.getByTestId('nameTextField')).toBeInTheDocument()
  })

  it('shows the completion icon when the dataset has a name', () => {
    render(<TestWrapper />)
    expect(document.querySelector('svg.lucide-circle-check-big')).toBeInTheDocument()
    expect(document.querySelector('svg.lucide-circle:not(.lucide-circle-check-big)')).not.toBeInTheDocument()
  })

  it('shows the incomplete icon when the dataset name is empty', () => {
    const TestWrapperEmpty = () => {
      const form = useForm<DatasetFormDraft>({ defaultValues: { id: '1', name: '' } })
      return (
        <FormProvider {...form}>
          <BaseInfoForm form={form} isReadOnly={true} isLoading={false} datapoolOptions={[]} dataset={mockedDataset} />
        </FormProvider>
      )
    }
    render(<TestWrapperEmpty />)
    expect(document.querySelector('svg.lucide-circle-dashed')).toBeInTheDocument()
    expect(document.querySelector('svg.lucide-circle-check-big')).not.toBeInTheDocument()
  })

  it('shows the name field with its default value', () => {
    render(<TestWrapper />)
    expect(screen.getByDisplayValue('Dataset 1')).toBeInTheDocument()
  })

  it('shows the description field with its default value', () => {
    render(<TestWrapper />)
    expect(screen.getByDisplayValue('Description')).toBeInTheDocument()
  })

  it('renders the datapool select', () => {
    render(<TestWrapper />)
    expect(screen.getByTestId('datapoolIdSelectTrigger')).toBeInTheDocument()
  })

  it('disables all fields when isReadOnly is true', () => {
    render(<TestWrapper isReadOnly={true} />)
    expect(screen.getByTestId('nameTextField')).toBeDisabled()
    expect(screen.getByRole('combobox')).toBeDisabled()
    expect(screen.getByTestId('descriptionTextArea')).toBeDisabled()
  })

  it('enables all fields when isReadOnly is false', () => {
    render(<TestWrapper isReadOnly={false} />)
    expect(screen.getByTestId('nameTextField')).not.toBeDisabled()
    expect(screen.getByRole('combobox')).not.toBeDisabled()
    expect(screen.getByTestId('descriptionTextArea')).not.toBeDisabled()
  })

  it('renders without errors when datapoolOptions is empty', () => {
    const TestWrapperNoOptions = () => {
      const form = useForm<DatasetFormDraft>({ defaultValues: { id: '1', name: 'Dataset 1' } })
      return (
        <FormProvider {...form}>
          <BaseInfoForm form={form} isReadOnly={true} isLoading={false} datapoolOptions={[]} dataset={mockedDataset} />
        </FormProvider>
      )
    }
    render(<TestWrapperNoOptions />)
    expect(screen.getByTestId('datapoolIdSelectTrigger')).toBeInTheDocument()
  })

  describe('Datapool permission guards', () => {
    it('disables the datapool select when user has no DATAPOOL_READ permission', () => {
      mockCurrentUser([])
      render(<TestWrapper isReadOnly={false} />)
      expect(screen.getByRole('combobox')).toBeDisabled()
    })

    it('shows "anonymousDatapool" when user has no DATAPOOL_READ and a datapool is assigned', () => {
      mockCurrentUser([])
      render(<TestWrapper isReadOnly={false} />)
      expect(screen.getByRole('combobox')).toHaveTextContent('anonymousDatapool')
    })

    it('does not show "anonymousDatapool" when user has no DATAPOOL_READ and no datapool is assigned', () => {
      mockCurrentUser([])
      const TestWrapperNoDatapool = () => {
        const form = useForm<DatasetFormDraft>({ defaultValues: { id: '1', name: 'Dataset 1', datapoolId: null } })
        return (
          <FormProvider {...form}>
            <BaseInfoForm
              form={form}
              isReadOnly={false}
              isLoading={false}
              datapoolOptions={[]}
              dataset={mockedDataset}
            />
          </FormProvider>
        )
      }
      render(<TestWrapperNoDatapool />)
      expect(screen.queryByText('anonymousDatapool')).not.toBeInTheDocument()
    })

    it('enables the datapool select when user has DATAPOOL_READ but no scoped permission for the assigned datapool', () => {
      mockCurrentUser([PERMISSION_NAMES.DATAPOOL_READ], 'DATAPOOL', 'other-pool')
      render(<TestWrapper isReadOnly={false} />)
      expect(screen.getByRole('combobox')).not.toBeDisabled()
    })

    it('shows "anonymousDatapool" as option when user has DATAPOOL_READ but no scoped permission for the assigned datapool', () => {
      mockCurrentUser([PERMISSION_NAMES.DATAPOOL_READ], 'DATAPOOL', 'other-pool')
      render(<TestWrapper isReadOnly={false} />)
      fireEvent.click(screen.getByRole('combobox'))
      expect(screen.getAllByText('anonymousDatapool').length).toBeGreaterThan(0)
      expect(screen.queryByText('Datapool 1')).not.toBeInTheDocument()
      expect(screen.getByText('Datapool 2')).toBeInTheDocument()
    })
  })

  describe('Datapool move permissions', () => {
    const POOL_OPTIONS = [
      { value: 'datapool-1', label: 'Datapool 1' },
      { value: 'datapool-2', label: 'Datapool 2' },
      { value: 'datapool-3', label: 'Datapool 3' },
    ]

    const renderForm = (dataset = mockedDataset) => {
      const Wrapper = () => {
        const form = useForm<DatasetFormDraft>({
          defaultValues: { id: '1', name: 'Dataset 1', description: 'Description', datapoolId: 'datapool-1' },
        })
        return (
          <FormProvider {...form}>
            <BaseInfoForm
              form={form}
              isReadOnly={false}
              isLoading={false}
              datapoolOptions={POOL_OPTIONS}
              dataset={dataset}
            />
          </FormProvider>
        )
      }
      render(<Wrapper />)
    }

    it('lists only the pools the user may create datasets in, and keeps the current pool', () => {
      mockAssignments([
        {
          scopeType: 'TENANT',
          scopeId: null,
          permissions: [
            PERMISSION_NAMES.DATAPOOL_READ,
            PERMISSION_NAMES.DATASET_UPDATE,
            PERMISSION_NAMES.DATAPOOL_UPDATE,
          ],
        },
        { scopeType: 'DATAPOOL', scopeId: 'datapool-2', permissions: [PERMISSION_NAMES.DATASET_CREATE] },
      ])
      renderForm()
      fireEvent.click(screen.getByRole('combobox'))
      const list = within(screen.getByTestId('datapoolIdSelectContent'))
      expect(list.getByText('Datapool 1')).toBeInTheDocument()
      expect(list.getByText('Datapool 2')).toBeInTheDocument()
      expect(list.queryByText('Datapool 3')).not.toBeInTheDocument()
    })

    it('enables the select when the user may change the pool', () => {
      mockCurrentUser([PERMISSION_NAMES.DATAPOOL_READ])
      renderForm()
      expect(screen.getByRole('combobox')).not.toBeDisabled()
    })

    it.each([
      ['DATASET_UPDATE', PERMISSION_NAMES.DATASET_UPDATE],
      ['DATAPOOL_UPDATE on the current pool', PERMISSION_NAMES.DATAPOOL_UPDATE],
    ])('disables the select without %s', (_name, missing) => {
      mockCurrentUser(
        [PERMISSION_NAMES.DATAPOOL_READ],
        'TENANT',
        null,
        MOVE_PERMISSIONS.filter(permission => permission !== missing),
      )
      renderForm()
      expect(screen.getByRole('combobox')).toBeDisabled()
    })

    it('disables the select for a released dataset without DATASET_RELEASE', () => {
      mockCurrentUser([PERMISSION_NAMES.DATAPOOL_READ])
      renderForm({ ...mockedDataset, dataSetStatus: DATASET_STATUS_TYPES.AVAILABLE })
      expect(screen.getByRole('combobox')).toBeDisabled()
    })

    it('enables the select for a released dataset with DATASET_RELEASE', () => {
      mockCurrentUser([PERMISSION_NAMES.DATAPOOL_READ], 'TENANT', null, [
        ...MOVE_PERMISSIONS,
        PERMISSION_NAMES.DATASET_RELEASE,
      ])
      renderForm({ ...mockedDataset, dataSetStatus: DATASET_STATUS_TYPES.AVAILABLE })
      expect(screen.getByRole('combobox')).not.toBeDisabled()
    })

    it('enables the "no pool" item with a tenant-wide DATASET_CREATE', () => {
      mockCurrentUser([PERMISSION_NAMES.DATAPOOL_READ])
      renderForm()
      fireEvent.click(screen.getByRole('combobox'))
      expect(screen.getByTestId('datapoolIdSelectItemPlaceholder')).not.toHaveAttribute('aria-disabled', 'true')
    })

    it('disables the "no pool" item without a tenant-wide DATASET_CREATE', () => {
      mockAssignments([
        {
          scopeType: 'TENANT',
          scopeId: null,
          permissions: [
            PERMISSION_NAMES.DATAPOOL_READ,
            PERMISSION_NAMES.DATASET_UPDATE,
            PERMISSION_NAMES.DATAPOOL_UPDATE,
          ],
        },
        {
          scopeType: 'DATAPOOL',
          scopeId: 'datapool-2',
          permissions: [PERMISSION_NAMES.DATASET_CREATE],
        },
      ])
      renderForm()
      fireEvent.click(screen.getByRole('combobox'))
      expect(screen.getByTestId('datapoolIdSelectItemPlaceholder')).toHaveAttribute('aria-disabled', 'true')
    })
  })

  describe('Datapool move permissions for a dataset without a pool', () => {
    const renderWithoutPool = () => {
      const Wrapper = () => {
        const form = useForm<DatasetFormDraft>({
          defaultValues: { id: '1', name: 'Dataset 1', description: 'Description', datapoolId: null },
        })
        return (
          <FormProvider {...form}>
            <BaseInfoForm
              form={form}
              isReadOnly={false}
              isLoading={false}
              datapoolOptions={mockedDatapoolOptions}
              dataset={{ ...mockedDataset, datapool: null }}
            />
          </FormProvider>
        )
      }
      render(<Wrapper />)
    }

    it('keeps the "no pool" item enabled without a tenant-wide DATASET_CREATE, as it is the current state', () => {
      mockAssignments([
        {
          scopeType: 'TENANT',
          scopeId: null,
          permissions: [
            PERMISSION_NAMES.DATAPOOL_READ,
            PERMISSION_NAMES.DATASET_UPDATE,
            PERMISSION_NAMES.DATAPOOL_UPDATE,
          ],
        },
        { scopeType: 'DATAPOOL', scopeId: 'datapool-2', permissions: [PERMISSION_NAMES.DATASET_CREATE] },
      ])
      renderWithoutPool()
      fireEvent.click(screen.getByRole('combobox'))
      expect(screen.getByTestId('datapoolIdSelectItemPlaceholder')).not.toHaveAttribute('aria-disabled', 'true')
    })
  })

  describe('ChangeDatapoolModal', () => {
    const openDatapoolDropdownAndSelectOption = (optionLabel: string) => {
      fireEvent.click(screen.getByRole('combobox'))
      fireEvent.click(screen.getByText(optionLabel))
    }

    it('is not shown initially', () => {
      render(<TestWrapper isReadOnly={false} />)

      expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    })

    it('opens when a new datapool is selected', () => {
      render(<TestWrapper isReadOnly={false} />)

      openDatapoolDropdownAndSelectOption('Datapool 2')

      expect(screen.getByRole('dialog')).toBeInTheDocument()
    })

    describe('with form value access', () => {
      let capturedForm: ReturnType<typeof useForm<DatasetFormDraft>>

      const TestWrapperWithRef = () => {
        const form = useForm<DatasetFormDraft>({
          defaultValues: {
            id: '1',
            name: 'Dataset 1',
            description: 'Description',
            openDataAccess: false,
            datapoolId: 'datapool-1',
          },
        })
        capturedForm = form
        return (
          <FormProvider {...form}>
            <BaseInfoForm
              form={form}
              isReadOnly={false}
              isLoading={false}
              datapoolOptions={mockedDatapoolOptions}
              dataset={mockedDataset}
            />
          </FormProvider>
        )
      }

      beforeEach(() => {
        render(<TestWrapperWithRef />)
        openDatapoolDropdownAndSelectOption('Datapool 2')
      })

      it('sets the new datapool value and closes the modal when the user confirms', async () => {
        fireEvent.click(screen.getByText('confirmButton'))

        await waitFor(() => {
          expect(capturedForm.getValues('datapoolId')).toBe('datapool-2')
          expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
        })
      })

      it('keeps the previous datapool value and closes the modal when the user cancels', async () => {
        fireEvent.click(screen.getByText('cancel'))

        await waitFor(() => {
          expect(capturedForm.getValues('datapoolId')).toBe('datapool-1')
          expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
        })
      })
    })
  })
})
