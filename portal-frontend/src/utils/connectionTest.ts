import { get } from 'react-hook-form'

import { CONNECTOR_TYPES, SECRET_PLACEHOLDER } from '@/const/connectors'
import { ConnectionTestInput, ConnectionTestResult, PREVIEW_TRUNCATED_MARKER } from '@/types/connectionTest'
import { ConnectorFormToApiSchema, ConnectorType } from '@/types/connectors'
import { DatasourceFormDraft } from '@/types/datasources'
import { CONTENT_TYPE_REQUIRED_MESSAGE, HttpApiCallsStrictSchema } from '@/types/httpApiCalls'
import { getSecretPaths } from '@/utils/connectors'

type ConnectorValues = Pick<DatasourceFormDraft, 'connectorType' | 'configuration'>

const JSON_INDENT = 2

const toApiCallName = (configuration: ConnectorValues['configuration'], apiCallIndex: number) => {
  const name: unknown = get(configuration, `apiCalls.${apiCallIndex}.name`)
  return typeof name === 'string' ? name.trim() : ''
}

const REQUIRED_MESSAGE = 'common.errors.required'

// The backend requires the tested API call to be complete, with a Content-Type for a sent body.
// Invalid values are left to the invalid hint.
export const findApiCallGap = (values: ConnectorValues, apiCallIndex = 0): 'requiredField' | 'contentType' | null => {
  if (values.connectorType !== CONNECTOR_TYPES.HTTP) return null
  try {
    const apiCall: unknown = get(values.configuration, `apiCalls.${apiCallIndex}`)
    const parsed = HttpApiCallsStrictSchema.safeParse(apiCall ? [apiCall] : [])
    const messages = new Set(parsed.success ? [] : parsed.error.issues.map(issue => issue.message))
    if (messages.has(REQUIRED_MESSAGE)) return 'requiredField'
    return messages.has(CONTENT_TYPE_REQUIRED_MESSAGE) ? 'contentType' : null
  } catch {
    // Zod v4: safeParse throws on stale keys
    return 'requiredField'
  }
}

// The whole connector is parsed, so an invalid value in any API call blocks the test of every API call.
export const toConnectionTestInput = (values: ConnectorValues, apiCallIndex = 0): ConnectionTestInput | null => {
  if (findApiCallGap(values, apiCallIndex)) return null
  try {
    const parsed = ConnectorFormToApiSchema.safeParse(values)
    if (!parsed.success) return null
    if (values.connectorType !== CONNECTOR_TYPES.HTTP) return { connector: parsed.data }
    return { connector: parsed.data, apiCall: toApiCallName(values.configuration, apiCallIndex) }
  } catch {
    // Zod v4: safeParse throws on stale keys
    return null
  }
}

// Registry fields of an API call that do not change its connection test.
const REGISTRY_FIELDS = new Set(['id', 'dataStructureVersionId'])

// Identifies the values that a test result depends on: the connection and the tested API call only.
export const toTestedValuesKey = (input: ConnectionTestInput | null) => {
  if (input?.apiCall === undefined) return JSON.stringify(input)
  const { apiCalls, ...connection } = input.connector as Record<string, unknown>
  const testedApiCall = (apiCalls as Record<string, unknown>[] | undefined)?.find(
    apiCall => String(apiCall.name).trim() === input.apiCall,
  )
  const testedValues = Object.entries(testedApiCall ?? {}).filter(([field]) => !REGISTRY_FIELDS.has(field))
  return JSON.stringify({ connection, apiCall: Object.fromEntries(testedValues) })
}

export const hasMaskedSecret = (values: ConnectorValues) => {
  const { connectorType, configuration } = values
  if (!connectorType || !configuration) return false
  const secretPaths = getSecretPaths(connectorType, configuration)
  return secretPaths.some(path => get(configuration, path) === SECRET_PLACEHOLDER)
}

export const toPreviewText = (result: ConnectionTestResult, connectorType: ConnectorType): string | null => {
  const { preview } = result
  if (!preview) return null
  const hasTruncatedMarker = result.previewTruncated && preview.endsWith(PREVIEW_TRUNCATED_MARKER)
  const text = hasTruncatedMarker ? preview.slice(0, -PREVIEW_TRUNCATED_MARKER.length) : preview
  if (connectorType !== CONNECTOR_TYPES.HTTP) return text
  try {
    return JSON.stringify(JSON.parse(text), null, JSON_INDENT)
  } catch {
    return text
  }
}
