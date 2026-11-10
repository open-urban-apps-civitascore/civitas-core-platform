import { zodResolver } from '@hookform/resolvers/zod'
import { act, renderHook } from '@testing-library/react'
import { useForm } from 'react-hook-form'
import { toast } from 'sonner'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { mockApiError } from '@/__mocks__/errors/apiError.mock'
import { Dataset } from '@/types/datasets'
import { LayerFormData } from '@/types/layers'
import { API_TYPE_QUERY, NamedApi, OwsApiFormData, OwsApiFormSchema } from '@/types/namedApis'

import { useApiConfig } from './useApiConfig'

const mockCreateLayer = vi.fn()
const mockUpdateLayer = vi.fn()

vi.mock('@/app/services/api/datasets/clientRequests', () => ({
  usePatchDataset: () => ({ mutateAsync: vi.fn(), isPending: false }),
  useCreateNamedApi: () => ({ mutateAsync: vi.fn(), isPending: false }),
  useGetDataset: () => ({ data: undefined }),
}))

vi.mock('@/app/services/api/datasets/layers/clientRequests', () => ({
  useCreateLayer: () => ({ mutateAsync: mockCreateLayer, isPending: false }),
  useUpdateLayer: () => ({ mutateAsync: mockUpdateLayer, isPending: false }),
}))

vi.mock('@/app/services/api/datasets/styles/clientRequests', () => ({
  useCreateStyle: () => ({ mutateAsync: vi.fn(), isPending: false }),
  useUpdateStyle: () => ({ mutateAsync: vi.fn(), isPending: false }),
}))

vi.mock('next/navigation', () => ({
  useRouter: () => ({ push: vi.fn(), replace: vi.fn(), refresh: vi.fn() }),
  usePathname: () => '/datasets/test-id/apis/existing-slug',
  useSearchParams: () => ({ get: () => 'edit', toString: () => 'mode=edit' }),
}))

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string, values?: { message?: string }) =>
    values?.message ? `${key}:${values.message}` : key,
}))

vi.mock('@/hooks/use-permissions', () => ({
  usePermissions: () => ({ hasPermission: () => true, hasScopedPermission: () => true }),
}))

vi.mock('sonner', () => ({
  toast: { success: vi.fn(), error: vi.fn() },
}))

const API_MESSAGE = 'CQL filter is not valid ECQL near line 1, column 15'

const dataset: Dataset = {
  id: 'test-id',
  name: 'Test Dataset',
  description: 'A test dataset',
  dataSetStatus: 'DRAFT',
  pipelines: [],
  datapool: null,
  createdAt: '2026-01-01',
  modifiedAt: '2026-01-01',
  openDataAccess: false,
  createdBy: { id: 'user-1', name: 'Test User 1' },
}

const existingApi: NamedApi = {
  id: 'api-1',
  name: 'Test API',
  slug: 'existing-slug',
  standard: 'OWS',
  description: '',
}

const makeNewLayer = (cqlFilter: string): LayerFormData => ({
  id: 'new-1',
  title: 'Test Layer',
  layerName: 'test_layer',
  description: '',
  dataSinkId: '00000000-0000-0000-0000-000000000003',
  attribute: ['attr1'],
  cqlFilter,
  geometryColumnRef: 'geom',
  nativeCRS: 'EPSG:4326',
  crs: 'EPSG:4326',
  nativeBoundingBox: { minX: '5.8', minY: '47.2', maxX: '15.0', maxY: '55.0', crs: 'EPSG:4326' },
  latLonBoundingBox: { minX: '5.8', minY: '47.2', maxX: '15.0', maxY: '55.0', crs: 'EPSG:4326' },
  defaultStyleId: null,
  alternativeStyleIds: [],
})

const renderApiConfig = () =>
  renderHook(() => {
    const form = useForm<OwsApiFormData>({
      resolver: zodResolver(OwsApiFormSchema({ existingSlugs: [] })),
      mode: 'onChange',
      defaultValues: {
        type: API_TYPE_QUERY.OWS,
        baseInfo: { name: 'Test API', slug: 'existing-slug', description: '', persistence: 'postgis' },
        layers: [],
        styles: [],
      },
    })
    const apiConfig = useApiConfig({ form, dataset, existingApi, otherNamedApis: [], initialSlug: 'existing-slug' })
    return { form, apiConfig }
  })

const addLayer = (result: ReturnType<typeof renderApiConfig>['result'], cqlFilter: string) => {
  act(() => {
    result.current.form.setValue('layers', [makeNewLayer(cqlFilter)], { shouldDirty: true })
  })
}

describe('useApiConfig', () => {
  beforeEach(() => {
    vi.clearAllMocks()
  })

  describe('Save a layer with an invalid CQL filter', () => {
    it('shows a toast and the API message at the filter field when the API rejects the filter', async () => {
      mockCreateLayer.mockRejectedValue(
        mockApiError(400, 'Input validation failed', 'urn:civitas:error:VALIDATION_FAILED', {
          fieldErrors: [{ field: 'cqlFilter', message: API_MESSAGE }],
        }),
      )
      const { result } = renderApiConfig()
      addLayer(result, "status = 'frei' AND x")

      let isSaved = true
      await act(async () => {
        isSaved = await result.current.apiConfig.handleSave()
      })

      expect(isSaved).toBe(false)
      expect(toast.error).toHaveBeenCalledWith('messages.cqlFilterInvalid')
      expect(result.current.form.getFieldState('layers.0.cqlFilter').error?.message).toBe(
        `errors.cqlFilter.apiInvalid:${API_MESSAGE}`,
      )
      expect(result.current.form.getValues('layers.0.cqlFilter')).toBe("status = 'frei' AND x")
    })

    it('does not call the API when the filter fails the check in the browser', async () => {
      const { result } = renderApiConfig()
      addLayer(result, "status = 'frei")

      await act(async () => {
        await result.current.apiConfig.handleSave()
      })

      expect(mockCreateLayer).not.toHaveBeenCalled()
      expect(toast.error).toHaveBeenCalledWith('errors.formInvalid')
    })
  })
})
