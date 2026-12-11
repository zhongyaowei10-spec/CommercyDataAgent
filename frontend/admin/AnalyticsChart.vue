<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { init, use, type EChartsType } from 'echarts/core';
import { LineChart } from 'echarts/charts';
import { GridComponent, TooltipComponent } from 'echarts/components';
import { CanvasRenderer } from 'echarts/renderers';
import type { Bucket } from '../shared/analytics-client';

use([LineChart, GridComponent, TooltipComponent, CanvasRenderer]);
const props = defineProps<{ points: Bucket[] }>();
const emit = defineEmits<{ select: [date: string] }>();
const root = ref<HTMLDivElement>();
let chart: EChartsType | undefined;
let observer: ResizeObserver | undefined;

function draw() {
  chart?.setOption({
    animation: false,
    color: ['#284d77'],
    tooltip: { trigger: 'axis', valueFormatter: (value: number) => '¥' + Number(value).toFixed(2) },
    grid: { left: 64, right: 24, top: 24, bottom: 40 },
    xAxis: { type: 'category', data: props.points.map(point => point.label) },
    yAxis: { type: 'value', min: 0, name: '元' },
    series: [{ type: 'line', data: props.points.map(point => point.value), symbolSize: 8, connectNulls: false }],
  });
}

onMounted(() => {
  if (!root.value) return;
  chart = init(root.value);
  chart.on('click', event => {
    if (typeof event.name === 'string') emit('select', event.name);
  });
  observer = new ResizeObserver(() => chart?.resize());
  observer.observe(root.value);
  draw();
});
watch(() => props.points, draw);
onBeforeUnmount(() => {
  observer?.disconnect();
  chart?.dispose();
});
</script>

<template>
  <div ref="root" class="trend-chart" role="img" aria-label="实付金额日趋势"></div>
</template>

<style scoped>
.trend-chart { width: 100%; height: 280px; }
</style>
