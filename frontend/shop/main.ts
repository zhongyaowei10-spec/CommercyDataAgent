import { createApp, h } from 'vue';
import AccessScreen from '../shared/AccessScreen.vue';
import ShopScreen from './ShopScreen.vue';
import '../shared/ui/tokens.css';

document.body.classList.add('theme-shop');

createApp({
  render: () => h(AccessScreen, { area: 'shop' }, {
    default: ({ session, signOut, endSession }) => h(ShopScreen, { session, signOut, endSession }),
  }),
}).mount('#app');
