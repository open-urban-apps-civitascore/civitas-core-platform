import { fireEvent, render, screen, within } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'

import { DatastructureUsage } from './DatastructureUsage'

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string, params?: Record<string, unknown>) =>
    params ? key + JSON.stringify(params) : key,
}))

const forecast = { index: 2, name: 'Forecast', method: 'GET' as const, pathWithQuery: '/forecast?latitude=51.31' }

describe('DatastructureUsage', () => {
  it('shows each API call with its method, name and path and opens it on click', () => {
    const onOpenApiCall = vi.fn()
    render(<DatastructureUsage apiCalls={[forecast]} onOpenApiCall={onOpenApiCall} />)

    const apiCallButton = screen.getByRole('button', { name: /Forecast/ })
    expect(within(apiCallButton).getByText('GET')).toBeInTheDocument()
    expect(within(apiCallButton).getByText('/forecast?latitude=51.31')).toBeInTheDocument()
    expect(screen.getByText('usedBy{"count":1}')).toBeInTheDocument()

    fireEvent.click(apiCallButton)
    expect(onOpenApiCall).toHaveBeenCalledWith(2)
  })

  it('says that no API call uses the Data structure', () => {
    render(<DatastructureUsage apiCalls={[]} onOpenApiCall={vi.fn()} />)

    expect(screen.getByText('usedBy{"count":0}')).toBeInTheDocument()
    expect(screen.queryByRole('listitem')).not.toBeInTheDocument()
  })

  it('names an API call without a name as unnamed', () => {
    render(<DatastructureUsage apiCalls={[{ ...forecast, name: '' }]} onOpenApiCall={vi.fn()} />)

    expect(screen.getByRole('button', { name: /unnamed/ })).toBeInTheDocument()
  })

  it('shows only the link when the connector has no API calls', () => {
    render(<DatastructureUsage versionHref="/datastructures/ds-1" onOpenApiCall={vi.fn()} />)

    expect(screen.getByRole('button', { name: 'showDataStructure' })).toBeInTheDocument()
    expect(screen.queryByText(/usedBy/)).not.toBeInTheDocument()
  })
})
