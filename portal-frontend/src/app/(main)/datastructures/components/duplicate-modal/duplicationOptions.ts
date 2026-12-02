import { DATASTRUCTURE_TYPES, type DatastructureType } from '@/types/datastructures'

interface DuplicationOptionsInput {
  canEdit: boolean
  canCreateDatastructure: boolean
  type: DatastructureType | null
}

export interface DuplicationOptions {
  isNewVersionShown: boolean
  isNewVersionDisabled: boolean
  isNewDatastructureShown: boolean
  canDuplicate: boolean
}

export const duplicationOptionsOf = (input: DuplicationOptionsInput): DuplicationOptions => {
  const { canEdit, canCreateDatastructure, type } = input
  const isStandard = type === DATASTRUCTURE_TYPES.STANDARD

  return {
    isNewVersionShown: canEdit,
    isNewVersionDisabled: isStandard,
    isNewDatastructureShown: canCreateDatastructure,
    canDuplicate: (canEdit && !isStandard) || canCreateDatastructure,
  }
}
