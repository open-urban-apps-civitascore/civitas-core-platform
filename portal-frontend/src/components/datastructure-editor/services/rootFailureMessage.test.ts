import { describe, expect, it } from 'vitest'

import messages from '@/messages/en.json'

import { rootFailureMessage, type Translate } from './rootFailureMessage'

const t: Translate = (key, values = {}) => {
  const [group, name] = key.split('.')
  const text = (messages.datastructureEditor as unknown as Record<string, Record<string, string>>)[group][name]
  return Object.entries(values).reduce(
    (result, [placeholder, value]) => result.replace(`{${placeholder}}`, value),
    text,
  )
}

describe('rootFailureMessage', () => {
  it('names the class that contains itself as a required part', () => {
    expect(rootFailureMessage(t, { code: 'requiredSelfComposition', name: 'Folder' })).toBe(
      'Folder contains itself as a required part. Choose the cardinality 0..1 or * for this composition.',
    )
  })

  it('names the class and the property that occurs twice', () => {
    expect(rootFailureMessage(t, { code: 'duplicateProperty', className: 'Station', propertyName: 'sensor' })).toBe(
      'Station has two properties named sensor. Enter a different role for one of its compositions.',
    )
  })
})
