<script setup lang="ts">
import { statusText, yuan, type OrderDetail } from './trade-client';

defineProps<{ order: OrderDetail }>();
const refundStatus = { REQUESTED: '待审核', APPROVED: '已批准', REJECTED: '已驳回', REFUNDED: '已退款', FAILED: '退款失败，待重试' };
const date = new Intl.DateTimeFormat('zh-CN', {
  dateStyle: 'medium', timeStyle: 'short', timeZone: 'Asia/Shanghai',
});

function formatTime(value: string) {
  return date.format(new Date(value));
}
</script>

<template>
  <p class="order-number">订单号 {{ order.orderNumber }}</p>
  <p>{{ statusText[order.status] }} · <strong>{{ yuan(order.totalAmount) }}</strong></p>
  <p v-if="order.createdAt">下单时间 {{ formatTime(order.createdAt) }}</p>
  <ul v-if="order.items.length">
    <li v-for="item in order.items" :key="item.skuId">
      {{ item.productName }}（{{ item.categoryName }}） · {{ yuan(item.unitPrice) }} × {{ item.quantity }}
    </li>
  </ul>
  <p v-if="order.address">
    {{ order.address.recipient }} · {{ order.address.phone }} · {{ order.address.street }}
  </p>
  <p v-if="order.shipment">运单 {{ order.shipment.carrier }} · {{ order.shipment.trackingNumber }}</p>
  <section v-if="order.paymentAttempts && order.paymentAttempts.length" aria-label="支付尝试记录">
    <h4>支付尝试记录</h4>
    <ul>
      <li v-for="attempt in order.paymentAttempts" :key="attempt.attemptNo">
        第 {{ attempt.attemptNo }} 次 · {{ yuan(attempt.amount) }} · {{ attempt.status }}
        <span v-if="attempt.failureCode"> · {{ attempt.failureCode }}</span>
        <span> · {{ formatTime(attempt.requestedAt) }}</span>
      </li>
    </ul>
  </section>
  <section v-if="order.refunds.length" aria-label="退款记录">
    <h4>退款记录</h4>
    <ul>
      <li v-for="refund in order.refunds" :key="refund.id">
        <strong>{{ refundStatus[refund.status] }}</strong> · {{ refund.reason }}
        <p>申请时间 {{ formatTime(refund.requestedAt) }}</p>
        <p v-if="refund.reviewedAt">
          审核 {{ formatTime(refund.reviewedAt) }}
          <span v-if="refund.reviewedBy"> · {{ refund.reviewedBy }}</span>
          <span v-if="refund.reviewReason"> · {{ refund.reviewReason }}</span>
        </p>
        <p v-if="refund.refundedAt && refund.refundedAmount !== null">
          退款 {{ yuan(refund.refundedAmount) }} · {{ formatTime(refund.refundedAt) }}
        </p>
      </li>
    </ul>
  </section>
</template>

<style scoped>
p, li { overflow-wrap: anywhere; }
li p { margin: .3rem 0; }
li + li { margin-top: .5rem; }
</style>
