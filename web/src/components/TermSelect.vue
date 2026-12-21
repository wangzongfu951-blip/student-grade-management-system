<script setup>
import { computed } from 'vue'
import GlassSelect from './GlassSelect.vue'
import { useResource } from '../use-resource'

const props = defineProps({ disabled: Boolean, modelValue: { type: [String, Number], default: '' }, allLabel: { type: String, default: '全部学期' } })
const emit = defineEmits(['update:modelValue'])
const { data: terms, status, reload } = useResource(() => '/terms')
const options = computed(() => [
  { value: '', label: props.allLabel },
  ...(terms.value || []).map(term => ({ value: String(term.id), label: term.name, hint: term.current ? '当前学期' : '' })),
])
</script>

<template>
  <span class="term-select">
    <GlassSelect :disabled="disabled" :model-value="props.modelValue" :options="options" :loading="status === 'loading'"
                 aria-label="选择学期" @update:model-value="emit('update:modelValue', $event)" />
    <button v-if="status === 'error'" type="button" class="button button--text" @click="reload">重试</button>
  </span>
</template>

<style scoped>
.term-select { display: inline-flex; align-items: center; gap: 7px; max-width: 100%; }
.term-select .button { padding-inline: 3px; }
</style>
