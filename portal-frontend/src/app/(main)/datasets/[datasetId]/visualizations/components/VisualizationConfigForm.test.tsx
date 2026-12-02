import { zodResolver } from '@hookform/resolvers/zod'
import { render, screen } from '@testing-library/react'
import { useForm } from 'react-hook-form'
import { describe, expect, it, vi } from 'vitest'

import { VISUALIZATION_NAME_MAX_LENGTH, VisualizationFormData, visualizationFormSchema } from '@/types/visualizations'

import { VisualizationConfigForm } from './VisualizationConfigForm'

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
}))

vi.mock('@/hooks/use-mobile', () => ({
  useIsMobile: () => false,
}))

vi.mock('@/components/form/fields/TextField', () => ({
  TextField: ({ name, label, maxLength }: { name: string; label: string; maxLength?: number }) => (
    <input data-testid={`field-${name}`} aria-label={label} maxLength={maxLength} />
  ),
}))

vi.mock('@/components/form/fields/FormTextArea', () => ({
  FormTextArea: ({ name, label }: { name: string; label: string }) => (
    <textarea data-testid={`field-${name}`} aria-label={label} />
  ),
}))

const Wrapper = ({ typeLabel = 'Dashboard' }: { typeLabel?: string }) => {
  const form = useForm<VisualizationFormData>({
    resolver: zodResolver(visualizationFormSchema),
    defaultValues: { name: '', description: '' },
  })
  return <VisualizationConfigForm form={form} typeLabel={typeLabel} />
}

describe('VisualizationConfigForm', () => {
  it('displays the visualization type label', () => {
    render(<Wrapper typeLabel="Dashboard" />)
    expect(screen.getByText('Dashboard')).toBeInTheDocument()
  })

  it('renders the name field', () => {
    render(<Wrapper />)
    expect(screen.getByTestId('field-name')).toBeInTheDocument()
  })

  it('limits the name field to the maximum length of the backend', () => {
    render(<Wrapper />)
    expect(screen.getByTestId('field-name')).toHaveAttribute('maxLength', String(VISUALIZATION_NAME_MAX_LENGTH))
  })

  it('rejects a name that is longer than the maximum length', () => {
    const values = { released: false, standaloneMode: '1', showFilters: true, filterExpansion: 'DEFAULT' } as const
    const tooLong = visualizationFormSchema.safeParse({
      ...values,
      name: 'a'.repeat(VISUALIZATION_NAME_MAX_LENGTH + 1),
    })
    const maximum = visualizationFormSchema.safeParse({ ...values, name: 'a'.repeat(VISUALIZATION_NAME_MAX_LENGTH) })

    expect(tooLong.success).toBe(false)
    expect(tooLong.error?.issues[0].message).toBe(
      'datasets.overview.completion.visualizations.config.errors.title.maxLength',
    )
    expect(maximum.success).toBe(true)
  })

  it('renders the description field', () => {
    render(<Wrapper />)
    expect(screen.getByTestId('field-description')).toBeInTheDocument()
  })
})
