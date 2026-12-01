'use client'

import { useTranslations } from 'next-intl'
import { ReactNode } from 'react'

import { SidePanel } from '../layout/SidePanel'
import { ElementsAndReferencesSection } from './ElementsAndReferencesSection'
import { VersionInfoSection, type VersionInfoSectionProps } from './VersionInfoSection'

interface InfoPanelProps {
  versionInfoSectionProps?: VersionInfoSectionProps
  // Rendered below the version information.
  customElement?: ReactNode
  isElementsSectionInitiallyCollapsed?: boolean
  // The elements are known only once the content of the active version is loaded.
  isActiveSessionLoaded: boolean
  className?: string
}

export const InfoPanel = (props: InfoPanelProps) => {
  const {
    versionInfoSectionProps,
    customElement,
    isElementsSectionInitiallyCollapsed,
    isActiveSessionLoaded,
    className,
  } = props
  const t = useTranslations('datastructureEditor.sidePanel')

  return (
    <SidePanel side="left" collapseLabel={t('collapseInfo')} expandLabel={t('expandInfo')} className={className}>
      {/* The elements stay at the bottom of the panel. */}
      <div className="flex min-h-full flex-col">
        {versionInfoSectionProps && <VersionInfoSection {...versionInfoSectionProps} />}
        {customElement}
        {isActiveSessionLoaded && (
          <ElementsAndReferencesSection isInitiallyCollapsed={isElementsSectionInitiallyCollapsed} />
        )}
      </div>
    </SidePanel>
  )
}
