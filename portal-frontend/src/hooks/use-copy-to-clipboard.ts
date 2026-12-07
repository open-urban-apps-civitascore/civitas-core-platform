import { useCallback } from 'react'
import { toast } from 'sonner'

export const useCopyToClipboard = () =>
  useCallback(async (text: string, successMessage: string) => {
    try {
      await navigator.clipboard.writeText(text)
      toast.success(successMessage)
    } catch {
      // Clipboard access can fail in insecure contexts.
    }
  }, [])
