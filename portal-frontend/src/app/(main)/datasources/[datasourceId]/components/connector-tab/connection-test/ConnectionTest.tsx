import { ChevronDown, TriangleAlert } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { useState } from 'react'
import { get, UseFormReturn, useWatch } from 'react-hook-form'

import { HttpMethodBadge } from '@/components/http-method-badge/HttpMethodBadge'
import { Button } from '@/components/ui/button'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu'
import { CONNECTOR_TYPES, DATA_CHANGING_HTTP_METHODS } from '@/const/connectors'
import { useIsMobile } from '@/hooks/use-mobile'
import { cn } from '@/lib/utils'
import { DatasourceFormDraft } from '@/types/datasources'
import { HttpApiCallForm } from '@/types/httpApiCalls'

import { ConnectionTestStatus } from './ConnectionTestStatus'
import { DataChangingTestModal } from './DataChangingTestModal'
import { useConnectionTest } from './useConnectionTest'

// The API call chosen in the menu: a saved one by its id, a new one by its position.
interface ApiCallChoice {
  id?: string
  index: number
}

// A change to the list keeps a saved API call by its id; a gone id falls back to the first API call.
const indexOfChoice = (apiCalls: HttpApiCallForm[], choice: ApiCallChoice) => {
  if (!choice.id) return choice.index
  return Math.max(
    apiCalls.findIndex(apiCall => apiCall.id === choice.id),
    0,
  )
}

interface ConnectionTestProps {
  form: UseFormReturn<DatasourceFormDraft>
  datasourceId: string
  isConnectorComplete: boolean
  isConnectorChanged: boolean
}

export const ConnectionTest = (props: ConnectionTestProps) => {
  const { form, datasourceId, isConnectorComplete, isConnectorChanged } = props
  const t = useTranslations('datasources.connectorTab.connectionTest')
  const tApiCalls = useTranslations('datasources.apiCallsTab')
  const isMobile = useIsMobile()
  const [choice, setChoice] = useState<ApiCallChoice>({ index: 0 })
  const configuration = useWatch({ control: form.control, name: 'configuration' })
  const formApiCalls: HttpApiCallForm[] = get(configuration, 'apiCalls') ?? []
  const test = useConnectionTest({
    form,
    datasourceId,
    apiCallIndex: indexOfChoice(formApiCalls, choice),
    isConnectorComplete,
    isConnectorChanged,
    onRun: index => setChoice({ id: formApiCalls[index]?.id || undefined, index }),
  })
  const { connectorType, apiCalls, apiCallIndex, canTest, isRunning } = test
  const testedApiCall = apiCalls[apiCallIndex]
  const httpIncompleteHint = test.isContentTypeMissing ? 'contentTypeMissingHint' : 'httpIncompleteHint'
  const incompleteHint = connectorType === CONNECTOR_TYPES.HTTP ? httpIncompleteHint : 'incompleteHint'

  if (!connectorType) return null

  return (
    <div className="border-t mt-3 pt-6">
      <div className={cn(isMobile ? 'grid gap-4' : 'grid grid-cols-[minmax(0,270px)_minmax(0,1fr)]')}>
        <span className="flex h-9 items-center self-start text-sm leading-none font-medium">{t('title')}</span>
        <div>
          <div className="flex flex-wrap items-center gap-4">
            <div className="flex">
              <Button
                type="button"
                variant="secondary"
                className={cn(apiCalls.length > 0 && 'rounded-r-none')}
                disabled={!canTest || isRunning}
                onClick={() => test.start()}
              >
                {test.isRunCurrent && !isRunning ? t('testAgain') : t('button')}
              </Button>
              {apiCalls.length > 0 && (
                <DropdownMenu modal={false}>
                  <DropdownMenuTrigger asChild>
                    <Button
                      type="button"
                      variant="secondary"
                      size="icon"
                      aria-label={t('apiCallMenu')}
                      className="rounded-l-none border-l"
                      disabled={!isConnectorComplete || isRunning}
                    >
                      <ChevronDown />
                    </Button>
                  </DropdownMenuTrigger>
                  <DropdownMenuContent align="start" className="min-w-72">
                    <DropdownMenuLabel className="text-xs font-normal text-muted-foreground">
                      {t('singleApiCall')}
                    </DropdownMenuLabel>
                    {apiCalls.map((apiCall, index) => (
                      <DropdownMenuItem
                        // eslint-disable-next-line react/no-array-index-key -- a new API call has no id yet; the test selects by index
                        key={index}
                        disabled={!test.canTestAt(index)}
                        onSelect={() => test.start(index)}
                      >
                        <HttpMethodBadge method={apiCall.method} />
                        <span className="flex-1">{apiCall.name || tApiCalls('unnamed')}</span>
                        {DATA_CHANGING_HTTP_METHODS.includes(apiCall.method) && (
                          <span className="flex items-center gap-1 text-xs text-destructive">
                            <TriangleAlert className="size-3" />
                            {t('changesData')}
                          </span>
                        )}
                      </DropdownMenuItem>
                    ))}
                  </DropdownMenuContent>
                </DropdownMenu>
              )}
            </div>
            {!canTest && (
              <span className="text-sm text-muted-foreground">
                {test.isIncomplete ? t(incompleteHint) : t('invalidHint')}
              </span>
            )}
          </div>
          <ConnectionTestStatus
            connectorType={connectorType}
            apiCall={testedApiCall && { method: testedApiCall.method, name: testedApiCall.name }}
            {...test.status}
          />
        </div>
      </div>
      <DataChangingTestModal test={test.dataChangingTest} onConfirm={test.confirm} onCancel={test.cancel} />
    </div>
  )
}
