'use client'

import { ChevronDown, Database } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { RefObject, useEffect, useRef, useState } from 'react'

import { MenuItemWithSubtitle } from '@/components/menu-item-with-subtitle/MenuItemWithSubtitle'
import { Button } from '@/components/ui/button'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuLabel,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu'
import { useDatasetPermissionsById } from '@/hooks/use-dataset-permissions'
import { usePlatformFeatures } from '@/hooks/use-platform-features'
import { cn } from '@/lib/utils'
import { DataSink, DATASINK_TYPES, DataSinkType } from '@/types/datasinks'
import { creatableDataSinkTypes } from '@/utils/dataStorages'

import { DataStorageModal } from './DataStorageModal'

interface CreateDataStorageMenuProps {
  datasetId: string
  dataSinks: DataSink[]
  /** Gets the focus when the button disappears because no type is left. */
  fallbackFocusRef?: RefObject<HTMLElement | null>
  onCreated?: (dataSink: DataSink) => void
  /** `palette` spans the full width and opens the menu to the right. */
  variant: 'header' | 'palette'
}

export const CreateDataStorageMenu = (props: CreateDataStorageMenuProps) => {
  const { datasetId, dataSinks, fallbackFocusRef, onCreated, variant } = props
  const isPalette = variant === 'palette'
  const t = useTranslations('dataStorages')
  const { isNgsiLdEnabled } = usePlatformFeatures()
  const { canReadDatastructures } = useDatasetPermissionsById(datasetId)
  const [selectedType, setSelectedType] = useState<DataSinkType | null>(null)
  const triggerRef = useRef<HTMLButtonElement>(null)

  // Geospatial and NGSI-LD storages need the right to read Data structures.
  const offeredTypes: DataSinkType[] = [
    DATASINK_TYPES.FROST,
    ...(canReadDatastructures ? [DATASINK_TYPES.POSTGIS] : []),
    ...(canReadDatastructures && isNgsiLdEnabled ? [DATASINK_TYPES.NGSI_LD] : []),
  ]
  const types = creatableDataSinkTypes(dataSinks, offeredTypes)
  const hasTypes = types.length > 0

  const hadTypesRef = useRef(hasTypes)
  useEffect(() => {
    const isFocusLost = document.activeElement === document.body
    if (hadTypesRef.current && !hasTypes && isFocusLost) fallbackFocusRef?.current?.focus()
    hadTypesRef.current = hasTypes
  }, [hasTypes, fallbackFocusRef])

  const handleModalCloseAutoFocus = (event: Event) => {
    if (triggerRef.current) return
    event.preventDefault()
    fallbackFocusRef?.current?.focus()
  }

  return (
    <>
      {hasTypes && (
        <DropdownMenu>
          <DropdownMenuTrigger asChild ref={triggerRef}>
            <Button
              variant="outline"
              data-testid="createDataStorageButton"
              className={cn(isPalette && 'w-full justify-between')}
            >
              {t('createButton')}
              <ChevronDown className="ml-2 h-4 w-4" />
            </Button>
          </DropdownMenuTrigger>
          <DropdownMenuContent align={isPalette ? 'start' : 'end'} side={isPalette ? 'right' : 'bottom'}>
            <DropdownMenuLabel className="text-xs font-normal text-muted-foreground">
              {t('selectType')}
            </DropdownMenuLabel>
            {types.map(type => (
              <MenuItemWithSubtitle
                key={type}
                icon={Database}
                title={t(`types.${type}`)}
                subtitle={t(`typeSubtitles.${type}`)}
                onSelect={() => setSelectedType(type)}
              />
            ))}
          </DropdownMenuContent>
        </DropdownMenu>
      )}
      {selectedType && (
        <DataStorageModal
          datasetId={datasetId}
          dataSinkType={selectedType}
          onClose={() => setSelectedType(null)}
          onCloseAutoFocus={handleModalCloseAutoFocus}
          onCreated={onCreated}
        />
      )}
    </>
  )
}
