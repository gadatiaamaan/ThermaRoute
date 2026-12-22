import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

export default defineConfig({
  plugins: [react()],
  server: {
    // During development, "npm run dev" serves the dashboard and passes API calls to the running server.
    proxy: { '/api': 'http://localhost:8080' },
  },
})
