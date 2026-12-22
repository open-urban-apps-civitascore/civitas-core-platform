import { DEFAULT_NAMES, typedColumnNamesOf } from '../constants/attributeTypes'
import type { DatastructureNode } from '../types/diagram'
import { type Attribute, type ElementType, hasAttributes } from '../types/elements'

const ELEMENT_NAME_PATTERN = /^[A-Za-z_][A-Za-z0-9_]*$/
const FIRST_NAME_SUFFIX = 2

/** The longest column name that PostgreSQL keeps unchanged, in bytes; it cuts a longer one. */
const MAX_COLUMN_NAME_BYTES = 63

const utf8 = new TextEncoder()

const isTooLongForAColumn = (name: string): boolean => utf8.encode(name).length > MAX_COLUMN_NAME_BYTES

export type ElementNameError = 'required' | 'invalidCharacters' | 'duplicateElement'
export type AttributeNameError = 'duplicateAttribute' | 'typedColumnName' | 'columnNameTooLong'
export type EnumValueNameError = 'emptyEnumValue' | 'duplicateEnumValue'

interface NamedMember {
  id: string
  name: string
}

export const getElementNameError = (name: string, otherElementNames: string[]): ElementNameError | undefined => {
  if (!name) return 'required'
  if (!ELEMENT_NAME_PATTERN.test(name)) return 'invalidCharacters'
  if (otherElementNames.includes(name)) return 'duplicateElement'
  return undefined
}

export const getOtherElementNames = (nodes: DatastructureNode[], nodeId: string): string[] => {
  const otherNodes = nodes.filter(node => node.id !== nodeId)
  return otherNodes.map(node => node.data.element.name)
}

/**
 * `otherTypedColumnNames` are the typed column names of the other attributes (`typedColumnNamesOf`).
 * The PostGIS table has these columns, so no attribute may take such a name. `ownTypedColumnNames`
 * are the typed column names of this attribute: like the name itself, each must fit into a column
 * name of at most 63 bytes, because PostgreSQL cuts a longer one.
 */
export const getAttributeNameError = (
  name: string,
  otherAttributeNames: string[],
  otherTypedColumnNames: string[] = [],
  ownTypedColumnNames: string[] = [],
): AttributeNameError | undefined => {
  if (otherAttributeNames.includes(name)) return 'duplicateAttribute'
  if (otherTypedColumnNames.includes(name)) return 'typedColumnName'
  if ([name, ...ownTypedColumnNames].some(isTooLongForAColumn)) return 'columnNameTooLong'
  return undefined
}

/** The typed column names of every attribute except the one with `attributeId`. */
export const getOtherTypedColumnNames = (attributes: Attribute[], attributeId: string): string[] =>
  attributes.filter(attribute => attribute.id !== attributeId).flatMap(typedColumnNamesOf)

const hasInvalidAttributeNames = (attributes: Attribute[]): boolean =>
  attributes.some(
    attribute =>
      getAttributeNameError(
        attribute.name,
        getOtherMemberNames(attributes, attribute.id),
        getOtherTypedColumnNames(attributes, attribute.id),
        typedColumnNamesOf(attribute),
      ) !== undefined,
  )

export const getEnumValueNameError = (name: string, otherValueNames: string[]): EnumValueNameError | undefined => {
  if (!name.trim()) return 'emptyEnumValue'
  return otherValueNames.includes(name) ? 'duplicateEnumValue' : undefined
}

export const getOtherMemberNames = (members: NamedMember[], memberId: string): string[] => {
  const otherMembers = members.filter(member => member.id !== memberId)
  return otherMembers.map(member => member.name)
}

export const hasDuplicateMemberNames = (members: NamedMember[]): boolean =>
  members.some(member => getOtherMemberNames(members, member.id).includes(member.name))

export const hasInvalidNamesInNode = (node: DatastructureNode, nodes: DatastructureNode[]): boolean => {
  const element = node.data.element
  if (getElementNameError(element.name, getOtherElementNames(nodes, node.id)) !== undefined) return true
  if (hasAttributes(element)) return hasInvalidAttributeNames(element.attributes)
  if (element.type === 'enumeration')
    return hasDuplicateMemberNames(element.literals) || element.literals.some(literal => !literal.name.trim())
  return false
}

export const hasInvalidNamesInDiagram = (nodes: DatastructureNode[]): boolean =>
  nodes.some(node => hasInvalidNamesInNode(node, nodes))

export const getInvalidNodeIds = (nodes: DatastructureNode[]): Set<string> =>
  new Set(nodes.filter(node => hasInvalidNamesInNode(node, nodes)).map(node => node.id))

const getMemberNames = (node: DatastructureNode): string[] => {
  const element = node.data.element
  // The check compares attribute names and typed column names, so the signature holds both. The
  // typed column names change with the types and the multiplicity of an attribute.
  if (hasAttributes(element))
    return element.attributes.map(attribute => [attribute.name, ...typedColumnNamesOf(attribute)].join(':'))
  if (element.type === 'enumeration') return element.literals.map(literal => literal.name)
  return []
}

export const getNameSignature = (nodes: DatastructureNode[]): string =>
  JSON.stringify(nodes.map(node => [node.id, node.data.element.name, getMemberNames(node)]))

const getNextFreeName = (baseName: string, takenNames: string[]): string => {
  if (!takenNames.includes(baseName)) return baseName
  let suffix = FIRST_NAME_SUFFIX
  while (takenNames.includes(`${baseName}${suffix}`)) suffix++
  return `${baseName}${suffix}`
}

export const getNextElementName = (elementType: ElementType, takenNames: string[] = []): string =>
  getNextFreeName(DEFAULT_NAMES[elementType], takenNames)

export const getNextAttributeName = (takenNames: string[]): string =>
  getNextFreeName(DEFAULT_NAMES.attribute, takenNames)
