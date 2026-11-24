'use client'

/**
 * ImportMenu Component
 *
 * The one way into the diagram from outside: a file, or a structure the platform publishes.
 *
 * The file is read by the caller, which owns the file input and the question whether the file
 * replaces the diagram or is added to it. A standard structure is always added; useStandardStructureImport
 * loads and merges it. Its submenu has two levels: the sinks that publish structures, and the
 * structures of the sink. Both come from the platform, so a sink that begins to publish, and a
 * structure a sink adds, appear here without a change in this file.
 *
 * It is not offered on a released version: an import writes into the diagram, and a released
 * version does not change.
 */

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
  /** Opens the file dialog. Without it the menu offers the standard structures only. */
  onImportFile?: () => void
  isDisabled?: boolean
  /** The button that opens the menu. The bottom bar and the empty canvas each show their own. */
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
