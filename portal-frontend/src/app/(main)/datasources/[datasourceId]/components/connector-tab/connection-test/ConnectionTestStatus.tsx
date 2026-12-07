import { CircleAlertIcon, CircleCheckIcon, Info } from 'lucide-react'
import { type Messages, useTranslations } from 'next-intl'
import { ReactNode } from 'react'

import { HttpMethodBadge } from '@/components/http-method-badge/HttpMethodBadge'
import { HttpStatusBadge } from '@/components/http-status-badge/HttpStatusBadge'
import { Spinner } from '@/components/ui/spinner'
import type { MessageKeysOf } from '@/i18n/messageKeys'
import { CONNECTION_TEST_REASONS, ConnectionTestProblem, ConnectionTestResult } from '@/types/connectionTest'
import { ConnectorType, HttpMethod } from '@/types/connectors'
import { toPreviewText } from '@/utils/connectionTest'

const UNKNOWN_CAUSE = 'UNKNOWN'

const PROBLEM_CODES = [
  'VALIDATION_FAILED',
  'MALFORMED_REQUEST',
  'FORBIDDEN',
  'NOT_FOUND',
  'TOO_MANY_REQUESTS',
  'EXTERNAL_SYSTEM_ERROR',
  'EXTERNAL_SYSTEM_TIMEOUT',
] as const

const toCause = <Code extends string>(code: string | null, knownCodes: readonly Code[]): Code | typeof UNKNOWN_CAUSE =>
  knownCodes.find(known => known === code) ?? UNKNOWN_CAUSE

export interface TestedApiCall {
  method: HttpMethod
  name: string
}

interface OutcomeProps {
  apiCall?: TestedApiCall
  icon: ReactNode
  label: ReactNode
  httpStatus?: number | null
  children: ReactNode
}

// With an API call, the icon separates the call from the outcome; without one, it leads the outcome.
const Outcome = (props: OutcomeProps) => {
  const { apiCall, icon, label, httpStatus, children } = props
  const tApiCalls = useTranslations('datasources.apiCallsTab')
  const statusBadge = httpStatus != null && <HttpStatusBadge status={httpStatus} />
  if (apiCall) {
    return (
      <div className="flex min-w-0 flex-col gap-2">
        <p className="flex flex-wrap items-center gap-2 font-medium">
          <HttpMethodBadge method={apiCall.method} />
          <span>{apiCall.name || tApiCalls('unnamed')}</span>
          {icon}
          {label}
          {statusBadge}
        </p>
        {children}
      </div>
    )
  }
  return (
    <div className="flex items-start gap-2">
      {icon}
      <div className="flex min-w-0 flex-1 flex-col gap-2">
        <p className="flex flex-wrap items-center gap-2 font-medium">
          {label}
          {statusBadge}
        </p>
        {children}
      </div>
    </div>
  )
}

const SUCCESS_ICON = <CircleCheckIcon className="size-5 shrink-0 fill-green-600 text-white" />
const FAILURE_ICON = <CircleAlertIcon className="size-5 shrink-0 text-destructive" />

interface ResultDetailsProps {
  result: ConnectionTestResult
  connectorType: ConnectorType
}

const ResultDetails = (props: ResultDetailsProps) => {
  const { result, connectorType } = props
  const t = useTranslations('datasources.connectorTab.connectionTest')
  const previewText = toPreviewText(result, connectorType)
  return (
    <>
      {previewText !== null && (
        <pre className="rounded-md border bg-muted p-4 font-mono text-sm whitespace-pre-wrap break-all max-h-80 overflow-auto">
          {previewText}
        </pre>
      )}
      {result.previewTruncated && <p className="text-xs text-muted-foreground">{t('previewTruncated')}</p>}
    </>
  )
}

interface FailureProps {
  cause: MessageKeysOf<Messages['datasources']['connectorTab']['connectionTest']['causes']>
  details: string[]
  apiCall?: TestedApiCall
  httpStatus?: number | null
}

const Failure = (props: FailureProps) => {
  const { cause, details, apiCall, httpStatus } = props
  const t = useTranslations('datasources.connectorTab.connectionTest')
  return (
    <Outcome
      apiCall={apiCall}
      icon={FAILURE_ICON}
      label={<span className="text-destructive">{t('failure')}</span>}
      httpStatus={httpStatus}
    >
      <div className="text-destructive">
        <p>
          {t('cause')} {t(`causes.${cause}`)}
        </p>
        {details.length > 0 && (
          <p>
            {t('details')} {details.join(' ')}
          </p>
        )}
      </div>
    </Outcome>
  )
}

interface ConnectionTestStatusProps {
  connectorType: ConnectorType
  // The API call that the test ran, shown before the outcome.
  apiCall?: TestedApiCall
  // False where the surrounding view shows the HTTP status already.
  shouldShowHttpStatus?: boolean
  isPending: boolean
  isOutdatedPending: boolean
  isPasswordRequired: boolean
  result?: ConnectionTestResult
  problem?: ConnectionTestProblem
}

export const ConnectionTestStatus = (props: ConnectionTestStatusProps) => {
  const {
    connectorType,
    apiCall,
    shouldShowHttpStatus = true,
    isPending,
    isOutdatedPending,
    isPasswordRequired,
    result,
    problem,
  } = props
  const t = useTranslations('datasources.connectorTab.connectionTest')
  const httpStatus = shouldShowHttpStatus ? result?.httpStatus : null

  if (isPending || isOutdatedPending) {
    return (
      <div role="status" className="mt-4 flex items-center gap-2 text-sm">
        <Spinner className="size-6" aria-hidden />
        <span>{isOutdatedPending ? t('outdatedPending') : t('connecting')}</span>
      </div>
    )
  }

  if (isPasswordRequired) {
    return (
      <div className="mt-4 flex items-center gap-2 text-sm">
        <Info className="size-4 shrink-0" />
        <span>{t('reenterSecrets')}</span>
      </div>
    )
  }

  if (result?.success) {
    return (
      <div className="mt-4 text-sm">
        <Outcome apiCall={apiCall} icon={SUCCESS_ICON} label={t('success')} httpStatus={httpStatus}>
          <ResultDetails result={result} connectorType={connectorType} />
        </Outcome>
      </div>
    )
  }

  if (result) {
    return (
      <div className="mt-4 text-sm">
        <Failure
          cause={toCause(result.reason, CONNECTION_TEST_REASONS)}
          details={result.message ? [result.message] : []}
          apiCall={apiCall}
          httpStatus={httpStatus}
        />
      </div>
    )
  }

  if (problem) {
    return (
      <div className="mt-4 text-sm">
        <Failure cause={toCause(problem.code, PROBLEM_CODES)} details={problem.details} apiCall={apiCall} />
      </div>
    )
  }

  return null
}
