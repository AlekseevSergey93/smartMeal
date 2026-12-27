import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// Ship a self-contained Node entry alongside the web image, outside the document root.
export default defineConfig({
  plugins: [react()],
  ssr: { noExternal: true },
  build: {
    ssr: 'ssg/generate.tsx',
    outDir: 'dist-ssg',
    rollupOptions: { output: { format: 'cjs', entryFileNames: 'generate.cjs' } },
  },
});
