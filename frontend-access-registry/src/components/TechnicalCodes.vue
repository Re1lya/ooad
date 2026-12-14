<template>
  <span v-if="showTechnical && codes.length" class="row wrap tech-codes">
    <code v-for="value in codes" :key="value" class="chip mono">{{ value }}</code>
  </span>
</template>

<script setup lang="ts">
import { computed } from 'vue';
import { showTechnical } from '@/stores/display';

const props = defineProps<{ values: (string | null | undefined)[] }>();
const codes = computed(() => [...new Set(props.values.filter((value): value is string => !!value))]);
</script>
