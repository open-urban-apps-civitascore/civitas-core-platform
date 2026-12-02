import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { toast } from 'sonner'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import { mockApiError } from '@/__mocks__/errors/apiError.mock'
import { Visualization } from '@/types/visualizations'

import { VisualizationCard } from './VisualizationCard'

const SAGA_IN_FLIGHT = 'urn:civitas:error:SAGA_IN_FLIGHT'

const mockPush = vi.fn()
const mockRefresh = vi.fn()
const mockDeleteVisualization = vi.fn().mockResolvedValue(undefined)
const mockRequestNavigation = vi.fn()
let mockHasUnsavedChanges = false
let mockIsDeletePending = false

vi.mock('next/navigation', () => ({
  useRouter: () => ({ push: mockPush, refresh: mockRefresh }),
}))

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
  useLocale: () => 'en',
}))

vi.mock('sonner', () => ({
  toast: { success: vi.fn(), error: vi.fn() },
}))

vi.mock('@/contexts/unsaved-changes/UnsavedChangesContext', () => ({
  useUnsavedChanges: () => ({
    hasUnsavedChanges: mockHasUnsavedChanges,
    requestNavigation: mockRequestNavigation,
    requestBack: vi.fn(),
    setHasUnsavedChanges: vi.fn(),
    setSaveHandler: vi.fn(),
  }),
}))

vi.mock('@/app/services/api/visualizations/clientRequests', () => ({
  useDeleteVisualization: () => ({ mutateAsync: mockDeleteVisualization, isPending: mockIsDeletePending }),
}))

vi.mock('@/components/modals/warning-modal/WarningModal', () => ({
  WarningModal: ({
    open,
    isLoading,
    onDiscard,
    onConfirm,
  }: {
    // eslint-disable-next-line react/boolean-prop-naming
    open: boolean
    isLoading: boolean
    onDiscard: () => void
    onConfirm: () => void
  }) =>
    open ? (
      <div data-testid="warningModal" data-loading={String(isLoading)}>
        <button data-testid="discardButton" onClick={onDiscard} />
        <button data-testid="confirmButton" onClick={onConfirm} />
      </div>
    ) : null,
}))

const makeVisualization = (overrides: Partial<Visualization> = {}): Visualization => ({
  id: 'vis-1',
  name: 'Sales Dashboard',
  type: 'dashboard',
  externalDashboardId: null,
  released: true,
  standaloneMode: 1,
  showFilters: true,
  filterExpansion: 'DEFAULT',
  ...overrides,
})

const defaultProps = {
  visualization: makeVisualization(),
  datasetId: 'dataset-123',
  canEdit: true,
  isDatasetAvailable: false,
  isOpenDataAccess: false,
  dashboardPublicUrl: 'http://localhost:8092',
}

const renderComponent = (props: Partial<typeof defaultProps> = {}) =>
  render(<VisualizationCard {...defaultProps} {...props} />)

describe('VisualizationCard', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mockDeleteVisualization.mockResolvedValue(undefined)
    mockHasUnsavedChanges = false
    mockIsDeletePending = false
  })

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  describe('Rendering', () => {
    it('displays the visualization name', () => {
      renderComponent()
      expect(screen.getByText('Sales Dashboard')).toBeInTheDocument()
    })

    it('displays the description when present', () => {
      renderComponent({ visualization: makeVisualization({ description: 'Tracks sales trends' }) })
      expect(screen.getByText('Tracks sales trends')).toBeInTheDocument()
    })

    it('shows no placeholder when the description is absent', () => {
      renderComponent({ visualization: makeVisualization({ description: undefined }) })
      expect(screen.queryByText('noDescription')).not.toBeInTheDocument()
    })

    it('shows openDataBadge when isOpenDataAccess is true', () => {
      renderComponent({ isOpenDataAccess: true })
      expect(screen.getByText('openDataBadge')).toBeInTheDocument()
      expect(screen.queryByText('protectedBadge')).not.toBeInTheDocument()
    })

    it('shows protectedBadge when isOpenDataAccess is false', () => {
      renderComponent({ isOpenDataAccess: false })
      expect(screen.getByText('protectedBadge')).toBeInTheDocument()
    })

    it('shows the draft badge only for a dashboard that is not published', () => {
      const { unmount } = renderComponent({ visualization: makeVisualization({ released: false }) })
      expect(screen.getByText('draftBadge')).toBeInTheDocument()
      unmount()

      renderComponent({ visualization: makeVisualization({ released: true }) })
      expect(screen.queryByText('draftBadge')).not.toBeInTheDocument()
    })

    it('shows the provisioning badge while the dashboard of an available dataset is set up', () => {
      const { unmount } = renderComponent({ isDatasetAvailable: true })
      expect(screen.getByText('provisioningBadge')).toBeInTheDocument()
      unmount()

      renderComponent({ isDatasetAvailable: false })
      expect(screen.queryByText('provisioningBadge')).not.toBeInTheDocument()
    })

    it('shows the sync failure instead of the provisioning badge', async () => {
      renderComponent({ isDatasetAvailable: true, visualization: makeVisualization({ syncFailed: true }) })
      expect(screen.queryByText('provisioningBadge')).not.toBeInTheDocument()
      await userEvent.hover(screen.getByText('syncFailedBadge'))
      expect((await screen.findAllByText('syncFailedRetryExhausted')).length).toBeGreaterThan(0)
    })

    it('says that the Platform tries the sync again when a retry is planned', async () => {
      renderComponent({
        visualization: makeVisualization({ syncFailed: true, nextSyncAttemptAt: '2026-12-02T10:00:00Z' }),
      })
      await userEvent.hover(screen.getByText('syncFailedBadge'))
      expect((await screen.findAllByText('syncFailedRetryScheduled')).length).toBeGreaterThan(0)
      expect(screen.queryByText('syncFailedRetryExhausted')).not.toBeInTheDocument()
    })
  })

  describe('Menu', () => {
    it('shows edit, view and delete for an editor, also outside the edit mode of the dataset', async () => {
      renderComponent({ canEdit: true })
      await userEvent.click(screen.getByTestId('visualizationCardMenu-vis-1'))
      expect(screen.getByTestId('visualizationCardMenuEdit-vis-1')).toHaveAttribute(
        'href',
        '/datasets/dataset-123/visualizations/vis-1?mode=edit',
      )
      expect(screen.getByTestId('visualizationCardMenuView-vis-1')).toBeInTheDocument()
      expect(screen.getByTestId('visualizationCardMenuDelete-vis-1')).toBeInTheDocument()
    })

    it('shows only view for a reader', async () => {
      renderComponent({ canEdit: false })
      await userEvent.click(screen.getByTestId('visualizationCardMenu-vis-1'))
      expect(screen.getByTestId('visualizationCardMenuView-vis-1')).toBeInTheDocument()
      expect(screen.queryByTestId('visualizationCardMenuEdit-vis-1')).not.toBeInTheDocument()
      expect(screen.queryByTestId('visualizationCardMenuDelete-vis-1')).not.toBeInTheDocument()
    })

    it('names the dashboard in the label of the menu button', () => {
      renderComponent()
      expect(screen.getByTestId('visualizationCardMenu-vis-1')).toHaveAttribute('aria-label', 'menuLabel')
    })
  })

  describe('Navigation', () => {
    it('is a link to the visualization view route', () => {
      renderComponent()
      expect(screen.getByTestId('visualizationCard-vis-1')).toHaveAttribute(
        'href',
        '/datasets/dataset-123/visualizations/vis-1',
      )
    })

    it('asks before it leaves a page with unsaved changes', () => {
      mockHasUnsavedChanges = true
      renderComponent()
      fireEvent.click(screen.getByTestId('visualizationCard-vis-1'))
      expect(mockRequestNavigation).toHaveBeenCalled()
    })
  })

  describe('dashboard deep link', () => {
    it('opens the dashboard in a new tab with the portal language', () => {
      const open = vi.fn()
      vi.stubGlobal('open', open)
      renderComponent({ visualization: makeVisualization({ externalDashboardId: '42' }) })
      fireEvent.click(screen.getByRole('button', { name: 'actions.openDashboard' }))
      // The opened link carries the portal language; the copied URL does not.
      expect(open).toHaveBeenCalledWith(
        'http://localhost:8092/dashboard/42/?standalone=1&show_filters=1&_l_=en',
        '_blank',
        'noopener,noreferrer',
      )
      expect(mockPush).not.toHaveBeenCalled()
      expect(screen.getByText('/dashboard/42/?standalone=1&show_filters=1')).toBeInTheDocument()
      expect(screen.getByText('http://localhost:8092')).toBeInTheDocument()
    })

    it('shows a disabled button with a tooltip when the dashboard is not yet provisioned', async () => {
      renderComponent({ visualization: makeVisualization({ externalDashboardId: null }) })
      const button = screen.getByRole('button', { name: 'actions.openDashboard' })
      expect(button).toBeDisabled()
      await userEvent.hover(button)
      expect((await screen.findAllByText('notYetProvisionedTooltip')).length).toBeGreaterThan(0)
    })
  })

  describe('Delete flow', () => {
    const openDeleteModal = async () => {
      await userEvent.click(screen.getByTestId('visualizationCardMenu-vis-1'))
      await userEvent.click(screen.getByTestId('visualizationCardMenuDelete-vis-1'))
    }

    it('opens the confirmation modal when delete is clicked', async () => {
      renderComponent()
      await openDeleteModal()
      expect(screen.getByTestId('warningModal')).toBeInTheDocument()
    })

    it('closes the modal without refreshing when discard is clicked', async () => {
      renderComponent()
      await openDeleteModal()
      fireEvent.click(screen.getByTestId('discardButton'))
      expect(screen.queryByTestId('warningModal')).not.toBeInTheDocument()
      expect(mockRefresh).not.toHaveBeenCalled()
    })

    it('deletes the dashboard, closes the modal and refreshes', async () => {
      renderComponent()
      await openDeleteModal()
      fireEvent.click(screen.getByTestId('confirmButton'))
      await waitFor(() => {
        expect(mockDeleteVisualization).toHaveBeenCalledWith({ datasetId: 'dataset-123', visualizationId: 'vis-1' })
      })
      expect(toast.success).toHaveBeenCalled()
      expect(mockRefresh).toHaveBeenCalled()
      expect(screen.queryByTestId('warningModal')).not.toBeInTheDocument()
    })

    it('keeps the modal open when the delete fails', async () => {
      mockDeleteVisualization.mockRejectedValueOnce(new Error('network'))
      renderComponent()
      await openDeleteModal()
      fireEvent.click(screen.getByTestId('confirmButton'))
      await waitFor(() => {
        expect(toast.error).toHaveBeenCalled()
      })
      expect(screen.getByTestId('warningModal')).toBeInTheDocument()
      expect(mockRefresh).not.toHaveBeenCalled()
    })

    it('shows the saga message when a saga of the dataset runs', async () => {
      mockDeleteVisualization.mockRejectedValueOnce(
        mockApiError(409, 'Cannot change dashboards while a saga is in-flight: UPDATE', SAGA_IN_FLIGHT),
      )
      renderComponent()
      await openDeleteModal()
      fireEvent.click(screen.getByTestId('confirmButton'))
      await waitFor(() => {
        expect(toast.error).toHaveBeenCalledWith('messages.sagaInFlightError')
      })
    })

    it('shows the progress of the delete in the modal', async () => {
      mockIsDeletePending = true
      renderComponent()
      await openDeleteModal()
      expect(screen.getByTestId('warningModal')).toHaveAttribute('data-loading', 'true')
    })
  })
})
