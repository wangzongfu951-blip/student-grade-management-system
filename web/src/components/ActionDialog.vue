<script setup>
import { onBeforeUnmount, onMounted, useId, useTemplateRef } from 'vue'

const props = defineProps({
  title: { type: String, required: true },
  description: { type: String, default: '' },
  busy: { type: Boolean, default: false },
})
const emit = defineEmits(['close'])
const titleId = useId()
const descriptionId = useId()
const dialog = useTemplateRef('dialog')

// 原生对话框限制焦点范围，关闭时交还给打开对话框的控件。
onMounted(() => dialog.value?.showModal())
onBeforeUnmount(() => dialog.value?.close())

function requestClose() {
  if (!props.busy) emit('close')
}
</script>

<template>
  <dialog ref="dialog" :aria-labelledby="titleId" :aria-describedby="description ? descriptionId : undefined"
          :aria-busy="busy" @cancel.prevent="requestClose">
    <header class="dialog-header">
      <div>
        <h2 :id="titleId">{{ title }}</h2>
        <p v-if="description" :id="descriptionId">{{ description }}</p>
      </div>
      <button type="button" class="icon-button" aria-label="关闭" :disabled="busy" @click="requestClose">
        <i class="icon i-x" aria-hidden="true"></i>
      </button>
    </header>
    <div class="dialog-body"><slot /></div>
    <footer class="dialog-footer"><slot name="footer" :close="requestClose" /></footer>
  </dialog>
</template>
