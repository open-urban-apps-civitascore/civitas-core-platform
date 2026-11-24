import { useEffect, useMemo, useState } from 'react'
import { get, UseFormReturn, useWatch } from 'react-hook-form'

import {
  useDiscardConnectionTestRuns,
  useLastConnectionTestRun,
  useTestDatasourceConnection,
} from '@/app/services/api/datasources/clientRequests'
import { CONNECTOR_TYPES, DATA_CHANGING_HTTP_METHODS } from '@/const/connectors'
import { HttpMethod } from '@/types/connectors'
import { DatasourceFormDraft } from '@/types/datasources'
import { HttpApiCallForm } from '@/types/httpApiCalls'
import { findApiCallGap, hasMaskedSecret, toConnectionTestInput, toTestedValuesKey } from '@/utils/connectionTest'
import { toConnectionTestProblem } from '@/utils/errors'

export interface DataChangingTest {
  index: number
  method: HttpMethod
  name: string
  path: string
}

interface UseConnectionTestProps {
  form: UseFormReturn<DatasourceFormDraft>
  datasourceId: string
  // Index of the API call whose last run the hook shows; ignored for a connector without API calls.
  apiCallIndex: number
  isConnectorComplete: boolean
  isConnectorChanged: boolean
  // Called with the index of each API call whose test starts.
  onRun?: (apiCallIndex: number) => void
}

/**
 * Runs the connection test of one API call, or of a connector without API calls, and returns its last current run.
 * An API call that can change data in the source waits for a confirmation first.
 */
export const useConnectionTest = (props: UseConnectionTestProps) => {
  const { form, datasourceId, isConnectorComplete, isConnectorChanged, onRun } = props
  const mutation = useTestDatasourceConnection(datasourceId)
  const [passwordRequiredKey, setPasswordRequiredKey] = useState<string | null>(null)
  const [dataChangingTest, setDataChangingTest] = useState<DataChangingTest | null>(null)

  const connectorType = useWatch({ control: form.control, name: 'connectorType' })
  const configuration = useWatch({ control: form.control, name: 'configuration' })
  const apiCalls: HttpApiCallForm[] =
    connectorType === CONNECTOR_TYPES.HTTP ? (get(configuration, 'apiCalls') ?? []) : []
  // An index that is gone falls back to the first API call.
  const apiCallIndex = props.apiCallIndex < apiCalls.length ? props.apiCallIndex : 0
  const values = { connectorType, configuration }
  const apiCallGap = findApiCallGap(values, apiCallIndex)
  const apiCallName = apiCalls[apiCallIndex]?.name.trim()
  // The backend tests the first API call of a name, so a name that two API calls share cannot be tested.
  const hasSharedName = (index: number) =>
    apiCalls.filter(apiCall => apiCall.name.trim() === apiCalls[index]?.name.trim()).length > 1
  const currentInput = useMemo(
    () => toConnectionTestInput({ connectorType, configuration }, apiCallIndex),
    [connectorType, configuration, apiCallIndex],
  )
  const currentKey = toTestedValuesKey(currentInput)

  const lastRun = useLastConnectionTestRun(datasourceId, apiCallName)
  const discardRuns = useDiscardConnectionTestRuns(datasourceId)
  const isRunning = lastRun?.status === 'pending'
  const lastRunVariables = lastRun?.variables
  const lastRunKey = lastRunVariables ? toTestedValuesKey(lastRunVariables.input) : null
  const isOutdated = !!lastRunVariables?.marker.isOutdated
  const isRunOutdated = isOutdated || lastRunKey !== currentKey
  const isPasswordRequired = passwordRequiredKey === currentKey
  const isTestCurrent = lastRunKey === currentKey && !isOutdated

  // isRunning re-runs the effect when a discarded run settles, so that the cache can remove it.
  useEffect(() => {
    if (lastRunKey !== null && (lastRunKey !== currentKey || isOutdated)) discardRuns(apiCallName)
  }, [lastRunKey, currentKey, isOutdated, isRunning, apiCallName, discardRuns])

  if (passwordRequiredKey !== null && !isPasswordRequired) setPasswordRequiredKey(null)

  const run = (index: number) => {
    const formValues = form.getValues()
    const input = toConnectionTestInput(formValues, index)
    onRun?.(index)
    if (isConnectorChanged && hasMaskedSecret(formValues)) {
      setPasswordRequiredKey(toTestedValuesKey(input))
      return
    }
    if (!input) return
    setPasswordRequiredKey(null)
    mutation.mutate({ input, marker: { isOutdated: false } })
  }

  const start = (index = apiCallIndex) => {
    const apiCall: HttpApiCallForm | undefined = apiCalls[index]
    if (apiCall && DATA_CHANGING_HTTP_METHODS.includes(apiCall.method)) {
      setDataChangingTest({ index, method: apiCall.method, name: apiCall.name, path: apiCall.path })
      return
    }
    run(index)
  }

  const confirm = () => {
    if (dataChangingTest) run(dataChangingTest.index)
    setDataChangingTest(null)
  }

  const status = {
    isPending: isRunning && !isRunOutdated,
    isOutdatedPending: isRunning && isRunOutdated,
    isPasswordRequired,
    result: isTestCurrent && lastRun?.status === 'success' ? lastRun.data?.data : undefined,
    problem: isTestCurrent && lastRun?.status === 'error' ? toConnectionTestProblem(lastRun.error) : undefined,
  }
  const canTestAt = (index: number) =>
    isConnectorComplete && !hasSharedName(index) && toConnectionTestInput(values, index) !== null

  return {
    connectorType,
    apiCalls,
    apiCallIndex,
    canTest: isConnectorComplete && currentInput !== null && !hasSharedName(apiCallIndex),
    canTestAt,
    isIncomplete: !isConnectorComplete || apiCallGap !== null,
    // True when a missing Content-Type is the only gap, so that the hint can name it.
    isContentTypeMissing: isConnectorComplete && apiCallGap === 'contentType',
    isRunning,
    isRunCurrent: isTestCurrent || isPasswordRequired,
    // True when ConnectionTestStatus has something to show.
    hasStatus: isRunning || isPasswordRequired || !!status.result || !!status.problem,
    status,
    start,
    confirm,
    cancel: () => setDataChangingTest(null),
    dataChangingTest,
  }
}
