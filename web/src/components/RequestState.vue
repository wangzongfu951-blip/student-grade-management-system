<script setup>
import { ElSkeleton, ElSkeletonItem } from 'element-plus'
import 'element-plus/es/components/skeleton/style/css'
import 'element-plus/es/components/skeleton-item/style/css'

defineProps({ status: { type: String, required: true }, message: { type: String, default: '' } })
defineEmits(['retry'])
</script>

<template>
  <section v-if="status === 'loading'" class="panel skeleton-panel" aria-busy="true" aria-label="正在加载">
    <ElSkeleton animated>
      <template #template>
        <ElSkeletonItem variant="h3" class="request-skeleton-title" />
        <ElSkeletonItem variant="rect" class="request-skeleton-body" />
        <ElSkeletonItem variant="text" />
        <ElSkeletonItem variant="text" />
      </template>
    </ElSkeleton>
  </section>
  <section v-else-if="status !== 'ready' && status !== 'idle'" class="panel problem-panel">
    <span class="problem-icon"><i class="icon" :class="status === 'forbidden' ? 'i-lock-key' : 'i-warning-circle'" aria-hidden="true"></i></span>
    <h2>{{ status === 'forbidden' ? '无权访问' : status === 'missing' ? '未找到记录' : '加载失败' }}</h2>
    <p role="alert">{{ message }}</p>
    <button v-if="status === 'error'" type="button" class="button button--soft" @click="$emit('retry')">
      <i class="icon i-arrow-clockwise" aria-hidden="true"></i>重试
    </button>
  </section>
</template>
