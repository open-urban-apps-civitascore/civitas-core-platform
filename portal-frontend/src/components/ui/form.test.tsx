import { render, screen } from '@testing-library/react'
import { NextIntlClientProvider } from 'next-intl'
import { useEffect } from 'react'
import { useForm } from 'react-hook-form'
import { describe, expect, it } from 'vitest'

import messages from '@/messages/en.json'

import { Form, FormField, FormItem, FormMessage } from './form'

const FieldWithError = ({ message }: { message: string }) => {
  const form = useForm<{ name: string }>({ defaultValues: { name: '' } })

  useEffect(() => {
    form.setError('name', { message })
  }, [form, message])

  return (
    <Form {...form}>
      <FormField
        control={form.control}
        name="name"
        render={() => (
          <FormItem>
            <FormMessage />
          </FormItem>
        )}
      />
    </Form>
  )
}

const renderWithError = (message: string) =>
  render(
    <NextIntlClientProvider locale="en" messages={messages} onError={() => {}}>
      <FieldWithError message={message} />
    </NextIntlClientProvider>,
  )

describe('FormMessage', () => {
  it('translates an error message that is a message key', async () => {
    renderWithError('common.errors.required')

    expect(await screen.findByText('This field is required')).toBeInTheDocument()
  })

  it('shows an error message that is not a message key as it is', async () => {
    renderWithError('Name must be unique')

    expect(await screen.findByText('Name must be unique')).toBeInTheDocument()
  })
})
