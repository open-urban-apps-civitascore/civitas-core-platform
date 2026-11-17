'use client'

import { useTranslations } from 'next-intl'
import { ReactNode } from 'react'

import { BasicDropdownMenu } from '@/components/dropdown-menu/BasicDropdownMenu'
import { versionOfUrn } from '@/utils/coreUrn'

import { useActiveDiagram } from '../../hooks/use-active-diagram'

interface ToolbarProps {
  onImportFromDatastructure?: () => void
  content?: ReactNode
}

/**
 * The published structures this diagram was built from, each at the version it was loaded at. A
 * later version of a structure does not change a diagram that took an earlier one, so the version
 * is what has to be readable here.
 */
const ImportedStructures: React.FC = () => {
  const { diagram } = useActiveDiagram()
  const t = useTranslations('datastructureEditor.loadStandard')
  const imported = diagram.importedStructures ?? []
  if (imported.length === 0) return null

  return (
    <span>
      {t('pinned')}{' '}
      {imported.map(structure => (
        <span key={structure.urn} className="ml-1" title={structure.urn}>
          {structure.name} {versionOfUrn(structure.urn)}
        </span>
      ))}
    </span>
  )
}

export const Toolbar: React.FC<ToolbarProps> = ({ onImportFromDatastructure, content }) => {
  const t = useTranslations('datastructureEditor')

  return (
    <div className="flex h-12 shrink-0 items-center gap-1 px-3 bg-white border-b border-gray-200">
      {content && <div className="mr-3 min-w-0">{content}</div>}
      <div className="flex-1" />
      <div className="text-xs text-gray-500">
        <ImportedStructures />
      </div>

      {onImportFromDatastructure && (
        <div className="ml-3">
          <BasicDropdownMenu
            title={t('import.title')}
            menuItems={[
              {
                label: t('import.fromPlatform'),
                onClick: () => onImportFromDatastructure(),
              },
            ]}
          />
        </div>
      )}
    </div>
  )
}
