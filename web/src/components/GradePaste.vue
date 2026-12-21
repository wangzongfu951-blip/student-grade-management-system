<script setup>
import { computed, ref } from 'vue'
import { parts, previewColumn } from '../grade-policy'
import ActionDialog from './ActionDialog.vue'

const props = defineProps({ rows: { type: Array, required: true }, values: { type: Object, required: true } })
const emit = defineEmits(['apply', 'close'])
const field = ref('regular')
const input = ref('')
const columns = [...parts, { key: 'manual', label: '总分' }]
const preview = computed(() => previewColumn(input.value, props.rows, props.values, field.value))
const valid = computed(() => !preview.value.errors.length && preview.value.changes.length > 0)
</script>
<template>
  <ActionDialog title="按学号粘贴成绩" description="从表格复制学号和一列分数。按本班名单匹配，行序不限。" @close="emit('close')">
    <div class="segmented" role="group" aria-label="粘贴到哪一列">
      <button v-for="col in columns" :key="col.key" type="button" :aria-pressed="field === col.key"
              @click="field = col.key">{{ col.label }}</button>
    </div>
    <label for="grade-paste">每行一个学号和分数，用空格、制表符或逗号隔开</label>
    <textarea id="grade-paste" v-model="input" rows="5" maxlength="50000" spellcheck="false"
              :placeholder="(rows[0]?.studentNo || '学号') + ' 85'"></textarea>
    <p role="status">{{ preview.changes.length }} 人有变化 · {{ preview.errors.length }} 处错误。只填入当前页面，核对后再暂存。</p>
    <ul v-if="preview.errors.length" class="dialog-list danger-text">
      <li v-for="error in preview.errors.slice(0, 10)" :key="error">{{ error }}</li>
    </ul>
    <ul class="dialog-list paste-list">
      <li v-for="row in preview.changes" :key="row.studentId">
        <strong>{{ row.name }} · {{ row.studentNo }}</strong>
        <span>{{ row.old || '空' }} → {{ row.next[field] }} · 总分 {{ row.total ?? '待修正' }}</span>
      </li>
    </ul>
    <template #footer="{ close }">
      <button type="button" class="button button--soft" @click="close">取消</button>
      <button type="button" class="button button--dark" :disabled="!valid" @click="emit('apply', preview.changes)">填入 {{ preview.changes.length }} 人</button>
    </template>
  </ActionDialog>
</template>
<style scoped>
.segmented { flex-wrap: wrap; margin: 0; }
textarea { width: 100%; padding: 10px; border: 1px solid var(--line); border-radius: 9px; font: inherit; resize: vertical; }
.paste-list { max-height: 28vh; overflow: auto; }
</style>
