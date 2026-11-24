import { SquarePlus } from 'lucide-react'

import { ELEMENT_COLORS } from '../../constants/attributeTypes'
import type { ElementType } from '../../types/elements'

interface AddElementIconProps {
  elementType: ElementType
}

// A plus in the colors of the element it adds.
export const AddElementIcon = (props: AddElementIconProps) => {
  const { elementType } = props
  const colors = ELEMENT_COLORS[elementType]
  return <SquarePlus className="size-5" style={{ color: colors.border, fill: colors.background }} />
}
