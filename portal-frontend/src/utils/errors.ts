import { isAxiosError } from 'axios'

import { ConnectionTestProblem } from '@/types/connectionTest'

type ApiError = {
  type: string
  title: 'Conflict' | string
  status: number
  detail: string
  instance: string
}

/** The problem body of an axios error with this status, with type and detail normalised. */
const problemWithStatus = (error: unknown, status: number): Pick<ApiError, 'type' | 'detail'> | null => {
  if (!isAxiosError(error) || error.status !== status || !error.response) return null
  const data = error.response.data as Partial<ApiError> | undefined
  return {
    type: typeof data?.type === 'string' ? data.type : '',
    detail: typeof data?.detail === 'string' ? data.detail : '',
  }
}

const hasErrorType = (problem: Pick<ApiError, 'type'>, urnSuffix: string) => problem.type.endsWith(`:${urnSuffix}`)

export const isNameConflictError = (error: unknown) => {
  const problem = problemWithStatus(error, 409)
  return !!problem && problem.detail.includes('with name') && problem.detail.includes('already exists')
}

export const isEmailConflictError = (error: unknown) => {
  const problem = problemWithStatus(error, 409)
  return !!problem && problem.detail.includes('with email') && problem.detail.includes('already exists')
}

export const isPermissionsError = (error: unknown) => problemWithStatus(error, 403) !== null

export const isDatapoolScopeViolationError = (error: unknown) => {
  const problem = problemWithStatus(error, 422)
  return !!problem && hasErrorType(problem, 'DATASOURCE_SCOPE_VIOLATION')
}

// The entity type in the message of the backend
const NGSI_LD_ENTITY_TYPE_IN_DETAIL = /entityType '([A-Za-z][A-Za-z0-9_]*)'/

/** The entity type when the NGSI-LD Data storage already has it, else null */
export const ngsiLdEntityTypeTaken = (error: unknown): string | null => {
  const problem = problemWithStatus(error, 409)
  if (!problem || !hasErrorType(problem, 'UNIQUE_CONSTRAINT_VIOLATION')) return null
  return /already has the entity type '([A-Za-z][A-Za-z0-9_]*)'/.exec(problem.detail)?.[1] ?? null
}

/** The table name that the list repeats or that the dataset already has, else null */
export const takenTableName = (error: unknown): string | null => {
  const listProblem = problemWithStatus(error, 400)
  if (listProblem && hasErrorType(listProblem, 'INVALID_INPUT')) {
    return /Two tables of the list are named '([A-Za-z0-9_]+)'/.exec(listProblem.detail)?.[1] ?? null
  }
  const datasetProblem = problemWithStatus(error, 409)
  if (!datasetProblem || !hasErrorType(datasetProblem, 'UNIQUE_CONSTRAINT_VIOLATION')) return null
  return /(?:already has a table|A table) '([A-Za-z0-9_]+)'/.exec(datasetProblem.detail)?.[1] ?? null
}

/** The backend refuses an entity type name that breaks the naming rule */
export const isNgsiLdEntityTypeInvalidError = (error: unknown): boolean => {
  const problem = problemWithStatus(error, 400)
  return !!problem && hasErrorType(problem, 'INVALID_INPUT') && problem.detail.startsWith('entityType must start')
}

/** The entity type when the backend refuses a core context term, else null */
export const ngsiLdCoreTermEntityType = (error: unknown): string | null => {
  const problem = problemWithStatus(error, 400)
  if (!problem || !hasErrorType(problem, 'INVALID_INPUT')) return null
  if (!problem.detail.includes('is a term of the NGSI-LD core context')) return null
  return NGSI_LD_ENTITY_TYPE_IN_DETAIL.exec(problem.detail)?.[1] ?? null
}

export const isNotDraftError = (error: unknown) => {
  const problem = problemWithStatus(error, 400)
  return !!problem && hasErrorType(problem, 'DATASET_NOT_EDITABLE')
}

export const isModelRootMissingError = (error: unknown) => {
  const problem = problemWithStatus(error, 400)
  return !!problem && hasErrorType(problem, 'MODEL_ROOT_MISSING')
}

/** The members a release refusal names as not reachable from the model's root, or null for any other error. */
export const unreachableModelMembers = (error: unknown): string[] | null => {
  const problem = problemWithStatus(error, 400)
  if (!problem || !hasErrorType(problem, 'MODEL_MEMBER_UNREACHABLE') || !isAxiosError(error)) return null
  const memberNames: unknown = (error.response?.data as { memberNames?: unknown } | undefined)?.memberNames
  return Array.isArray(memberNames) ? memberNames.filter((name): name is string => typeof name === 'string') : []
}

const ARRAY_INDEX = /\[(\d+)\]/g
const CONNECTOR_PATH_PREFIX = 'connector.'

const getValidationFieldErrors = (error: unknown): unknown[] | null => {
  const problem = problemWithStatus(error, 400)
  if (!problem || !hasErrorType(problem, 'VALIDATION_FAILED') || !isAxiosError(error)) return null
  const fieldErrors: unknown = (error.response?.data as { fieldErrors?: unknown } | undefined)?.fieldErrors
  return Array.isArray(fieldErrors) ? fieldErrors : []
}

/** The paths below the connector of the fields that the backend rejects, or null for any other error. */
export const getConnectorFieldErrorPaths = (error: unknown): string[] | null => {
  const fieldErrors = getValidationFieldErrors(error)
  if (!fieldErrors) return null
  const fields = fieldErrors.map(fieldError => (isRecord(fieldError) ? fieldError.field : undefined))
  const connectorFields = fields.filter(
    (field): field is string => typeof field === 'string' && field.startsWith(CONNECTOR_PATH_PREFIX),
  )
  return connectorFields.map(field => field.slice(CONNECTOR_PATH_PREFIX.length).replace(ARRAY_INDEX, '.$1'))
}

export const isDatastructureNotAvailableError = (error: unknown) => {
  const problem = problemWithStatus(error, 400)
  return (
    !!problem &&
    hasErrorType(problem, 'INVALID_INPUT') &&
    problem.detail.includes('must be in AVAILABLE status for an AVAILABLE DataSource')
  )
}

export const isStoredSecretRefusedError = (error: unknown) => {
  const problem = problemWithStatus(error, 400)
  return (
    !!problem &&
    hasErrorType(problem, 'MALFORMED_REQUEST') &&
    problem.detail.includes('stored secret is kept only for the stored destination')
  )
}

export const isSagaInFlightError = (error: unknown) => {
  const problem = problemWithStatus(error, 409)
  return !!problem && hasErrorType(problem, 'SAGA_IN_FLIGHT')
}

export const isDatasetPoolChangedError = (error: unknown) => {
  const problem = problemWithStatus(error, 409)
  return !!problem && hasErrorType(problem, 'DATASET_POOL_CHANGED')
}

export const isNotFoundError = (error: unknown) => problemWithStatus(error, 404) !== null

export const isResourceInUseError = (error: unknown) => {
  const problem = problemWithStatus(error, 409)
  return !!problem && hasErrorType(problem, 'RESOURCE_IN_USE')
}

export const isTableSelectedBySinkNodeError = (error: unknown) => {
  const problem = problemWithStatus(error, 409)
  return !!problem && hasErrorType(problem, 'RESOURCE_IN_USE') && /a sink node selects it/.test(problem.detail)
}

export const isDataSinkLinkedByPipelineError = (error: unknown) => {
  const problem = problemWithStatus(error, 409)
  return (
    !!problem && hasErrorType(problem, 'RESOURCE_IN_USE') && /remove it from its Pipelines first/.test(problem.detail)
  )
}

export const isUniqueConstraintViolationError = (error: unknown) => {
  const problem = problemWithStatus(error, 409)
  return !!problem && hasErrorType(problem, 'UNIQUE_CONSTRAINT_VIOLATION')
}

export const isRegistryUnavailableError = (error: unknown) => {
  const problem = problemWithStatus(error, 503)
  return !!problem && hasErrorType(problem, 'REGISTRY_UNAVAILABLE')
}

export const isModelReferenceNotAvailableError = (error: unknown) => {
  const problem = problemWithStatus(error, 400)
  return !!problem && hasErrorType(problem, 'MODEL_REFERENCE_NOT_AVAILABLE')
}

export const isModelMissingError = (error: unknown) => {
  const problem = problemWithStatus(error, 409)
  return !!problem && hasErrorType(problem, 'MODEL_MISSING')
}

export const isPipelineClosureInvalidError = (error: unknown) => {
  const problem = problemWithStatus(error, 422)
  return !!problem && hasErrorType(problem, 'PIPELINE_CLOSURE_INVALID')
}

/** The release finds an incomplete sink node or a storage on a Data structure version that is not AVAILABLE. */
export const isSinkNodeReleaseInvalidError = (error: unknown) => {
  const problem = problemWithStatus(error, 400)
  return (
    !!problem &&
    hasErrorType(problem, 'INVALID_INPUT') &&
    /release the data structure versions before the release/.test(problem.detail)
  )
}

export const isReleaseBlockedError = (error: unknown) =>
  isPipelineClosureInvalidError(error) || isSinkNodeReleaseInvalidError(error)

export const isRemovalNotConfirmedError = (error: unknown) => {
  const problem = problemWithStatus(error, 409)
  return !!problem && hasErrorType(problem, 'REMOVAL_NOT_CONFIRMED')
}

/** The names of the provisioned tables whose removal still needs a confirmation, else an empty list */
export const unconfirmedTableNames = (error: unknown): string[] => {
  if (!isAxiosError(error) || !isRemovalNotConfirmedError(error)) return []
  const tables = (error.response?.data as { removal?: { tables?: unknown } } | undefined)?.removal?.tables
  if (!Array.isArray(tables)) return []
  return tables.flatMap((table: { name?: unknown } | null) => (typeof table?.name === 'string' ? [table.name] : []))
}

const isRecord = (value: unknown): value is Record<string, unknown> => typeof value === 'object' && value !== null

export const isLayerNameError = (error: unknown) => {
  const problem = problemWithStatus(error, 409)
  return !!problem && problem.detail.includes('with layerName') && problem.detail.includes('already exists')
}

export const getCqlFilterApiError = (error: unknown): string | null => {
  const fieldErrors = getValidationFieldErrors(error) ?? []
  const cqlFilterError = fieldErrors.find(
    (fieldError): fieldError is { field: string; message: string } =>
      isRecord(fieldError) && fieldError.field === 'cqlFilter' && typeof fieldError.message === 'string',
  )
  return cqlFilterError?.message ?? null
}

const UNKNOWN_ERROR_CODE = 'UNKNOWN'

const isNonEmptyString = (value: unknown): value is string => typeof value === 'string' && value !== ''

const fieldErrorMessage = (fieldError: unknown) =>
  typeof fieldError === 'object' && fieldError !== null && 'message' in fieldError ? fieldError.message : undefined

export const toConnectionTestProblem = (error: unknown): ConnectionTestProblem => {
  if (!isAxiosError(error)) return { code: UNKNOWN_ERROR_CODE, details: [] }
  const data = error.response?.data as (Partial<ApiError> & { fieldErrors?: unknown }) | undefined
  const type = typeof data?.type === 'string' ? data.type : ''
  const code = type.includes(':') ? type.slice(type.lastIndexOf(':') + 1) : ''
  const fieldErrors = Array.isArray(data?.fieldErrors) ? data.fieldErrors : []
  const fieldMessages = fieldErrors.map(fieldErrorMessage)
  const details = [data?.detail, ...fieldMessages]
  return { code: code || UNKNOWN_ERROR_CODE, details: details.filter(isNonEmptyString) }
}

export class LayerSaveError extends Error {
  constructor(
    public readonly originalError: unknown,
    public readonly layerIndex: number,
  ) {
    super('Layer save failed')
    this.name = 'LayerSaveError'
  }
}
