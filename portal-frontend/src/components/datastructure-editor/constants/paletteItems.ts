import type { RelationshipType } from '../types/elements'

// A newly drawn relationship is always a composition. Its type can be changed in the properties panel.
export const DEFAULT_RELATIONSHIP_TYPE: RelationshipType = 'composition'

// The relationship types a user may pick. Single source of the supported relationship scope: the
// edge inspector (retyping) derives its options from here. Adding a type widens the scope for the whole editor; the export/mapping side
// additionally needs its containment category registered in containment.ts.
export const RELATIONSHIP_PALETTE_ITEMS: {
  id: string
  type: RelationshipType
  label: string
  description: string
  icon: string
}[] = [
  {
    id: 'inheritance',
    type: 'inheritance',
    label: 'Inheritance',
    description: 'Hollow triangle arrow (extends/inherits)',
    icon: 'arrowUpRight',
  },
  {
    id: 'composition',
    type: 'composition',
    label: 'Composition',
    description: 'Filled diamond (strong ownership)',
    icon: 'diamond',
  },
]
