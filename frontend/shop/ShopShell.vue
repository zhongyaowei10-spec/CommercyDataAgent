<script setup lang="ts">
import Brand from '../shared/ui/Brand.vue';
import type { Session } from '../shared/session-client';

defineProps<{ session: Session; cartCount: number }>();
defineEmits<{ 'open-cart': []; 'sign-out': [] }>();

const categories = ['家居生活', '数码影音', '服饰鞋包', '食品生鲜', '美妆个护', '运动户外'];
</script>

<template>
  <div class="shop-shell">
    <div class="utility">
      <div class="wrap">
        <span>自营正品 · 满 ¥99 包邮 · 7 天无理由退换</span>
        <nav aria-label="账户">
          <a href="#orders">我的订单</a>
          <a href="#footer">客服</a>
          <span class="who">{{ session.username }}</span>
          <button type="button" @click="$emit('sign-out')">退出登录</button>
        </nav>
      </div>
    </div>

    <header class="masthead">
      <div class="wrap">
        <Brand name="橙意集市" sub="自营 · 精选日常好物" tone="shop" />
        <form class="search" role="search" @submit.prevent>
          <input type="search" placeholder="搜索 餐桌、耳机、香薰…" aria-label="搜索商品">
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
        <span class="all">☰ 全部分类</span>
        <a v-for="category in categories" :key="category" href="#catalog">{{ category }}</a>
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
          <p>把日常用品做成值得长期使用的东西。自营仓储，顺丰发货，售后无忧。</p>
        </div>
        <div>
          <b>购物指南</b>
          <a href="#catalog">购物流程</a>
          <a href="#catalog">支付方式</a>
          <a href="#catalog">配送说明</a>
        </div>
        <div>
          <b>售后服务</b>
          <a href="#orders">退换货政策</a>
          <a href="#orders">退款说明</a>
          <a href="#footer">联系客服</a>
        </div>
        <div>
          <b>关于我们</b>
          <a href="#footer">品牌故事</a>
          <a href="#footer">线下门店</a>
          <a href="#footer">加入我们</a>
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
  width: min(100% - 48px, 1200px);
  margin-inline: auto;
}

.utility {
  background: #1d1712;
  color: #cbbfb4;
  font-size: 12px;
}

.utility .wrap {
  height: 32px;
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
  color: #fff;
}

.who {
  color: #fff;
}

.masthead {
  position: sticky;
  top: 0;
  z-index: 20;
  background: color-mix(in srgb, var(--surface) 92%, transparent);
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
  max-width: 640px;
  height: 42px;
  padding: 3px;
  background: #fff;
  border: 1.5px solid var(--accent);
  border-radius: 999px;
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
  padding: 0 22px;
  font-size: 13.5px;
  color: var(--accent-ink);
  background: var(--accent);
  border: 0;
  border-radius: 999px;
}

.cart {
  position: relative;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  height: 40px;
  padding: 0 16px;
  font-size: 13.5px;
  color: var(--ink);
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 999px;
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
  color: #fff;
  background: var(--accent);
  border-radius: 999px;
}

.cats {
  border-bottom: 1px solid var(--line);
  background: var(--surface);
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
.cats .all {
  flex: none;
  padding: 7px 14px;
  font-size: 13px;
  color: var(--ink);
  text-decoration: none;
  border-radius: 999px;
  white-space: nowrap;
}

.cats .all {
  color: var(--accent);
  background: var(--accent-soft);
  font-weight: 600;
}

.cats a:hover {
  background: var(--bg);
}

.body {
  flex: 1;
  padding: 28px 0 56px;
}

.footer {
  margin-top: auto;
  padding: 40px 0 18px;
  color: #b8aca1;
  background: #1d1712;
  font-size: 12.5px;
}

.footer .wrap:first-child {
  display: grid;
  grid-template-columns: 1.6fr 1fr 1fr 1fr;
  gap: 40px;
}

.footer b {
  display: block;
  margin-bottom: 12px;
  font-size: 13px;
  color: #f3ece4;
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
  margin-top: 32px;
  padding-top: 16px;
  border-top: 1px solid #33291f;
  color: #8c7f73;
  font-size: 11.5px;
}

@media (max-width: 900px) {
  .wrap {
    width: min(100% - 28px, 1200px);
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
</style>
