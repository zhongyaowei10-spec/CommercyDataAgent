<script setup lang="ts">
import { onMounted, reactive, ref, watch } from 'vue';
import { createBusinessClient, type Catalog, type CatalogInput, type BusinessSku, type Movement,
  type Page, type SkuRow, type QueryParams } from '../shared/business-client';
import { createMediaClient, type MediaSelection } from '../shared/media-client';
import { useWorkspaceTrade } from '../shared/workspace-session';
import { yuan } from '../shared/trade-client';

type MediaDraftItem = {
  assetId: number; url: string; format: string; width: number; height: number;
  position: number; primary: boolean; bound: boolean;
};

const api = createBusinessClient(useWorkspaceTrade());
const media = createMediaClient(useWorkspaceTrade());
const data = ref<Catalog>({ categories: [], products: [], skus: [], limit: 200 });
const busy = ref(false); const error = ref(''); const message = ref('');
const categoryId = ref<number | null>(null); const productId = ref<number | null>(null); const skuId = ref<number | null>(null);
const category = reactive<CatalogInput>({ code: '', name: '', status: 'ACTIVE' });
const product = reactive<CatalogInput>({ code: '', name: '', description: '', categoryId: 0, status: 'ACTIVE' });
const sku = reactive<CatalogInput>({ code: '', name: '', specification: '', productId: 0, unitPrice: 0, status: 'ACTIVE' });
const adjusting = ref<BusinessSku | null>(null);
const stock = reactive({ quantity: 0, reason: 'REPLENISH', remark: '', key: crypto.randomUUID() });
const movementSku = ref<number | null>(null); const movements = ref<Movement[]>([]); const more = ref(false);
const mediaProductId = ref<number | null>(null); const mediaRevision = ref(0);
const mediaDraft = ref<MediaDraftItem[]>([]); const mediaFile = ref<File | null>(null);
const mediaError = ref(''); const mediaNotice = ref('');
const query = reactive<QueryParams>({ keyword: '', categoryId: null, status: '', offset: 0, limit: 20 });
const stocks = ref<Page<SkuRow> | null>(null);
const movementPage = ref<Page<Movement> | null>(null);
const movementRange = reactive({ fromDate: '', toDate: '' });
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
async function runMedia(action: () => Promise<void>) {
  if (busy.value) return;
  busy.value = true; mediaError.value = ''; mediaNotice.value = '';
  try { await action(); } catch (failure) {
    mediaError.value = failure instanceof Error ? failure.message : '图片操作失败，请重试。';
  } finally { busy.value = false; }
}
async function loadMedia(productId: number) {
  const result = await media.list(productId);
  mediaRevision.value = result.revision;
  mediaDraft.value = result.items.map(item => ({ ...item, bound: true }));
}
function onMediaProductChange(event: Event) {
  const value = Number((event.target as HTMLSelectElement).value);
  mediaProductId.value = value || null;
  mediaDraft.value = []; mediaFile.value = null; mediaError.value = ''; mediaNotice.value = '';
  if (mediaProductId.value !== null) void runMedia(() => loadMedia(mediaProductId.value!));
}
function onMediaFileChange(event: Event) {
  mediaFile.value = (event.target as HTMLInputElement).files?.[0] ?? null;
  mediaNotice.value = '';
}
function uploadMedia() {
  if (!mediaFile.value || mediaProductId.value === null) return;
  const file = mediaFile.value;
  return runMedia(async () => {
    const uploaded = await media.upload(file);
    mediaDraft.value.push({ assetId: uploaded.id, url: uploaded.url, format: uploaded.format,
      width: uploaded.width, height: uploaded.height, position: mediaDraft.value.length,
      primary: mediaDraft.value.length === 0, bound: false });
    mediaFile.value = null;
    mediaNotice.value = '图片已上传但尚未关联，请保存图片关联。';
  });
}
function setPrimary(assetId: number) {
  for (const item of mediaDraft.value) item.primary = item.assetId === assetId;
}
function onMediaPositionChange(assetId: number, event: Event) {
  const item = mediaDraft.value.find(entry => entry.assetId === assetId);
  if (item) item.position = Number((event.target as HTMLInputElement).value) || 0;
  mediaDraft.value.sort((left, right) => left.position - right.position);
}
function removeDraft(assetId: number) {
  mediaDraft.value = mediaDraft.value.filter(item => item.assetId !== assetId);
  mediaDraft.value.forEach((item, index) => { item.position = index; });
  if (!mediaDraft.value.some(item => item.primary) && mediaDraft.value.length) mediaDraft.value[0].primary = true;
}
function saveMedia() {
  if (mediaProductId.value === null) return;
  const productId = mediaProductId.value;
  return runMedia(async () => {
    const selected: MediaSelection[] = mediaDraft.value.map(item => ({
      assetId: item.assetId, position: item.position, primary: item.primary,
    }));
    if (selected.length && selected.filter(item => item.primary).length !== 1) {
      throw new Error('请指定且只指定一张主图。');
    }
    await media.save(productId, mediaRevision.value, selected);
    await loadMedia(productId);
    mediaNotice.value = '图片关联已保存。';
  });
}
function cleanupAsset(assetId: number) {
  return runMedia(async () => {
    await media.cleanup(assetId);
    mediaDraft.value = mediaDraft.value.filter(item => item.assetId !== assetId);
    mediaNotice.value = '未关联图片已清理。';
  });
}
function loadStocks() {
  return perform(async () => {
    stocks.value = await api.stocksPage({ ...query });
  });
}
function moveStocks(delta: number) {
  query.offset = Math.max(0, query.offset + delta * (query.limit ?? 20));
  return loadStocks();
}
function loadMovementPage(id: number) {
  movementSku.value = id;
  return perform(async () => {
    movementPage.value = await api.movementsPage(id, {
      offset: query.offset, limit: query.limit, after: 0,
      fromDate: movementRange.fromDate || undefined, toDate: movementRange.toDate || undefined,
    });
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
    <section aria-label="库存查询" class="media-panel">
      <h3>库存查询</h3>
      <form class="media-upload" @submit.prevent="loadStocks">
        <label>关键词<input v-model.trim="query.keyword" aria-label="库存关键词" maxlength="100"></label>
        <label>分类<select v-model.number="query.categoryId" aria-label="库存分类">
          <option :value="null">全部分类</option>
          <option v-for="c in data.categories" :key="c.id" :value="c.id">{{ c.name }}</option>
        </select></label>
        <label>状态<select v-model="query.status" aria-label="库存状态">
          <option value="">全部状态</option><option value="ACTIVE">在售</option><option value="INACTIVE">下架</option>
        </select></label>
        <button type="submit">查询库存</button>
      </form>
      <div v-if="stocks" class="table-wrap">
        <table><caption>共 {{ stocks.total }} 条 SKU（每次 {{ stocks.limit }} 条）</caption>
          <thead><tr><th>SKU</th><th>所属商品</th><th>实存</th><th>预占</th><th>可售</th><th>操作</th></tr></thead>
          <tbody><tr v-for="row in stocks.items" :key="row.id"><td>{{ row.code }} · {{ row.name }}</td>
            <td>{{ row.productName }}</td><td>{{ row.stock }}</td><td>{{ row.reserved }}</td><td>{{ row.available }}</td>
            <td><button type="button" :disabled="busy" @click="loadMovementPage(row.id)">分页流水</button></td></tr></tbody></table>
        <div class="media-upload">
          <button type="button" :disabled="busy || query.offset === 0" @click="moveStocks(-1)">上一页</button>
          <span>第 {{ Math.floor((query.offset ?? 0) / (query.limit ?? 20)) + 1 }} 页</span>
          <button type="button" :disabled="busy || query.offset + (query.limit ?? 20) >= stocks.total" @click="moveStocks(1)">下一页</button>
        </div>
      </div>
      <form v-if="movementSku" class="media-upload" @submit.prevent="loadMovementPage(movementSku!)">
        <label>开始日期<input v-model="movementRange.fromDate" type="date" aria-label="流水开始日期"></label>
        <label>结束日期<input v-model="movementRange.toDate" type="date" aria-label="流水结束日期"></label>
        <button type="submit">筛选 SKU {{ movementSku }} 流水</button>
      </form>
      <div v-if="movementPage" class="table-wrap"><table><caption>流水共 {{ movementPage.total }} 条</caption>
        <thead><tr><th>序号</th><th>类型</th><th>变化</th><th>原因</th><th>时间</th></tr></thead>
        <tbody><tr v-for="row in movementPage.items" :key="row.sequenceNo"><td>{{ row.sequenceNo }}</td>
          <td>{{ row.type }}</td><td>{{ row.stockDelta }} / {{ row.reservedDelta }}</td><td>{{ row.reason ?? '—' }}</td>
          <td>{{ new Date(row.occurredAt).toLocaleString('zh-CN', { timeZone: 'Asia/Shanghai' }) }}</td></tr></tbody></table></div>
    </section>
    <section aria-label="商品图片" class="media-panel">
      <h3>商品图片</h3>
      <label>选择商品维护图片
        <select :value="mediaProductId" @change="onMediaProductChange">
          <option :value="null">请选择商品</option>
          <option v-for="p in data.products" :key="p.id" :value="p.id">{{ p.name }}</option>
        </select>
      </label>
      <template v-if="mediaProductId !== null">
        <div class="media-upload">
          <input type="file" aria-label="选择图片文件" accept="image/jpeg,image/png,image/webp" @change="onMediaFileChange">
          <button type="button" :disabled="busy || !mediaFile" @click="uploadMedia">上传图片</button>
        </div>
        <p v-if="mediaError" role="alert" class="error">{{ mediaError }}</p>
        <p v-if="mediaNotice" role="status" class="notice">{{ mediaNotice }}</p>
        <ul v-if="mediaDraft.length" class="media-list">
          <li v-for="item in mediaDraft" :key="item.assetId">
            <img :src="item.url" :alt="'商品图片 ' + item.assetId" width="48" height="48">
            <span>{{ item.format }} {{ item.width }}×{{ item.height }}</span>
            <span>{{ item.bound ? '已关联' : '待关联' }}</span>
            <span v-if="item.primary" class="primary-badge">主图</span>
            <label>顺序<input type="number" min="0" :value="item.position" :aria-label="'图片顺序 ' + item.assetId"
              @change="onMediaPositionChange(item.assetId, $event)"></label>
            <label>主图<input type="radio" name="primary-media" :checked="item.primary" :aria-label="'设为主图 ' + item.assetId"
              @change="setPrimary(item.assetId)"></label>
            <button type="button" :disabled="busy" @click="removeDraft(item.assetId)">移除</button>
            <button v-if="!item.bound" type="button" :disabled="busy" @click="cleanupAsset(item.assetId)">清理此图片</button>
          </li>
        </ul>
        <button type="button" :disabled="busy" @click="saveMedia">保存图片关联</button>
      </template>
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
.media-panel { border: 1px solid var(--line); border-radius: 8px; padding: 14px; background: var(--surface); display: grid; gap: 10px; }
.media-panel > label { max-width: 420px; } .media-upload { display: flex; gap: 10px; align-items: center; flex-wrap: wrap; }
.media-upload input { width: auto; } .media-list { list-style: none; margin: 0; padding: 0; display: grid; gap: 8px; }
.media-list li { display: flex; gap: 10px; align-items: center; flex-wrap: wrap; border-bottom: 1px solid var(--line); padding-bottom: 8px; font-size: 13px; }
.media-list label { width: auto; display: flex; align-items: center; gap: 4px; } .media-list input[type=number] { width: 64px; }
.media-list input[type=radio] { width: auto; } .primary-badge { color: var(--accent, #d97706); } .notice { color: var(--ok, #0f766e); }
@media (max-width: 1050px) { .forms { grid-template-columns: 1fr; } }
</style>
