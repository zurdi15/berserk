<script setup lang="ts">
import { FileText } from '@lucide/vue'
import { AuDialog, AuIconButton } from 'audhumla'
import { ref } from 'vue'
import { useI18n } from 'vue-i18n'


const props = defineProps<{
  exerciseId: number
  exerciseName: string
  note: string
}>()

const { t } = useI18n()
const open = ref(false)
</script>

<template>
  <template v-if="note">
    <AuIconButton
      round
      :icon="FileText"
      :label="t('library.viewExerciseNote', { name: exerciseName })"
      :title="t('library.viewExerciseNote', { name: exerciseName })"
      class="text-accent hover:bg-accent-subtle hover:text-accent"
      :data-testid="`exercise-note-button-${exerciseId}`"
      @click.stop="open = true"
    />

    <AuDialog presentation="sheet" :open="open" :title="t('library.exerciseNoteTitle', { name: exerciseName })" @update:open="$event || (open = false)">
      <p
        class="whitespace-pre-wrap break-words text-sm text-ink"
        :data-testid="`exercise-note-content-${exerciseId}`"
      >
        {{ note }}
      </p>
    </AuDialog>
  </template>
</template>
