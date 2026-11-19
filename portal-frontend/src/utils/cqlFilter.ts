import { CQL_FILTER_MAX_LENGTH } from '@/const/layers'

export const CQL_FILTER_ERRORS = ['unclosedQuote', 'unbalancedBrackets', 'incomplete', 'tooLong'] as const

export type CqlFilterError = (typeof CQL_FILTER_ERRORS)[number]

const QUOTE_CHARS = ["'", '"']
const INCOMPLETE_END = /(?:[=<>]|\b(?:and|or))$/i

interface FilterScan {
  isQuoteOpen: boolean
  isBracketBalanced: boolean
}

const scanFilter = (filter: string): FilterScan => {
  let openQuote: string | null = null
  let depth = 0
  let hasClosedTooEarly = false
  for (let index = 0; index < filter.length; index++) {
    const char = filter[index]
    if (openQuote) {
      if (char !== openQuote) continue
      // A doubled quote is an escaped quote inside the text.
      if (filter[index + 1] === openQuote) {
        index++
      } else {
        openQuote = null
      }
    } else if (QUOTE_CHARS.includes(char)) {
      openQuote = char
    } else if (char === '(') {
      depth++
    } else if (char === ')') {
      depth--
      if (depth < 0) hasClosedTooEarly = true
    }
  }
  return { isQuoteOpen: openQuote !== null, isBracketBalanced: depth === 0 && !hasClosedTooEarly }
}

export const getCqlFilterError = (filter: string): CqlFilterError | null => {
  if (!filter) return null
  if (filter.length > CQL_FILTER_MAX_LENGTH) return 'tooLong'
  const { isQuoteOpen, isBracketBalanced } = scanFilter(filter)
  if (isQuoteOpen) return 'unclosedQuote'
  if (!isBracketBalanced) return 'unbalancedBrackets'
  if (INCOMPLETE_END.test(filter)) return 'incomplete'
  return null
}
