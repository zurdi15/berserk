import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('@/api/auth', () => ({
  getStatus: vi.fn(),
  me: vi.fn(),
  login: vi.fn(),
  logout: vi.fn(),
  bootstrap: vi.fn(),
  updateSettings: vi.fn(),
}))

import type { UserOut } from '@/api/auth'
import * as authApi from '@/api/auth'
import { ApiError } from '@/api/client'
import { useAuthStore } from '../auth'

const user: UserOut = { id: 1, username: 'thor', is_admin: true, locale: 'es', units: 'kg', timezone: 'Europe/Madrid' }

describe('auth store', () => {
  beforeEach(() => setActivePinia(createPinia()))

  it('init resolves session when cookie is valid', async () => {
    vi.mocked(authApi.getStatus).mockResolvedValue({ bootstrapped: true })
    vi.mocked(authApi.me).mockResolvedValue(user)
    const store = useAuthStore()
    await store.init()
    expect(store.ready).toBe(true)
    expect(store.isAuthenticated).toBe(true)
    expect(store.user?.username).toBe('thor')
  })

  it('init leaves user null on 401 without throwing', async () => {
    vi.mocked(authApi.getStatus).mockResolvedValue({ bootstrapped: true })
    vi.mocked(authApi.me).mockRejectedValue(new ApiError(401, 'not_authenticated'))
    const store = useAuthStore()
    await store.init()
    expect(store.ready).toBe(true)
    expect(store.isAuthenticated).toBe(false)
  })

  it('login sets the user', async () => {
    vi.mocked(authApi.login).mockResolvedValue(user)
    const store = useAuthStore()
    await store.login('thor', 'secret123')
    expect(store.isAuthenticated).toBe(true)
  })

  it('applies the user locale on session resolution', async () => {
    vi.mocked(authApi.getStatus).mockResolvedValue({ bootstrapped: true })
    vi.mocked(authApi.me).mockResolvedValue({ ...user, locale: 'en' })
    const store = useAuthStore()
    await store.init()
    const { i18n } = await import('@/i18n')
    expect(i18n.global.locale.value).toBe('en')
  })

  it('does not cache ready on non-401 init failure', async () => {
    vi.mocked(authApi.getStatus).mockRejectedValue(new ApiError(500, 'generic'))
    const store = useAuthStore()
    await expect(store.init()).rejects.toBeInstanceOf(ApiError)
    expect(store.ready).toBe(false)
    // recuperación: el siguiente init reintenta de verdad
    vi.mocked(authApi.getStatus).mockResolvedValue({ bootstrapped: true })
    vi.mocked(authApi.me).mockResolvedValue(user)
    await store.init()
    expect(store.ready).toBe(true)
  })

  it('logout goes on to close the provider session when the server says where', async () => {
    const assign = vi.spyOn(window.location, 'assign').mockImplementation(() => {})
    vi.mocked(authApi.logout).mockResolvedValue({ redirect: 'https://sso.example.com/logout?rd=https://app.example.com/' })
    await useAuthStore().logout()
    expect(assign).toHaveBeenCalledWith('https://sso.example.com/logout?rd=https://app.example.com/')
    assign.mockRestore()
  })

  it('in the app, closes it in the phone browser and asks to come back', async () => {
    const startSso = vi.fn().mockResolvedValue(undefined)
    ;(globalThis as { Capacitor?: unknown }).Capacitor = { isNativePlatform: () => true, Plugins: { BkOngoing: { startSso } } }
    vi.mocked(authApi.logout).mockResolvedValue({ redirect: 'https://sso.example.com/logout?rd=https://app.example.com/' })
    await useAuthStore().logout()
    const url = new URL(startSso.mock.calls[0]![0].url)
    expect(url.origin + url.pathname).toBe('https://sso.example.com/logout')
    expect(url.searchParams.get('rd')).toBe(`${window.location.origin}/api/v1/auth/oidc/logged-out`)
    delete (globalThis as { Capacitor?: unknown }).Capacitor
  })

  it('logout clears user-scoped stores to prevent cross-user state bleed', async () => {
    vi.mocked(authApi.logout).mockResolvedValue(undefined)
    const authStore = useAuthStore()
    authStore.user = user
    // Set up other stores with stale data
    const { useAthleteStore } = await import('../athlete')
    const { useActiveWorkoutStore } = await import('../activeWorkout')
    const { useWorkoutEditorStore } = await import('../workoutEditor')
    const athleteStore = useAthleteStore()
    const workoutStore = useActiveWorkoutStore()
    const editorStore = useWorkoutEditorStore()
    athleteStore.view({ id: 77, username: 'other', is_admin: false, locale: 'es', units: 'kg', timezone: 'UTC' })
    workoutStore.workout = { id: 4, date: '2026-08-06', ended_at: null, exercises: [], muscle_tag_ids: [] } as any
    workoutStore.lastRecords = [{ id: 9, kind: 'max_weight', value: 100 }] as any
    editorStore.workout = { id: 8, date: '2026-08-05', ended_at: '2026-08-05T12:00:00', exercises: [], muscle_tag_ids: [] } as any
    // Logout should clear all stores
    await authStore.logout()
    expect(authStore.user).toBeNull()
    expect(athleteStore.viewing).toBeNull()
    expect(workoutStore.workout).toBeNull()
    expect(workoutStore.lastRecords).toHaveLength(0)
    expect(editorStore.workout).toBeNull()
  })
})
