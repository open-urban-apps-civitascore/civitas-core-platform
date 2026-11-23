'use client'

import { useTranslations } from 'next-intl'

import { BasicDropdownMenu } from '@/components/dropdown-menu/BasicDropdownMenu'

interface ToolbarProps {
  onImportFromDatastructure: () => void
}

export const Toolbar: React.FC<ToolbarProps> = ({ onImportFromDatastructure }) => {
  const t = useTranslations('datastructureEditor')

  return (
    <div className="flex h-12 shrink-0 items-center gap-1 px-3 bg-white border-b border-gray-200">
      <div className="flex-1" />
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
    </div>
  )
}
