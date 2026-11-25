import type { FieldType } from '../_components/mapping-editor/_types'

export const PRIMITIVE: Record<string, FieldType> = {
  String: 'str',
  Uuid: 'uuid',
  Integer: 'int',
  Number: 'number',
  Boolean: 'bool',
  Date: 'date',
  DateTime: 'datetime',
}
