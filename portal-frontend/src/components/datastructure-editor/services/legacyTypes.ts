import type { AttributeType } from '../types/elements'

// Types the editor once offered and no longer does, with the type a saved Literal node of a
// mapping reads them as. Json stood for any value the structure did not describe. It reads as
// String, the same degradation the JSON Schema import gives such a value. The saved mapping keeps
// the old name until it is saved again.
const RETIRED_TYPES: Record<string, AttributeType> = {
  Json: 'String',
}

/** The type a saved Literal node means today: a retired type reads as its replacement. */
export const readStoredType = <T>(type: T): T =>
  typeof type === 'string' && Object.hasOwn(RETIRED_TYPES, type) ? (RETIRED_TYPES[type] as T) : type
