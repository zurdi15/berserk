<script setup lang="ts">
import { computed, ref } from 'vue'

import BkCard from '@/lib/BkCard.vue'
import BkField from '@/lib/BkField.vue'
import BkTooltip from '@/lib/BkTooltip.vue'

const personOneRaw = ref('')
const personTwoRaw = ref('')
const cookedTotal = ref('')

function positiveNumber(value: string): number {
  const parsed = Number(value.replace(',', '.'))
  return Number.isFinite(parsed) && parsed > 0 ? parsed : 0
}

const portions = computed(() => {
  const one = positiveNumber(personOneRaw.value)
  const two = positiveNumber(personTwoRaw.value)
  const cooked = positiveNumber(cookedTotal.value)
  const rawTotal = one + two
  if (rawTotal <= 0 || cooked <= 0) return null
  return {
    one: cooked * one / rawTotal,
    two: cooked * two / rawTotal,
  }
})

function formatGrams(value: number): string {
  return `${Math.round(value * 10) / 10} g`
}
</script>

<template>
  <BkCard>
    <template #header>
      <div class="flex min-w-0 items-center gap-1.5">
        <h2 class="bk-title text-ink truncate">{{ $t('foodCalculator.title') }}</h2>
        <BkTooltip :text="$t('foodCalculator.info')">
          <span class="text-lg leading-none text-ink-muted" aria-hidden="true">ⓘ</span>
        </BkTooltip>
      </div>
    </template>
    <div class="space-y-4">
      <div class="grid gap-3 sm:grid-cols-2">
        <BkField
          v-model="personOneRaw"
          type="number"
          min="0"
          floating-label
          :label="$t('foodCalculator.personOneRaw')"
          data-testid="food-person-one"
        />
        <BkField
          v-model="personTwoRaw"
          type="number"
          min="0"
          floating-label
          :label="$t('foodCalculator.personTwoRaw')"
          data-testid="food-person-two"
        />
      </div>
      <BkField
        v-model="cookedTotal"
        type="number"
        min="0"
        floating-label
        :label="$t('foodCalculator.cookedTotal')"
        data-testid="food-cooked-total"
      />
      <div class="border-t border-line pt-4">
        <div class="grid gap-2 sm:grid-cols-2" data-testid="food-results">
          <div
            class="rounded-sm border p-3"
            :class="portions ? 'border-line bg-stone' : 'border-line/60 bg-stone/50 opacity-50'"
          >
            <p class="text-sm text-ink-muted">{{ $t('foodCalculator.personOneResult') }}</p>
            <p class="bk-metric text-xl text-ink">{{ portions ? formatGrams(portions.one) : '—' }}</p>
          </div>
          <div
            class="rounded-sm border p-3"
            :class="portions ? 'border-line bg-stone' : 'border-line/60 bg-stone/50 opacity-50'"
          >
            <p class="text-sm text-ink-muted">{{ $t('foodCalculator.personTwoResult') }}</p>
            <p class="bk-metric text-xl text-ink">{{ portions ? formatGrams(portions.two) : '—' }}</p>
          </div>
        </div>
      </div>
    </div>
  </BkCard>
</template>
