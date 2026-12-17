import { describe, expect, it } from 'vitest'

import { STATUS_TYPES } from '@/types/common'
import { DataSink, DATASINK_STATUS, DATASINK_TYPES, DataSinkTable } from '@/types/datasinks'
import { DatastructureVersion } from '@/types/datastructures'
import { LayerFormData } from '@/types/layers'
import { API_STANDARDS, API_TYPE_QUERY, NamedApi, toNamedApiPayload } from '@/types/namedApis'

import {
  buildNgsiLdPayloadData,
  buildOwsPayload,
  buildStaPayloadData,
  canCreateNgsiLdApi,
  canCreateOwsApi,
  canCreateStaApi,
  getContextLinks,
  getNativeCRSFromTable,
  mapFormLayerToPayload,
} from './namedApis'

const makeLayer = (overrides: Partial<LayerFormData> = {}): LayerFormData => ({
  id: '00000000-0000-0000-0000-000000000001',
  title: 'Layer 1',
  layerName: 'layer_1',
  description: '',
  tableId: '00000000-0000-0000-0000-000000000002',
  attribute: ['geom'],
  cqlFilter: '',
  geometryColumnRef: 'geom',
  nativeCRS: 'EPSG:4326',
  crs: 'EPSG:4326',
  nativeBoundingBox: { minX: '-180', minY: '-90', maxX: '180', maxY: '90', crs: 'EPSG:4326' },
  latLonBoundingBox: { minX: '-180', minY: '-90', maxX: '180', maxY: '90', crs: 'EPSG:4326' },
  defaultStyleId: null,
  alternativeStyleIds: [],
  ...overrides,
})

const makeTable = (): DataSinkTable => ({
  id: '00000000-0000-0000-0000-000000000010',
  dataSetId: '00000000-0000-0000-0000-000000000020',
  dataSinkId: '00000000-0000-0000-0000-000000000011',
  name: 'my_table',
  element: 'urn:test:element:my_table',
  dataStructureVersion: {
    id: '00000000-0000-0000-0000-000000000040',
    version: '1.0.0',
    description: null,
    dataStructureVersionStatus: STATUS_TYPES.AVAILABLE,
    dataStructureId: '00000000-0000-0000-0000-000000000050',
    createdAt: '2026-01-01T00:00:00',
    modifiedAt: '2026-01-01T00:00:00',
  },
  status: DATASINK_STATUS.PROVISIONED,
  inUseByLayer: true,
  createdAt: '2026-01-01T00:00:00',
  modifiedAt: '2026-01-01T00:00:00',
})

const makeDatastructureVersion = (model: DatastructureVersion['model'] = null): DatastructureVersion => ({
  id: '00000000-0000-0000-0000-000000000040',
  version: '1.0.0',
  description: null,
  dataStructureVersionStatus: STATUS_TYPES.AVAILABLE,
  modelName: null,
  model,
  styles: null,
  inUse: true,
  dataStructure: { id: '00000000-0000-0000-0000-000000000050', name: 'Structure 1', type: 'CUSTOM' },
  createdAt: '2026-01-01T00:00:00',
  modifiedAt: '2026-01-01T00:00:00',
})

const modelWithCRS = {
  properties: {
    geom: { $ref: 'https://geojson.org/schema/Point.json', crs: 'EPSG:25832' },
  },
} as unknown as DatastructureVersion['model']

const modelWithCRSInDefs = {
  properties: {
    location: { $ref: '#/$defs/MyClass' },
  },
  $defs: {
    MyClass: {
      type: 'object',
      properties: {
        geom: { $ref: 'https://geojson.org/schema/Point.json', crs: 'EPSG:25832' },
      },
    },
  },
} as unknown as DatastructureVersion['model']

const modelWithCRSInRootAllOf = {
  allOf: [
    { $ref: '#/$defs/BaseClass' },
    {
      type: 'object',
      properties: {
        geom: { $ref: 'https://geojson.org/schema/Point.json', crs: 'EPSG:25832' },
      },
    },
  ],
} as unknown as DatastructureVersion['model']

const modelWithCRSInDefsAllOf = {
  properties: {
    location: { $ref: '#/$defs/MyClass' },
  },
  $defs: {
    MyClass: {
      allOf: [
        { $ref: '#/$defs/BaseClass' },
        {
          type: 'object',
          properties: {
            geom: { $ref: 'https://geojson.org/schema/Point.json', crs: 'EPSG:25832' },
          },
        },
      ],
    },
  },
} as unknown as DatastructureVersion['model']

describe('mapFormLayerToPayload', () => {
  it('computes latLonBoundingBox from nativeBoundingBox and CRS', () => {
    const [result] = mapFormLayerToPayload([makeLayer({ crs: 'EPSG:4326' })])
    expect(result.latLonBoundingBox).toEqual({ minX: -180, minY: -90, maxX: 180, maxY: 90, crs: 'EPSG:4326' })
  })

  it('sets latLonBoundingBox to null when CRS is not supported', () => {
    const [result] = mapFormLayerToPayload([makeLayer({ crs: 'EPSG:9999' })])
    expect(result.latLonBoundingBox).toBeNull()
  })

  it('sets latLonBoundingBox to null when nativeBoundingBox contains non-numeric coords', () => {
    const [result] = mapFormLayerToPayload([
      makeLayer({
        nativeBoundingBox: { minX: 'not-a-number', minY: '-90', maxX: '180', maxY: '90', crs: 'EPSG:4326' },
      }),
    ])
    expect(result.latLonBoundingBox).toBeNull()
  })

  it('sets defaultStyleId to null when value is "none"', () => {
    const [result] = mapFormLayerToPayload([makeLayer({ defaultStyleId: 'none' })])
    expect(result.defaultStyleId).toBeNull()
  })

  it('sets defaultStyleId to null when value is empty', () => {
    const [result] = mapFormLayerToPayload([makeLayer({ defaultStyleId: '' })])
    expect(result.defaultStyleId).toBeNull()
  })

  it('preserves defaultStyleId when it has a real value', () => {
    const styleId = '00000000-0000-0000-0000-000000000099'
    const [result] = mapFormLayerToPayload([makeLayer({ defaultStyleId: styleId })])
    expect(result.defaultStyleId).toBe(styleId)
  })
})

describe('getNativeCRSFromTable', () => {
  it('returns the CRS from the matching table and datastructure model', () => {
    const result = getNativeCRSFromTable(
      '00000000-0000-0000-0000-000000000010',
      [makeTable()],
      [makeDatastructureVersion(modelWithCRS)],
    )
    expect(result).toBe('EPSG:25832')
  })

  it('returns the CRS from a $defs entry when the root properties have none', () => {
    const result = getNativeCRSFromTable(
      '00000000-0000-0000-0000-000000000010',
      [makeTable()],
      [makeDatastructureVersion(modelWithCRSInDefs)],
    )
    expect(result).toBe('EPSG:25832')
  })

  it('returns the CRS from an allOf branch on the root schema (inheritance)', () => {
    const result = getNativeCRSFromTable(
      '00000000-0000-0000-0000-000000000010',
      [makeTable()],
      [makeDatastructureVersion(modelWithCRSInRootAllOf)],
    )
    expect(result).toBe('EPSG:25832')
  })

  it('returns the CRS from an allOf branch inside a $defs entry (inheritance)', () => {
    const result = getNativeCRSFromTable(
      '00000000-0000-0000-0000-000000000010',
      [makeTable()],
      [makeDatastructureVersion(modelWithCRSInDefsAllOf)],
    )
    expect(result).toBe('EPSG:25832')
  })

  it('returns empty string when tableId has no match', () => {
    const result = getNativeCRSFromTable(
      '00000000-0000-0000-0000-000000000099',
      [makeTable()],
      [makeDatastructureVersion(modelWithCRS)],
    )
    expect(result).toBe('')
  })

  it('returns empty string when no datastructure matches the table', () => {
    const result = getNativeCRSFromTable('00000000-0000-0000-0000-000000000010', [makeTable()], [])
    expect(result).toBe('')
  })

  it('returns empty string when no property has a CRS', () => {
    const modelWithoutCRS = {
      properties: {
        name: { type: 'string' },
      },
    } as unknown as DatastructureVersion['model']

    const result = getNativeCRSFromTable(
      '00000000-0000-0000-0000-000000000010',
      [makeTable()],
      [makeDatastructureVersion(modelWithoutCRS)],
    )
    expect(result).toBe('')
  })
})

const sink = (dataSinkType: DataSink['dataSinkType'], status: DataSink['status'] = DATASINK_STATUS.CONFIGURED) =>
  ({ id: `${dataSinkType}-1`, dataSinkType, status }) as DataSink

describe('creating a named API needs a matching storage', () => {
  it('canCreateStaApi needs a FROST storage that is not scheduled for deletion', () => {
    expect(canCreateStaApi([], [sink(DATASINK_TYPES.FROST)])).toBe(true)
    expect(canCreateStaApi([], [sink(DATASINK_TYPES.FROST, DATASINK_STATUS.PROVISIONED)])).toBe(true)
    expect(canCreateStaApi([], [sink(DATASINK_TYPES.FROST, DATASINK_STATUS.SCHEDULED_FOR_DELETION)])).toBe(false)
    expect(canCreateStaApi([], [sink(DATASINK_TYPES.POSTGIS)])).toBe(false)
    expect(canCreateStaApi([], [])).toBe(false)
  })

  it('canCreateOwsApi needs a POSTGIS storage that is not scheduled for deletion', () => {
    expect(canCreateOwsApi([], [sink(DATASINK_TYPES.POSTGIS)])).toBe(true)
    expect(canCreateOwsApi([], [sink(DATASINK_TYPES.POSTGIS, DATASINK_STATUS.PROVISIONED)])).toBe(true)
    expect(canCreateOwsApi([], [sink(DATASINK_TYPES.POSTGIS, DATASINK_STATUS.SCHEDULED_FOR_DELETION)])).toBe(false)
    expect(canCreateOwsApi([], [sink(DATASINK_TYPES.FROST)])).toBe(false)
    expect(canCreateOwsApi([], [])).toBe(false)
  })
})

describe('NGSI-LD named APIs', () => {
  it('canCreateNgsiLdApi needs an NGSI_LD storage that is not scheduled for deletion', () => {
    expect(canCreateNgsiLdApi([], [sink(DATASINK_TYPES.NGSI_LD)])).toBe(true)
    expect(canCreateNgsiLdApi([], [sink(DATASINK_TYPES.NGSI_LD, DATASINK_STATUS.SCHEDULED_FOR_DELETION)])).toBe(false)
    expect(canCreateNgsiLdApi([], [sink(DATASINK_TYPES.POSTGIS), sink(DATASINK_TYPES.FROST)])).toBe(false)
    expect(canCreateNgsiLdApi([], [])).toBe(false)
  })

  it('canCreateNgsiLdApi allows one NGSI-LD API per dataset', () => {
    const ngsiLdApi = { slug: 'ngsi-ld', standard: API_STANDARDS.NGSI_LD } as NamedApi
    const staApi = { slug: 'sta', standard: API_STANDARDS.STA } as NamedApi
    expect(canCreateNgsiLdApi([ngsiLdApi], [sink(DATASINK_TYPES.NGSI_LD)])).toBe(false)
    expect(canCreateNgsiLdApi([staApi], [sink(DATASINK_TYPES.NGSI_LD)])).toBe(true)
  })

  it('getContextLinks returns only the ngsi-ld-context links', () => {
    const context = {
      rel: 'ngsi-ld-context',
      href: 'http://api.localhost/v1/datasets/ds-1/ngsi-ld/ngsi-ld/v1/jsonldContexts/urn:core:platform:civitas:element:common:4efe004c-2dcb-8c11-b006-ca19ac540baf:1.0.0:WeatherObserved',
      title: 'WeatherObserved',
    }
    const api: NamedApi = {
      name: 'Weather',
      slug: 'ngsi-ld',
      standard: API_STANDARDS.NGSI_LD,
      links: [context, { rel: 'other', href: 'http://x' }],
    }
    expect(getContextLinks(api)).toEqual([context])
    expect(getContextLinks({ ...api, links: undefined })).toEqual([])
  })

  it('buildNgsiLdPayloadData sets the NGSI_LD standard', () => {
    const payload = buildNgsiLdPayloadData({
      type: API_TYPE_QUERY.NGSI_LD,
      baseInfo: { name: 'Weather', slug: 'ngsi-ld', description: '', persistence: 'ngsi-ld' },
      subscriptionsEnabled: false,
      writesEnabled: false,
      notificationAllowlist: [],
    })
    expect(payload).toMatchObject({
      name: 'Weather',
      slug: 'ngsi-ld',
      standard: 'NGSI_LD',
      subscriptionsEnabled: false,
      writesEnabled: false,
      notificationAllowlist: [],
    })
  })

  it('buildNgsiLdPayloadData sends the notification allowlist of the API (R-49)', () => {
    const payload = buildNgsiLdPayloadData({
      type: API_TYPE_QUERY.NGSI_LD,
      baseInfo: { name: 'Weather', slug: 'ngsi-ld', description: '', persistence: 'ngsi-ld' },
      subscriptionsEnabled: true,
      writesEnabled: false,
      notificationAllowlist: ['https://*.stadt-x.de/', 'https://partner.example.org/hook'],
    })
    expect(payload.notificationAllowlist).toEqual(['https://*.stadt-x.de/', 'https://partner.example.org/hook'])
  })

  it('buildNgsiLdPayloadData sends subscriptionsEnabled', () => {
    const payload = buildNgsiLdPayloadData({
      type: API_TYPE_QUERY.NGSI_LD,
      baseInfo: { name: 'Weather', slug: 'ngsi-ld', description: '', persistence: 'ngsi-ld' },
      subscriptionsEnabled: true,
      writesEnabled: false,
      notificationAllowlist: [],
    })
    expect(payload.subscriptionsEnabled).toBe(true)
    expect(payload.writesEnabled).toBe(false)
  })

  it('buildNgsiLdPayloadData sends writesEnabled (AC-51)', () => {
    const payload = buildNgsiLdPayloadData({
      type: API_TYPE_QUERY.NGSI_LD,
      baseInfo: { name: 'Weather', slug: 'ngsi-ld', description: '', persistence: 'ngsi-ld' },
      subscriptionsEnabled: false,
      writesEnabled: true,
      notificationAllowlist: [],
    })
    expect(payload.writesEnabled).toBe(true)
    expect(payload.subscriptionsEnabled).toBe(false)
  })

  it('toNamedApiPayload keeps subscriptionsEnabled of an API that the user does not change', () => {
    const api: NamedApi = {
      id: 'api-1',
      name: 'Weather',
      slug: 'ngsi-ld',
      standard: API_STANDARDS.NGSI_LD,
      previewUrl: 'http://api.localhost/v1/datasets/ds-1/ngsi-ld',
      subscriptionsEnabled: true,
      links: [],
    }
    expect(toNamedApiPayload(api)).toEqual({
      name: 'Weather',
      slug: 'ngsi-ld',
      standard: API_STANDARDS.NGSI_LD,
      version: undefined,
      description: undefined,
      subscriptionsEnabled: true,
      writesEnabled: undefined,
      notificationAllowlist: undefined,
    })
  })

  it('toNamedApiPayload keeps the notification allowlist of an API that the user does not change (R-49)', () => {
    const api: NamedApi = {
      name: 'Weather',
      slug: 'ngsi-ld',
      standard: API_STANDARDS.NGSI_LD,
      notificationAllowlist: ['https://*.stadt-x.de/'],
    }
    expect(toNamedApiPayload(api)).toMatchObject({ slug: 'ngsi-ld', notificationAllowlist: ['https://*.stadt-x.de/'] })
  })

  it('toNamedApiPayload keeps writesEnabled of an API that the user does not change', () => {
    const api: NamedApi = {
      name: 'Weather',
      slug: 'ngsi-ld',
      standard: API_STANDARDS.NGSI_LD,
      writesEnabled: true,
    }
    expect(toNamedApiPayload(api)).toMatchObject({ slug: 'ngsi-ld', writesEnabled: true })
  })
})

// The backend answers a named API field it does not know with 400, so no form-only field may reach the payload.
describe('named API payloads', () => {
  const baseInfo = { name: 'Traffic', slug: 'traffic', description: 'Counts', persistence: 'sink-1' }

  it('builds the STA payload from the named API fields only', () => {
    expect(buildStaPayloadData({ type: API_TYPE_QUERY.SENSORTHINGS, baseInfo })).toEqual({
      name: 'Traffic',
      slug: 'traffic',
      description: 'Counts',
      standard: API_STANDARDS.STA,
    })
  })

  it('builds the OWS payload from the named API fields only', () => {
    expect(buildOwsPayload({ type: API_TYPE_QUERY.OWS, baseInfo, layers: [], styles: [] })).toEqual({
      name: 'Traffic',
      slug: 'traffic',
      description: 'Counts',
      standard: API_STANDARDS.OWS,
    })
  })

  it('builds the NGSI-LD payload from the named API fields only', () => {
    expect(
      buildNgsiLdPayloadData({
        type: API_TYPE_QUERY.NGSI_LD,
        baseInfo,
        subscriptionsEnabled: true,
        writesEnabled: false,
        notificationAllowlist: ['https://*.stadt-x.de/'],
      }),
    ).toEqual({
      name: 'Traffic',
      slug: 'traffic',
      description: 'Counts',
      standard: API_STANDARDS.NGSI_LD,
      subscriptionsEnabled: true,
      writesEnabled: false,
      notificationAllowlist: ['https://*.stadt-x.de/'],
    })
  })
})
