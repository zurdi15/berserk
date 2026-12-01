import { mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { describe, expect, it } from 'vitest'

import { createI18nInstance } from '@/i18n'
import FoodCalculator from '../FoodCalculator.vue'

function mountCalculator() {
  return mount(FoodCalculator, {
    global: { plugins: [createI18nInstance(), createPinia()] },
  })
}

describe('FoodCalculator', () => {
  it('shows disabled-looking result cards before the inputs are complete', () => {
    const wrapper = mountCalculator()

    expect(wrapper.get('[data-testid="food-results"]').text()).toContain('—')
    expect(wrapper.find('[data-testid="food-results"] .opacity-50').exists()).toBe(true)
  })

  it('splits the cooked weight in proportion to the raw amounts', async () => {
    const wrapper = mountCalculator()

    await wrapper.get('[data-testid="food-person-one"] input').setValue('200')
    await wrapper.get('[data-testid="food-person-two"] input').setValue('120')
    await wrapper.get('[data-testid="food-cooked-total"] input').setValue('640')

    expect(wrapper.get('[data-testid="food-results"]').text()).toContain('400 g')
    expect(wrapper.get('[data-testid="food-results"]').text()).toContain('240 g')
    expect(wrapper.get('[data-testid="food-total"]').text()).toContain('640 g')
    expect(wrapper.get('[data-testid="food-indicator"]').text()).toContain('Tú: 63%')
    expect(wrapper.get('[data-testid="food-indicator"]').text()).toContain('Pareja: 38%')
    expect(wrapper.get('[data-testid="food-share"]').attributes('disabled')).toBeUndefined()
  })

  it('updates the portions reactively after the initial values are complete', async () => {
    const wrapper = mountCalculator()

    await wrapper.get('[data-testid="food-person-one"] input').setValue('200')
    await wrapper.get('[data-testid="food-person-two"] input').setValue('100')
    await wrapper.get('[data-testid="food-cooked-total"] input').setValue('600')
    expect(wrapper.get('[data-testid="food-results"]').text()).toContain('400 g')

    await wrapper.get('[data-testid="food-person-two"] input').setValue('200')
    expect(wrapper.get('[data-testid="food-results"]').text()).toContain('300 g')
  })
})
