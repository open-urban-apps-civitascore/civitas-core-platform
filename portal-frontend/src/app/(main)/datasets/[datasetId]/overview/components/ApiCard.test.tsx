import { act, createEvent, fireEvent, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { toast } from 'sonner'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import { NamedApi } from '@/types/namedApis'

import { ApiCard } from './ApiCard'

const mockPatchDataset = vi.fn().mockResolvedValue(undefined)
const mockPush = vi.fn()
const mockRefresh = vi.fn()
const mockRequestNavigation = vi.fn()

let mockHasUnsavedChanges = false

vi.mock('@/contexts/unsaved-changes/UnsavedChangesContext', () => ({
  useUnsavedChanges: () => ({
    hasUnsavedChanges: mockHasUnsavedChanges,
    requestNavigation: mockRequestNavigation,
    requestBack: vi.fn(),
    setHasUnsavedChanges: vi.fn(),
    setSaveHandler: vi.fn(),
  }),
}))

vi.mock('@/app/services/api/datasets/clientRequests', () => ({
  usePatchDataset: () => ({ mutateAsync: mockPatchDataset, isPending: false }),
}))

vi.mock('next/navigation', () => ({
  useRouter: () => ({ push: mockPush, refresh: mockRefresh }),
}))

vi.mock('next-intl', () => ({
  useTranslations: () => (key: string, values?: Record<string, unknown>) =>
    values ? `${key} ${JSON.stringify(values)}` : key,
}))

vi.mock('sonner', () => ({
  toast: { success: vi.fn(), error: vi.fn() },
}))

let mockIsNgsiLdEnabled = true

vi.mock('@/hooks/use-platform-features', () => ({
  usePlatformFeatures: () => ({ isNgsiLdEnabled: mockIsNgsiLdEnabled }),
}))

const makeApi = (overrides: Partial<NamedApi> = {}): NamedApi => ({
  id: 'api-1',
  name: 'My API',
  slug: 'my-api',
  standard: 'STA',
  description: 'A test API',
  ...overrides,
})

const defaultApi = makeApi()
const defaultProps = {
  api: defaultApi,
  datasetId: 'dataset-123',
  existingApis: [defaultApi],
  canEdit: true,
  canView: true,
  isOpenDataAccess: false,
}

const renderComponent = (props: Partial<typeof defaultProps> = {}) => render(<ApiCard {...defaultProps} {...props} />)

describe('ApiCard', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    mockHasUnsavedChanges = false
    mockIsNgsiLdEnabled = true
  })

  const openMenu = () => userEvent.click(screen.getByTestId('apiCardMenu-my-api'))

  describe('Rendering', () => {
    it('displays the api name and description', () => {
      renderComponent()
      expect(screen.getByText('My API')).toBeInTheDocument()
      expect(screen.getByText('A test API')).toBeInTheDocument()
    })

    it('renders nothing when description is absent', () => {
      renderComponent({ api: makeApi({ description: undefined }) })
      expect(screen.queryByText('A test API')).not.toBeInTheDocument()
      expect(screen.queryByText('noDescription')).not.toBeInTheDocument()
    })

    it('renders the slug in the path preview', () => {
      const slugEl = screen.queryByText('my-api')
      renderComponent()
      expect(screen.getByText('my-api')).toBeInTheDocument()
      void slugEl
    })

    it('shows openDataBadge when isOpenDataAccess is true', () => {
      renderComponent({ isOpenDataAccess: true })
      expect(screen.getByText('openDataBadge')).toBeInTheDocument()
      expect(screen.queryByText('protectedBadge')).not.toBeInTheDocument()
    })

    it('shows protectedBadge when isOpenDataAccess is false', () => {
      renderComponent({ isOpenDataAccess: false })
      expect(screen.getByText('protectedBadge')).toBeInTheDocument()
    })

    const focusBadge = async (badgeText: string) => {
      vi.useFakeTimers()
      fireEvent.focus(screen.getByText(badgeText))
      await vi.advanceTimersByTimeAsync(500)
      vi.useRealTimers()
    }

    it('shows the protected tooltip on the protectedBadge', async () => {
      renderComponent({ isOpenDataAccess: false })
      await focusBadge('protectedBadge')
      expect(screen.getByRole('tooltip')).toHaveTextContent('protectedBadgeTooltip')
    })

    it('shows no tooltip on the openDataBadge', async () => {
      renderComponent({ isOpenDataAccess: true })
      await focusBadge('openDataBadge')
      expect(screen.queryByRole('tooltip')).not.toBeInTheDocument()
    })
  })

  describe('Enable subscriptions (AC-55)', () => {
    const ngsiLdApi = (subscriptionsEnabled?: boolean, notificationAllowlist?: string[]) =>
      makeApi({ standard: 'NGSI_LD', subscriptionsEnabled, notificationAllowlist })

    it('shows "on" with the number of allowed URLs when subscriptions are on and a target exists', () => {
      renderComponent({ api: ngsiLdApi(true, ['https://a.example.org/', 'https://b.example.org/']) })
      const line = screen.getByTestId('apiCardSubscriptions-my-api')
      expect(line).toHaveTextContent('subscriptionsOn')
      expect(line).toHaveTextContent('"count":2')
    })

    it('shows "on" with 0 allowed URLs when subscriptions are on and the allowlist is missing', () => {
      renderComponent({ api: ngsiLdApi(true, undefined) })
      const line = screen.getByTestId('apiCardSubscriptions-my-api')
      expect(line).toHaveTextContent('subscriptionsOn')
      expect(line).toHaveTextContent('"count":0')
    })

    it('shows "on" with 0 allowed URLs when subscriptions are on and the allowlist is empty', () => {
      renderComponent({ api: ngsiLdApi(true, []) })
      const line = screen.getByTestId('apiCardSubscriptions-my-api')
      expect(line).toHaveTextContent('subscriptionsOn')
      expect(line).toHaveTextContent('"count":0')
    })

    it('shows "off" when subscriptions are off, also with allowed URLs', () => {
      renderComponent({ api: ngsiLdApi(undefined, ['https://a.example.org/']) })
      expect(screen.getByTestId('apiCardSubscriptions-my-api')).toHaveTextContent('subscriptionsOff')
    })

    it('shows nothing for another standard', () => {
      renderComponent()
      expect(screen.queryByTestId('apiCardSubscriptions-my-api')).not.toBeInTheDocument()
    })

    it('shows nothing when the NGSI-LD feature is off', () => {
      mockIsNgsiLdEnabled = false
      renderComponent({ api: ngsiLdApi(true) })
      expect(screen.queryByTestId('apiCardSubscriptions-my-api')).not.toBeInTheDocument()
    })

    it('keeps subscriptionsEnabled of the remaining APIs when one API is deleted', async () => {
      const otherApi = makeApi({
        id: 'api-2',
        name: 'Other API',
        slug: 'other-api',
        standard: 'NGSI_LD',
        subscriptionsEnabled: true,
      })
      renderComponent({ existingApis: [defaultApi, otherApi] })
      await userEvent.click(screen.getByTestId('apiCardMenu-my-api'))
      await userEvent.click(screen.getByTestId('apiCardMenuDelete-my-api'))
      fireEvent.click(screen.getByTestId('confirmButton'))

      await waitFor(() => {
        expect(mockPatchDataset).toHaveBeenCalledWith(
          expect.objectContaining({
            namedApis: [expect.objectContaining({ slug: 'other-api', subscriptionsEnabled: true })],
          }),
        )
      })
    })
  })

  describe('Enable data writes (AC-50, AC-51)', () => {
    const ngsiLdApi = (writesEnabled?: boolean) => makeApi({ standard: 'NGSI_LD', writesEnabled })

    it('shows "on" for an NGSI_LD API with data writes on', () => {
      renderComponent({ api: ngsiLdApi(true) })
      expect(screen.getByTestId('apiCardWrites-my-api')).toHaveTextContent('writesOn')
      expect(screen.getByTestId('apiCardSubscriptions-my-api')).toHaveTextContent('subscriptionsOff')
    })

    it('shows "off" for an NGSI_LD API without the flag', () => {
      renderComponent({ api: ngsiLdApi(undefined) })
      expect(screen.getByTestId('apiCardWrites-my-api')).toHaveTextContent('writesOff')
    })

    it('shows nothing for another standard', () => {
      renderComponent()
      expect(screen.queryByTestId('apiCardWrites-my-api')).not.toBeInTheDocument()
    })

    it('shows nothing when the NGSI-LD feature is off', () => {
      mockIsNgsiLdEnabled = false
      renderComponent({ api: ngsiLdApi(true) })
      expect(screen.queryByTestId('apiCardWrites-my-api')).not.toBeInTheDocument()
    })

    it('keeps writesEnabled of the remaining APIs when one API is deleted', async () => {
      const otherApi = makeApi({
        id: 'api-2',
        name: 'Other API',
        slug: 'other-api',
        standard: 'NGSI_LD',
        writesEnabled: true,
      })
      renderComponent({ existingApis: [defaultApi, otherApi] })
      await userEvent.click(screen.getByTestId('apiCardMenu-my-api'))
      await userEvent.click(screen.getByTestId('apiCardMenuDelete-my-api'))
      fireEvent.click(screen.getByTestId('confirmButton'))

      await waitFor(() => {
        expect(mockPatchDataset).toHaveBeenCalledWith(
          expect.objectContaining({
            namedApis: [expect.objectContaining({ slug: 'other-api', writesEnabled: true })],
          }),
        )
      })
    })
  })

  describe('Notification allowlist (R-49)', () => {
    it('does not list the allowlist entries on the card', () => {
      renderComponent({
        api: makeApi({
          standard: 'NGSI_LD',
          subscriptionsEnabled: true,
          notificationAllowlist: ['https://*.stadt-x.de/', 'https://partner.example.org/hook'],
        }),
      })
      expect(screen.getByTestId('apiCardSubscriptions-my-api')).toHaveTextContent('subscriptionsOn')
      expect(screen.queryByText(/stadt-x\.de/)).not.toBeInTheDocument()
      expect(screen.queryByTestId('apiCardAllowlist-my-api')).not.toBeInTheDocument()
    })

    it('keeps the allowlist of the remaining APIs when one API is deleted', async () => {
      const otherApi = makeApi({
        id: 'api-2',
        name: 'Other API',
        slug: 'other-api',
        standard: 'NGSI_LD',
        notificationAllowlist: ['https://*.stadt-x.de/'],
      })
      renderComponent({ existingApis: [defaultApi, otherApi] })
      await userEvent.click(screen.getByTestId('apiCardMenu-my-api'))
      await userEvent.click(screen.getByTestId('apiCardMenuDelete-my-api'))
      fireEvent.click(screen.getByTestId('confirmButton'))

      await waitFor(() => {
        expect(mockPatchDataset).toHaveBeenCalledWith(
          expect.objectContaining({
            namedApis: [
              expect.objectContaining({ slug: 'other-api', notificationAllowlist: ['https://*.stadt-x.de/'] }),
            ],
          }),
        )
      })
    })
  })

  describe('Context links', () => {
    const links = [1, 2, 3].map(n => ({
      rel: 'ngsi-ld-context',
      href: `https://example.org/contexts/type-${n}.jsonld`,
      title: `Type${n}`,
    }))

    it('shows the number of entity types and no URLs', () => {
      renderComponent({ api: makeApi({ standard: 'NGSI_LD', links }) })
      const line = screen.getByTestId('apiCardContexts-my-api')
      expect(line).toHaveTextContent('contexts')
      expect(line).toHaveTextContent('"count":3')
      expect(screen.queryByText(/type-1\.jsonld/)).not.toBeInTheDocument()
    })

    it('shows no context line without links', () => {
      renderComponent({ api: makeApi({ standard: 'NGSI_LD' }) })
      expect(screen.queryByTestId('apiCardContexts-my-api')).not.toBeInTheDocument()
    })
  })

  describe('Permission gating', () => {
    it('shows edit and delete menu items when canEdit is true', async () => {
      renderComponent({ canEdit: true })
      await userEvent.click(screen.getByTestId('apiCardMenu-my-api'))
      expect(screen.getByTestId('apiCardMenuEdit-my-api')).toBeInTheDocument()
      expect(screen.getByTestId('apiCardMenuDelete-my-api')).toBeInTheDocument()
    })

    it('hides edit and delete menu items when canEdit is false', async () => {
      renderComponent({ canEdit: false })
      await userEvent.click(screen.getByTestId('apiCardMenu-my-api'))
      expect(screen.queryByTestId('apiCardMenuEdit-my-api')).not.toBeInTheDocument()
      expect(screen.queryByTestId('apiCardMenuDelete-my-api')).not.toBeInTheDocument()
    })

    it('always shows the view item regardless of canEdit', async () => {
      renderComponent({ canEdit: false })
      await userEvent.click(screen.getByTestId('apiCardMenu-my-api'))
      expect(screen.getByTestId('apiCardMenuView-my-api')).toBeInTheDocument()
    })

    it('always shows the copy path item regardless of canEdit', async () => {
      renderComponent({ canEdit: false })
      await userEvent.click(screen.getByTestId('apiCardMenu-my-api'))
      expect(screen.getByTestId('apiCardMenuCopy-my-api')).toBeInTheDocument()
    })
  })

  describe('Navigation', () => {
    it('links the card to the view route', () => {
      renderComponent()
      expect(screen.getByTestId('apiCard-my-api')).toHaveAttribute('href', '/datasets/dataset-123/apis/my-api')
    })

    it('links the "view" menu item to the view route', async () => {
      renderComponent()
      await openMenu()
      expect(screen.getByTestId('apiCardMenuView-my-api')).toHaveAttribute('href', '/datasets/dataset-123/apis/my-api')
    })

    it('links the "edit" menu item to the edit route', async () => {
      renderComponent()
      await openMenu()
      expect(screen.getByTestId('apiCardMenuEdit-my-api')).toHaveAttribute(
        'href',
        '/datasets/dataset-123/apis/my-api?mode=edit',
      )
    })
  })

  describe('Unsaved-changes guard', () => {
    it('navigates directly when there are no unsaved changes', async () => {
      renderComponent()
      await openMenu()
      await userEvent.click(screen.getByTestId('apiCardMenuEdit-my-api'))
      expect(mockRequestNavigation).not.toHaveBeenCalled()
    })

    it('requests navigation instead of following the "edit" link when there are unsaved changes', async () => {
      mockHasUnsavedChanges = true
      renderComponent()
      await openMenu()
      await userEvent.click(screen.getByTestId('apiCardMenuEdit-my-api'))
      expect(mockRequestNavigation).toHaveBeenCalledWith('/datasets/dataset-123/apis/my-api?mode=edit')
    })

    it('requests navigation instead of following the card link when there are unsaved changes', async () => {
      mockHasUnsavedChanges = true
      renderComponent()
      await userEvent.click(screen.getByTestId('apiCard-my-api'))
      expect(mockRequestNavigation).toHaveBeenCalledWith('/datasets/dataset-123/apis/my-api')
    })
  })

  describe('Delete flow', () => {
    it('opens the delete confirmation modal when delete is clicked', async () => {
      renderComponent()
      await userEvent.click(screen.getByTestId('apiCardMenu-my-api'))
      await userEvent.click(screen.getByTestId('apiCardMenuDelete-my-api'))
      expect(screen.getByTestId('exitWarningModal')).toBeInTheDocument()
    })

    it('closes the modal without calling patchDataset when cancel is clicked', async () => {
      renderComponent()
      await userEvent.click(screen.getByTestId('apiCardMenu-my-api'))
      await userEvent.click(screen.getByTestId('apiCardMenuDelete-my-api'))
      fireEvent.click(screen.getByTestId('discardButton'))
      expect(screen.queryByTestId('exitWarningModal')).not.toBeInTheDocument()
      expect(mockPatchDataset).not.toHaveBeenCalled()
    })

    it('calls patchDataset with the remaining apis on confirm', async () => {
      const otherApi = makeApi({ id: 'api-2', name: 'Other API', slug: 'other-api', description: 'Other' })
      renderComponent({ existingApis: [defaultApi, otherApi] })
      await userEvent.click(screen.getByTestId('apiCardMenu-my-api'))
      await userEvent.click(screen.getByTestId('apiCardMenuDelete-my-api'))
      fireEvent.click(screen.getByTestId('confirmButton'))

      await waitFor(() => {
        expect(mockPatchDataset).toHaveBeenCalledWith(
          expect.objectContaining({
            id: 'dataset-123',
            namedApis: expect.arrayContaining([expect.objectContaining({ slug: 'other-api', name: 'Other API' })]),
          }),
        )
      })
    })

    it('does not include the deleted api in the patchDataset payload', async () => {
      const otherApi = makeApi({ id: 'api-2', name: 'Other API', slug: 'other-api' })
      renderComponent({ existingApis: [defaultApi, otherApi] })
      await userEvent.click(screen.getByTestId('apiCardMenu-my-api'))
      await userEvent.click(screen.getByTestId('apiCardMenuDelete-my-api'))
      fireEvent.click(screen.getByTestId('confirmButton'))

      await waitFor(() => {
        const namedApis = mockPatchDataset.mock.calls[0][0].namedApis as { slug: string }[]
        expect(namedApis.some(a => a.slug === 'my-api')).toBe(false)
      })
    })

    it('shows success toast and refreshes the page after successful delete', async () => {
      renderComponent()
      await userEvent.click(screen.getByTestId('apiCardMenu-my-api'))
      await userEvent.click(screen.getByTestId('apiCardMenuDelete-my-api'))
      fireEvent.click(screen.getByTestId('confirmButton'))

      await waitFor(() => {
        expect(toast.success).toHaveBeenCalled()
        expect(mockRefresh).toHaveBeenCalled()
      })
    })

    it('shows an error toast when patchDataset rejects', async () => {
      mockPatchDataset.mockRejectedValueOnce(new Error('network'))
      renderComponent()
      await userEvent.click(screen.getByTestId('apiCardMenu-my-api'))
      await userEvent.click(screen.getByTestId('apiCardMenuDelete-my-api'))
      fireEvent.click(screen.getByTestId('confirmButton'))

      await waitFor(() => {
        expect(toast.error).toHaveBeenCalled()
      })
    })
  })

  describe('Public API URL (/v1 scheme)', () => {
    const mockWriteText = vi.fn()

    beforeEach(() => {
      Object.defineProperty(navigator, 'clipboard', {
        value: { writeText: mockWriteText },
        configurable: true,
      })
    })

    it('displays the API path with the /v1 data-plane scheme', () => {
      renderComponent()
      // The gateway serves named APIs at /v1/datasets/{id}/{slug} (issue #1368).
      expect(screen.getByTestId('apiCard-my-api')).toHaveTextContent('/v1/datasets/dataset-123/my-api')
    })

    it('copies the backend-provided previewUrl verbatim when present', async () => {
      renderComponent({ api: makeApi({ previewUrl: 'https://api.example.com/v1/datasets/dataset-123/my-api' }) })
      await userEvent.click(screen.getByTestId('apiCardCopy-my-api'))
      expect(mockWriteText).toHaveBeenCalledWith('https://api.example.com/v1/datasets/dataset-123/my-api')
    })

    it('falls back to the /v1 path (not the pre-#1368 /datasets scheme) when previewUrl is missing', async () => {
      renderComponent({ api: makeApi({ previewUrl: undefined }) })
      await userEvent.click(screen.getByTestId('apiCardCopy-my-api'))
      expect(mockWriteText).toHaveBeenCalledWith(expect.stringContaining('/v1/datasets/dataset-123/my-api'))
    })
  })

  describe('Copy button (issue #2206)', () => {
    const mockWriteText = vi.fn().mockResolvedValue(undefined)

    beforeEach(() => {
      Object.defineProperty(navigator, 'clipboard', {
        value: { writeText: mockWriteText },
        configurable: true,
      })
    })

    // The button sits inside the card's <a>; without preventDefault the browser follows the
    // anchor and the detail view opens on top of the copy.
    it('prevents the card link default so copying does not open the detail view', async () => {
      renderComponent()
      const copyButton = screen.getByTestId('apiCardCopy-my-api')
      const click = createEvent.click(copyButton, { bubbles: true, cancelable: true })

      await act(async () => {
        fireEvent(copyButton, click)
      })

      expect(click.defaultPrevented).toBe(true)
    })

    it('does not trigger the unsaved-changes navigation guard when copying', async () => {
      mockHasUnsavedChanges = true
      renderComponent()
      await userEvent.click(screen.getByTestId('apiCardCopy-my-api'))
      expect(mockRequestNavigation).not.toHaveBeenCalled()
    })

    it('prevents the card link default when opening the card menu', () => {
      renderComponent()
      const menuButton = screen.getByTestId('apiCardMenu-my-api')
      const click = createEvent.click(menuButton, { bubbles: true, cancelable: true })

      fireEvent(menuButton, click)

      expect(click.defaultPrevented).toBe(true)
    })

    it('shows a success toast after copying', async () => {
      renderComponent()

      await userEvent.click(screen.getByTestId('apiCardCopy-my-api'))

      await waitFor(() => expect(toast.success).toHaveBeenCalled())
    })

    it('stays silent when clipboard access fails', async () => {
      mockWriteText.mockRejectedValueOnce(new Error('insecure context'))
      renderComponent()

      await userEvent.click(screen.getByTestId('apiCardCopy-my-api'))

      await waitFor(() => expect(mockWriteText).toHaveBeenCalled())
      expect(toast.success).not.toHaveBeenCalled()
    })

    it('exposes a translated accessible name', () => {
      renderComponent()
      expect(screen.getByTestId('apiCardCopy-my-api')).toHaveAttribute('aria-label', 'actions.copyPath')
    })
  })
})
