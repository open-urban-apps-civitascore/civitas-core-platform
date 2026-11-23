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

// The messages of the API call issues, or null when the values have stale keys.
const apiCallIssueMessages = (values: ConnectorValues): Set<string> | null => {
  try {
    const parsed = HttpApiCallsStrictSchema.safeParse(get(values.configuration, 'apiCalls') ?? [])
    return new Set(parsed.success ? [] : parsed.error.issues.map(issue => issue.message))
  } catch {
    // Zod v4: safeParse throws on stale keys
    return null
  }
}

// The backend requires an API call for HTTP, and a Content-Type with a body. Invalid values of the API calls
// are left to the invalid hint.
export const isApiCallIncomplete = (values: ConnectorValues) => {
  if (values.connectorType !== CONNECTOR_TYPES.HTTP) return false
  const messages = apiCallIssueMessages(values)
  return !messages || messages.has(REQUIRED_MESSAGE) || messages.has(CONTENT_TYPE_REQUIRED_MESSAGE)
}

// True when a missing Content-Type is the only gap in the API calls, so that the hint can name it.
export const isOnlyContentTypeMissing = (values: ConnectorValues) => {
  if (values.connectorType !== CONNECTOR_TYPES.HTTP) return false
  const messages = apiCallIssueMessages(values)
  return !!messages && messages.has(CONTENT_TYPE_REQUIRED_MESSAGE) && !messages.has(REQUIRED_MESSAGE)
}

// The backend validates the whole connector, so any incomplete API call blocks the test of every API call.
export const toConnectionTestInput = (values: ConnectorValues, apiCallIndex = 0): ConnectionTestInput | null => {
  if (isApiCallIncomplete(values)) return null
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
