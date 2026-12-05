// SPDX-License-Identifier: AGPL-3.0-or-later
import {test, expect} from "@playwright/test";

test("live catalog, search, filters, source details and keyboard focus", async({page})=>{
  const external:string[]=[];
  page.on("request",r=>{if(!r.url().startsWith("http://127.0.0.1:18741/"))external.push(r.url())});
  await page.goto("/");
  await expect(page.getByText("4 products",{exact:true})).toBeVisible();
  await expect(page.getByRole("article")).toHaveCount(4);
  await page.screenshot({path:"test-results/desktop.png",fullPage:true,animations:"disabled"});
  await page.getByRole("searchbox",{name:"Search products"}).fill("launcher");
  await expect(page.getByText("1 product",{exact:true})).toBeVisible();
  const details=page.getByRole("button",{name:"View Launcher details"});
  await details.focus();
  await page.keyboard.press("Enter");
  await expect(page.getByRole("heading",{name:"Launcher",exact:true})).toHaveCount(2);
  await expect(page.locator(".details")).toBeFocused();
  await expect(page.getByText("No artifact admitted",{exact:true})).toBeVisible();
  await expect(page.getByRole("link",{name:"Open official source"})).toHaveAttribute("href","https://github.com/GoreeCloud/launcher");
  await page.getByRole("button",{name:"Close details"}).click();
  await expect(details).toBeFocused();
  await page.getByRole("combobox",{name:"Platform",exact:true}).selectOption("linux");
  await expect(page.getByRole("heading",{name:"No matching products"})).toBeVisible();
  await page.getByRole("button",{name:"Clear filters"}).click();
  await expect(page.getByRole("article")).toHaveCount(4);
  await page.getByRole("button",{name:"Productivity",exact:true}).click();
  await expect(page.getByRole("article")).toHaveCount(2);
  expect(external).toEqual([]);
});

test("mobile layout, navigation and details have no horizontal overflow",async({page})=>{
  await page.setViewportSize({width:390,height:844});
  await page.goto("/");
  await expect(page.getByRole("article")).toHaveCount(4);
  await expect(page.getByRole("navigation")).toBeVisible();
  await page.screenshot({path:"test-results/mobile.png",fullPage:true,animations:"disabled"});
  expect(await page.evaluate(()=>document.documentElement.scrollWidth <= innerWidth)).toBe(true);
  await page.getByRole("button",{name:"Personalization",exact:true}).click();
  await expect(page.getByRole("article")).toHaveCount(1);
  await page.getByRole("button",{name:"View Launcher details"}).click();
  await expect(page.getByText("No artifact admitted",{exact:true})).toBeVisible();
  expect(await page.evaluate(()=>document.documentElement.scrollWidth <= innerWidth)).toBe(true);
});

test("service failure, retry and untrusted response fail closed",async({page})=>{
  await page.route("**/api/v1/products?*",r=>r.fulfill({status:503,body:"unavailable"}));
  await page.goto("/");
  await expect(page.getByRole("alert")).toContainText("Couldn't load the catalog");
  await expect(page.getByRole("article")).toHaveCount(0);
  await page.unroute("**/api/v1/products?*");
  await page.getByRole("button",{name:"Retry"}).click();
  await expect(page.getByRole("article")).toHaveCount(4);
  await page.route("**/api/v1/products?*",r=>r.fulfill({status:200,json:{items:[{id:"launcher",publisher:"Other"}],total:1,limit:12,offset:0}}));
  await page.getByRole("searchbox").fill("launcher");
  await expect(page.getByRole("alert")).toBeVisible();
  await expect(page.getByRole("article")).toHaveCount(0);
});
