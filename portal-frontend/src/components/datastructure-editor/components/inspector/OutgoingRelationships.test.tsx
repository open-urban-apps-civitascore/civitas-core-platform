import { render, screen } from '@testing-library/react'
import { NextIntlClientProvider } from 'next-intl'
import { describe, expect, it, vi } from 'vitest'

import messages from '@/messages/en.json'
import { MARKUP_NAME } from '@/test-support/markup'

import { OutgoingRelationships } from './OutgoingRelationships'

let edges: unknown[] = []

const classNode = (id: string, name: string) => ({
  id,
  type: 'class',
  position: { x: 0, y: 0 },
  data: { element: { id, name, type: 'class', attributes: [], operations: [] } },
})

const composition = (id: string, part: string, container: string, sourceRole?: string) => ({
  id,
  source: part,
  target: container,
  type: 'composition',
  data: { relationship: { id, type: 'composition', source: part, target: container, sourceRole } },
})

vi.mock('../../hooks/use-active-diagram', () => ({
  useActiveDiagram: () => ({
    diagram: { nodes: [classNode('station', 'Station'), classNode('address', 'Address')], edges },
  }),
}))

const renderSection = () =>
  render(
    <NextIntlClientProvider locale="en" messages={messages}>
      <OutgoingRelationships nodeId="station" />
    </NextIntlClientProvider>,
  )

describe('OutgoingRelationships', () => {
  it('names the number in the title and shows role and target of each relationship', () => {
    edges = [composition('e1', 'address', 'station', 'location'), composition('e2', 'address', 'station')]
    renderSection()

    expect(screen.getByRole('heading', { name: 'Relationships · 2' })).toBeInTheDocument()
    const rows = screen.getAllByRole('listitem').map(row => row.textContent)
    // Without a role, the row shows the name of the target.
    expect(rows).toEqual(['locationAddress', 'AddressAddress'])
  })

  it('leaves out incoming relationships and says that there are none', () => {
    edges = [composition('e1', 'station', 'address')]
    renderSection()

    expect(screen.getByRole('heading', { name: 'Relationships · 0' })).toBeInTheDocument()
    expect(screen.getByText('No relationships.')).toBeInTheDocument()
  })

  it('shows a role with markup characters as text', () => {
    edges = [composition('e1', 'address', 'station', MARKUP_NAME)]
    const { container } = renderSection()

    expect(screen.getByText(MARKUP_NAME)).toBeInTheDocument()
    expect(container.querySelector('img')).toBeNull()
  })
})
