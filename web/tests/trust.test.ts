// SPDX-License-Identifier: AGPL-3.0-or-later
import {test} from "node:test";
import assert from "node:assert/strict";
import {parseTrustReport,pending} from "../src/trust-report.ts";
const id="12345678-1234-1234-1234-123456789abc";
const valid={submission_id:id,manifest_sha256:"a".repeat(64),builder:"builder-one",metadata_versions:{root:1,timestamp:5,snapshot:4,targets:3},expires:"2099-01-01T00:00:00+00:00",status:"development-evidence-verified",distribution:"not-admitted",installation_enabled:false,unverified:[...pending]};
test("accepts bounded non-admitted report",()=>assert.deepEqual(parseTrustReport(valid,id),valid));
test("rejects unsafe, expired, incomplete and cross-submission reports",()=>{for(const patch of [{distribution:"admitted"},{installation_enabled:true},{unverified:[]},{expires:"2000-01-01T00:00:00Z"},{submission_id:"wrong"},{metadata_versions:{root:1}},{metadata_versions:{...valid.metadata_versions,targets:0}},{download_url:"https://example.test"}])assert.throws(()=>parseTrustReport({...valid,...patch},id))});
