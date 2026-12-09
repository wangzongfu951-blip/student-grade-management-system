<script setup>
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'

let sequence = 0

const props = defineProps({
  modelValue: { type: [String, Number], default: '' },
  options: { type: Array, default: () => [] },
  id: { type: String, default: '' },
  ariaLabel: { type: String, default: '选择项' },
  placeholder: { type: String, default: '请选择' },
  icon: { type: String, default: '' },
  size: { type: String, default: 'md' },
  disabled: { type: Boolean, default: false },
  loading: { type: Boolean, default: false },
  invalid: { type: Boolean, default: false },
  block: { type: Boolean, default: false },
  emptyText: { type: String, default: '暂无可选项' },
})
const emit = defineEmits(['update:modelValue', 'change'])

sequence += 1
const listId = `glass-select-list-${sequence}`
const trigger = ref(null)
const panel = ref(null)
const open = ref(false)
const activeIndex = ref(-1)
const available = ref(296)
const placement = ref({})
let typeBuffer = ''
let typeTimer = 0

const items = computed(() => props.options.map(option => {
  const record = option && typeof option === 'object' ? option : { value: option }
  return {
    value: record.value ?? '',
    label: String(record.label ?? record.value ?? ''),
    hint: String(record.hint ?? ''),
    disabled: Boolean(record.disabled),
  }
}))

const same = (left, right) => String(left ?? '') === String(right ?? '')
const selectedIndex = computed(() => items.value.findIndex(item => same(item.value, props.modelValue)))
const selected = computed(() => items.value[selectedIndex.value] || null)
const currentLabel = computed(() => props.loading ? '加载中…' : selected.value?.label || props.placeholder)

function optionId(index) {
  return `${listId}-option-${index}`
}

function firstEnabled() {
  return items.value.findIndex(item => !item.disabled)
}

function lastEnabled() {
  for (let index = items.value.length - 1; index >= 0; index -= 1) if (!items.value[index].disabled) return index
  return -1
}

/* 弹层挂到 body，避免被表格与面板的 overflow 裁剪，因此按视口坐标定位。 */
function measure() {
  const element = trigger.value
  if (!element) return
  const rect = element.getBoundingClientRect()
  const gap = 6
  const viewportHeight = window.innerHeight
  const spaceBelow = viewportHeight - rect.bottom - gap - 10
  const spaceAbove = rect.top - gap - 10
  const desired = Math.min(items.value.length * 36 + 14, 296)
  const below = spaceBelow >= Math.min(desired, 168) || spaceBelow >= spaceAbove
  available.value = Math.max(112, below ? spaceBelow : spaceAbove)
  const maxHeight = Math.max(112, Math.min(desired, available.value))
  const width = Math.max(rect.width, 168)
  const maxLeft = Math.max(8, window.innerWidth - width - 8)
  const left = Math.min(Math.max(8, rect.left), maxLeft)
  placement.value = below
    ? { top: `${Math.round(rect.bottom + gap)}px`, left: `${Math.round(left)}px`, width: `${Math.round(width)}px`, maxHeight: `${Math.round(maxHeight)}px` }
    : { bottom: `${Math.round(viewportHeight - rect.top + gap)}px`, left: `${Math.round(left)}px`, width: `${Math.round(width)}px`, maxHeight: `${Math.round(maxHeight)}px` }
}

/* 先按内容实际高度自适应，空间不足时才滚动，避免最后一项被裁切。 */
function fitPanel() {
  const list = panel.value?.querySelector('.glass-select-list')
  if (!list) return
  const needed = list.scrollHeight + 12
  placement.value = { ...placement.value, maxHeight: `${Math.round(Math.max(112, Math.min(needed, available.value)))}px` }
}

function scrollActive() {
  const target = panel.value?.querySelector('[data-active="true"]')
  target?.scrollIntoView({ block: 'nearest' })
}

function onPointerDown(event) {
  if (trigger.value?.contains(event.target) || panel.value?.contains(event.target)) return
  closeMenu()
}

function addListeners() {
  document.addEventListener('pointerdown', onPointerDown, true)
  window.addEventListener('resize', onViewportChange)
  window.addEventListener('scroll', onViewportChange, true)
}

function removeListeners() {
  document.removeEventListener('pointerdown', onPointerDown, true)
  window.removeEventListener('resize', onViewportChange)
  window.removeEventListener('scroll', onViewportChange, true)
}

function onViewportChange() {
  measure()
  fitPanel()
}

function openMenu(prefer) {
  if (props.disabled || props.loading || open.value) return
  measure()
  const fallback = selectedIndex.value >= 0 ? selectedIndex.value : firstEnabled()
  activeIndex.value = prefer === 'last' ? lastEnabled() : fallback
  open.value = true
  addListeners()
  nextTick(() => { fitPanel(); scrollActive() })
}

function closeMenu() {
  if (!open.value) return
  open.value = false
  removeListeners()
}

function toggle() {
  if (open.value) closeMenu()
  else openMenu()
}

function commit(index) {
  const item = items.value[index]
  if (!item || item.disabled) return
  closeMenu()
  if (!same(item.value, props.modelValue)) {
    emit('update:modelValue', item.value)
    emit('change', item.value)
  }
  nextTick(() => trigger.value?.focus())
}

function move(step) {
  if (!items.value.length) return
  const total = items.value.length
  let cursor = activeIndex.value
  for (let attempt = 0; attempt < total; attempt += 1) {
    cursor = (cursor + step + total) % total
    if (!items.value[cursor].disabled) { activeIndex.value = cursor; break }
  }
  nextTick(scrollActive)
}

function typeahead(character) {
  window.clearTimeout(typeTimer)
  typeBuffer += character.toLowerCase()
  typeTimer = window.setTimeout(() => { typeBuffer = '' }, 600)
  const total = items.value.length
  const start = activeIndex.value >= 0 ? activeIndex.value + 1 : 0
  for (let step = 0; step < total; step += 1) {
    const index = (start + step) % total
    const item = items.value[index]
    if (!item.disabled && item.label.toLowerCase().startsWith(typeBuffer)) {
      activeIndex.value = index
      nextTick(scrollActive)
      return
    }
  }
}

function onKeydown(event) {
  const { key } = event
  if (key === 'Escape') {
    if (!open.value) return
    event.preventDefault()
    closeMenu()
    return
  }
  if (key === 'Tab') { closeMenu(); return }
  if (!open.value) {
    if (key === 'ArrowDown' || key === 'ArrowUp' || key === 'Enter' || key === ' ') {
      event.preventDefault()
      openMenu(key === 'ArrowUp' ? 'last' : 'selected')
    }
    return
  }
  if (key === 'ArrowDown') { event.preventDefault(); move(1) }
  else if (key === 'ArrowUp') { event.preventDefault(); move(-1) }
  else if (key === 'Home') { event.preventDefault(); activeIndex.value = firstEnabled(); nextTick(scrollActive) }
  else if (key === 'End') { event.preventDefault(); activeIndex.value = lastEnabled(); nextTick(scrollActive) }
  else if (key === 'Enter' || key === ' ') { event.preventDefault(); commit(activeIndex.value) }
  else if (key.length === 1) typeahead(key)
}

watch(() => props.modelValue, () => { if (open.value) activeIndex.value = selectedIndex.value })
watch(() => props.disabled, value => { if (value) closeMenu() })
watch(() => props.options, () => {
  if (!open.value) return
  activeIndex.value = Math.min(activeIndex.value, items.value.length - 1)
  nextTick(measure)
})

onBeforeUnmount(() => {
  removeListeners()
  window.clearTimeout(typeTimer)
})

defineExpose({ close: closeMenu })
</script>

<template>
  <div class="glass-select" :class="[`glass-select--${size}`, { 'is-block': block, 'is-invalid': invalid }]">
    <button ref="trigger" :id="id || undefined" type="button" class="glass-select-trigger" :class="{ 'is-placeholder': !selected }"
            :disabled="disabled || loading" role="combobox" :aria-label="ariaLabel" aria-haspopup="listbox"
            :aria-expanded="open" :aria-controls="listId"
            :aria-activedescendant="open && activeIndex >= 0 ? optionId(activeIndex) : undefined"
            @click="toggle" @keydown="onKeydown">
      <i v-if="icon" class="icon" :class="icon" aria-hidden="true"></i>
      <span class="glass-select-value">{{ currentLabel }}</span>
      <svg class="glass-select-chevron" viewBox="0 0 12 8" aria-hidden="true">
        <path d="M1.2 1.6 6 6.4 10.8 1.6" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" />
      </svg>
    </button>
    <Teleport to="body">
      <div v-if="open" ref="panel" class="glass-select-panel" :style="placement">
        <ul :id="listId" class="glass-select-list" role="listbox" :aria-label="ariaLabel">
          <li v-for="(item, index) in items" :id="optionId(index)" :key="`${item.label}-${index}`" role="option"
              :aria-selected="index === selectedIndex" :aria-disabled="item.disabled || undefined"
              :data-active="index === activeIndex"
              :class="{ 'is-active': index === activeIndex, 'is-selected': index === selectedIndex, 'is-disabled': item.disabled }"
              @pointerenter="!item.disabled && (activeIndex = index)" @click="commit(index)">
            <span class="glass-select-option">
              <span class="glass-select-label">{{ item.label }}</span>
              <small v-if="item.hint" class="glass-select-hint">{{ item.hint }}</small>
            </span>
          </li>
          <li v-if="!items.length" class="glass-select-empty">{{ emptyText }}</li>
        </ul>
      </div>
    </Teleport>
  </div>
</template>

<style scoped>
.glass-select { position: relative; display: inline-flex; max-width: 100%; }
.glass-select.is-block { display: flex; width: 100%; }
.glass-select-trigger {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  min-height: 39px;
  padding: 6px 11px;
  border: 1px solid var(--glass-edge, #dce2d6);
  border-radius: 12px;
  background: var(--glass-control, #fafbf8);
  box-shadow: var(--glass-inset, none);
  -webkit-backdrop-filter: var(--glass-blur, none);
  backdrop-filter: var(--glass-blur, none);
  color: var(--ink);
  font: inherit;
  font-size: 13px;
  text-align: left;
  cursor: pointer;
  transition: background .15s ease, box-shadow .15s ease;
}
.glass-select-trigger:hover { background: var(--glass-highlight, #ffffff); }
.glass-select-trigger[aria-expanded="true"] { background: var(--glass-highlight, #ffffff); box-shadow: inset 0 0 0 1px #4a7d8a5c; }
.glass-select-trigger:disabled { cursor: not-allowed; opacity: .58; }
.glass-select-trigger.is-invalid { box-shadow: inset 0 0 0 1px #b86153b0; }
.glass-select-value { min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.glass-select-trigger.is-placeholder .glass-select-value { color: var(--muted); }
.glass-select-trigger > .icon { font-size: 16px; color: var(--muted); }
.glass-select-chevron { width: 11px; height: 8px; margin-left: auto; flex: none; color: #46707c; transition: transform .18s ease; }
.glass-select-trigger[aria-expanded="true"] .glass-select-chevron { transform: rotate(180deg); }
.glass-select--sm .glass-select-trigger { min-height: 34px; padding: 4px 9px; border-radius: 10px; font-size: 12px; }

.glass-select-panel {
  position: fixed;
  z-index: 90;
  display: flex;
  padding: 6px;
  border: 1px solid var(--glass-edge, #e2e5de);
  border-radius: 15px;
  background: linear-gradient(152deg, #ffffffc9, #e6f5f4bd 62%, #d9edeecc);
  box-shadow: 0 20px 44px #1c465026, 0 2px 8px #1c465014, inset 0 1px #ffffffe6;
  -webkit-backdrop-filter: blur(26px) saturate(150%);
  backdrop-filter: blur(26px) saturate(150%);
  animation: glass-select-in .13s ease-out;
}
.glass-select-list { min-height: 0; width: 100%; margin: 0; padding: 0; overflow-y: auto; list-style: none; overscroll-behavior: contain; }
.glass-select-list > li {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 10px;
  border-radius: 9px;
  color: var(--glass-ink, #163940);
  font-size: 13px;
  line-height: 1.4;
  cursor: pointer;
}
.glass-select-option { display: grid; min-width: 0; }
.glass-select-label { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.glass-select-hint { color: #4c6b73; font-size: 11px; }
.glass-select-list > li.is-active { background: #ffffffd8; }
.glass-select-list > li.is-selected {
  background: #ffffffcf;
  box-shadow: inset 0 0 0 1px #ffffffd9, 0 2px 8px #24506012;
  font-weight: 620;
}
.glass-select-list > li.is-disabled { opacity: .45; cursor: not-allowed; }
.glass-select-empty { justify-content: center; color: var(--muted); font-size: 12px; cursor: default; }
.glass-select-empty:hover { background: transparent; }

@keyframes glass-select-in {
  from { opacity: 0; transform: translateY(-3px); }
  to { opacity: 1; transform: translateY(0); }
}

@media (prefers-reduced-motion: reduce) {
  .glass-select-panel { animation: none; }
  .glass-select-chevron { transition: none; }
}
</style>
