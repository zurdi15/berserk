<script setup lang="ts">
import { AuButton, AuEmptyState } from 'audhumla'
import BkRune from './BkRune.vue'
import type { RuneName } from './runes'

// item 10: primitiva de vacío UNIFICADA — rune + mensaje + botón de acción
// OPCIONAL directamente debajo (variante primary). actionLabel ausente =
// mismo comportamiento de siempre (solo rune+mensaje); el slot por defecto
// sigue disponible para contenido extra que ningún consumidor usa hoy.
const props = withDefaults(
  defineProps<{ rune?: RuneName; message: string; actionLabel?: string; actionTestid?: string }>(),
  { rune: 'berserk' },
)
const emit = defineEmits<{ action: [] }>()
</script>

<template>
  <AuEmptyState :title="message">
    <template #illustration>
      <div class="flex h-20 w-20 items-center justify-center rounded-full bg-surface-sunken">
        <BkRune :name="rune" :size="40" carve class="text-ink-faint" />
      </div>
    </template>
    <template v-if="actionLabel || $slots.default" #actions>
      <AuButton
        v-if="actionLabel"
        variant="primary"
        :data-testid="props.actionTestid ?? 'empty-action-btn'"
        @click="emit('action')"
      >
        {{ actionLabel }}
      </AuButton>
      <slot />
    </template>
  </AuEmptyState>
</template>
