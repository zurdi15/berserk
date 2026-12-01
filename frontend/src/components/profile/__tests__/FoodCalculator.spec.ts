import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'

import { createI18nInstance } from '@/i18n'
import FoodCalculator from '../FoodCalculator.vue'

describe('FoodCalculator', () => {
  it('splits the cooked weight in proportion to the raw amounts', async () => {
    const wrapper = mount(FoodCalculator, {
      global: { plugins: [createI18nInstance()] },
    })

    await wrapper.get('[data-testid="food-person-one"] input').setValue('200')
    await wrapper.get('[data-testid="food-person-two"] input').setValue('120')
    await wrapper.get('[data-testid="food-cooked-total"] input').setValue('640')
    await wrapper.get('[data-testid="food-calculate"]').trigger('click')

    expect(wrapper.get('[data-testid="food-results"]').text()).toContain('400 g')
    expect(wrapper.get('[data-testid="food-results"]').text()).toContain('240 g')
  })
})
