import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { useGetDataSinks } from '@/app/services/api/datasets/datasinks/clientRequests'
import { usePlatformFeatures } from '@/hooks/use-platform-features'
import { API_STANDARDS, NamedApi } from '@/types/namedApis'

import { ApiList } from './ApiList'

vi.mock('./ApiCard', () => ({
  ApiCard: ({ api, canEdit }: { api: { slug: string }; canEdit: boolean }) => (
    <div data-testid={`apiCard-${api.slug}`} data-can-edit={String(canEdit)} />
  ),
}))

vi.mock('@/components/guarded-link/GuardedLink', () => ({
  GuardedLink: ({ href, children }: { href: string; children: React.ReactNode }) => <a href={href}>{children}</a>,
}))

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
}))

vi.mock('@/app/services/api/datasets/datasinks/clientRequests', () => ({
  useGetDataSinks: vi.fn().mockReturnValue({
    data: {
      data: [
        { id: 'sink-1', dataSinkType: 'POSTGIS', pipelineIds: ['pipeline-1'] },
        { id: 'sink-2', dataSinkType: 'FROST', pipelineIds: ['pipeline-1'] },
      ],
    },
  }),
}))

vi.mock('@/hooks/use-platform-features', () => ({
  usePlatformFeatures: vi.fn().mockReturnValue({ isNgsiLdEnabled: false }),
}))

const makeApi = (overrides: Partial<NamedApi> = {}): NamedApi => ({
  id: 'api-1',
  name: 'My API',
  slug: 'my-api',
  standard: 'STA',
  ...overrides,
})

const defaultProps = {
  datasetId: 'dataset-123',
  apis: [] as NamedApi[],
  canEdit: true,
  canView: true,
  isOpenDataAccess: false,
}

const renderComponent = (props: Partial<typeof defaultProps> = {}) => render(<ApiList {...defaultProps} {...props} />)

describe('ApiList', () => {
  beforeEach(() => {
    vi.mocked(useGetDataSinks).mockReturnValue({
      data: {
        data: [
          { id: 'sink-1', dataSinkType: 'POSTGIS', pipelineIds: ['pipeline-1'] },
          { id: 'sink-2', dataSinkType: 'FROST', pipelineIds: ['pipeline-1'] },
        ],
      },
    } as ReturnType<typeof useGetDataSinks>)
  })

  describe('Empty state', () => {
    it('shows the empty message when there are no apis', () => {
      renderComponent({ apis: [] })
      expect(screen.getByText('empty')).toBeInTheDocument()
    })

    it('does not render any ApiCard when the list is empty', () => {
      renderComponent({ apis: [] })
      expect(screen.queryByTestId(/^apiCard-/)).not.toBeInTheDocument()
    })
  })

  describe('Populated list', () => {
    it('renders one ApiCard per api', () => {
      const apis = [makeApi({ slug: 'api-one' }), makeApi({ id: 'api-2', slug: 'api-two' })]
      renderComponent({ apis })
      expect(screen.getByTestId('apiCard-api-one')).toBeInTheDocument()
      expect(screen.getByTestId('apiCard-api-two')).toBeInTheDocument()
    })

    it('does not show the empty message when there are apis', () => {
      renderComponent({ apis: [makeApi()] })
      expect(screen.queryByText('empty')).not.toBeInTheDocument()
    })
  })

  describe('Add API dropdown', () => {
    it('keeps the dropdown available but disables API types without data sinks', async () => {
      vi.mocked(useGetDataSinks).mockReturnValueOnce({ data: { data: [] } } as never)
      renderComponent()
      await userEvent.click(screen.getByText('addButton'))
      expect(screen.getByText('sensorThings').closest('[role="menuitem"]')).toHaveAttribute('data-disabled')
      expect(screen.getByText('ows').closest('[role="menuitem"]')).toHaveAttribute('data-disabled')
    })

    it('opens the add-api dropdown when compatible data sinks exist', async () => {
      renderComponent()
      await userEvent.click(screen.getByText('addButton'))
      expect(screen.getByText('sensorThings')).toBeInTheDocument()
      expect(screen.getByText('ows')).toBeInTheDocument()
    })

    it('SensorThings item is disabled when no FROST pipeline exists', async () => {
      vi.mocked(useGetDataSinks).mockReturnValueOnce({
        data: { data: [{ id: 'sink-1', dataSinkType: 'POSTGIS', pipelineIds: ['pipeline-1'] }] },
      } as never)
      renderComponent()
      await userEvent.click(screen.getByText('addButton'))
      const item = screen.getByText('sensorThings').closest('[role="menuitem"]')
      expect(item).toHaveAttribute('data-disabled')
    })

    it('SensorThings link points to the sensorthings type route when a FROST pipeline exists', async () => {
      renderComponent({ datasetId: 'ds-1' })
      await userEvent.click(screen.getByText('addButton'))
      const link = screen.getByText('sensorThings').closest('a')
      expect(link).toHaveAttribute('href', '/datasets/ds-1/apis?type=sensorthings')
    })

    it('SensorThings item is disabled when a SensorThings api already exists', async () => {
      renderComponent({ apis: [makeApi({ standard: API_STANDARDS.STA })] })
      await userEvent.click(screen.getByText('addButton'))
      const item = screen.getByText('sensorThings').closest('[role="menuitem"]')
      expect(item).toHaveAttribute('data-disabled')
      expect(screen.getByText('sensorThings').closest('a')).toBeNull()
    })

    it('SensorThings item is disabled when no pipeline has a FROST data sink', async () => {
      vi.mocked(useGetDataSinks).mockReturnValueOnce({
        data: { data: [{ id: 'sink-2', dataSinkType: 'FROST', pipelineIds: [] }] },
      } as never)
      renderComponent()
      await userEvent.click(screen.getByText('addButton'))
      const item = screen.getByText('sensorThings').closest('[role="menuitem"]')
      expect(item).toHaveAttribute('data-disabled')
      expect(screen.getByText('sensorThings').closest('a')).toBeNull()
    })

    it('OWS link points to the ows type route when no OWS api exists', async () => {
      renderComponent({ datasetId: 'ds-1' })
      await userEvent.click(screen.getByText('addButton'))
      const link = screen.getByText('ows').closest('a')
      expect(link).toHaveAttribute('href', '/datasets/ds-1/apis?type=ows')
    })

    it('WFS/WMS item is disabled when a WFS/WMS api already exists', async () => {
      renderComponent({ apis: [makeApi({ standard: API_STANDARDS.OWS })] })
      await userEvent.click(screen.getByText('addButton'))
      const item = screen.getByText('ows').closest('[data-slot="dropdown-menu-item"]')
      expect(item).toHaveAttribute('data-disabled')
      expect(screen.getByText('ows').closest('a')).toBeNull()
    })

    it('hides the NGSI-LD item when the platform has NGSI-LD switched off', async () => {
      vi.mocked(usePlatformFeatures).mockReturnValueOnce({ isNgsiLdEnabled: false })
      renderComponent()
      await userEvent.click(screen.getByText('addButton'))
      expect(screen.queryByText('ngsiLd')).not.toBeInTheDocument()
    })

    it('shows the NGSI-LD item when the platform has NGSI-LD switched on', async () => {
      vi.mocked(usePlatformFeatures).mockReturnValue({ isNgsiLdEnabled: true })
      vi.mocked(useGetDataSinks).mockReturnValue({
        data: { data: [{ id: 'sink-3', dataSinkType: 'NGSI_LD', pipelineIds: ['pipeline-1'] }] },
      } as never)
      renderComponent({ datasetId: 'ds-1' })
      await userEvent.click(screen.getByText('addButton'))
      expect(screen.getByText('ngsiLd').closest('a')).toHaveAttribute('href', '/datasets/ds-1/apis?type=ngsi-ld')
      vi.mocked(usePlatformFeatures).mockReturnValue({ isNgsiLdEnabled: false })
    })

    it('WFS/WMS item is disabled when there are no PostGIS data sinks', async () => {
      vi.mocked(useGetDataSinks).mockReturnValueOnce({ data: { data: [] } } as never)
      renderComponent()
      await userEvent.click(screen.getByText('addButton'))
      const item = screen.getByText('ows').closest('[role="menuitem"]')
      expect(item).toHaveAttribute('data-disabled')
      expect(screen.getByText('ows').closest('a')).toBeNull()
    })

    it('hides the add button when the parent denies editing', () => {
      renderComponent({ canEdit: false })
      expect(screen.queryByText('addButton')).not.toBeInTheDocument()
    })
  })

  describe('Edit permissions', () => {
    it('passes canEdit=false to ApiCards when the parent denies editing', () => {
      renderComponent({ apis: [makeApi()], canEdit: false })
      expect(screen.getByTestId('apiCard-my-api')).toHaveAttribute('data-can-edit', 'false')
    })

    it('passes canEdit normally to ApiCards when the parent grants editing', () => {
      renderComponent({ apis: [makeApi()], canEdit: true })
      expect(screen.getByTestId('apiCard-my-api')).toHaveAttribute('data-can-edit', 'true')
    })
  })
})
