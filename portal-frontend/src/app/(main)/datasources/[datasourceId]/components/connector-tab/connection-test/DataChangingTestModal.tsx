import { useTranslations } from 'next-intl'

import { HttpMethodBadge } from '@/components/http-method-badge/HttpMethodBadge'
import { WarningModal } from '@/components/modals/warning-modal/WarningModal'

import { DataChangingTest } from './useConnectionTest'

interface DataChangingTestModalProps {
  test: DataChangingTest | null
  onConfirm: () => void
  onCancel: () => void
}

export const DataChangingTestModal = (props: DataChangingTestModalProps) => {
  const { test, onConfirm, onCancel } = props
  const t = useTranslations('datasources.connectorTab.connectionTest')
  const tApiCalls = useTranslations('datasources.apiCallsTab')
  return (
    <WarningModal
      open={test !== null}
      title={t('dataChanging.title')}
      description={
        test && (
          <div className="flex flex-col gap-4">
            <p>{t('dataChanging.description', { method: test.method })}</p>
            <p className="flex items-center gap-3 rounded-md border p-3 text-foreground">
              <HttpMethodBadge method={test.method} />
              <span className="flex min-w-0 flex-col">
                <span className="font-medium">{test.name || tApiCalls('unnamed')}</span>
                <span className="truncate font-mono text-xs text-muted-foreground">{test.path}</span>
              </span>
            </p>
          </div>
        )
      }
      confirmButtonTitle={t('dataChanging.confirm')}
      onOpenChange={isOpen => !isOpen && onCancel()}
      onDiscard={onCancel}
      onConfirm={onConfirm}
    />
  )
}
