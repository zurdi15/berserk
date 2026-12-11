import { toasts } from 'audhumla'

const KIND: Record<string, 'info' | 'error' | 'ember'> = { info: 'info', danger: 'error', warning: 'ember' }

/** What the toaster is showing, in the shape the specs read: id, kind and message. */
export function shownToasts() {
  return {
    get toasts() {
      return toasts.value.map((t) => ({ id: t.id, kind: KIND[t.tone] ?? 'info', message: t.title }))
    },
  }
}
