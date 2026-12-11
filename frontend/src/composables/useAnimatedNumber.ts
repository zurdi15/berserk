import { useAnimatedNumber as animate, type UseAnimatedNumberOptions } from 'audhumla'
import type { MaybeRefOrGetter, Ref } from 'vue'

import { core } from '@/tokens'

// Count-up de Audhumla con la duración por defecto de los tokens de Berserk
// (la misma que BkCelebration), para que los números y la celebración respiren igual.
export function useAnimatedNumber(
  source: MaybeRefOrGetter<number | null | undefined>,
  options: UseAnimatedNumberOptions = {},
): Readonly<Ref<number | null>> {
  return animate(source, { duration: parseInt(core.dur[4], 10), ...options })
}
