<script setup lang="ts">
import { onMounted, reactive, ref, watch } from 'vue';
import { createBusinessClient, type Catalog, type CatalogInput, type BusinessSku, type Movement } from '../shared/business-client';
import { useWorkspaceTrade } from '../shared/workspace-session';
import { yuan } from '../shared/trade-client';

const api = createBusinessClient(useWorkspaceTrade());
const data = ref<Catalog>({ categories: [], products: [], skus: [], limit: 200 });
const busy = ref(false); const error = ref(''); const message = ref('');
const categoryId = ref<number | null>(null); const productId = ref<number | null>(null); const skuId = ref<number | null>(null);
const category = reactive<CatalogInput>({ code: '', name: '', status: 'ACTIVE' });
const product = reactive<CatalogInput>({ code: '', name: '', description: '', categoryId: 0, status: 'ACTIVE' });
const sku = reactive<CatalogInput>({ code: '', name: '', specification: '', productId: 0, unitPrice: 0, status: 'ACTIVE' });
const adjusting = ref<BusinessSku | null>(null);
const stock = reactive({ quantity: 0, reason: 'REPLENISH', remark: '', key: crypto.randomUUID() });
const movementSku = ref<number | null>(null); const movements = ref<Movement[]>([]); const more = ref(false);
watch(() => [stock.quantity, stock.reason, stock.remark, adjusting.value?.id], () => { stock.key = crypto.randomUUID(); });
async function refresh() { data.value = await api.catalog(); }
async function perform(action: () => Promise<void>) {
  if (busy.value) return;
  busy.value = true; error.value = ''; message.value = '';
  try { await action(); } catch (failure) { error.value = failure instanceof Error ? failure.message : '业务操作失败，请重试。'; }
  finally { busy.value = false; }
}
function reset(kind: string) {
  if (kind === 'category') { categoryId.value = null; Object.assign(category, { code: '', name: '', status: 'ACTIVE' }); }
  if (kind === 'product') { productId.value = null; Object.assign(product, { code: '', name: '', description: '', categoryId: 0, status: 'ACTIVE' }); }
  if (kind === 'sku') { skuId.value = null; Object.assign(sku, { code: '', name: '', specification: '', productId: 0, unitPrice: 0, status: 'ACTIVE' }); }
}
function save(kind: string) {
  return perform(async () => {
    if (kind === 'category') categoryId.value = (await api.saveCategory(categoryId.value, { ...category })).id;
    if (kind === 'product') productId.value = (await api.saveProduct(productId.value, { ...product })).id;
    if (kind === 'sku') skuId.value = (await api.saveSku(skuId.value, { ...sku })).id;
    await refresh(); message.value = '目录已保存。';
  });
}
function adjust() {
  if (!adjusting.value) return;
  return perform(async () => {
    await api.adjust(adjusting.value!.id, { ...stock }); await refresh();
    stock.key = crypto.randomUUID(); message.value = '库存调整已完成。';
  });
}
function loadMovements(id: number, append = false) {
  return perform(async () => {
    const rows = await api.movements(id, append ? movements.value.at(-1)?.id ?? 0 : 0);
    movementSku.value = id; movements.value = append ? [...movements.value, ...rows] : rows; more.value = rows.length === 100;
  });
}
onMounted(() => perform(refresh));
</script>

<template>
  <section class="business">
    <header><div><h2>商品与库存</h2><p>维护当前目录，查看可售与预占，按原因调整库存。</p></div>
      <button type="button" :disabled="busy" @click="perform(refresh)">刷新目录</button></header>
    <p v-if="error" role="alert" class="error">{{ error }}</p><p v-if="message" role="status">{{ message }}</p>
    <div class="forms">
      <form @submit.prevent="save('category')"><fieldset :disabled="busy"><legend>分类{{ categoryId ? ' · ' + categoryId : ' · 新建' }}</legend>
        <label>分类编码<input v-model="category.code" :disabled="categoryId !== null" required maxlength="40"></label>
        <label>分类名称<input v-model="category.name" required maxlength="100"></label>
        <label>分类状态<select v-model="category.status"><option value="ACTIVE">启用</option><option value="INACTIVE">停用</option></select></label>
        <button type="submit">保存分类</button><button type="button" @click="reset('category')">新建分类</button>
        <select aria-label="选择分类编辑" @change="(() => { const c = data.categories.find(c => c.id === Number(($event.target as HTMLSelectElement).value)); if (c) { categoryId = c.id; Object.assign(category, c, { status: c.active ? 'ACTIVE' : 'INACTIVE' }); } })()">
          <option value="">选择已有分类</option><option v-for="c in data.categories" :key="c.id" :value="c.id">{{ c.name }}</option></select>
      </fieldset></form>
      <form @submit.prevent="save('product')"><fieldset :disabled="busy"><legend>商品{{ productId ? ' · ' + productId : ' · 新建' }}</legend>
        <label>商品编码<input v-model="product.code" :disabled="productId !== null" required maxlength="40"></label>
        <label>商品名称<input v-model="product.name" required maxlength="100"></label>
        <label>商品主分类<select v-model.number="product.categoryId" required><option :value="0" disabled>请选择</option><option v-for="c in data.categories" :key="c.id" :value="c.id">{{ c.name }}</option></select></label>
        <label>商品描述<textarea v-model="product.description" maxlength="2000" rows="2" /></label>
        <label>商品状态<select v-model="product.status"><option value="ACTIVE">在售</option><option value="INACTIVE">下架</option></select></label>
        <button type="submit">保存商品</button><button type="button" @click="reset('product')">新建商品</button>
        <select aria-label="选择商品编辑" @change="(() => { const p = data.products.find(p => p.id === Number(($event.target as HTMLSelectElement).value)); if (p) { productId = p.id; Object.assign(product, p); } })()">
          <option value="">选择已有商品</option><option v-for="p in data.products" :key="p.id" :value="p.id">{{ p.name }}</option></select>
      </fieldset></form>
      <form @submit.prevent="save('sku')"><fieldset :disabled="busy"><legend>SKU{{ skuId ? ' · ' + skuId : ' · 新建' }}</legend>
        <label>SKU编码<input v-model="sku.code" :disabled="skuId !== null" required maxlength="40"></label>
        <label>SKU名称<input v-model="sku.name" required maxlength="100"></label>
        <label>所属商品<select v-model.number="sku.productId" :disabled="skuId !== null" required><option :value="0" disabled>请选择</option><option v-for="p in data.products" :key="p.id" :value="p.id">{{ p.name }}</option></select></label>
        <label>SKU规格<input v-model="sku.specification" maxlength="300"></label>
        <label>SKU售价<input v-model.number="sku.unitPrice" type="number" min="0" max="9999999999.99" step="0.01" required></label>
        <label>SKU状态<select v-model="sku.status"><option value="ACTIVE">在售</option><option value="INACTIVE">下架</option></select></label>
        <button type="submit">保存SKU</button><button type="button" @click="reset('sku')">新建SKU</button>
      </fieldset></form>
    </div>
    <div class="table-wrap"><table><caption>当前SKU（每次最多 {{ data.limit }} 条）</caption><thead><tr><th>SKU</th><th>名称 / 规格</th><th>售价</th><th>状态</th><th>库存</th><th>预占</th><th>可售</th><th>操作</th></tr></thead>
      <tbody><tr v-for="s in data.skus" :key="s.id"><td>{{ s.id }} · {{ s.code }}</td><td>{{ s.name }} / {{ s.specification }}</td><td>{{ yuan(Number(s.unitPrice)) }}</td><td>{{ s.status === 'ACTIVE' ? '在售' : '下架' }}</td><td>{{ s.stock }}</td><td>{{ s.reserved }}</td><td>{{ s.available }}</td>
        <td><button type="button" :disabled="busy" :aria-label="'编辑SKU ' + s.id" @click="skuId = s.id; Object.assign(sku, s)">编辑</button>
          <button type="button" :disabled="busy" :aria-label="'调整SKU ' + s.id + '库存'" @click="adjusting = s">调整库存</button>
          <button type="button" :disabled="busy" :aria-label="'查看SKU ' + s.id + '流水'" @click="loadMovements(s.id)">查看流水</button></td></tr></tbody></table></div>
    <form v-if="adjusting" @submit.prevent="adjust"><fieldset :disabled="busy"><legend>调整SKU {{ adjusting.id }}库存</legend>
      <label>库存调整数量<input v-model.number="stock.quantity" type="number" min="-2147483647" max="2147483647" required></label>
      <label>库存调整原因<select v-model="stock.reason"><option value="REPLENISH">补货</option><option value="COUNT">盘点</option><option value="DAMAGE">损耗</option><option value="OTHER">其他</option></select></label>
      <label>库存调整备注<input v-model="stock.remark" required maxlength="500"></label>
      <button type="submit" :disabled="stock.quantity === 0">执行库存调整</button><button type="button" @click="adjusting = null">收起调整</button>
    </fieldset></form>
    <section v-if="movementSku" aria-label="库存流水"><h3>SKU {{ movementSku }} 库存流水</h3>
      <div class="table-wrap"><table><thead><tr><th>序号</th><th>类型</th><th>库存变化</th><th>预占变化</th><th>变更后库存 / 预占</th><th>原因</th><th>时间</th></tr></thead><tbody>
        <tr v-for="m in movements" :key="m.id"><td>{{ m.sequenceNo }}</td><td>{{ m.type }}</td><td>{{ m.stockDelta }}</td><td>{{ m.reservedDelta }}</td><td>{{ m.stockAfter }} / {{ m.reservedAfter }}</td><td>{{ m.reason ?? '—' }}</td><td>{{ new Date(m.occurredAt).toLocaleString('zh-CN', { timeZone: 'Asia/Shanghai' }) }}</td></tr>
      </tbody></table></div><button v-if="more" :disabled="busy" @click="loadMovements(movementSku!, true)">加载后续流水</button>
    </section>
  </section>
</template>

<style scoped>
.business { max-width: 1250px; margin: auto; display: grid; gap: 18px; }
header { display: flex; justify-content: space-between; align-items: start; gap: 12px; } h2,h3,p { margin: 0 0 8px; }
header p,caption { color: var(--muted); font-size: 13px; } .forms { display: grid; grid-template-columns: repeat(3,minmax(0,1fr)); gap: 14px; }
fieldset { border: 1px solid var(--line); border-radius: 8px; padding: 14px; display: flex; flex-wrap: wrap; gap: 10px; background: var(--surface); }
label { display: grid; gap: 5px; width: 100%; font-size: 13px; } input,select,textarea { min-width: 0; width: 100%; box-sizing: border-box; padding: 7px; color: var(--ink); background: var(--surface); border: 1px solid var(--line); border-radius: 4px; }
button { border: 1px solid var(--line); padding: 6px 10px; background: var(--surface); color: var(--ink); border-radius: 4px; cursor: pointer; } button:disabled { opacity: .5; cursor: default; }
.table-wrap { overflow-x: auto; } table { width: 100%; border-collapse: collapse; font-size: 13px; background: var(--surface); } caption { padding: 8px; text-align: left; }
th,td { text-align: left; padding: 9px; border-bottom: 1px solid var(--line); overflow-wrap: anywhere; } td button { margin: 2px; } .error { color: var(--err); }
@media (max-width: 1050px) { .forms { grid-template-columns: 1fr; } }
</style>
