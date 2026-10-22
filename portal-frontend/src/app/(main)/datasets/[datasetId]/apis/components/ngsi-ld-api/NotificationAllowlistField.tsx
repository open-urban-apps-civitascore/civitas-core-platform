'use client'

/**
 * The notification allowlist of a named NGSI-LD API (R-49): the URL patterns that client
 * subscriptions through this API can notify. An empty list means that no subscription is possible.
 * The entry rules are the rules of the backend and of the NGSI-LD guard plugin (E5).
 */

import { X } from 'lucide-react'
import { useTranslations } from 'next-intl'
import { useId, useState } from 'react'

import {
  hasNotificationAllowlistPattern,
  isValidNotificationAllowlistPattern,
  MAX_NOTIFICATION_ALLOWLIST_PATTERN_LENGTH,
  MAX_NOTIFICATION_ALLOWLIST_PATTERNS,
  notificationAllowlistPatternProblem,
} from '@/app/(main)/datasets/[datasetId]/data-flow/pipeline-editor/_services/ngsiLdService'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { cn } from '@/lib/utils'

interface NotificationAllowlistFieldProps {
  allowlist: string[]
  onChange: (allowlist: string[]) => void
  isReadOnly: boolean
}

/** The ids of the shown error messages for `aria-describedby`, or undefined when no message shows. */
const describedBy = (...ids: (string | false)[]): string | undefined => {
  const shownIds = ids.filter(id => id !== false)
  return shownIds.length > 0 ? shownIds.join(' ') : undefined
}

export const NotificationAllowlistField = (props: NotificationAllowlistFieldProps) => {
  const { allowlist, onChange, isReadOnly } = props
  const t = useTranslations('datasets.overview.completion.apis.config')
  const messageIdPrefix = useId()
  const inputId = `${messageIdPrefix}-pattern`
  const patternProblemId = `${messageIdPrefix}-pattern-problem`
  const patternDuplicateId = `${messageIdPrefix}-pattern-duplicate`
  const [newPattern, setNewPattern] = useState('')

  const trimmedPattern = newPattern.trim()
  const newPatternProblem = trimmedPattern === '' ? null : notificationAllowlistPatternProblem(trimmedPattern)
  // Only a valid entry can be a duplicate. Scheme and host are compared without case (R-32).
  const isDuplicatePattern =
    trimmedPattern !== '' && newPatternProblem === null && hasNotificationAllowlistPattern(allowlist, trimmedPattern)
  const hasInvalidNewPattern = newPatternProblem !== null || isDuplicatePattern
  const isAllowlistFull = allowlist.length >= MAX_NOTIFICATION_ALLOWLIST_PATTERNS
  const isAddDisabled = trimmedPattern === '' || hasInvalidNewPattern || isAllowlistFull

  const handleAddPattern = () => {
    if (isAddDisabled) return
    onChange([...allowlist, trimmedPattern])
    setNewPattern('')
  }

  const handleRemovePattern = (pattern: string) => {
    onChange(allowlist.filter(entry => entry !== pattern))
  }

  return (
    <div className="space-y-2">
      {isReadOnly ? (
        <p className="text-sm font-medium">{t('ngsiLd.allowlist')}</p>
      ) : (
        <Label htmlFor={inputId}>{t('ngsiLd.allowlist')}</Label>
      )}
      <p className="text-sm text-muted-foreground">{t('ngsiLd.allowlistHint')}</p>
      {allowlist.length > 0 && (
        <ul className="space-y-1" data-testid="ngsiLdAllowlist">
          {allowlist.map(pattern => (
            <li key={pattern} className="flex items-center gap-2 text-sm">
              <span
                className={cn('flex-1 break-all', !isValidNotificationAllowlistPattern(pattern) && 'text-destructive')}
              >
                {pattern}
              </span>
              {!isReadOnly && (
                <Button
                  type="button"
                  variant="ghost"
                  size="icon"
                  className="h-7 w-7 shrink-0"
                  aria-label={t('ngsiLd.removePattern', { pattern })}
                  onClick={() => handleRemovePattern(pattern)}
                >
                  <X className="h-4 w-4" />
                </Button>
              )}
            </li>
          ))}
        </ul>
      )}
      {isReadOnly && allowlist.length === 0 && (
        <p className="text-sm text-muted-foreground">{t('ngsiLd.allowlistEmpty')}</p>
      )}
      {!isReadOnly && (
        <>
          <div className="flex gap-2">
            <Input
              id={inputId}
              value={newPattern}
              onChange={e => setNewPattern(e.target.value)}
              onKeyDown={e => {
                if (e.key === 'Enter') {
                  // Enter adds the entry and does not submit the form.
                  e.preventDefault()
                  handleAddPattern()
                }
              }}
              placeholder="https://*.example.org/"
              maxLength={MAX_NOTIFICATION_ALLOWLIST_PATTERN_LENGTH}
              aria-invalid={hasInvalidNewPattern}
              aria-describedby={describedBy(
                newPatternProblem !== null && patternProblemId,
                isDuplicatePattern && patternDuplicateId,
              )}
            />
            <Button type="button" variant="outline" size="sm" onClick={handleAddPattern} disabled={isAddDisabled}>
              {t('ngsiLd.addPattern')}
            </Button>
          </div>
          {newPatternProblem !== null && (
            <p id={patternProblemId} className="text-xs text-destructive">
              {t(`ngsiLd.allowlistProblems.${newPatternProblem}`)}
            </p>
          )}
          {isDuplicatePattern && (
            <p id={patternDuplicateId} className="text-xs text-destructive">
              {t('ngsiLd.allowlistDuplicate')}
            </p>
          )}
          {isAllowlistFull && (
            <p className="text-xs text-muted-foreground">
              {t('ngsiLd.allowlistFull', { max: MAX_NOTIFICATION_ALLOWLIST_PATTERNS })}
            </p>
          )}
        </>
      )}
    </div>
  )
}
