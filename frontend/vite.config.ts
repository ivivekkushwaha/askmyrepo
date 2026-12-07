import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'

const backend = 'http://localhost:8080'

export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: {
    proxy: Object.fromEntries(['/api', '/repos', '/ask', '/me', '/oauth2', '/login', '/logout'].map(path => [path, { target: backend, changeOrigin: true }])),
  },
})
