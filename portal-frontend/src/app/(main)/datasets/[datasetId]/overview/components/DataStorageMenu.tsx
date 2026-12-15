'use client'

import { MoreVertical } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { useState } from 'react'

import { Button } from '@/components/ui/button'
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuTrigger } from '@/components/ui/dropdown-menu'
import { useDatasetPermissionsById } from '@/hooks/use-dataset-permissions'
import { useFocusReturn } from '@/hooks/use-focus-return'
import type { DataSink } from '@/types/datasinks'

import { DataStorageModal } from '../../components/data-storage/DataStorageModal'

interface DataStorageMenuProps {
  datasetId: string
  dataSink: DataSink
}

export const DataStorageMenu = (props: DataStorageMenuProps) => {
  const { datasetId, dataSink } = props
  const t = useTranslations('dataStorages.actions')
  const [isEditOpen, setIsEditOpen] = useState(false)
  const { returnFocusRef, handleCloseAutoFocus } = useFocusReturn()
  const { canReadDatastructures } = useDatasetPermissionsById(datasetId)

  return (
    <>
      <DropdownMenu>
        <DropdownMenuTrigger asChild>
          <Button
            ref={returnFocusRef}
            variant="ghost"
            size="icon"
            className="h-8 w-8"
            aria-label={t('menuLabel', { name: dataSink.name })}
          >
            <MoreVertical className="h-4 w-4" />
          </Button>
        </DropdownMenuTrigger>
        <DropdownMenuContent align="end">
          <DropdownMenuItem onSelect={() => setIsEditOpen(true)}>{t('edit')}</DropdownMenuItem>
        </DropdownMenuContent>
      </DropdownMenu>
      {isEditOpen && (
        <DataStorageModal
          datasetId={datasetId}
          dataSinkType={dataSink.dataSinkType}
          dataSink={dataSink}
          canPickDataStructures={canReadDatastructures}
          onClose={() => setIsEditOpen(false)}
          onCloseAutoFocus={handleCloseAutoFocus}
        />
      )}
    </>
  )
}
