'use client'

// Imports a file or a standard structure the platform publishes, in two levels: sink, then structure.

import { useTranslations } from 'next-intl'
import { type ReactElement } from 'react'

import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuSeparator,
  DropdownMenuSub,
  DropdownMenuSubContent,
  DropdownMenuSubTrigger,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu'

import { useReadOnly } from '../../hooks/use-read-only'
import { useStandardStructureImport } from '../../hooks/use-standard-structure-import'

interface ImportMenuProps {
  // Without it, the menu offers only the standard structures.
  onImportFile?: () => void
  isDisabled?: boolean
  renderTrigger: (state: { isLoading: boolean; isDisabled: boolean }) => ReactElement
  onOpenChange?: (isOpen: boolean) => void
}

export const ImportMenu: React.FC<ImportMenuProps> = props => {
  const { onImportFile, isDisabled = false, renderTrigger, onOpenChange } = props
  const tDatastructureEditor = useTranslations('datastructureEditor')
  const t = useTranslations('datastructureEditor.loadStandard')
  const { isReadOnly } = useReadOnly()
  const { groups, isLoading, select } = useStandardStructureImport()

  return (
    <DropdownMenu modal={false} onOpenChange={onOpenChange}>
      <DropdownMenuTrigger asChild>
        {renderTrigger({ isLoading, isDisabled: isLoading || isDisabled || isReadOnly })}
      </DropdownMenuTrigger>
      <DropdownMenuContent align="end">
        {onImportFile && (
          <>
            <DropdownMenuItem className="hover:cursor-pointer" onSelect={onImportFile}>
              {tDatastructureEditor('import.fromFile')}
            </DropdownMenuItem>
            <DropdownMenuSeparator />
          </>
        )}
        <DropdownMenuSub>
          <DropdownMenuSubTrigger>{tDatastructureEditor('import.standard')}</DropdownMenuSubTrigger>
          <DropdownMenuSubContent>
            {groups.length === 0 ? (
              <DropdownMenuItem disabled>{t('empty')}</DropdownMenuItem>
            ) : (
              groups.map(group => (
                <DropdownMenuSub key={group.sink}>
                  <DropdownMenuSubTrigger>{group.sink}</DropdownMenuSubTrigger>
                  <DropdownMenuSubContent>
                    {group.structures.map(candidate => (
                      <DropdownMenuItem
                        key={candidate.key}
                        className="hover:cursor-pointer"
                        // A structure that was not published yet has no version to pin.
                        disabled={!candidate.urn}
                        onSelect={() => select(candidate)}
                      >
                        {candidate.name}
                      </DropdownMenuItem>
                    ))}
                  </DropdownMenuSubContent>
                </DropdownMenuSub>
              ))
            )}
          </DropdownMenuSubContent>
        </DropdownMenuSub>
      </DropdownMenuContent>
    </DropdownMenu>
  )
}
