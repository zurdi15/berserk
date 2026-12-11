<script setup lang="ts">
import { AuButton, AuCard, AuField, AuSelect, toast } from 'audhumla'
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'

import { updateSettings } from '@/api/auth'
import { toastApiError } from '@/utils/apiErrors'
import { applyLocale } from '@/i18n'
import { useAuthStore } from '@/stores/auth'
import { checkNativeShellUpdate, getWearStatus, isNativeShell, openNativeShellDownload, type WearStatus } from '@/utils/nativeShell'
import { setTheme } from '@/utils/theme'
import { disableWebPush, enableWebPush, getWebPushState, sendWebPushTest, type WebPushState } from '@/utils/webPush'
// v0.14.2 (zurdi: "pon en algún sitio la versión actual"): la versión del
// bundle desplegado — verdad de build (package.json en el momento de
// compilar), la misma que ve el shell Android porque carga este bundle del
// servidor. Con el sufijo · app se distingue shell de navegador.
import { version as appVersion } from '../../../package.json'
import { getThemeMode, getTimerNotificationStyle, setTimerNotificationStyle, type ThemeMode, type TimerNotificationStyle } from '@/utils/uiPrefs'

// v0.27.0 (zurdi: "el tema del perfil y los ajustes está descolocado"): esta
// tarjeta se queda SOLO con lo que es la web app —tema, idioma, unidades,
// zona horaria, versión desplegada/actualización del shell—. El color de
// usuario y la contraseña se mudaron a la sección Cuenta (AccountCard), que
// es donde vive la identidad.
const { t } = useI18n()
const auth = useAuthStore()

const locale = ref(auth.user!.locale)
const units = ref(auth.user!.units)
const timezone = ref(auth.user!.timezone)
const timezones = Intl.supportedValuesOf('timeZone')
// v0.4.0: preferencia de tema — puramente de cliente (localStorage vía
// uiPrefs), NO pasa por updateSettings/el backend, a diferencia de todo lo
// demás en esta tarjeta (ver el why-comment en utils/uiPrefs.ts)
const theme = ref<ThemeMode>(getThemeMode())

// v0.16.0 (zurdi: "que la apk te avise o lo que sea para actualizarse"): si
// el shell instalado va por detrás del bundle, aquí vive la descarga (el
// toast del boot en ShellView solo apunta a esta tarjeta)
const shellUpdateAvailable = ref(false)
// v0.28.0 reloj (zurdi): si el móvil ve un Galaxy Watch y si ese reloj tiene
// la app de berserk — la primera pregunta de cualquier "no me sale el
// cronómetro en el reloj". Solo en la shell; en web no existe el puente.
const wearStatus = ref<WearStatus | null>(null)
// v0.33.0: estilo de la notificación del cronómetro en la shell (ver uiPrefs)
const timerNotificationStyle = ref<TimerNotificationStyle>(getTimerNotificationStyle())
const wearStatusLabel = computed(() => {
  const status = wearStatus.value
  if (!status || !status.playServices) return null
  if (status.appInstalled) return t('profile.wear.linked', { name: status.watchName ?? 'Wear OS' })
  if (status.connected) return t('profile.wear.appMissing')
  return t('profile.wear.none')
})
// v0.36.0 Web Push (zurdi: el iPhone de su novia, sin app nativa): estado
// del aviso por push en ESTE navegador; la fila solo aparece donde tiene
// sentido (nunca en la shell, que ya avisa en nativo)
const pushState = ref<WebPushState>(getWebPushState())
const pushBusy = ref(false)
async function togglePush() {
  pushBusy.value = true
  try {
    pushState.value = pushState.value === 'on' ? await disableWebPush() : await enableWebPush()
    if (pushState.value === 'off') toast.danger( t('profile.push.failed'))
  } catch (error) {
    pushState.value = getWebPushState()
    toastApiError(error)
  } finally {
    pushBusy.value = false
  }
}
async function testPush() {
  pushBusy.value = true
  try {
    const count = await sendWebPushTest()
    toast.info( count ? t('profile.push.testSent', { count }) : t('profile.push.testNone'))
  } catch (error) {
    toastApiError(error)
  } finally {
    pushBusy.value = false
  }
}

onMounted(() => {
  void checkNativeShellUpdate(appVersion).then(({ available }) => {
    shellUpdateAvailable.value = available
  })
  if (isNativeShell()) {
    void getWearStatus().then((status) => {
      wearStatus.value = status
    })
  }
})

function downloadShellUpdate() {
  void openNativeShellDownload(appVersion)
}

async function save(partial: Parameters<typeof updateSettings>[0]) {
  try {
    // aplicar locale al instante para feedback inmediato; la persistencia viene después
    if (partial.locale) applyLocale(partial.locale)
    auth.user = await updateSettings(partial)
    toast.info( t('common.saved'))
  } catch (error) {
    toastApiError(error)
  }
}

function pickTheme(mode: ThemeMode) {
  theme.value = mode
  setTheme(mode)
}
</script>

<template>
  <!-- v0.27.0: sin título propio — la sección ya se titula "Ajustes" en la
       fila de vuelta, y repetirlo dentro solo añadía ruido -->
  <AuCard>
    <div class="space-y-4">
      <AuField :label="$t('profile.theme')" data-testid="theme-select">
<AuSelect v-model="theme" @update:model-value="(val) => pickTheme(val as ThemeMode)" :items="[
          { value: 'system', label: $t('profile.themeSystem') },
          { value: 'dark', label: $t('profile.themeDark') },
          { value: 'light', label: $t('profile.themeLight') },
        ]" :searchable="([
          { value: 'system', label: $t('profile.themeSystem') },
          { value: 'dark', label: $t('profile.themeDark') },
          { value: 'light', label: $t('profile.themeLight') },
        ]).length > 15" />
</AuField>

      <AuField :label="$t('profile.locale')" data-testid="locale-select">
<AuSelect v-model="locale" @update:model-value="(val) => save({ locale: val as 'es' | 'en' })" :items="[
          { value: 'es', label: 'Español' },
          { value: 'en', label: 'English' },
        ]" :searchable="([
          { value: 'es', label: 'Español' },
          { value: 'en', label: 'English' },
        ]).length > 15" />
</AuField>

      <AuField :label="$t('profile.units')" data-testid="units-select">
<AuSelect v-model="units" @update:model-value="(val) => save({ units: val as 'kg' | 'lb' })" :items="[
          { value: 'kg', label: 'kg' },
          { value: 'lb', label: 'lb' },
        ]" :searchable="([
          { value: 'kg', label: 'kg' },
          { value: 'lb', label: 'lb' },
        ]).length > 15" />
</AuField>

      <AuField :label="$t('profile.timezone')" data-testid="timezone-select">
        <AuSelect v-model="timezone" @update:model-value="(val) => save({ timezone: val })" :items="timezones.map(tz => ({ value: tz, label: tz }))" :searchable="(timezones.map(tz => ({ value: tz, label: tz }))).length > 15" />
      </AuField>

      <!-- v0.33.0: solo en la shell — cómo se pinta el cronómetro en la barra
           de Android (chip en vivo / tarjeta grande); aplica al siguiente timer -->
      <AuField v-if="isNativeShell()" :label="$t('profile.timerNotification')" data-testid="timer-notification-select">
<AuSelect v-model="timerNotificationStyle" @update:model-value="(val) => setTimerNotificationStyle(val as TimerNotificationStyle)" :items="[
          { value: 'live', label: $t('profile.timerNotificationLive') },
          { value: 'card', label: $t('profile.timerNotificationCard') },
        ]" :searchable="([
          { value: 'live', label: $t('profile.timerNotificationLive') },
          { value: 'card', label: $t('profile.timerNotificationCard') },
        ]).length > 15" />
</AuField>

      <!-- v0.36.0 Web Push: avisos de fin de descanso/cardio en la PWA (iPhone
           incluido, instalada en la pantalla de inicio). Oculta en la shell. -->
      <div v-if="pushState !== 'unsupported'" class="space-y-2" data-testid="push-row">
        <p class="text-xs font-semibold text-ink-muted uppercase tracking-wide">{{ $t('profile.push.label') }}</p>
        <p v-if="pushState === 'needs-install'" class="text-2xs text-ink-faint">{{ $t('profile.push.needsInstall') }}</p>
        <p v-else-if="pushState === 'denied'" class="text-2xs text-ink-faint">{{ $t('profile.push.denied') }}</p>
        <template v-else>
          <p class="text-2xs text-ink-faint">{{ pushState === 'on' ? $t('profile.push.on') : $t('profile.push.hint') }}</p>
          <div class="grid grid-cols-2 gap-2">
            <AuButton
              :variant="pushState === 'on' ? 'secondary' : 'primary'"
              block
              :disabled="pushBusy"
              data-testid="push-toggle"
              @click="togglePush"
            >
              {{ pushState === 'on' ? $t('profile.push.disable') : $t('profile.push.enable') }}
            </AuButton>
            <AuButton variant="secondary" v-if="pushState === 'on'" block :disabled="pushBusy" data-testid="push-test" @click="testPush">
              {{ $t('profile.push.test') }}
            </AuButton>
          </div>
        </template>
      </div>

      <!-- v0.14.2: versión desplegada, visible para poder verificar que la
           PWA/shell ya corre el último bundle -->
      <p class="bk-metric text-2xs text-ink-faint text-center pt-2" data-testid="app-version">
        berserk v{{ appVersion }}<template v-if="isNativeShell()"> · app</template>
      </p>
      <!-- v0.28.0 reloj: estado del enlace con el Galaxy Watch (solo shell) -->
      <p v-if="wearStatusLabel" class="text-2xs text-ink-faint text-center" data-testid="wear-status">
        {{ wearStatusLabel }}
      </p>
      <!-- v0.16.0: APK instalada más vieja que el bundle → descarga directa
           de la release (el asset se llama berserk-vX.Y.Z.apk) -->
      <AuButton variant="secondary"
        v-if="shellUpdateAvailable"
        block
        data-testid="shell-update-btn"
        @click="downloadShellUpdate"
      >
        {{ t('profile.updateShell', { version: appVersion }) }}
      </AuButton>
    </div>
  </AuCard>
</template>
