// SPDX-License-Identifier: AGPL-3.0-or-later
import {test} from "node:test";
import assert from "node:assert/strict";
import {parseInspection} from "../src/quarantine.ts";
const id="12345678-1234-1234-1234-123456789abc";
const base={submission_id:id,receipts:[],review:null,status:"awaiting-evidence",distribution:"not-admitted",installation_enabled:false};
test("accepts only consistent non-admitted receipt response",()=>{assert.deepEqual(parseInspection(base,id),base);for(const patch of [{distribution:"admitted"},{installation_enabled:true},{status:"digest-reviewed"},{submission_id:"wrong"},{download_url:"https://example.test"},{receipts:[{kind:"artifact",sha256:"a".repeat(64),size:0}]}])assert.throws(()=>parseInspection({...base,...patch},id))});
test("rejects duplicate or incomplete review evidence",()=>{const receipt={kind:"artifact",sha256:"a".repeat(64),size:3};assert.throws(()=>parseInspection({...base,receipts:[receipt,receipt]},id));assert.throws(()=>parseInspection({...base,review:{decision:"reviewed",reason:"digest-evidence-reviewed"},status:"digest-reviewed",receipts:[receipt]},id));const receipts=["artifact","sbom","provenance"].map(kind=>({...receipt,kind}));assert.equal(parseInspection({...base,receipts,review:{decision:"reviewed",reason:"digest-evidence-reviewed"},status:"digest-reviewed"},id).receipts.length,3)});
