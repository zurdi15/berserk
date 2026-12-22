<script setup lang="ts">
import { AuButton, AuCard, AuCheckbox, AuDialog, AuStepper } from 'audhumla'
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'

import type {
  ExerciseHistoryOut,
  ExerciseOut,
  MuscleGroupOut,
  PersonalRecordOut,
  RoutineOut,
  SetIn,
  SetOut,
  WorkoutExerciseOut,
} from '@/api/domain'
import { primaryRune as resolvePrimaryRune } from '@/lib/runeResolve'
import { exerciseName } from '@/components/routines/exerciseName'
import { toastApiError } from '@/utils/apiErrors'
import { useRestTimerStore } from '@/stores/restTimer'
import { exerciseImageUrl } from '@/api/domain'
import { runeDataUrl } from '@/utils/runeImage'
import {
  cancelNativeCardioEndAlarm,
  onWearExerciseCommand,
  onWearTimerCancelled,
  scheduleNativeCardioEndAlarm,
  startNativeCardioCountdown,
  stopNativeCardioCountdown,
  syncWearExercise,
  syncWearTimer,
  type WearExerciseSync,
  type WearLoadMode,
  type WearSetTweak,
  type WearStopReason,
} from '@/utils/nativeShell'
import { showTimerNotification } from '@/utils/timerNotification'
import {
  clearPersistedCardioCountdown,
  getPersistedCardioCountdown,
  setPersistedCardioCountdown,
  type PersistedCardioCountdown,
} from '@/utils/uiPrefs'
import { displayToKg, formatLoad, kgToDisplay } from '@/utils/units'
import BkMedia from '@/lib/BkMedia.vue'
import BkRune from '@/lib/BkRune.vue'
import type { RuneName } from '@/lib/runes'
import { cancelWebPushTimer, scheduleWebPushTimer } from '@/utils/webPush'

import CardioCountdown from './CardioCountdown.vue'
import CardioStartSheet from './CardioStartSheet.vue'
import { formatDuration } from './duration'
import { REST_MAX_SECONDS, REST_MIN_SECONDS, REST_PRESETS, REST_STEP_SECONDS, restFor } from './rest'
import { suggestNextLoad } from './progression'
import { resolveNewSetDefaults } from './setDefaults'
import { LEVEL_UI, LOAD_MIN, WEIGHT_UI } from './loadSteps'
import { formatHistorySetLines } from './setHistoryFormat'
import SetForm from './SetForm.vue'
import WarmupIcon from './WarmupIcon.vue'
import type { WorkoutActions } from './workoutActions'

const props = withDefaults(
  defineProps<{
    workoutExercise: WorkoutExerciseOut
    exercise?: ExerciseOut
    muscleGroups?: MuscleGroupOut[]
    routines?: RoutineOut[]
    // solo hace falta para el cálculo del descanso (ver rest.ts); null en el
    // editor retroactivo, donde restEnabled ya lo deja sin usar
    routineId?: number | null
    exerciseIds: number[]
    units?: 'kg' | 'lb'
    locale?: string
    // store-agnóstico (round 8): quien monta la tarjeta decide si las
    // acciones van contra activeWorkout (entreno en vivo) o workoutEditor
    // (edición retroactiva) — ver workoutActions.ts
    actions: WorkoutActions
    // el descanso post-serie (y su control, item 11) es un concepto de
    // entreno EN VIVO: el editor retroactivo no lo quiere (no hay nada de
    // lo que "descansar" editando historial, ni countdown de cardio con
    // sentido — ver el prop `live` de abajo)
    restEnabled?: boolean
    // v0.9.4: "¿es el entreno EN VIVO?" separado de restEnabled — antes el
    // countdown de cardio colgaba de restEnabled, así que apagar el toggle
    // de descanso automático también escondía "Empezar". Con el descanso
    // fuera de cardio (zurdi) esa carambola ya no tiene ninguna lógica:
    // WorkoutView deja el default (true) y el editor retroactivo pasa false
    live?: boolean
    // v0.3.2 CARDIO-COUNTDOWN PERSISTENCE: id del entreno activo — hace
    // falta para poder persistir {workoutId, workoutExerciseId, ...} al
    // arrancar un countdown de cardio (ver uiPrefs.ts). Opcional (null en
    // vez de requerido) para no romper otros consumidores/tests de esta
    // tarjeta que no tienen ni necesitan cardio-countdown; sin él, sencillamente
    // no se persiste nada (ver startCardio).
    workoutId?: number | null
    // countdown de cardio que WorkoutView detectó al montar como "todavía
    // corriendo" (endsAt en el futuro) tras volver de una pestaña evictada —
    // null si no hay ninguno, o si el que hay no es de ESTE ejercicio (el
    // filtro por workoutExerciseId vive en el watch de abajo)
    resumedCountdown?: PersistedCardioCountdown | null
    // v0.5.0 superseries: quien monta la tarjeta (WorkoutView) computa el
    // agrupado por contigüidad (lib/supersets.ts) y lo baja ya resuelto —
    // la tarjeta no ve a sus hermanas, así que no puede computarlo sola.
    // supersetLabel: 'A'/'B'… o null = suelto (sin frame ni chip).
    supersetLabel?: string | null
    // ¿es el ÚLTIMO miembro (por orden) de su grupo? Regla posicional del
    // auto-descanso: SOLO el último miembro dispara descanso al registrar
    // una serie; los demás encadenan al siguiente sin descansar. true por
    // defecto (un suelto siempre "cierra su ronda" y descansa normal).
    supersetLast?: boolean
    // marcado como "siguiente" tras registrar una serie en el miembro
    // anterior del grupo — chip pequeño, puramente presentacional
    supersetNext?: boolean
    // v0.18.1 (zurdi: "los bloques deberían poder cambiarse también mid
    // entreno"): etiquetas de bloque existentes en el entreno — alimentan
    // el picker "Bloque: X" (solo en vivo y si actions.setExerciseBlock
    // existe)
    blockLabels?: string[]
    // v0.38.0: ¿es ESTE el ejercicio actual del entreno (el último con serie
    // del bloque visible, o el primero pendiente)? Lo decide WorkoutView; la
    // card que lo es publica su estado al reloj (ver wearPayload)
    current?: boolean
  }>(),
  {
    muscleGroups: () => [],
    routines: () => [],
    routineId: null,
    units: 'kg',
    locale: 'es',
    restEnabled: true,
    live: true,
    workoutId: null,
    resumedCountdown: null,
    supersetLabel: null,
    supersetLast: true,
    supersetNext: false,
    blockLabels: () => [],
    current: false,
  },
)

const emit = defineEmits<{
  recorded: [records: PersonalRecordOut[]]
  // item 9: cada serie NUEVA logueada con éxito, sea o no récord — el padre
  // decide si dispara el pulso neón (se salta cuando gana la celebración de PR)
  logged: [hasNewRecords: boolean]
  // v0.18.1: "+ Nuevo bloque…" del picker — el padre (WorkoutView) abre su
  // sheet de nombre y asigna al confirmar
  newBlock: []
}>()

const { t } = useI18n()
const restTimer = useRestTimerStore()

const removeConfirming = ref(false)
const deleteConfirming = ref<number | null>(null)
const drawerOpen = ref(false)
const editingSet = ref<SetOut | null>(null)
const restPickerOpen = ref(false)
const history = ref<ExerciseHistoryOut | null>(null)
// facelift: sheet kebab del ejercicio — reordenar, descanso, bloque y quitar
// viven ahí; la card queda para lo que pasa en el banco (series y nota)
const menuOpen = ref(false)

// v0.3.2 CARDIO-COUNTDOWN PERSISTENCE: countdown "resucitado" que esta
// tarjeta (y no el cajón/SetForm) muestra directamente en el cuerpo de la
// tarjeta — ver la nota de diseño en CardioCountdown más abajo. `watch` en
// vez de una lectura de una sola vez en el setup: el prop puede llegar tras
// el primer render (WorkoutView decide qué reabrir de forma asíncrona, ver
// WorkoutView.vue::checkPersistedCardioCountdown), así que hace falta
// reaccionar cuando aparece, no solo leerlo al crear el componente.
const resumedActive = ref<PersistedCardioCountdown | null>(null)
watch(
  () => props.resumedCountdown,
  (value) => {
    if (value && value.workoutExerciseId === props.workoutExercise.id) resumedActive.value = value
  },
  { immediate: true },
)

const name = computed(() => exerciseName(props.exercise, props.locale))

// v0.28.0 reloj + shell (zurdi: "vamos directamente a por la C"): el
// countdown de cardio sale de la web — cuenta atrás ongoing en la barra del
// móvil y alarma sonora a cero (como el descanso) y estado en la Data Layer
// para el Galaxy Watch. Cuelga de resumedActive porque es el ÚNICO estado
// que refleja un countdown vivo en esta tarjeta (arranque fresco, resume
// tras evicción, cancelación, auto-log): un solo watcher cubre todos los
// caminos. Todo no-op en web.
// v0.29.0: por qué se apaga el countdown — el reloj solo calla la alarma si
// lo paró el usuario (cancelled); si terminó solo (finished, auto-log) sigue
// vibrando hasta su OK
let cardioStopReason: WearStopReason = 'cancelled'
// v0.38.0 (zurdi: "el fin de cardio no tiene el mismo feedback que el de
// descanso"): el descanso le dice al reloj que terminó SOLO tras su gracia de
// 3 s (restTimer.ts), así que la alarma exacta del propio reloj siempre
// dispara antes y el `finished` solo confirma. El cardio lo publicaba nada
// más registrar la serie — y el countdown de la web llega a cero medio
// segundo ANTES del fin real —, con lo que el reloj podía recibir el
// `finished` antes de su alarma y tener que darse por vencido desde la Data
// Layer. Misma gracia aquí; un arranque nuevo la cancela.
const WEAR_FINISHED_GRACE_MS = 3000
let wearFinishedTimeout: ReturnType<typeof setTimeout> | null = null
// Vikunja #7: true solo si el PUT del push web de ESTE countdown llegó al
// backend — decide si onCountdownFinished muestra el aviso local o lo deja
// en manos del push (ver el watch de abajo)
let cardioWebPushArmed = false
function scheduleWearCardioFinished() {
  if (wearFinishedTimeout) clearTimeout(wearFinishedTimeout)
  wearFinishedTimeout = setTimeout(() => {
    wearFinishedTimeout = null
    void syncWearTimer({ kind: 'cardio', state: 'stopped', reason: 'finished' })
  }, WEAR_FINISHED_GRACE_MS)
}
watch(resumedActive, (timer, previous) => {
  if (timer) {
    if (wearFinishedTimeout) clearTimeout(wearFinishedTimeout)
    wearFinishedTimeout = null
    const title = `${t('timer.cardioOngoingTitle')} · ${name.value}`
    // en el móvil el ejercicio va como subtítulo: el título es solo el tipo
    void startNativeCardioCountdown(timer.endsAt, t('timer.cardioOngoingTitle'), { subtitle: name.value, imageUrl: exerciseImage.value })
    void scheduleNativeCardioEndAlarm(
      timer.endsAt,
      t('timer.cardioOngoingTitle'),
      t('timer.notifyBodyWithExercise', { exercise: name.value }),
      { subtitle: name.value, imageUrl: exerciseImage.value },
    )
    void syncWearTimer({
      kind: 'cardio',
      state: 'running',
      targetEpochMs: timer.endsAt,
      totalMs: timer.targetSeconds * 1000,
      title,
    })
    // v0.36.0 Web Push (PWA): no-op en la shell y si no está activado en Ajustes.
    // Vikunja #7: como en restTimer.ts, el flag recuerda si el PUT llegó — con
    // push programado el aviso local de onCountdownFinished se calla (en iPhone
    // salían los dos); sin él (apagado o sin red), el local sigue avisando
    cardioWebPushArmed = false
    void scheduleWebPushTimer('cardio', timer.endsAt, t('timer.cardioOver'), name.value).then((armed) => {
      cardioWebPushArmed = armed
    })
  } else if (previous) {
    void stopNativeCardioCountdown()
    void cancelNativeCardioEndAlarm(cardioStopReason)
    if (cardioStopReason === 'finished') {
      scheduleWearCardioFinished()
    } else {
      void syncWearTimer({ kind: 'cardio', state: 'stopped', reason: 'cancelled' })
      void cancelWebPushTimer('cardio')
    }
    cardioStopReason = 'cancelled'
    cardioWebPushArmed = false
  }
})

// v0.38.0: el mismo aviso del sistema que el fin de descanso (solo con la
// página oculta, ver utils/timerNotification.ts) — antes el cardio solo
// vibraba y ponía "¡Tiempo!" en la card. Vikunja #7: con el push del backend
// programado, el local se calla (duplicaba en iPhone)
function onCountdownFinished() {
  if (!cardioWebPushArmed) void showTimerNotification(t('timer.cardioOver'), name.value, 'berserk-cardio-timer')
}
// cancelado desde la muñeca: misma salida que el botón cancelar de la tarjeta
const stopWearCancel = onWearTimerCancelled((kind) => {
  if (kind === 'cardio' && resumedActive.value) onResumedCancel()
})
onBeforeUnmount(stopWearCancel)

// runa del grupo muscular primario del ejercicio, si el catálogo lo resuelve
const primaryRune = computed<RuneName | null>(() => resolvePrimaryRune(props.exercise, props.muscleGroups))
// v0.30.0: la imagen del ejercicio viaja a las notificaciones del móvil (descanso y cardio).
// v0.34.1: sin foto, la runa del grupo muscular (como BkMedia), pre-rasterizada
// en cuanto se conoce para que el arranque del descanso siga siendo síncrono
const runeArt = ref<string | undefined>(undefined)
watch(
  () => primaryRune.value ?? 'berserk',
  async (rune) => {
    runeArt.value = await runeDataUrl(rune)
  },
  { immediate: true },
)
const exerciseImage = computed(() => (props.exercise?.has_image ? exerciseImageUrl(props.exercise.id, props.exercise.image_version) : runeArt.value))

const index = computed(() => props.exerciseIds.indexOf(props.workoutExercise.id))
const isFirst = computed(() => index.value <= 0)
const isLast = computed(() => index.value === -1 || index.value === props.exerciseIds.length - 1)

// item 6: los ejercicios de cardio se leen como un bloque distinto (sin
// numerar, con acento de borde) en vez de series numeradas de fuerza
const isCardio = computed(() => props.exercise?.measurement === 'cardio')
// v0.38.0: dado por hecho (botón «Completar ejercicio» al pie, el reloj, o
// solo al terminar un countdown de cardio) — ver el bloque v0.38.x más abajo
const completed = computed(() => props.workoutExercise.completed ?? false)
// (v0.18.0: el modo kg/nivel vive en CADA SERIE — set.load_mode; el modo
// por-ejercicio de la v0.17.x murió)

// fix M10a (revisión): el contador del header debe ser el nº de series
// EFECTIVAS (sin calentamiento), como en el resto de la app (FinishSummary,
// saveAsRoutine.ts...) — antes contaba workoutExercise.sets.length a secas
const effectiveSetCount = computed(
  () => props.workoutExercise.sets.filter((s) => !s.is_warmup).length,
)

// v0.40.0 (zurdi: "poner tag de calentamiento en la serie de calentamiento,
// en vez de numeración"): el calentamiento lleva chip y NO cuenta — las
// efectivas se numeran entre sí (1, 2, 3…), no con el set_number crudo del
// backend, que cuenta todas las filas y dejaba la primera efectiva como "2."
function effectiveNumber(set: SetOut): number {
  let n = 0
  for (const s of props.workoutExercise.sets) {
    if (!s.is_warmup) n++
    if (s.id === set.id) break
  }
  return n
}

// item 11: descanso efectivo (override del entreno > target de rutina > default)
const effectiveRestSeconds = computed(() =>
  restFor(props.workoutExercise.rest_seconds, props.routineId, props.routines, props.workoutExercise.exercise_id),
)

// v0.5.0 superseries: el auto-descanso solo salta al cerrar la ronda del
// grupo — un miembro que NO es el último encadena al siguiente sin descanso.
// Regla posicional pura: da igual cuántas series lleve cada miembro. El
// descanso MANUAL (picker de arriba) y la cancelación no cambian.
// En el template, las cards de un grupo comparten el frame de borde lateral
// aurora (mismo idiom que el acento de cardio) + chip "Superserie A" — el
// comentario vive AQUÍ y no como primer hijo del <template> (gotcha: un
// comentario raíz convierte la raíz en fragmento y rompe fallthrough).
const autoRestFires = computed(() => props.supersetLabel == null || props.supersetLast)

// v0.9.4: gatea el formulario inline de cardio hasta que la historia
// resolvió — SetForm siembra sus valores UNA vez al montar (no reacciona a
// cambios de initialSet), así que montarlo antes de conocer la historia lo
// dejaría con los defaults genéricos aunque hubiera una sesión previa de la
// que precargar duración/distancia. true también en error, como `ready` en
// el resto de la app: sin historia sigue habiendo formulario.
const historyLoaded = ref(false)

// item 3: se pide en cuanto se conoce el exercise_id (no solo al abrir el
// drawer): también alimenta el hint de la tarjeta cuando aún no hay series
watch(
  () => props.workoutExercise.exercise_id,
  async (exerciseId) => {
    // v0.12.0: la nota persistente viaja con el historial — misma política
    // de "hint de fondo, jamás un toast" (sin red simplemente no aparece)
    props.actions
      .exerciseNote(exerciseId)
      .then((value) => {
        note.value = value
      })
      .catch(() => {})
    try {
      history.value = await props.actions.exerciseHistory(exerciseId)
    } catch {
      // hint no crítico de fondo: si falla, simplemente no se muestra — no
      // interrumpe el flujo de logueo con un toast por esto
      history.value = null
    } finally {
      historyLoaded.value = true
    }
  },
  { immediate: true },
)

// v0.12.0 (backlog "notas por ejercicio"): nota por usuario+ejercicio,
// visible en la card y editable en un sheet — guardar vacía = borrar
const note = ref('')
const noteSheetOpen = ref(false)
const noteDraft = ref('')
const noteSaving = ref(false)

function openNoteEdit() {
  noteDraft.value = note.value
  noteSheetOpen.value = true
}

async function saveNote() {
  try {
    noteSaving.value = true
    note.value = await props.actions.saveExerciseNote(
      props.workoutExercise.exercise_id,
      noteDraft.value,
    )
    noteSheetOpen.value = false
  } catch (error) {
    toastApiError(error)
  } finally {
    noteSaving.value = false
  }
}

// item 4d + v0.17.0 (zurdi: "las series x reps de las últimas veces están en
// una sola línea, ponlas en distintas líneas como en el drawer"): el MISMO
// bloque multilínea sirve al cajón y al hint de la tarjeta — la línea densa
// agrupada (formatHistoryLine) murió con su último consumidor
const historyLines = computed(() => {
  if (!props.exercise || !history.value?.sets.length) return []
  return formatHistorySetLines(history.value.sets, props.exercise.measurement, props.units)
})

const historyDateLabel = computed(() => {
  if (!history.value) return ''
  return new Intl.DateTimeFormat(props.locale, { day: 'numeric', month: 'short' }).format(
    new Date(`${history.value.date}T00:00:00`),
  )
})

// v0.24.0 — sugerencia de progresión (doble progresión): solo en vivo, solo
// fuerza, solo ANTES de la primera serie efectiva de hoy (la sugerencia es
// el peso con el que empezar). Ver progression.ts para las reglas.
const routineTargetRow = computed(() => {
  const routine = props.routineId ? props.routines.find((r) => r.id === props.routineId) : undefined
  return routine?.exercises.find((e) => e.exercise_id === props.workoutExercise.exercise_id)
})

const progressionSuggestion = computed<number | null>(() => {
  if (!props.live || props.exercise?.measurement !== 'strength') return null
  if (props.workoutExercise.sets.some((s) => !s.is_warmup)) return null
  return suggestNextLoad(history.value?.sets, routineTargetRow.value ?? undefined)
})

// la chip abre el cajón YA prefijado con el peso sugerido — se aplica solo
// mientras ese cajón está abierto (cerrar restablece el prefill normal)
const suggestionActive = ref(false)

function openSuggested() {
  suggestionActive.value = true
  openNew()
}

// item 2: prioridad de defaults para una serie NUEVA; en edición, los
// valores EXACTOS de la serie que se corrige (ver setDefaults.ts)
const drawerDefaults = computed(() => {
  if (editingSet.value) return editingSet.value
  const base = resolveNewSetDefaults(
    props.workoutExercise.sets,
    history.value?.sets,
    props.routineId,
    props.routines,
    props.workoutExercise.exercise_id,
  )
  if (suggestionActive.value && progressionSuggestion.value != null) {
    return { ...(base ?? {}), weight_kg: progressionSuggestion.value, load_mode: 'weight' as const }
  }
  return base
})

function formatSetValue(set: SetOut): string {
  const measurement = props.exercise?.measurement
  if (measurement === 'strength' || (measurement === 'bodyweight' && set.weight_kg)) {
    return `${set.reps} × ${formatLoad(set.weight_kg ?? 0, props.units, set.load_mode ?? 'weight')}`
  }
  if (measurement === 'bodyweight') {
    return `${set.reps} ${t('workout.reps')}`
  }
  if (measurement === 'timed') {
    return formatDuration(set.duration_seconds ?? 0)
  }
  if (measurement === 'cardio') {
    const base = formatDuration(set.duration_seconds ?? 0)
    return set.distance_m ? `${base} · ${set.distance_m} m` : base
  }
  return ''
}

function openNew() {
  editingSet.value = null
  drawerOpen.value = true
}

function openEdit(set: SetOut) {
  editingSet.value = set
  drawerOpen.value = true
}

function closeDrawer() {
  drawerOpen.value = false
  editingSet.value = null
  suggestionActive.value = false
}

// item 1: "Registrar serie" (keepOpen=false) cierra el cajón; "Registrar y
// otra" (keepOpen=true) lo deja abierto para series consecutivas rápidas —
// nunca se auto-abre un formulario tras añadir un ejercicio (bug de zurdi)
// porque el cajón solo se abre desde openNew/openEdit, nunca solo
async function onDrawerSubmit(value: SetIn, keepOpen: boolean) {
  try {
    if (editingSet.value) {
      await props.actions.updateSet(props.workoutExercise.id, editingSet.value.id, value)
      closeDrawer()
      return
    }
    await submitNewSet(value)
    if (!keepOpen) closeDrawer()
  } catch (error) {
    toastApiError(error)
  }
}

// núcleo compartido del logueo de una serie NUEVA: cajón (onDrawerSubmit) y
// check de ghost (quickLog) pasan por aquí — descanso, PRs y NeonPulse salen
// idénticos vengan de donde vengan
async function submitNewSet(value: SetIn) {
  const result = await props.actions.logSet(props.workoutExercise.id, value)
  // v0.3.2 CARDIO-COUNTDOWN PERSISTENCE: cualquier serie logueada para
  // este ejercicio limpia un countdown persistido para él — venga del
  // countdown recién terminado solo (onCountdownDone → submit) o de un
  // registro MANUAL mientras corría (el usuario no esperó, logueó a
  // mano): nunca debe quedar una entrada "zombie" en localStorage tras un
  // logueo real de este mismo ejercicio
  clearPersistedCardioCountdownForThisExercise()
  // v0.9.4 (zurdi): un bloque de cardio no descansa — ni control ni timer
  if (props.restEnabled && autoRestFires.value && !isCardio.value) {
    // nombre del ejercicio → cuerpo de la notificación de fin de descanso
    restTimer.start(effectiveRestSeconds.value, name.value, exerciseImage.value)
  }
  if (result.new_records.length) emit('recorded', result.new_records)
  emit('logged', result.new_records.length > 0)
}

// ── facelift: GHOST ROWS — la serie pendiente como fila con check ─────────
// La rutina define el objetivo (target_sets); las series que faltan se
// pintan como filas "fantasma" prefijadas con resolveNewSetDefaults (esta
// sesión > sesión anterior > objetivo de rutina). Tocar el CHECK registra la
// serie tal cual, de un toque, por el MISMO camino que el cajón (descanso,
// PR, neón — ver submitNewSet); tocar la FILA abre el cajón para ajustarla.
// Ejercicios libres (sin objetivo) y el editor retro pintan UNA ghost (la
// "siguiente serie"); cardio nunca (su modelo son las dos acciones).
const targetSets = computed<number | null>(() => routineTargetRow.value?.target_sets ?? null)

const pendingGhostCount = computed(() => {
  // v0.39.0 (zurdi: "cuando le das a completado y no hay ninguna serie, la
  // imagen desaparece"): este cómputo IGNORA el lock a propósito — la sección
  // imagen+series se pinta solo con series o ghosts, y sin ellos se iba la
  // foto. Lo que se PINTA al completar es visibleGhostCount (cero, ver abajo).
  if (isCardio.value || !props.exercise) return 0
  if (props.live && targetSets.value != null) {
    return Math.max(0, targetSets.value - effectiveSetCount.value)
  }
  return 1
})

// SetIn listo para el check de un toque; null = el prefill no alcanza para
// loguear a ciegas (se abre el cajón en su lugar)
const ghostQuickBody = computed<SetIn | null>(() => {
  const defaults = drawerDefaults.value
  if (!defaults || editingSet.value) return null
  const measurement = props.exercise?.measurement
  const body: SetIn = { is_warmup: false }
  if (measurement === 'strength') {
    if (defaults.reps == null || defaults.weight_kg == null) return null
    body.reps = defaults.reps
    body.weight_kg = defaults.weight_kg
    if (defaults.load_mode) body.load_mode = defaults.load_mode
  } else if (measurement === 'bodyweight') {
    if (defaults.reps == null) return null
    body.reps = defaults.reps
    if (defaults.weight_kg != null) {
      body.weight_kg = defaults.weight_kg
      if (defaults.load_mode) body.load_mode = defaults.load_mode
    }
  } else if (measurement === 'timed') {
    if (defaults.duration_seconds == null) return null
    body.duration_seconds = defaults.duration_seconds
  } else {
    return null
  }
  return body
})

// etiqueta de la fila ghost: el prefill formateado como se formatearía la
// serie ya hecha (mismo idiom que formatSetValue)
const ghostLabel = computed(() => {
  const body = ghostQuickBody.value
  const measurement = props.exercise?.measurement
  if (!body) return t('workout.nextSet')
  if (measurement === 'strength' || (measurement === 'bodyweight' && body.weight_kg != null)) {
    return `${body.reps} × ${formatLoad(body.weight_kg ?? 0, props.units, body.load_mode ?? 'weight')}`
  }
  if (measurement === 'bodyweight') return `${body.reps} ${t('workout.reps')}`
  if (measurement === 'timed') return formatDuration(body.duration_seconds ?? 0)
  return t('workout.nextSet')
})

const quickLogging = ref(false)

// el check de ghost llama a quickLog() a secas; el reloj (v0.39.0) puede
// traer lo que se ajustó en sus steppers
function quickLog() {
  return quickLogWith()
}

async function quickLogWith(tweak?: WearSetTweak) {
  if (quickLogging.value) return
  const body = ghostQuickBody.value
  if (!body) {
    openNew()
    return
  }
  quickLogging.value = true
  try {
    await submitNewSet(applyWearTweak(body, tweak))
  } catch (error) {
    toastApiError(error)
  } finally {
    quickLogging.value = false
  }
}

// v0.3.2 CARDIO-COUNTDOWN PERSISTENCE: solo limpia si lo persistido es
// literalmente de ESTE ejercicio — defensivo aunque solo pueda existir un
// countdown a la vez app-wide (una única clave global, ver uiPrefs.ts), para
// no depender de esa invariante desde cada punto de limpieza
function clearPersistedCardioCountdownForThisExercise() {
  const persisted = getPersistedCardioCountdown()
  if (persisted?.workoutExerciseId === props.workoutExercise.id) clearPersistedCardioCountdown()
}

// (v0.11.6: los handlers onCountdownStart/onCountdownCancel del countdown
// del CAJÓN murieron con el botón "Empezar" de SetForm — arrancar cardio es
// exclusivo del "Empezar" de la card, ver startCardio)

// countdown RESUMIDO (superficie compacta en el cuerpo de la tarjeta, no en
// el cajón — ver la nota de diseño junto al <CardioCountdown> del template):
// llegó a 0 mientras la app seguía abierta y el usuario lo vio terminar
async function onResumedDone() {
  const persisted = resumedActive.value
  if (!persisted) return
  try {
    const body: SetIn = { duration_seconds: persisted.targetSeconds }
    if (persisted.distanceM) body.distance_m = persisted.distanceM
    const result = await props.actions.logSet(persisted.workoutExerciseId, body)
    clearPersistedCardioCountdown()
    cardioStopReason = 'finished'
    resumedActive.value = null
    // v0.9.4: sin descanso tras cardio — este camino SIEMPRE es cardio
    if (result.new_records.length) emit('recorded', result.new_records)
    emit('logged', result.new_records.length > 0)
    // v0.38.0 (zurdi: "al terminar un timer de cardio ... no se completa el
    // bloque"): un countdown que llega a cero ES el ejercicio hecho — se marca
    // solo, y con él el bloque si era el único. Nunca bloquea el registro.
    if (props.actions.setExerciseCompleted && !completed.value) {
      try {
        await props.actions.setExerciseCompleted(persisted.workoutExerciseId, true)
      } catch (error) {
        toastApiError(error)
      }
    }
  } catch (error) {
    // NO se limpia aquí: si fue un fallo transitorio (red caída al volver),
    // el countdown ya terminado (mostrando 0:00) se queda con su botón de
    // cancelar como vía de escape en vez de perder en silencio una serie que
    // de verdad se corrió
    toastApiError(error)
  }
}

function onResumedCancel() {
  clearPersistedCardioCountdown()
  resumedActive.value = null
}

// v0.10.0 (zurdi: "o una entrada con el tiempo hecho y ya, o empezar timer y
// que se añada solo — no inline controls y formulario"): la card de cardio
// pasa de formulario inline permanente (v0.9.4) a DOS acciones limpias —
// "Registrar tiempo" abre el cajón (entrada directa del tiempo hecho) y
// "Empezar" arranca el countdown con el objetivo por defecto (última vez /
// rutina) REUTILIZANDO la superficie de resume tal cual: se siembra el mismo
// estado persistido y CardioCountdown + onResumedDone (auto-log al llegar a
// 0) hacen el resto. Ajustar el objetivo fino se hace desde el cajón, que
// también sabe arrancar countdown.
const cardioTargetSeconds = computed(() => drawerDefaults.value?.duration_seconds ?? 20 * 60)

// v0.11.5 (zurdi: "cuando se inicia un ejercicio de cardio se tiene que poder
// elegir cuánto tiempo vas a hacer ese cardio"): "Empezar" ya no arranca a
// ciegas con cardioTargetSeconds — abre el picker (ver CardioStartSheet.vue),
// que parte de ese mismo objetivo y devuelve el elegido. El objetivo heredado
// sigue siendo el default y la etiqueta del botón, así que el caso normal es
// abrir y confirmar.
const cardioStartOpen = ref(false)

function startCardio(seconds: number) {
  cardioStartOpen.value = false
  if (props.workoutId == null) return
  const persisted: PersistedCardioCountdown = {
    endsAt: Date.now() + Math.max(1, seconds) * 1000,
    workoutId: props.workoutId,
    workoutExerciseId: props.workoutExercise.id,
    targetSeconds: seconds,
    distanceM: drawerDefaults.value?.distance_m ?? undefined,
  }
  setPersistedCardioCountdown(persisted)
  resumedActive.value = persisted
}

// v0.10.0 (zurdi): "cuánto se hizo las últimas 4 veces" — llega con el
// historial (recent_cardio, solo para cardio; ver backend progress.py)
const recentCardio = computed(() => history.value?.recent_cardio ?? [])

function formatCardioEntry(entry: { date: string; duration_seconds: number | null; distance_m: number | null }): string {
  const day = new Intl.DateTimeFormat(props.locale, { day: 'numeric', month: 'short' }).format(
    new Date(`${entry.date}T00:00:00`),
  )
  const base = `${day} · ${formatDuration(entry.duration_seconds ?? 0)}`
  return entry.distance_m ? `${base} · ${entry.distance_m} m` : base
}

// facelift v2 (zurdi: "que se puedan des-seleccionar"): quitar el check de
// una serie HECHA la borra — el gesto simétrico del check que la creó. Va
// por el store (outbox) y la fila sale con la animación bk-remove; volver a
// marcarla es un toque en el ghost que reaparece.
async function uncheckSet(setId: number) {
  try {
    await props.actions.deleteSet(props.workoutExercise.id, setId)
  } catch (error) {
    toastApiError(error)
  }
}

async function onDeleteSet(setId: number) {
  deleteConfirming.value = null
  try {
    await props.actions.deleteSet(props.workoutExercise.id, setId)
    // facelift: borrar vive en el pie del cajón de edición — la serie ya no
    // existe, así que el cajón se cierra con ella
    closeDrawer()
  } catch (error) {
    toastApiError(error)
  }
}

// ── v0.38.0 "ejercicio hecho" (zurdi: "check de marcar ejercicio como
// completado") ─────────────────────────────────────────────────────────────
// Da el ejercicio por hecho aunque falten series (o no haya objetivo): el
// bloque lo cuenta como hecho (WorkoutView.stepCounts) y el "ejercicio
// actual" del reloj pasa al siguiente pendiente. v0.38.1 (zurdi: "en vez de
// un check, pon un botón en la parte baja de la card ... cuando está
// completado que no colapse, ponle un border"): el gesto es el botón
// «Completar ejercicio» de la última fila, a la derecha de «Añadir serie»;
// hecho = halo aurora (.bk-done) y botón en «Completado» (tocarlo des-marca)
// — la card no se pliega ni cambia de contenido. v0.39.1 apagaba (disabled)
// los caminos de registrar MÁS pero dejaba editar vivo; Vikunja #3 (zurdi:
// "quitarse el añadir mas series... locked sin poder añadir o editar"): los
// caminos de añadir (fila ghost y su check, «Añadir serie», registrar/empezar
// cardio, chip de progresión) DESAPARECEN, y editar/des-marcar lo registrado
// se deshabilita — des-completar lo restaura todo.
// Solo en vivo y si el store sabe (el editor retroactivo no lo implementa).
const canMarkDone = computed(() => props.live && typeof props.actions.setExerciseCompleted === 'function')
// el lock cuelga de canMarkDone y no de completed a secas: sin botón que
// des-marque (editor retro) un ejercicio hecho quedaría atrapado sin salida
const locked = computed(() => completed.value && canMarkDone.value)
// separado de pendingGhostCount a propósito: la sección imagen+series se
// monta con los ghosts POTENCIALES (que la foto no se vaya al completar sin
// series, v0.39.0) pero pinta solo los visibles
const visibleGhostCount = computed(() => (locked.value ? 0 : pendingGhostCount.value))
const markingDone = ref(false)
// v0.39.0 (zurdi: "una animación pequeñita de feedback al completar"): un
// latido de la card (.bk-done-pulse) al pasar a hecho — venga del botón, del
// reloj o del fin de cardio —; nunca al des-marcar ni al montar ya hecha
const justCompleted = ref(false)
watch(completed, (now, before) => {
  if (now && !before) justCompleted.value = true
})
function onCardAnimationEnd(event: AnimationEvent) {
  if (event.animationName === 'bk-done-pulse') justCompleted.value = false
}

async function setCompleted(value: boolean) {
  if (!props.actions.setExerciseCompleted || markingDone.value) return
  markingDone.value = true
  try {
    await props.actions.setExerciseCompleted(props.workoutExercise.id, value)
  } catch (error) {
    toastApiError(error)
  } finally {
    markingDone.value = false
  }
}

// ── v0.38.0 el ejercicio actual, en el reloj (zurdi: "añadir serie desde el
// reloj y poder finalizar ejercicio") ──────────────────────────────────────
// La card que WorkoutView marca como `current` publica lo que el reloj
// necesita pintar: nombre, series hechas/objetivo y la SIGUIENTE serie tal y
// como la registraría el check de ghost (mismo prefill: ghostQuickBody). Solo
// publica quien es actual — nunca "me voy" al dejar de serlo (lo publica la
// siguiente, o WorkoutView el `none`), para que dos watchers no se pisen.
const wearPayload = computed<WearExerciseSync | null>(() => {
  if (!props.live || !props.current) return null
  const body = ghostQuickBody.value
  const canLog = !isCardio.value && !completed.value && body !== null
  // v0.39.0 (zurdi: "cambiar los pesos/niveles y las reps desde el reloj"):
  // la siguiente serie desglosada para los steppers del reloj, con los
  // mismos pasos/topes que el cajón (loadSteps.ts). La carga viaja en
  // unidades de pantalla (o nivel plano) y vuelve igual: el reloj no
  // convierte, lo hace applyWearTweak (displayToKg) al registrar.
  const measurement = props.exercise?.measurement
  const reps = canLog && body?.reps != null ? body.reps : 0
  let loadMode: WearLoadMode = 'none'
  let load = 0
  let loadUnit = ''
  let loadStep = 0
  let loadMin = 0
  let loadMax = 0
  if (canLog && body?.weight_kg != null && (measurement === 'strength' || measurement === 'bodyweight')) {
    if ((body.load_mode ?? 'weight') === 'level') {
      loadMode = 'level'
      load = body.weight_kg
      loadStep = LEVEL_UI.step
      loadMin = LOAD_MIN.level
      loadMax = LEVEL_UI.max
    } else {
      loadMode = 'weight'
      load = kgToDisplay(body.weight_kg, props.units)
      loadUnit = props.units
      loadStep = WEIGHT_UI[props.units].step
      loadMin = LOAD_MIN.weight
      loadMax = WEIGHT_UI[props.units].max
    }
  }
  return {
    state: 'exercise',
    weid: props.workoutExercise.id,
    name: name.value,
    setsDone: effectiveSetCount.value,
    setsTarget: targetSets.value ?? 0,
    nextLabel: canLog ? ghostLabel.value : '',
    canLog,
    completed: completed.value,
    reps,
    loadMode,
    load,
    loadUnit,
    loadStep,
    loadMin,
    loadMax,
  }
})

// v0.39.0: lo ajustado en los steppers del reloj sobre el prefill del ghost —
// reps tal cual; la carga vuelve en unidades de pantalla (o nivel) y aquí se
// pasa a kg, el único idioma del backend
function applyWearTweak(body: SetIn, tweak?: WearSetTweak): SetIn {
  if (!tweak) return body
  const next: SetIn = { ...body }
  if (tweak.reps != null && next.reps != null) next.reps = tweak.reps
  if (tweak.load != null && next.weight_kg != null) {
    next.weight_kg = (next.load_mode ?? 'weight') === 'level' ? tweak.load : displayToKg(tweak.load, props.units)
  }
  return next
}
// se compara serializado: el computed devuelve un objeto nuevo con cualquier
// dependencia (abrir el cajón, p. ej.) aunque el contenido no cambie, y cada
// publicación es un DataItem nuevo para el reloj
let lastWearPayload = ''
watch(
  wearPayload,
  (payload) => {
    // al dejar de ser actual se olvida lo último publicado: si vuelve a serlo
    // con el MISMO contenido (marcar y des-marcar el siguiente, p. ej.) hay
    // que republicar, porque entre medias el DataItem lo escribió otra card
    if (!payload) {
      lastWearPayload = ''
      return
    }
    const serialized = JSON.stringify(payload)
    if (serialized === lastWearPayload) return
    lastWearPayload = serialized
    void syncWearExercise(payload)
  },
  { immediate: true },
)

// órdenes del reloj: llegan con el weid que tenía en pantalla — solo actúa
// la card de ESE ejercicio, por el mismo camino que sus propios botones
// (quickLog = el check de ghost; complete = el check de la cabecera)
const stopWearExerciseCommand = onWearExerciseCommand((action, weid, tweak) => {
  if (!props.live || weid !== props.workoutExercise.id) return
  if (action === 'complete') {
    if (!completed.value) void setCompleted(true)
    return
  }
  if (!isCardio.value && !completed.value && ghostQuickBody.value !== null) void quickLogWith(tweak)
})
onBeforeUnmount(stopWearExerciseCommand)

// ── v0.18.1 picker de bloque (mismo idiom que el de descanso: línea
// punteada que revela chips) ───────────────────────────────────────────────
const blockPickerOpen = ref(false)

const currentBlockName = computed(
  () => props.workoutExercise.block_label ?? t('routines.blockNone'),
)

async function pickBlock(label: string | null) {
  blockPickerOpen.value = false
  if ((props.workoutExercise.block_label ?? null) === label) return
  try {
    await props.actions.setExerciseBlock?.(props.workoutExercise.id, label)
  } catch (error) {
    toastApiError(error)
  }
}

function requestNewBlock() {
  blockPickerOpen.value = false
  emit('newBlock')
}

async function pickRest(seconds: number) {
  restPickerOpen.value = false
  try {
    await props.actions.setExerciseRest(props.workoutExercise.id, seconds)
  } catch (error) {
    toastApiError(error)
  }
}

// item 7 (v0.4.3, zurdi): entrada manual vía stepper, JUNTO a los presets —
// a diferencia de pickRest() (chip de preset), esto NO cierra el picker: un
// stepper se pulsa varias veces seguidas para afinar el valor (mismo motivo
// por el que los steppers de peso/reps del cajón de series tampoco cierran
// nada al tocarlos), cerrar en cada tap obligaría a reabrir el picker entre
// cada +5s
async function pickRestManual(seconds: number) {
  try {
    await props.actions.setExerciseRest(props.workoutExercise.id, seconds)
  } catch (error) {
    toastApiError(error)
  }
}

// v0.11.5 (zurdi: "ya que aún no se ha registrado nada, ese botón debería
// cancelar directamente"): la confirmación existe para proteger TRABAJO YA
// HECHO — un ejercicio sin ninguna serie registrada no tiene nada que
// proteger, así que la X lo quita de un toque. Se nota sobre todo en cardio
// (un bloque de cardio no acumula nada hasta que se registra el tiempo, así
// que la X era casi siempre un "me he equivocado al añadirlo"), pero la regla
// es general: lo que decide es si hay series, no la medición.
function onRemoveClick() {
  if (props.workoutExercise.sets.length) {
    removeConfirming.value = true
    return
  }
  confirmRemove()
}

async function confirmRemove() {
  removeConfirming.value = false
  menuOpen.value = false
  try {
    await props.actions.removeExercise(props.workoutExercise.id)
  } catch (error) {
    toastApiError(error)
  }
}

function swap(a: number, b: number): number[] {
  const copy = [...props.exerciseIds]
  ;[copy[a], copy[b]] = [copy[b], copy[a]]
  return copy
}

async function moveUp() {
  if (isFirst.value) return
  try {
    await props.actions.reorder(swap(index.value, index.value - 1))
  } catch (error) {
    toastApiError(error)
  }
}

async function moveDown() {
  if (isLast.value) return
  try {
    await props.actions.reorder(swap(index.value, index.value + 1))
  } catch (error) {
    toastApiError(error)
  }
}
</script>

<template>
  <!-- v0.23.0 (zurdi: "la card de cardio tiene el borde más ancho a la
       izquierda"): el acento lateral de cardio (item 6 v0.3.0) muere — con
       el facelift leía como un borde descuadrado, no como acento -->
  <!-- v0.38.0: id estable por WorkoutExercise — WorkoutView hace scroll al
       ejercicio actual buscándolo por aquí. v0.38.1: hecho = borde aurora
       (la utilidad gana a la capa de .bk-slab, ver base.css) -->
  <AuCard
    :id="`workout-exercise-${workoutExercise.id}`"
    :class="[completed && 'bk-done', justCompleted && 'bk-done-pulse']"
    :data-completed="completed ? 'true' : undefined"
    @animationend="onCardAnimationEnd"
  >
    <!-- v0.7.0 (feedback de zurdi): el chip "Superserie A" y el acento del
         grupo suben al CONTENEDOR del bloque (ver WorkoutView.vue) — la card
         ya no pinta nada de superserie salvo el chip "Siguiente"; el acento
         lateral queda solo para cardio. supersetLabel se conserva como prop
         porque sigue gobernando el gating del auto-descanso (autoRestFires). -->
    <!-- facelift: header estilo referencia — la FOTO del ejercicio como
         protagonista (BkMedia, con pozo rúnico de fallback: v0.12.0 "que se
         vea la imagen" elevado a pieza central), nombre en caja mixta y una
         sublínea con runa + progreso de series. Los controles de gestión
         (reordenar, descanso, bloque, quitar) se mudan al sheet kebab -->
    <div class="flex items-start justify-between gap-3 mb-3">
      <div class="flex items-center gap-3 min-w-0">
        <!-- facelift v4: la foto grande vive junto a las SERIES (abajo); el
             header solo conserva el thumb en cardio, que no tiene esa zona -->
        <BkMedia
          v-if="isCardio"
          :exercise="exercise"
          :rune="primaryRune"
          size="md"
          :data-testid="`exercise-image-${workoutExercise.id}`"
        />
        <div class="min-w-0">
          <h3 class="bk-subtitle text-lg text-ink truncate">{{ name }}</h3>
          <p class="flex items-center gap-1.5 text-xs text-ink-faint">
            <BkRune v-if="primaryRune" :name="primaryRune" :size="12" />
            <span
              v-if="effectiveSetCount"
              class="bk-metric"
              :data-testid="`set-count-${workoutExercise.id}`"
            >{{ effectiveSetCount }}<template v-if="live && targetSets != null && targetSets >= effectiveSetCount">/{{ targetSets }}</template></span>
            <span
              v-if="supersetNext"
              :data-testid="`superset-next-${workoutExercise.id}`"
              class="text-xs text-aurora bg-aurora/15 border border-aurora rounded-full px-1.5 py-0.5 shrink-0"
            >{{ t('workout.supersetNext') }}</span>
          </p>
        </div>
      </div>
      <button
        type="button"
        :data-testid="`exercise-menu-${workoutExercise.id}`"
        class="bk-press w-10 h-10 rounded-full text-xl text-ink-muted hover:text-ink hover:bg-slab shrink-0"
        :aria-label="t('workout.exerciseMenu')"
        @click="menuOpen = true"
      >
        ⋯
      </button>
    </div>

    <!-- v0.12.0: nota persistente del ejercicio ("asiento en el 5") — la
         línea entera es el botón de edición; sin nota queda el affordance
         tenue de añadirla -->
    <button
      v-if="exercise"
      type="button"
      :data-testid="`exercise-note-${workoutExercise.id}`"
      class="bk-press block w-full text-left mb-2 text-xs italic border-l-2 pl-2 truncate"
      :class="note ? 'text-ink-muted border-aurora/40' : 'text-ink-faint border-line'"
      :aria-label="t('workout.noteTitle')"
      @click="openNoteEdit"
    >
      {{ note || t('workout.noteAdd') }}
    </button>

    <!-- v0.11.7: borrar una serie difumina su fila mientras las de abajo
         suben a cerrar el hueco (bk-remove) -->
    <!-- facelift: filas de serie estilo referencia — valor grande + CHECK
         lleno a la derecha; tocar la FILA abre el cajón de edición (borrar
         vive en el pie del cajón). Las acciones inline de editar/borrar de
         antes mueren: una fila = un gesto. -->
    <!-- facelift v4 (zurdi: "la imagen a la izquierda y a la derecha las
         series, aspect ratio 9:16"): la foto VERTICAL del ejercicio con peso
         real junto a la checklist — el patrón del player de la referencia.
         Solo en no-cardio (cardio no tiene checklist de series). -->
    <!-- v0.23.1 (zurdi: "deja más espacio entre la imagen y las series — no
         hagas la imagen más pequeña, acorta las series y hazlas más
         estrechas"): gap-3→gap-6 y la columna de series se acota (max-w-48)
         en vez de estirarse hasta el borde de la card -->
    <div
      v-if="workoutExercise.sets.length || pendingGhostCount"
      class="border-b border-line pb-3 mb-3"
      :class="!isCardio && 'flex items-center gap-6'"
    >
      <BkMedia
        v-if="!isCardio"
        :exercise="exercise"
        :rune="primaryRune"
        size="tall"
        class="self-start"
        :data-testid="`exercise-image-${workoutExercise.id}`"
      />
      <div class="relative space-y-1.5" :class="!isCardio && 'flex-1 min-w-0 max-w-48'">
      <!-- v0.24.0: sugerencia de progresión — cumplido el objetivo entero la
           última sesión, la chip propone subir; tocarla abre el cajón con el
           peso sugerido ya puesto -->
      <button
        v-if="progressionSuggestion != null && !locked"
        type="button"
        class="bk-press w-full flex items-center gap-1.5 rounded-lg border border-aurora/40 bg-aurora/5 px-2 py-1 text-left"
        :title="t('workout.progressionTitle')"
        :data-testid="`progression-hint-${workoutExercise.id}`"
        @click="openSuggested"
      >
        <span class="text-aurora text-xs" aria-hidden="true">↑</span>
        <span class="bk-metric text-sm text-aurora">{{ formatLoad(progressionSuggestion, units, 'weight') }}</span>
        <span class="text-2xs text-ink-faint">{{ t('workout.progressionHint') }}</span>
      </button>
      <TransitionGroup name="bk-remove">
      <div
        v-for="set in workoutExercise.sets"
        :key="set.id"
        :data-testid="`set-row-${set.id}`"
        class="flex items-center gap-2"
        :class="set.is_warmup && 'text-ink-faint'"
      >
        <button
          v-if="exercise"
          type="button"
          :data-testid="`edit-set-${set.id}`"
          class="bk-press flex-1 min-w-0 text-left rounded-md px-2 py-1 hover:bg-slab disabled:hover:bg-transparent"
          :disabled="locked"
          :aria-label="t('common.edit')"
          @click="openEdit(set)"
        >
          <span class="bk-metric text-sm inline-flex items-center gap-1.5">
            <!-- v0.40.0: calentamiento = llama en vez de número; las
                 efectivas se numeran entre sí (ver effectiveNumber) -->
            <WarmupIcon v-if="set.is_warmup" :data-testid="`warmup-tag-${set.id}`" />
            <span>
              <template v-if="!isCardio && !set.is_warmup">{{ effectiveNumber(set) }}. </template>{{ formatSetValue(set) }}
              <span v-if="set.rpe" class="text-ink-faint text-sm"> · RPE {{ set.rpe }}</span>
            </span>
          </span>
        </button>
        <span v-else class="flex-1 min-w-0 bk-metric text-sm px-2 py-1 inline-flex items-center gap-1.5">
          <WarmupIcon v-if="set.is_warmup" :data-testid="`warmup-tag-${set.id}`" />
          <span><template v-if="!isCardio && !set.is_warmup">{{ effectiveNumber(set) }}. </template>{{ formatSetValue(set) }}</span>
        </span>
        <!-- des-marcar = borrar la serie (facelift v2) — el pie del cajón
             de edición sigue existiendo como camino explícito -->
        <AuCheckbox
          :model-value="true"
          size="lg"
          celebrate
          :disabled="locked"
          :aria-label="set.is_warmup ? t('workout.warmup') : t('workout.setDone', { n: effectiveNumber(set) })"
          :data-testid="`uncheck-set-${set.id}`"
          @update:model-value="uncheckSet(set.id)"
        />
      </div>
      </TransitionGroup>
      <!-- GHOSTS: las series que faltan hasta el objetivo de la rutina (o la
           "siguiente serie" en libres/editor), prefijadas — el check las
           registra de un toque, la fila abre el cajón para ajustar. La
           primera es la "serie activa" (resaltada, como en la referencia). -->
      <div
        v-for="g in visibleGhostCount"
        :key="`ghost-${g}`"
        :data-testid="`ghost-set-${workoutExercise.id}-${g - 1}`"
        class="flex items-center gap-2 rounded-lg"
        :class="g === 1 && 'bg-aurora/5 outline outline-1 outline-aurora/30 p-1.5 -mx-1.5'"
      >
        <button
          v-if="exercise"
          type="button"
          class="bk-press flex-1 min-w-0 text-left rounded-md px-2 py-1"
          :aria-label="t('workout.nextSet')"
          @click="openNew"
        >
          <!-- v0.40.0: numeración continua con las EFECTIVAS (el
               calentamiento lleva chip y no cuenta) -->
          <span class="bk-metric text-sm" :class="g === 1 ? 'text-ink-muted' : 'text-ink-faint'">
            <template v-if="!isCardio">{{ effectiveSetCount + g }}. </template>{{ ghostLabel }}
          </span>
        </button>
        <!-- el check del fantasma queda marcado mientras se registra: el
             gesto (relleno con muelle, tick que se dibuja) se ve entero bajo
             el dedo; un segundo toque lo frena quickLogWith -->
        <AuCheckbox
          v-if="g === 1"
          :model-value="quickLogging"
          size="lg"
          celebrate
          :disabled="!exercise"
          :data-testid="`ghost-check-${workoutExercise.id}`"
          :aria-label="t('workout.logSet')"
          @update:model-value="quickLog"
        />
        <span v-else class="w-7 h-7 shrink-0" aria-hidden="true" />
      </div>
      </div>
    </div>
    <!-- v0.17.0 (zurdi): el hint de "última vez" deja la línea densa truncada
         y pasa al mismo bloque multilínea del drawer — fecha en su línea y
         cada serie en la suya, menos densidad en la card. facelift v3
         (zurdi: "que ese bloque se quede siempre visible aunque hagas
         check"): visible SIEMPRE que haya historial — es la referencia
         contra la que se entrena hoy, no solo el arranque -->
    <div
      v-if="historyLines.length"
      class="text-xs text-ink-faint mb-3 space-y-0.5"
      data-testid="card-history-hint"
    >
      <p class="text-ink-muted">{{ t('workout.lastTime', { date: historyDateLabel }) }}</p>
      <p v-for="(line, i) in historyLines" :key="i" class="bk-metric">{{ line }}</p>
    </div>

    <!-- v0.3.2 CARDIO-COUNTDOWN PERSISTENCE — superficie de RESUME: se
         reutiliza CardioCountdown.vue directo aquí en el CUERPO de la
         tarjeta, no dentro del cajón/SetForm. Reabrir vía el cajón habría
         significado enseñarle a SetForm un modo "arrancar ya activo con un
         endsAt sembrado", metiéndose más hondo en un archivo fuera del
         alcance de este lane; además el cajón representa "estoy rellenando
         una serie nueva ahora", mientras que un countdown resucitado es un
         proceso de fondo que debería verse aunque el usuario no haya tocado
         nada todavía — visible de inmediato en la tarjeta es mejor UX que
         escondido tras un toque en "+ Cardio". -->
    <Transition name="bk-timer-swap">
      <div v-if="resumedActive" class="mb-3" :data-testid="`resumed-cardio-countdown-${workoutExercise.id}`">
        <CardioCountdown
          :target-seconds="resumedActive.targetSeconds"
          :ends-at="resumedActive.endsAt"
          @finished="onCountdownFinished"
          @done="onResumedDone"
          @cancel="onResumedCancel"
        />
      </div>
    </Transition>

    <!-- v0.10.0 (zurdi: "no inline controls y formulario"): el formulario
         inline permanente de la v0.9.4 muere — la card de cardio son las
         últimas 4 veces + DOS acciones: registrar el tiempo hecho (cajón) o
         empezar el countdown con el objetivo por defecto (auto-registra al
         llegar a 0, reutilizando la superficie de resume de arriba). -->
    <div
      v-if="isCardio && recentCardio.length"
      class="mb-3 space-y-0.5"
      :data-testid="`cardio-recent-${workoutExercise.id}`"
    >
      <p
        v-for="(entry, i) in recentCardio"
        :key="i"
        class="bk-metric text-xs text-ink-faint"
      >
        {{ formatCardioEntry(entry) }}
      </p>
    </div>
    <!-- facelift: el pie queda para el trabajo del banco — añadir serie
         extra (superar el objetivo) o las dos acciones de cardio (v0.10.0
         "no inline controls y formulario"); quitar el ejercicio vive en el
         kebab (acción de gestión, no de banco) -->
    <!-- v0.38.1: «Completar ejercicio» cierra la fila por la derecha; en
         cardio las dos acciones ocupan la fila entera (basis-full) y el botón
         baja a la siguiente -->
    <div class="mt-3 flex flex-wrap items-center gap-2">
      <AuButton variant="secondary"
        v-if="exercise && !isCardio && !locked"
        :data-testid="`add-set-${workoutExercise.id}`"
        @click="openNew"
      >
        {{ t('workout.addSet') }}
      </AuButton>
      <!-- v0.23.0 (zurdi): las dos acciones ocupan TODA la fila a partes
           iguales (grid de 2 columnas; en el editor retro, sin "Empezar",
           registrar toma la fila entera) -->
      <div
        v-else-if="isCardio && exercise && !resumedActive && historyLoaded && !locked"
        class="grid gap-2 basis-full min-w-0"
        :class="live ? 'grid-cols-2' : 'grid-cols-1'"
        :data-testid="`cardio-actions-${workoutExercise.id}`"
      >
        <AuButton variant="secondary"
          block
          :data-testid="`cardio-log-${workoutExercise.id}`"
          @click="openNew"
        >
          {{ t('workout.cardioLog') }}
        </AuButton>
        <AuButton variant="primary"
          v-if="live"
          block
          :data-testid="`cardio-start-${workoutExercise.id}`"
          @click="cardioStartOpen = true"
        >
          {{ t('workout.cardioStart', { duration: formatDuration(cardioTargetSeconds) }) }}
        </AuButton>
      </div>
      <!-- con un countdown en marcha no se ofrece: al llegar a cero se marca
           solo (onResumedDone) -->
      <AuButton
        v-if="canMarkDone && !resumedActive"
        :variant="completed ? 'ghost' : 'secondary'"
        class="ml-auto"
        :loading="markingDone"
        :aria-pressed="completed ? 'true' : 'false'"
        :data-testid="`exercise-done-${workoutExercise.id}`"
        @click="setCompleted(!completed)"
      >
        {{ t(completed ? 'workout.completed' : 'workout.completeExercise') }}
      </AuButton>
    </div>

    <!-- v0.11.5 (zurdi): el "cuánto tiempo" que faltaba antes del countdown —
         solo se monta en cardio, y parte del mismo objetivo que anuncia el
         botón "Empezar" -->
    <CardioStartSheet
      v-if="isCardio"
      :open="cardioStartOpen"
      :target-seconds="cardioTargetSeconds"
      @close="cardioStartOpen = false"
      @start="startCardio"
    />

    <!-- facelift: sheet kebab del ejercicio — la gestión que antes se apilaba
         en el cuerpo de la card (reordenar, descanso con presets+stepper,
         bloque, quitar), con los mismos testids/aria de siempre -->
    <AuDialog presentation="sheet" :open="menuOpen" :title="t('workout.exerciseMenu')" @update:open="$event || (menuOpen = false)">
      <div class="space-y-4" :data-testid="`exercise-menu-sheet-${workoutExercise.id}`">
        <!-- reordenar: mismos move-up/move-down, ahora como filas del sheet -->
        <div v-if="!isFirst || !isLast" class="flex gap-2">
          <AuButton variant="secondary" size="lg"
            v-if="!isFirst"
            class="flex-1"
            :data-testid="`move-up-${workoutExercise.id}`"
            :aria-label="t('workout.moveUp')"
            @click="moveUp"
          >
            ↑ {{ t('workout.moveUp') }}
          </AuButton>
          <AuButton variant="secondary" size="lg"
            v-if="!isLast"
            class="flex-1"
            :data-testid="`move-down-${workoutExercise.id}`"
            :aria-label="t('workout.moveDown')"
            @click="moveDown"
          >
            ↓ {{ t('workout.moveDown') }}
          </AuButton>
        </div>

        <!-- v0.9.1: el control de descanso solo en quien cierra la ronda
             (autoRestFires); v0.9.4: cardio no descansa. item 7 (v0.4.3):
             presets + stepper manual, mismo revelado de un nivel. -->
        <div v-if="restEnabled && autoRestFires && !isCardio">
          <button
            type="button"
            class="bk-press text-sm text-ink-muted underline decoration-dotted"
            :data-testid="`rest-toggle-${workoutExercise.id}`"
            :aria-expanded="restPickerOpen ? 'true' : 'false'"
            @click="restPickerOpen = !restPickerOpen"
          >
            {{ t('workout.restLabel', { seconds: effectiveRestSeconds }) }}
          </button>
          <div
            v-if="restPickerOpen"
            class="flex flex-wrap gap-1 mt-2"
            :data-testid="`rest-picker-${workoutExercise.id}`"
          >
            <button
              v-for="preset in REST_PRESETS"
              :key="preset"
              type="button"
              class="bk-press px-2 py-1 rounded-full border text-xs transition-colors"
              :class="preset === effectiveRestSeconds ? 'border-aurora text-aurora bg-aurora/10' : 'border-line text-ink-muted'"
              :aria-pressed="preset === effectiveRestSeconds ? 'true' : 'false'"
              :data-testid="`rest-preset-${workoutExercise.id}-${preset}`"
              @click="pickRest(preset)"
            >
              {{ preset }}s
            </button>
          </div>
          <div v-if="restPickerOpen" class="w-40 mt-2" :data-testid="`rest-manual-${workoutExercise.id}`">
            <AuStepper
              :model-value="effectiveRestSeconds"
              size="compact"
              :step="REST_STEP_SECONDS"
              :min="REST_MIN_SECONDS"
              :max="REST_MAX_SECONDS"
              suffix="s"
              @update:model-value="pickRestManual"
            />
          </div>
        </div>

        <!-- v0.18.1: picker de bloque (solo en vivo) — mismo idiom -->
        <div v-if="live && actions.setExerciseBlock">
          <button
            type="button"
            class="bk-press text-sm text-ink-muted underline decoration-dotted"
            :data-testid="`block-toggle-${workoutExercise.id}`"
            :aria-expanded="blockPickerOpen ? 'true' : 'false'"
            @click="blockPickerOpen = !blockPickerOpen"
          >
            {{ t('workout.blockLabel', { name: currentBlockName }) }}
          </button>
          <div
            v-if="blockPickerOpen"
            class="flex flex-wrap gap-1 mt-2"
            :data-testid="`block-picker-${workoutExercise.id}`"
          >
            <button
              v-if="workoutExercise.block_label != null"
              type="button"
              class="bk-press px-2 py-1 rounded-full border text-xs border-line text-ink-muted transition-colors"
              :data-testid="`block-pick-none-${workoutExercise.id}`"
              @click="pickBlock(null)"
            >
              {{ t('routines.blockNone') }}
            </button>
            <button
              v-for="label in blockLabels"
              :key="label"
              type="button"
              class="bk-press px-2 py-1 rounded-full border text-xs transition-colors"
              :class="label === workoutExercise.block_label ? 'border-aurora text-aurora bg-aurora/10' : 'border-line text-ink-muted'"
              :aria-pressed="label === workoutExercise.block_label ? 'true' : 'false'"
              :data-testid="`block-pick-${workoutExercise.id}-${label}`"
              @click="pickBlock(label)"
            >
              {{ label }}
            </button>
            <button
              type="button"
              class="bk-press px-2 py-1 rounded-full border border-line text-xs text-ink-muted transition-colors"
              :data-testid="`block-new-${workoutExercise.id}`"
              @click="requestNewBlock"
            >
              {{ t('routines.newBlockOption') }}
            </button>
          </div>
        </div>

        <!-- quitar el ejercicio: swap confirmar/cancelar de siempre (item 7);
             v0.11.5: sin series registradas quita directo, nada que proteger -->
        <Transition name="bk-pop-soft" mode="out-in">
          <AuButton variant="secondary" tone="danger" size="lg"
            v-if="!removeConfirming"
            key="remove"
            block
            :data-testid="`remove-exercise-${workoutExercise.id}`"
            :aria-label="t('workout.remove')"
            @click="onRemoveClick"
          >
            {{ t('workout.remove') }}
          </AuButton>
          <div v-else key="confirm" class="flex gap-2">
            <AuButton variant="secondary" tone="danger" size="lg"
              class="flex-1"
              :data-testid="`confirm-remove-exercise-${workoutExercise.id}`"
              @click="confirmRemove"
            >
              {{ t('common.confirm') }}
            </AuButton>
            <AuButton variant="secondary" size="lg" class="flex-1" @click="removeConfirming = false">
              {{ t('common.cancel') }}
            </AuButton>
          </div>
        </Transition>
      </div>
    </AuDialog>

    <!-- v0.12.0: edición de la nota del ejercicio (sheets al FINAL del
         template, la regla de siempre) -->
    <AuDialog presentation="sheet" :open="noteSheetOpen" :title="t('workout.noteTitle')" @update:open="$event || (noteSheetOpen = false)">
      <div class="space-y-3">
        <textarea
          v-model="noteDraft"
          rows="3"
          maxlength="500"
          class="bk-form-control w-full rounded-sm border border-line bg-stone px-3 py-2.5 text-ink text-sm placeholder:text-ink-faint focus:border-aurora"
          :placeholder="t('workout.notePlaceholder')"
          data-testid="note-input"
        />
        <AuButton variant="primary" size="lg" block :loading="noteSaving" data-testid="note-save" @click="saveNote">
          {{ t('common.save') }}
        </AuButton>
      </div>
    </AuDialog>

    <AuDialog presentation="sheet" :open="drawerOpen" :title="name" @update:open="$event || (closeDrawer())">
      <div v-if="exercise" class="space-y-3">
        <SetForm
          :measurement="exercise.measurement"
          :units="units"
          :initial-set="drawerDefaults"
          :editing="editingSet !== null"
          @submit="onDrawerSubmit"
        />
        <!-- item 4d: bloque multilínea en vez de una línea cramped — fecha en
             su propia línea, cada serie efectiva en la suya (Sn · reps × peso).
             Hay sitio vertical de sobra aquí (a diferencia del hint compacto
             de la tarjeta, que sigue siendo card-history-hint más abajo) -->
        <div v-if="historyLines.length" class="text-xs text-ink-faint space-y-0.5" data-testid="drawer-history-hint">
          <p class="text-ink-muted">{{ t('workout.lastTime', { date: historyDateLabel }) }}</p>
          <p v-for="(line, i) in historyLines" :key="i" class="bk-metric">{{ line }}</p>
        </div>
        <!-- facelift: borrar la serie vive en el PIE del cajón de edición —
             la fila de la card ya no lleva icono de borrar (una fila = un
             gesto); mismo swap de confirmación de siempre -->
        <div v-if="editingSet" class="border-t border-line pt-3">
          <Transition name="bk-pop-soft" mode="out-in">
            <AuButton variant="secondary" tone="danger" size="lg"
              v-if="deleteConfirming !== editingSet.id"
              key="delete"
              block
              :data-testid="`delete-set-${editingSet.id}`"
              :aria-label="t('workout.deleteSet')"
              @click="deleteConfirming = editingSet.id"
            >
              {{ t('workout.deleteSet') }}
            </AuButton>
            <div v-else key="confirm" class="flex gap-2">
              <AuButton variant="secondary" tone="danger" size="lg"
                class="flex-1"
                :data-testid="`confirm-delete-set-${editingSet.id}`"
                @click="onDeleteSet(editingSet.id)"
              >
                {{ t('common.confirm') }}
              </AuButton>
              <AuButton variant="secondary" size="lg"
                class="flex-1"
                :data-testid="`cancel-delete-set-${editingSet.id}`"
                @click="deleteConfirming = null"
              >
                {{ t('common.cancel') }}
              </AuButton>
            </div>
          </Transition>
        </div>
      </div>
    </AuDialog>
  </AuCard>
</template>
