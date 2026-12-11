import { createApp, h } from 'vue';
import AccessScreen from '../shared/AccessScreen.vue';
import AdminScreen from './AdminScreen.vue';

createApp({
  render: () => h(AccessScreen, { area: 'admin' }, { default: () => h(AdminScreen) }),
}).mount('#app');
