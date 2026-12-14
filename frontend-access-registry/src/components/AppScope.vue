<template>
  <div class="app-scope" role="group" aria-label="应用视角">
    <button v-for="app in options" :key="app.id" type="button" class="scope-option"
      :aria-pressed="app.id === modelValue" @click="$emit('update:modelValue', app.id)">{{ app.name }}</button>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue';
import type { SystemView } from '@/api/types';

const props = defineProps<{ systems: SystemView[]; modelValue: number }>();
defineEmits<{ 'update:modelValue': [id: number] }>();
const options = computed(() => [{ id: 0, name: '全部应用' }, ...props.systems]);
</script>
