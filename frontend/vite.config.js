import { defineConfig } from 'vitest/config'
import { loadEnv } from 'vite'
import react from '@vitejs/plugin-react'
import { cspPlugin } from './csp.js'

// https://vite.dev/config/
export default defineConfig(({ mode }) => ({
  plugins: [react(), cspPlugin(loadEnv(mode, import.meta.dirname))],
  define: {
    global: 'globalThis',
  },
  test: {
    environment: 'jsdom',
    globals: true,
    setupFiles: './src/test/setup.js',
    include: ['src/**/*.test.{js,jsx}'],
    testTimeout: 15000,
  },
}))
