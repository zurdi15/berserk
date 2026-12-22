import { DOMWrapper, flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

const push = vi.fn()
const routeParams: Record<string, unknown> = { id: '4' }
vi.mock('vue-router', () => ({
  useRouter: () => ({ push }),
  useRoute: () => ({ params: routeParams }),
}))

const exerciseFixture = {
  id: 5,
  name_es: 'Press banca',
  name_en: 'Bench press',
  measurement: 'strength' as const,
  owner_id: null,
  muscle_groups: [{ muscle_group_id: 1, is_primary: true }],
}
const muscleGroupsFixture = [
  { id: 1, slug: 'chest', name_es: 'Pecho', name_en: 'Chest', owner_id: null },
]

vi.mock('@/api/domain', () => ({
  listExercises: vi.fn(async () => [exerciseFixture]),
  listMuscleGroups: vi.fn(async () => muscleGroupsFixture),
  getWorkout: vi.fn(),
  logSet: vi.fn(),
  updateSet: vi.fn(),
  deleteSet: vi.fn(),
  addWorkoutExercise: vi.fn(),
  removeWorkoutExercise: vi.fn(),
  reorderWorkoutExercises: vi.fn(),
  updateWorkoutExercise: vi.fn(),
  getExerciseHistory: vi.fn(async () => null),
  updateWorkout: vi.fn(),
  createRoutine: vi.fn(),
  deleteRoutine: vi.fn(),
  replaceRoutineExercises: vi.fn(),
}))

import * as domain from '@/api/domain'
import { createI18nInstance } from '@/i18n'
import { shownToasts } from '@/test/toasts'
import { useWorkoutEditorStore } from '@/stores/workoutEditor'
import WorkoutEditView from '../WorkoutEditView.vue'

const workoutFixture = {
  id: 4,
  date: '2026-07-20',
  started_at: '2026-07-20T12:00:00',
  ended_at: '2026-07-20T12:00:00',
  routine_id: null,
  note: null,
  feeling: null,
  stretched: false,
  exercises: [{ id: 20, exercise_id: 5, position: 0, note: null, rest_seconds: null, sets: [] }],
  muscle_tag_ids: [],
}

function build() {
  return mount(WorkoutEditView, {
    global: { plugins: [createI18nInstance()] },
    attachTo: document.body,
  })
}

// BkSheet (el cajón de SetForm, ver WorkoutExerciseCard) teletransporta a
// document.body: hay que abrirlo con un click real y buscar el form ahí
async function openDrawerAndGetForm(wrapper: VueWrapper): Promise<DOMWrapper<HTMLFormElement>> {
  await wrapper.find('[data-testid="add-set-20"]').trigger('click')
  await flushPromises()
  const form = document.body.querySelector('form')
  expect(form).not.toBeNull()
  return new DOMWrapper(form as HTMLFormElement)
}

describe('WorkoutEditView', () => {
  let wrapper: VueWrapper | null = null

  beforeEach(() => {
    setActivePinia(createPinia())
    push.mockClear()
    routeParams.id = '4'
    vi.mocked(domain.getWorkout).mockResolvedValue(workoutFixture as never)
    vi.mocked(domain.getExerciseHistory).mockResolvedValue(null as never)
  })

  afterEach(() => {
    wrapper?.unmount()
    wrapper = null
    document.body.innerHTML = ''
  })

  // item 14 (v0.4.3, zurdi): modelo de scroll interno — la raíz es su
  // v0.5.0 (modelo de scroll único): la raíz FLUYE contra <main>
  it('v0.5.0: the root flows against <main> (no bounded-scroll classes)', async () => {
    wrapper = build()
    await flushPromises()
    expect(wrapper.classes()).not.toContain('h-full')
    expect(wrapper.classes()).not.toContain('overflow-y-auto')
    expect(wrapper.classes()).toContain('bk-stagger')
  })

  it('loads the workout by the :id route param on mount', async () => {
    wrapper = build()
    await flushPromises()

    expect(domain.getWorkout).toHaveBeenCalledWith(4)
    expect(wrapper.text()).toContain('Press banca')
  })

  it('logs a set through workoutEditor.logSet with the full SetIn payload via the drawer', async () => {
    vi.mocked(domain.logSet).mockResolvedValue({
      set: { id: 101, set_number: 1, reps: 8, weight_kg: 20, duration_seconds: null, distance_m: null, is_warmup: false, rpe: null, completed_at: 'x' },
      new_records: [],
    } as never)

    wrapper = build()
    await flushPromises()
    const form = await openDrawerAndGetForm(wrapper)

    await form.trigger('submit')
    await flushPromises()

    expect(domain.logSet).toHaveBeenCalledWith(
      4,
      20,
      expect.objectContaining({ is_warmup: false, reps: expect.any(Number), weight_kg: expect.any(Number) }),
    )
  })

  it('never shows BkCelebration, and toasts the retro-PR count instead when logging a set produces new records', async () => {
    vi.mocked(domain.logSet).mockResolvedValue({
      set: { id: 101, set_number: 1, reps: 8, weight_kg: 100, duration_seconds: null, distance_m: null, is_warmup: false, rpe: null, completed_at: 'x' },
      new_records: [
        { id: 9, exercise_id: 5, kind: 'max_weight', value: 100, achieved_at: '2026-07-20T12:00:00' },
        { id: 10, exercise_id: 5, kind: 'est_1rm', value: 100, achieved_at: '2026-07-20T12:00:00' },
      ],
    } as never)
    const toast = shownToasts()

    wrapper = build()
    await flushPromises()
    expect(wrapper.findComponent({ name: 'BkCelebration' }).exists()).toBe(false)

    const form = await openDrawerAndGetForm(wrapper)
    await form.trigger('submit')
    await flushPromises()

    expect(wrapper.findComponent({ name: 'BkCelebration' }).exists()).toBe(false)
    expect(toast.toasts.some((t) => t.message === 'Récords recalculados: 2')).toBe(true)
  })

  it('does not toast when logging a set produces no new records', async () => {
    vi.mocked(domain.logSet).mockResolvedValue({
      set: { id: 101, set_number: 1, reps: 8, weight_kg: 20, duration_seconds: null, distance_m: null, is_warmup: false, rpe: null, completed_at: 'x' },
      new_records: [],
    } as never)
    const toast = shownToasts()

    wrapper = build()
    await flushPromises()
    const form = await openDrawerAndGetForm(wrapper)

    await form.trigger('submit')
    await flushPromises()

    expect(toast.toasts).toHaveLength(0)
  })

  it('item 9: shows the neon pulse on a successful log (no PR celebration ever competes here)', async () => {
    vi.mocked(domain.logSet).mockResolvedValue({
      set: { id: 101, set_number: 1, reps: 8, weight_kg: 20, duration_seconds: null, distance_m: null, is_warmup: false, rpe: null, completed_at: 'x' },
      new_records: [],
    } as never)

    wrapper = build()
    await flushPromises()
    const form = await openDrawerAndGetForm(wrapper)

    expect(document.body.querySelector('[data-testid="neon-pulse"]')).toBeNull()

    await form.trigger('submit')
    await flushPromises()

    expect(document.body.querySelector('[data-testid="neon-pulse"]')).not.toBeNull()
  })

  it('fix M4: a second log while the first pulse is still "animating" retriggers a fresh pulse (new DOM node)', async () => {
    vi.mocked(domain.logSet).mockResolvedValue({
      set: { id: 101, set_number: 1, reps: 8, weight_kg: 20, duration_seconds: null, distance_m: null, is_warmup: false, rpe: null, completed_at: 'x' },
      new_records: [],
    } as never)

    wrapper = build()
    await flushPromises()
    let form = await openDrawerAndGetForm(wrapper)
    await form.trigger('submit')
    await flushPromises()

    const firstPulseEl = document.body.querySelector('[data-testid="neon-pulse"]')
    expect(firstPulseEl).not.toBeNull()

    // segundo logueo sin que el primer pulso haya emitido 'done' todavía
    form = await openDrawerAndGetForm(wrapper)
    await form.trigger('submit')
    await flushPromises()

    const secondPulseEl = document.body.querySelector('[data-testid="neon-pulse"]')
    expect(secondPulseEl).not.toBeNull()
    expect(secondPulseEl).not.toBe(firstPulseEl)
  })

  it('edits the workout date through BkDateField, calling workoutEditor.patch', async () => {
    vi.mocked(domain.updateWorkout).mockResolvedValue({ ...workoutFixture, date: '2026-07-25' } as never)

    wrapper = build()
    await flushPromises()

    const dateTrigger = wrapper.get('button[aria-haspopup="dialog"]')
    await dateTrigger.trigger('click')
    await flushPromises()

    const day25 = document.querySelector('button[data-day="20260725"]') as HTMLElement
    expect(day25).not.toBeUndefined()
    day25.dispatchEvent(new MouseEvent('click', { bubbles: true }))
    await flushPromises()

    expect(domain.updateWorkout).toHaveBeenCalledWith(4, { date: '2026-07-25' })
  })

  describe('item 5 (post-0.3.0): editable retro timing', () => {
    it('shows the start-time/duration row and the derived range for a FINISHED workout (TZ Europe/Madrid, CEST: 12:00 UTC displays as 14:00 local)', async () => {
      wrapper = build()
      await flushPromises()

      const timeTrigger = wrapper.findAll('button[aria-haspopup="dialog"]')[1]
      expect(timeTrigger.text()).toContain('14:00')
      const range = wrapper.get('[data-testid="workout-time-range"]')
      expect(range.text()).toBe('14:00 → 14:00')
    })

    it('hides the timing row entirely for a workout that is not finished yet (defensive: this editor never actually sees one)', async () => {
      vi.mocked(domain.getWorkout).mockResolvedValue({ ...workoutFixture, ended_at: null } as never)

      wrapper = build()
      await flushPromises()

      expect(wrapper.findAll('button[aria-haspopup="dialog"]')).toHaveLength(1) // solo la fecha
      expect(wrapper.find('[data-testid="workout-time-range"]').exists()).toBe(false)
    })

    it('picking a new start time (DOM-real) sends the UTC-converted started_time to workoutEditor.patch', async () => {
      // Madrid en julio es CEST (UTC+2): elegir "09:00" local sin cruzar
      // medianoche debe mandar "07:00" UTC, sin tocar la fecha
      vi.mocked(domain.updateWorkout).mockResolvedValue(
        { ...workoutFixture, started_at: '2026-07-20T07:00:00' } as never,
      )

      wrapper = build()
      await flushPromises()

      const timeTrigger = wrapper.findAll('button[aria-haspopup="dialog"]')[1]
      await timeTrigger.trigger('click')
      await flushPromises()

      const [hourList, minuteList] = document.querySelectorAll('[role="listbox"]')
      const hour09 = Array.from(hourList.querySelectorAll('[role="option"]')).find((o) => o.textContent === '09')!
      const minute00 = Array.from(minuteList.querySelectorAll('[role="option"]')).find((o) => o.textContent === '00')!
      hour09.dispatchEvent(new MouseEvent('click', { bubbles: true }))
      minute00.dispatchEvent(new MouseEvent('click', { bubbles: true }))
      const applyBtn = Array.from(document.querySelectorAll('button')).find((b) => b.textContent?.trim() === 'Apply') as HTMLElement
      applyBtn.click()
      await flushPromises()

      expect(domain.updateWorkout).toHaveBeenCalledWith(4, { started_time: '07:00' })
    })

    it('picking a start time that crosses midnight in UTC also sends the corrected date in the same patch', async () => {
      // "01:00" local (CEST +2) el 2026-07-20 es "2026-07-19T23:00" UTC —
      // un día antes: el patch debe llevar TAMBIÉN esa fecha corregida
      vi.mocked(domain.updateWorkout).mockResolvedValue(workoutFixture as never)

      wrapper = build()
      await flushPromises()

      const timeTrigger = wrapper.findAll('button[aria-haspopup="dialog"]')[1]
      await timeTrigger.trigger('click')
      await flushPromises()

      const [hourList, minuteList] = document.querySelectorAll('[role="listbox"]')
      const hour01 = Array.from(hourList.querySelectorAll('[role="option"]')).find((o) => o.textContent === '01')!
      const minute00 = Array.from(minuteList.querySelectorAll('[role="option"]')).find((o) => o.textContent === '00')!
      hour01.dispatchEvent(new MouseEvent('click', { bubbles: true }))
      minute00.dispatchEvent(new MouseEvent('click', { bubbles: true }))
      const applyBtn = Array.from(document.querySelectorAll('button')).find((b) => b.textContent?.trim() === 'Apply') as HTMLElement
      applyBtn.click()
      await flushPromises()

      expect(domain.updateWorkout).toHaveBeenCalledWith(4, { date: '2026-07-19', started_time: '23:00' })
    })

    it('changing the duration stepper debounces and calls workoutEditor.patch with duration_minutes', async () => {
      vi.useFakeTimers()
      // este mock acumula llamadas de tests anteriores en el mismo archivo
      // (no hay un mockClear() global en beforeEach) — se limpia aquí porque
      // este es el único test que afirma "todavía NO se ha llamado"
      vi.mocked(domain.updateWorkout).mockClear()
      vi.mocked(domain.updateWorkout).mockResolvedValue(workoutFixture as never)

      wrapper = build()
      await flushPromises()

      // stepper compacto de duración: segundo par de botones -/+ del bloque
      // (el primero es el de horas del BkTimeField)
      const stepperButtons = document.body.querySelectorAll('[aria-label="Increase"]')
      const durationPlus = stepperButtons[stepperButtons.length - 1] as HTMLElement
      durationPlus.dispatchEvent(new PointerEvent('pointerdown'))
      durationPlus.dispatchEvent(new PointerEvent('pointerup'))
      await flushPromises()

      expect(domain.updateWorkout).not.toHaveBeenCalled()

      await vi.advanceTimersByTimeAsync(600)

      expect(domain.updateWorkout).toHaveBeenCalledWith(4, { duration_minutes: 5 })

      vi.useRealTimers()
    })
  })

  it('redirects to the calendar and toasts when the workout fails to load (e.g. not found)', async () => {
    vi.mocked(domain.getWorkout).mockRejectedValueOnce(new Error('not_found'))

    wrapper = build()
    await flushPromises()

    expect(push).toHaveBeenCalledWith({ name: 'calendar' })
  })

  describe('item 4: derived muscle groups are read-only', () => {
    it('renders the group as a span, not an interactive button, from muscle_tag_ids', async () => {
      vi.mocked(domain.getWorkout).mockResolvedValue({ ...workoutFixture, muscle_tag_ids: [1] } as never)

      wrapper = build()
      await flushPromises()

      const tag = wrapper.get('[data-testid="muscle-tag-1"]')
      expect(tag.element.tagName).toBe('SPAN')
      expect(tag.text()).toBe('Pecho')
    })

    it('renders nothing when muscle_tag_ids is empty', async () => {
      wrapper = build()
      await flushPromises()

      expect(wrapper.find('[data-testid^="muscle-tag-"]').exists()).toBe(false)
    })
  })

  describe('item 8: stretched toggle', () => {
    it('toggles via workoutEditor.patch', async () => {
      vi.mocked(domain.updateWorkout).mockResolvedValue({ ...workoutFixture, stretched: true } as never)

      wrapper = build()
      await flushPromises()

      const toggle = wrapper.get('[data-testid="stretched-toggle"]')
      expect((toggle.element as HTMLInputElement).checked).toBe(false)

      await toggle.trigger('click')
      await flushPromises()

      expect(domain.updateWorkout).toHaveBeenCalledWith(4, { stretched: true })
      expect((toggle.element as HTMLInputElement).checked).toBe(true)
    })
  })

  describe('item 5: save as routine', () => {
    it('the header trigger opens SaveAsRoutineSheet with the loaded workout', async () => {
      wrapper = build()
      await flushPromises()

      await wrapper.find('[data-testid="save-as-routine-btn"]').trigger('click')
      await flushPromises()

      const sheet = document.body.querySelector('[data-testid="save-as-routine-sheet"]')
      expect(sheet).not.toBeNull()
      const input = sheet?.querySelector('input') as HTMLInputElement
      expect(input.value).toBe('Entreno 2026-07-20')
    })
  })
})
