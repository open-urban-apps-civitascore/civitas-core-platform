import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useForm, UseFormReturn } from 'react-hook-form'
import { describe, expect, it, vi } from 'vitest'

import { Form } from '@/components/ui/form'
import { VisualizationFormData } from '@/types/visualizations'

import { DashboardOptionsForm } from './DashboardOptionsForm'

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string) => key,
}))

let formRef: UseFormReturn<VisualizationFormData> | undefined

const Wrapper = ({ isReleased, isReadOnly }: { isReleased: boolean; isReadOnly: boolean }) => {
  const form = useForm<VisualizationFormData>({
    defaultValues: {
      name: 'Dashboard',
      released: isReleased,
      standaloneMode: '1',
      showFilters: true,
      filterExpansion: 'DEFAULT',
    },
  })
  formRef = form
  return (
    <Form {...form}>
      <DashboardOptionsForm form={form} isReadOnly={isReadOnly} />
    </Form>
  )
}

describe('DashboardOptionsForm', () => {
  it('shows the CORE publication state', () => {
    render(<Wrapper isReleased isReadOnly />)
    expect(screen.getByText('publication.title')).toBeInTheDocument()
    expect(screen.getByTestId('dashboardReleased')).toHaveAttribute('data-state', 'checked')
    expect(screen.getByTestId('dashboardReleased')).toBeDisabled()
  })

  it('publishes the dashboard when the user checks the box', async () => {
    render(<Wrapper isReleased={false} isReadOnly={false} />)
    await userEvent.click(screen.getByTestId('dashboardReleased'))
    expect(formRef?.getValues('released')).toBe(true)
  })
})
