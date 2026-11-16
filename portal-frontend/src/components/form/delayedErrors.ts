import { SERVER_ERROR_TYPE } from '@/utils/form'

interface DelayedErrorInput {
  isDelayed: boolean
  isTouched: boolean
  errorType?: string
}

export const isDelayedErrorShown = ({ isDelayed, isTouched, errorType }: DelayedErrorInput) =>
  !isDelayed || isTouched || errorType === SERVER_ERROR_TYPE
