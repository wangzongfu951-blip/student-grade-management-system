<script setup>
import { computed, ref } from 'vue'
import { projectTerm, parseScore } from '../grade-policy'

const props = defineProps({ courses: { type: Array, required: true } })
const guesses = ref({})
const pending = computed(() => props.courses.filter(course => !course.published))
const original = computed(() => projectTerm(props.courses, {}))
const projected = computed(() => projectTerm(props.courses, guesses.value))
const delta = computed(() => {
  if (original.value.gpa == null || projected.value?.gpa == null) return ''
  const value = projected.value.gpa - original.value.gpa
  return (value > 0 ? '+' : '') + value.toFixed(2)
})
</script>

<template>
  <details v-if="pending.length" class="panel projection">
    <summary>绩点试算 <span>还有 {{ pending.length }} 门待公布，试试目标分数对绩点的影响</span></summary>
    <p>只用当前筛选范围内的已公布成绩和你填写的假设值。留空不计，输入仅保留在本页，不提交、不导出。</p>
    <div class="projection-grid">
      <div class="scenarios">
        <label v-for="course in pending" :key="course.courseId">
          <span><strong>{{ course.name }}</strong><small>{{ course.termName }} · {{ course.credits }} 学分</small></span>
          <input v-model="guesses[course.courseId]" type="text" inputmode="numeric" maxlength="3"
                 autocomplete="off" placeholder="目标分" :aria-label="course.name + '假设成绩'"
                 :aria-invalid="parseScore(guesses[course.courseId]) === undefined">
        </label>
      </div>
      <div class="estimate" aria-live="polite">
        <template v-if="projected">
          <h3>试算结果 · 已模拟 {{ projected.simulated }} 门</h3>
          <p>平均绩点 <strong>{{ original.gpa ?? '—' }} → {{ projected.gpa ?? '—' }}</strong> <span v-if="delta">（{{ delta }}）</span></p>
          <p>加权平均分 <b>{{ projected.average ?? '—' }}</b> · 可获学分 <b>{{ projected.earned }}</b></p>
        </template>
        <p v-else class="danger-text">目标分请填 0–100 的整数，或清空该项。</p>
        <button class="button button--text" type="button" @click="guesses = {}">清空试算</button>
      </div>
    </div>
    <small>按学分加权。单科及格后绩点为（成绩 − 50）÷ 10。不及格计 0 绩点，学分计入分母但不获得学分。</small>
  </details>
</template>

<style scoped>
.projection { padding: 16px 20px; margin-bottom: var(--gap); }
summary { cursor: pointer; font-weight: 650; font-size: 16px; }
summary span, small, .projection > p { font-size: 13px; font-weight: 400; color: var(--muted); }
summary span { margin-left: 8px; }
.projection > p { margin-top: 10px; }
.projection-grid { display: grid; grid-template-columns: 1.4fr 1fr; align-items: start; gap: 18px; margin: 14px 0; }
.scenarios { max-height: 260px; overflow: auto; }
label { display: flex; justify-content: space-between; align-items: center; gap: 8px; border-bottom: 1px solid var(--line); padding: 9px 4px; }
small { display: block; }
input { width: 90px; background: white; border: 1px solid var(--line); border-radius: 8px; padding: 8px; text-align: center; }
input[aria-invalid="true"] { border-color: var(--danger); }
.estimate { border-radius: 12px; padding: 16px; background: #e4eee4; color: #244442; }
.estimate h3 { margin: 0 0 8px; font-size: 14px; }
.estimate strong { font-size: 22px; font-variant-numeric: tabular-nums; }
.estimate .button { margin-top: 8px; }
@media (max-width: 720px) { .projection-grid { grid-template-columns: 1fr; } summary span { display: block; margin: 4px 0 0; } }
</style>
