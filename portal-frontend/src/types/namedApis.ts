import { z } from 'zod'

import { LayersFormSchema } from './layers'
import { StyleFormSchema } from './styles'

export const SLUG_MAX_LENGTH = 32
export const NAMED_API_DESCRIPTION_MAX_LENGTH = 150

// Mirrors backend NamedApiInputDTO @Pattern: lowercase alphanumeric, internal hyphens only,
// no leading/trailing dash. Single-character slugs allowed.
export const SLUG_PATTERN = /^[a-z0-9]([a-z0-9-]*[a-z0-9])?$/

// Slugs that would collide with reserved platform path segments (e.g. the management endpoint
// /datasets/{id}/apis and the /v1 data-plane prefix). Mirrors the backend blocklist —
// NamedApiAllowedSlugValidator.RESERVED — which is the authoritative source; keep the two in sync.
export const RESERVED_SLUGS = ['apis', 'api', 'v1', 'admin'] as const

// Public data-plane path prefix for a dataset's named APIs. The gateway serves them at
// /v1/datasets/{datasetId}/{slug} (issue #1368). Single source of truth so the scheme
// can't drift across the UI (URL preview, copy-to-clipboard); the caller appends the slug.
export const namedApiPathPrefix = (datasetId: string) => `/v1/datasets/${datasetId}/`

// Standard values mirror the backend enum names. UI labels are handled via translations.
export const API_STANDARDS = {
  OWS: 'OWS',
  STA: 'STA',
  NGSI_LD: 'NGSI_LD',
  CUSTOM: 'CUSTOM',
} as const

export type ApiStandard = (typeof API_STANDARDS)[keyof typeof API_STANDARDS]

export const API_TYPE_QUERY = {
  SENSORTHINGS: 'sensorthings',
  OWS: 'ows',
  NGSI_LD: 'ngsi-ld',
} as const

export type ApiTypeQuery = (typeof API_TYPE_QUERY)[keyof typeof API_TYPE_QUERY]

export const isApiTypeQuery = (value: unknown): value is ApiTypeQuery =>
  value === API_TYPE_QUERY.SENSORTHINGS || value === API_TYPE_QUERY.OWS || value === API_TYPE_QUERY.NGSI_LD

// FE-hardcoded for now. Follow-up: derive from dataset's data-flow state.
export const PERSISTENCE_OPTIONS = {
  FROST: { value: 'frost', label: 'FROST Server' },
  POSTGIS: { value: 'postgis', label: 'PostGIS Geo Persistence' },
  NGSI_LD: { value: 'ngsi-ld', label: 'NGSI-LD Context Broker' },
} as const

export const DEFAULTS_BY_TYPE: Record<
  ApiTypeQuery,
  {
    standard: ApiStandard
    defaultSlug: string
    persistenceValue: string
    persistenceLabel: string
  }
> = {
  [API_TYPE_QUERY.SENSORTHINGS]: {
    standard: API_STANDARDS.STA,
    defaultSlug: 'sta',
    persistenceValue: PERSISTENCE_OPTIONS.FROST.value,
    persistenceLabel: PERSISTENCE_OPTIONS.FROST.label,
  },
  [API_TYPE_QUERY.OWS]: {
    standard: API_STANDARDS.OWS,
    defaultSlug: 'ows',
    persistenceValue: PERSISTENCE_OPTIONS.POSTGIS.value,
    persistenceLabel: PERSISTENCE_OPTIONS.POSTGIS.label,
  },
  [API_TYPE_QUERY.NGSI_LD]: {
    standard: API_STANDARDS.NGSI_LD,
    defaultSlug: 'ngsi-ld',
    persistenceValue: PERSISTENCE_OPTIONS.NGSI_LD.value,
    persistenceLabel: PERSISTENCE_OPTIONS.NGSI_LD.label,
  },
}

/** Link relation of the JSON-LD @context of an NGSI-LD entity type (NamedApiOutputDTO.links). */
export const NGSI_LD_CONTEXT_LINK_REL = 'ngsi-ld-context'

export const NamedApiLinkSchema = z.object({
  rel: z.string(),
  href: z.string(),
  title: z.string().optional(),
})

export type NamedApiLink = z.infer<typeof NamedApiLinkSchema>

export const NamedApiSchema = z.object({
  id: z.string().optional(),
  name: z.string(),
  slug: z.string(),
  standard: z.enum([API_STANDARDS.OWS, API_STANDARDS.STA, API_STANDARDS.NGSI_LD, API_STANDARDS.CUSTOM]),
  version: z.string().optional(),
  description: z.string().optional(),
  previewUrl: z.string().optional(),
  /** "Enable subscriptions" (AC-55, AC-56). Only an NGSI_LD API can have it on. */
  subscriptionsEnabled: z.boolean().optional(),
  /** "Enable data writes" (AC-50, AC-51). Only an NGSI_LD API can have it on. */
  writesEnabled: z.boolean().optional(),
  /**
   * The URL patterns that client subscriptions through this API can notify (R-49). Only an NGSI_LD
   * API can have entries. Empty means that no subscription is possible.
   */
  notificationAllowlist: z.array(z.string()).optional(),
  /** Computed by the backend; for NGSI_LD the @context URL of each entity type, else empty. */
  links: z.array(NamedApiLinkSchema).optional(),
})

export type NamedApi = z.infer<typeof NamedApiSchema>

export const NamedApiPayloadSchema = z.object({
  name: z.string(),
  slug: z.string(),
  standard: z.enum([API_STANDARDS.OWS, API_STANDARDS.STA, API_STANDARDS.NGSI_LD, API_STANDARDS.CUSTOM]),
  version: z.string().optional(),
  description: z.string().optional(),
  /** Absent means off. The backend rejects true for a standard other than NGSI_LD. */
  subscriptionsEnabled: z.boolean().optional(),
  /** Absent means off. The backend rejects true for a standard other than NGSI_LD. */
  writesEnabled: z.boolean().optional(),
  /** Absent means empty. The backend rejects entries for a standard other than NGSI_LD. */
  notificationAllowlist: z.array(z.string()).optional(),
})

export type NamedApiPayload = z.infer<typeof NamedApiPayloadSchema>

/**
 * The input form of a named API that the user does not change. A PATCH replaces the full list of
 * named APIs, so each field must stay, also "Enable subscriptions", "Enable data writes" and the
 * notification allowlist.
 */
export const toNamedApiPayload = (api: NamedApi): NamedApiPayload => ({
  name: api.name,
  slug: api.slug,
  standard: api.standard,
  version: api.version,
  description: api.description,
  subscriptionsEnabled: api.subscriptionsEnabled,
  writesEnabled: api.writesEnabled,
  notificationAllowlist: api.notificationAllowlist,
})

interface BuildSchemaArgs {
  existingSlugs: string[]
}

export const NamedApiBaseInfoFormSchema = ({ existingSlugs }: BuildSchemaArgs) => {
  const normalizedExisting = existingSlugs.map(s => s.toLowerCase())
  return z.object({
    name: z.string().trim().min(1, 'datasets.overview.completion.apis.config.errors.name.required'),
    slug: z
      .string()
      .min(1, 'datasets.overview.completion.apis.config.errors.slug.required')
      .max(SLUG_MAX_LENGTH, 'datasets.overview.completion.apis.config.errors.slug.tooLong')
      .regex(SLUG_PATTERN, 'datasets.overview.completion.apis.config.errors.slug.invalidFormat')
      .refine(
        s => !RESERVED_SLUGS.includes(s as (typeof RESERVED_SLUGS)[number]),
        'datasets.overview.completion.apis.config.errors.slug.reserved',
      )
      .refine(
        s => !normalizedExisting.includes(s.toLowerCase()),
        'datasets.overview.completion.apis.config.errors.slug.notUnique',
      ),
    description: z
      .string()
      .trim()
      .max(NAMED_API_DESCRIPTION_MAX_LENGTH, 'datasets.overview.completion.apis.config.errors.description.tooLong')
      .optional()
      .or(z.literal('')),
    persistence: z.string().min(1, 'datasets.overview.completion.apis.config.errors.persistence.required'),
  })
}

// ============================================================================
// Types for Sta-Api
// ============================================================================

export const StaApiFormSchema = ({ existingSlugs }: BuildSchemaArgs) =>
  z.object({
    type: z.literal(API_TYPE_QUERY.SENSORTHINGS),
    baseInfo: NamedApiBaseInfoFormSchema({ existingSlugs }),
  })

export type StaApiFormData = z.input<ReturnType<typeof StaApiFormSchema>>

// ============================================================================
// Types for NGSI-LD-API
// ============================================================================

export const NgsiLdApiFormSchema = ({ existingSlugs }: BuildSchemaArgs) =>
  z.object({
    type: z.literal(API_TYPE_QUERY.NGSI_LD),
    baseInfo: NamedApiBaseInfoFormSchema({ existingSlugs }),
    subscriptionsEnabled: z.boolean(),
    writesEnabled: z.boolean(),
    notificationAllowlist: z.array(z.string()),
  })

export type NgsiLdApiFormData = z.input<ReturnType<typeof NgsiLdApiFormSchema>>

// ============================================================================
// Types for OWS-API
// ============================================================================

export const OwsApiFormSchema = ({ existingSlugs }: BuildSchemaArgs) =>
  z.object({
    type: z.literal(API_TYPE_QUERY.OWS),
    baseInfo: NamedApiBaseInfoFormSchema({ existingSlugs }),
    layers: LayersFormSchema,
    styles: z.array(StyleFormSchema),
  })

export type OwsApiFormData = z.infer<ReturnType<typeof OwsApiFormSchema>>
