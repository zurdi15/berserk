<script setup lang="ts">
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'

import BkCard from '@/lib/BkCard.vue'
import BkButton from '@/lib/BkButton.vue'
import BkField from '@/lib/BkField.vue'
import BkSelect from '@/lib/BkSelect.vue'
import BkTooltip from '@/lib/BkTooltip.vue'
import { useToastStore } from '@/stores/toast'

const { t } = useI18n()
const personOneRaw = ref('')
const personTwoRaw = ref('')
const cookedTotal = ref('')
const rounding = ref('5')
const toast = useToastStore()

const roundingOptions = [
  { value: '1', label: '1 g' },
  { value: '5', label: '5 g' },
  { value: '10', label: '10 g' },
  { value: '25', label: '25 g' },
]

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

const roundedPortions = computed(() => {
  if (!portions.value) return null
  const increment = Number(rounding.value)
  return {
    one: Math.round(portions.value.one / increment) * increment,
    two: Math.round(portions.value.two / increment) * increment,
  }
})

const percentages = computed(() => {
  const one = positiveNumber(personOneRaw.value)
  const two = positiveNumber(personTwoRaw.value)
  const total = one + two
  if (total <= 0) return { one: 50, two: 50 }
  return { one: one / total * 100, two: two / total * 100 }
})

function formatGrams(value: number): string {
  return `${Math.round(value * 10) / 10} g`
}

const shareText = computed(() => {
  if (!roundedPortions.value) return ''
  return `${t('foodCalculator.personOneResult')}: ${formatGrams(roundedPortions.value.one)} · ${t('foodCalculator.personTwoResult')}: ${formatGrams(roundedPortions.value.two)} · ${t('foodCalculator.totalResult')}: ${formatGrams(roundedPortions.value.one + roundedPortions.value.two)}`
})

async function shareOrCopy() {
  if (!shareText.value) return
  const text = `${shareText.value}`
  try {
    if (navigator.share) {
      await navigator.share({ title: t('foodCalculator.title'), text })
      return
    }
    await navigator.clipboard.writeText(text)
    toast.push('info', t('foodCalculator.shareSuccess'))
  } catch (error) {
    if (error instanceof DOMException && error.name === 'AbortError') return
    toast.push('error', t('foodCalculator.shareError'))
  }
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
      <BkSelect
        v-model="rounding"
        :label="$t('foodCalculator.rounding')"
        :options="roundingOptions"
        data-testid="food-rounding"
      />
      <div class="border-t border-line pt-4">
        <div class="grid gap-2 sm:grid-cols-2" data-testid="food-results">
          <div
            class="rounded-sm border p-3"
            :class="portions ? 'border-line bg-stone' : 'border-line/60 bg-stone/50 opacity-50'"
          >
            <p class="text-sm text-ink-muted">{{ $t('foodCalculator.personOneResult') }}</p>
            <p class="bk-metric text-xl text-ink">{{ roundedPortions ? formatGrams(roundedPortions.one) : '—' }}</p>
          </div>
          <div
            class="rounded-sm border p-3"
            :class="portions ? 'border-line bg-stone' : 'border-line/60 bg-stone/50 opacity-50'"
          >
            <p class="text-sm text-ink-muted">{{ $t('foodCalculator.personTwoResult') }}</p>
            <p class="bk-metric text-xl text-ink">{{ roundedPortions ? formatGrams(roundedPortions.two) : '—' }}</p>
          </div>
        </div>
        <div class="mt-3 space-y-1.5" :class="!portions && 'opacity-50'" data-testid="food-indicator">
          <div class="flex h-2 overflow-hidden rounded-full bg-line/50" aria-hidden="true">
            <div class="bg-aurora transition-all duration-300" :style="{ width: `${percentages.one}%` }" />
            <div class="bg-ember transition-all duration-300" :style="{ width: `${percentages.two}%` }" />
          </div>
          <div class="flex justify-between gap-2 text-xs text-ink-muted">
            <span>{{ $t('foodCalculator.personOneShare', { percent: Math.round(percentages.one) }) }}</span>
            <span>{{ $t('foodCalculator.personTwoShare', { percent: Math.round(percentages.two) }) }}</span>
          </div>
        </div>
        <div
          class="mt-3 flex items-center justify-between gap-3 rounded-sm border border-line bg-stone p-3"
          :class="!roundedPortions && 'opacity-50'"
          data-testid="food-total"
        >
          <div>
            <p class="text-sm text-ink-muted">{{ $t('foodCalculator.totalResult') }}</p>
            <p class="bk-metric text-xl text-ink">{{ roundedPortions ? formatGrams(roundedPortions.one + roundedPortions.two) : '—' }}</p>
          </div>
          <BkButton
            variant="soft"
            size="sm"
            :disabled="!roundedPortions"
            data-testid="food-share"
            @click="shareOrCopy"
          >
            {{ $t('foodCalculator.share') }}
          </BkButton>
        </div>
      </div>
    </div>
  </BkCard>
</template>
