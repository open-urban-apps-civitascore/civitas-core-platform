'use client'

import { useTranslations } from 'next-intl'

import { NewVersionMenu } from '../tabs/NewVersionMenu'

interface NoVersionsStateProps {
  // Without it, no version can be created here and the menu is not shown.
  onStartEmptyVersion?: () => void
  isDisabled: boolean
}

export const NoVersionsState = (props: NoVersionsStateProps) => {
  const { onStartEmptyVersion, isDisabled } = props
  const t = useTranslations('datastructureEditor.activeSession.noVersions')

  return (
    <div className="flex h-full items-center justify-center bg-[#fafafa]">
      <div className="flex w-full max-w-md flex-col items-center gap-2 px-4 text-center">
        <h3 className="text-lg font-semibold text-gray-700">{t('title')}</h3>
        <p className="mb-2 text-sm text-muted-foreground">{t('description')}</p>
        {onStartEmptyVersion && <NewVersionMenu isDisabled={isDisabled} onStartEmptyVersion={onStartEmptyVersion} />}
      </div>
    </div>
  )
}
