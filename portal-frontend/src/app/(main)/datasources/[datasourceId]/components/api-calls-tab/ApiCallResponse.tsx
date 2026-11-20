import { ChevronDown } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { ComponentProps } from 'react'

import { HttpStatusBadge } from '@/components/http-status-badge/HttpStatusBadge'
import { Collapsible, CollapsibleContent, CollapsibleTrigger } from '@/components/ui/collapsible'
import { ConnectorType } from '@/types/connectors'

import { ConnectionTestStatus } from '../connector-tab/connection-test/ConnectionTestStatus'

type TestStatus = Omit<
  ComponentProps<typeof ConnectionTestStatus>,
  'connectorType' | 'apiCall' | 'shouldShowHttpStatus'
>

interface ApiCallResponseProps {
  isOpen: boolean
  connectorType: ConnectorType
  status: TestStatus
  hasStatus: boolean
  onOpenChange: (isOpen: boolean) => void
}

export const ApiCallResponse = (props: ApiCallResponseProps) => {
  const { isOpen, connectorType, status, hasStatus, onOpenChange } = props
  const t = useTranslations('datasources.apiCallsTab')
  const httpStatus = status.result?.httpStatus
  return (
    <Collapsible open={isOpen} onOpenChange={onOpenChange} className="group/response rounded-md border px-4 py-3">
      <CollapsibleTrigger asChild>
        <button type="button" className="flex w-full items-center gap-3 text-left">
          <span className="text-sm font-semibold uppercase tracking-wide text-primary">{t('response.title')}</span>
          {httpStatus != null && <HttpStatusBadge status={httpStatus} />}
          <ChevronDown className="ml-auto size-4 group-data-[state=open]/response:rotate-180" />
        </button>
      </CollapsibleTrigger>

      <CollapsibleContent>
        {hasStatus ? (
          <ConnectionTestStatus connectorType={connectorType} shouldShowHttpStatus={false} {...status} />
        ) : (
          <p className="pt-4 text-sm text-muted-foreground">{t('response.empty')}</p>
        )}
      </CollapsibleContent>
    </Collapsible>
  )
}
