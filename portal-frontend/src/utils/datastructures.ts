import { versionToSchemaTree } from '@/app/(main)/datasets/[datasetId]/data-flow/pipeline-editor/_components/mapping-editor/schema/versionTree'
import type { RootResolutionFailure } from '@/components/datastructure-editor/services/containment'
import { withSideHandles } from '@/components/datastructure-editor/services/diagramService'
import { SchemaExportError } from '@/components/datastructure-editor/services/jsonSchemaExportService'
import {
  diagramFromJsonSchema,
  SchemaImportError,
} from '@/components/datastructure-editor/services/jsonSchemaImportService'
import { withCurrentTypes } from '@/components/datastructure-editor/services/legacyTypes'
import { buildDatastructureModelPayload } from '@/components/datastructure-editor/services/modelUploadService'
import type { Translate } from '@/components/datastructure-editor/services/rootFailureMessage'
import { createEmptySession } from '@/components/datastructure-editor/services/sessionService'
import { DatastructureDiagram } from '@/components/datastructure-editor/types/diagram'
import type { DirtyField, LoadedDiagramSession } from '@/components/datastructure-editor/types/session'
import { QUERY_PARAMS } from '@/const/searchParams'
import { DataStructureDraftSchema } from '@/generated/core'
import { SelectOption } from '@/types/common'
import {
  Datastructure,
  DATASTRUCTURE_STATUS_TYPES,
  DATASTRUCTURE_VERSION_ORIGINS,
  DATASTRUCTURE_VERSION_TYPES,
  DatastructureFormData,
  DatastructuresListData,
  DatastructureStatusType,
  DatastructureVersion,
  DatastructureVersionFormAvailableSchema,
  DatastructureVersionFormData,
  DatastructureVersionFormDraftSchema,
  type DatastructureVersionOriginInfo,
  DatastructureVersionPutData,
  DatastructureVersionSummary,
  type DatastructureVersionType,
} from '@/types/datastructures'
import { isModelRootMissingError, isResourceInUseError, unreachableModelMembers } from '@/utils/errors'

export const mapDatastructureApiToFormData = (datastructure: Datastructure): DatastructureFormData => ({
  id: datastructure.id,
  name: datastructure.name ?? '',
  description: datastructure.description ?? '',
})

export const versionLabel = (version: string | null, draftLabel: string): string =>
  version ? `Version ${version}` : draftLabel

// A version without a stored model has no number yet, so it counts as newer than every numbered one.
export const sortVersionsDesc = (versions: DatastructureVersionSummary[]): DatastructureVersionSummary[] =>
  [...versions].sort((a, b) => {
    if (!a.version && !b.version) return new Date(b.createdAt).getTime() - new Date(a.createdAt).getTime()
    if (!a.version) return -1
    if (!b.version) return 1
    return b.version.localeCompare(a.version, undefined, { numeric: true })
  })

// A version with no stored model has no number, so it has no place in the ordering.
export const highestNumberedVersion = (versions: DatastructureVersionSummary[]): DatastructureVersionSummary | null =>
  versions.reduce<DatastructureVersionSummary | null>((highest, current) => {
    if (!current.version) return highest
    if (!highest?.version) return current
    return current.version.localeCompare(highest.version, undefined, { numeric: true }) > 0 ? current : highest
  }, null)

export const mapDatastructuresApiToListData = (datastructures: Datastructure[]): DatastructuresListData[] => {
  return datastructures.map(datastructure => {
    const highestVersion = highestNumberedVersion(datastructure.dataStructureVersions)
    const versionCountByStatus = datastructure.dataStructureVersions.reduce<Record<DatastructureStatusType, number>>(
      (counts, version) => ({
        ...counts,
        [version.dataStructureVersionStatus]: counts[version.dataStructureVersionStatus] + 1,
      }),
      { [DATASTRUCTURE_STATUS_TYPES.AVAILABLE]: 0, [DATASTRUCTURE_STATUS_TYPES.DRAFT]: 0 },
    )
    const inUseByReleasedVersions = datastructure.dataStructureVersions.filter(version => version.inUseByReleased)
    return {
      id: datastructure.id,
      dataStructureId: datastructure.id,
      name: datastructure.name,
      description: datastructure.description || '-',
      status: null,
      versionNumber: highestVersion?.version ?? null,
      type: highestVersion ? getDatastructureVersionType(highestVersion) : null,
      origin: highestVersion ? getDatastructureVersionOrigin(highestVersion) : null,
      inUse: datastructure.inUse,
      inUseByReleased: datastructure.inUseByReleased,
      versionCountByStatus,
      inUseByReleasedVersionCount: inUseByReleasedVersions.length,
      // add versions field to versions for showing subrows in table
      versions: sortVersionsDesc(datastructure.dataStructureVersions).map(version => ({
        id: version.id,
        versionNumber: version.version,
        modelUrn: version.modelUrn,
        name: version.version ? `Version ${version.version}` : '-',
        description: version.description || '-',
        status: version.dataStructureVersionStatus,
        type: getDatastructureVersionType(version),
        origin: getDatastructureVersionOrigin(version),
        inUse: version.inUse,
        inUseByReleased: version.inUseByReleased,
        versions: [],
      })),
    }
  })
}

export const mapDatastructureVersionFormToApiData = (
  version: DatastructureVersionFormData,
  sessionDiagram: DatastructureDiagram | null,
  model: Record<string, unknown> | null,
  existingImportedStructureUrns: string[] = [],
): DatastructureVersionPutData => {
  return {
    id: version.id,
    description: version.description,
    dataStructureVersionStatus: version.dataStructureVersionStatus,
    modelName: version.modelName,
    model,
    styles: sessionDiagram,
    // Derived from the diagram, like the model document: the import happens there, and this makes
    // the provenance readable without opening the editor.
    // A save without a diagram changes no content, so it keeps the pins the version has.
    importedStructureUrns: sessionDiagram
      ? (sessionDiagram.importedStructures ?? []).map(structure => structure.urn)
      : existingImportedStructureUrns,
  }
}

export const parseDatastructureVersionFormData = (values: DatastructureVersionFormData, isDraftMode: boolean) => {
  return isDraftMode
    ? DatastructureVersionFormDraftSchema.safeParse(values)
    : DatastructureVersionFormAvailableSchema.safeParse(values)
}

/**
 * The diagram of a version, drawn or derived.
 *
 * A version has a drawing only where someone drew one. A structure that came in as a document —
 * over the API, or generated from a Data source — carries a model and no diagram, and would open
 * on an empty canvas although its content is right there. The model is read into a diagram for
 * that case, with the layout the standard import uses.
 *
 * A model the reader does not understand leaves the canvas empty, as before: showing a guess of a
 * structure would be worse than showing none.
 */
const diagramOfVersion = (versionData: DatastructureVersion | null): DatastructureDiagram | null => {
  // A saved diagram carries a node array, even an empty one: a modeller may save a blank canvas,
  // and that is a drawing too. What a document-born version carries instead is no array at all.
  const drawn = versionData?.styles
  if (drawn && Array.isArray(drawn.nodes)) return withSideHandles(withCurrentTypes(drawn))

  const model = versionData?.model
  if (!model) return null
  try {
    return withSideHandles(diagramFromJsonSchema(model, versionData?.modelName ?? undefined))
  } catch (error) {
    if (!(error instanceof SchemaImportError)) throw error
    console.warn('data structure: the stored model cannot be read into a diagram', error)
    return null
  }
}

export const buildSessionFromVersion = (
  versionData: DatastructureVersion | null,
  sessionId?: string,
  created?: Date,
): LoadedDiagramSession => {
  const diagram = diagramOfVersion(versionData)
  const modelName = versionData?.modelName || null
  const fallbackSession = createEmptySession({ name: modelName || undefined })

  return {
    id: sessionId || diagram?.id || fallbackSession.id,
    name: modelName || diagram?.name || fallbackSession.name,
    isLoaded: true,
    diagram: diagram ? { ...diagram } : fallbackSession.diagram,
    isDirty: false,
    dirtyFields: new Set<DirtyField>(),
    lastModified: diagram?.lastModified || fallbackSession.lastModified,
    created: created || diagram?.lastModified || fallbackSession.created,
  }
}

export const getDatastructureFieldOptions = (
  version: Pick<DatastructureVersion, 'model' | 'styles' | 'modelName'> | undefined,
): SelectOption[] => {
  const { tree } = versionToSchemaTree(version, version?.modelName ?? '')
  return tree.fields.map(field => ({ value: field.name, label: field.name }))
}

type ValidatedVersionModel =
  | { success: true; model: Record<string, unknown> | null }
  | { success: false; reason: 'export'; failure: RootResolutionFailure }
  | { success: false; reason: 'schema' }

export const buildValidatedVersionModel = (diagram: DatastructureDiagram | null): ValidatedVersionModel => {
  if (!diagram || diagram.nodes.length === 0) return { success: true, model: null }

  let model: Record<string, unknown>
  try {
    model = buildDatastructureModelPayload(diagram).model
  } catch (error) {
    if (!(error instanceof SchemaExportError)) throw error
    return { success: false, reason: 'export', failure: error.failure }
  }
  // The frontend guarantees a schema-valid payload to the schema-agnostic backend.
  const validated = DataStructureDraftSchema.safeParse(model)
  if (!validated.success) {
    console.error('DataStructure model failed CORE schema validation:', validated.error.issues, model)
    return { success: false, reason: 'schema' }
  }
  return { success: true, model }
}

export const versionStatusChangeErrorMessage = (error: unknown, tVersions: Translate, tCommon: Translate): string => {
  if (isResourceInUseError(error)) return tVersions('errors.inUseError')
  if (isModelRootMissingError(error)) return tVersions('errors.modelRootMissingError')
  const unreachableMembers = unreachableModelMembers(error)
  if (unreachableMembers) {
    return tVersions('errors.modelMemberUnreachableError', { names: unreachableMembers.join(', ') })
  }
  return tCommon('errors.statusChangeError')
}

export const getDatastructureVersionHref = (datastructureId: string, versionId: string): string => {
  const params = new URLSearchParams({
    [QUERY_PARAMS.tabValue]: 'structureDefinition',
    [QUERY_PARAMS.versionId]: versionId,
  })
  return `/datastructures/${datastructureId}?${params.toString()}`
}

// Until the backend delivers the type, every version is custom.
export const getDatastructureVersionType = (
  _version: DatastructureVersionSummary | DatastructureVersion,
): DatastructureVersionType => DATASTRUCTURE_VERSION_TYPES.CUSTOM

// Until the backend delivers the origin, every version is individual.
export const getDatastructureVersionOrigin = (
  _version: DatastructureVersionSummary | DatastructureVersion,
): DatastructureVersionOriginInfo => ({ kind: DATASTRUCTURE_VERSION_ORIGINS.INDIVIDUAL })

export const datastructureVersionOriginLabel = (origin: DatastructureVersionOriginInfo, tVersions: Translate): string =>
  origin.name ?? tVersions(`origin.${origin.kind}`)

// The info panel shows no origin for an individual version.
export const versionInfoOriginLabel = (
  origin: DatastructureVersionOriginInfo,
  tVersions: Translate,
): string | undefined =>
  origin.kind === DATASTRUCTURE_VERSION_ORIGINS.INDIVIDUAL
    ? undefined
    : datastructureVersionOriginLabel(origin, tVersions)

// The type of a data structure is that of its highest numbered version.
export const getDatastructureType = (datastructure: Datastructure): DatastructureVersionType => {
  const version = highestNumberedVersion(datastructure.dataStructureVersions)
  return version ? getDatastructureVersionType(version) : DATASTRUCTURE_VERSION_TYPES.CUSTOM
}
