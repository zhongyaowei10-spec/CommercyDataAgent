<script setup lang="ts">
import { nextTick, onActivated, onBeforeUnmount, onDeactivated, onMounted, ref, watch } from 'vue';
import { init, use, type EChartsType } from 'echarts/core';
import { BarChart } from 'echarts/charts';
import { GridComponent, TooltipComponent } from 'echarts/components';
import { CanvasRenderer } from 'echarts/renderers';
import type { Bucket } from '../shared/analytics-client';

use([BarChart, GridComponent, TooltipComponent, CanvasRenderer]);
const props = withDefaults(defineProps<{ points: Bucket[]; label?: string; unit?: string }>(), {
  label: '实付金额', unit: '元',
});
const emit = defineEmits<{ select: [date: string] }>();
const root = ref<HTMLDivElement>();
let chart: EChartsType | undefined;
let observer: ResizeObserver | undefined;

function draw() {
  chart?.setOption({
    animation: false,
    tooltip: { trigger: 'axis', valueFormatter: (value: number) => props.unit === '元' ? '¥' + Number(value).toFixed(2) : String(value) },
    grid: { left: 56, right: 16, top: 28, bottom: 34 },
    xAxis: {
      type: 'category',
      data: props.points.map(point => point.label),
      axisLine: { lineStyle: { color: '#e4e4e7' } },
      axisTick: { show: false },
      axisLabel: { color: '#71717a', fontSize: 11 },
    },
    yAxis: {
      type: 'value',
      min: 0,
      splitLine: { lineStyle: { color: '#f0f0ec', type: 'solid' } },
      axisLabel: { color: '#71717a', fontSize: 11 },
    },
    series: [{
      type: 'bar',
      data: props.points.map(point => ({
        value: point.value,
        itemStyle: {
          color: point.value === Math.max(...props.points.map(entry => entry.value)) ? '#c1fbd4' : '#000',
          borderColor: '#000',
          borderWidth: point.value === Math.max(...props.points.map(entry => entry.value)) ? 1 : 0,
          borderRadius: [3, 3, 0, 0],
        },
      })),
      barMaxWidth: 26,
      itemStyle: { borderRadius: [3, 3, 0, 0] },
    }],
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
onActivated(async () => {
  await nextTick();
  if (root.value) observer?.observe(root.value);
  chart?.resize();
});
onDeactivated(() => observer?.disconnect());
onBeforeUnmount(() => {
  observer?.disconnect();
  chart?.dispose();
});
</script>

<template>
  <div ref="root" class="trend-chart" role="img" :aria-label="props.label + '日趋势'"></div>
</template>

<style scoped>
.trend-chart { width: 100%; height: 260px; }
</style>
