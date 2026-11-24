import { Autocomplete } from '@base-ui/react/autocomplete'
import { ComponentProps, useState } from 'react'

import { Input } from '@/components/ui/input'

type SuggestionInputProps = Omit<ComponentProps<typeof Input>, 'value' | 'onChange'> & {
  value: string
  suggestions: readonly string[]
  onValueChange: (value: string) => void
}

// A free-text input that offers suggestions; any typed text stays valid.
export const SuggestionInput = (props: SuggestionInputProps) => {
  const { value, suggestions, onValueChange, ...inputProps } = props
  const [isOpen, setIsOpen] = useState(false)
  const matches = suggestions.filter(suggestion => suggestion.toLowerCase().includes(value.trim().toLowerCase()))

  // Closed without a match, because an open popup hides the rest of the page from screen readers.
  return (
    <Autocomplete.Root
      items={suggestions}
      filteredItems={matches}
      value={value}
      onValueChange={onValueChange}
      open={isOpen && matches.length > 0}
      onOpenChange={setIsOpen}
      openOnInputClick
    >
      <Autocomplete.Input render={<Input {...inputProps} />} />
      <Autocomplete.Portal>
        <Autocomplete.Positioner sideOffset={6} align="start" className="isolate z-50">
          <Autocomplete.Popup className="max-h-96 w-(--anchor-width) overflow-hidden rounded-md bg-popover text-popover-foreground shadow-md ring-1 ring-foreground/10">
            <Autocomplete.List className="scroll-py-1 overflow-y-auto p-1">
              {(suggestion: string) => (
                <Autocomplete.Item
                  key={suggestion}
                  value={suggestion}
                  className="flex w-full cursor-default items-center rounded-sm px-2 py-1.5 text-sm outline-hidden select-none data-highlighted:bg-accent data-highlighted:text-accent-foreground"
                >
                  {suggestion}
                </Autocomplete.Item>
              )}
            </Autocomplete.List>
          </Autocomplete.Popup>
        </Autocomplete.Positioner>
      </Autocomplete.Portal>
    </Autocomplete.Root>
  )
}
