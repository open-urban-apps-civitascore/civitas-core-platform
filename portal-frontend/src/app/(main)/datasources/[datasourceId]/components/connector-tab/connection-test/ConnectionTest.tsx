import { ChevronDown, TriangleAlert } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { useEffect, useMemo, useState } from 'react'
import { get, UseFormReturn, useWatch } from 'react-hook-form'

import {
  useDiscardConnectionTestRuns,
  useLastConnectionTestRun,
  useTestDatasourceConnection,
} from '@/app/services/api/datasources/clientRequests'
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
import {
  hasMaskedSecret,
  isApiCallIncomplete,
  isOnlyContentTypeMissing,
  toConnectionTestInput,
} from '@/utils/connectionTest'
import { toConnectionTestProblem } from '@/utils/errors'

import { ConnectionTestStatus } from './ConnectionTestStatus'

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
  const mutation = useTestDatasourceConnection(datasourceId)
  const lastRun = useLastConnectionTestRun(datasourceId)
  const discardRuns = useDiscardConnectionTestRuns(datasourceId)
  const [passwordRequiredKey, setPasswordRequiredKey] = useState<string | null>(null)
  const [selectedApiCallIndex, setSelectedApiCallIndex] = useState(0)

  const connectorType = useWatch({ control: form.control, name: 'connectorType' })
  const configuration = useWatch({ control: form.control, name: 'configuration' })
  const apiCalls: HttpApiCallForm[] =
    connectorType === CONNECTOR_TYPES.HTTP ? (get(configuration, 'apiCalls') ?? []) : []
  const apiCallIndex = selectedApiCallIndex < apiCalls.length ? selectedApiCallIndex : 0
  const currentInput = useMemo(
    () => toConnectionTestInput({ connectorType, configuration }, apiCallIndex),
    [connectorType, configuration, apiCallIndex],
  )
  const currentKey = JSON.stringify(currentInput)
  const canTest = isConnectorComplete && currentInput !== null
  const isIncomplete = !isConnectorComplete || isApiCallIncomplete({ connectorType, configuration })
  const httpIncompleteHint =
    isConnectorComplete && isOnlyContentTypeMissing({ connectorType, configuration })
      ? 'contentTypeMissingHint'
      : 'httpIncompleteHint'
  const incompleteHint = connectorType === CONNECTOR_TYPES.HTTP ? httpIncompleteHint : 'incompleteHint'
  const isPending = lastRun?.status === 'pending'
  const lastRunVariables = lastRun?.variables
  const lastRunKey = lastRunVariables ? JSON.stringify(lastRunVariables.input) : null
  const isOutdated = !!lastRunVariables?.marker.isOutdated
  const isRunOutdated = isOutdated || lastRunKey !== currentKey
  const isPasswordRequired = passwordRequiredKey === currentKey
  const isTestCurrent = lastRunKey === currentKey && !isOutdated
  const isRunCurrent = isTestCurrent || isPasswordRequired

  useEffect(() => {
    if (lastRunKey !== null && (lastRunKey !== currentKey || isOutdated)) discardRuns()
  }, [lastRunKey, currentKey, isOutdated, isPending, discardRuns])

  if (passwordRequiredKey !== null && !isPasswordRequired) setPasswordRequiredKey(null)

  const runTest = (index = apiCallIndex) => {
    const values = form.getValues()
    const input = toConnectionTestInput(values, index)
    setSelectedApiCallIndex(index)
    if (isConnectorChanged && hasMaskedSecret(values)) {
      setPasswordRequiredKey(JSON.stringify(input))
      return
    }
    if (!input) return
    setPasswordRequiredKey(null)
    mutation.mutate({ input, marker: { isOutdated: false } })
  }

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
                disabled={!canTest || isPending}
                onClick={() => runTest()}
              >
                {isRunCurrent && !isPending ? t('testAgain') : t('button')}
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
                      disabled={!canTest || isPending}
                    >
                      <ChevronDown />
                    </Button>
                  </DropdownMenuTrigger>
                  <DropdownMenuContent align="start" className="min-w-72">
                    <DropdownMenuLabel className="text-xs font-normal text-muted-foreground">
                      {t('singleApiCall')}
                    </DropdownMenuLabel>
                    {apiCalls.map((apiCall, index) => (
                      // eslint-disable-next-line react/no-array-index-key -- API calls have no id; the index is what runTest selects by
                      <DropdownMenuItem key={index} onSelect={() => runTest(index)}>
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
                {isIncomplete ? t(incompleteHint) : t('invalidHint')}
              </span>
            )}
          </div>
          <ConnectionTestStatus
            connectorType={connectorType}
            isPending={isPending && !isRunOutdated}
            isOutdatedPending={isPending && isRunOutdated}
            isPasswordRequired={isPasswordRequired}
            result={isTestCurrent && lastRun?.status === 'success' ? lastRun.data?.data : undefined}
            problem={isTestCurrent && lastRun?.status === 'error' ? toConnectionTestProblem(lastRun.error) : undefined}
          />
        </div>
      </div>
    </div>
  )
}
