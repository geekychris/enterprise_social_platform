import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig({
  plugins: [react()],
  server: {
    port: 3999,
    proxy: {
      '/api': {
        target: 'http://localhost:8088',
        changeOrigin: true,
      },
      // OIDC sign-in handshake is performed by the backend (SOCENT-2)
      '/oauth2': {
        target: 'http://localhost:8088',
        changeOrigin: false,
      },
      '/login/oauth2': {
        target: 'http://localhost:8088',
        changeOrigin: false,
      },
      '/uploads': {
        target: 'http://localhost:8088',
        changeOrigin: true,
      },
      '/graphql': {
        target: 'http://localhost:8088',
        changeOrigin: true,
      },
    },
  },
  build: {
    outDir: 'target/classes/static',
    emptyOutDir: true,
  },
});
