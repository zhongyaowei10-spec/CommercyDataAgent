<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch, nextTick } from 'vue';
import { createBusinessClient, type Catalog, type CatalogInput, type BusinessSku, type Movement,
  type Page, type SkuRow, type QueryParams } from '../shared/business-client';
import { createMediaClient, type MediaSelection } from '../shared/media-client';
import { useWorkspaceTrade } from '../shared/workspace-session';
import { useFrontendRequest } from '../shared/frontend-request';
import { yuan } from '../shared/trade-client';

type MediaDraftItem = {
  assetId: number; url: string; format: string; width: number; height: number;
  position: number; primary: boolean; bound: boolean;
};

const api = createBusinessClient(useWorkspaceTrade());
const media = createMediaClient(useWorkspaceTrade(), useFrontendRequest());
const data = ref<Catalog>({ categories: [], products: [], skus: [], limit: 200 });
const busy = ref(false); const error = ref(''); const message = ref('');
const categoryId = ref<number | null>(null); const productId = ref<number | null>(null); const skuId = ref<number | null>(null);
const category = reactive<CatalogInput>({ code: '', name: '', status: 'ACTIVE' });
const product = reactive<CatalogInput>({ code: '', name: '', description: '', categoryId: 0, status: 'ACTIVE' });
const sku = reactive<CatalogInput>({ code: '', name: '', specification: '', productId: 0, unitPrice: 0, status: 'ACTIVE' });
const adjusting = ref<BusinessSku | null>(null);
const stock = reactive({ quantity: 0, reason: 'REPLENISH', remark: '', key: crypto.randomUUID() });
const movementSku = ref<number | null>(null);
const mediaProductId = ref<number | null>(null); const mediaRevision = ref(0);
const mediaDraft = ref<MediaDraftItem[]>([]); const mediaFile = ref<File | null>(null);
const mediaError = ref(''); const mediaNotice = ref('');
const query = reactive<QueryParams>({ keyword: '', categoryId: null, status: '', offset: 0, limit: 20 });
const stocks = ref<Page<SkuRow> | null>(null);
const movementPage = ref<Page<Movement> | null>(null);
const movementRange = reactive({ fromDate: '', toDate: '' });
type EditorKind =
    | 'category'
    | 'sku'
    | 'product'
    | 'stock'
    | 'adjust'
    | 'movement';

type CatalogTab = 'sku' | 'product' | 'category';

const activeEditor = ref<EditorKind | null>(null);
const editorDialog = ref<HTMLDialogElement | null>(null);
const activeTab = ref<CatalogTab>('sku');

const mediaReady = ref(false);
const draftChanged = ref(false);

const filters = reactive({
  keyword: '',
  categoryId: '',
  status: '',
})

const appliedFilters = reactive({
  keyword: '',
  categoryId: '',
  status: '',
})

const currentPage = ref(1);
const pageSize = 10;

const thumbnails = ref<Record<number, String>>({});
const thumbnailError = ref('');

const dialogTitle = computed(()=>{
  switch (activeEditor.value){
    case 'category':
      return categoryId.value === null ? '新增分类' : '编辑分类';
    case 'product':
      return productId.value === null ? '新增商品' : '编辑商品';
    case 'sku':
      return skuId.value === null ? '新增 SKU' : '编辑 SKU';
    case 'stock':
      return '库存查询';
    case 'adjust':
      return '调整库存';
    case 'movement':
      return '库存流水';
    default:
      return '';
  }
});

const filteredSkus = computed(() =>
    data.value.skus.filter(item =>
        matchesFilters(
            `${item.name} ${item.specification}`,
            item.code,
            item.categoryId,
            item.status,
        ),
    ),
);

const filteredProducts = computed(() =>
    data.value.products.filter(item =>
        matchesFilters(
            item.name,
            item.code,
            item.categoryId,
            item.status,
        ),
    ),
);

const filteredCategories = computed(() =>
    data.value.categories.filter(item =>
        matchesFilters(
            item.name,
            item.code,
            item.id,
            item.active ? 'ACTIVE' : 'INACTIVE',
        ),
    ),
);

const totalRows = computed(() => {
  if (activeTab.value === 'sku') {
    return filteredSkus.value.length;
  }

  if (activeTab.value === 'product') {
    return filteredProducts.value.length;
  }

  return filteredCategories.value.length;
});

const totalPages = computed(() =>
    Math.max(1, Math.ceil(totalRows.value / pageSize)),
);

const visibleSkus = computed(() =>
    filteredSkus.value.slice(
        (currentPage.value - 1) * pageSize,
        currentPage.value * pageSize,
    ),
);

const visibleProducts = computed(() =>
    filteredProducts.value.slice(
        (currentPage.value - 1) * pageSize,
        currentPage.value * pageSize,
    ),
);

const visibleCategories = computed(() =>
    filteredCategories.value.slice(
        (currentPage.value - 1) * pageSize,
        currentPage.value * pageSize,
    ),
);

// 只查询当前页涉及的商品主图，最多 10 个商品。
const visibleProductIds = computed(() => {
  if (activeTab.value === 'sku') {
    return [...new Set(visibleSkus.value.map(item => item.productId))];
  }

  if (activeTab.value === 'product') {
    return visibleProducts.value.map(item => item.id);
  }

  return [];
});

function findProduct(id: number){
  return data.value.products.find(item => item.id === id)
}

function matchesFilters(name: string, code: string, categoryId: number,status: string){
  const keyword = appliedFilters.keyword.toLowerCase();

  return (
      (!keyword || `${name} ${code}`.toLowerCase().includes(keyword)) &&
      (!appliedFilters.categoryId ||
          categoryId === Number(appliedFilters.categoryId)) &&
      (!appliedFilters.status || status === appliedFilters.status)
  );
}

function applyFilters() {
  Object.assign(appliedFilters, filters);
  currentPage.value = 1;
}

function resetFilters() {
  Object.assign(filters, {
    keyword: '',
    categoryId: '',
    status: '',
  });

  applyFilters();
}

watch(activeTab, () => {
  currentPage.value = 1;
});

watch(totalPages, pages => {
  currentPage.value = Math.min(currentPage.value, pages);
});

watch(
    visibleProductIds,
    () => {
      void loadThumbnails();
    },
    { immediate: true },
);

watch(() => [stock.quantity, stock.reason, stock.remark, adjusting.value?.id], () => { stock.key = crypto.randomUUID(); });

//主图加载和弹窗函数
let thumbnailRequest = 0;

async function loadThumbnails() {
  const request = ++thumbnailRequest;
  const productIds = [...visibleProductIds.value];

  const results = await Promise.allSettled(
      productIds.map(id => media.list(id)),
  );

  // 避免快速切换列表时，旧请求覆盖新列表图片。
  if (request !== thumbnailRequest) {
    return;
  }

  const nextThumbnails: Record<number, string> = {};
  let failed = false;

  results.forEach((result, index) => {
    if (result.status === 'rejected') {
      failed = true;
      return;
    }

    const primary = result.value.items.find(item => item.primary);

    if (primary) {
      nextThumbnails[productIds[index]] = primary.url;
    }
  });

  thumbnails.value = nextThumbnails;
  thumbnailError.value = failed
      ? '部分商品图片加载失败，请刷新目录重试。'
      : '';
}

function closeEditor() {
  if (busy.value) {
    return;
  }

  if (
      draftChanged.value &&
      !window.confirm('存在尚未保存的修改，确认关闭？')
  ) {
    return;
  }

  editorDialog.value?.close();
  activeEditor.value = null;
  draftChanged.value = false;
}

async function openEditor(
    kind: EditorKind,
    id: number | null = null,
) {
  if (busy.value) {
    return;
  }

  error.value = '';
  mediaError.value = '';
  mediaNotice.value = '';
  draftChanged.value = false;
  mediaReady.value = false;
  activeEditor.value = kind;

  if (kind === 'category') {
    reset('category');

    const item = data.value.categories.find(item => item.id === id);

    if (item) {
      categoryId.value = item.id;
      Object.assign(category, {
        code: item.code,
        name: item.name,
        status: item.active ? 'ACTIVE' : 'INACTIVE',
      });
    }
  }

  if (kind === 'product') {
    reset('product');

    mediaProductId.value = null;
    mediaDraft.value = [];
    mediaFile.value = null;

    const item = data.value.products.find(item => item.id === id);

    if (item) {
      productId.value = item.id;
      mediaProductId.value = item.id;
      Object.assign(product, item);
    }
  }

  if (kind === 'sku') {
    reset('sku');

    const item = data.value.skus.find(item => item.id === id);

    if (item) {
      skuId.value = item.id;
      Object.assign(sku, item);
    }
  }

  if (kind === 'adjust') {
    adjusting.value =
        data.value.skus.find(item => item.id === id) ?? null;

    Object.assign(stock, {
      quantity: 0,
      reason: 'REPLENISH',
      remark: '',
      key: crypto.randomUUID(),
    });
  }

  if (kind === 'stock') {
    stocks.value = null;
    query.offset = 0;
  }

  await nextTick();
  editorDialog.value?.showModal();

  if (kind === 'product' && id !== null) {
    await perform(async () => {
      await loadMedia(id);
      mediaReady.value = true;
    });
  }

  if (kind === 'movement' && id !== null) {
    movementSku.value = id;
    movementPage.value = null;
    movementRange.fromDate = '';
    movementRange.toDate = '';
    query.offset = 0;

    await loadMovementPage(id);
  }
}

async function refresh() {
  data.value = await api.catalog();
  await loadThumbnails();
}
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
    const isNewProduct =
        kind === 'product' && productId.value === null;

    // 保存基本信息时，保留尚未保存关联的图片草稿。
    const pendingImages = mediaDraft.value.map(item => ({ ...item }));

    if (kind === 'category') {
      categoryId.value = (
          await api.saveCategory(categoryId.value, { ...category })
      ).id;
    }

    if (kind === 'product') {
      productId.value = (
          await api.saveProduct(productId.value, { ...product })
      ).id;

      mediaProductId.value = productId.value;
      mediaReady.value = false;

      // 获取最新 revision，供后续保存图片关联使用。
      await loadMedia(productId.value);

      if (!isNewProduct) {
        mediaDraft.value = pendingImages;
      }

      mediaReady.value = true;
    }

    if (kind === 'sku') {
      skuId.value = (
          await api.saveSku(skuId.value, { ...sku })
      ).id;
    }

    await refresh();

    draftChanged.value =
        kind === 'product' && !isNewProduct;

    message.value = '目录已保存。';
  });
}
function adjust() {
  if (!adjusting.value) return;
  return perform(async () => {
    await api.adjust(adjusting.value!.id, { ...stock }); await refresh();
    stock.key = crypto.randomUUID(); message.value = '库存调整已完成。';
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
function onMediaFileChange(event: Event) {
  mediaFile.value = (event.target as HTMLInputElement).files?.[0] ?? null;
  mediaNotice.value = '';
}
function uploadMedia() {
  if (
      !mediaReady.value ||
      !mediaFile.value ||
      mediaProductId.value === null
  ) {
    return;
  }

  if (mediaDraft.value.length >= 10) {
    mediaError.value = '每个商品最多维护 10 张图片。';
    return;
  }

  const file = mediaFile.value;

  return runMedia(async () => {
    const uploaded = await media.upload(file);

    mediaDraft.value.push({
      assetId: uploaded.id,
      url: uploaded.url,
      format: uploaded.format,
      width: uploaded.width,
      height: uploaded.height,
      position: mediaDraft.value.length,
      primary: mediaDraft.value.length === 0,
      bound: false,
    });

    mediaFile.value = null;
    draftChanged.value = true;
    mediaNotice.value = '图片已上传，请保存图片关联。';
  });
}
function setPrimary(assetId: number) {
  for (const item of mediaDraft.value) {
    item.primary = item.assetId === assetId;
  }
  draftChanged.value = true;
}
function onMediaPositionChange(assetId: number, event: Event) {
  const item = mediaDraft.value.find(entry => entry.assetId === assetId);
  if (item) item.position = Number((event.target as HTMLInputElement).value) || 0;
  mediaDraft.value.sort((left, right) => left.position - right.position);
}
function removeDraft(assetId: number) {
  mediaDraft.value = mediaDraft.value.filter(
      item => item.assetId !== assetId,
  );

  mediaDraft.value.forEach((item, index) => {
    item.position = index;
  });

  if (
      mediaDraft.value.length > 0 &&
      !mediaDraft.value.some(item => item.primary)
  ) {
    mediaDraft.value[0].primary = true;
  }

  draftChanged.value = true;
}
function saveMedia() {
  if (!mediaReady.value || mediaProductId.value === null) {
    return;
  }

  const currentProductId = mediaProductId.value;

  return runMedia(async () => {
    const selected: MediaSelection[] = mediaDraft.value.map(item => ({
      assetId: item.assetId,
      position: item.position,
      primary: item.primary,
    }));

    if (
        selected.length > 0 &&
        selected.filter(item => item.primary).length !== 1
    ) {
      throw new Error('请指定且只指定一张主图。');
    }

    await media.save(
        currentProductId,
        mediaRevision.value,
        selected,
    );

    await loadMedia(currentProductId);
    await loadThumbnails();

    draftChanged.value = false;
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
    <header class="page-header">
      <div>
        <h2>商品与库存</h2>
        <p>维护商品目录与规格，查询库存和预占，按原因调整数量。</p>
      </div>

      <button :disabled="busy" @click="perform(refresh)">
        刷新目录
      </button>
    </header>

    <p v-if="message" role="status" class="notice">
      {{ message }}
    </p>

    <p v-if="error && !activeEditor" role="alert" class="error">
      {{ error }}
    </p>

    <p v-if="thumbnailError" class="error">
      {{ thumbnailError }}
    </p>

    <section class="catalog-panel">
      <!-- 表格上方操作区 -->
      <div class="toolbar">
        <div class="toolbar-actions">
          <button
              class="primary"
              :disabled="busy"
              @click="openEditor('product')"
          >
            ＋ 新增商品
          </button>

          <button
              :disabled="busy"
              @click="openEditor('category')"
          >
            ＋ 新增分类
          </button>

          <button
              :disabled="busy"
              @click="openEditor('sku')"
          >
            ＋ 新增 SKU
          </button>
        </div>

        <button :disabled="busy" @click="openEditor('stock')">
          库存查询
        </button>
      </div>

      <!-- 列表切换 -->
      <div class="tabs" aria-label="目录列表">
        <button
            :aria-pressed="activeTab === 'sku'"
            @click="activeTab = 'sku'"
        >
          SKU 列表
        </button>

        <button
            :aria-pressed="activeTab === 'product'"
            @click="activeTab = 'product'"
        >
          商品列表
        </button>

        <button
            :aria-pressed="activeTab === 'category'"
            @click="activeTab = 'category'"
        >
          分类列表
        </button>
      </div>

      <!-- 当前目录筛选 -->
      <form class="filters" @submit.prevent="applyFilters">
        <input
            v-model.trim="filters.keyword"
            aria-label="搜索名称或编码"
            placeholder="搜索名称或编码"
            maxlength="100"
        >

        <select
            v-model="filters.categoryId"
            aria-label="筛选分类"
        >
          <option value="">全部分类</option>
          <option
              v-for="item in data.categories"
              :key="item.id"
              :value="String(item.id)"
          >
            {{ item.name }}
          </option>
        </select>

        <select
            v-model="filters.status"
            aria-label="筛选状态"
        >
          <option value="">全部状态</option>
          <option value="ACTIVE">
            {{ activeTab === 'category' ? '启用' : '在售' }}
          </option>
          <option value="INACTIVE">
            {{ activeTab === 'category' ? '停用' : '下架' }}
          </option>
        </select>

        <button class="primary" type="submit">查询</button>
        <button type="button" @click="resetFilters">重置</button>
      </form>

      <div class="table-wrap">
        <!-- SKU 表格 -->
        <table v-if="activeTab === 'sku'">
          <thead>
          <tr>
            <th>SKU 编码</th>
            <th>商品 / 名称 / 规格</th>
            <th>售价</th>
            <th>状态</th>
            <th>实存</th>
            <th>预占</th>
            <th>可售</th>
            <th>操作</th>
          </tr>
          </thead>

          <tbody>
          <tr v-for="item in visibleSkus" :key="item.id">
            <td>{{ item.code }}</td>

            <td>
              <div class="product-cell">
                <img
                    v-if="thumbnails[item.productId]"
                    :src="thumbnails[item.productId]"
                    :alt="findProduct(item.productId)?.name ?? item.name"
                >
                <span v-else class="no-image">暂无图</span>

                <div>
                  <strong>
                    {{ findProduct(item.productId)?.name ?? item.name }}
                  </strong>
                  <small>
                    {{ item.name }} /
                    {{ item.specification || '默认规格' }}
                  </small>
                </div>
              </div>
            </td>

            <td>{{ yuan(Number(item.unitPrice)) }}</td>

            <td>
                <span
                    class="badge"
                    :class="{ inactive: item.status !== 'ACTIVE' }"
                >
                  {{ item.status === 'ACTIVE' ? '在售' : '下架' }}
                </span>
            </td>

            <td>{{ item.stock }}</td>
            <td>{{ item.reserved }}</td>
            <td class="available">{{ item.available }}</td>

            <td>
              <div class="row-actions">
                <button
                    class="link"
                    :disabled="busy"
                    :aria-label="'编辑SKU ' + item.id"
                    @click="openEditor('sku', item.id)"
                >
                  编辑 SKU
                </button>

                <button
                    class="link"
                    :disabled="busy"
                    @click="openEditor('product', item.productId)"
                >
                  编辑商品
                </button>

                <button
                    class="link"
                    :disabled="busy"
                    :aria-label="'调整SKU ' + item.id + '库存'"
                    @click="openEditor('adjust', item.id)"
                >
                  调整库存
                </button>

                <button
                    class="link"
                    :disabled="busy"
                    :aria-label="'查看SKU ' + item.id + '流水'"
                    @click="openEditor('movement', item.id)"
                >
                  查看流水
                </button>
              </div>
            </td>
          </tr>
          </tbody>
        </table>

        <!-- 商品表格 -->
        <table v-else-if="activeTab === 'product'">
          <thead>
          <tr>
            <th>商品编码</th>
            <th>商品名称</th>
            <th>分类</th>
            <th>状态</th>
            <th>操作</th>
          </tr>
          </thead>

          <tbody>
          <tr v-for="item in visibleProducts" :key="item.id">
            <td>{{ item.code }}</td>

            <td>
              <div class="product-cell">
                <img
                    v-if="thumbnails[item.id]"
                    :src="thumbnails[item.id]"
                    :alt="item.name"
                >
                <span v-else class="no-image">暂无图</span>

                <strong>{{ item.name }}</strong>
              </div>
            </td>

            <td>{{ categoryName(item.categoryId) }}</td>

            <td>
                <span
                    class="badge"
                    :class="{ inactive: item.status !== 'ACTIVE' }"
                >
                  {{ item.status === 'ACTIVE' ? '在售' : '下架' }}
                </span>
            </td>

            <td>
              <button
                  class="link"
                  :disabled="busy"
                  @click="openEditor('product', item.id)"
              >
                编辑商品
              </button>
            </td>
          </tr>
          </tbody>
        </table>

        <!-- 分类表格 -->
        <table v-else>
          <thead>
          <tr>
            <th>分类编码</th>
            <th>分类名称</th>
            <th>状态</th>
            <th>操作</th>
          </tr>
          </thead>

          <tbody>
          <tr v-for="item in visibleCategories" :key="item.id">
            <td>{{ item.code }}</td>
            <td>{{ item.name }}</td>
            <td>{{ item.active ? '启用' : '停用' }}</td>
            <td>
              <button
                  class="link"
                  :disabled="busy"
                  @click="openEditor('category', item.id)"
              >
                编辑分类
              </button>
            </td>
          </tr>
          </tbody>
        </table>

        <p v-if="totalRows === 0" class="empty">
          没有符合条件的记录。
        </p>
      </div>

      <div class="pagination">
        <span>
          当前已加载目录中共 {{ totalRows }} 条，每页 {{ pageSize }} 条
        </span>

        <div>
          <button
              :disabled="currentPage <= 1"
              @click="currentPage--"
          >
            上一页
          </button>

          <span>第 {{ currentPage }} / {{ totalPages }} 页</span>

          <button
              :disabled="currentPage >= totalPages"
              @click="currentPage++"
          >
            下一页
          </button>
        </div>
      </div>
    </section>

    <p class="footnote">
      可售库存 = 实存 − 预占。目录接口每次最多加载
      {{ data.limit }} 条 SKU，完整库存查询请使用“库存查询”。
    </p>

    <!-- 所有编辑、查询操作使用同一个原生弹窗 -->
    <dialog
        ref="editorDialog"
        aria-labelledby="business-dialog-title"
        @cancel.prevent="closeEditor"
    >
      <div class="dialog-header">
        <h3 id="business-dialog-title">{{ dialogTitle }}</h3>

        <button
            type="button"
            :disabled="busy"
            aria-label="关闭弹窗"
            @click="closeEditor"
        >
          ×
        </button>
      </div>

      <div class="dialog-body">
        <p v-if="error" role="alert" class="error">
          {{ error }}
        </p>

        <!-- 分类表单 -->
        <form
            v-if="activeEditor === 'category'"
            @submit.prevent="save('category')"
            @input="draftChanged = true"
            @change="draftChanged = true"
        >
          <fieldset :disabled="busy" class="form-grid">
            <label>
              分类编码
              <input
                  v-model="category.code"
                  :disabled="categoryId !== null"
                  required
                  maxlength="40"
              >
            </label>

            <label>
              分类名称
              <input
                  v-model="category.name"
                  required
                  maxlength="100"
              >
            </label>

            <label>
              分类状态
              <select v-model="category.status">
                <option value="ACTIVE">启用</option>
                <option value="INACTIVE">停用</option>
              </select>
            </label>

            <div class="form-actions full">
              <button class="primary" type="submit">
                保存分类
              </button>
            </div>
          </fieldset>
        </form>

        <!-- 商品表单与图片维护 -->
        <template v-if="activeEditor === 'product'">
          <form
              @submit.prevent="save('product')"
              @input="draftChanged = true"
              @change="draftChanged = true"
          >
            <fieldset
                class="form-grid"
                :disabled="busy || (productId !== null && !mediaReady)"
            >
              <label>
                商品编码
                <input
                    v-model="product.code"
                    :disabled="productId !== null"
                    required
                    maxlength="40"
                >
              </label>

              <label>
                商品名称
                <input
                    v-model="product.name"
                    required
                    maxlength="100"
                >
              </label>

              <label>
                商品分类
                <select v-model.number="product.categoryId" required>
                  <option :value="0" disabled>请选择分类</option>
                  <option
                      v-for="item in data.categories"
                      :key="item.id"
                      :value="item.id"
                  >
                    {{ item.name }}
                  </option>
                </select>
              </label>

              <label>
                商品状态
                <select v-model="product.status">
                  <option value="ACTIVE">在售</option>
                  <option value="INACTIVE">下架</option>
                </select>
              </label>

              <label class="full">
                商品描述
                <textarea
                    v-model="product.description"
                    maxlength="2000"
                    rows="3"
                />
              </label>

              <div class="form-actions full">
                <button class="primary" type="submit">
                  保存商品基本信息
                </button>
              </div>
            </fieldset>
          </form>

          <section class="media-panel" aria-label="商品图片">
            <h4>商品图片</h4>

            <p v-if="productId === null">
              先保存商品基本信息，再上传和关联图片。
            </p>

            <p v-else-if="!mediaReady">
              图片尚未加载成功，请关闭弹窗后重新打开。
            </p>

            <template v-else>
              <p>
                表格展示当前商品的一张主图，图库最多维护 10 张图片。
              </p>

              <div class="media-upload">
                <input
                    :key="productId"
                    type="file"
                    aria-label="选择图片文件"
                    accept="image/jpeg,image/png,image/webp"
                    :disabled="busy || mediaDraft.length >= 10"
                    @change="onMediaFileChange"
                >

                <button
                    type="button"
                    :disabled="busy || !mediaFile || mediaDraft.length >= 10"
                    @click="uploadMedia"
                >
                  上传图片
                </button>
              </div>

              <p v-if="mediaError" role="alert" class="error">
                {{ mediaError }}
              </p>

              <p v-if="mediaNotice" role="status" class="notice">
                {{ mediaNotice }}
              </p>

              <ul class="media-list">
                <li
                    v-for="item in mediaDraft"
                    :key="item.assetId"
                >
                  <img
                      :src="item.url"
                      :alt="'商品图片 ' + item.assetId"
                      width="72"
                      height="72"
                  >

                  <div class="media-details">
                    <span>
                      {{ item.format }} ·
                      {{ item.width }}×{{ item.height }}
                    </span>
                    <small>
                      {{ item.bound ? '已关联' : '待关联' }}
                    </small>
                  </div>

                  <label class="inline-label">
                    顺序
                    <input
                        type="number"
                        min="0"
                        max="9"
                        :value="item.position"
                        :disabled="busy"
                        :aria-label="'图片顺序 ' + item.assetId"
                        @change="
                        onMediaPositionChange(item.assetId, $event);
                        draftChanged = true
                      "
                    >
                  </label>

                  <label class="inline-label">
                    <input
                        type="radio"
                        name="primary-media"
                        :checked="item.primary"
                        :disabled="busy"
                        :aria-label="'设为主图 ' + item.assetId"
                        @change="setPrimary(item.assetId)"
                    >
                    主图
                  </label>

                  <button
                      type="button"
                      :disabled="busy"
                      @click="removeDraft(item.assetId)"
                  >
                    移除
                  </button>

                  <button
                      v-if="!item.bound"
                      type="button"
                      :disabled="busy"
                      @click="cleanupAsset(item.assetId)"
                  >
                    清理未关联图片
                  </button>
                </li>
              </ul>

              <button
                  class="primary"
                  type="button"
                  :disabled="busy"
                  @click="saveMedia"
              >
                保存图片关联
              </button>
            </template>
          </section>
        </template>

        <!-- SKU 表单 -->
        <form
            v-if="activeEditor === 'sku'"
            @submit.prevent="save('sku')"
            @input="draftChanged = true"
            @change="draftChanged = true"
        >
          <fieldset :disabled="busy" class="form-grid">
            <label>
              SKU 编码
              <input
                  v-model="sku.code"
                  :disabled="skuId !== null"
                  required
                  maxlength="40"
              >
            </label>

            <label>
              SKU 名称
              <input
                  v-model="sku.name"
                  required
                  maxlength="100"
              >
            </label>

            <label>
              所属商品
              <select
                  v-model.number="sku.productId"
                  :disabled="skuId !== null"
                  required
              >
                <option :value="0" disabled>请选择商品</option>
                <option
                    v-for="item in data.products"
                    :key="item.id"
                    :value="item.id"
                >
                  {{ item.name }}
                </option>
              </select>
            </label>

            <label>
              销售规格
              <input
                  v-model="sku.specification"
                  maxlength="300"
              >
            </label>

            <label>
              售价（元）
              <input
                  v-model.number="sku.unitPrice"
                  type="number"
                  min="0"
                  max="9999999999.99"
                  step="0.01"
                  required
              >
            </label>

            <label>
              SKU 状态
              <select v-model="sku.status">
                <option value="ACTIVE">在售</option>
                <option value="INACTIVE">下架</option>
              </select>
            </label>

            <div class="form-actions full">
              <button class="primary" type="submit">
                保存 SKU
              </button>
            </div>
          </fieldset>
        </form>

        <!-- 库存调整 -->
        <form
            v-if="activeEditor === 'adjust' && adjusting"
            @submit.prevent="adjust"
        >
          <p class="section-note">
            {{ adjusting.name }} /
            {{ adjusting.specification || '默认规格' }}，
            当前实存 {{ adjusting.stock }}，
            预占 {{ adjusting.reserved }}
          </p>

          <fieldset :disabled="busy" class="form-grid">
            <label>
              库存调整数量
              <input
                  v-model.number="stock.quantity"
                  type="number"
                  min="-2147483647"
                  max="2147483647"
                  step="1"
                  required
              >
            </label>

            <label>
              库存调整原因
              <select v-model="stock.reason">
                <option value="REPLENISH">补货</option>
                <option value="COUNT">盘点</option>
                <option value="DAMAGE">损耗</option>
                <option value="OTHER">其他</option>
              </select>
            </label>

            <label class="full">
              库存调整备注
              <input
                  v-model="stock.remark"
                  required
                  maxlength="500"
              >
            </label>

            <div class="form-actions full">
              <button
                  class="primary"
                  type="submit"
                  :disabled="stock.quantity === 0"
              >
                执行库存调整
              </button>
            </div>
          </fieldset>
        </form>

        <!-- 库存查询 -->
        <section
            v-if="activeEditor === 'stock'"
            aria-label="库存查询"
        >
          <form
              class="stock-filters"
              @submit.prevent="query.offset = 0; loadStocks()"
          >
            <label>
              关键词
              <input
                  v-model.trim="query.keyword"
                  aria-label="库存关键词"
                  maxlength="100"
                  placeholder="SKU 编码或名称"
              >
            </label>

            <label>
              分类
              <select
                  v-model.number="query.categoryId"
                  aria-label="库存分类"
              >
                <option :value="null">全部分类</option>
                <option
                    v-for="item in data.categories"
                    :key="item.id"
                    :value="item.id"
                >
                  {{ item.name }}
                </option>
              </select>
            </label>

            <label>
              状态
              <select v-model="query.status" aria-label="库存状态">
                <option value="">全部状态</option>
                <option value="ACTIVE">在售</option>
                <option value="INACTIVE">下架</option>
              </select>
            </label>

            <button class="primary" type="submit" :disabled="busy">
              查询库存
            </button>
          </form>

          <template v-if="stocks">
            <div class="table-wrap">
              <table>
                <thead>
                <tr>
                  <th>SKU</th>
                  <th>所属商品</th>
                  <th>实存</th>
                  <th>预占</th>
                  <th>可售</th>
                  <th>操作</th>
                </tr>
                </thead>

                <tbody>
                <tr v-for="item in stocks.items" :key="item.id">
                  <td>{{ item.code }} · {{ item.name }}</td>
                  <td>{{ item.productName }}</td>
                  <td>{{ item.stock }}</td>
                  <td>{{ item.reserved }}</td>
                  <td class="available">{{ item.available }}</td>
                  <td>
                    <button
                        class="link"
                        :disabled="busy"
                        @click="openEditor('movement', item.id)"
                    >
                      查看流水
                    </button>
                  </td>
                </tr>
                </tbody>
              </table>
            </div>

            <p v-if="stocks.items.length === 0" class="empty">
              没有符合条件的库存记录。
            </p>

            <div class="pagination">
              <span>共 {{ stocks.total }} 条</span>
              <div>
                <button
                    :disabled="busy || query.offset === 0"
                    @click="moveStocks(-1)"
                >
                  上一页
                </button>

                <span>
                  第
                  {{ Math.floor((query.offset ?? 0) / (query.limit ?? 20)) + 1 }}
                  页
                </span>

                <button
                    :disabled="
                    busy ||
                    (query.offset ?? 0) + (query.limit ?? 20) >= stocks.total
                  "
                    @click="moveStocks(1)"
                >
                  下一页
                </button>
              </div>
            </div>
          </template>

          <p v-else class="empty">
            设置查询条件后，点击“查询库存”。
          </p>
        </section>

        <!-- 库存流水 -->
        <section
            v-if="activeEditor === 'movement' && movementSku"
            aria-label="库存流水"
        >
          <p class="section-note">SKU {{ movementSku }} 库存流水</p>

          <form
              class="stock-filters movement-filters"
              @submit.prevent="query.offset = 0; loadMovementPage(movementSku)"
          >
            <label>
              开始日期
              <input
                  v-model="movementRange.fromDate"
                  type="date"
                  aria-label="流水开始日期"
              >
            </label>

            <label>
              结束日期
              <input
                  v-model="movementRange.toDate"
                  type="date"
                  aria-label="流水结束日期"
              >
            </label>

            <button class="primary" type="submit" :disabled="busy">
              筛选流水
            </button>
          </form>

          <template v-if="movementPage">
            <div class="table-wrap">
              <table>
                <thead>
                <tr>
                  <th>序号</th>
                  <th>类型</th>
                  <th>库存变化</th>
                  <th>预占变化</th>
                  <th>变更后库存 / 预占</th>
                  <th>原因</th>
                  <th>时间</th>
                </tr>
                </thead>

                <tbody>
                <tr
                    v-for="item in movementPage.items"
                    :key="item.sequenceNo"
                >
                  <td>{{ item.sequenceNo }}</td>
                  <td>{{ item.type }}</td>
                  <td>{{ item.stockDelta }}</td>
                  <td>{{ item.reservedDelta }}</td>
                  <td>{{ item.stockAfter }} / {{ item.reservedAfter }}</td>
                  <td>{{ item.reason ?? '—' }}</td>
                  <td>
                    {{
                      new Date(item.occurredAt).toLocaleString('zh-CN', {
                        timeZone: 'Asia/Shanghai',
                      })
                    }}
                  </td>
                </tr>
                </tbody>
              </table>
            </div>

            <p v-if="movementPage.items.length === 0" class="empty">
              当前条件下没有库存流水。
            </p>

            <div class="pagination">
              <span>共 {{ movementPage.total }} 条</span>

              <div>
                <button
                    :disabled="busy || (query.offset ?? 0) === 0"
                    @click="
                    query.offset = Math.max(
                      0,
                      (query.offset ?? 0) - (query.limit ?? 20),
                    );
                    loadMovementPage(movementSku)
                  "
                >
                  上一页
                </button>

                <button
                    :disabled="
                    busy ||
                    (query.offset ?? 0) + (query.limit ?? 20) >= movementPage.total
                  "
                    @click="
                    query.offset =
                      (query.offset ?? 0) + (query.limit ?? 20);
                    loadMovementPage(movementSku)
                  "
                >
                  下一页
                </button>
              </div>
            </div>
          </template>
        </section>
      </div>

      <div class="dialog-footer">
        <button type="button" :disabled="busy" @click="closeEditor">
          关闭
        </button>
      </div>
    </dialog>
  </section>
</template>

<style scoped>
.business {
  max-width: 1250px;
  margin: auto;
  display: grid;
  gap: 18px;
}

h2,
h3,
h4,
p {
  margin: 0;
}

h2 {
  margin-bottom: 8px;
}

p {
  color: var(--muted);
  font-size: 13px;
  line-height: 1.6;
}

.page-header {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 16px;
}

button,
input,
select,
textarea {
  font: inherit;
}

button {
  padding: 8px 13px;
  border: 1px solid var(--line);
  border-radius: 5px;
  color: var(--ink);
  background: var(--surface);
  cursor: pointer;
}

button:hover:not(:disabled) {
  background: #f3f4f1;
}

button:disabled {
  opacity: .5;
  cursor: not-allowed;
}

button:focus-visible {
  outline: 2px solid var(--ok);
  outline-offset: 3px;
}

button.primary {
  color: var(--accent-ink);
  background: var(--accent);
  border-color: var(--accent);
}

input,
select,
textarea {
  width: 100%;
  min-width: 0;
  box-sizing: border-box;
  padding: 9px 11px;
  border: 1px solid var(--line);
  border-radius: 5px;
  color: var(--ink);
  background: var(--surface);
}

textarea {
  resize: vertical;
}

label {
  display: grid;
  gap: 7px;
  font-size: 13px;
}

.catalog-panel {
  overflow: hidden;
  border: 1px solid var(--line);
  border-radius: 8px;
  background: var(--surface);
}

.toolbar,
.toolbar-actions,
.filters,
.pagination,
.pagination > div {
  display: flex;
  align-items: center;
  gap: 10px;
}

.toolbar {
  justify-content: space-between;
  padding: 20px;
}

.toolbar-actions {
  flex-wrap: wrap;
}

.tabs {
  display: flex;
  gap: 26px;
  padding: 0 20px;
  border-bottom: 1px solid var(--line);
}

.tabs button {
  padding: 13px 0;
  border: 0;
  border-bottom: 2px solid transparent;
  border-radius: 0;
  color: var(--muted);
  background: transparent;
}

.tabs button[aria-pressed="true"] {
  color: var(--ink);
  border-bottom-color: var(--ink);
  font-weight: 600;
}

.filters {
  flex-wrap: wrap;
  padding: 20px;
}

.filters input {
  width: 230px;
}

.filters select {
  width: 140px;
}

.table-wrap {
  overflow-x: auto;
}

table {
  width: 100%;
  border-collapse: collapse;
  font-size: 13px;
  background: var(--surface);
}

th,
td {
  padding: 15px;
  border-bottom: 1px solid var(--line);
  text-align: left;
  white-space: nowrap;
}

th {
  color: var(--muted);
  background: #fafafa;
  font-size: 12px;
  font-weight: 500;
}

.product-cell {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 200px;
}

.product-cell img,
.no-image {
  width: 48px;
  height: 48px;
  aspect-ratio: 1;
  flex: none;
  border-radius: 5px;
}

.product-cell img {
  object-fit: cover;
  background: #f3f3f1;
}

.no-image {
  display: grid;
  place-items: center;
  color: var(--muted);
  background: #f3f3f1;
  font-size: 11px;
}

.product-cell strong {
  font-weight: 500;
}

.product-cell small {
  display: block;
  margin-top: 5px;
  color: var(--muted);
  font-size: 12px;
}

.badge {
  display: inline-block;
  padding: 4px 8px;
  border-radius: 4px;
  color: var(--ok);
  background: #e8f7ed;
  font-size: 12px;
}

.badge.inactive {
  color: var(--muted);
  background: #f1f1f3;
}

.available {
  color: var(--ok);
  font-weight: 600;
}

.row-actions {
  display: grid;
  grid-template-columns: auto auto;
  gap: 4px 8px;
}

button.link {
  padding: 3px;
  border: 0;
  color: var(--ok);
  background: transparent;
  text-align: left;
  font-size: 12px;
}

.pagination {
  justify-content: space-between;
  flex-wrap: wrap;
  padding: 18px 20px;
  color: var(--muted);
  font-size: 12px;
}

.empty {
  padding: 30px 16px;
  text-align: center;
}

.footnote {
  font-size: 12px;
}

.error {
  color: var(--err);
}

.notice {
  color: var(--ok);
}

/* 弹窗 */
dialog {
  width: 880px;
  max-width: calc(100vw - 32px);
  max-height: 90vh;
  padding: 0;
  border: 1px solid var(--line);
  border-radius: 12px;
  color: var(--ink);
  background: var(--surface);
  box-shadow: 0 24px 80px #0003;
}

dialog::backdrop {
  background: #10151a66;
}

.dialog-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 20px 24px;
  border-bottom: 1px solid var(--line);
}

.dialog-header button {
  padding: 2px 8px;
  border: 0;
  font-size: 24px;
}

.dialog-body {
  padding: 24px;
}

.dialog-body > .error {
  margin-bottom: 16px;
}

.dialog-footer {
  display: flex;
  justify-content: flex-end;
  padding: 16px 24px;
  border-top: 1px solid var(--line);
}

.form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 18px;
  min-width: 0;
  margin: 0;
  padding: 0;
  border: 0;
}

.full {
  grid-column: 1 / -1;
}

.form-actions {
  display: flex;
  justify-content: flex-end;
}

.section-note {
  margin-bottom: 18px;
}

/* 编辑商品时的图片维护 */
.media-panel {
  display: grid;
  gap: 14px;
  margin-top: 24px;
  padding-top: 22px;
  border-top: 1px solid var(--line);
}

.media-upload {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.media-upload input {
  flex: 1;
  min-width: 180px;
}

.media-list {
  display: grid;
  gap: 12px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.media-list li {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--line);
}

.media-list img {
  flex: none;
  object-fit: cover;
  border-radius: 6px;
  background: #f3f3f1;
}

.media-details {
  display: grid;
  gap: 5px;
  font-size: 12px;
}

.media-details small {
  color: var(--muted);
}

.inline-label {
  display: flex;
  align-items: center;
  gap: 6px;
}

.inline-label input[type="number"] {
  width: 65px;
}

.inline-label input[type="radio"] {
  width: auto;
}

/* 库存查询和流水筛选 */
.stock-filters {
  display: grid;
  grid-template-columns: 2fr 1fr 1fr auto;
  align-items: end;
  gap: 12px;
  margin-bottom: 20px;
}

.movement-filters {
  grid-template-columns: 1fr 1fr auto;
}

@media (max-width: 750px) {
  .toolbar {
    align-items: flex-start;
    gap: 12px;
  }

  .toolbar-actions {
    gap: 8px;
  }

  .filters input {
    width: 100%;
  }

  .filters select {
    flex: 1;
  }

  .stock-filters,
  .movement-filters {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 520px) {
  .page-header {
    flex-wrap: wrap;
  }

  .toolbar {
    flex-wrap: wrap;
  }

  .form-grid {
    grid-template-columns: 1fr;
  }

  .dialog-body,
  .dialog-header,
  .dialog-footer {
    padding: 16px;
  }

  .stock-filters,
  .movement-filters {
    grid-template-columns: 1fr;
  }
}
</style>
