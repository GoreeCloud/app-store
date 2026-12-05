// SPDX-License-Identifier: AGPL-3.0-or-later
import React,{useRef,useState} from "react";
import {createRoot} from "react-dom/client";
import {kinds,validId,parseInspection,type Inspection} from "./quarantine";
import "./styles.css";
import "./publisher.css";
const labels={artifact:"Artifact",sbom:"SBOM",provenance:"Provenance"};
const statusText={"awaiting-evidence":"Awaiting evidence","digest-matched":"Digest match recorded","digest-reviewed":"Independent digest review recorded",rejected:"Rejected"};
const loopback=location.hostname==="127.0.0.1"||location.hostname==="localhost"||location.hostname==="[::1]";
function Studio(){
 const token=useRef<HTMLInputElement>(null);
 const request=useRef<AbortController|null>(null);
 const [id,setId]=useState("");
 const [result,setResult]=useState<Inspection|null>(null);
 const [busy,setBusy]=useState(false);
 const [message,setMessage]=useState("");
 function reset(){
   request.current?.abort();request.current=null;setBusy(false);setResult(null);setMessage("");
   if(token.current)token.current.value="";
 }
 async function lookup(e:React.FormEvent){
   e.preventDefault();
   const credential=token.current?.value??"";
   reset();
   if(!loopback||!validId(id)||!/^[A-Za-z0-9_-]{43,128}$/.test(credential)){setMessage("Enter a valid submission UUID and local development credential.");return}
   const controller=new AbortController();request.current=controller;setBusy(true);
   try{
     const response=await fetch("/api/v1/publisher/submissions/"+id+"/quarantine",{
       headers:{Authorization:"Bearer "+credential,Accept:"application/json"},credentials:"omit",cache:"no-store",redirect:"error",signal:controller.signal
     });
     if(!response.ok)throw Error("Unavailable");
     const data=parseInspection(await response.json(),id);
     if(!controller.signal.aborted)setResult(data);
   }catch{
     if(!controller.signal.aborted)setMessage("Inspection unavailable. Check the local publisher configuration, scope and submission ID.");
   }finally{
     if(!controller.signal.aborted)setBusy(false);
   }
 }
 return <><header className="top"><a className="brand" href="/"><span className="brand-mark">GC</span><span>GoreeCloud <strong>Publisher Studio</strong></span></a><span className="preview-tag"><span className="dot"/> Local development</span></header>
 <main className="studio">
   <section className="studio-hero"><p className="eyebrow">RELEASE OPERATIONS · DEVELOPMENT PREVIEW</p><h1>Artifact custody</h1><p>Inspect evidence receipts and independent digest review for a single staged submission.</p><div className="studio-warning">No signature or provenance trust established. Public distribution and installation are disabled.</div></section>
   {!loopback?<section className="studio-panel"><h2>Local preview unavailable</h2><p>Publisher inspection is restricted to a local development browser origin.</p></section>:<section className="studio-panel"><h2>Inspect a submission</h2><p>Use an explicitly configured read-scoped local development credential. Credentials are cleared after each request and are not saved.</p>
   <form className="studio-form" onSubmit={lookup} autoComplete="off"><label>Submission UUID<input required value={id} onChange={e=>{reset();setId(e.target.value.toLowerCase())}} maxLength={36} placeholder="Submission UUID" spellCheck={false}/></label><label>Local read credential<input ref={token} type="password" required maxLength={128} autoComplete="off" spellCheck={false}/></label><div className="studio-actions"><button className="action" type="submit" disabled={busy}>{busy?"Inspecting…":"Inspect submission"}</button><button className="action" type="button" onClick={()=>{reset();setId("")}}>Clear</button></div></form>
   <div aria-live="polite">{message&&<p role="alert" className="studio-warning">{message}</p>}</div>
   </section>}
   {result&&<section className="studio-panel" aria-labelledby="receipt-title"><div className="studio-result"><div><p className="eyebrow">SUBMISSION RECEIPTS</p><h2 id="receipt-title">{statusText[result.status]}</h2></div><span className="status">Not admitted</span></div><p className="studio-id">{result.submission_id}</p>
   <div className="receipt-grid">{kinds.map(kind=>{const receipt=result.receipts.find(r=>r.kind===kind);return <article className="receipt" key={kind}><h3>{labels[kind]}</h3><span className="status">{receipt?"Digest matched":"Missing"}</span>{receipt&&<><p>{receipt.size.toLocaleString()} bytes</p><p className="studio-digest">{receipt.sha256}</p></>}</article>})}</div>
   <h3>Review</h3><p>{result.review?result.review.decision==="reviewed"?"Independent digest review recorded. This is not release approval.":"Rejected: "+result.review.reason:"No independent review recorded."}</p><p className="studio-warning">No package download, publication or installation is available from this interface.</p></section>}
   <footer><a href="/trust.html">Trust Center</a> · GoreeCloud Publisher Studio · Read-only local inspection · No telemetry</footer>
 </main></>
}
createRoot(document.getElementById("root")!).render(<Studio/>);
