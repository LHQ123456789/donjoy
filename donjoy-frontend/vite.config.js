import { defineConfig } from 'vite'

const proxy = {
  '/api/': {
    target: 'http://127.0.0.1:8081',
    rewrite: path => path.slice(4)
  }
}

export default defineConfig({
  server: { host: '127.0.0.1', port: 5173, proxy },
  preview: { host: '127.0.0.1', proxy }
})
