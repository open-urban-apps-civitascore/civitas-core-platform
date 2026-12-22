import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { Visualization } from '@/types/visualizations'

import { VisualizationList } from './VisualizationList'

interface VisualizationCardMockProps {
  visualization: Visualization
  canEdit: boolean
  isDatasetAvailable: boolean
}

vi.mock('./VisualizationCard', () => ({
  VisualizationCard: ({ visualization, canEdit, isDatasetAvailable }: VisualizationCardMockProps) => (
    <div
      data-testid={`visualizationCard-${visualization.id}`}
      data-can-edit={String(canEdit)}
      data-is-dataset-available={String(isDatasetAvailable)}
    />
  ),
}))

vi.mock('@/components/guarded-link/GuardedLink', () => ({
  GuardedLink: ({ href, children }: { href: string; children: React.ReactNode }) => <a href={href}>{children}</a>,
}))

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
  useLocale: () => 'en',
}))

const makeVisualization = (overrides: Partial<Visualization> = {}): Visualization => ({
  id: '1',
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
  datasetId: 'dataset-123',
  visualizations: [] as Visualization[],
  canEdit: true,
  canCreate: true,
  isDatasetAvailable: false,
  isAccessPending: false,
  isOpenDataAccess: false,
  dashboardPublicUrl: 'http://localhost:8092',
}

const renderComponent = (props: Partial<typeof defaultProps> = {}) =>
  render(<VisualizationList {...defaultProps} {...props} />)

describe('VisualizationList', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  describe('Add button', () => {
    it('renders the add visualization dropdown button', () => {
      renderComponent()
      expect(screen.getByText('addButton')).toBeInTheDocument()
    })

    it('hides the add visualization button when the user cannot create', () => {
      renderComponent({ canCreate: false })
      expect(screen.queryByText('addButton')).not.toBeInTheDocument()
    })

    it('opens the dropdown and shows the dashboard option', async () => {
      renderComponent()
      await userEvent.click(screen.getByText('addButton'))
      expect(screen.getByText('dashboard')).toBeInTheDocument()
    })

    it('dashboard option links to the correct route', async () => {
      renderComponent({ datasetId: 'ds-1' })
      await userEvent.click(screen.getByText('addButton'))
      const link = screen.getByText('dashboard').closest('a')
      expect(link).toHaveAttribute('href', '/datasets/ds-1/visualizations?type=dashboard')
    })
  })

  describe('Visualization cards', () => {
    it('renders a VisualizationCard for each passed-in visualization', () => {
      renderComponent({ visualizations: [makeVisualization({ id: '1' }), makeVisualization({ id: '2' })] })
      expect(screen.getByTestId('visualizationCard-1')).toBeInTheDocument()
      expect(screen.getByTestId('visualizationCard-2')).toBeInTheDocument()
    })

    it('passes canEdit to each VisualizationCard', () => {
      renderComponent({ visualizations: [makeVisualization({ id: '1' })], canEdit: false })
      expect(screen.getByTestId('visualizationCard-1')).toHaveAttribute('data-can-edit', 'false')
    })

    it('passes the availability of the dataset to each VisualizationCard', () => {
      renderComponent({ visualizations: [makeVisualization({ id: '1' })], isDatasetAvailable: true })
      expect(screen.getByTestId('visualizationCard-1')).toHaveAttribute('data-is-dataset-available', 'true')
    })

    it('shows the empty state when there are no visualizations', () => {
      renderComponent({ visualizations: [] })
      expect(screen.getByText('empty')).toBeInTheDocument()
    })
  })

  describe('Rights not yet transferred', () => {
    it('shows the notice when changed rights have not reached the dashboards', () => {
      renderComponent({ visualizations: [makeVisualization({ id: '1' })], isAccessPending: true })
      expect(screen.getByTestId('visualizationAccessPending')).toHaveTextContent('accessPending')
    })

    it('shows no notice when the rights are transferred or there are no dashboards', () => {
      const { unmount } = renderComponent({ visualizations: [makeVisualization({ id: '1' })] })
      expect(screen.queryByTestId('visualizationAccessPending')).not.toBeInTheDocument()
      unmount()

      renderComponent({ visualizations: [], isAccessPending: true })
      expect(screen.queryByTestId('visualizationAccessPending')).not.toBeInTheDocument()
    })
  })

  describe('Load error', () => {
    it('shows an error with a retry instead of the empty text when the list could not be loaded', async () => {
      const onRetry = vi.fn()
      render(<VisualizationList {...defaultProps} isLoadError onRetry={onRetry} />)

      expect(screen.getByTestId('visualizationLoadError')).toHaveTextContent('loadError')
      expect(screen.queryByText('empty')).not.toBeInTheDocument()
      await userEvent.click(screen.getByRole('button', { name: 'errors.tryAgain' }))
      expect(onRetry).toHaveBeenCalledTimes(1)
    })

    it('shows the empty text when the list loaded without dashboards', () => {
      renderComponent()

      expect(screen.getByText('empty')).toBeInTheDocument()
      expect(screen.queryByTestId('visualizationLoadError')).not.toBeInTheDocument()
    })
  })
})
