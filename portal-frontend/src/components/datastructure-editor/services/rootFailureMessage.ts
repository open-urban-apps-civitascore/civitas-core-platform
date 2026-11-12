import type { useTranslations } from 'next-intl'

import type { RootResolutionFailure } from './containment'

export type Translate = (key: string, values?: Record<string, string>) => string

/**
 * Renders a {@link RootResolutionFailure} as user-facing text, so every export/save surface phrases
 * the same failure identically.
 */
export const rootFailureMessage = (
  t: ReturnType<typeof useTranslations<'datastructureEditor'>>,
  failure: RootResolutionFailure,
): string => {
  switch (failure.code) {
    case 'noRoot':
      return t('rootValidation.noRoot')
    case 'ambiguousRoot':
      return t('rootValidation.ambiguousRoot', { names: failure.candidateNames.join(', ') })
    case 'misdirected':
      return t('rootValidation.misdirected', { name1: failure.name1, name2: failure.name2 })
    case 'requiredSelfComposition':
      return t('rootValidation.requiredSelfComposition', { name: failure.name })
    case 'duplicateProperty':
      return t('rootValidation.duplicateProperty', { className: failure.className, name: failure.propertyName })
    default: {
      // A new RootResolutionFailure variant must fail the build here, not silently return undefined.
      const exhaustive: never = failure
      return exhaustive
    }
  }
}
