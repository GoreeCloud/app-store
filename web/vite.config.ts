// SPDX-License-Identifier: AGPL-3.0-or-later
import { defineConfig } from "vite";
export default defineConfig({
  build: { rollupOptions: { input: { catalog: "index.html", publisher: "publisher.html", trust: "trust.html" } } },
  server: { host: "127.0.0.1", proxy: { "/api": "http://127.0.0.1:18740" } },
  preview: { host: "127.0.0.1" }
});
