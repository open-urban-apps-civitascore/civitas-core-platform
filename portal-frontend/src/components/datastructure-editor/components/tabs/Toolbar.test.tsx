import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'

import { Toolbar } from './Toolbar'

describe('Toolbar', () => {
  it('renders the actions it is given', () => {
    render(
      <Toolbar>
        <button type="button">My action</button>
      </Toolbar>,
    )

    expect(screen.getByRole('button', { name: 'My action' })).toBeInTheDocument()
  })
})
