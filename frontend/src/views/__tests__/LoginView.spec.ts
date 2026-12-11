import { mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'

const push = vi.fn()
const replace = vi.fn()
const query: Record<string, string> = {}
vi.mock('vue-router', () => ({
  useRouter: () => ({ push, replace }),
  useRoute: () => ({ query }),
}))

import { createI18nInstance } from '@/i18n'
import { useAuthStore } from '@/stores/auth'
import * as authApi from '@/api/auth'
import LoginView from '../LoginView.vue'

function build() {
  return mount(LoginView, {
    global: { plugins: [createI18nInstance()] },
  })
}

describe('LoginView', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    push.mockClear()
    replace.mockClear()
    delete query.sso
    delete query.app_code
    delete (globalThis as { Capacitor?: unknown }).Capacitor
    vi.restoreAllMocks()
    localStorage.clear()
  })

  it('fits one viewport and never opts out of scroll', () => {
    const root = build().get('main')
    expect(root.classes()).toContain('min-h-dvh')
    expect(root.classes()).not.toContain('overflow-hidden')
  })

  it('renders the app icon, its name and the login form', () => {
    const wrapper = build()
    expect(wrapper.get('img').attributes('src')).toContain('svg')
    expect(wrapper.get('h1').text()).toBe('Berserk')
    expect(wrapper.find('form').exists()).toBe(true)
    expect(wrapper.findAll('input')).toHaveLength(2)
  })

  it('offers SSO next to the form when the server has it', () => {
    useAuthStore().sso = true
    const wrapper = build()
    expect(wrapper.find('form').exists()).toBe(true)
    expect(wrapper.find('[data-testid="sso-btn"]').exists()).toBe(true)
  })

  it('shows only the SSO button when password login is off', () => {
    const auth = useAuthStore()
    auth.sso = true
    auth.passwordLogin = false
    const wrapper = build()
    expect(wrapper.find('form').exists()).toBe(false)
    expect(wrapper.find('[data-testid="sso-btn"]').exists()).toBe(true)
  })

  it('hides SSO when the server does not have it', () => {
    expect(build().find('[data-testid="sso-btn"]').exists()).toBe(false)
  })

  it('explains why SSO sent the user back', () => {
    query.sso = 'unknown_user'
    expect(build().get('[role="alert"]').text()).toContain('SSO')
  })

  it('in the app, opens SSO in the phone browser with an S256 challenge', async () => {
    const startSso = vi.fn().mockResolvedValue(undefined)
    ;(globalThis as { Capacitor?: unknown }).Capacitor = {
      isNativePlatform: () => true,
      Plugins: { BkOngoing: { startSso } },
    }
    useAuthStore().sso = true
    await build().get('[data-testid="sso-btn"]').trigger('click')
    await vi.waitFor(() => expect(startSso).toHaveBeenCalled())

    const url = new URL(startSso.mock.calls[0]![0].url)
    const verifier = localStorage.getItem('bk:sso-verifier')!
    const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(verifier))
    expect(url.pathname).toBe('/api/v1/auth/oidc/login')
    expect(url.searchParams.get('app_challenge')).toBe(Buffer.from(digest).toString('base64url'))
  })

  it('exchanges the code the app comes back with and goes in', async () => {
    const exchange = vi.spyOn(authApi, 'exchangeAppSso').mockResolvedValue(undefined)
    vi.spyOn(authApi, 'me').mockResolvedValue({ id: 1, username: 'z', is_admin: false, locale: 'es', units: 'kg', timezone: 'Europe/Madrid' })
    localStorage.setItem('bk:sso-verifier', 'secreto')
    query.app_code = 'abc'
    build()
    await vi.waitFor(() => expect(replace).toHaveBeenCalledWith({ name: 'today' }))
    expect(exchange).toHaveBeenCalledWith('abc', 'secreto')
    expect(localStorage.getItem('bk:sso-verifier')).toBeNull()
  })

  it('stays on the login and says so when the code is rejected', async () => {
    vi.spyOn(authApi, 'exchangeAppSso').mockRejectedValue(new Error('401'))
    query.app_code = 'abc'
    const wrapper = build()
    await vi.waitFor(() => expect(wrapper.find('[role="alert"]').exists()).toBe(true))
    expect(replace).not.toHaveBeenCalled()
  })
})
