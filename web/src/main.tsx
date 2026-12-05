// SPDX-License-Identifier: AGPL-3.0-or-later
import React, { useEffect, useRef, useState } from "react";
import { createRoot } from "react-dom/client";
import { catalogPath, parsePage, sourceLink, pageSize, type Page, type Product, type Filters, type Category, type Platform } from "./catalog";
import "./styles.css";

const label = {planned:"Planned", "source-preview":"Source preview", "historical-release-record":"Prior release record"};
const platformLabels = {android:"Android", linux:"Linux", web:"Web"};
const categoryLabels = {productivity:"Productivity", personalization:"Personalization", system:"System & utilities"};
const initialFilters: Filters = {q:"",category:"",platform:"",offset:0};

function Glyph({ name }: {name: string}) {
  const paths: Record<string,string> = {
    store:"M4 8h16l-1 12H5L4 8Zm4 0V6a4 4 0 0 1 8 0v2m-4 3v6m-3-3 3 3 3-3",
    search:"m20 20-4-4m2-5a7 7 0 1 1-14 0 7 7 0 0 1 14 0",
    boards:"M4 4h7v7H4zm9 0h7v4h-7zm0 6h7v10h-7zM4 13h7v7H4z",
    launcher:"M4 4h6v6H4zm10 0h6v6h-6zM4 14h6v6H4zm10 0h6v6h-6z",
    notebook:"M6 3h13v18H6a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2zm2 0v18m3-13h5m-5 4h5",
    shield:"m12 3 8 3v6c0 4-4 7-8 9-4-2-8-5-8-9V6l8-3zm-3 9 2 2 4-4",
    arrow:"M8 16 16 8M8 8h8v8",
    grid:"M4 4h7v7H4zm9 0h7v7h-7zM4 13h7v7H4zm9 0h7v7h-7z",
    compass:"M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18zm3 6-2 4-4 2 2-4 4-2z"
  };
  return <svg aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.65" strokeLinecap="round" strokeLinejoin="round"><path d={paths[name] || paths.store}/></svg>;
}

function ProductIcon({ product }: {product:Product}) {
  return <span className={"product-icon product-"+product.id}><Glyph name={product.id}/></span>;
}

function App() {
  const [filters,setFilters] = useState<Filters>(initialFilters);
  const [page,setPage] = useState<Page|null>(null);
  const [state,setState] = useState<"loading"|"ready"|"error">("loading");
  const [selected,setSelected] = useState<Product|null>(null);
  const [retry,setRetry] = useState(0);
  const detail = useRef<HTMLElement|null>(null);
  const lastButton = useRef<HTMLButtonElement|null>(null);

  useEffect(()=>{
    const controller = new AbortController();
    setState("loading");
    setPage(null);
    const timer = window.setTimeout(async ()=>{
      try {
        const response = await fetch(catalogPath(filters),{signal:controller.signal,credentials:"same-origin",headers:{Accept:"application/json"},cache:"no-store"});
        if (!response.ok) throw Error("Catalog unavailable");
        const result = parsePage(await response.json());
        if (!controller.signal.aborted) { setPage(result); setState("ready"); }
      } catch {
        if (!controller.signal.aborted) { setPage(null); setSelected(null); setState("error"); }
      }
    }, 180);
    return ()=>{window.clearTimeout(timer);controller.abort();};
  },[filters,retry]);

  useEffect(()=>{if(selected) detail.current?.focus();},[selected]);

  function update(next: Partial<Filters>) {
    setSelected(null);
    setFilters(prev=>({...prev,offset:0,...next}));
  }
  function closeDetail(){
    setSelected(null);
    lastButton.current?.focus();
  }

  return <>
    <a className="skip" href="#main">Skip to catalog</a>
    <header className="top">
      <a className="brand" href="#main" aria-label="GoreeCloud App Store"><span className="brand-mark"><Glyph name="store"/></span><span>GoreeCloud <strong>App Store</strong></span></a>
      <span className="preview-tag"><span className="dot"/> Development preview</span>
    </header>
    <div className="shell">
      <aside className="rail" aria-label="Catalog navigation">
        <div className="rail-heading">DISCOVER</div>
        <nav>
          <button aria-current={!filters.category?"page":undefined} onClick={()=>update({category:"",platform:"",q:""})}><Glyph name="compass"/> Explore</button>
          {Object.entries(categoryLabels).map(([key,value])=><button key={key} aria-current={filters.category===key?"page":undefined} onClick={()=>update({category:key as Category})}><Glyph name={key==="personalization"?"launcher":key==="productivity"?"notebook":"grid"}/>{value}</button>)}
        </nav>
        <div className="rail-note"><Glyph name="shield"/><strong>Official products only</strong><span>Downloads, installs and publishing are not enabled in this preview.</span></div>
      </aside>
      <main id="main">
        <section className="hero" aria-labelledby="welcome">
          <div className="hero-copy"><p className="eyebrow">THE GOREECLOUD ECOSYSTEM</p><h1 id="welcome">Your apps.<br/>One home.</h1><p>Explore official applications and services, with clear source and distribution status.</p></div>
          <div className="hero-art" aria-hidden="true"><div className="orbit orbit-one"/><div className="orbit orbit-two"/><div className="hero-mark"><Glyph name="store"/></div><span className="spark one"/><span className="spark two"/></div>
        </section>
        <section className="catalog" aria-labelledby="catalog-title">
          <div className="catalog-header"><div><p className="eyebrow">FIRST-PARTY CATALOG</p><h2 id="catalog-title">Explore products</h2></div><span className="catalog-note">Source listings · No downloads</span></div>
          <div className="filters">
            <label className="search"><Glyph name="search"/><span className="sr-only">Search products</span><input type="search" placeholder="Search GoreeCloud" maxLength={120} value={filters.q} onChange={e=>update({q:e.target.value})}/></label>
            <label className="select-label" htmlFor="category-filter"><span>Category</span><select id="category-filter" aria-label="Category" value={filters.category} onChange={e=>update({category:e.target.value as Category|""})}><option value="">All categories</option>{Object.entries(categoryLabels).map(([key,value])=><option key={key} value={key}>{value}</option>)}</select></label>
            <label className="select-label" htmlFor="platform-filter"><span>Platform</span><select id="platform-filter" aria-label="Platform" value={filters.platform} onChange={e=>update({platform:e.target.value as Platform|""})}><option value="">All targets</option>{Object.entries(platformLabels).map(([key,value])=><option key={key} value={key}>{value}</option>)}</select></label>
          </div>
          <div aria-live="polite" className="result-status">{state==="loading"?"Loading catalog…":state==="ready"&&page?String(page.total)+" "+(page.total===1?"product":"products"):"Catalog unavailable"}</div>
          {state==="loading"&&<div className="skeleton-grid" aria-hidden="true">{[1,2,3,4].map(n=><div className="skeleton" key={n}/>)}</div>}
          {state==="error"&&<div className="empty" role="alert"><h3>Couldn't load the catalog</h3><p>Check the local service connection and try again.</p><button className="action" onClick={()=>setRetry(n=>n+1)}>Retry</button></div>}
          {state==="ready"&&page&&page.items.length===0&&<div className="empty"><h3>No matching products</h3><p>Try another search or clear your filters.</p><button className="action" onClick={()=>update(initialFilters)}>Clear filters</button></div>}
          {state==="ready"&&page&&page.items.length>0&&<div className="product-grid">{page.items.map(product=><article className="product" key={product.id}><div className="product-top"><ProductIcon product={product}/><span className="status">{label[product.maturity]}</span></div><h3>{product.title}</h3><p>{product.summary}</p><div className="platforms">{product.platforms.map(p=><span key={p}>{platformLabels[p]}</span>)}</div><div className="product-footer"><span>{product.license}</span><button className="action" aria-label={"View "+product.title+" details"} onClick={e=>{lastButton.current=e.currentTarget;setSelected(product);}}>View details</button></div></article>)}</div>}
          {page&&page.total>pageSize&&<div className="pagination"><button className="action" disabled={filters.offset===0} onClick={()=>update({offset:Math.max(0,filters.offset-pageSize)})}>Previous</button><span>{page.offset+1}–{Math.min(page.offset+page.limit,page.total)} of {page.total}</span><button className="action" disabled={page.offset+page.limit>=page.total} onClick={()=>update({offset:filters.offset+pageSize})}>Next</button></div>}
          {selected&&<section className="details" tabIndex={-1} ref={detail} aria-labelledby="detail-title"><div className="detail-heading"><ProductIcon product={selected}/><div><p className="eyebrow">GOREECLOUD · FIRST-PARTY</p><h2 id="detail-title">{selected.title}</h2></div><button className="action close" onClick={closeDetail}>Close details</button></div><p>{selected.summary}</p><dl><div><dt>Project status</dt><dd>{label[selected.maturity]}</dd></div><div><dt>Intended targets</dt><dd>{selected.platforms.map(p=>platformLabels[p]).join(", ")}</dd></div><div><dt>Repository license</dt><dd>{selected.license}</dd></div><div><dt>Distribution</dt><dd>No artifact admitted</dd></div></dl><p className="notice"><Glyph name="shield"/> Target platforms are not verified installation compatibility. No signed package is available through this store.</p><a className="source" href={sourceLink(selected.id)} target="_blank" rel="noopener noreferrer">Open official source <Glyph name="arrow"/></a></section>}
        </section>
        <footer>GoreeCloud App Store · Open-source development preview · No tracking or installation services</footer>
      </main>
    </div>
  </>;
}

createRoot(document.getElementById("root")!).render(<React.StrictMode><App/></React.StrictMode>);
