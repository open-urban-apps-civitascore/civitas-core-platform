import { Link } from 'lucide-react'
import { useTranslations } from 'next-intl'

import { HttpMethodBadge } from '@/components/http-method-badge/HttpMethodBadge'
import { Button } from '@/components/ui/button'
import { HttpMethod } from '@/types/connectors'

export interface ApiCallUsage {
  index: number
  name: string
  method: HttpMethod
  pathWithQuery: string
}

interface DatastructureUsageProps {
  // Undefined when the connector of the Data source has no API calls.
  apiCalls?: ApiCallUsage[]
  versionHref?: string
  onOpenApiCall: (index: number) => void
}

export const DatastructureUsage = (props: DatastructureUsageProps) => {
  const { apiCalls, versionHref, onOpenApiCall } = props
  const t = useTranslations('datasources.dataModel')
  const tApiCalls = useTranslations('datasources.apiCallsTab')

  return (
    // As first section of the panel, its first item keeps clear of the collapse button.
    <section
      className="flex flex-col gap-3 border-t p-4 first:border-t-0 [&:first-child>:first-child]:mr-6"
      data-testid="datastructureUsage"
    >
      {apiCalls && (
        <>
          <h3 className="flex items-center gap-2 text-sm font-semibold">
            <Link aria-hidden className="size-4 shrink-0" />
            {t('usedBy', { count: apiCalls.length })}
          </h3>
          {apiCalls.length > 0 && (
            <ul className="flex flex-col gap-2">
              {apiCalls.map(apiCall => (
                <li key={apiCall.index}>
                  <button
                    type="button"
                    className="flex w-full min-w-0 items-center gap-3 rounded-lg border px-3 py-1 text-left hover:bg-accent"
                    onClick={() => onOpenApiCall(apiCall.index)}
                  >
                    <HttpMethodBadge method={apiCall.method} />
                    <span className="flex min-w-0 flex-1 flex-col leading-tight">
                      <span className="truncate text-sm font-medium">{apiCall.name || tApiCalls('unnamed')}</span>
                      <span className="truncate font-mono text-xs text-muted-foreground">{apiCall.pathWithQuery}</span>
                    </span>
                  </button>
                </li>
              ))}
            </ul>
          )}
        </>
      )}
      {versionHref && (
        <Button type="button" variant="outline" size="sm" onClick={() => window.open(versionHref, '_blank')}>
          {t('showDataStructure')}
        </Button>
      )}
    </section>
  )
}
