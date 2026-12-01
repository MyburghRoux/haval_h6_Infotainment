import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

export default defineConfig({
  plugins: [react()],
  base: './',
  build: {
    outDir: 'dist',
    // Head unit is Android 9 (WebView ~Chrome 66). Lower modern syntax
    // (optional chaining, nullish, etc.) so the bundled app parses there.
    target: 'es2015',
  },
})
