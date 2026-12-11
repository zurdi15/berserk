<script setup lang="ts">
import { provideAudhumlaLocale } from 'audhumla'
import { useI18n } from 'vue-i18n'

import BkToast from '@/lib/BkToast.vue'

// Los componentes de Audhumla (steppers, campos de fecha y hora…) hablan el idioma de Berserk.
const { locale } = useI18n()
provideAudhumlaLocale(() => (locale.value === 'en' ? 'en' : 'es'))
</script>

<template>
  <RouterView />
  <BkToast />
</template>
