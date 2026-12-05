// SPDX-License-Identifier: AGPL-3.0-or-later
import {test,expect} from "@playwright/test";
const id="12345678-1234-1234-1234-123456789abc";
const credential="x".repeat(43);
test("read-only publisher preview clears credential and renders safe receipts",async({page})=>{
 await page.setViewportSize({width:390,height:844});
 await page.route("**/api/v1/publisher/submissions/*/quarantine",async route=>{
  expect(route.request().headers()["authorization"]).toBe("Bearer "+credential);
  await route.fulfill({json:{submission_id:id,receipts:[{kind:"artifact",sha256:"a".repeat(64),size:20}],review:null,status:"awaiting-evidence",distribution:"not-admitted",installation_enabled:false}});
 });
 await page.goto("/publisher.html");
 await page.getByLabel("Submission UUID").fill(id);
 await page.getByLabel("Local read credential").fill(credential);
 await page.getByRole("button",{name:"Inspect submission"}).click();
 await expect(page.getByRole("heading",{name:"Awaiting evidence"})).toBeVisible();
 await expect(page.getByLabel("Local read credential")).toHaveValue("");
 await expect(page.getByText("Not admitted",{exact:true})).toBeVisible();
 expect(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth)).toBe(true);
 expect(await page.evaluate(()=>({local:localStorage.length,session:sessionStorage.length}))).toEqual({local:0,session:0});
 await page.getByRole("button",{name:"Clear",exact:true}).click();
 await expect(page.getByRole("heading",{name:"Awaiting evidence"})).toHaveCount(0);
 await expect(page.getByLabel("Submission UUID")).toHaveValue("");
});
test("publisher preview rejects unsafe or unavailable response",async({page})=>{
 await page.route("**/api/v1/publisher/submissions/*/quarantine",r=>r.fulfill({json:{submission_id:id,receipts:[],review:null,status:"awaiting-evidence",distribution:"admitted",installation_enabled:true}}));
 await page.goto("/publisher.html");
 await page.getByLabel("Submission UUID").fill(id);
 await page.getByLabel("Local read credential").fill(credential);
 await page.getByRole("button",{name:"Inspect submission"}).click();
 await expect(page.getByRole("alert")).toBeVisible();
 await expect(page.getByLabel("Local read credential")).toHaveValue("");
 await expect(page.getByRole("heading",{name:"Awaiting evidence"})).toHaveCount(0);
});
