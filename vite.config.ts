import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// VITE_BASE is "/" for local dev and "/pro-se-desk/" for the GitHub Pages build.
export default defineConfig({
  base: process.env.VITE_BASE || '/',
  plugins: [react()],
  worker: { format: 'es' },
  optimizeDeps: {
    exclude: ['pdfjs-dist'],
  },
  server: { host: '0.0.0.0', port: 3000 },
});
