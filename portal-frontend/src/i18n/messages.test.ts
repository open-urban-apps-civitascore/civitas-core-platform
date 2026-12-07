import { describe, expect, it } from 'vitest'

import { routing } from './config'
import type { MessageKey } from './messageKeys'

type MessageTree = { [key: string]: string | MessageTree }

const keysOf = (messages: MessageTree, prefix = ''): string[] =>
  Object.entries(messages).flatMap(([key, value]) =>
    typeof value === 'string' ? [`${prefix}${key}`] : keysOf(value, `${prefix}${key}.`),
  )

const loadKeys = async (locale: string): Promise<Set<string>> =>
  new Set(keysOf((await import(`../messages/${locale}.json`)).default))

const otherLocales = routing.locales.filter(locale => locale !== routing.defaultLocale)

// The type check knows only the messages of the default locale, so without this test a key missing in
// another locale shows up only as the raw key in that locale's UI.
describe('messages', () => {
  it.each(otherLocales)('%s has the same keys as the default locale', async locale => {
    const reference = await loadKeys(routing.defaultLocale)
    const keys = await loadKeys(locale)

    expect({
      missing: [...reference].filter(key => !keys.has(key)),
      extra: [...keys].filter(key => !reference.has(key)),
    }).toEqual({ missing: [], extra: [] })
  })

  it('rejects a key that the default locale does not define', () => {
    // @ts-expect-error `pnpm typecheck` fails here when the message type no longer reaches next-intl.
    const unknownKey: MessageKey = 'no.such.key'

    expect(unknownKey).toBe('no.such.key')
  })
})
