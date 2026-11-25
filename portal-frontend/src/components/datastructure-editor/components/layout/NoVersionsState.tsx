'use client'

import { useTranslations } from 'next-intl'

import { NewVersionMenu } from '../tabs/NewVersionMenu'

interface NoVersionsStateProps {
  // Without it, or in read-only mode, the state only informs.
  onStartEmptyVersion?: () => void
  isReadOnly: boolean
}

export const NoVersionsState = (props: NoVersionsStateProps) => {
  const { onStartEmptyVersion, isReadOnly } = props
  const t = useTranslations('datastructureEditor.activeSession.noVersions')
  const canStartVersion = !!onStartEmptyVersion && !isReadOnly

  return (
    <div className="flex h-full items-center justify-center bg-[#fafafa]" data-testid="noVersionsState">
      <div className="flex w-full max-w-md flex-col items-center gap-2 px-4 text-center">
        <h3 className="text-lg font-semibold text-gray-700">{t('title')}</h3>
        <p className="mb-2 text-sm text-muted-foreground">
          {canStartVersion ? t('description') : t('readOnlyDescription')}
        </p>
        {canStartVersion && <NewVersionMenu isDisabled={false} onStartEmptyVersion={onStartEmptyVersion} />}
      </div>
    </div>
  )
}
