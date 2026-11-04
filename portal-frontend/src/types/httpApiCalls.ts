import { z } from 'zod'

import {
  API_CALL_SECTIONS,
  DEFAULT_OFFSET,
  DEFAULT_START_PAGE,
  EMPTY_PAGINATION,
  HTTP_BODY_METHODS,
  HTTP_METHODS,
  HTTP_PAGINATION_TYPES,
  HTTP_PARAMETER_LOCATIONS,
  MAX_HTTP_BODY_LENGTH,
  MAX_JSON_PATH_LENGTH,
  MAX_PAGE_NUMBER,
  NEXT_LINK_OPTIONS,
} from '@/const/connectors'
import type { MessageKey } from '@/i18n/messageKeys'
import type { HttpAuthenticationForm } from '@/types/connectors'

// Same rules as the backend.
const HTTP_PATH = /^\/[A-Za-z0-9._~:/-]*$/
const HTTP_HEADER_NAME = /^[!#$%&'*+.^_`|~0-9A-Za-z-]+$/
const JSON_PATH = /^\$(\.[A-Za-z_][A-Za-z0-9_-]*|\['[^'\\]+'\]|\[[0-9]+\])+$/
const LINE_BREAK = /[\r\n]/
const NON_NEGATIVE_INTEGER = /^\d+$/

const HttpPageNumberPaginationApiResponseSchema = z.object({
  type: z.literal(HTTP_PAGINATION_TYPES.PAGE_NUMBER),
  pageParameter: z.string().nullable().optional(),
  pageSizeParameter: z.string().nullable().optional(),
  pageSize: z.number().nullable().optional(),
  startPage: z.number().nullable().optional(),
  endPage: z.number().nullable().optional(),
})

const HttpLimitOffsetPaginationApiResponseSchema = z.object({
  type: z.literal(HTTP_PAGINATION_TYPES.LIMIT_OFFSET),
  offsetParameter: z.string().nullable().optional(),
  offset: z.number().nullable().optional(),
  limitParameter: z.string().nullable().optional(),
  limit: z.number().nullable().optional(),
  countPath: z.string().nullable().optional(),
})

const HttpCursorPaginationApiResponseSchema = z.object({
  type: z.literal(HTTP_PAGINATION_TYPES.CURSOR),
  cursorPath: z.string().nullable().optional(),
  cursorParameter: z.string().nullable().optional(),
  cursorIn: z.enum(HTTP_PARAMETER_LOCATIONS).nullable().optional(),
  limitParameter: z.string().nullable().optional(),
  limit: z.number().nullable().optional(),
})

const HttpNextLinkPaginationApiResponseSchema = z.object({
  type: z.literal(HTTP_PAGINATION_TYPES.NEXT_LINK),
  nextLinkPath: z.string().nullable().optional(),
  maxLinks: z.number().nullable().optional(),
})

const HttpPaginationApiResponseSchema = z
  .discriminatedUnion('type', [
    HttpPageNumberPaginationApiResponseSchema,
    HttpLimitOffsetPaginationApiResponseSchema,
    HttpCursorPaginationApiResponseSchema,
    HttpNextLinkPaginationApiResponseSchema,
  ])
  .transform(pagination => {
    switch (pagination.type) {
      case HTTP_PAGINATION_TYPES.PAGE_NUMBER: {
        const { type, pageParameter, pageSizeParameter, pageSize, startPage, endPage } = pagination
        return {
          isEnabled: true,
          type,
          pageParameter: pageParameter ?? '',
          pageSizeParameter: pageSizeParameter ?? '',
          pageSize: pageSize == null ? '' : String(pageSize),
          startPage: startPage == null ? DEFAULT_START_PAGE : String(startPage),
          endPage: endPage == null ? '' : String(endPage),
        }
      }
      case HTTP_PAGINATION_TYPES.LIMIT_OFFSET: {
        const { type, offsetParameter, offset, limitParameter, limit, countPath } = pagination
        return {
          isEnabled: true,
          type,
          offsetParameter: offsetParameter ?? '',
          offset: offset == null ? DEFAULT_OFFSET : String(offset),
          limitParameter: limitParameter ?? '',
          limit: limit == null ? '' : String(limit),
          countPath: countPath ?? '',
        }
      }
      case HTTP_PAGINATION_TYPES.NEXT_LINK: {
        const { type, nextLinkPath, maxLinks } = pagination
        return {
          isEnabled: true,
          type,
          nextLinkPath: nextLinkPath ?? '',
          maxLinks: maxLinks == null ? '' : String(maxLinks),
        }
      }
      case HTTP_PAGINATION_TYPES.CURSOR: {
        const { type, cursorPath, cursorParameter, cursorIn, limitParameter, limit } = pagination
        return {
          isEnabled: true,
          type,
          cursorPath: cursorPath ?? '',
          cursorParameter: cursorParameter ?? '',
          cursorIn: cursorIn ?? HTTP_PARAMETER_LOCATIONS.QUERY,
          limitParameter: limitParameter ?? '',
          limit: limit == null ? '' : String(limit),
        }
      }
    }
  })

const HttpParameterApiResponseSchema = z
  .object({ name: z.string().nullable().optional(), value: z.string().nullable().optional() })
  .transform(({ name, value }) => ({ name: name ?? '', value: value ?? '' }))

export const HttpApiCallApiResponseSchema = z
  .object({
    id: z.string().nullable().optional(),
    name: z.string().nullable().optional(),
    method: z.enum(HTTP_METHODS).nullable().optional(),
    path: z.string().nullable().optional(),
    queryParameters: z.array(HttpParameterApiResponseSchema).nullable().optional(),
    headers: z.array(HttpParameterApiResponseSchema).nullable().optional(),
    body: z.string().nullable().optional(),
    entriesPath: z.string().nullable().optional(),
    pagination: HttpPaginationApiResponseSchema.nullable().optional(),
    dataStructureVersionId: z.string().nullable().optional(),
  })
  .transform(
    ({ id, name, method, path, queryParameters, headers, body, entriesPath, pagination, dataStructureVersionId }) => ({
      ...(id ? { id } : {}),
      name: name ?? '',
      method: method ?? HTTP_METHODS.GET,
      path: path ?? '',
      queryParameters: queryParameters ?? [],
      headers: headers ?? [],
      body: body ?? '',
      entriesPath: entriesPath ?? '',
      pagination: pagination ?? EMPTY_PAGINATION,
      dataStructureVersionId: dataStructureVersionId ?? null,
    }),
  )
const HttpPathSchema = z
  .string()
  .trim()
  .refine(v => !v || HTTP_PATH.test(v), 'datasources.errors.invalidPath' satisfies MessageKey)

const getJsonPathError = (value: string, message: string) => {
  // Counts code points, as the backend pattern does.
  if ([...value].length > MAX_JSON_PATH_LENGTH) return 'datasources.errors.jsonPathTooLong' satisfies MessageKey
  if (!JSON_PATH.test(value)) return message
  return undefined
}

const HttpEntriesPathSchema = z
  .string()
  .trim()
  .superRefine((value, ctx) => {
    const message = value
      ? getJsonPathError(value, 'datasources.errors.invalidEntriesPath' satisfies MessageKey)
      : undefined
    if (message) ctx.addIssue({ code: 'custom', message })
  })

const HttpParameterFormSchema = z.object({ name: z.string().trim(), value: z.string() })

export type HttpParameterForm = z.infer<typeof HttpParameterFormSchema>

const requireParameterName = (parameter: HttpParameterForm, ctx: z.RefinementCtx) => {
  if (!parameter.name && parameter.value) {
    ctx.addIssue({ code: 'custom', path: ['name'], message: 'common.errors.required' satisfies MessageKey })
  }
}

const CREDENTIAL_HEADERS = new Set(['authorization', 'proxy-authorization', 'cookie'])
const CLIENT_HEADERS = new Set([
  'connection',
  'content-length',
  'expect',
  'host',
  'keep-alive',
  'proxy-connection',
  'te',
  'trailer',
  'transfer-encoding',
  'upgrade',
])

export const getHeaderNameError = (name: string, isCredentialHeaderAllowed = false) => {
  if (!HTTP_HEADER_NAME.test(name)) return 'datasources.errors.invalidHeaderName' satisfies MessageKey
  const lowerCaseName = name.toLowerCase()
  if (!isCredentialHeaderAllowed && CREDENTIAL_HEADERS.has(lowerCaseName))
    return 'datasources.errors.credentialHeader' satisfies MessageKey
  if (CLIENT_HEADERS.has(lowerCaseName)) return 'datasources.errors.clientHeader' satisfies MessageKey
  return undefined
}

const validateHeader = (header: HttpParameterForm, ctx: z.RefinementCtx) => {
  const nameError = header.name ? getHeaderNameError(header.name) : undefined
  if (nameError) {
    ctx.addIssue({ code: 'custom', path: ['name'], message: nameError })
  }
  if (LINE_BREAK.test(header.value)) {
    ctx.addIssue({
      code: 'custom',
      path: ['value'],
      message: 'datasources.errors.headerValueLineBreak' satisfies MessageKey,
    })
  }
}

const HttpPageNumberPaginationFormSchema = z.object({
  isEnabled: z.boolean(),
  type: z.literal(HTTP_PAGINATION_TYPES.PAGE_NUMBER),
  pageParameter: z.string().trim(),
  pageSizeParameter: z.string().trim(),
  pageSize: z.string().trim(),
  startPage: z.string().trim(),
  endPage: z.string().trim(),
})

export type HttpPageNumberPaginationForm = z.input<typeof HttpPageNumberPaginationFormSchema>

const HttpLimitOffsetPaginationFormSchema = z.object({
  isEnabled: z.boolean(),
  type: z.literal(HTTP_PAGINATION_TYPES.LIMIT_OFFSET),
  offsetParameter: z.string().trim(),
  offset: z.string().trim(),
  limitParameter: z.string().trim(),
  limit: z.string().trim(),
  countPath: z.string().trim(),
})

export type HttpLimitOffsetPaginationForm = z.input<typeof HttpLimitOffsetPaginationFormSchema>

const HttpCursorPaginationFormSchema = z.object({
  isEnabled: z.boolean(),
  type: z.literal(HTTP_PAGINATION_TYPES.CURSOR),
  cursorPath: z.string().trim(),
  cursorParameter: z.string().trim(),
  cursorIn: z.enum(HTTP_PARAMETER_LOCATIONS),
  limitParameter: z.string().trim(),
  limit: z.string().trim(),
})

export type HttpCursorPaginationForm = z.input<typeof HttpCursorPaginationFormSchema>

const HttpNextLinkPaginationFormSchema = z.object({
  isEnabled: z.boolean(),
  type: z.literal(HTTP_PAGINATION_TYPES.NEXT_LINK),
  nextLinkPath: z.string().trim(),
  maxLinks: z.string().trim(),
})

export type HttpNextLinkPaginationForm = z.input<typeof HttpNextLinkPaginationFormSchema>

const HttpPaginationFormSchema = z.discriminatedUnion('type', [
  HttpPageNumberPaginationFormSchema,
  HttpLimitOffsetPaginationFormSchema,
  HttpCursorPaginationFormSchema,
  HttpNextLinkPaginationFormSchema,
])

export type HttpPaginationForm = z.input<typeof HttpPaginationFormSchema>

export type HttpPaginationType = (typeof HTTP_PAGINATION_TYPES)[keyof typeof HTTP_PAGINATION_TYPES]

export type HttpParameterLocation = (typeof HTTP_PARAMETER_LOCATIONS)[keyof typeof HTTP_PARAMETER_LOCATIONS]

const PAGE_NUMBER_FIELDS = ['pageSize', 'startPage', 'endPage'] as const

const getPageNumberError = (value: string) => {
  if (!NON_NEGATIVE_INTEGER.test(value)) return 'datasources.errors.pageNumberInteger' satisfies MessageKey
  if (Number(value) > MAX_PAGE_NUMBER) return 'datasources.errors.pageNumberMax' satisfies MessageKey
  return undefined
}

const validateJsonPath = (value: string, field: string, message: string, ctx: z.RefinementCtx) => {
  const error = value ? getJsonPathError(value, message) : undefined
  if (error) {
    ctx.addIssue({ code: 'custom', path: [field], message: error })
  }
}

const validateLimit = (pagination: { limit: string }, ctx: z.RefinementCtx) => {
  const { limit } = pagination
  if (!limit) return
  if (!NON_NEGATIVE_INTEGER.test(limit) || Number(limit) === 0) {
    ctx.addIssue({ code: 'custom', path: ['limit'], message: 'datasources.errors.limitInteger' satisfies MessageKey })
  } else if (Number(limit) > MAX_PAGE_NUMBER) {
    ctx.addIssue({ code: 'custom', path: ['limit'], message: 'datasources.errors.pageNumberMax' satisfies MessageKey })
  }
}

const requireLimitPair = (pagination: { limitParameter: string; limit: string }, ctx: z.RefinementCtx) => {
  if (pagination.limitParameter && !pagination.limit) {
    ctx.addIssue({ code: 'custom', path: ['limit'], message: 'datasources.errors.limitRequired' satisfies MessageKey })
  }
  if (pagination.limit && !pagination.limitParameter) {
    ctx.addIssue({
      code: 'custom',
      path: ['limitParameter'],
      message: 'datasources.errors.limitParameterRequired' satisfies MessageKey,
    })
  }
}

const validatePageNumberPagination = (pagination: HttpPageNumberPaginationForm, ctx: z.RefinementCtx) => {
  const invalidFields = PAGE_NUMBER_FIELDS.filter(field => pagination[field] && getPageNumberError(pagination[field]))
  for (const field of invalidFields) {
    ctx.addIssue({ code: 'custom', path: [field], message: getPageNumberError(pagination[field]) })
  }
  if (!invalidFields.includes('pageSize') && pagination.pageSize && Number(pagination.pageSize) === 0) {
    ctx.addIssue({ code: 'custom', path: ['pageSize'], message: 'datasources.errors.pageSizeMin' satisfies MessageKey })
  }
  const canCompare = !invalidFields.includes('startPage') && !invalidFields.includes('endPage')
  if (canCompare && pagination.endPage && Number(pagination.endPage) < Number(pagination.startPage)) {
    ctx.addIssue({
      code: 'custom',
      path: ['endPage'],
      message: 'datasources.errors.endPageBeforeStartPage' satisfies MessageKey,
    })
  }
}

const validateLimitOffsetPagination = (pagination: HttpLimitOffsetPaginationForm, ctx: z.RefinementCtx) => {
  const offsetError = pagination.offset ? getPageNumberError(pagination.offset) : undefined
  if (offsetError) {
    ctx.addIssue({ code: 'custom', path: ['offset'], message: offsetError })
  }
  validateLimit(pagination, ctx)
  validateJsonPath(pagination.countPath, 'countPath', 'datasources.errors.invalidCountPath' satisfies MessageKey, ctx)
}

const validateCursorPagination = (pagination: HttpCursorPaginationForm, ctx: z.RefinementCtx) => {
  validateJsonPath(
    pagination.cursorPath,
    'cursorPath',
    'datasources.errors.invalidCursorPath' satisfies MessageKey,
    ctx,
  )
  validateLimit(pagination, ctx)
}

const validateNextLinkPagination = (pagination: HttpNextLinkPaginationForm, ctx: z.RefinementCtx) => {
  if (pagination.nextLinkPath && !NEXT_LINK_OPTIONS.some(option => option.value === pagination.nextLinkPath)) {
    ctx.addIssue({
      code: 'custom',
      path: ['nextLinkPath'],
      message: 'datasources.errors.nextLinkChoice' satisfies MessageKey,
    })
  }
  if (
    pagination.maxLinks &&
    (!NON_NEGATIVE_INTEGER.test(pagination.maxLinks) ||
      !Number.isInteger(Number(pagination.maxLinks)) ||
      Number(pagination.maxLinks) < 1)
  ) {
    ctx.addIssue({ code: 'custom', path: ['maxLinks'], message: 'datasources.errors.limitInteger' satisfies MessageKey })
  }
}

const validatePagination = (pagination: HttpPaginationForm, ctx: z.RefinementCtx) => {
  if (!pagination.isEnabled) return
  switch (pagination.type) {
    case HTTP_PAGINATION_TYPES.PAGE_NUMBER:
      validatePageNumberPagination(pagination, ctx)
      break
    case HTTP_PAGINATION_TYPES.LIMIT_OFFSET:
      validateLimitOffsetPagination(pagination, ctx)
      break
    case HTTP_PAGINATION_TYPES.NEXT_LINK:
      validateNextLinkPagination(pagination, ctx)
      break
    case HTTP_PAGINATION_TYPES.CURSOR:
      validateCursorPagination(pagination, ctx)
      break
  }
}

const REQUIRED_PAGE_NUMBER_FIELDS = ['pageParameter', 'pageSizeParameter', 'pageSize'] as const
const REQUIRED_LIMIT_OFFSET_FIELDS = ['offsetParameter'] as const
const REQUIRED_CURSOR_FIELDS = ['cursorPath', 'cursorParameter'] as const

export const requireFields = <K extends string>(
  values: Partial<Record<K, string>>,
  fields: readonly K[],
  ctx: z.RefinementCtx,
) => {
  for (const field of fields) {
    if (!values[field]?.trim()) {
      ctx.addIssue({ code: 'custom', path: [field], message: 'common.errors.required' satisfies MessageKey })
    }
  }
}

const requirePagination = (pagination: HttpPaginationForm, ctx: z.RefinementCtx) => {
  if (!pagination.isEnabled) return
  switch (pagination.type) {
    case HTTP_PAGINATION_TYPES.PAGE_NUMBER:
      requireFields(pagination, REQUIRED_PAGE_NUMBER_FIELDS, ctx)
      break
    case HTTP_PAGINATION_TYPES.LIMIT_OFFSET:
      requireFields(pagination, REQUIRED_LIMIT_OFFSET_FIELDS, ctx)
      requireLimitPair(pagination, ctx)
      break
    case HTTP_PAGINATION_TYPES.NEXT_LINK:
      requireFields(pagination, ['nextLinkPath'], ctx)
      break
    case HTTP_PAGINATION_TYPES.CURSOR:
      requireFields(pagination, REQUIRED_CURSOR_FIELDS, ctx)
      requireLimitPair(pagination, ctx)
      break
  }
}

type PaginationParameter = { field: string; name: string; location: HttpParameterLocation }

const getPaginationParameters = (pagination: HttpPaginationForm): PaginationParameter[] => {
  switch (pagination.type) {
    case HTTP_PAGINATION_TYPES.PAGE_NUMBER: {
      const paginationParameters: PaginationParameter[] = [
        { field: 'pageParameter', name: pagination.pageParameter, location: HTTP_PARAMETER_LOCATIONS.QUERY },
        { field: 'pageSizeParameter', name: pagination.pageSizeParameter, location: HTTP_PARAMETER_LOCATIONS.QUERY },
      ]
      return paginationParameters.filter(parameter => parameter.name)
    }
    case HTTP_PAGINATION_TYPES.LIMIT_OFFSET: {
      const paginationParameters: PaginationParameter[] = [
        { field: 'limitParameter', name: pagination.limitParameter, location: HTTP_PARAMETER_LOCATIONS.QUERY },
        { field: 'offsetParameter', name: pagination.offsetParameter, location: HTTP_PARAMETER_LOCATIONS.QUERY },
      ]
      return paginationParameters.filter(parameter => parameter.name)
    }
    case HTTP_PAGINATION_TYPES.NEXT_LINK:
      return []
    case HTTP_PAGINATION_TYPES.CURSOR: {
      const paginationParameters: PaginationParameter[] = [
        { field: 'cursorParameter', name: pagination.cursorParameter, location: pagination.cursorIn },
        { field: 'limitParameter', name: pagination.limitParameter, location: HTTP_PARAMETER_LOCATIONS.QUERY },
      ]
      return paginationParameters.filter(parameter => parameter.name)
    }
  }
}

type RequestParameter = Pick<PaginationParameter, 'name' | 'location'>

const isSameName = (a: RequestParameter, b: RequestParameter) => {
  if (a.location !== b.location) return false
  if (a.location === HTTP_PARAMETER_LOCATIONS.HEADER) return a.name.toLowerCase() === b.name.toLowerCase()
  return a.name === b.name
}

const getParameterIndexes = (
  parameters: HttpParameterForm[],
  location: HttpParameterLocation,
  paginationParameter: RequestParameter,
) =>
  parameters.flatMap((parameter, index) =>
    isSameName({ name: parameter.name, location }, paginationParameter) ? [index] : [],
  )

const PARAMETER_LISTS = [
  {
    list: 'queryParameters',
    location: HTTP_PARAMETER_LOCATIONS.QUERY,
    message: 'datasources.errors.paginationQueryDuplicate' satisfies MessageKey,
  },
  {
    list: 'headers',
    location: HTTP_PARAMETER_LOCATIONS.HEADER,
    message: 'datasources.errors.paginationHeaderDuplicate' satisfies MessageKey,
  },
] as const

const validatePaginationNames = (apiCall: HttpApiCallBaseFormOutput, ctx: z.RefinementCtx) => {
  if (!apiCall.pagination.isEnabled) return
  const paginationParameters = getPaginationParameters(apiCall.pagination)
  for (const [index, paginationParameter] of paginationParameters.entries()) {
    const addIssue = (message: string) =>
      ctx.addIssue({ code: 'custom', path: ['pagination', paginationParameter.field], message })
    const headerNameError =
      paginationParameter.location === HTTP_PARAMETER_LOCATIONS.HEADER
        ? getHeaderNameError(paginationParameter.name)
        : undefined
    if (headerNameError) {
      addIssue(headerNameError)
    }
    for (const { list, location, message } of PARAMETER_LISTS) {
      const parameterIndexes = getParameterIndexes(apiCall[list], location, paginationParameter)
      if (parameterIndexes.length) {
        addIssue(message)
      }
      for (const parameterIndex of parameterIndexes) {
        ctx.addIssue({
          code: 'custom',
          path: [list, parameterIndex, 'name'],
          message: 'datasources.errors.parameterPaginationDuplicate' satisfies MessageKey,
        })
      }
    }
    const earlierParameters = paginationParameters.slice(0, index)
    const earlierParameter = earlierParameters.find(earlier => isSameName(earlier, paginationParameter))
    if (earlierParameter) {
      addIssue('datasources.errors.paginationParameterDuplicate' satisfies MessageKey)
      ctx.addIssue({
        code: 'custom',
        path: ['pagination', earlierParameter.field],
        message: 'datasources.errors.paginationParameterDuplicate' satisfies MessageKey,
      })
    }
  }
}

const HttpApiCallBaseFormSchema = z.object({
  // Given by the server on save; a new API call has none.
  id: z.string().optional(),
  name: z.string().trim(),
  method: z.enum(HTTP_METHODS),
  path: HttpPathSchema,
  queryParameters: z.array(HttpParameterFormSchema),
  headers: z.array(HttpParameterFormSchema.superRefine(validateHeader)),
  body: z.string(),
  // JSON path to the entries; empty or absent uses the whole response.
  entriesPath: HttpEntriesPathSchema.optional(),
  pagination: HttpPaginationFormSchema.superRefine(validatePagination),
  // Null or absent uses the Data structure of the Data source.
  dataStructureVersionId: z.string().nullable().optional(),
})

type HttpApiCallBaseFormOutput = z.output<typeof HttpApiCallBaseFormSchema>

// The form keeps the body of a method without a body, but leaves it out of the request.
export const hasSentBody = (apiCall: HttpApiCallBaseFormOutput) =>
  HTTP_BODY_METHODS.includes(apiCall.method) && !!apiCall.body.trim()

const validateBodyLength = (apiCall: HttpApiCallBaseFormOutput, ctx: z.RefinementCtx) => {
  if (hasSentBody(apiCall) && apiCall.body.length > MAX_HTTP_BODY_LENGTH) {
    ctx.addIssue({ code: 'custom', path: ['body'], message: 'datasources.errors.bodyMax' satisfies MessageKey })
  }
}

const HttpApiCallFormSchema =
  HttpApiCallBaseFormSchema.superRefine(validatePaginationNames).superRefine(validateBodyLength)

export const CONTENT_TYPE_REQUIRED_MESSAGE = 'datasources.errors.contentTypeRequired' satisfies MessageKey

// With a body, a release and the connection test need exactly one Content-Type with a value; a draft does not.
const requireContentType = (apiCall: HttpApiCallBaseFormOutput, ctx: z.RefinementCtx) => {
  if (!hasSentBody(apiCall)) return
  const contentTypes = apiCall.headers.filter(header => header.name.toLowerCase() === 'content-type')
  if (contentTypes.length > 1) {
    ctx.addIssue({
      code: 'custom',
      path: ['body'],
      message: 'datasources.errors.contentTypeDuplicate' satisfies MessageKey,
    })
  } else if (!contentTypes[0]?.value.trim()) {
    ctx.addIssue({ code: 'custom', path: ['body'], message: CONTENT_TYPE_REQUIRED_MESSAGE })
  }
}

export type HttpApiCallForm = z.input<typeof HttpApiCallFormSchema>

export type HttpApiCallsForm = {
  configuration: { baseUrl: string; authentication?: HttpAuthenticationForm; apiCalls: HttpApiCallForm[] }
}

// Key: index of the API call. Value: its values when the edit view opened, null for a new API call.
export type ApiCallSnapshots = ReadonlyMap<number, HttpApiCallForm | null>

export type ApiCallSection = (typeof API_CALL_SECTIONS)[number]

// Key: index of the API call. Value: its collapsed sections.
export type CollapsedApiCallSections = ReadonlyMap<number, ReadonlySet<ApiCallSection>>

export type HttpParameterListPath =
  `configuration.apiCalls.${number}.queryParameters` | `configuration.apiCalls.${number}.headers`

export const getParameterNameCollisionPaths = (index: number) =>
  [
    `configuration.apiCalls.${index}.pagination`,
    `configuration.apiCalls.${index}.queryParameters`,
    `configuration.apiCalls.${index}.headers`,
    'configuration.authentication.name',
  ] as const

const HttpApiCallStrictFormSchema = HttpApiCallBaseFormSchema.extend({
  name: z
    .string()
    .trim()
    .min(1, 'common.errors.required' satisfies MessageKey),
  path: z
    .string()
    .trim()
    .min(1, 'common.errors.required' satisfies MessageKey)
    .pipe(HttpPathSchema),
  queryParameters: z.array(HttpParameterFormSchema.superRefine(requireParameterName)),
  headers: z.array(HttpParameterFormSchema.superRefine(validateHeader).superRefine(requireParameterName)),
  pagination: HttpPaginationFormSchema.superRefine(validatePagination).superRefine(requirePagination),
})
  .superRefine(validatePaginationNames)
  .superRefine(validateBodyLength)
  .superRefine(requireContentType)

// Pipelines show an API call by its name, so two API calls must not share one.
const requireUniqueNames = (apiCalls: { name: string }[], ctx: z.RefinementCtx) => {
  apiCalls.forEach((apiCall, index) => {
    const name = apiCall.name.trim()
    if (name && apiCalls.slice(0, index).some(earlier => earlier.name.trim() === name)) {
      ctx.addIssue({
        code: 'custom',
        path: [index, 'name'],
        message: 'datasources.errors.apiCallNameDuplicate' satisfies MessageKey,
      })
    }
  })
}

export const HttpApiCallsLooseSchema = z.array(HttpApiCallFormSchema).superRefine(requireUniqueNames)

export const HttpApiCallsStrictSchema = z
  .array(HttpApiCallStrictFormSchema)
  .min(1, 'common.errors.required' satisfies MessageKey)
  .superRefine(requireUniqueNames)
export const getApiTokenCollisionPaths = (token: RequestParameter, apiCall: z.output<typeof HttpApiCallFormSchema>) => {
  const parameterPaths = PARAMETER_LISTS.flatMap(({ list, location }) =>
    getParameterIndexes(apiCall[list], location, token).map(index => [list, index, 'name']),
  )
  const paginationParameters = apiCall.pagination.isEnabled ? getPaginationParameters(apiCall.pagination) : []
  const collidingPaginationParameters = paginationParameters.filter(parameter => isSameName(token, parameter))
  const paginationPaths = collidingPaginationParameters.map(({ field }) => ['pagination', field])
  return [...parameterPaths, ...paginationPaths]
}
