import { defineConfig } from 'vitest/config';
import react from '@vitejs/plugin-react';

// The back end has no CORS: in development the API and photos are proxied to Spring Boot (README).
const backend = process.env.SMARTMEAL_API_URL ?? `http://localhost:${process.env.SMARTMEAL_PORT ?? 8080}`;

export default defineConfig({
  plugins: [react()],
  build: {
    manifest: true,
    rollupOptions: { input: ['index.html', 'src/publication/client.tsx'] },
  },
  server: {
    port: Number(process.env.SMARTMEAL_WEB_PORT ?? 5173),
    proxy: {
      '/api': backend,
      '/media': backend,
    },
  },
  test: {
    environment: 'jsdom',
    globals: true,
    setupFiles: ['./src/test-setup.ts'],
  },
});
