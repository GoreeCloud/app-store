// SPDX-License-Identifier: AGPL-3.0-or-later
import { defineConfig } from "@playwright/test";
export default defineConfig({
  testDir:"./e2e",
  fullyParallel:false,
  workers:1,
  timeout:30000,
  use:{baseURL:"http://127.0.0.1:18741",browserName:"chromium",headless:true,viewport:{width:1440,height:960},colorScheme:"dark",reducedMotion:"reduce"},
  webServer:[
    {command:"../.venv/bin/python -m uvicorn gc_store.api:app --app-dir ../src --host 127.0.0.1 --port 18740",url:"http://127.0.0.1:18740/readyz",reuseExistingServer:false,timeout:30000},
    {command:"npm run dev -- --port 18741 --strictPort",url:"http://127.0.0.1:18741",reuseExistingServer:false,timeout:30000}
  ]
});
