import type { RelationshipType } from '../types/elements'

// A newly drawn relationship is always a composition. Its type can be changed in the properties panel.
export const DEFAULT_RELATIONSHIP_TYPE: RelationshipType = 'composition'

// The relationship types a user may pick. Adding a type also needs its containment category in containment.ts.
export const RELATIONSHIP_TYPES = ['inheritance', 'composition'] as const satisfies readonly RelationshipType[]
