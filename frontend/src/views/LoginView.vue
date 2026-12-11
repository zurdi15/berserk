<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'

import { SSO_LOGIN_URL } from '@/api/auth'
import { resolveApiErrorMessage } from '@/utils/apiErrors'
import { finishAppSso, startAppSso } from '@/utils/appSso'
import { canNativeSso } from '@/utils/nativeShell'
import BkButton from '@/lib/BkButton.vue'
import BkField from '@/lib/BkField.vue'
import BkRune from '@/lib/BkRune.vue'
import { useAuthStore } from '@/stores/auth'

// item 6 (post-0.3.0): la causa real del "scroll" que veía zurdi era el html
// forzando un scrollbar/gutter permanente (ver base.css) — el contenido de
// por sí cabe con margen de sobra incluso en un móvil bajo (~112px rune+
// título + 32px de gap + ~254px del form ≈ 400px, frente a los ~640-850px
// típicos). gap-6 (antes gap-8, ver <template>) es un margen extra de
// seguridad para viewports realmente cortos (apaisado, teclado abierto), no
// una respuesta a un desbordamiento real medido.
const auth = useAuthStore()
const router = useRouter()
const route = useRoute()
const { t } = useI18n()

const username = ref('')
const password = ref('')
const error = ref('')
const loading = ref(false)
const redirecting = ref(false)

// el callback OIDC vuelve aquí con ?sso=<motivo> cuando no puede abrir sesión
const ssoError = ref(
  route?.query.sso === 'unknown_user'
    ? t('auth.ssoUnknownUser')
    : route?.query.sso
      ? t('auth.ssoFailed')
      : '',
)

async function startSso() {
  ssoError.value = ''
  if (!canNativeSso()) {
    redirecting.value = true
    window.location.assign(SSO_LOGIN_URL)
    return
  }
  // sin spinner: la app se queda detrás del navegador y, si el usuario lo
  // cierra sin entrar, el botón tiene que seguir sirviendo
  try {
    await startAppSso()
  } catch {
    ssoError.value = t('auth.ssoFailed')
  }
}

// la shell vuelve del navegador a /login?app_code=…
onMounted(async () => {
  const code = route?.query.app_code
  if (typeof code !== 'string') return
  redirecting.value = true
  try {
    await finishAppSso(code)
    await auth.refreshMe()
    await router.replace({ name: 'today' })
  } catch {
    ssoError.value = t('auth.ssoFailed')
    redirecting.value = false
  }
})

async function submit() {
  loading.value = true
  error.value = ''
  try {
    await auth.login(username.value, password.value)
    router.push({ name: 'today' })
  } catch (e) {
    // v0.40.2: mismo resolvedor que los toasts — un 502 con el servidor
    // reiniciando dice eso, no "algo ha fallado"
    error.value = resolveApiErrorMessage(e)
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <main class="min-h-dvh flex flex-col items-center justify-center gap-6 px-6 bk-safe-top">
    <Transition name="bk-pop" appear>
      <div class="flex flex-col items-center gap-3">
        <BkRune name="berserk" :size="72" carve tone="aurora" />
        <h1 class="font-display font-bold text-3xl tracking-widest uppercase">
          {{ $t('app.name') }}
        </h1>
      </div>
    </Transition>
    <Transition name="bk-rise" appear>
      <div class="bk-slab w-full max-w-sm p-6 flex flex-col gap-4">
        <h2 class="bk-title text-ink-muted">
          {{ $t('auth.loginTitle') }}
        </h2>
        <p v-if="ssoError" role="alert" class="text-sm text-danger">{{ ssoError }}</p>
        <form v-if="auth.passwordLogin" class="flex flex-col gap-4" @submit.prevent="submit">
          <BkField v-model="username" :label="$t('auth.username')" autocomplete="username" />
          <BkField
            v-model="password"
            :label="$t('auth.password')"
            type="password"
            autocomplete="current-password"
            :error="error || undefined"
          />
          <BkButton type="submit" :loading="loading" block>{{ $t('auth.login') }}</BkButton>
        </form>
        <BkButton
          v-if="auth.sso"
          data-testid="sso-btn"
          :variant="auth.passwordLogin ? 'ghost' : 'primary'"
          :loading="redirecting"
          block
          @click="startSso"
        >
          {{ $t('auth.sso') }}
        </BkButton>
      </div>
    </Transition>
  </main>
</template>
