import { createApp, h } from 'vue';
import AccessScreen from '../shared/AccessScreen.vue';
import AdminScreen from './AdminScreen.vue';
import '../shared/ui/tokens.css';

document.body.classList.add('theme-admin');

createApp({
  render: () => h(AccessScreen, { area: 'admin' }, {
    default: ({ session, signOut }) => h(AdminScreen, { role: session.role, session, signOut }),
  }),
}).mount('#app');
