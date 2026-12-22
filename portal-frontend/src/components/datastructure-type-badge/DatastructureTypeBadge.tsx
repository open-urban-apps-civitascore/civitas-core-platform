import { useTranslations } from 'next-intl'

import { Badge } from '@/components/ui/badge'
import { DatastructureType } from '@/types/datastructures'

interface DatastructureTypeBadgeProps {
  type: DatastructureType
}

export const DatastructureTypeBadge = (props: DatastructureTypeBadgeProps) => {
  const { type } = props
  const t = useTranslations('datastructures')

  return (
    <Badge data-testid="datastructureTypeBadge" variant="outline">
      {t(`type.${type}`)}
    </Badge>
  )
}
