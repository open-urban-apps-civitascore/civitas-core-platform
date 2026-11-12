import type { MessageKeys, Messages, NestedKeyOf } from 'next-intl'

export type MessageKeysOf<Subtree> = MessageKeys<Subtree, NestedKeyOf<Subtree>>

export type MessageKey = MessageKeysOf<Messages>

/**
 * Narrows a key built from run-time data, such as a value from the backend, to a key the translator
 * accepts. `t.has` checks it against the messages of the current locale.
 */
export const hasMessage = <Key extends string>(t: { has: (key: Key) => boolean }, key: string): key is Key =>
  t.has(key as Key)
