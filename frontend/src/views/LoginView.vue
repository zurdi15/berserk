<script setup lang="ts">
import { AuButton, AuField, AuInput } from 'audhumla'
import { onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'

import { SSO_LOGIN_URL } from '@/api/auth'
import { resolveApiErrorMessage } from '@/utils/apiErrors'
import { finishAppSso, startAppSso } from '@/utils/appSso'
import { canNativeSso } from '@/utils/nativeShell'
import { useAuthStore } from '@/stores/auth'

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
  <!-- mismas medidas que AuLoginScreen de Audhumla, para que el login sea igual
       en todas las apps; se replica con las piezas Bk porque sus tokens
       chocarían con los de aquí -->
  <main class="min-h-dvh flex items-center justify-center px-4 bk-safe-top">
    <Transition name="bk-rise" appear>
      <div class="bk-slab w-full max-w-sm p-6 text-center">
        <img src="/icons/berserk.svg" alt="" class="mx-auto size-16" />
        <h1 class="mt-4 font-display text-base font-semibold">Berserk</h1>
        <p class="login-tagline mt-1 text-ink-muted">{{ $t('auth.tagline') }}</p>
        <div class="login-ways mt-6 grid gap-2 text-left">
          <p v-if="ssoError" role="alert" class="text-sm text-danger">{{ ssoError }}</p>
          <form v-if="auth.passwordLogin" class="flex flex-col gap-4 mb-2" @submit.prevent="submit">
            <AuField :label="$t('auth.username')" label-inside>
              <AuInput v-model="username" autocomplete="username" />
            </AuField>
            <AuField :label="$t('auth.password')" :error="error || undefined" label-inside>
              <AuInput v-model="password" type="password" autocomplete="current-password" />
            </AuField>
            <AuButton variant="primary" size="lg" type="submit" :loading="loading" block>{{ $t('auth.login') }}</AuButton>
          </form>
          <AuButton size="lg"
            v-if="auth.sso"
            data-testid="sso-btn"
            :variant="auth.passwordLogin ? 'secondary' : 'primary'"
            :loading="redirecting"
            :aria-label="$t('auth.sso')"
            block
            @click="startSso"
          >
            <svg
              class="size-5"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              stroke-width="2"
              stroke-linecap="round"
              stroke-linejoin="round"
              aria-hidden="true"
            >
              <path d="M15 3h4a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2h-4M10 17l5-5-5-5M15 12H3" />
            </svg>
            SSO
          </AuButton>
        </div>
      </div>
    </Transition>
  </main>
</template>

<style scoped>
.login-tagline {
  font-size: 0.8125rem;
  line-height: 1.25rem;
}
.login-ways :deep(button[type='submit']),
.login-ways :deep([data-testid='sso-btn']) {
  height: 2.75rem;
}
</style>
