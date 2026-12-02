import { versionToSchemaTree } from '@/app/(main)/datasets/[datasetId]/data-flow/pipeline-editor/_components/mapping-editor/schema/versionTree'
import type { RootResolutionFailure } from '@/components/datastructure-editor/services/containment'
import { withSideHandles } from '@/components/datastructure-editor/services/diagramService'
import { SchemaExportError } from '@/components/datastructure-editor/services/jsonSchemaExportService'
import {
  diagramFromJsonSchema,
  SchemaImportError,
} from '@/components/datastructure-editor/services/jsonSchemaImportService'
import {
  buildDatastructureModelPayload,
  type DatastructureModelPayload,
} from '@/components/datastructure-editor/services/modelUploadService'
import { createEmptySession } from '@/components/datastructure-editor/services/sessionService'
import { DatastructureDiagram } from '@/components/datastructure-editor/types/diagram'
import type { DirtyField, LoadedDiagramSession } from '@/components/datastructure-editor/types/session'
import { QUERY_PARAMS } from '@/const/searchParams'
import { DataStructureDraftSchema } from '@/generated/core'
import type { Translator } from '@/i18n/messageKeys'
import { SelectOption } from '@/types/common'
import {
  Datastructure,
  DATASTRUCTURE_STATUS_TYPES,
  DatastructureFormData,
  DatastructuresListData,
  DatastructureStatusType,
  DatastructureStyles,
  DatastructureVersion,
  DatastructureVersionFormAvailableSchema,
  DatastructureVersionFormData,
  DatastructureVersionFormDraftSchema,
  DatastructureVersionPutData,
  DatastructureVersionSummary,
  VERSION_INCREMENTS,
  type VersionIncrement,
} from '@/types/datastructures'
import { logicalUrnOf } from '@/utils/coreUrn'
import {
  isModelMissingError,
  isModelReferenceNotAvailableError,
  isModelRootMissingError,
  isPermissionsError,
  isRegistryUnavailableError,
  isResourceInUseError,
  isUniqueConstraintViolationError,
  unreachableModelMembers,
} from '@/utils/errors'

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

interface VersionNumberParts {
  major: number
  minor: number
  patch: number
}

const VERSION_NUMBER_PATTERN = /^(\d+)\.(\d+)\.(\d+)$/
const FIRST_VERSION_NUMBER = '1.0.0'

const versionNumberPartsOf = (version: string): VersionNumberParts | null => {
  const match = VERSION_NUMBER_PATTERN.exec(version)
  if (!match) return null
  return { major: Number(match[1]), minor: Number(match[2]), patch: Number(match[3]) }
}

const compareVersionNumberParts = (a: VersionNumberParts, b: VersionNumberParts) =>
  a.major - b.major || a.minor - b.minor || a.patch - b.patch

const highestVersionNumberParts = (versions: string[], major?: number): VersionNumberParts | null =>
  versions.reduce<VersionNumberParts | null>((current, version) => {
    const parts = versionNumberPartsOf(version)
    if (!parts || (major !== undefined && parts.major !== major)) return current
    return !current || compareVersionNumberParts(parts, current) > 0 ? parts : current
  }, null)

// A minor counts within the major of a readable base version. Unreadable numbers are skipped.
export const nextVersionNumber = (
  versions: string[],
  versionIncrement: VersionIncrement,
  baseVersion?: string | null,
): string => {
  const highest = highestVersionNumberParts(versions)
  if (!highest) return FIRST_VERSION_NUMBER
  if (versionIncrement === VERSION_INCREMENTS.MAJOR) return `${highest.major + 1}.0.0`
  const base = baseVersion ? versionNumberPartsOf(baseVersion) : null
  const highestInMajor = base ? (highestVersionNumberParts(versions, base.major) ?? base) : highest
  return `${highestInMajor.major}.${highestInMajor.minor + 1}.0`
}

// Each number counts the numbers before it.
export const expectedVersionNumbers = (versions: string[], versionIncrements: VersionIncrement[]): string[] =>
  versionIncrements.reduce<string[]>(
    (expected, versionIncrement) => [...expected, nextVersionNumber([...versions, ...expected], versionIncrement)],
    [],
  )

export const mapDatastructureApiToListData = (datastructure: Datastructure) => {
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
    type: datastructure.type,
    origin: null,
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
      type: null,
      origin: null,
      inUse: version.inUse,
      inUseByReleased: version.inUseByReleased,
      versions: [],
    })),
  }
}

export const mapDatastructuresApiToListData = (datastructures: Datastructure[]): DatastructuresListData[] =>
  datastructures.map(mapDatastructureApiToListData)

export const mapDatastructureVersionFormToApiData = (
  version: DatastructureVersionFormData,
  sessionDiagram: DatastructureDiagram | null,
  model: Record<string, unknown> | null,
  styles: DatastructureStyles | null,
  existingImportedStructureUrns: string[] = [],
): DatastructureVersionPutData => {
  return {
    id: version.id,
    description: version.description,
    modelName: version.modelName,
    model,
    styles,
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

const diagramOfVersion = (versionData: DatastructureVersion | null): DatastructureDiagram | null => {
  if (!versionData?.model) return null
  try {
    const diagram = diagramFromJsonSchema(versionData.model, versionData.modelName ?? undefined, versionData.styles)
    const importedStructures = (versionData.importedStructureUrns ?? []).map(urn => ({
      urn,
      name: logicalUrnOf(urn),
    }))
    return withSideHandles({ ...diagram, importedStructures })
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
  version: Pick<DatastructureVersion, 'model' | 'modelName'> | undefined,
): SelectOption[] => {
  const { tree } = versionToSchemaTree(version, version?.modelName ?? '')
  return tree.fields.map(field => ({ value: field.name, label: field.name }))
}

type ValidatedVersionModel =
  | { success: true; model: Record<string, unknown> | null; styles: DatastructureStyles | null }
  | { success: false; reason: 'export'; failure: RootResolutionFailure }
  | { success: false; reason: 'schema' }

export const buildValidatedVersionModel = (diagram: DatastructureDiagram | null): ValidatedVersionModel => {
  if (!diagram || diagram.nodes.length === 0) return { success: true, model: null, styles: null }

  let payload: DatastructureModelPayload
  try {
    payload = buildDatastructureModelPayload(diagram)
  } catch (error) {
    if (!(error instanceof SchemaExportError)) throw error
    return { success: false, reason: 'export', failure: error.failure }
  }
  // The frontend guarantees a schema-valid payload to the schema-agnostic backend.
  const validated = DataStructureDraftSchema.safeParse(payload.model)
  if (!validated.success) {
    console.error('DataStructure model failed CORE schema validation:', validated.error.issues, payload.model)
    return { success: false, reason: 'schema' }
  }
  return { success: true, model: payload.model, styles: payload.styles }
}

export const versionStatusChangeErrorMessage = (
  error: unknown,
  tVersions: Translator<'datastructureVersions'>,
  tCommon: Translator<'common'>,
): string => {
  if (isResourceInUseError(error)) return tVersions('errors.inUseError')
  if (isModelRootMissingError(error)) return tVersions('errors.modelRootMissingError')
  const unreachableMembers = unreachableModelMembers(error)
  if (unreachableMembers) {
    return tVersions('errors.modelMemberUnreachableError', { names: unreachableMembers.join(', ') })
  }
  return tCommon('errors.statusChangeError')
}

export const versionCreationErrorMessage = (error: unknown, tVersions: Translator<'datastructureVersions'>): string => {
  if (isUniqueConstraintViolationError(error)) return tVersions('errors.versionNumberTaken')
  if (isRegistryUnavailableError(error)) return tVersions('errors.registryUnavailable')
  return tVersions('errors.creationError')
}

export const duplicationErrorMessage = (error: unknown, tVersions: Translator<'datastructureVersions'>): string => {
  if (isPermissionsError(error)) return tVersions('errors.duplicationForbidden')
  if (isModelReferenceNotAvailableError(error)) return tVersions('errors.duplicationReferenceUnavailable')
  if (isModelMissingError(error)) return tVersions('errors.duplicationModelMissing')
  if (isUniqueConstraintViolationError(error)) return tVersions('errors.duplicationNumberTaken')
  if (isRegistryUnavailableError(error)) return tVersions('errors.duplicationRegistryUnavailable')
  return tVersions('errors.duplicationError')
}

export const getDatastructureVersionHref = (datastructureId: string, versionId: string): string => {
  const params = new URLSearchParams({
    [QUERY_PARAMS.tabValue]: 'structureDefinition',
    [QUERY_PARAMS.versionId]: versionId,
  })
  return `/datastructures/${datastructureId}?${params.toString()}`
}
