<script setup lang="ts">
import { AuButton, AuField, AuInput } from 'audhumla'
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'

import { resolveApiErrorMessage } from '@/utils/apiErrors'
import { isPasswordValid, passwordErrorKey } from '@/utils/passwordValidation'
import BkRune from '@/lib/BkRune.vue'
import { useAuthStore } from '@/stores/auth'

// item 6 (post-0.3.0): mismo ajuste que LoginView.vue — ver ese archivo para
// la aritmética completa y el porqué real del "scroll" (gutter del html, no
// un desbordamiento de contenido)
const { t } = useI18n()
const auth = useAuthStore()
const router = useRouter()

const username = ref('')
const password = ref('')
const error = ref('')
const loading = ref(false)

// item (v0.4.0): validación de cliente ANTES de someter — la primera cuenta
// de la instancia no debería descubrir una contraseña inválida vía un 422
// mudo (ver PasswordCard.vue / apiErrors.ts para el mismo arreglo en el resto de la app)
const clientPasswordError = computed(() => passwordErrorKey(password.value))
// el error del servidor (ver submit) tiene prioridad si YA se sometió y
// falló por otra razón (username_taken, etc.) — el de cliente solo cubre la
// propia contraseña, y se recalcula en vivo mientras se teclea
// clientPasswordError es una CLAVE i18n; error ya viene resuelto (v0.40.2)
const fieldError = computed(() => (clientPasswordError.value ? t(clientPasswordError.value) : error.value || null))

async function submit() {
  if (!isPasswordValid(password.value)) return
  loading.value = true
  error.value = ''
  try {
    await auth.bootstrapAccount(username.value, password.value)
    router.push({ name: 'today' })
  } catch (e) {
    error.value = resolveApiErrorMessage(e)
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <main class="min-h-dvh flex flex-col items-center justify-center gap-6 px-6 bk-safe-top">
    <Transition name="bk-pop" appear>
      <BkRune name="berserk" :size="72" carve tone="aurora" />
    </Transition>
    <Transition name="bk-rise" appear>
      <form class="bk-slab w-full max-w-sm p-6 flex flex-col gap-4" @submit.prevent="submit">
        <div>
          <h2 class="bk-title text-ink">
            {{ $t('auth.bootstrapTitle') }}
          </h2>
          <p class="text-sm text-ink-faint mt-1">{{ $t('auth.bootstrapHint') }}</p>
        </div>
        <AuField :label="$t('auth.username')" label-inside>
          <AuInput v-model="username" autocomplete="username" />
        </AuField>
        <AuField :label="$t('auth.password')" :error="fieldError || undefined" label-inside>
          <AuInput v-model="password" type="password" autocomplete="new-password" />
        </AuField>
        <AuButton variant="primary" size="lg" type="submit" :loading="loading" :disabled="!isPasswordValid(password)" block>
          {{ $t('auth.create') }}
        </AuButton>
      </form>
    </Transition>
  </main>
</template>
