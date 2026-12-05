// SPDX-License-Identifier: AGPL-3.0-or-later
export const categories = ["productivity", "personalization", "system"] as const;
export const platforms = ["android", "linux", "web"] as const;
export const maturities = ["planned", "source-preview", "historical-release-record"] as const;
const licenses = ["AGPL-3.0", "Apache-2.0", "MIT", "GPL-3.0"] as const;
export type Category = typeof categories[number];
export type Platform = typeof platforms[number];
export type Maturity = typeof maturities[number];
export type Product = {
  id: string; title: string; summary: string; category: Category;
  platforms: Platform[]; maturity: Maturity; license: typeof licenses[number];
  publisher: "GoreeCloud"; distribution: "not-admitted";
  installation_enabled: false; source_url: string;
};
export type Page = { items: Product[]; total: number; limit: number; offset: number };
export type Filters = { q: string; category: Category | ""; platform: Platform | ""; offset: number };
export const pageSize = 12;

function object(value: unknown): Record<string, unknown> {
  if (typeof value !== "object" || value === null || Array.isArray(value)) throw Error("Invalid catalog response");
  return value as Record<string, unknown>;
}
function inList<T extends string>(v: unknown, values: readonly T[]): v is T {
  return typeof v === "string" && values.includes(v as T);
}
function str(v: unknown, max: number): v is string {
  return typeof v === "string" && v.trim().length > 0 && v.length <= max;
}
function exactKeys(o: Record<string, unknown>, keys: string[]): boolean {
  return Object.keys(o).length === keys.length && keys.every(k => Object.hasOwn(o,k));
}
export function sourceLink(id: string): string {
  if (!/^[a-z][a-z0-9]*(?:-[a-z0-9]+)*$/.test(id) || id.length > 64) throw Error("Invalid product ID");
  return "https://github.com/GoreeCloud/" + id;
}
export function parseProduct(value: unknown): Product {
  const p = object(value);
  if (!exactKeys(p, ["id","title","summary","category","platforms","maturity","license","publisher","distribution","installation_enabled","source_url"])
      || !str(p.id,64) || !str(p.title,80) || !str(p.summary,320)
      || !inList(p.category,categories) || !inList(p.maturity,maturities) || !inList(p.license,licenses)
      || !Array.isArray(p.platforms) || p.platforms.length < 1 || p.platforms.length > 3
      || !p.platforms.every(v => inList(v,platforms)) || new Set(p.platforms).size !== p.platforms.length
      || p.publisher !== "GoreeCloud" || p.distribution !== "not-admitted" || p.installation_enabled !== false
      || p.source_url !== sourceLink(p.id)) throw Error("Invalid catalog product");
  return p as Product;
}
function whole(n: unknown, min: number, max: number): n is number {
  return typeof n === "number" && Number.isSafeInteger(n) && n >= min && n <= max;
}
export function parsePage(value: unknown): Page {
  const p = object(value);
  if (!exactKeys(p, ["items","total","limit","offset"]) || !Array.isArray(p.items)
      || !whole(p.total,0,1000) || !whole(p.limit,1,100) || !whole(p.offset,0,1000)
      || p.items.length !== Math.max(0,Math.min(p.limit,p.total-p.offset))) throw Error("Invalid catalog page");
  const items = p.items.map(parseProduct);
  if (new Set(items.map(v=>v.id)).size !== items.length) throw Error("Duplicate catalog product");
  return {items,total:p.total,limit:p.limit,offset:p.offset};
}
export function catalogPath(filters: Filters): string {
  const params = new URLSearchParams({ limit: String(pageSize), offset: String(filters.offset) });
  if (filters.q.trim()) params.set("q",filters.q.trim());
  if (filters.category) params.set("category",filters.category);
  if (filters.platform) params.set("platform",filters.platform);
  return "/api/v1/products?" + params.toString();
}
