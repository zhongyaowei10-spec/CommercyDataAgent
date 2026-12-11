import { createApp, h } from 'vue';
import AccessScreen from '../shared/AccessScreen.vue';
import AdminScreen from './AdminScreen.vue';

createApp({
  render: () => h(AccessScreen, { area: 'admin' }, { default: ({ session }) => h(AdminScreen, { role: session.role }) }),
}).mount('#app');
