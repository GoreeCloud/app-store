// SPDX-License-Identifier: AGPL-3.0-or-later
import {test,expect} from "@playwright/test";
import {pending} from "../src/trust-report";
const id="12345678-1234-1234-1234-123456789abc";
const credential="x".repeat(43);
const report={submission_id:id,manifest_sha256:"a".repeat(64),builder:"builder-one",metadata_versions:{root:1,timestamp:5,snapshot:4,targets:3},expires:new Date(Date.now()+3600000).toISOString(),status:"development-evidence-verified",distribution:"not-admitted",installation_enabled:false,unverified:[...pending]};
async function fill(page:import("@playwright/test").Page){
 await page.getByLabel("Submission UUID").fill(id);
 await page.getByLabel("Local credential (read or verifier)").fill(credential);
 await page.getByLabel("Metadata bundle JSON").setInputFiles({name:"fixture.json",mimeType:"application/json",buffer:Buffer.from("{}")});
 await page.getByRole("button",{name:"Verify evidence"}).click();
}
test("trust preview verifies only through server and clears credentials",async({page})=>{
 await page.setViewportSize({width:390,height:844});
 await page.route("**/api/v1/publisher/submissions/*/trust/verify",async route=>{
  expect(route.request().method()).toBe("POST");expect(route.request().headers()["authorization"]).toBe("Bearer "+credential);
  await route.fulfill({json:report});
 });
 await page.goto("/trust.html");await fill(page);
 await expect(page.getByRole("heading",{name:"Development evidence verified"})).toBeVisible();
 await expect(page.getByText("Not admitted",{exact:true})).toBeVisible();
 await expect(page.getByText("Unverified",{exact:true})).toHaveCount(7);
 await expect(page.getByLabel("Local credential (read or verifier)")).toHaveValue("");
 expect(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth)).toBe(true);
 expect(await page.evaluate(()=>localStorage.length+sessionStorage.length)).toBe(0);
 await page.getByRole("button",{name:"Clear",exact:true}).click();
 await expect(page.getByRole("heading",{name:"Development evidence verified"})).toHaveCount(0);
});
test("trust preview refuses an unsafe admitted response",async({page})=>{
 await page.route("**/api/v1/publisher/submissions/*/trust/verify",r=>r.fulfill({json:{...report,distribution:"admitted",installation_enabled:true}}));
 await page.goto("/trust.html");await fill(page);
 await expect(page.getByRole("alert")).toBeVisible();
 await expect(page.getByRole("heading",{name:"Development evidence verified"})).toHaveCount(0);
});

test("release policy reports revoked evidence and never admits",async({page})=>{
 await page.route("**/api/v1/publisher/submissions/*/trust/release-policy",async route=>{
  expect(route.request().headers()["authorization"]).toBe("Bearer "+credential);
  await route.fulfill({json:{submission_id:id,evidence_state:"revoked",status:"blocked",distribution:"not-admitted",installation_enabled:false,blockers:["revoked","current-development-evidence",...pending]}});
 });
 await page.goto("/trust.html");
 await page.getByLabel("Submission UUID").fill(id);
 await page.getByLabel("Local credential (read or verifier)").fill(credential);
 await page.getByRole("button",{name:"Check release policy"}).click();
 await expect(page.getByRole("heading",{name:"Release blocked"})).toBeVisible();
 await expect(page.getByText("Revoked evidence",{exact:true})).toBeVisible();
 await expect(page.getByLabel("Local credential (read or verifier)")).toHaveValue("");
});

test("assessment lookup distinguishes signed claims from release clearance",async({page})=>{
 await page.setViewportSize({width:390,height:844});
 await page.route("**/api/v1/publisher/submissions/*/assessments",async route=>{
  expect(route.request().headers()["authorization"]).toBe("Bearer "+credential);
  await route.fulfill({json:{submission_id:id,assessments:["ci-attestation","sbom-content","malware-scan","license-rights","platform-signature"].map((kind,i)=>({kind,state:i===0?"signed-development-pass":i===1?"signed-development-fail":i===2?"revoked":"missing"})),distribution:"not-admitted",installation_enabled:false}});
 });
 await page.goto("/trust.html");
 await page.getByLabel("Submission UUID").fill(id);
 await page.getByLabel("Local credential (read or verifier)").fill(credential);
 await page.getByRole("button",{name:"Check signed assessments"}).click();
 await expect(page.getByRole("heading",{name:"Signed development assessments"})).toBeVisible();
 await expect(page.getByText("Signed pass claim",{exact:true})).toBeVisible();
 await expect(page.getByText("Signed fail claim",{exact:true})).toBeVisible();
 await expect(page.getByText("Revoked",{exact:true})).toBeVisible();
 await expect(page.getByLabel("Local credential (read or verifier)")).toHaveValue("");
 expect(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth)).toBe(true);
});

test("inventory lookup renders bounded counts without release clearance",async({page})=>{
 await page.setViewportSize({width:390,height:844});
 await page.route("**/api/v1/publisher/submissions/*/inspection/sbom",async route=>{
  expect(route.request().headers()["authorization"]).toBe("Bearer "+credential);
  await route.fulfill({json:{submission_id:id,profile:"cyclonedx-1.6-flat-inventory-v1",manifest_sha256:"a".repeat(64),sbom_sha256:"b".repeat(64),artifact_sha256:"c".repeat(64),component_count:2,dependency_edges:2,components_missing_purl:1,components_missing_license:1,distinct_license_declarations:1,state:"inventory-inspected",distribution:"not-admitted",installation_enabled:false,unverified:["inventory-completeness","license-rights","vulnerabilities","malware","release-admission"]}});
 });
 await page.goto("/trust.html");
 await page.getByLabel("Submission UUID").fill(id);
 await page.getByLabel("Local credential (read or verifier)").fill(credential);
 await page.getByRole("button",{name:"Inspect SBOM inventory"}).click();
 await expect(page.getByRole("heading",{name:"SBOM inventory inspected"})).toBeVisible();
 await expect(page.getByText("Not admitted",{exact:true})).toBeVisible();
 await expect(page.getByLabel("Local credential (read or verifier)")).toHaveValue("");
 expect(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth)).toBe(true);
});
