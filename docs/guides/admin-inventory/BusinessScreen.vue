<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref, watch } from 'vue';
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
async function refresh() { data.value = await api.catalog(); await loadThumbnails(); }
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
    const isNewProduct = kind === 'product' && productId.value === null;
    const pendingImages = mediaDraft.value.map(item => ({ ...item }));
    if (kind === 'category') categoryId.value = (await api.saveCategory(categoryId.value, { ...category })).id;
    if (kind === 'product') productId.value = (await api.saveProduct(productId.value, { ...product })).id;
    if (kind === 'sku') skuId.value = (await api.saveSku(skuId.value, { ...sku })).id;
    await refresh(); message.value = '目录已保存。';
    dirty.value = false;
    if (kind === 'product') {
      mediaProductId.value = productId.value;
      mediaReady.value = false;
      await loadMedia(productId.value!);
      if (!isNewProduct) { mediaDraft.value = pendingImages; dirty.value = true; }
      mediaReady.value = true;
    }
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
  if (!mediaReady.value || !mediaFile.value || mediaProductId.value === null) return;
  if (mediaDraft.value.length >= 10) { mediaError.value = '每个商品最多 10 张图片。'; return; }
  const file = mediaFile.value;
  return runMedia(async () => {
    const uploaded = await media.upload(file);
    dirty.value = true;
    mediaDraft.value.push({ assetId: uploaded.id, url: uploaded.url, format: uploaded.format,
      width: uploaded.width, height: uploaded.height, position: mediaDraft.value.length,
      primary: mediaDraft.value.length === 0, bound: false });
    mediaFile.value = null;
    mediaNotice.value = '图片已上传但尚未关联，请保存图片关联。';
  });
}
function setPrimary(assetId: number) {
  dirty.value = true;
  for (const item of mediaDraft.value) item.primary = item.assetId === assetId;
}
function onMediaPositionChange(assetId: number, event: Event) {
  const item = mediaDraft.value.find(entry => entry.assetId === assetId);
  if (item) item.position = Number((event.target as HTMLInputElement).value) || 0;
  mediaDraft.value.sort((left, right) => left.position - right.position);
}
function removeDraft(assetId: number) {
  dirty.value = true;
  mediaDraft.value = mediaDraft.value.filter(item => item.assetId !== assetId);
  mediaDraft.value.forEach((item, index) => { item.position = index; });
  if (!mediaDraft.value.some(item => item.primary) && mediaDraft.value.length) mediaDraft.value[0].primary = true;
}
function saveMedia() {
  if (!mediaReady.value || mediaProductId.value === null) return;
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
    await loadThumbnails();
    mediaNotice.value = '图片关联已保存。'; dirty.value = false;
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

// 弹窗与列表状态。每个商品只在表格中展示自身的一张主图。
type Editor = 'category' | 'product' | 'sku' | 'stock' | 'adjust' | 'movement';
const activeEditor = ref<Editor | null>(null);
const dialog = ref<HTMLDialogElement | null>(null);
const tab = ref<'sku' | 'product' | 'category'>('sku');
const filter = reactive({ keyword: '', categoryId: '', status: '' });
const applied = reactive({ keyword: '', categoryId: '', status: '' });
const page = ref(1);
const thumbnails = ref<Record<number, string>>({});
const thumbnailError = ref('');
const mediaReady = ref(false);
const dirty = ref(false);
const title = computed(() => ({
  category: categoryId.value ? '编辑分类' : '新增分类',
  product: productId.value ? '编辑商品' : '新增商品',
  sku: skuId.value ? '编辑 SKU' : '新增 SKU',
  stock: '库存查询', adjust: '调整库存', movement: '库存流水',
})[activeEditor.value ?? 'product']);
const categoryName = (id: number) => data.value.categories.find(c => c.id === id)?.name ?? '—';
const productById = (id: number) => data.value.products.find(p => p.id === id);
function matches(name: string, code: string, category: number, status: string) {
  return (!applied.keyword || (name + code).toLowerCase().includes(applied.keyword.toLowerCase()))
    && (!applied.categoryId || category === Number(applied.categoryId))
    && (!applied.status || status === applied.status);
}
const filteredSkus = computed(() => data.value.skus.filter(s => matches(s.name + s.specification, s.code, s.categoryId, s.status)));
const filteredProducts = computed(() => data.value.products.filter(p => matches(p.name, p.code, p.categoryId, p.status)));
const filteredCategories = computed(() => data.value.categories.filter(c =>
  matches(c.name, c.code, c.id, c.active ? 'ACTIVE' : 'INACTIVE')));
const total = computed(() => (tab.value === 'sku' ? filteredSkus.value : tab.value === 'product' ? filteredProducts.value : filteredCategories.value).length);
const visibleSkus = computed(() => filteredSkus.value.slice((page.value - 1) * 10, page.value * 10));
const visibleProducts = computed(() => filteredProducts.value.slice((page.value - 1) * 10, page.value * 10));
const visibleCategories = computed(() => filteredCategories.value.slice((page.value - 1) * 10, page.value * 10));
const visibleProductIds = computed(() => [...new Set(tab.value === 'sku'
  ? visibleSkus.value.map(s => s.productId) : tab.value === 'product' ? visibleProducts.value.map(p => p.id) : [])]);
let thumbnailRequest = 0;
async function loadThumbnails() {
  const request = ++thumbnailRequest;
  const ids = [...visibleProductIds.value];
  const results = await Promise.allSettled(ids.map(id => media.list(id)));
  if (request !== thumbnailRequest) return;
  const images: Record<number, string> = {};
  let failed = false;
  results.forEach((result, index) => {
    if (result.status === 'fulfilled') {
      const primary = result.value.items.find(item => item.primary);
      if (primary) images[ids[index]] = primary.url;
    } else { failed = true; }
  });
  thumbnails.value = images;
  thumbnailError.value = failed ? '部分商品图片加载失败，请刷新目录重试。' : '';
}
watch(visibleProductIds, () => { void loadThumbnails(); });
watch(tab, () => { page.value = 1; });
function applyFilter() { Object.assign(applied, filter); page.value = 1; }
function clearFilter() {
  Object.assign(filter, { keyword: '', categoryId: '', status: '' });
  applyFilter();
}
function closeDialog() {
  if (busy.value) return;
  if (dirty.value && !window.confirm('有尚未保存的表单或图片修改，确认关闭？')) return;
  dialog.value?.close(); activeEditor.value = null; dirty.value = false;
}
async function openEditor(kind: Editor, id: number | null = null) {
  if (busy.value) return;
  error.value = ''; mediaError.value = ''; mediaNotice.value = '';
  dirty.value = false; mediaReady.value = false; activeEditor.value = kind;
  if (kind === 'category') {
    reset(kind);
    const item = data.value.categories.find(c => c.id === id);
    if (item) { categoryId.value = item.id; Object.assign(category, { code: item.code, name: item.name, status: item.active ? 'ACTIVE' : 'INACTIVE' }); }
  }
  if (kind === 'sku') {
    reset(kind);
    const item = data.value.skus.find(s => s.id === id);
    if (item) { skuId.value = item.id; Object.assign(sku, item); }
  }
  if (kind === 'product') {
    reset(kind); mediaProductId.value = null; mediaDraft.value = []; mediaFile.value = null;
    const item = data.value.products.find(p => p.id === id);
    if (item) { productId.value = item.id; mediaProductId.value = item.id; Object.assign(product, item); }
  }
  if (kind === 'adjust') {
    adjusting.value = data.value.skus.find(s => s.id === id) ?? null;
    Object.assign(stock, { quantity: 0, reason: 'REPLENISH', remark: '', key: crypto.randomUUID() });
  }
  if (kind === 'stock') { stocks.value = null; query.offset = 0; }
  await nextTick();
  dialog.value?.showModal();
  if (kind === 'product' && id !== null) {
    await perform(async () => { await loadMedia(id); mediaReady.value = true; });
  }
  if (kind === 'movement' && id !== null) {
    query.offset = 0; movementPage.value = null; movementSku.value = id;
    movementRange.fromDate = ''; movementRange.toDate = '';
    await loadMovementPage(id);
  }
}

onMounted(() => perform(refresh));
</script>

<template>
  <section class="business">
    <header><div><h2>商品与库存</h2><p>维护商品目录与规格，查询库存和预占，按原因调整数量。</p></div>
      <button :disabled="busy" @click="perform(refresh)">刷新目录</button></header>
    <p v-if="message" role="status">{{ message }}</p>
    <p v-if="error && !activeEditor" role="alert" class="error">{{ error }}</p>
    <p v-if="thumbnailError" class="error">{{ thumbnailError }}</p>
    <section class="catalog-panel">
      <div class="toolbar"><div>
        <button class="primary" :disabled="busy" @click="openEditor('product')">＋ 新增商品</button>
        <button :disabled="busy" @click="openEditor('category')">＋ 新增分类</button>
        <button :disabled="busy" @click="openEditor('sku')">＋ 新增 SKU</button>
      </div><button :disabled="busy" @click="openEditor('stock')">库存查询</button></div>
      <div class="tabs" aria-label="目录列表">
        <button :aria-pressed="tab === 'sku'" @click="tab = 'sku'">SKU 列表</button>
        <button :aria-pressed="tab === 'product'" @click="tab = 'product'">商品列表</button>
        <button :aria-pressed="tab === 'category'" @click="tab = 'category'">分类列表</button>
      </div>
      <form class="filters" @submit.prevent="applyFilter">
        <input v-model.trim="filter.keyword" aria-label="搜索名称或编码" placeholder="搜索名称或编码" maxlength="100">
        <select v-model="filter.categoryId" aria-label="筛选分类"><option value="">全部分类</option>
          <option v-for="c in data.categories" :key="c.id" :value="String(c.id)">{{ c.name }}</option></select>
        <select v-model="filter.status" aria-label="筛选状态"><option value="">全部状态</option>
          <option value="ACTIVE">{{ tab === 'category' ? '启用' : '在售' }}</option><option value="INACTIVE">{{ tab === 'category' ? '停用' : '下架' }}</option></select>
        <button class="primary">查询</button><button type="button" @click="clearFilter">重置</button>
      </form>
      <div class="table-wrap">
        <table v-if="tab === 'sku'"><thead><tr><th>SKU 编码</th><th>商品 / 名称 / 规格</th><th>售价</th><th>状态</th><th>实存</th><th>预占</th><th>可售</th><th>操作</th></tr></thead><tbody>
          <tr v-for="s in visibleSkus" :key="s.id">
            <td>{{ s.code }}</td><td><div class="product-cell">
              <img v-if="thumbnails[s.productId]" :src="thumbnails[s.productId]" :alt="productById(s.productId)?.name ?? s.name">
              <span v-else class="no-image">暂无图</span>
              <div><strong>{{ productById(s.productId)?.name ?? s.name }}</strong><small>{{ s.name }} / {{ s.specification || '默认规格' }}</small></div>
            </div></td><td>{{ yuan(Number(s.unitPrice)) }}</td><td><span class="badge">{{ s.status === 'ACTIVE' ? '在售' : '下架' }}</span></td>
            <td>{{ s.stock }}</td><td>{{ s.reserved }}</td><td class="available">{{ s.available }}</td><td>
              <button class="link" :disabled="busy" :aria-label="'编辑SKU ' + s.id" @click="openEditor('sku', s.id)">编辑 SKU</button>
              <button class="link" :disabled="busy" @click="openEditor('product', s.productId)">编辑商品</button><br>
              <button class="link" :disabled="busy" :aria-label="'调整SKU ' + s.id + '库存'" @click="openEditor('adjust', s.id)">调整库存</button>
              <button class="link" :disabled="busy" :aria-label="'查看SKU ' + s.id + '流水'" @click="openEditor('movement', s.id)">查看流水</button>
            </td></tr></tbody></table>
        <table v-else-if="tab === 'product'"><thead><tr><th>商品编码</th><th>商品名称</th><th>分类</th><th>状态</th><th>操作</th></tr></thead><tbody>
          <tr v-for="p in visibleProducts" :key="p.id"><td>{{ p.code }}</td><td><div class="product-cell">
            <img v-if="thumbnails[p.id]" :src="thumbnails[p.id]" :alt="p.name"><span v-else class="no-image">暂无图</span><strong>{{ p.name }}</strong>
          </div></td><td>{{ categoryName(p.categoryId) }}</td><td>{{ p.status === 'ACTIVE' ? '在售' : '下架' }}</td><td><button class="link" :disabled="busy" @click="openEditor('product', p.id)">编辑商品</button></td></tr>
        </tbody></table>
        <table v-else><thead><tr><th>分类编码</th><th>分类名称</th><th>状态</th><th>操作</th></tr></thead><tbody>
          <tr v-for="c in visibleCategories" :key="c.id"><td>{{ c.code }}</td><td>{{ c.name }}</td><td>{{ c.active ? '启用' : '停用' }}</td><td><button class="link" :disabled="busy" @click="openEditor('category', c.id)">编辑分类</button></td></tr>
        </tbody></table>
        <p v-if="!total" class="empty">没有符合条件的记录。</p>
      </div>
      <div class="pagination"><span>当前已加载目录中共 {{ total }} 条，每页 10 条；接口最多返回 {{ data.limit }} 条 SKU。</span><div>
        <button :disabled="page <= 1" @click="page--">上一页</button><span>第 {{ page }} 页</span>
        <button :disabled="page * 10 >= total" @click="page++">下一页</button></div></div>
    </section>
    <p>可售库存 = 实存 − 预占。</p>
    <dialog ref="dialog" aria-labelledby="business-dialog-title" @cancel.prevent="closeDialog">
      <div class="dialog-heading"><h3 id="business-dialog-title">{{ title }}</h3><button :disabled="busy" aria-label="关闭弹窗" @click="closeDialog">×</button></div>
      <div class="dialog-body" @input="dirty = true" @change="dirty = true">
        <p v-if="error" role="alert" class="error">{{ error }}</p>
        <template v-if="activeEditor === 'category'"><form @submit.prevent="save('category')"><fieldset :disabled="busy || (activeEditor === 'product' && productId !== null && !mediaReady)"><legend>分类{{ categoryId ? ' · ' + categoryId : ' · 新建' }}</legend>
        <label>分类编码<input v-model="category.code" :disabled="categoryId !== null" required maxlength="40"></label>
        <label>分类名称<input v-model="category.name" required maxlength="100"></label>
        <label>分类状态<select v-model="category.status"><option value="ACTIVE">启用</option><option value="INACTIVE">停用</option></select></label>
        <button type="submit">保存分类</button>
        
      </fieldset></form></template>
        <template v-if="activeEditor === 'product'"><form @submit.prevent="save('product')"><fieldset :disabled="busy || (activeEditor === 'product' && productId !== null && !mediaReady)"><legend>商品{{ productId ? ' · ' + productId : ' · 新建' }}</legend>
        <label>商品编码<input v-model="product.code" :disabled="productId !== null" required maxlength="40"></label>
        <label>商品名称<input v-model="product.name" required maxlength="100"></label>
        <label>商品主分类<select v-model.number="product.categoryId" required><option :value="0" disabled>请选择</option><option v-for="c in data.categories" :key="c.id" :value="c.id">{{ c.name }}</option></select></label>
        <label>商品描述<textarea v-model="product.description" maxlength="2000" rows="2" /></label>
        <label>商品状态<select v-model="product.status"><option value="ACTIVE">在售</option><option value="INACTIVE">下架</option></select></label>
        <button type="submit">保存商品</button>
        
      </fieldset></form>    <section aria-label="商品图片" class="media-panel">
      <h3>商品图片</h3><p v-if="productId === null">先保存商品基本信息，再在此上传图片。</p><p v-else-if="!mediaReady">图片尚未加载成功，请关闭弹窗后重试。</p><p v-else>表格仅展示本商品的一张主图，图库可保留多张图片。</p>
      
      <template v-if="mediaProductId !== null && mediaReady">
        <div class="media-upload">
          <input type="file" aria-label="选择图片文件" accept="image/jpeg,image/png,image/webp" @change="onMediaFileChange">
          <button type="button" :disabled="busy || !mediaFile || mediaDraft.length >= 10" @click="uploadMedia">上传图片</button>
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
</template>
        <template v-if="activeEditor === 'sku'"><form @submit.prevent="save('sku')"><fieldset :disabled="busy || (activeEditor === 'product' && productId !== null && !mediaReady)"><legend>SKU{{ skuId ? ' · ' + skuId : ' · 新建' }}</legend>
        <label>SKU编码<input v-model="sku.code" :disabled="skuId !== null" required maxlength="40"></label>
        <label>SKU名称<input v-model="sku.name" required maxlength="100"></label>
        <label>所属商品<select v-model.number="sku.productId" :disabled="skuId !== null" required><option :value="0" disabled>请选择</option><option v-for="p in data.products" :key="p.id" :value="p.id">{{ p.name }}</option></select></label>
        <label>SKU规格<input v-model="sku.specification" maxlength="300"></label>
        <label>SKU售价<input v-model.number="sku.unitPrice" type="number" min="0" max="9999999999.99" step="0.01" required></label>
        <label>SKU状态<select v-model="sku.status"><option value="ACTIVE">在售</option><option value="INACTIVE">下架</option></select></label>
        <button type="submit">保存SKU</button>
      </fieldset></form></template>
        <template v-if="activeEditor === 'adjust'"><form v-if="adjusting" @submit.prevent="adjust"><fieldset :disabled="busy"><legend>调整SKU {{ adjusting.id }}库存</legend>
      <label>库存调整数量<input v-model.number="stock.quantity" type="number" min="-2147483647" max="2147483647" required></label>
      <label>库存调整原因<select v-model="stock.reason"><option value="REPLENISH">补货</option><option value="COUNT">盘点</option><option value="DAMAGE">损耗</option><option value="OTHER">其他</option></select></label>
      <label>库存调整备注<input v-model="stock.remark" required maxlength="500"></label>
      <button type="submit" :disabled="stock.quantity === 0">执行库存调整</button><button type="button" @click="closeDialog">关闭</button>
    </fieldset></form>
</template>
        <template v-if="activeEditor === 'stock'">    <section aria-label="库存查询" class="media-panel">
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
            <td><button type="button" :disabled="busy" @click="openEditor('movement', row.id)">分页流水</button></td></tr></tbody></table>
        <div class="media-upload">
          <button type="button" :disabled="busy || query.offset === 0" @click="moveStocks(-1)">上一页</button>
          <span>第 {{ Math.floor((query.offset ?? 0) / (query.limit ?? 20)) + 1 }} 页</span>
          <button type="button" :disabled="busy || query.offset + (query.limit ?? 20) >= stocks.total" @click="moveStocks(1)">下一页</button>
        </div>
      </div>
    </section></template>
        <section v-if="activeEditor === 'movement'" aria-label="库存流水">      <form v-if="movementSku" class="media-upload" @submit.prevent="loadMovementPage(movementSku!)">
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
      </div><div class="dialog-footer"><button :disabled="busy" @click="closeDialog">关闭</button></div>
    </dialog>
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

.catalog-panel{border:1px solid var(--line);background:var(--surface);border-radius:8px;overflow:hidden}
.toolbar,.toolbar>div,.filters,.pagination,.pagination>div{display:flex;align-items:center;gap:10px}
.toolbar,.pagination{justify-content:space-between;padding:18px 20px}
.tabs{display:flex;gap:24px;padding:0 20px;border-bottom:1px solid var(--line)}
.tabs button{border:0;border-radius:0;padding:14px 0;border-bottom:2px solid transparent;color:var(--muted)}
.tabs button[aria-pressed=true]{border-bottom-color:var(--ink);color:var(--ink);font-weight:600}
.filters{padding:18px 20px;flex-wrap:wrap}.filters input{width:220px}.filters select{width:140px}
.primary{background:var(--accent);color:var(--accent-ink);border-color:var(--accent)}
th{background:#fafafa;font-weight:500;color:var(--muted)}th,td{padding:15px;white-space:nowrap;overflow-wrap:normal}
.product-cell{display:flex;align-items:center;gap:12px;min-width:190px}
.product-cell img,.no-image{width:48px;height:48px;aspect-ratio:1;object-fit:cover;border-radius:5px;flex:none}
.no-image{display:grid;place-items:center;background:#f3f3f3;color:var(--muted);font-size:11px}
.product-cell strong{font-weight:500}.product-cell small{display:block;color:var(--muted);margin-top:5px}
.available{color:var(--ok);font-weight:600}.badge{background:#e8f7ed;color:var(--ok);padding:4px 8px;border-radius:4px}
.link{border:0;background:none;color:var(--ok);padding:3px;font-size:12px}
.pagination{font-size:12px;color:var(--muted);flex-wrap:wrap}.empty{text-align:center;padding:30px}
dialog{padding:0;width:820px;max-width:calc(100vw - 32px);max-height:90vh;border:1px solid var(--line);border-radius:12px;color:var(--ink);background:var(--surface);box-shadow:0 24px 80px #0003}
dialog::backdrop{background:#10151a66}
.dialog-heading{display:flex;justify-content:space-between;align-items:center;padding:20px 24px;border-bottom:1px solid var(--line)}
.dialog-heading h3{margin:0}.dialog-body{padding:24px}.dialog-body fieldset{display:grid;grid-template-columns:1fr 1fr;border:0;padding:0;gap:16px}
.dialog-body legend{padding:0 0 14px}.dialog-body .media-panel{margin-top:20px}
.dialog-footer{padding:16px 24px;display:flex;justify-content:flex-end;border-top:1px solid var(--line)}
.media-list img{object-fit:cover;border-radius:5px}.media-list li{gap:8px}
button:focus-visible{outline:2px solid var(--ok);outline-offset:3px}
@media(max-width:700px){.toolbar{align-items:start;gap:12px}.toolbar>div{flex-wrap:wrap}.dialog-body fieldset{grid-template-columns:1fr}.dialog-body{padding:16px}.filters input{width:100%}}

</style>
