<script setup>
import { computed } from 'vue'

const props = defineProps({
  items: { type: Array, default: () => [] },
  compact: { type: Boolean, default: false },
})
const maximum = computed(() => Math.max(1, ...props.items.map(item => item.count)))
const total = computed(() => props.items.reduce((sum, item) => sum + item.count, 0))
const summary = computed(() => props.items.map(item => `${item.label} ${item.count} 人`).join('，'))
</script>

<template>
  <div class="distribution" :class="{ 'distribution--compact': compact }" role="img" :aria-label="`成绩分布，共 ${total} 份已录入成绩。${summary}`">
    <div v-for="(item, index) in items" :key="item.label" class="distribution-item" :class="`distribution-item--${index}`">
      <span class="distribution-count mono">{{ item.count }}</span>
      <div class="distribution-track" aria-hidden="true">
        <span class="distribution-bar" :style="{ height: `${item.count ? Math.max(7, item.count / maximum * 100) : 0}%` }"></span>
      </div>
      <span class="distribution-label">{{ item.label }}</span>
    </div>
  </div>
</template>

<style scoped>
.distribution { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); align-items: end; gap: clamp(8px, 2vw, 20px); min-height: 224px; padding: 18px 8px 4px; }
.distribution-item { display: grid; grid-template-rows: 25px 150px 30px; align-items: end; justify-items: center; gap: 7px; min-width: 0; }
.distribution-count { color: var(--ink); font-size: 15px; font-weight: 650; }
.distribution-track { display: flex; align-items: flex-end; justify-content: center; width: min(48px, 76%); height: 150px; border-radius: 8px 8px 4px 4px; background: linear-gradient(to top, #f0f2ec 0, #f0f2ec 100%); overflow: hidden; }
.distribution-bar { display: block; width: 100%; min-height: 0; border-radius: 8px 8px 4px 4px; background: #8d9b7a; transition: height .35s ease; }
.distribution-item--0 .distribution-bar { background: #b8796d; }
.distribution-item--1 .distribution-bar { background: #c2a679; }
.distribution-item--2 .distribution-bar { background: #a6b093; }
.distribution-item--3 .distribution-bar { background: #7f926a; }
.distribution-item--4 .distribution-bar { background: #49603d; }
.distribution-label { color: var(--muted); font-size: 11px; text-align: center; white-space: nowrap; }
.distribution--compact { min-height: 180px; }
.distribution--compact .distribution-item { grid-template-rows: 22px 112px 28px; }
.distribution--compact .distribution-track { height: 112px; }
@media (max-width: 560px) {
  .distribution { gap: 5px; padding-inline: 0; }
  .distribution-label { font-size: 10px; white-space: normal; line-height: 1.25; }
  .distribution-track { width: 72%; }
}
@media (prefers-reduced-motion: reduce) { .distribution-bar { transition: none; } }
</style>
