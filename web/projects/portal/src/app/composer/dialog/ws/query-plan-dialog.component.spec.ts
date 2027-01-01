/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
// Redmine 85960: the Query Plan dialog, modern look (criteria 1-7) and classic (C1)
import { provideHttpClient } from "@angular/common/http";
import { provideHttpClientTesting } from "@angular/common/http/testing";
import { TestBed } from "@angular/core/testing";
import { QueryNode } from "../../data/ws/query-node";
import { formatSql } from "./query-plan-sql";
import { QueryPlanDialog } from "./query-plan-dialog.component";

const SQL = "select SA.PRODUCTS.PRICE as Price, SA.PRODUCTS.NAME as Name from SA.PRODUCTS " +
   "where SA.PRODUCTS.NAME = 'a  from, b'";

function node(props: Partial<QueryNode>): QueryNode {
   return {name: "", description: "", tooltip: null, iconPath: null, relation: null, sql: true,
           nodes: [], notes: [], operations: [], ...props};
}

function plan(): QueryNode {
   return node({
      name: "LimitedProducts",
      summary: "1 database query and 1 embedded table, joined in memory.",
      kind: "Join of ProductInfo and Limits",
      location: "memory",
      description: "join is not mergeable.",
      notes: ["join is not mergeable."],
      nodes: [
         node({name: "ProductInfo", kind: "Query on SA.PRODUCTS", location: "database",
               sqlText: SQL, operations: ["where clause will be post processed."],
               parameters: "Parameters:\n  Growth[T condition]: 2"}),
         node({name: "Limits", kind: "Data stored in the worksheet", location: "memory",
               notes: ["Embedded Data."]}),
         node({name: "Cube", kind: "Cube query"})
      ]
   });
}

describe("QueryPlanDialog", () => {
   let hadShell: boolean;

   beforeEach(() => {
      hadShell = document.body.classList.contains("viz-shell");
   });

   afterEach(() => document.body.classList.toggle("viz-shell", hadShell));

   function create(modern: boolean) {
      document.body.classList.toggle("viz-shell", modern);
      TestBed.configureTestingModule({
         imports: [QueryPlanDialog],
         // the header asks for the help link
         providers: [provideHttpClient(), provideHttpClientTesting()]
      });
      const fixture = TestBed.createComponent(QueryPlanDialog);
      fixture.componentInstance.focusedQueryNode = plan();
      fixture.detectChanges();
      const element: HTMLElement = fixture.nativeElement;
      const steps = () => Array.from(element.querySelectorAll<HTMLElement>(".plan-step"));
      return {fixture, element, steps};
   }

   it("lets only a list of more than five steps shrink", () => {
      const {fixture, element} = create(true);
      const long = () => element.querySelector(".plan-steps").classList.contains("plan-steps-long");
      expect(long()).toBe(false);

      fixture.componentInstance.focusedQueryNode =
         node({nodes: [1, 2, 3, 4, 5].map(i => node({name: "T" + i}))});
      fixture.componentInstance.ngOnInit();
      fixture.detectChanges();
      expect(long()).toBe(true);
   });

   it("shows a table rather than a question mark for a step without a type of its own", () => {
      const {fixture, element} = create(true);
      const icons = () => Array.from(element.querySelectorAll(".plan-step-icon"), e => e.classList);
      expect(icons().every(c => c.contains("table-icon"))).toBe(true);

      const path = "/inetsoft/report/gui/composition/images/";
      fixture.componentInstance.focusedQueryNode = node({name: "U", iconPath: path + "unpivot.png",
         nodes: [node({name: "B", iconPath: path + "physical.png"})]});
      fixture.componentInstance.ngOnInit();
      fixture.detectChanges();
      expect(icons()[0].contains("unpivot-icon")).toBe(true);
      expect(icons()[1].contains("data-block-type-bound-icon")).toBe(true);
   });

   it("shows the summary and every step with its kind and tag (1, 2, 3)", () => {
      const {element, steps} = create(true);

      expect(element.querySelector(".plan-summary").textContent)
         .toBe("1 database query and 1 embedded table, joined in memory.");
      expect(steps().map(s => s.querySelector(".plan-step-name").textContent))
         .toEqual(["LimitedProducts", "ProductInfo", "Limits", "Cube"]);
      expect(steps().map(s => s.querySelector(".plan-step-kind").textContent)[1])
         .toBe("Query on SA.PRODUCTS");
      expect(steps().map(s => s.querySelector(".plan-tag")?.textContent ?? null))
         .toEqual(["_#(In memory)", "_#(Database)", "_#(In memory)", null]);
      expect(steps()[0].getAttribute("aria-expanded")).toBe("true");
      expect(element.querySelector("textarea")).toBeNull();
   });

   it("shows the SQL of the selected step, apart from the other messages (4, 5, 6)", () => {
      const {fixture, element, steps} = create(true);

      expect(element.querySelector(".plan-sql")).toBeNull();
      expect(element.querySelector(".plan-notes").textContent).toContain("join is not mergeable.");

      steps()[1].click();
      fixture.detectChanges();

      const code = element.querySelector(".plan-sql-code");
      expect(code.textContent).toContain("\nfrom SA.PRODUCTS\nwhere ");
      expect(code.textContent).not.toContain("post processed");
      expect(Array.from(code.querySelectorAll(".sql-keyword")).map(k => k.textContent))
         .toEqual(["select", "as", "as", "from", "where"]);
      expect(element.querySelector(".plan-operations li").textContent)
         .toBe("where clause will be post processed.");
      expect(element.querySelector(".plan-parameters").textContent).toContain("Growth");
      expect(element.querySelector(".plan-copy")).not.toBeNull();

      steps()[2].click();
      fixture.detectChanges();

      expect(element.querySelector(".plan-sql")).toBeNull();
      expect(element.querySelector(".plan-copy")).toBeNull();
      expect(element.querySelector(".plan-notes").textContent).toContain("Embedded Data.");
   });

   it("keeps the lines of a message (6)", () => {
      const {fixture, element, steps} = create(true);
      const note = "Parameters:\n  year: 2026\n[\n  select {[Measures].[Sales]} on columns\n]";
      fixture.componentInstance.focusedQueryNode.nodes[2].notes = [note];
      steps()[3].click();
      fixture.detectChanges();

      const item = element.querySelector<HTMLElement>(".plan-notes li");
      expect(item.textContent).toBe(note);
      expect(getComputedStyle(item).whiteSpace).toBe("pre-wrap");
   });

   it("copies the SQL as the server sent it (4)", () => {
      const {fixture, steps} = create(true);
      steps()[1].click();
      fixture.detectChanges();

      const copied: string[] = [];
      // jsdom has no execCommand, so there is usually no own property to put back
      const original = Object.getOwnPropertyDescriptor(document, "execCommand");
      document.execCommand = () => {
         copied.push(fixture.nativeElement.querySelector(".plan-sql textarea").value);
         return true;
      };

      try {
         (fixture.nativeElement.querySelector(".plan-copy") as HTMLElement).click();
      }
      finally {
         if(original) {
            Object.defineProperty(document, "execCommand", original);
         }
         else {
            delete (document as any).execCommand;
         }
      }

      fixture.detectChanges();

      expect(copied).toEqual([SQL]);
      expect(fixture.nativeElement.querySelector("textarea")).toBeNull();
      expect(fixture.nativeElement.querySelector(".plan-copied").textContent).toContain("_#(Copied)");
   });

   it("moves and selects the steps with the keyboard (7)", () => {
      const {fixture, element, steps} = create(true);

      steps()[0].dispatchEvent(new KeyboardEvent("keydown", {key: "ArrowDown"}));
      fixture.detectChanges();

      expect(steps().map(s => s.getAttribute("aria-selected")))
         .toEqual(["false", "true", "false", "false"]);
      expect(steps().map(s => s.getAttribute("tabindex"))).toEqual(["-1", "0", "-1", "-1"]);
      expect(element.querySelector(".plan-sql")).not.toBeNull();
   });

   it("keeps the tree and the description box in the classic look (C1)", () => {
      const {element} = create(false);

      expect(element.querySelector("tree")).not.toBeNull();
      expect(element.querySelector("textarea#queryDescription")).not.toBeNull();
      expect(element.querySelector(".query-plan")).toBeNull();
      expect(element.querySelector(".modal-footer button").textContent.trim()).toBe("_#(Cancel)");
   });
});

describe("QueryPlanDialog, why in memory and the join condition (86314)", () => {
   let hadShell: boolean;

   beforeEach(() => {
      hadShell = document.body.classList.contains("viz-shell");
   });

   afterEach(() => document.body.classList.toggle("viz-shell", hadShell));

   function create(modern: boolean) {
      document.body.classList.toggle("viz-shell", modern);
      TestBed.configureTestingModule({
         imports: [QueryPlanDialog],
         providers: [provideHttpClient(), provideHttpClientTesting()]
      });
      const fixture = TestBed.createComponent(QueryPlanDialog);
      const root = plan();
      root.notes = [];
      root.reason = "Limits is not in the database, so the database cannot join it.";
      root.suggestion = "To join in the database, store Limits there as a table.";
      root.joinCondition = ["ProductInfo.Price \u2265 Limits.Low",
                            "and ProductInfo.Price \u2264 Limits.High"];
      fixture.componentInstance.focusedQueryNode = root;
      fixture.detectChanges();
      const element: HTMLElement = fixture.nativeElement;
      const select = (index: number) => {
         element.querySelectorAll<HTMLElement>(".plan-step")[index].click();
         fixture.detectChanges();
      };
      return {fixture, element, select};
   }

   // criteria 1a, 1b, 3a
   it("shows the condition and why the selected step is in memory", () => {
      const {element} = create(true);

      expect(element.querySelector(".plan-why-title").textContent).toBe("_#(common.plan.why)");
      expect(element.querySelector(".plan-why-reason").textContent)
         .toBe("Limits is not in the database, so the database cannot join it.");
      expect(element.querySelector(".plan-why-suggestion").textContent)
         .toBe("To join in the database, store Limits there as a table.");
      expect(element.querySelector(".plan-condition .dlg-caption").textContent)
         .toBe("_#(common.plan.joinCondition)");
      expect(Array.from(element.querySelectorAll(".plan-condition > div:not(.dlg-caption)"))
                .map(line => line.textContent))
         .toEqual(["ProductInfo.Price \u2265 Limits.Low", "and ProductInfo.Price \u2264 Limits.High"]);
   });

   // criteria 1h, 1i
   it("has no box and no condition on a step without them", () => {
      const {element, select} = create(true);

      select(1);
      expect(element.querySelector(".plan-why")).toBeNull();
      expect(element.querySelector(".plan-condition")).toBeNull();

      select(2);
      expect(element.querySelector(".plan-why")).toBeNull();

      select(0);
      expect(element.querySelector(".plan-why")).not.toBeNull();
   });

   // criterion 1b: no suggestion line without a suggestion
   it("leaves out the suggestion when there is none", () => {
      const {fixture, element} = create(true);
      fixture.componentInstance.focusedQueryNode.suggestion = null;
      fixture.componentInstance.steps[0].node.suggestion = null;
      fixture.detectChanges();

      expect(element.querySelector(".plan-why-reason")).not.toBeNull();
      expect(element.querySelector(".plan-why-suggestion")).toBeNull();
   });

   // criterion 5e: the warning fill of a custom theme may be too dark for its text
   it("draws the box without a fill or colours of its own in a custom theme", () => {
      const root = document.documentElement;
      const had = root.classList.contains("custom-theme");
      const {element} = create(true);
      const style = (selector: string) => getComputedStyle(element.querySelector(selector));
      const fill = () => style(".plan-why").backgroundColor;

      try {
         root.classList.remove("custom-theme");
         expect(fill()).toContain("--inet-warning-color-light");

         root.classList.add("custom-theme");
         expect(["transparent", "rgba(0, 0, 0, 0)"]).toContain(fill());
         expect(style(".plan-why").color).not.toContain("--inet-text-color");
         expect(style(".plan-why-suggestion").color).not.toContain("--inet-text-muted-color");
      }
      finally {
         root.classList.toggle("custom-theme", had);
      }
   });

   // criterion 5a
   it("shows neither in the classic look", () => {
      const {element} = create(false);

      expect(element.querySelector(".plan-why")).toBeNull();
      expect(element.querySelector(".plan-condition")).toBeNull();
      expect(element.textContent).not.toContain("Limits.Low");
   });
});

describe("formatSql", () => {
   const text = (sql: string) => formatSql(sql).map(s => s.text).join("");

   it("starts a line for each clause and selected column", () => {
      expect(text("select a.x as X, a.y from a left outer join b on a.x = b.x where a.x > 1 " +
                  "and a.y between 1 and 2 order by a.x, a.y"))
         .toBe("select a.x as X,\n       a.y\nfrom a\nleft outer join b on a.x = b.x\n" +
               "where a.x > 1\n  and a.y between 1 and 2\norder by a.x, a.y");
   });

   it("changes only white space outside strings, quoted names and comments", () => {
      const sql = "select left(\"a  from\", 2), [x where] from (select 'it''s,  a' " +
         "from t) s -- from, here\nwhere 1=1";
      const strip = (value: string) => value.replace(/\s/g, "");

      expect(strip(text(sql))).toBe(strip(sql));

      for(const kept of ["\"a  from\"", "[x where]", "'it''s,  a'", "-- from, here\n"]) {
         expect(text(sql)).toContain(kept);
      }
   });
});
