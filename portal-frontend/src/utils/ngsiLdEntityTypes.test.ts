import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'

import { describe, expect, it } from 'vitest'

import { isNgsiLdCoreTerm, isValidNgsiLdEntityType } from './ngsiLdEntityTypes'

describe('isValidNgsiLdEntityType', () => {
  it('accepts a letter followed by up to 62 letters, digits and underscores', () => {
    expect(isValidNgsiLdEntityType('WeatherObserved')).toBe(true)
    expect(isValidNgsiLdEntityType('a')).toBe(true)
    expect(isValidNgsiLdEntityType(`A${'b_1'.repeat(20)}xy`)).toBe(true)
  })

  it('rejects empty, leading digit/underscore, other characters and too long values', () => {
    expect(isValidNgsiLdEntityType('')).toBe(false)
    expect(isValidNgsiLdEntityType('1Weather')).toBe(false)
    expect(isValidNgsiLdEntityType('_Weather')).toBe(false)
    expect(isValidNgsiLdEntityType('Weather Observed')).toBe(false)
    expect(isValidNgsiLdEntityType('Weather-Observed')).toBe(false)
    expect(isValidNgsiLdEntityType(`A${'b'.repeat(63)}`)).toBe(false)
  })
})

describe('isNgsiLdCoreTerm', () => {
  it('finds the terms of the NGSI-LD core context, with case', () => {
    expect(isNgsiLdCoreTerm('Feature')).toBe(true)
    expect(isNgsiLdCoreTerm('Property')).toBe(true)
    expect(isNgsiLdCoreTerm('Subscription')).toBe(true)
    expect(isNgsiLdCoreTerm('feature')).toBe(false)
    expect(isNgsiLdCoreTerm('WeatherObserved')).toBe(false)
  })

  it('has the terms of the backend list', () => {
    const backendTerms = readFileSync(
      resolve(
        process.cwd(),
        '../config-adapter/config-adapter-api/src/main/resources/de/civitascore/configadapter/model/dataset/ngsi-ld-core-terms-v1.9.txt',
      ),
      'utf-8',
    )
      .split('\n')
      .map(line => line.trim())
      .filter(line => line !== '' && !line.startsWith('#'))
    expect(backendTerms.length).toBeGreaterThan(0)
    expect(backendTerms.filter(term => !isNgsiLdCoreTerm(term))).toEqual([])
  })

  it('makes a core term an invalid entity type', () => {
    expect(isValidNgsiLdEntityType('Feature')).toBe(false)
  })
})
