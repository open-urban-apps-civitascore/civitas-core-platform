import { AxiosError } from 'axios'
import { describe, expect, it } from 'vitest'

import { mockApiError } from '@/__mocks__/errors/apiError.mock'

import {
  getConnectorFieldErrorPaths,
  getCqlFilterApiError,
  isDatapoolScopeViolationError,
  isDatasetPoolChangedError,
  isDataSinkLinkedByPipelineError,
  isDatastructureNotAvailableError,
  isModelMissingError,
  isModelReferenceNotAvailableError,
  isModelRootMissingError,
  isNameConflictError,
  isNgsiLdEntityTypeInvalidError,
  isNotDraftError,
  isNotFoundError,
  isPermissionsError,
  isPipelineClosureInvalidError,
  isRegistryUnavailableError,
  isReleaseBlockedError,
  isRemovalNotConfirmedError,
  isResourceInUseError,
  isSagaInFlightError,
  isSinkNodeReleaseInvalidError,
  isStoredSecretRefusedError,
  isTableSelectedBySinkNodeError,
  isUniqueConstraintViolationError,
  ngsiLdCoreTermEntityType,
  ngsiLdEntityTypeTaken,
  takenTableName,
  toConnectionTestProblem,
  unconfirmedTableNames,
  unreachableModelMembers,
} from './errors'

describe('isNameConflictError', () => {
  it('returns true for a 409 conflict error with name conflict message', () => {
    const error1 = mockApiError(409, 'Group with name "Local Data Consumers" already exists')
    expect(isNameConflictError(error1)).toBe(true)
    const error2 = mockApiError(409, 'Role with name "Admin" already exists')
    expect(isNameConflictError(error2)).toBe(true)
  })

  it('returns false for non-409 status codes', () => {
    const error = mockApiError(400, 'Role with name "Admin" already exists')

    expect(isNameConflictError(error)).toBe(false)
  })

  it('returns false when response is missing', () => {
    const error = mockApiError(409)

    expect(isNameConflictError(error)).toBe(false)
  })

  it('returns false when detail is missing "with name"', () => {
    const error = mockApiError(409, 'Group "Local Data Consumers" already exists')

    expect(isNameConflictError(error)).toBe(false)
  })

  it('returns false when detail is missing "already exists"', () => {
    const error = mockApiError(409, 'Group with name "Local Data Consumers" is in use')

    expect(isNameConflictError(error)).toBe(false)
  })

  it('returns false when both required strings are missing', () => {
    const error = mockApiError(409, 'Role validation failed')
    expect(isNameConflictError(error)).toBe(false)
  })
})

describe('isPermissionsError', () => {
  it('returns true for a 403 forbidden error', () => {
    const error = mockApiError(403, 'User does not have permission')
    expect(isPermissionsError(error)).toBe(true)
  })

  it('returns false for non-403 status codes', () => {
    const error = mockApiError(401, 'Unauthorized')
    expect(isPermissionsError(error)).toBe(false)
  })
})

describe('isDatapoolScopeViolationError', () => {
  it('returns true for a 422 error carrying the DATASOURCE_SCOPE_VIOLATION type', () => {
    const error = mockApiError(
      422,
      'DataSource "My DS" is not permitted for this datapool',
      'urn:civitas:error:DATASOURCE_SCOPE_VIOLATION',
    )
    expect(isDatapoolScopeViolationError(error)).toBe(true)
  })

  it('returns false for a 422 error with a different error type', () => {
    const error = mockApiError(422, 'Some other validation failed', 'urn:civitas:error:SOME_OTHER_ERROR')
    expect(isDatapoolScopeViolationError(error)).toBe(false)
  })

  it('returns false for a 422 error without a type field', () => {
    const error = mockApiError(422, 'Some other validation failed')
    expect(isDatapoolScopeViolationError(error)).toBe(false)
  })

  it('returns false for non-422 status codes', () => {
    const error = mockApiError(400, 'Bad request')
    expect(isDatapoolScopeViolationError(error)).toBe(false)
  })

  it('returns false for non-axios errors', () => {
    expect(isDatapoolScopeViolationError(new Error('plain error'))).toBe(false)
  })
})

describe('ngsiLdEntityTypeTaken', () => {
  const TAKEN = "This Data storage already has the entity type 'WeatherObserved'"
  const UNIQUE = 'urn:civitas:error:UNIQUE_CONSTRAINT_VIOLATION'

  it('gives the entity type when the NGSI-LD Data storage already has it', () => {
    expect(ngsiLdEntityTypeTaken(mockApiError(409, TAKEN, UNIQUE))).toBe('WeatherObserved')
  })

  it('gives null for another unique-constraint message, another status or another error type', () => {
    expect(
      ngsiLdEntityTypeTaken(mockApiError(409, 'This dataset already has a NGSI_LD Data storage', UNIQUE)),
    ).toBeNull()
    expect(ngsiLdEntityTypeTaken(mockApiError(400, TAKEN, UNIQUE))).toBeNull()
    expect(ngsiLdEntityTypeTaken(mockApiError(409, TAKEN, 'urn:civitas:error:RESOURCE_IN_USE'))).toBeNull()
    expect(ngsiLdEntityTypeTaken(new Error(TAKEN))).toBeNull()
  })
})

describe('isNgsiLdEntityTypeInvalidError', () => {
  const INVALID =
    'entityType must start with a letter and contain only letters, digits and underscores, at most 63 characters'
  const INVALID_INPUT = 'urn:civitas:error:INVALID_INPUT'

  it('recognises a refused entity type name', () => {
    expect(isNgsiLdEntityTypeInvalidError(mockApiError(400, INVALID, INVALID_INPUT))).toBe(true)
  })

  it('ignores another input error, status or error type', () => {
    expect(isNgsiLdEntityTypeInvalidError(mockApiError(400, "entityType 'Feature' is a term", INVALID_INPUT))).toBe(
      false,
    )
    expect(isNgsiLdEntityTypeInvalidError(mockApiError(409, INVALID, INVALID_INPUT))).toBe(false)
    expect(isNgsiLdEntityTypeInvalidError(mockApiError(400, INVALID, 'urn:civitas:error:RESOURCE_IN_USE'))).toBe(false)
  })
})

describe('ngsiLdCoreTermEntityType', () => {
  const CORE_TERM = "entityType 'Feature' is a term of the NGSI-LD core context; choose another name"
  const INVALID_INPUT = 'urn:civitas:error:INVALID_INPUT'

  it('gives the entity type when the backend refuses a core context term', () => {
    expect(ngsiLdCoreTermEntityType(mockApiError(400, CORE_TERM, INVALID_INPUT))).toBe('Feature')
  })

  it('gives null for another input error, status or error type', () => {
    const otherInput = mockApiError(400, "entityType 'Weather Observed' is not valid", INVALID_INPUT)
    expect(ngsiLdCoreTermEntityType(otherInput)).toBeNull()
    expect(ngsiLdCoreTermEntityType(mockApiError(409, CORE_TERM, INVALID_INPUT))).toBeNull()
    expect(ngsiLdCoreTermEntityType(mockApiError(400, CORE_TERM, 'urn:civitas:error:RESOURCE_IN_USE'))).toBeNull()
    expect(ngsiLdCoreTermEntityType(new Error(CORE_TERM))).toBeNull()
  })
})

describe('getConnectorFieldErrorPaths', () => {
  const TYPE = 'urn:civitas:error:VALIDATION_FAILED'
  const validationError = (fieldErrors: unknown) => mockApiError(400, 'Input validation failed', TYPE, { fieldErrors })

  it('returns the paths below the connector of the rejected fields', () => {
    const error = validationError([
      { field: 'connector.baseUrl', message: "'baseUrl' must use https with authentication" },
      { field: 'connector.authentication.name', message: "'name' must differ" },
      { field: 'connector.apiCalls[0].headers[1].name', message: 'invalid header name' },
    ])

    expect(getConnectorFieldErrorPaths(error)).toEqual(['baseUrl', 'authentication.name', 'apiCalls.0.headers.1.name'])
  })

  it('skips field errors without a field below the connector', () => {
    const error = validationError([
      { message: 'x' },
      null,
      { field: 'connector', message: 'x' },
      { field: 'name', message: 'x' },
      { field: 'connector.baseUrl', message: 'x' },
    ])

    expect(getConnectorFieldErrorPaths(error)).toEqual(['baseUrl'])
  })

  it('returns no path for a validation error without field errors', () => {
    expect(getConnectorFieldErrorPaths(mockApiError(400, 'Input validation failed', TYPE))).toEqual([])
  })

  it.each([
    ['another type', mockApiError(400, 'Failed to read request body', 'urn:civitas:error:MALFORMED_REQUEST')],
    [
      'another status',
      mockApiError(409, 'Input validation failed', TYPE, { fieldErrors: [{ field: 'connector.baseUrl' }] }),
    ],
  ])('returns null for %s', (_name, error) => {
    expect(getConnectorFieldErrorPaths(error)).toBeNull()
  })
})

describe('isStoredSecretRefusedError', () => {
  const DETAIL = 'The stored secret is kept only for the stored destination; enter it again for another one'
  const TYPE = 'urn:civitas:error:MALFORMED_REQUEST'

  it('returns true for a 400 malformed request that refuses the stored secret', () => {
    expect(isStoredSecretRefusedError(mockApiError(400, DETAIL, TYPE))).toBe(true)
  })

  it.each([
    ['another status', mockApiError(409, DETAIL, TYPE)],
    ['another type', mockApiError(400, DETAIL, 'urn:civitas:error:INVALID_INPUT')],
    ['a missing stored secret', mockApiError(400, 'No stored secret for ******** at authentication.token', TYPE)],
    ['another detail', mockApiError(400, 'Failed to read request body', TYPE)],
  ])('returns false for %s', (_name, error) => {
    expect(isStoredSecretRefusedError(error)).toBe(false)
  })
})

describe('isNotDraftError', () => {
  it('returns true for a 400 error carrying the DATASET_NOT_EDITABLE type', () => {
    const error = mockApiError(
      400,
      'DataSet must be in DRAFT to modify sub-entities',
      'urn:civitas:error:DATASET_NOT_EDITABLE',
    )
    expect(isNotDraftError(error)).toBe(true)
  })

  it('returns false for a 400 error with a different type', () => {
    const error = mockApiError(400, 'Bad request', 'urn:civitas:error:INVALID_INPUT')
    expect(isNotDraftError(error)).toBe(false)
  })

  it('returns false for a 400 error without a type field', () => {
    const error = mockApiError(400, 'Bad request')
    expect(isNotDraftError(error)).toBe(false)
  })

  it('returns false for non-400 status codes', () => {
    const error = mockApiError(409, 'Conflict', 'urn:civitas:error:DATASET_NOT_EDITABLE')
    expect(isNotDraftError(error)).toBe(false)
  })

  it('returns false for non-axios errors', () => {
    expect(isNotDraftError(new Error('plain error'))).toBe(false)
  })
})

describe('isDatastructureNotAvailableError', () => {
  it.each([
    'DataStructureVersion must be in AVAILABLE status for an AVAILABLE DataSource',
    'The parent DataStructure must be in AVAILABLE status for an AVAILABLE DataSource',
  ])('returns true for a 400 INVALID_INPUT error: %s', detail => {
    const error = mockApiError(400, detail, 'urn:civitas:error:INVALID_INPUT')
    expect(isDatastructureNotAvailableError(error)).toBe(true)
  })

  it('returns false for a 400 INVALID_INPUT error with a different detail', () => {
    const error = mockApiError(400, 'Bad request', 'urn:civitas:error:INVALID_INPUT')
    expect(isDatastructureNotAvailableError(error)).toBe(false)
  })

  it('returns false for non-400 status codes', () => {
    const error = mockApiError(
      409,
      'DataStructureVersion must be in AVAILABLE status for an AVAILABLE DataSource',
      'urn:civitas:error:INVALID_INPUT',
    )
    expect(isDatastructureNotAvailableError(error)).toBe(false)
  })
})

const DATASET_POOL_CHANGED = 'urn:civitas:error:DATASET_POOL_CHANGED'

describe('isDatasetPoolChangedError', () => {
  it('returns true for a 409 error with the pool changed type', () => {
    const error = mockApiError(409, 'Data pool changed', DATASET_POOL_CHANGED)
    expect(isDatasetPoolChangedError(error)).toBe(true)
  })

  it('returns false for a 409 error with a different type', () => {
    const error = mockApiError(409, 'Conflict', 'urn:civitas:error:SAGA_IN_FLIGHT')
    expect(isDatasetPoolChangedError(error)).toBe(false)
  })

  it('returns false for a 409 error without a type field', () => {
    expect(isDatasetPoolChangedError(mockApiError(409, 'Conflict'))).toBe(false)
  })

  it('returns false for other status codes', () => {
    const error = mockApiError(400, 'Data pool changed', DATASET_POOL_CHANGED)
    expect(isDatasetPoolChangedError(error)).toBe(false)
  })

  it('returns false for non-axios errors', () => {
    expect(isDatasetPoolChangedError(new Error('plain error'))).toBe(false)
  })
})

describe('isNotFoundError', () => {
  it('returns true for a 404 error', () => {
    expect(isNotFoundError(mockApiError(404, 'Not found'))).toBe(true)
  })

  it('returns false for other status codes', () => {
    expect(isNotFoundError(mockApiError(403, 'Forbidden'))).toBe(false)
  })

  it('returns false for non-axios errors', () => {
    expect(isNotFoundError(new Error('plain error'))).toBe(false)
  })
})

const SAGA_IN_FLIGHT = 'urn:civitas:error:SAGA_IN_FLIGHT'

describe('isSagaInFlightError', () => {
  it.each([
    'Cannot write while a saga is in-flight: UNRELEASE',
    'Cannot write while a saga is in-flight: DELETE',
    'Cannot release while a saga is in-flight: CREATE',
    'Cannot unrelease while a saga is in-flight: UPDATE',
  ])('returns true for a saga rejection: %s', detail => {
    expect(isSagaInFlightError(mockApiError(409, detail, SAGA_IN_FLIGHT))).toBe(true)
  })

  it('returns false for a 409 error with a different type', () => {
    const error = mockApiError(409, 'Name conflict', 'urn:civitas:error:SOME_OTHER_ERROR')
    expect(isSagaInFlightError(error)).toBe(false)
  })

  it('returns false for a 409 error without a type field', () => {
    const error = mockApiError(409, 'Conflict')
    expect(isSagaInFlightError(error)).toBe(false)
  })

  it('returns false for non-409 status codes', () => {
    const error = mockApiError(400, 'Cannot write while a saga is in-flight: UNRELEASE', SAGA_IN_FLIGHT)
    expect(isSagaInFlightError(error)).toBe(false)
  })

  it('returns false for non-axios errors', () => {
    expect(isSagaInFlightError(new Error('plain error'))).toBe(false)
  })
})

const RESOURCE_IN_USE = 'urn:civitas:error:RESOURCE_IN_USE'
const REMOVAL_NOT_CONFIRMED = 'urn:civitas:error:REMOVAL_NOT_CONFIRMED'
const UNCONFIRMED_REMOVAL_DETAIL =
  'Removing this deletes stored data, Layers or APIs; set confirmDataLoss=true to proceed'

describe('isDataSinkLinkedByPipelineError', () => {
  it('detects a storage that a pipeline still links', () => {
    const error = mockApiError(
      409,
      'Cannot delete Data sink 00000000-0000-4000-8000-000000000001: remove it from its Pipelines first',
      RESOURCE_IN_USE,
    )
    expect(isDataSinkLinkedByPipelineError(error)).toBe(true)
  })

  it('ignores a storage that is already scheduled for deletion', () => {
    const error = mockApiError(
      409,
      'The Data storage is already scheduled for deletion at the next release',
      RESOURCE_IN_USE,
    )
    expect(isDataSinkLinkedByPipelineError(error)).toBe(false)
  })
})

describe('isTableSelectedBySinkNodeError', () => {
  it('detects a table that a sink node of a pipeline still selects', () => {
    const error = mockApiError(
      409,
      'Cannot remove table roads: a sink node selects it; remove it from its Pipelines first',
      RESOURCE_IN_USE,
    )
    expect(isTableSelectedBySinkNodeError(error)).toBe(true)
  })

  it('ignores other conflicts with a table', () => {
    const provisioned = mockApiError(
      409,
      'The table is provisioned; its name and Data structure version can no longer change. Add a new table instead',
      RESOURCE_IN_USE,
    )
    expect(isTableSelectedBySinkNodeError(provisioned)).toBe(false)
    expect(isTableSelectedBySinkNodeError(mockApiError(500, 'a sink node selects it'))).toBe(false)
  })
})

describe('isResourceInUseError', () => {
  it('returns true when a style is still referenced by layers', () => {
    const error = mockApiError(409, 'Style is referenced by one or more Layers', RESOURCE_IN_USE)
    expect(isResourceInUseError(error)).toBe(true)
  })

  it('returns true when a data sink is still referenced by layers', () => {
    const error = mockApiError(409, 'DataSink is referenced by one or more Layers', RESOURCE_IN_USE)
    expect(isResourceInUseError(error)).toBe(true)
  })

  it('returns true when a mapping is still referenced by a pipeline', () => {
    const error = mockApiError(
      409,
      'Cannot delete urn:core:platform:civitas:mapping:common:00000000-0000-4000-8000-000000000043 — still referenced by: urn:core:platform:civitas:pipeline:common:00000000-0000-4000-8000-000000000044',
      RESOURCE_IN_USE,
    )
    expect(isResourceInUseError(error)).toBe(true)
  })

  it('returns true when a data source is pinned to a data structure version', () => {
    const error = mockApiError(
      409,
      'Cannot modify DataStructureVersion because a DataSource is pinned to it.',
      RESOURCE_IN_USE,
    )
    expect(isResourceInUseError(error)).toBe(true)
  })

  it('returns false for an unconfirmed removal', () => {
    const error = mockApiError(409, UNCONFIRMED_REMOVAL_DETAIL, REMOVAL_NOT_CONFIRMED)
    expect(isResourceInUseError(error)).toBe(false)
  })

  it('returns false for a 409 error with a different type', () => {
    const error = mockApiError(409, 'Style is referenced by one or more Layers', SAGA_IN_FLIGHT)
    expect(isResourceInUseError(error)).toBe(false)
  })

  it('returns false for a 409 error without a type field', () => {
    const error = mockApiError(409, 'Style is referenced by one or more Layers')
    expect(isResourceInUseError(error)).toBe(false)
  })

  it('returns false for non-409 status codes', () => {
    const error = mockApiError(400, 'Style is referenced by one or more Layers', RESOURCE_IN_USE)
    expect(isResourceInUseError(error)).toBe(false)
  })

  it('returns false for non-axios errors', () => {
    expect(isResourceInUseError(new Error('plain error'))).toBe(false)
  })
})

describe('isRemovalNotConfirmedError', () => {
  it('returns true for a 409 unconfirmed removal', () => {
    const error = mockApiError(409, UNCONFIRMED_REMOVAL_DETAIL, REMOVAL_NOT_CONFIRMED)
    expect(isRemovalNotConfirmedError(error)).toBe(true)
  })

  it('returns false for a resource in use, even when its detail names confirmDataLoss', () => {
    const error = mockApiError(409, UNCONFIRMED_REMOVAL_DETAIL, RESOURCE_IN_USE)
    expect(isRemovalNotConfirmedError(error)).toBe(false)
  })

  it('returns false for a 409 error without a type field', () => {
    const error = mockApiError(409, UNCONFIRMED_REMOVAL_DETAIL)
    expect(isRemovalNotConfirmedError(error)).toBe(false)
  })

  it('returns false for non-409 status codes', () => {
    const error = mockApiError(400, UNCONFIRMED_REMOVAL_DETAIL, REMOVAL_NOT_CONFIRMED)
    expect(isRemovalNotConfirmedError(error)).toBe(false)
  })

  it('returns false for non-axios errors', () => {
    expect(isRemovalNotConfirmedError(new Error('plain error'))).toBe(false)
  })
})

const UNIQUE_CONSTRAINT_VIOLATION = 'urn:civitas:error:UNIQUE_CONSTRAINT_VIOLATION'
const REGISTRY_UNAVAILABLE = 'urn:civitas:error:REGISTRY_UNAVAILABLE'

describe('isUniqueConstraintViolationError', () => {
  it('returns true for a 409 unique constraint violation', () => {
    const error = mockApiError(409, 'Version 2.1.0 already exists', UNIQUE_CONSTRAINT_VIOLATION)
    expect(isUniqueConstraintViolationError(error)).toBe(true)
  })

  it.each([
    ['a 409 error with a different type', mockApiError(409, 'still referenced', RESOURCE_IN_USE)],
    ['another status', mockApiError(400, 'Version 2.1.0 already exists', UNIQUE_CONSTRAINT_VIOLATION)],
    ['an error without a response', new Error('request failed')],
  ])('returns false for %s', (_case, error) => {
    expect(isUniqueConstraintViolationError(error)).toBe(false)
  })
})

describe('isRegistryUnavailableError', () => {
  it('returns true for a 503 registry unavailable error', () => {
    const error = mockApiError(503, 'The model registry is currently unavailable', REGISTRY_UNAVAILABLE)
    expect(isRegistryUnavailableError(error)).toBe(true)
  })

  it.each([
    ['a 503 error with a different type', mockApiError(503, 'Unavailable', 'urn:civitas:error:SOME_OTHER_ERROR')],
    ['another status', mockApiError(500, 'The model registry is currently unavailable', REGISTRY_UNAVAILABLE)],
    ['an error without a response', new Error('request failed')],
  ])('returns false for %s', (_case, error) => {
    expect(isRegistryUnavailableError(error)).toBe(false)
  })
})

const MODEL_REFERENCE_NOT_AVAILABLE = 'urn:civitas:error:MODEL_REFERENCE_NOT_AVAILABLE'

describe('isModelReferenceNotAvailableError', () => {
  it('returns true for a 400 refused reference', () => {
    const error = mockApiError(400, 'MODEL_REFERENCE_NOT_AVAILABLE', MODEL_REFERENCE_NOT_AVAILABLE)
    expect(isModelReferenceNotAvailableError(error)).toBe(true)
  })

  it.each([
    ['a 400 error with a different type', mockApiError(400, 'Invalid', 'urn:civitas:error:INVALID_INPUT')],
    ['another status', mockApiError(409, 'MODEL_REFERENCE_NOT_AVAILABLE', MODEL_REFERENCE_NOT_AVAILABLE)],
    ['an error without a response', new Error('request failed')],
  ])('returns false for %s', (_case, error) => {
    expect(isModelReferenceNotAvailableError(error)).toBe(false)
  })
})

const MODEL_MISSING = 'urn:civitas:error:MODEL_MISSING'

describe('isModelMissingError', () => {
  it('returns true for a 409 missing model', () => {
    const error = mockApiError(409, 'MODEL_MISSING', MODEL_MISSING)
    expect(isModelMissingError(error)).toBe(true)
  })

  it.each([
    ['a 409 error with a different type', mockApiError(409, 'Conflict', 'urn:civitas:error:RESOURCE_IN_USE')],
    ['another status', mockApiError(400, 'MODEL_MISSING', MODEL_MISSING)],
    ['an error without a response', new Error('request failed')],
  ])('returns false for %s', (_case, error) => {
    expect(isModelMissingError(error)).toBe(false)
  })
})

const PIPELINE_CLOSURE_INVALID = 'urn:civitas:error:PIPELINE_CLOSURE_INVALID'

describe('isPipelineClosureInvalidError', () => {
  it('returns true for a 422 closure rejection', () => {
    const error = mockApiError(422, 'Pipeline closure validation failed', PIPELINE_CLOSURE_INVALID)
    expect(isPipelineClosureInvalidError(error)).toBe(true)
  })

  it('returns false for a 422 error with a different type', () => {
    const error = mockApiError(422, 'Scope violation', 'urn:civitas:error:DATASOURCE_SCOPE_VIOLATION')
    expect(isPipelineClosureInvalidError(error)).toBe(false)
  })

  it('returns false for another status carrying the same type', () => {
    const error = mockApiError(409, 'Pipeline closure validation failed', PIPELINE_CLOSURE_INVALID)
    expect(isPipelineClosureInvalidError(error)).toBe(false)
  })
})

const SINK_NODE_RELEASE_DETAIL =
  "The table 'roads' of the Geospatial Data storage uses a data structure version that is not AVAILABLE." +
  ' Complete the sink nodes and release the data structure versions before the release'

describe('isSinkNodeReleaseInvalidError', () => {
  it('returns true for a 400 sink node refusal at release', () => {
    const error = mockApiError(400, SINK_NODE_RELEASE_DETAIL, 'urn:civitas:error:INVALID_INPUT')
    expect(isSinkNodeReleaseInvalidError(error)).toBe(true)
  })

  it.each([
    [
      'another invalid input',
      mockApiError(400, 'DataSet can only be released from READY status', 'urn:civitas:error:INVALID_INPUT'),
    ],
    ['another type', mockApiError(400, SINK_NODE_RELEASE_DETAIL, 'urn:civitas:error:MODEL_ROOT_MISSING')],
    ['another status', mockApiError(409, SINK_NODE_RELEASE_DETAIL, 'urn:civitas:error:INVALID_INPUT')],
  ])('returns false for %s', (_case, error) => {
    expect(isSinkNodeReleaseInvalidError(error)).toBe(false)
  })
})

describe('isReleaseBlockedError', () => {
  it.each([
    ['a closure rejection', mockApiError(422, 'closure', PIPELINE_CLOSURE_INVALID)],
    ['a sink node refusal', mockApiError(400, SINK_NODE_RELEASE_DETAIL, 'urn:civitas:error:INVALID_INPUT')],
  ])('returns true for %s', (_case, error) => {
    expect(isReleaseBlockedError(error)).toBe(true)
  })

  it('returns false for any other error', () => {
    expect(isReleaseBlockedError(mockApiError(500, 'Boom'))).toBe(false)
  })
})

describe('unconfirmedTableNames', () => {
  const REMOVAL_NOT_CONFIRMED = 'urn:civitas:error:REMOVAL_NOT_CONFIRMED'

  it('returns the names of the tables whose data loss needs a confirmation', () => {
    const error = mockApiError(409, 'Confirm', REMOVAL_NOT_CONFIRMED, {
      removal: {
        tables: [
          { id: 't-1', name: 'roads' },
          { id: 't-2', name: 'lakes' },
        ],
      },
    })
    expect(unconfirmedTableNames(error)).toEqual(['roads', 'lakes'])
  })

  it.each([
    ['a refusal without tables', mockApiError(409, 'Confirm', REMOVAL_NOT_CONFIRMED, { removal: { tables: [] } })],
    ['a refusal without a removal', mockApiError(409, 'Confirm', REMOVAL_NOT_CONFIRMED)],
    ['another conflict', mockApiError(409, 'In use', 'urn:civitas:error:RESOURCE_IN_USE')],
    ['an error without a response', new Error('request failed')],
  ])('returns no names for %s', (_case, error) => {
    expect(unconfirmedTableNames(error)).toEqual([])
  })
})

describe('isModelRootMissingError', () => {
  it('returns true for a 400 release refusal for a model without a root', () => {
    const error = mockApiError(400, 'The model has no single root', 'urn:civitas:error:MODEL_ROOT_MISSING')
    expect(isModelRootMissingError(error)).toBe(true)
  })

  it('returns false for a 400 error with a different type', () => {
    const error = mockApiError(400, 'Invalid input', 'urn:civitas:error:INVALID_INPUT')
    expect(isModelRootMissingError(error)).toBe(false)
  })
})

describe('unreachableModelMembers', () => {
  it('returns the member names of a 400 refusal for unreachable members', () => {
    const error = mockApiError(400, 'Unreachable: Orphan', 'urn:civitas:error:MODEL_MEMBER_UNREACHABLE', {
      memberNames: ['Orphan'],
    })
    expect(unreachableModelMembers(error)).toEqual(['Orphan'])
  })

  it('returns null for a 400 error with a different type', () => {
    const error = mockApiError(400, 'No root', 'urn:civitas:error:MODEL_ROOT_MISSING')
    expect(unreachableModelMembers(error)).toBeNull()
  })
})

describe('toConnectionTestProblem', () => {
  it('returns the code and the messages of the field errors for a 400 validation error', () => {
    const error = mockApiError(400, 'Input validation failed', 'urn:civitas:error:VALIDATION_FAILED', {
      fieldErrors: [
        { field: 'connector.host', message: 'must not be blank' },
        { field: 'connector.port', message: 'must be greater than 0' },
      ],
    })
    expect(toConnectionTestProblem(error)).toEqual({
      code: 'VALIDATION_FAILED',
      details: ['Input validation failed', 'must not be blank', 'must be greater than 0'],
    })
  })

  it('returns the code and the detail for a 429 error', () => {
    const error = mockApiError(429, 'A connection test is running already', 'urn:civitas:error:TOO_MANY_REQUESTS')
    expect(toConnectionTestProblem(error)).toEqual({
      code: 'TOO_MANY_REQUESTS',
      details: ['A connection test is running already'],
    })
  })

  it('drops an empty field error message when there is no detail', () => {
    const error = mockApiError(400, undefined, 'urn:civitas:error:VALIDATION_FAILED', {
      fieldErrors: [{ field: 'connector.table', message: '' }],
    })
    expect(toConnectionTestProblem(error)).toEqual({ code: 'VALIDATION_FAILED', details: [] })
  })

  it('returns UNKNOWN for a type without a colon', () => {
    const error = mockApiError(500, 'Server error', 'INTERNAL_ERROR')
    expect(toConnectionTestProblem(error)).toEqual({ code: 'UNKNOWN', details: ['Server error'] })
  })

  it('returns UNKNOWN without details for a network error without response', () => {
    const error = new AxiosError('Network Error', AxiosError.ERR_NETWORK)
    expect(toConnectionTestProblem(error)).toEqual({ code: 'UNKNOWN', details: [] })
  })

  it('returns UNKNOWN without details for non-axios errors', () => {
    expect(toConnectionTestProblem(new Error('plain error'))).toEqual({ code: 'UNKNOWN', details: [] })
  })
})

describe('getCqlFilterApiError', () => {
  const TYPE = 'urn:civitas:error:VALIDATION_FAILED'
  const API_MESSAGE = 'CQL filter is not valid ECQL near line 1, column 15'
  const validationError = (fieldErrors: unknown) => mockApiError(400, 'Input validation failed', TYPE, { fieldErrors })

  it('returns the API message of the CQL filter field error', () => {
    const error = validationError([
      { field: 'title', message: 'x' },
      { field: 'cqlFilter', message: API_MESSAGE },
    ])

    expect(getCqlFilterApiError(error)).toBe(API_MESSAGE)
  })

  it.each([
    ['field errors without the CQL filter', validationError([{ field: 'title', message: 'x' }])],
    ['a message that is not a string', validationError([{ field: 'cqlFilter', message: 1 }])],
    ['no field errors', mockApiError(400, 'Input validation failed', TYPE)],
    [
      'another type',
      mockApiError(400, 'Failed to read request body', 'urn:civitas:error:MALFORMED_REQUEST', {
        fieldErrors: [{ field: 'cqlFilter', message: API_MESSAGE }],
      }),
    ],
    [
      'another status',
      mockApiError(409, 'Input validation failed', TYPE, {
        fieldErrors: [{ field: 'cqlFilter', message: API_MESSAGE }],
      }),
    ],
    ['an error that is not an axios error', new Error('plain error')],
  ])('returns null for %s', (_case, error) => {
    expect(getCqlFilterApiError(error)).toBeNull()
  })
})

describe('takenTableName', () => {
  const INVALID_INPUT = 'urn:civitas:error:INVALID_INPUT'
  const UNIQUE = 'urn:civitas:error:UNIQUE_CONSTRAINT_VIOLATION'

  it('gives the name that two tables of the list share', () => {
    expect(takenTableName(mockApiError(400, "Two tables of the list are named 'stations'", INVALID_INPUT))).toBe(
      'stations',
    )
  })

  it('gives the name that the dataset already has', () => {
    expect(takenTableName(mockApiError(409, "This dataset already has a table 'stations'", UNIQUE))).toBe('stations')
  })

  it('gives the name of a table scheduled for deletion', () => {
    const detail =
      "A table 'stations' of this dataset is scheduled for deletion; choose another name or release the dataset first"
    expect(takenTableName(mockApiError(409, detail, UNIQUE))).toBe('stations')
  })

  it('gives null for another error', () => {
    expect(takenTableName(mockApiError(409, 'This dataset already has a POSTGIS Data storage', UNIQUE))).toBeNull()
    expect(takenTableName(mockApiError(400, "entityType 'Feature' is a term", INVALID_INPUT))).toBeNull()
    expect(
      takenTableName(
        mockApiError(409, "This dataset already has a table 'stations'", 'urn:civitas:error:RESOURCE_IN_USE'),
      ),
    ).toBeNull()
    expect(takenTableName(new Error('boom'))).toBeNull()
  })
})
