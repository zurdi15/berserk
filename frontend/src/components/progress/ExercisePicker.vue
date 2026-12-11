<script setup lang="ts">
import { AuField, AuInput } from 'audhumla'
import { computed, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'

import type { ExerciseOut, MuscleGroupOut, PersonalRecordOut } from '@/api/domain'
import { getTrainedExercises, listExercises, listMuscleGroups } from '@/api/domain'
import { useDisplayUnits } from '@/composables/useDisplayUnits'
import { formatWeight } from '@/utils/units'
import { exerciseName } from '@/components/routines/exerciseName'
import { toastApiError } from '@/utils/apiErrors'
import { foldSearchText } from '@/utils/searchFold'
import { useAthleteStore } from '@/stores/athlete'
import { getViewCache, setViewCache } from '@/utils/viewCache'
import BkMedia from '@/lib/BkMedia.vue'
import BkRune from '@/lib/BkRune.vue'
import GroupFilterSelect from '@/lib/GroupFilterSelect.vue'
import { isValidRuneName, primaryMuscleGroup } from '@/lib/runeResolve'
import type { RuneName } from '@/lib/runes'
import ExerciseNoteButton from '@/components/library/ExerciseNoteButton.vue'
import { useExerciseNotes } from '@/composables/useExerciseNotes'

// v0.24.1 (zurdi: "las cards están un poco vacías"): los récords llegan del
// padre (ProgressView ya los tiene cargados) — cada fila enseña su máximo
const props = defineProps<{ modelValue: number | null; records?: PersonalRecordOut[] }>()
const emit = defineEmits<{ 'update:modelValue': [value: number | null] }>()

const { t, locale } = useI18n()
const athlete = useAthleteStore()

const allExercises = ref<ExerciseOut[]>([])
// item 6: catálogo de grupos, mismo hilo de atleta que el resto — para
// resolver el tag de runa+nombre de cada opción
const muscleGroups = ref<MuscleGroupOut[]>([])
const query = ref('')
// controla el esqueleto (item 3a), no un gating tipo TodayView: mientras
// carga se muestran filas shimmer con el mismo hueco que la lista real, para
// que lo de abajo (chart + selector de métrica) no salte de sitio al llegar
// los datos. true también en error, para no dejar el esqueleto para siempre.
const ready = ref(false)
// ids de ejercicios con al menos una serie registrada (item 5): el punto
// aurora junto al nombre — mismo Set para lookup O(1) en el template
const trainedIds = ref<Set<number>>(new Set())
const { load: loadNotes, noteFor } = useExerciseNotes()

async function load() {
  // v0.26.0 (zurdi: "Entrenos no se aprovecha del prefetch"): hidratar de
  // las claves que el splash ya calienta (solo datos PROPIOS — el modo
  // atleta sigue network-first) y refrescar en fondo
  const own = athlete.userId === undefined
  if (own) {
    const cachedExercises = getViewCache<ExerciseOut[]>('progress:catalog:me')
    const cachedTrained = getViewCache<number[]>('progress:trained:me')
    const cachedGroups = getViewCache<MuscleGroupOut[]>('mgroups:me')
    if (cachedExercises && cachedTrained && cachedGroups) {
      allExercises.value = cachedExercises
      trainedIds.value = new Set(cachedTrained)
      muscleGroups.value = cachedGroups
      ready.value = true
    }
  }
  try {
    // catálogo completo con hilo de atleta: buscamos entre los ejercicios de
    // quien se está viendo, no siempre los propios — luego se filtra en cliente
    const [list, trained, groups] = await Promise.all([
      listExercises({ userId: athlete.userId }),
      getTrainedExercises(athlete.userId),
      listMuscleGroups(athlete.userId),
    ])
    allExercises.value = list
    trainedIds.value = new Set(trained.exercise_ids)
    muscleGroups.value = groups
    await loadNotes(list, athlete.userId ?? 'me')
    if (own) {
      setViewCache('progress:catalog:me', list)
      setViewCache('progress:trained:me', trained.exercise_ids)
      setViewCache('mgroups:me', groups)
    }
  } catch (error) {
    if (!ready.value) toastApiError(error)
  } finally {
    ready.value = true
  }
}

// v0.10.0 (zurdi: "mismos filtros y barra de búsqueda que en la biblioteca"):
// mismo pajar (nombre ES+EN + etiqueta del tipo — "cardio" encuentra la
// cinta) y mismo filtro de grupo muscular que ExerciseManager
const filterGroupId = ref('')

const filtered = computed(() => {
  // v0.11.1: pliegue de acentos en ambos lados — "eliptica" encuentra "Elíptica"
  const q = foldSearchText(query.value.trim())
  const groupId = filterGroupId.value ? Number(filterGroupId.value) : null
  return allExercises.value.filter((e) => {
    if (groupId !== null && !e.muscle_groups.some((l) => l.muscle_group_id === groupId)) return false
    if (!q) return true
    const haystack = foldSearchText(`${e.name_es} ${e.name_en} ${t(`library.measurements.${e.measurement}`)}`)
    return haystack.includes(q)
  })
})

function select(id: number | null) {
  emit('update:modelValue', id)
}

function primaryGroup(exercise: ExerciseOut): MuscleGroupOut | undefined {
  return primaryMuscleGroup(exercise, muscleGroups.value)
}

const units = useDisplayUnits()

// mejor máximo por ejercicio: peso (kg/lb) preferente, nivel como fallback
const bestRecordByExercise = computed(() => {
  const map = new Map<number, PersonalRecordOut>()
  for (const record of props.records ?? []) {
    if (record.kind !== 'max_weight') continue
    const current = map.get(record.exercise_id)
    const isLevel = record.load_mode === 'level'
    const currentIsLevel = current?.load_mode === 'level'
    if (
      !current ||
      (currentIsLevel && !isLevel) ||
      (currentIsLevel === isLevel && record.value > current.value)
    ) {
      map.set(record.exercise_id, record)
    }
  }
  return map
})

function bestLabel(exerciseId: number): string | null {
  const record = bestRecordByExercise.value.get(exerciseId)
  if (!record) return null
  return record.load_mode === 'level' ? `N ${record.value}` : formatWeight(record.value, units.value)
}

function groupLabel(group: MuscleGroupOut): string {
  return locale.value === 'en' ? group.name_en : group.name_es
}

onMounted(load)
watch(() => athlete.userId, load)
</script>

<template>
  <div class="space-y-2">
    <!-- v0.24.2 (zurdi: doble scroll en Entrenos): el picker fluye — la
         página es la ÚNICA superficie de scroll (el panel medido de
         ProgressView murió con la gráfica ya en el drawer). Y el filtro de
         grupo + la búsqueda comparten FILA: selector un tercio, búsqueda
         dos tercios — mismo layout que biblioteca y añadir-ejercicio.
         (comentario dentro de la raíz para no crear un fragmento de dos
         raíces que rompa el fall-through de atributos) -->
    <div class="grid grid-cols-3 gap-2">
      <div class="min-w-0" data-testid="picker-group-filter">
        <GroupFilterSelect v-model="filterGroupId" :muscle-groups="muscleGroups" hide-label />
      </div>
      <AuField :label="t('progress.searchExercise')" label-inside class="col-span-2 min-w-0">
        <AuInput v-model="query" />
      </AuField>
    </div>

    <!-- esqueleto mientras carga: mismo hueco que la lista real -->
    <div v-if="!ready" class="space-y-1" data-testid="exercise-list-skeleton">
      <div v-for="n in 6" :key="n" class="h-9 rounded-sm bg-stone bk-shimmer" aria-hidden="true" />
    </div>

    <div
      v-else
      class="space-y-1"
      data-testid="exercise-picker-list"
    >
      <div
        v-for="exercise in filtered"
        :key="exercise.id"
        class="w-full p-2 rounded-md hover:bg-stone transition-colors text-sm border border-transparent hover:border-line flex items-center gap-2.5"
      >
        <!-- facelift ("fotos protagonistas"): la biblioteca por fin enseña
             sus fotos aquí — thumb con pozo rúnico de fallback -->
        <button
          type="button"
          :data-testid="`exercise-option-${exercise.id}`"
          class="flex flex-1 min-w-0 items-center gap-2.5 text-left"
          :class="modelValue === exercise.id ? 'text-aurora' : 'text-ink'"
          @click="select(exercise.id)"
        >
          <BkMedia
            :exercise="exercise"
            :rune="primaryGroup(exercise) && isValidRuneName(primaryGroup(exercise)!.slug) ? (primaryGroup(exercise)!.slug as RuneName) : null"
            size="tallSm"
          />
        <!-- v0.23.0 (zurdi: "igual que en otros sitios, debajo del nombre el
             chip de grupo muscular"): misma anatomía que AddExerciseSheet y
             la biblioteca — nombre arriba, chip runa+grupo debajo (antes el
             tag vivía a la derecha y escondía el nombre en pantallas sm) -->
          <span class="flex-1 min-w-0">
          <span class="block break-words text-base">{{ exerciseName(exercise, locale) }}</span>
          <span v-if="primaryGroup(exercise)" class="mt-1 block">
            <span
              class="inline-flex items-center gap-1 rounded-full border border-line px-1.5 py-0.5 text-2xs text-ink-faint"
              :data-testid="`exercise-group-tag-${exercise.id}`"
            >
              <BkRune
                v-if="isValidRuneName(primaryGroup(exercise)!.slug)"
                :name="(primaryGroup(exercise)!.slug as RuneName)"
                :size="12"
              />
              <span>{{ groupLabel(primaryGroup(exercise)!) }}</span>
              </span>
          </span>
          <!-- v0.24.1 (zurdi): el chip del TIPO en SU propia fila — salvo
               cuando duplicaría al de grupo (grupo "Cardio" en una cinta) -->
          <span
            v-if="exercise.measurement !== 'strength' && !(exercise.measurement === 'cardio' && primaryGroup(exercise)?.slug === 'cardio')"
            class="mt-1 block"
          >
            <span
              class="inline-flex items-center rounded-full border border-aurora/40 px-1.5 py-0.5 text-2xs text-aurora"
              :data-testid="`picker-measurement-tag-${exercise.id}`"
            >
              {{ t(`library.measurements.${exercise.measurement}`) }}
            </span>
          </span>
        </span>
        <!-- v0.24.1: el máximo del ejercicio a la derecha — la card deja de
             estar vacía y de paso ahorra un viaje a Récords -->
          <span v-if="bestLabel(exercise.id)" class="shrink-0 text-right" :data-testid="`picker-max-${exercise.id}`">
            <span class="block bk-metric text-sm text-ember">{{ bestLabel(exercise.id) }}</span>
            <span class="block text-2xs text-ink-faint">{{ t('progress.maxShort') }}</span>
          </span>
        <!-- punto aurora (item 5): mismo visual que los dots "done" del
             calendario (w-1.5 h-1.5 rounded-full bg-aurora, ver MonthGrid.vue)
             — señal de que este ejercicio ya tiene series registradas -->
          <span
            v-if="trainedIds.has(exercise.id)"
            class="w-1.5 h-1.5 rounded-full bg-aurora shrink-0"
            data-testid="trained-dot"
            :title="t('progress.hasData')"
          >
            <span class="sr-only">{{ t('progress.hasData') }}</span>
          </span>
        </button>
        <ExerciseNoteButton
          :exercise-id="exercise.id"
          :exercise-name="exerciseName(exercise, locale)"
          :note="noteFor(exercise.id)"
        />
      </div>
    </div>
  </div>
</template>
