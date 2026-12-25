<script setup lang="ts">
import Brand from '../shared/ui/Brand.vue';
import type { Session } from '../shared/session-client';
import type { PublicCategory } from '../shared/storefront-client';

defineProps<{ session: Session; cartCount: number; categories: PublicCategory[];
  keyword: string; categoryId: number | null }>();
defineEmits<{ 'open-cart': []; 'open-orders': []; 'sign-out': []; search: []; 'update:keyword': [value: string];
  'update:categoryId': [value: number | null] }>();
</script>

<template>
  <div class="shop-shell">
    <div class="utility">
      <div class="wrap">
        <span>自营正品 · 全站免运费 · 未发货可申请整单退款</span>
        <nav aria-label="账户">
          <button type="button" @click="$emit('open-orders')">我的订单</button>
          <a href="#footer">客服</a>
          <span class="who">{{ session.username }}</span>
          <button type="button" @click="$emit('sign-out')">退出登录</button>
        </nav>
      </div>
    </div>

    <header class="masthead">
      <div class="wrap">
        <Brand name="橙意集市" sub="自营 · 精选日常好物" tone="shop" />
        <form class="search" role="search" @submit.prevent="$emit('search')">
          <input type="search" placeholder="搜索商品名称或编码" aria-label="搜索商品"
            :value="keyword" @input="$emit('update:keyword', ($event.target as HTMLInputElement).value)">
          <button type="submit">搜索</button>
        </form>
        <button type="button" class="cart" aria-label="购物车" @click="$emit('open-cart')">
          <svg viewBox="0 0 24 24" aria-hidden="true">
            <path d="M3 4h2l2.4 11.2a2 2 0 0 0 2 1.6h7.9a2 2 0 0 0 2-1.6L21 8H6" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"/>
            <circle cx="10" cy="20" r="1.4" fill="currentColor"/>
            <circle cx="18" cy="20" r="1.4" fill="currentColor"/>
          </svg>
          购物车
          <span v-if="cartCount > 0" class="badge">{{ cartCount }}</span>
        </button>
      </div>
    </header>

    <nav class="cats" aria-label="商品分类">
      <div class="wrap">
        <button type="button" class="all" :class="{ selected: categoryId === null }"
          @click="$emit('update:categoryId', null); $emit('search')">☰ 全部分类</button>
        <button v-for="category in categories" :key="category.id" type="button"
          :class="{ selected: categoryId === category.id }"
          @click="$emit('update:categoryId', category.id); $emit('search')">{{ category.name }}</button>
      </div>
    </nav>

    <main class="body">
      <div class="wrap">
        <slot />
      </div>
    </main>

    <footer id="footer" class="footer">
      <div class="wrap">
        <div>
          <b>橙意集市</b>
          <p>把日常用品做成值得长期使用的东西。</p>
          <p class="fine">自营仓储 · 模拟发货 · 售后无忧</p>
        </div>
        <div>
          <b>购物与配送</b>
          <p>全站免运费，无包邮门槛。</p>
          <p>演示环境使用模拟支付，不产生真实交易。</p>
        </div>
        <div>
          <b>售后边界</b>
          <p>未发货订单可申请整单退款，审核通过后按原支付路径模拟退款。</p>
          <p>已发货与已完成订单不在自助退款范围内。</p>
        </div>
        <div>
          <b>账户与订单</b>
          <p>登录后可在「我的订单」查看状态与退款进度。</p>
          <p>修改密码后全部既有会话失效，需要重新登录。</p>
        </div>
      </div>
      <div class="wrap legal">© 2026 橙意集市 · 演示环境，数据为示例</div>
    </footer>
  </div>
</template>

<style scoped>
.shop-shell {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  background: var(--bg);
}

.wrap {
  width: calc(100% - 64px);
  margin-inline: auto;
}

.utility {
  background: var(--bg);
  color: var(--muted);
  border-bottom: 1px solid var(--line);
  font-size: 12px;
  letter-spacing: .02em;
}

.utility .wrap {
  height: 36px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}

.utility nav {
  display: flex;
  align-items: center;
  gap: 18px;
}

.utility a,
.utility button {
  color: inherit;
  font-size: 12px;
  text-decoration: none;
  background: none;
  border: 0;
  padding: 0;
}

.utility a:hover,
.utility button:hover {
  color: var(--ink);
}

.who {
  color: var(--ink);
  font-weight: 500;
}

.masthead {
  position: sticky;
  top: 0;
  z-index: 20;
  background: color-mix(in srgb, #ffffff 94%, transparent);
  backdrop-filter: blur(10px);
  border-bottom: 1px solid var(--line);
}

.masthead .wrap {
  height: 76px;
  display: flex;
  align-items: center;
  gap: 28px;
}

.search {
  flex: 1;
  display: flex;
  max-width: none;
  height: 44px;
  padding: 3px;
  background: #fff;
  border: 1px solid var(--ink);
  border-radius: var(--radius-pill);
}

.search input {
  flex: 1;
  min-width: 0;
  padding: 0 16px;
  font-size: 13.5px;
  color: var(--ink);
  background: none;
  border: 0;
  outline: none;
}

.search button {
  padding: 0 24px;
  font-size: 13.5px;
  font-weight: 500;
  color: var(--accent-ink);
  background: var(--accent);
  border: 0;
  border-radius: var(--radius-pill);
}

.cart {
  position: relative;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  height: 44px;
  padding: 0 20px;
  font-size: 13.5px;
  font-weight: 500;
  color: var(--ink);
  background: #fff;
  border: 1px solid var(--ink);
  border-radius: var(--radius-pill);
  transition: background .15s, color .15s;
}

.cart:hover {
  color: #fff;
  background: var(--ink);
}

.cart svg {
  width: 19px;
  height: 19px;
}

.badge {
  position: absolute;
  top: -6px;
  right: -4px;
  min-width: 20px;
  height: 20px;
  padding: 0 5px;
  display: grid;
  place-items: center;
  font-size: 11px;
  font-weight: 600;
  color: #000;
  background: var(--accent-soft);
  border: 1px solid #000;
  border-radius: var(--radius-pill);
}

.cats {
  border-bottom: 1px solid var(--line);
  background: #fff;
}

.cats .wrap {
  display: flex;
  align-items: center;
  gap: 8px;
  height: 48px;
  overflow-x: auto;
  scrollbar-width: none;
}

.cats a,
.cats button,
.cats .all {
  font: inherit;
  cursor: pointer;
  flex: none;
  padding: 7px 15px;
  font-size: 13px;
  color: var(--ink);
  text-decoration: none;
  border-radius: var(--radius-pill);
  white-space: nowrap;
}

.cats .all {
  color: #fff;
  background: var(--ink);
  font-weight: 500;
}

.cats button.selected {
  color: #fff;
  background: var(--ink);
  font-weight: 500;
}

.cats a:hover,
.cats button:hover:not(.selected) {
  background: #f4f4ef;
}

.body {
  flex: 1;
  padding: 40px 0 72px;
}

.footer {
  margin-top: auto;
  padding: 64px 0 24px;
  color: #a1a1aa;
  background: #000;
  font-size: 13px;
}

.footer .wrap:first-child {
  display: grid;
  grid-template-columns: 1.6fr 1fr 1fr 1fr;
  gap: 40px;
}

.footer p {
  margin: 0;
  line-height: 1.75;
}

.footer .fine {
  margin-top: 6px;
  color: #71717a;
}

.footer b {
  display: block;
  margin-bottom: 14px;
  font-family: var(--font-display);
  font-size: 14px;
  font-weight: 400;
  letter-spacing: .04em;
  color: #fff;
}

.footer p {
  margin: 0;
  line-height: 1.9;
  max-width: 30ch;
}

.footer a {
  display: block;
  margin-bottom: 8px;
  color: inherit;
  text-decoration: none;
}

.footer a:hover {
  color: #fff;
}

.legal {
  margin-top: 40px;
  padding-top: 18px;
  border-top: 1px solid #1e2c31;
  color: #71717a;
  font-size: 12px;
  letter-spacing: .02em;
}

@media (max-width: 900px) {
  .wrap {
    width: calc(100% - 36px);
  }

  .masthead .wrap {
    height: auto;
    padding: 12px 0;
    flex-wrap: wrap;
    gap: 12px;
  }

  .search {
    order: 3;
    flex-basis: 100%;
    max-width: none;
  }

  .footer .wrap:first-child {
    grid-template-columns: 1fr 1fr;
    gap: 28px;
  }
}
.body { flex: 1; padding-block: 24px; }
.shop-shell { min-height:100dvh; }
.footer { background:var(--surface);color:var(--muted);padding:24px 0; }
.footer b { color:var(--ink); }
.legal { margin-top:20px;border-color:var(--line); }
.search { border-color:var(--line);border-radius:8px; }
.search button { background:var(--accent);color:var(--accent-ink); }
.cart { border-radius:8px; }
:deep(.brand.shop .mark) { background:var(--accent); }
.cats button,.cats .all { height:46px;border:0;border-radius:0;background:transparent;color:var(--muted);padding:0 4px; }
.cats button.selected { color:var(--accent);background:transparent;border-bottom:2px solid var(--accent); }
.search button { border-radius:6px; }
@media(max-width:600px){.utility .wrap{height:auto;min-height:34px;flex-wrap:wrap;padding-block:8px}.utility nav{gap:12px;flex-wrap:wrap}.footer .wrap:first-child{grid-template-columns:1fr}.cats .wrap{overflow-x:auto}.cats button{flex-shrink:0}}
</style>
