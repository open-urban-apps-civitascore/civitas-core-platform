import proj4 from 'proj4'

import { GEOJSON_REF_BASE } from '@/components/uml-modeler/services/jsonSchemaExportService'
import { crsOptions } from '@/const/crs'
import { DataSink, DATASINK_TYPES } from '@/types/datasinks'
import { DatastructureVersion } from '@/types/datastructures'
import { BoundingBox, Layer, LayerApiPayload, LayerFormData } from '@/types/layers'
import {
  API_STANDARDS,
  API_TYPE_QUERY,
  ApiStandard,
  DEFAULTS_BY_TYPE,
  NamedApi,
  NamedApiLink,
  NamedApiPayload,
  NGSI_LD_CONTEXT_LINK_REL,
  NgsiLdApiFormData,
  OwsApiFormData,
  StaApiFormData,
} from '@/types/namedApis'
import { Style, StyleFormData, StyleInput } from '@/types/styles'

export const hasApiType = (apis: NamedApi[], apiType: ApiStandard): boolean =>
  apis.some(api => api.standard === apiType)

export const canCreateStaApi = (apis: NamedApi[], dataSinks: DataSink[]): boolean =>
  !hasApiType(apis, API_STANDARDS.STA) &&
  dataSinks.some(dataSink => dataSink.dataSinkType === DATASINK_TYPES.FROST && dataSink.pipelineIds.length > 0)

export const canCreateOwsApi = (apis: NamedApi[], dataSinks: DataSink[]): boolean =>
  !hasApiType(apis, API_STANDARDS.OWS) && dataSinks.some(dataSink => dataSink.dataSinkType === DATASINK_TYPES.POSTGIS)

// Several NGSI-LD APIs may exist; one NGSI_LD sink of a pipeline is enough to serve them.
export const canCreateNgsiLdApi = (dataSinks: DataSink[]): boolean =>
  dataSinks.some(dataSink => dataSink.dataSinkType === DATASINK_TYPES.NGSI_LD && dataSink.pipelineIds.length > 0)

/** The first slug `base`, `base-2`, `base-3`, … that no existing API uses. */
export const nextFreeSlug = (base: string, existingSlugs: string[]): string => {
  const usedSlugs = new Set(existingSlugs.map(slug => slug.toLowerCase()))
  if (!usedSlugs.has(base)) return base
  let index = 2
  while (usedSlugs.has(`${base}-${index}`)) index++
  return `${base}-${index}`
}

/** The JSON-LD @context links of a named API (one per NGSI-LD entity type). */
export const getContextLinks = (api: NamedApi): NamedApiLink[] =>
  (api.links ?? []).filter(link => link.rel === NGSI_LD_CONTEXT_LINK_REL)

type BoundingBoxPayload = { minX: number; minY: number; maxX: number; maxY: number; crs: string }

export function toBoundingBoxPayload(bbox: LayerFormData['nativeBoundingBox']): BoundingBoxPayload
export function toBoundingBoxPayload(bbox: LayerFormData['nativeBoundingBox'] | null): BoundingBoxPayload | null
export function toBoundingBoxPayload(bbox: LayerFormData['nativeBoundingBox'] | null): BoundingBoxPayload | null {
  if (!bbox) return null
  return { ...bbox, minX: Number(bbox.minX), minY: Number(bbox.minY), maxX: Number(bbox.maxX), maxY: Number(bbox.maxY) }
}

export const toBoundingBoxFormData = (bbox: BoundingBox | null) => ({
  ...bbox,
  minX: String(bbox?.minX ?? ''),
  minY: String(bbox?.minY ?? ''),
  maxX: String(bbox?.maxX ?? ''),
  maxY: String(bbox?.maxY ?? ''),
  crs: bbox?.crs ?? '',
})

export const mapApiLayerToFormData = (
  layers: Layer[],
  resolveNativeCRS: (dataSinkId: string) => string,
): LayerFormData[] =>
  layers.map(layer => ({
    id: layer.id,
    title: layer.title,
    layerName: layer.layerName,
    description: layer.description || '',
    dataSinkId: layer.dataSinkId,
    attribute: layer.attribute,
    cqlFilter: layer.cqlFilter || '',
    geometryColumnRef: layer.geometryColumnRef,
    nativeCRS: resolveNativeCRS(layer.dataSinkId),
    crs: layer.crs,
    nativeBoundingBox: toBoundingBoxFormData(layer.nativeBoundingBox),
    latLonBoundingBox: toBoundingBoxFormData(layer.latLonBoundingBox),
    defaultStyleId: layer.defaultStyleId || '',
    alternativeStyleIds: layer.alternativeStyleIds,
  }))

// The Lat/Lon Bbox refers to the CRS 'EPSG:4326' and is used in the GetCapabilities Geoserver request
// This function transferes the values from the native bbox to lat/lon coordinates
const computeLatLonBoundingBox = (
  nativeBoundingBox: LayerFormData['nativeBoundingBox'],
  crs: string,
): LayerFormData['latLonBoundingBox'] | null => {
  const crsOption = crsOptions.find(o => o.value === crs)
  if (!crsOption) return null
  const minX = Number(nativeBoundingBox.minX)
  const minY = Number(nativeBoundingBox.minY)
  const maxX = Number(nativeBoundingBox.maxX)
  const maxY = Number(nativeBoundingBox.maxY)
  if (!Number.isFinite(minX) || !Number.isFinite(minY) || !Number.isFinite(maxX) || !Number.isFinite(maxY)) return null
  const [lon1, lat1] = proj4(crsOption.proj4def, 'EPSG:4326', [minX, minY])
  const [lon2, lat2] = proj4(crsOption.proj4def, 'EPSG:4326', [maxX, maxY])
  return { minX: String(lon1), minY: String(lat1), maxX: String(lon2), maxY: String(lat2), crs: 'EPSG:4326' }
}

export const mapFormLayerToPayload = (layers: LayerFormData[]): LayerApiPayload[] =>
  layers.map(({ id: _id, nativeCRS: _nativeCRS, ...layer }) => ({
    ...layer,
    defaultStyleId: layer.defaultStyleId && layer.defaultStyleId !== 'none' ? layer.defaultStyleId : null,
    nativeBoundingBox: toBoundingBoxPayload(layer.nativeBoundingBox),
    latLonBoundingBox: toBoundingBoxPayload(computeLatLonBoundingBox(layer.nativeBoundingBox, layer.crs)),
  }))

export const buildStaPayloadData = ({
  baseInfo: { persistence: _persistence, ...baseInfo },
}: StaApiFormData): NamedApiPayload => ({
  ...baseInfo,
  standard: DEFAULTS_BY_TYPE.sensorthings.standard,
})

export const buildNgsiLdPayloadData = ({
  baseInfo: { persistence: _persistence, ...baseInfo },
  ...data
}: NgsiLdApiFormData): NamedApiPayload => ({
  ...baseInfo,
  standard: DEFAULTS_BY_TYPE[API_TYPE_QUERY.NGSI_LD].standard,
  subscriptionsEnabled: data.subscriptionsEnabled,
  writesEnabled: data.writesEnabled,
  notificationAllowlist: data.notificationAllowlist,
})

export const buildOwsPayload = ({
  baseInfo: { persistence: _persistence, ...baseInfo },
}: OwsApiFormData): NamedApiPayload => ({
  ...baseInfo,
  standard: DEFAULTS_BY_TYPE['ows'].standard,
  description: baseInfo.description || undefined,
})

type SchemaProperty = { $ref?: string; crs?: string }
type SchemaObject = {
  properties?: Record<string, SchemaProperty>
  $defs?: Record<string, SchemaObject>
  allOf?: SchemaObject[]
}

// Collects every `properties` map belonging to a schema
const collectPropertyMaps = (schema?: SchemaObject): Record<string, SchemaProperty>[] => {
  if (!schema) return []
  return [...(schema.properties ? [schema.properties] : []), ...(schema.allOf ?? []).flatMap(collectPropertyMaps)]
}

// Scans the root schema and every `$defs` entry (including their `allOf`
// branches) for a geometry property (GeoJSON `$ref`) carrying a `crs`
// annotation. Returns the first CRS found, or '' if none.
const findNativeCRS = (schema?: SchemaObject): string => {
  const propertyGroups = [
    ...collectPropertyMaps(schema),
    ...Object.values(schema?.$defs ?? {}).flatMap(collectPropertyMaps),
  ]
  for (const properties of propertyGroups) {
    for (const property of Object.values(properties ?? {})) {
      if (property.$ref?.startsWith(GEOJSON_REF_BASE) && property.crs) return property.crs
    }
  }
  return ''
}

export const getNativeCRSFromDataSink = (
  dataSinkId: string,
  postgisDataSinks: DataSink[],
  postgisDatastructures: DatastructureVersion[],
): string => {
  const dataSink = postgisDataSinks.find(d => d.id === dataSinkId)
  const datastructure = postgisDatastructures.find(d => d.id === dataSink?.configuration.dataStructureVersion.id)
  return findNativeCRS(datastructure?.model as SchemaObject | undefined)
}

export const mapApiStyleToFormData = (styles: Style[]): StyleFormData[] =>
  styles.map(style => ({
    id: style.id,
    name: style.name,
    sldContent: style.sldContent,
  }))

export const mapFormStyleToPayload = (style: StyleFormData): StyleInput => ({
  name: style.name.trim(),
  sldContent: style.sldContent,
})
