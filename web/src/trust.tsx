// SPDX-License-Identifier: AGPL-3.0-or-later
import React,{useEffect,useRef,useState} from "react";
import {createRoot} from "react-dom/client";
import {validId} from "./quarantine";
import {parseTrustReport,roles,pending,type TrustReport} from "./trust-report";
import {parsePolicyReport,type PolicyReport} from "./release-policy";
import {parseAssessments,type AssessmentReport} from "./assessments";
import {parseInventory,type InventoryReport} from "./inventory";
import "./styles.css";
import "./publisher.css";
import "./trust.css";
const labels:Record<typeof pending[number],string>={"platform-signature":"Native platform signature","sbom-content":"SBOM content analysis","ci-attestation":"Independent CI attestation","malware-scan":"Malware scan","license-rights":"Distribution rights","production-identity":"Production Identity","release-admission":"Release admission"};
const loopback=["127.0.0.1","localhost","[::1]"].includes(location.hostname);
function TrustCenter(){
 const [id,setId]=useState("");
 const [result,setResult]=useState<TrustReport|null>(null);
 const [policy,setPolicy]=useState<PolicyReport|null>(null);
 const [assessments,setAssessments]=useState<AssessmentReport|null>(null);
 const [inventory,setInventory]=useState<InventoryReport|null>(null);
 const [busy,setBusy]=useState(false);
 const [error,setError]=useState("");
 const input=useRef<HTMLInputElement>(null);
 const file=useRef<HTMLInputElement>(null);
 const request=useRef<AbortController|null>(null);
 useEffect(()=>{if(!result)return;const remaining=Math.max(0,Date.parse(result.expires)-Date.now());const timer=window.setTimeout(()=>{setResult(null);setError("Evidence expired. Verify again with fresh metadata.")},remaining);return()=>window.clearTimeout(timer)},[result]);
 function clear(){
  request.current?.abort();request.current=null;
  if(input.current)input.current.value="";
  if(file.current)file.current.value="";
  setBusy(false);setResult(null);setPolicy(null);setAssessments(null);setInventory(null);setError("");
 }
 async function inspectPolicy(){
  const token=input.current?.value??"";
  clear();
  if(!loopback||!validId(id)||! /^[A-Za-z0-9_-]{43,128}$/.test(token)){setError("Provide a submission UUID and local read credential.");return}
  const controller=new AbortController();request.current=controller;setBusy(true);
  try{
   const response=await fetch("/api/v1/publisher/submissions/"+id+"/trust/release-policy",{headers:{Authorization:"Bearer "+token,Accept:"application/json"},credentials:"omit",cache:"no-store",redirect:"error",signal:controller.signal});
   if(!response.ok)throw Error("Unavailable");
   const report=parsePolicyReport(await response.json(),id);
   if(!controller.signal.aborted)setPolicy(report);
  }catch{if(!controller.signal.aborted)setError("Release policy unavailable. Check the submission and local trust configuration.")}
  finally{if(!controller.signal.aborted)setBusy(false)}
 }
 async function inspectAssessments(){
  const token=input.current?.value??"";
  clear();
  if(!loopback||!validId(id)||! /^[A-Za-z0-9_-]{43,128}$/.test(token)){setError("Provide a submission UUID and local read credential.");return}
  const controller=new AbortController();request.current=controller;setBusy(true);
  try{
   const response=await fetch("/api/v1/publisher/submissions/"+id+"/assessments",{headers:{Authorization:"Bearer "+token,Accept:"application/json"},credentials:"omit",cache:"no-store",redirect:"error",signal:controller.signal});
   if(!response.ok)throw Error("Unavailable");
   const report=parseAssessments(await response.json(),id);
   if(!controller.signal.aborted)setAssessments(report);
  }catch{if(!controller.signal.aborted)setError("Signed assessments unavailable. Check scope and assessment policy configuration.")}
  finally{if(!controller.signal.aborted)setBusy(false)}
 }
 async function inspectInventory(){
  const token=input.current?.value??"";
  clear();
  if(!loopback||!validId(id)||! /^[A-Za-z0-9_-]{43,128}$/.test(token)){setError("Provide a submission UUID and local read credential.");return}
  const controller=new AbortController();request.current=controller;setBusy(true);
  try{
   const response=await fetch("/api/v1/publisher/submissions/"+id+"/inspection/sbom",{headers:{Authorization:"Bearer "+token,Accept:"application/json"},credentials:"omit",cache:"no-store",redirect:"error",signal:controller.signal});
   if(!response.ok)throw Error("Unavailable");
   const report=parseInventory(await response.json(),id);
   if(!controller.signal.aborted)setInventory(report);
  }catch{if(!controller.signal.aborted)setError("Inventory unavailable. Check independent digest review and the supported CycloneDX profile.")}
  finally{if(!controller.signal.aborted)setBusy(false)}
 }
 async function verify(event:React.FormEvent){
  event.preventDefault();
  const token=input.current?.value??"";
  const selected=file.current?.files?.[0];
  clear();
  if(!loopback||!validId(id)||! /^[A-Za-z0-9_-]{43,128}$/.test(token)||!selected||selected.size>524288||selected.size<1){setError("Provide a submission UUID, independent verifier credential and a metadata bundle of at most 512 KiB.");return}
  const controller=new AbortController();request.current=controller;setBusy(true);
  try{
   const body=await selected.text();
   if(controller.signal.aborted)return;
   const response=await fetch("/api/v1/publisher/submissions/"+id+"/trust/verify",{method:"POST",headers:{Authorization:"Bearer "+token,"Content-Type":"application/json",Accept:"application/json"},body,credentials:"omit",cache:"no-store",redirect:"error",signal:controller.signal});
   if(!response.ok)throw Error("Verification failed");
   const report=parseTrustReport(await response.json(),id);
   if(!controller.signal.aborted)setResult(report);
  }catch{if(!controller.signal.aborted)setError("Evidence could not be verified. Check scope, review status, pinned trust policy, metadata and freshness.")}
  finally{if(!controller.signal.aborted)setBusy(false)}
 }
 return <><header className="top"><a className="brand" href="/"><span className="brand-mark">GC</span><span>GoreeCloud <strong>Trust Center</strong></span></a><a className="preview-tag" href="/publisher.html">Publisher Studio</a></header>
 <main className="studio">
 <section className="studio-hero"><p className="eyebrow">SECURITY · DEVELOPMENT PREVIEW</p><h1>Trust Center</h1><p>Verify signed metadata and development provenance against an operator-pinned trust policy.</p><div className="studio-warning">Verification is not release admission. Public distribution and installation are disabled.</div></section>
 {loopback?<section className="studio-panel"><h2>Verify submission evidence</h2><p>Provide a local metadata bundle. The server uses its own pinned root and product-scoped builder keys. No keys from the bundle are independently trusted. Verification needs an expiring independent verifier credential; status lookups need a read credential.</p>
 <form className="studio-form" onSubmit={verify} autoComplete="off"><label>Submission UUID<input required value={id} maxLength={36} onChange={e=>{clear();setId(e.target.value.toLowerCase())}} spellCheck={false}/></label><label>Local credential (read or verifier)<input ref={input} type="password" autoComplete="off" required maxLength={128}/></label><label className="trust-file">Metadata bundle JSON<input ref={file} required type="file" accept=".json,application/json"/></label><div className="studio-actions"><button type="submit" className="action" disabled={busy}>{busy?"Verifying…":"Verify evidence"}</button><button type="button" className="action" disabled={busy} onClick={inspectPolicy}>Check release policy</button><button type="button" className="action" disabled={busy} onClick={inspectAssessments}>Check signed assessments</button><button type="button" className="action" disabled={busy} onClick={inspectInventory}>Inspect SBOM inventory</button><button type="button" className="action" onClick={()=>{clear();setId("")}}>Clear</button></div></form>
 <div aria-live="polite">{error&&<p role="alert" className="studio-warning">{error}</p>}</div></section>:<section className="studio-panel"><h2>Local preview unavailable</h2><p>Verification is restricted to a loopback development browser origin.</p></section>}
 {result&&<section className="studio-panel" aria-labelledby="trust-result"><div className="studio-result"><div><p className="eyebrow">EVIDENCE REPORT</p><h2 id="trust-result">Development evidence verified</h2></div><span className="status">Not admitted</span></div><p>Builder: <strong>{result.builder}</strong></p><p>Manifest SHA-256</p><p className="studio-digest">{result.manifest_sha256}</p><p>Earliest metadata expiry: {new Date(result.expires).toLocaleString()}</p>
 <div className="trust-roles">{roles.map(role=><article className="receipt" key={role}><h3>{role}</h3><p>Version {result.metadata_versions[role]}</p><span className="status">Signature checked</span></article>)}</div>
 <h3>Required gates still unverified</h3><ul className="trust-pending">{pending.map(p=><li key={p}><span>{labels[p]}</span><span className="status">Unverified</span></li>)}</ul>
 <p className="studio-warning">No download, installation, publication or release authorization is granted.</p></section>}
 {policy&&<section className="studio-panel" aria-labelledby="policy-result"><div className="studio-result"><div><p className="eyebrow">RELEASE POLICY · POINT-IN-TIME CHECK</p><h2 id="policy-result">Release blocked</h2></div><span className="status">Not admitted</span></div><p>Development evidence: <strong>{policy.evidence_state}</strong></p><p>Outstanding requirements</p><ul className="trust-pending">{policy.blockers.map(b=><li key={b}><span>{b==="revoked"?"Revoked evidence":b==="current-development-evidence"?"Current development evidence":labels[b as keyof typeof labels]}</span><span className="status">Blocked</span></li>)}</ul><p className="studio-warning">This is a point-in-time policy evaluation, not an approval or an installation authorization. Recheck for current status.</p></section>}
 {assessments&&<section className="studio-panel" aria-labelledby="assessment-result"><div className="studio-result"><div><p className="eyebrow">INDEPENDENT CLAIMS · POINT-IN-TIME CHECK</p><h2 id="assessment-result">Signed development assessments</h2></div><span className="status">Not admitted</span></div><p>These statements are signed claims by scoped development authorities, not verified execution of CI, scanners, license audits or native signature tools.</p><ul className="trust-pending">{assessments.assessments.map(a=><li key={a.kind}><span>{labels[a.kind]}</span><span className="status">{a.state==="signed-development-pass"?"Signed pass claim":a.state==="signed-development-fail"?"Signed fail claim":a.state==="revoked"?"Revoked":a.state==="missing"?"Missing":"Unverified"}</span></li>)}</ul><p className="studio-warning">All production release gates remain blocked.</p></section>}
 {inventory&&<section className="studio-panel" aria-labelledby="inventory-result"><div className="studio-result"><div><p className="eyebrow">QUARANTINED BYTES · RESTRICTED CYCLONEDX PROFILE</p><h2 id="inventory-result">SBOM inventory inspected</h2></div><span className="status">Not admitted</span></div><div className="trust-roles">{[["Components",inventory.component_count],["Dependency edges",inventory.dependency_edges],["Missing package URL",inventory.components_missing_purl],["Missing license",inventory.components_missing_license]].map(([label,value])=><article className="receipt" key={label}><h3>{label}</h3><p>{value}</p></article>)}</div><p>Distinct license declarations: {inventory.distinct_license_declarations}</p><p>SBOM SHA-256</p><p className="studio-digest">{inventory.sbom_sha256}</p><p className="studio-warning">Actual inventory structure and artifact binding inspected. Completeness, license rights, vulnerabilities, malware and release admission remain unverified.</p></section>}
 <footer>Local development verification · No telemetry · No release admission</footer>
 </main></>
}
createRoot(document.getElementById("root")!).render(<TrustCenter/>);
