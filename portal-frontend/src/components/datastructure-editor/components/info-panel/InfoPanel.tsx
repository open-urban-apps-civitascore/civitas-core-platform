'use client'

import { useTranslations } from 'next-intl'

import { SidePanel } from '../layout/SidePanel'
import { VersionInfoSection, type VersionInfoSectionProps } from './VersionInfoSection'

interface InfoPanelProps {
  versionInfoSectionProps: VersionInfoSectionProps
  className?: string
}

export const InfoPanel = (props: InfoPanelProps) => {
  const { versionInfoSectionProps, className } = props
  const t = useTranslations('datastructureEditor.sidePanel')

  return (
    <SidePanel side="left" collapseLabel={t('collapseInfo')} expandLabel={t('expandInfo')} className={className}>
      <VersionInfoSection {...versionInfoSectionProps} />
    </SidePanel>
  )
}
