import { createApp, h } from 'vue';
import AccessScreen from '../shared/AccessScreen.vue';
import FulfillmentScreen from './FulfillmentScreen.vue';

createApp({
  render: () => h(AccessScreen, { area: 'admin' }, { default: () => h(FulfillmentScreen) }),
}).mount('#app');
