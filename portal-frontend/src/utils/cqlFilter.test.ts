import { CQL_FILTER_MAX_LENGTH } from '@/const/layers'

import { getCqlFilterError } from './cqlFilter'

const filterOfLength = (length: number) => `a = '${'x'.repeat(length - "a = ''".length)}'`

describe('getCqlFilterError', () => {
  it.each([
    '',
    "status = 'frei' AND kapazitaet > 50",
    "name = 'O''Brien'",
    "name = 'a (b'",
    'INTERSECTS(geom, POINT(9.18 48.78))',
    '"my col" = 1',
    "a = 'x' AND floor = 1",
  ])('returns null for the valid filter %s', filter => {
    expect(getCqlFilterError(filter)).toBeNull()
  })

  it('returns null for a filter with the maximum length', () => {
    const filter = filterOfLength(CQL_FILTER_MAX_LENGTH)
    expect(filter).toHaveLength(CQL_FILTER_MAX_LENGTH)
    expect(getCqlFilterError(filter)).toBeNull()
  })

  it.each(["status = 'frei", "name = 'O''Brien"])('returns unclosedQuote for %s', filter => {
    expect(getCqlFilterError(filter)).toBe('unclosedQuote')
  })

  it.each(["(status = 'frei' OR kapazitaet > 50", "status = 'frei')", ')a = 1('])(
    'returns unbalancedBrackets for %s',
    filter => {
      expect(getCqlFilterError(filter)).toBe('unbalancedBrackets')
    },
  )

  it.each(['kapazitaet >', 'kapazitaet >=', "status = 'frei' AND", "status = 'frei' or"])(
    'returns incomplete for %s',
    filter => {
      expect(getCqlFilterError(filter)).toBe('incomplete')
    },
  )

  it('returns tooLong for a filter longer than the maximum length', () => {
    expect(getCqlFilterError(filterOfLength(CQL_FILTER_MAX_LENGTH + 1))).toBe('tooLong')
  })
})
