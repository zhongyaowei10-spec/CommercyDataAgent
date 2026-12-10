import { createApp, h } from 'vue';
import AccessScreen from '../shared/AccessScreen.vue';
import ShopScreen from './ShopScreen.vue';

createApp({
  render: () => h(AccessScreen, { area: 'shop' }, { default: () => h(ShopScreen) }),
}).mount('#app');
