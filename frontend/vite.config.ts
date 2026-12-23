import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// Where the demo is published, for the picture shown when its link is shared. Netlify sets it when it builds.
process.env.VITE_SITE_URL ??= 'https://thermaroute.netlify.app'

export default defineConfig({
  plugins: [react()],
  server: {
    // During development, "npm run dev" serves the dashboard and passes API calls to the running server.
    proxy: { '/api': 'http://localhost:8080' },
  },
})
