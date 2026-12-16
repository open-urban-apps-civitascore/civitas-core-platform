import type { ConnectorType, ConnectorTypeKey, HttpMethod } from '@/types/connectors'
import type {
  HttpCursorPaginationForm,
  HttpLimitOffsetPaginationForm,
  HttpNextLinkPaginationForm,
  HttpPaginationForm,
  HttpPaginationType,
} from '@/types/httpApiCalls'

export const CONNECTION_TYPES = {
  ACTIVE: 'active',
  INACTIVE: 'inactive',
  STATIC: 'static',
} as const

export const CONNECTOR_TYPES = {
  MQTT: 'MQTT',
  SQL: 'SQL',
  HTTP: 'HTTP',
} as const

export const HTTP_AUTHENTICATION_TYPES = {
  NONE: 'NONE',
  BASIC: 'BASIC',
  BEARER_TOKEN: 'BEARER_TOKEN',
  API_TOKEN: 'API_TOKEN',
  OAUTH2: 'OAUTH2',
  CLIENT_CERTIFICATE: 'CLIENT_CERTIFICATE',
} as const

export const HTTP_METHODS = {
  GET: 'GET',
  POST: 'POST',
  PATCH: 'PATCH',
  PUT: 'PUT',
  DELETE: 'DELETE',
} as const

// Methods whose test run changes data at the source. POST is left out because many APIs use it for queries.
export const DATA_CHANGING_HTTP_METHODS: readonly HttpMethod[] = [
  HTTP_METHODS.PUT,
  HTTP_METHODS.PATCH,
  HTTP_METHODS.DELETE,
]

export const HTTP_BODY_METHODS: readonly HttpMethod[] = [HTTP_METHODS.POST, HTTP_METHODS.PATCH, HTTP_METHODS.PUT]

export const MAX_HTTP_BODY_LENGTH = 65536

// Suggested header names with their suggested values; credentials belong to the authentication.
export const HTTP_HEADER_SUGGESTIONS: ReadonlyMap<string, readonly string[]> = new Map([
  ['Content-Type', ['application/json', 'application/x-www-form-urlencoded', 'text/plain', 'application/xml']],
  ['Accept', ['application/json', 'application/geo+json']],
  ['Accept-Language', ['de', 'en']],
])

export const HTTP_PAGINATION_TYPES = {
  PAGE_NUMBER: 'PAGE_NUMBER',
  LIMIT_OFFSET: 'LIMIT_OFFSET',
  CURSOR: 'CURSOR',
  NEXT_LINK: 'NEXT_LINK',
} as const

export const HTTP_PARAMETER_LOCATIONS = {
  QUERY: 'QUERY',
  HEADER: 'HEADER',
} as const

export const DEFAULT_START_PAGE = '0'

export const DEFAULT_OFFSET = '0'

export const MAX_PAGE_NUMBER = 2147483647

export const MAX_JSON_PATH_LENGTH = 255

export const SECRET_PLACEHOLDER = '********'

export const EMPTY_PAGINATION: HttpPaginationForm = {
  isEnabled: false,
  type: HTTP_PAGINATION_TYPES.PAGE_NUMBER,
  pageParameter: '',
  pageSizeParameter: '',
  pageSize: '',
  startPage: DEFAULT_START_PAGE,
  endPage: '',
}

export const EMPTY_LIMIT_OFFSET_PAGINATION: HttpLimitOffsetPaginationForm = {
  isEnabled: false,
  type: HTTP_PAGINATION_TYPES.LIMIT_OFFSET,
  offsetParameter: '',
  offset: DEFAULT_OFFSET,
  limitParameter: '',
  limit: '',
  countPath: '',
}

export const EMPTY_CURSOR_PAGINATION: HttpCursorPaginationForm = {
  isEnabled: false,
  type: HTTP_PAGINATION_TYPES.CURSOR,
  cursorPath: '',
  cursorParameter: '',
  cursorIn: HTTP_PARAMETER_LOCATIONS.QUERY,
  limitParameter: '',
  limit: '',
}

export const EMPTY_NEXT_LINK_PAGINATION: HttpNextLinkPaginationForm = {
  isEnabled: false,
  type: HTTP_PAGINATION_TYPES.NEXT_LINK,
  nextLinkPath: '',
  maxLinks: '',
}

export const EMPTY_PAGINATIONS: Record<HttpPaginationType, HttpPaginationForm> = {
  [HTTP_PAGINATION_TYPES.PAGE_NUMBER]: EMPTY_PAGINATION,
  [HTTP_PAGINATION_TYPES.LIMIT_OFFSET]: EMPTY_LIMIT_OFFSET_PAGINATION,
  [HTTP_PAGINATION_TYPES.CURSOR]: EMPTY_CURSOR_PAGINATION,
  [HTTP_PAGINATION_TYPES.NEXT_LINK]: EMPTY_NEXT_LINK_PAGINATION,
}

export const API_CALL_SECTIONS = ['request', 'entries', 'dataStructure', 'pagination', 'response'] as const

export const CONNECTOR_TYPE_KEYS: Record<ConnectorType, ConnectorTypeKey> = Object.fromEntries(
  Object.entries(CONNECTOR_TYPES).map(([k, v]) => [v, k]),
) as Record<ConnectorType, ConnectorTypeKey>

export const NEXT_LINK_OPTIONS = [
  { label: 'links.next', value: '$.links.next' },
  { label: '_links.next.href', value: '$._links.next.href' },
  { label: '@odata.nextLink', value: "$['@odata.nextLink']" },
  { label: '@iot.nextLink', value: "$['@iot.nextLink']" },
]
