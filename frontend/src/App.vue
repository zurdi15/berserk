<script setup lang="ts">
import { AuToaster, provideAudhumlaLocale } from 'audhumla'
import { useI18n } from 'vue-i18n'

// Los componentes de Audhumla (steppers, campos de fecha y hora…) hablan el idioma de Berserk.
const { locale } = useI18n()
provideAudhumlaLocale(() => (locale.value === 'en' ? 'en' : 'es'))
</script>

<template>
  <RouterView />
  <AuToaster />
</template>
