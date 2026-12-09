<script setup>
defineProps({ label: { type: String, required: true }, tone: { type: String, default: 'neutral' } })
</script>

<template>
  <span class="badge" :class="`badge--${tone}`"><span class="status-dot" aria-hidden="true"></span>{{ label }}</span>
</template>
