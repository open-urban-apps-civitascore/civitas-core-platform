export const formatDate = (dateString: string | null, locale: string): string => {
  if (!dateString) return ''

  const date = new Date(dateString)

  const dateLocale = locale === 'de' ? 'de-DE' : 'en-GB'

  const formattedDate = date.toLocaleDateString(dateLocale, {
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
  })

  return formattedDate
}

/** Formats a date with its time, for example '30.09.2023, 14:05' for de. */
export const formatDateTime = (dateString: string, locale: string): string => {
  const dateLocale = locale === 'de' ? 'de-DE' : 'en-GB'

  return new Date(dateString).toLocaleString(dateLocale, {
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  })
}
