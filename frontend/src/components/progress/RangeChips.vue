<script setup lang="ts">
import { AuSegmented } from 'audhumla'
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'

import type { RangeKey } from './series'

// v0.24.0 (zurdi: "rango temporal en las gráficas"): 3M/6M/1A/Todo —
// compartido por el panel de Entrenos y la vista detalle por ejercicio.
// v-model plano: el filtrado real vive en series.ts::filterRange, este
// componente solo elige la clave (una opción de cuatro: AuSegmented).
defineProps<{ modelValue: RangeKey }>()
const emit = defineEmits<{ 'update:modelValue': [value: RangeKey] }>()

const { t } = useI18n()

const RANGES: RangeKey[] = ['3m', '6m', '1y', 'all']
const items = computed(() => RANGES.map((key) => ({ value: key, label: t(`progress.range.${key}`) })))
</script>

<template>
  <AuSegmented
    :model-value="modelValue"
    :items="items"
    :label="t('progress.range.label')"
    size="sm"
    data-testid="chart-range"
    @update:model-value="emit('update:modelValue', $event)"
  />
</template>
