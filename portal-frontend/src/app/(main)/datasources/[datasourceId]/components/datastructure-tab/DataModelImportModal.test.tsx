import { fireEvent, render, screen, within } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { DataModelImportModal } from './DataModelImportModal'

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string, params?: Record<string, string>) =>
    params ? `${key} ${JSON.stringify(params)}` : key,
}))

vi.mock('next/navigation', () => ({
  useRouter: () => ({ push: vi.fn(), replace: vi.fn() }),
  useSearchParams: () => new URLSearchParams(),
  usePathname: () => '/',
}))

const mockGetApiRequestParams = vi.fn().mockReturnValue(new URLSearchParams())
vi.mock('@/hooks/use-query-params', () => ({
  useQueryParams: () => ({
    getApiRequestParams: mockGetApiRequestParams,
  }),
}))

const mockUseGetDatastructures = vi.fn().mockReturnValue({
  data: undefined,
  isFetching: false,
})
vi.mock('@/app/services/api/datastructures/clientRequests', () => ({
  useGetDatastructures: (...args: unknown[]) => mockUseGetDatastructures(...args),
}))

const mockOnSelectVersion = vi.fn()
const mockOnOpenChange = vi.fn()

const defaultProps = {
  open: true,
  selectedVersion: null,
  datasourceTitle: 'My Datasource',
  onSelectVersion: mockOnSelectVersion,
  onOpenChange: mockOnOpenChange,
}

const mixedDatastructures = [
  {
    id: 'ds-1',
    name: 'Available DS',
    description: 'First datastructure',
    type: 'STANDARD' as const,
    dataStructureVersions: [
      {
        id: 'v-1',
        version: '1.0',
        modelUrn: 'urn:core:platform:civitas:datastructure:common:00000000-0000-4000-8000-000000000001:1.0',
        description: 'Available version',
        dataStructureVersionStatus: 'AVAILABLE' as const,
      },
      {
        id: 'v-2',
        version: '2.0',
        description: 'Draft version',
        dataStructureVersionStatus: 'DRAFT' as const,
      },
    ],
    createdAt: '2024-01-01',
    modifiedAt: '2024-01-01',
  },
  {
    id: 'ds-2',
    name: 'Draft DS',
    description: 'Draft datastructure',
    type: 'CUSTOM' as const,
    dataStructureVersions: [
      {
        id: 'v-3',
        version: '1.0',
        description: 'A version',
        dataStructureVersionStatus: 'AVAILABLE' as const,
      },
    ],
    createdAt: '2024-01-01',
    modifiedAt: '2024-01-01',
  },
]

describe('DataModelImportModal', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mockUseGetDatastructures.mockReturnValue({
      data: undefined,
      isFetching: false,
    })
  })

  it('shows type and origin of each data structure', () => {
    mockUseGetDatastructures.mockReturnValue({
      data: { data: [mixedDatastructures[0]], totalElements: 1 },
      isFetching: false,
    })
    render(<DataModelImportModal {...defaultProps} />)

    expect(screen.getByRole('columnheader', { name: /tableHeaders.origin/ })).toBeInTheDocument()
    const [firstRow] = screen.getAllByRole('row').slice(1)
    expect(within(firstRow).getByTestId('datastructureTypeBadge')).toHaveTextContent('type.STANDARD')
    expect(within(firstRow).getByText('-')).toBeInTheDocument()

    fireEvent.click(within(firstRow).getByTestId('expanderCell').querySelector('button')!)

    const versionRows = screen.getAllByRole('row').slice(2)
    expect(versionRows).toHaveLength(2)
    versionRows.forEach(row => expect(within(row).queryByTestId('datastructureTypeBadge')).not.toBeInTheDocument())
  })

  it('does not render when open is false', () => {
    render(<DataModelImportModal {...defaultProps} open={false} />)
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })

  it('renders dialog with title and description when open', () => {
    render(<DataModelImportModal {...defaultProps} />)
    expect(screen.getByRole('dialog')).toBeInTheDocument()
    expect(screen.getByText('title')).toBeInTheDocument()
    expect(screen.getByText('to {"name":"My Datasource"}')).toBeInTheDocument()
  })

  it('renders search area', () => {
    render(<DataModelImportModal {...defaultProps} />)
    expect(screen.getByTestId('searchArea')).toBeInTheDocument()
  })

  it('renders data table', () => {
    render(<DataModelImportModal {...defaultProps} />)
    expect(screen.getByTestId('dataTableScrollArea')).toBeInTheDocument()
  })

  it('shows loading spinner when isUpdating is true', () => {
    render(<DataModelImportModal {...defaultProps} isUpdating={true} />)
    expect(screen.getByText('loading')).toBeInTheDocument()
    expect(screen.queryByTestId('dataTableScrollArea')).not.toBeInTheDocument()
  })

  it('calls onSelectVersion with current selection on confirm', () => {
    mockUseGetDatastructures.mockReturnValue({
      data: { data: [mixedDatastructures[0]], totalElements: 1 },
      isFetching: false,
    })
    render(<DataModelImportModal {...defaultProps} />)

    fireEvent.click(screen.getByTestId('expanderCell').querySelector('button')!)
    fireEvent.click(screen.getByRole('checkbox', { name: 'Select datastructure Version 1.0' }))
    fireEvent.click(screen.getByTestId('confirmButton'))

    expect(mockOnSelectVersion).toHaveBeenCalledWith(
      { 'ds-1/v-1': true },
      { modelUrn: 'urn:core:platform:civitas:datastructure:common:00000000-0000-4000-8000-000000000001:1.0' },
    )
  })

  it('calls onSelectVersion with empty selection when a saved version is removed', () => {
    mockUseGetDatastructures.mockReturnValue({
      data: { data: [mixedDatastructures[0]], totalElements: 1 },
      isFetching: false,
    })
    render(<DataModelImportModal {...defaultProps} selectedVersion="ds-1/v-1" />)

    fireEvent.click(screen.getByTestId('expanderCell').querySelector('button')!)
    fireEvent.click(screen.getByRole('checkbox', { name: 'Select datastructure Version 1.0' }))
    fireEvent.click(screen.getByTestId('confirmButton'))

    const [selection, selectedVersion] = mockOnSelectVersion.mock.calls[0]
    expect(selection).toEqual({})
    expect(selectedVersion).toBeUndefined()
  })

  it('calls onOpenChange on cancel', () => {
    render(<DataModelImportModal {...defaultProps} />)
    fireEvent.click(screen.getByTestId('cancelButton'))

    expect(mockOnOpenChange).toHaveBeenCalledWith(false)
  })

  it('shows no back arrow by default', () => {
    render(<DataModelImportModal {...defaultProps} />)
    expect(screen.queryByRole('button', { name: 'actions.back' })).not.toBeInTheDocument()
  })

  it('closes from the back arrow when it is shown', () => {
    render(<DataModelImportModal {...defaultProps} isBackShown />)
    fireEvent.click(screen.getByRole('button', { name: 'actions.back' }))

    expect(mockOnOpenChange).toHaveBeenCalledWith(false)
  })

  it('disables confirm button when isUpdating', () => {
    render(<DataModelImportModal {...defaultProps} isUpdating={true} />)
    expect(screen.getByTestId('confirmButton')).toBeDisabled()
  })

  it('disables confirm button when fetching datastructures', () => {
    mockUseGetDatastructures.mockReturnValue({
      data: undefined,
      isFetching: true,
    })
    render(<DataModelImportModal {...defaultProps} />)
    expect(screen.getByTestId('confirmButton')).toBeDisabled()
  })

  it('disables confirm button when selection is unchanged from the saved version', () => {
    mockUseGetDatastructures.mockReturnValue({
      data: { data: [mixedDatastructures[0]], totalElements: 1 },
      isFetching: false,
    })
    render(<DataModelImportModal {...defaultProps} selectedVersion="ds-1/v-1" />)
    expect(screen.getByTestId('confirmButton')).toBeDisabled()
  })

  it('disables confirm button when nothing is selected and no version is saved', () => {
    render(<DataModelImportModal {...defaultProps} />)
    expect(screen.getByTestId('confirmButton')).toBeDisabled()
  })

  it('disables confirm button when selection is empty and canRemoveSelection is false', () => {
    mockUseGetDatastructures.mockReturnValue({
      data: { data: [mixedDatastructures[0]], totalElements: 1 },
      isFetching: false,
    })
    render(<DataModelImportModal {...defaultProps} selectedVersion="ds-1/v-1" canRemoveSelection={false} />)

    fireEvent.click(screen.getByTestId('expanderCell').querySelector('button')!)
    fireEvent.click(screen.getByRole('checkbox', { name: 'Select datastructure Version 1.0' }))

    expect(screen.getByTestId('confirmButton')).toBeDisabled()
  })

  it('offers draft versions alongside available ones, so a draft consumer can reference one', () => {
    mockUseGetDatastructures.mockReturnValue({
      data: { data: [mixedDatastructures[0]], totalElements: 1 },
      isFetching: false,
    })
    render(<DataModelImportModal {...defaultProps} />)

    fireEvent.click(screen.getByTestId('expanderCell').querySelector('button')!)

    expect(screen.getByRole('checkbox', { name: 'Select datastructure Version 1.0' })).toBeInTheDocument()
    expect(screen.getByRole('checkbox', { name: 'Select datastructure Version 2.0' })).toBeInTheDocument()
  })

  it('shows the version count per status on the data structure row and the status on each version row', () => {
    mockUseGetDatastructures.mockReturnValue({
      data: { data: [mixedDatastructures[0]], totalElements: 1 },
      isFetching: false,
    })
    render(<DataModelImportModal {...defaultProps} />)

    fireEvent.click(screen.getByTestId('expanderCell').querySelector('button')!)

    const rowOf = (name: string) => screen.getByRole('checkbox', { name }).closest('tr') as HTMLElement
    expect(within(rowOf('Select datastructure Version 1.0')).getByTestId('statusBadge')).toHaveTextContent(
      /^status.AVAILABLE$/,
    )
    expect(within(rowOf('Select datastructure Version 2.0')).getByTestId('statusBadge')).toHaveTextContent(
      /^status.DRAFT$/,
    )
    const datastructureRow = screen.getByText('Available DS').closest('tr') as HTMLElement
    expect(
      within(datastructureRow)
        .getAllByTestId('statusBadge')
        .map(badge => badge.textContent),
    ).toEqual(['statusCount.AVAILABLE {"count":1}', 'statusCount.DRAFT {"count":1}'])
  })

  it('counts only the versions the modal shows', () => {
    const withModelLessVersion = {
      ...mixedDatastructures[1],
      dataStructureVersions: [
        ...mixedDatastructures[1].dataStructureVersions,
        {
          id: 'v-5',
          version: null,
          description: 'Draft without a stored model',
          dataStructureVersionStatus: 'DRAFT' as const,
        },
      ],
    }
    mockUseGetDatastructures.mockReturnValue({
      data: { data: [withModelLessVersion], totalElements: 1 },
      isFetching: false,
    })
    render(<DataModelImportModal {...defaultProps} />)

    const datastructureRow = screen.getByText('Draft DS').closest('tr') as HTMLElement
    expect(
      within(datastructureRow)
        .getAllByTestId('statusBadge')
        .map(badge => badge.textContent),
    ).toEqual(['statusCount.AVAILABLE {"count":1}'])
  })

  it('does not narrow the request to available data structures', () => {
    render(<DataModelImportModal {...defaultProps} />)

    const calledParams = mockGetApiRequestParams.mock.results[0].value as URLSearchParams
    expect(calledParams.get('dataStructureStatus')).toBeNull()
  })

  it('hides a version that has no stored model, so nothing model-less can be imported', () => {
    const withModelLessVersion = {
      ...mixedDatastructures[0],
      dataStructureVersions: [
        ...mixedDatastructures[0].dataStructureVersions,
        {
          id: 'v-4',
          version: null,
          description: 'Draft without a stored model',
          dataStructureVersionStatus: 'DRAFT' as const,
        },
      ],
    }
    mockUseGetDatastructures.mockReturnValue({
      data: { data: [withModelLessVersion], totalElements: 1 },
      isFetching: false,
    })
    render(<DataModelImportModal {...defaultProps} />)

    fireEvent.click(screen.getByTestId('expanderCell').querySelector('button')!)

    expect(screen.getByRole('checkbox', { name: 'Select datastructure Version 1.0' })).toBeInTheDocument()
    expect(screen.getByRole('checkbox', { name: 'Select datastructure Version 2.0' })).toBeInTheDocument()
    expect(screen.queryByRole('checkbox', { name: 'Select datastructure -' })).toBeNull()
  })

  it('offers a draft data structure', () => {
    mockUseGetDatastructures.mockReturnValue({
      data: { data: [mixedDatastructures[1]], totalElements: 1 },
      isFetching: false,
    })
    render(<DataModelImportModal {...defaultProps} />)

    expect(screen.getByText('Draft DS')).toBeInTheDocument()
  })
})
