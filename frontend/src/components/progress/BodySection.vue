<script setup lang="ts">
import { AuChart } from 'audhumla/chart'
import { Pencil, X } from '@lucide/vue'
import { AuButton, AuDateField, AuDialog, AuField, AuIconButton, AuInput, toast } from 'audhumla'
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'

import type { BodyEntryOut, BodyIn } from '@/api/domain'
import { bodyPhotoUrl, deleteBody, deleteBodyPhoto, listBody, listBodyPhotos, uploadBodyPhoto, upsertBody } from '@/api/domain'
import BkMedia from '@/lib/BkMedia.vue'
import type { BodyPhotoOut } from '@/api/domain'
import { useDisplayUnits } from '@/composables/useDisplayUnits'
import { toastApiError } from '@/utils/apiErrors'
import { todayIso } from '@/utils/dates'
import { displayToKg, formatWeight, kgToDisplay } from '@/utils/units'
import { useAthleteStore } from '@/stores/athlete'
import { getViewCache, setViewCache } from '@/utils/viewCache'
import { useAuthStore } from '@/stores/auth'
import { updateSettings } from '@/api/auth'
import BkEmpty from '@/lib/BkEmpty.vue'

const { t } = useI18n()
const athlete = useAthleteStore()
const auth = useAuthStore()

// v0.11.0 (zurdi: "objetivos de peso — pantalla de bienvenida de gordito, de
// cuánto te queda para tu objetivo al añadir un peso"): objetivo de peso
// corporal (users.goal_weight_kg, kg canónicos). La card de arriba saluda
// con lo que queda; al guardar una entrada CON peso, un toast repite el
// progreso ("te quedan X" / "objetivo alcanzado").
const goalKg = computed(() => auth.user?.goal_weight_kg ?? null)
const goalEditing = ref(false)
const goalStr = ref('')

const latestWeightKg = computed(() => {
  for (const entry of [...entries.value].reverse()) {
    if (entry.weight_kg != null) return entry.weight_kg
  }
  return null
})

const goalRemainingKg = computed(() => {
  if (goalKg.value == null || latestWeightKg.value == null) return null
  // redondeo a 1 decimal: la resta de dos floats arrastra basura binaria
  // (81.4 - 78 = 3.4000000000000057) y formatWeight conserva la precisión
  // que recibe
  return Math.round((latestWeightKg.value - goalKg.value) * 10) / 10
})

const goalReached = computed(
  () => goalRemainingKg.value !== null && Math.abs(goalRemainingKg.value) <= 0.1,
)

function openGoalEdit() {
  goalStr.value = goalKg.value != null ? String(kgToDisplay(goalKg.value, units.value)) : ''
  goalEditing.value = true
}

async function saveGoal() {
  const raw = goalStr.value.trim().replace(',', '.')
  const parsed = raw === '' ? null : Number(raw)
  if (parsed !== null && (!Number.isFinite(parsed) || parsed <= 0)) return
  try {
    const user = await updateSettings({
      goal_weight_kg: parsed === null ? null : displayToKg(parsed, units.value),
    })
    auth.user = user
    goalEditing.value = false
  } catch (error) {
    toastApiError(error)
  }
}

function goalProgressToast(weightKg: number) {
  if (goalKg.value == null) return
  const remaining = Math.round((weightKg - goalKg.value) * 10) / 10
  if (Math.abs(remaining) <= 0.1) {
    toast.warning( t('body.goalReached'))
  } else {
    toast.info( t('body.goalRemaining', { amount: formatWeight(Math.abs(remaining), units.value) }))
  }
}

const units = useDisplayUnits()
// datos de cuerpo son de escritura estrictamente propia (el backend solo
// resuelve owner_id=CurrentUser en PUT/DELETE): en modo "viendo a X" la sección
// es de solo lectura
const isViewingSelf = computed(() => !athlete.isViewing)

const entries = ref<BodyEntryOut[]>([])
const loading = ref(false)

// listBody llega ascendente por fecha (apto tal cual para el eje del chart);
// la lista de entradas se lee mejor con la más reciente primero
const recentFirst = computed(() => [...entries.value].reverse())

const chartPoints = computed(() =>
  entries.value
    .filter((e) => e.weight_kg != null)
    .map((e) => ({ date: e.date, value: kgToDisplay(e.weight_kg!, units.value) })),
)

const measureFields: { key: keyof BodyEntryOut; label: string }[] = [
  { key: 'waist_cm', label: 'body.waist' },
  { key: 'chest_cm', label: 'body.chest' },
  { key: 'arm_cm', label: 'body.arm' },
  { key: 'thigh_cm', label: 'body.thigh' },
  { key: 'hip_cm', label: 'body.hip' },
]

function measuresLine(entry: BodyEntryOut): string {
  return measureFields
    .filter((f) => entry[f.key] != null)
    .map((f) => `${t(f.label)}: ${entry[f.key]} cm`)
    .join(' · ')
}

async function load() {
  // v0.26.0 (zurdi: "Cuerpo no se aprovecha del prefetch"): hidratar de las
  // claves que el splash ya calienta (solo vista propia) y refrescar en fondo
  const own = athlete.userId === undefined
  let hydrated = false
  if (own) {
    const cachedEntries = getViewCache<BodyEntryOut[]>('body:entries:me')
    const cachedPhotos = getViewCache<BodyPhotoOut[]>('body:photos:me')
    if (cachedEntries) {
      entries.value = cachedEntries
      if (cachedPhotos) photos.value = cachedPhotos
      hydrated = true
    }
  }
  try {
    entries.value = await listBody(athlete.userId)
    // v0.12.0: fotos de progreso — PRIVADAS: solo en la vista propia (el
    // backend tampoco las serviría de otro usuario)
    if (isViewingSelf.value) photos.value = await listBodyPhotos()
    if (own) {
      setViewCache('body:entries:me', entries.value)
      setViewCache('body:photos:me', photos.value)
    }
  } catch (error) {
    if (!hydrated) toastApiError(error)
  }
}

// v0.12.0 (backlog "fotos de progreso"): subir con fecha (backdatable para
// el "antes"), grid seleccionable de a dos y comparador lado a lado
const photos = ref<BodyPhotoOut[]>([])
const photoDate = ref(todayIso())
const photoUploading = ref(false)
const photoFileEl = ref<HTMLInputElement | null>(null)
const selectedPhotoIds = ref<number[]>([])
const compareOpen = ref(false)

async function onPhotoChosen(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file) return
  try {
    photoUploading.value = true
    await uploadBodyPhoto(photoDate.value, file)
    photos.value = await listBodyPhotos()
  } catch (error) {
    toastApiError(error)
  } finally {
    photoUploading.value = false
    input.value = ''
  }
}

function togglePhotoSelect(id: number) {
  if (selectedPhotoIds.value.includes(id)) {
    selectedPhotoIds.value = selectedPhotoIds.value.filter((p) => p !== id)
  } else {
    // máximo dos: elegir una tercera sustituye a la más antigua de la selección
    selectedPhotoIds.value = [...selectedPhotoIds.value.slice(-1), id]
  }
}

async function removePhoto(id: number) {
  try {
    await deleteBodyPhoto(id)
    photos.value = photos.value.filter((p) => p.id !== id)
    selectedPhotoIds.value = selectedPhotoIds.value.filter((p) => p !== id)
  } catch (error) {
    toastApiError(error)
  }
}

// antes a la izquierda, después a la derecha (por fecha de la foto)
const comparePair = computed(() =>
  photos.value
    .filter((p) => selectedPhotoIds.value.includes(p.id))
    .sort((a, b) => a.date.localeCompare(b.date)),
)

// Sheet de alta (upsert por fecha)
const sheetOpen = ref(false)
// v0.11.8 (zurdi: "el botón de editar peso abre el dialog de añadir
// entrada"): el sheet siempre fue el mismo upsert precargado — lo que
// engañaba era el TÍTULO, clavado en "Nueva entrada" también al editar.
// Se titula según el gesto que lo abrió.
const editingEntry = ref(false)
const date = ref(todayIso())
const weightStr = ref('')
const waistStr = ref('')
const chestStr = ref('')
const armStr = ref('')
const thighStr = ref('')
const hipStr = ref('')
const formError = ref('')

// snapshot canónico (kg/cm tal cual llegaron del backend) y las cadenas que
// se mostraron al precargar: si el usuario no toca un campo, se reenvía el
// valor canónico original en vez de reconvertirlo — el viaje kg→lb(1dp)→
// kg(2dp) desplaza el valor (80 kg → 176.4 lb → 80.01 kg) aunque nadie lo
// haya editado
const prefill = ref<{
  weight_kg: number | null
  waist_cm: number | null
  chest_cm: number | null
  arm_cm: number | null
  thigh_cm: number | null
  hip_cm: number | null
}>({ weight_kg: null, waist_cm: null, chest_cm: null, arm_cm: null, thigh_cm: null, hip_cm: null })
const prefillDisplay = ref({ weight: '', waist: '', chest: '', arm: '', thigh: '', hip: '' })

// el backend hace upsert por fecha con reemplazo completo (PUT /body/{date}):
// abrir el sheet en blanco sobre una fecha que ya tiene entrada borraría sus
// valores previos en cuanto se guarde. fillForm precarga desde la entrada
// existente (si la hay) para que guardar sea siempre una edición, no un reset.
function fillForm(entry: BodyEntryOut | undefined, dateStr: string) {
  date.value = dateStr
  weightStr.value = entry?.weight_kg != null ? String(kgToDisplay(entry.weight_kg, units.value)) : ''
  waistStr.value = entry?.waist_cm != null ? String(entry.waist_cm) : ''
  chestStr.value = entry?.chest_cm != null ? String(entry.chest_cm) : ''
  armStr.value = entry?.arm_cm != null ? String(entry.arm_cm) : ''
  thighStr.value = entry?.thigh_cm != null ? String(entry.thigh_cm) : ''
  hipStr.value = entry?.hip_cm != null ? String(entry.hip_cm) : ''
  formError.value = ''

  prefill.value = {
    weight_kg: entry?.weight_kg ?? null,
    waist_cm: entry?.waist_cm ?? null,
    chest_cm: entry?.chest_cm ?? null,
    arm_cm: entry?.arm_cm ?? null,
    thigh_cm: entry?.thigh_cm ?? null,
    hip_cm: entry?.hip_cm ?? null,
  }
  prefillDisplay.value = {
    weight: weightStr.value,
    waist: waistStr.value,
    chest: chestStr.value,
    arm: armStr.value,
    thigh: thighStr.value,
    hip: hipStr.value,
  }
}

function entryFor(dateStr: string): BodyEntryOut | undefined {
  return entries.value.find((e) => e.date === dateStr)
}

function openAdd() {
  const today = todayIso()
  fillForm(entryFor(today), today)
  editingEntry.value = false
  sheetOpen.value = true
}

function openEdit(entry: BodyEntryOut) {
  fillForm(entry, entry.date)
  editingEntry.value = true
  sheetOpen.value = true
}

function closeSheet() {
  sheetOpen.value = false
}

// el backend reemplaza por fecha completa: editar sin precargar borra lo
// previo — por eso, si el usuario cambia la fecha a una que ya tiene entrada,
// hay que recargar sus valores. Si la fecha no tiene entrada previa, se deja
// lo ya escrito tal cual (no hay nada que fusionar todavía).
watch(date, (newDate) => {
  const existing = entryFor(newDate)
  if (existing) fillForm(existing, newDate)
})

function toKgOrNull(value: string): number | null {
  return value.trim() === '' ? null : displayToKg(Number(value.replace(',', '.')), units.value)
}

function toCmOrNull(value: string): number | null {
  return value.trim() === '' ? null : Number(value.replace(',', '.'))
}

// si la cadena mostrada sigue siendo la que se precargó, el campo no fue
// tocado: se reenvía el canónico original en vez de reconvertirlo
function resolveField(
  current: string,
  original: string,
  canonical: number | null,
  convert: (value: string) => number | null,
): number | null {
  return current === original ? canonical : convert(current)
}

async function save() {
  // espejo cliente de la validación empty_entry del backend: nunca dejar que
  // la petición salga vacía para descubrirlo por un toast de error genérico
  const allEmpty = [weightStr, waistStr, chestStr, armStr, thighStr, hipStr].every((f) => f.value.trim() === '')
  if (allEmpty) {
    formError.value = t('body.atLeastOneRequired')
    return
  }
  formError.value = ''

  const body: BodyIn = {
    weight_kg: resolveField(weightStr.value, prefillDisplay.value.weight, prefill.value.weight_kg, toKgOrNull),
    waist_cm: resolveField(waistStr.value, prefillDisplay.value.waist, prefill.value.waist_cm, toCmOrNull),
    chest_cm: resolveField(chestStr.value, prefillDisplay.value.chest, prefill.value.chest_cm, toCmOrNull),
    arm_cm: resolveField(armStr.value, prefillDisplay.value.arm, prefill.value.arm_cm, toCmOrNull),
    thigh_cm: resolveField(thighStr.value, prefillDisplay.value.thigh, prefill.value.thigh_cm, toCmOrNull),
    hip_cm: resolveField(hipStr.value, prefillDisplay.value.hip, prefill.value.hip_cm, toCmOrNull),
  }

  try {
    loading.value = true
    await upsertBody(date.value, body)
    sheetOpen.value = false
    // v0.11.0: feedback de objetivo al registrar un peso nuevo
    if (body.weight_kg != null) goalProgressToast(body.weight_kg)
    await load()
  } catch (error) {
    toastApiError(error)
  } finally {
    loading.value = false
  }
}

const deleteConfirming = ref<string | null>(null)

async function confirmDelete(entryDate: string) {
  deleteConfirming.value = null
  try {
    await deleteBody(entryDate)
    await load()
  } catch (error) {
    toastApiError(error)
  }
}

watch(() => athlete.userId, load, { immediate: true })
</script>

<template>
  <div class="space-y-4">
    <!-- v0.11.0: la "pantalla de bienvenida" del objetivo — saluda con lo
         que queda (o celebra) y se edita en sitio; solo en el cuerpo PROPIO -->
    <div
      v-if="isViewingSelf"
      class="bk-slab p-4 space-y-2"
      data-testid="goal-card"
    >
      <template v-if="!goalEditing">
        <div class="flex items-center justify-between gap-2">
          <p class="text-sm text-ink-muted">{{ t('body.goalTitle') }}</p>
          <AuIconButton
            :icon="Pencil"
            data-testid="goal-edit-btn"
            :label="t('body.goalSet')"
            @click="openGoalEdit"
          />
        </div>
        <p v-if="goalKg == null" class="text-sm text-ink-faint">{{ t('body.goalNone') }}</p>
        <template v-else>
          <p v-if="goalReached" class="text-lg text-ember font-semibold" data-testid="goal-status">
            {{ t('body.goalReached') }}
          </p>
          <p v-else-if="goalRemainingKg !== null" class="text-lg text-ink" data-testid="goal-status">
            {{ t('body.goalRemaining', { amount: formatWeight(Math.abs(goalRemainingKg), units) }) }}
          </p>
          <p v-else class="text-sm text-ink-faint" data-testid="goal-status">{{ t('body.goalNoWeightYet') }}</p>
          <p class="text-xs text-ink-faint">
            {{ t('body.goalDetail', {
              goal: formatWeight(goalKg, units),
              current: latestWeightKg != null ? formatWeight(latestWeightKg, units) : '—',
            }) }}
          </p>
        </template>
      </template>
      <template v-else>
        <AuField :label="t('body.goalLabel', { units })" label-inside data-testid="goal-input">
          <AuInput v-model="goalStr" />
        </AuField>
        <div class="flex gap-2">
          <AuButton variant="primary" data-testid="goal-save" @click="saveGoal">
            {{ t('common.save') }}
          </AuButton>
          <AuButton variant="secondary" @click="goalEditing = false">
            {{ t('common.cancel') }}
          </AuButton>
        </div>
      </template>
    </div>

    <div v-if="chartPoints.length">
      <p class="text-sm text-ink-muted mb-2">{{ t('body.weightOverTime') }}</p>
      <AuChart :points="chartPoints" color="accent" :suffix="` ${units}`" />
    </div>

    <!-- botón persistente: solo con entradas ya cargadas (añadir MÁS). Con la
         lista vacía, el CTA vive en el propio BkEmpty de abajo (patrón
         unificado item 10) — así no hay dos botones idénticos a la vez -->
    <div v-if="isViewingSelf && entries.length">
      <AuButton variant="primary" data-testid="add-body-entry" @click="openAdd">
        {{ t('body.add') }}
      </AuButton>
    </div>

    <BkEmpty
      v-if="!entries.length"
      :message="t('body.noEntries')"
      :action-label="isViewingSelf ? t('body.add') : undefined"
      action-testid="add-body-entry"
      @action="openAdd"
    />
    <!-- v0.11.7: borrar una entrada difumina su fila (bk-remove) -->
    <div v-else class="relative space-y-2">
      <TransitionGroup name="bk-remove">
      <div
        v-for="entry in recentFirst"
        :key="entry.date"
        :data-testid="`body-entry-${entry.date}`"
        class="flex items-center justify-between py-2 px-3 bg-stone rounded-sm"
      >
        <div class="min-w-0">
          <p class="text-sm text-ink">{{ entry.date }}</p>
          <p v-if="measuresLine(entry)" class="text-xs text-ink-faint truncate">{{ measuresLine(entry) }}</p>
        </div>
        <div class="flex items-center gap-3 shrink-0">
          <!-- item 9: sin en-dash de relleno — se omite el peso entero
               cuando la entrada no lleva weight_kg (solo medidas) -->
          <span v-if="entry.weight_kg != null" class="bk-metric text-sm text-ink">
            {{ formatWeight(entry.weight_kg, units) }}
          </span>
          <template v-if="isViewingSelf">
            <!-- AuIconButton (item 7 previo): icon-only unificado, mismos
                 testid/aria-label que antes para no romper progress.spec —
                 editar queda FUERA del swap de abajo, siempre visible -->
            <AuIconButton
              :icon="Pencil"
              :data-testid="`edit-body-${entry.date}`"
              :label="t('common.edit')"
              @click="openEdit(entry)"
            />
            <!-- item 7: swap borrar ⟷ confirmar/cancelar con pop-in al
                 aparecer, mismo idiom que el resto del carril (solo entrada) -->
            <Transition name="bk-pop-soft" mode="out-in">
              <AuIconButton
                v-if="deleteConfirming !== entry.date"
                :icon="X"
                tone="danger"
                :data-testid="`delete-body-${entry.date}`"
                :label="t('common.delete')"
                @click="deleteConfirming = entry.date"
              />
              <span v-else class="flex items-center gap-1">
                <button
                  type="button"
                  :data-testid="`confirm-delete-body-${entry.date}`"
                  class="text-danger text-xs px-2 py-1 border border-danger rounded-sm"
                  @click="confirmDelete(entry.date)"
                >
                  {{ t('common.confirm') }}
                </button>
                <button
                  type="button"
                  :data-testid="`cancel-delete-body-${entry.date}`"
                  class="text-ink-faint text-xs px-2 py-1"
                  @click="deleteConfirming = null"
                >
                  {{ t('common.cancel') }}
                </button>
              </span>
            </Transition>
          </template>
        </div>
      </div>
      </TransitionGroup>
    </div>

    <!-- v0.12.0 (backlog "fotos de progreso"): privadas — el bloque entero
         solo existe en la vista propia -->
    <div v-if="isViewingSelf" class="space-y-3" data-testid="body-photos">
      <h3 class="text-sm font-medium text-ink">{{ t('body.photos.title') }}</h3>
      <div class="flex items-end gap-2">
        <div class="flex-1 min-w-0">
          <AuField :label="t('body.date')">
        <AuDateField v-model="photoDate" />
      </AuField>
        </div>
        <AuButton variant="secondary" size="lg"
          :loading="photoUploading"
          data-testid="body-photo-upload"
          @click="photoFileEl?.click()"
        >
          {{ t('body.photos.add') }}
        </AuButton>
        <input
          ref="photoFileEl"
          type="file"
          accept="image/jpeg,image/png,image/webp"
          class="hidden"
          data-testid="body-photo-input"
          @change="onPhotoChosen"
        />
      </div>
      <p v-if="!photos.length" class="text-sm text-ink-faint">{{ t('body.photos.empty') }}</p>
      <template v-else>
        <p class="text-xs text-ink-faint">{{ t('body.photos.hint') }}</p>
        <div class="relative grid grid-cols-3 gap-2">
          <TransitionGroup name="bk-remove">
          <div v-for="photo in photos" :key="photo.id" class="relative">
            <button
              type="button"
              class="block w-full rounded-sm"
              :class="selectedPhotoIds.includes(photo.id) && 'ring-2 ring-aurora'"
              :data-testid="`body-photo-${photo.id}`"
              :aria-pressed="selectedPhotoIds.includes(photo.id) ? 'true' : 'false'"
              @click="togglePhotoSelect(photo.id)"
            >
              <!-- v0.26.0: BkMedia = blur-up + placeholder custom en error -->
              <div class="w-full aspect-square rounded-sm overflow-hidden">
                <BkMedia :src="bodyPhotoUrl(photo.id)" size="fill" />
              </div>
              <span class="block bk-metric text-2xs text-ink-faint mt-0.5">{{ photo.date }}</span>
            </button>
            <span class="absolute top-1 right-1 rounded-sm bg-void/60">
              <AuIconButton
                :icon="X"
                tone="danger"
                :data-testid="`delete-body-photo-${photo.id}`"
                :label="t('common.delete')"
                @click="removePhoto(photo.id)"
              />
            </span>
          </div>
          </TransitionGroup>
        </div>
        <AuButton variant="primary" size="lg"
          v-if="comparePair.length === 2"
          block
          data-testid="body-photo-compare"
          @click="compareOpen = true"
        >
          {{ t('body.photos.compare') }}
        </AuButton>
      </template>
    </div>

    <!-- comparador antes/después: las dos seleccionadas, la más antigua a la izquierda -->
    <AuDialog presentation="sheet" :open="compareOpen" :title="t('body.photos.compareTitle')" @update:open="$event || (compareOpen = false)">
      <div class="grid grid-cols-2 gap-2" data-testid="body-photo-comparison">
        <div v-for="photo in comparePair" :key="photo.id" class="space-y-1">
          <!-- v0.26.0: marco 9:16 uniforme — ambos lados del comparador
               idénticos, con blur-up y placeholder custom via BkMedia -->
          <div class="w-full aspect-[9/16] rounded-sm overflow-hidden">
            <BkMedia :src="bodyPhotoUrl(photo.id)" size="fill" />
          </div>
          <p class="bk-metric text-xs text-ink-faint text-center">{{ photo.date }}</p>
        </div>
      </div>
    </AuDialog>

    <AuDialog presentation="sheet" :open="sheetOpen" :title="editingEntry ? t('body.editEntry') : t('body.newEntry')" @update:open="$event || (closeSheet())">
      <div class="space-y-3">
        <AuField :label="t('body.date')">
        <AuDateField v-model="date" />
      </AuField>
        <AuField :label="`${t('body.weight')} (${units})`" label-inside>
          <AuInput v-model="weightStr" inputmode="decimal" class="font-mono" />
        </AuField>
        <AuField :label="`${t('body.waist')} (cm)`" label-inside>
          <AuInput v-model="waistStr" inputmode="decimal" class="font-mono" />
        </AuField>
        <AuField :label="`${t('body.chest')} (cm)`" label-inside>
          <AuInput v-model="chestStr" inputmode="decimal" class="font-mono" />
        </AuField>
        <AuField :label="`${t('body.arm')} (cm)`" label-inside>
          <AuInput v-model="armStr" inputmode="decimal" class="font-mono" />
        </AuField>
        <AuField :label="`${t('body.thigh')} (cm)`" label-inside>
          <AuInput v-model="thighStr" inputmode="decimal" class="font-mono" />
        </AuField>
        <AuField :label="`${t('body.hip')} (cm)`" label-inside>
          <AuInput v-model="hipStr" inputmode="decimal" class="font-mono" />
        </AuField>
        <p v-if="formError" data-testid="body-form-error" class="text-sm text-danger">{{ formError }}</p>
        <AuButton variant="primary" size="lg" data-testid="save-body-entry" block :loading="loading" @click="save">
          {{ t('common.save') }}
        </AuButton>
      </div>
    </AuDialog>
  </div>
</template>
