import { fileURLToPath } from 'node:url';
import vue from '@vitejs/plugin-vue';
import { defineConfig } from 'vite';

export default defineConfig(({ mode }) => {
  const app = mode === 'admin' ? 'admin' : 'shop';

  return {
    root: fileURLToPath(new URL(`./frontend/${app}/`, import.meta.url)),
    base: `/${app}/`,
    plugins: [vue()],
    server: {
      proxy: {
        '/api': 'http://127.0.0.1:8080',
      },
    },
  };
});
