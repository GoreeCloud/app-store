// SPDX-License-Identifier: AGPL-3.0-or-later
import {test} from "node:test";
import assert from "node:assert/strict";
import {parsePolicyReport} from "../src/release-policy.ts";
import {pending} from "../src/trust-report.ts";
const id="12345678-1234-1234-1234-123456789abc";
const report={submission_id:id,evidence_state:"current",status:"blocked",distribution:"not-admitted",installation_enabled:false,blockers:[...pending]};
test("accepts blocked policy and explicit revocation",()=>{
 assert.deepEqual(parsePolicyReport(report,id),report);
 assert.equal(parsePolicyReport({...report,evidence_state:"revoked",blockers:["revoked","current-development-evidence",...pending]},id).evidence_state,"revoked");
});
test("rejects admission, missing gates and inconsistent state",()=>{
 for(const patch of [{status:"approved"},{distribution:"admitted"},{installation_enabled:true},{blockers:[]},{evidence_state:"stale"},{submission_id:"other"}])assert.throws(()=>parsePolicyReport({...report,...patch},id));
});
