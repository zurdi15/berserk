<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'

import BkButton from '@/lib/BkButton.vue'
import BkCard from '@/lib/BkCard.vue'
import BkField from '@/lib/BkField.vue'

const { t } = useI18n()
const personOneRaw = ref('')
const personTwoRaw = ref('')
const cookedTotal = ref('')
const calculated = ref(false)

function positiveNumber(value: string): number {
  const parsed = Number(value.replace(',', '.'))
  return Number.isFinite(parsed) && parsed > 0 ? parsed : 0
}

const portions = computed(() => {
  const one = positiveNumber(personOneRaw.value)
  const two = positiveNumber(personTwoRaw.value)
  const cooked = positiveNumber(cookedTotal.value)
  const rawTotal = one + two
  if (!calculated.value || rawTotal <= 0 || cooked <= 0) return null
  return {
    one: cooked * one / rawTotal,
    two: cooked * two / rawTotal,
  }
})

function formatGrams(value: number): string {
  return `${Math.round(value * 10) / 10} g`
}

function calculate() {
  calculated.value = true
}
</script>

<template>
  <BkCard :title="$t('foodCalculator.title')">
    <div class="space-y-4">
      <p class="text-sm text-ink-muted">{{ t('foodCalculator.hint') }}</p>
      <div class="grid gap-3 sm:grid-cols-2">
        <BkField
          v-model="personOneRaw"
          type="number"
          min="0"
          :label="$t('foodCalculator.personOneRaw')"
          data-testid="food-person-one"
        />
        <BkField
          v-model="personTwoRaw"
          type="number"
          min="0"
          :label="$t('foodCalculator.personTwoRaw')"
          data-testid="food-person-two"
        />
      </div>
      <BkField
        v-model="cookedTotal"
        type="number"
        min="0"
        :label="$t('foodCalculator.cookedTotal')"
        :hint="$t('foodCalculator.cookedTotalHint')"
        data-testid="food-cooked-total"
      />
      <BkButton block data-testid="food-calculate" @click="calculate">
        {{ $t('foodCalculator.calculate') }}
      </BkButton>
      <div v-if="portions" class="grid gap-2 sm:grid-cols-2" data-testid="food-results">
        <div class="rounded-sm border border-line bg-stone p-3">
          <p class="text-sm text-ink-muted">{{ $t('foodCalculator.personOneResult') }}</p>
          <p class="bk-metric text-xl text-ink">{{ formatGrams(portions.one) }}</p>
        </div>
        <div class="rounded-sm border border-line bg-stone p-3">
          <p class="text-sm text-ink-muted">{{ $t('foodCalculator.personTwoResult') }}</p>
          <p class="bk-metric text-xl text-ink">{{ formatGrams(portions.two) }}</p>
        </div>
      </div>
    </div>
  </BkCard>
</template>
