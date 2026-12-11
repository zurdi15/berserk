<script setup lang="ts">
import { AuStepper, en, es, provideAudhumlaLocale } from 'audhumla'
import { useI18n } from 'vue-i18n'

// Piel de Berserk sobre el stepper de Audhumla: la lógica (mantener pulsado repite,
// pointercancel corta, entrada directa con coma o punto, clamp sin cuantizar al paso)
// vive en la librería; aquí solo el aspecto — losa con borde, radio redondo, el "+" en
// aurora — y el tacto de siempre: repite sin espera y los botones no se apagan en el límite.
//
// size="compact" para el cajón de series (dos steppers a la vez en grid-cols-2); `display`
// sustituye solo lo que se pinta, no lo que se maneja; `editable` abre un input numérico.
withDefaults(
  defineProps<{
    modelValue: number
    step?: number
    min?: number
    max?: number
    suffix?: string
    size?: 'md' | 'compact'
    display?: string
    editable?: boolean
  }>(),
  { step: 1, min: 0, max: 999, suffix: undefined, size: 'md', display: undefined, editable: false },
)
defineEmits<{ 'update:modelValue': [value: number] }>()

// Los nombres accesibles de los botones siguen siendo los de Berserk ("Reducir", "Aumentar").
const { t, locale } = useI18n()
provideAudhumlaLocale(() => ({
  ...(locale.value === 'en' ? en : es),
  increase: t('common.increase'),
  decrease: t('common.decrease'),
  editValue: t('common.edit'),
}))
</script>

<template>
  <AuStepper
    :model-value="modelValue"
    :step="step"
    :min="min"
    :max="max"
    :suffix="suffix"
    :size="size"
    :display="display"
    :editable="editable"
    :repeat-delay="0"
    :repeat-interval="140"
    :disable-at-limits="false"
    button-class="bk-press bk-slab rounded-md bg-stone [&_svg]:stroke-2"
    figure-class="bk-metric"
    @update:model-value="$emit('update:modelValue', $event)"
  />
</template>
