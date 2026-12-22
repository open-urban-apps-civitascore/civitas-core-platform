import { describe, expect, it } from 'vitest'

import { DATASTRUCTURE_TYPES } from '@/types/datastructures'

import { duplicationOptionsOf } from './duplicationOptions'

describe('duplicationOptionsOf', () => {
  it.each([
    [true, true, DATASTRUCTURE_TYPES.CUSTOM, true, false, true, true],
    [true, false, DATASTRUCTURE_TYPES.CUSTOM, true, false, false, true],
    [false, true, DATASTRUCTURE_TYPES.CUSTOM, false, false, true, true],
    [false, false, DATASTRUCTURE_TYPES.CUSTOM, false, false, false, false],
    [true, false, DATASTRUCTURE_TYPES.ADAPTED, true, false, false, true],
    [true, false, null, true, false, false, true],
    [true, true, DATASTRUCTURE_TYPES.STANDARD, true, true, true, true],
    [true, false, DATASTRUCTURE_TYPES.STANDARD, true, true, false, false],
    [false, true, DATASTRUCTURE_TYPES.STANDARD, false, true, true, true],
    [false, false, DATASTRUCTURE_TYPES.STANDARD, false, true, false, false],
  ])(
    'with update %s, create %s and type %s gives the options',
    (
      canEdit,
      canCreateDatastructure,
      type,
      isNewVersionShown,
      isNewVersionDisabled,
      isNewDatastructureShown,
      canDuplicate,
    ) => {
      expect(duplicationOptionsOf({ canEdit, canCreateDatastructure, type })).toEqual({
        isNewVersionShown,
        isNewVersionDisabled,
        isNewDatastructureShown,
        canDuplicate,
      })
    },
  )
})
