// SPDX-License-Identifier: AGPL-3.0-or-later
import {test} from "node:test";
import assert from "node:assert/strict";
import {assessmentKinds,parseAssessments} from "../src/assessments.ts";
const id="12345678-1234-1234-1234-123456789abc";
const report={submission_id:id,assessments:assessmentKinds.map(kind=>({kind,state:"missing"})),distribution:"not-admitted",installation_enabled:false};
test("accepts exact signed-development assessment states",()=>{
 assert.deepEqual(parseAssessments(report,id),report);
 const assessments=report.assessments.map((a,i)=>({...a,state:i===0?"signed-development-pass":i===1?"signed-development-fail":i===2?"revoked":"unverified"}));
 assert.deepEqual(parseAssessments({...report,assessments},id).assessments,assessments);
});
test("rejects incomplete or admitted assessment results",()=>{
 for(const patch of [{distribution:"admitted"},{installation_enabled:true},{submission_id:"other"},{assessments:[]},{assessments:report.assessments.map(a=>({...a,state:"production-approved"}))},{assessments:[...report.assessments].reverse()}])assert.throws(()=>parseAssessments({...report,...patch},id));
});
