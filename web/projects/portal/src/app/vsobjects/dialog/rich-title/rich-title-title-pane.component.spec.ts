/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { RichTitleDraft } from "./rich-title-draft";
import { draftFromPlain } from "./rich-title-draft-ops";
import { RichTitleTitlePane } from "./rich-title-title-pane.component";

describe("RichTitleTitlePane", () => {
   let comp: ComponentFixture<RichTitleTitlePane>;
   let pane: RichTitleTitlePane;
   let draft: RichTitleDraft;
   let changed: number;

   function create(mutate: (d: RichTitleDraft) => void = () => {},
                   spoken: string = "Revenue, $4.82 million"): void
   {
      draft = draftFromPlain("Revenue");
      mutate(draft);
      comp = TestBed.createComponent(RichTitleTitlePane);
      pane = comp.componentInstance;
      pane.draft = draft;
      pane.spoken = spoken;
      changed = 0;
      pane.changed.subscribe(() => changed++);
      comp.detectChanges();
   }

   function sentence(): HTMLInputElement {
      return comp.nativeElement.querySelector("#rich-title-alt-text");
   }

   function footnote(): HTMLInputElement {
      return comp.nativeElement.querySelector("#rich-title-footnote");
   }

   function type(value: string): void {
      sentence().value = value;
      sentence().dispatchEvent(new Event("input"));
      comp.detectChanges();
   }

   beforeEach(() => {
      TestBed.configureTestingModule({ imports: [RichTitleTitlePane] });
   });

   afterEach(() => comp?.nativeElement.remove());

   it("the sentence placeholder is the generated sentence", () => {
      create();
      expect(sentence().placeholder).toBe("Revenue, $4.82 million");
      expect(sentence().value).toBe("");
      expect(sentence().labels[0].textContent.trim()).toBe("_#(js:Screen reader text)");
      pane.spoken = "Profit, up 3%";
      comp.detectChanges();
      expect(sentence().placeholder).toBe("Profit, up 3%");
      create(d => d.altText = "Revenue is on track");
      expect(sentence().value).toBe("Revenue is on track");
      create(() => {}, null);
      expect(sentence().placeholder).toBe("");
   });

   it("the label and the field explain the screen reader text", () => {
      create();
      const hint = "_#(js:What screen readers say for this title. Exports also use it as alt text. Leave empty to generate it from the title.)";
      expect(sentence().title).toBe(hint);
      expect(sentence().labels[0].title).toBe(hint);
   });

   it("the footnote box explains itself on hover", () => {
      create();
      const hint = "_#(js:Exports and prints can't show an info symbol's tooltip, so its text is added as a note under the chart.)";
      expect(footnote().title).toBe(hint);
      expect(footnote().labels[0].title).toBe(hint);
   });

   it("showsTheSpokenSentenceError", () => {
      create();
      const error = () => comp.nativeElement.querySelector(".rich-title-field-note");
      expect(error()).toBeNull();
      pane.altTextError = "Unknown name x";
      comp.detectChanges();
      expect(error().textContent.trim())
         .toBe("_#(js:This expression failed:) Unknown name x");
      pane.altTextError = "";
      comp.detectChanges();
      expect(error().textContent.trim()).toBe("_#(js:The expression failed.)");
      pane.altTextError = null;
      comp.detectChanges();
      expect(error()).toBeNull();
   });

   it("clearing stores null", () => {
      create(d => d.altText = "Old");
      type("($4.82M) Umsatz \\ ok");
      expect(draft.altText).toBe("($4.82M) Umsatz \\ ok");
      type("");
      expect(draft.altText).toBeNull();
      type("   ");
      expect(draft.altText).toBeNull();
      expect(changed).toBe(3);
   });

   it("the footnote box sets infoFootnote", () => {
      create();
      expect(footnote().type).toBe("checkbox");
      expect(footnote().checked).toBe(false);
      expect(footnote().labels[0].textContent.trim())
         .toBe("_#(js:Export info text as footnote)");
      footnote().checked = true;
      footnote().dispatchEvent(new Event("change"));
      expect(draft.infoFootnote).toBe(true);
      footnote().checked = false;
      footnote().dispatchEvent(new Event("change"));
      expect(draft.infoFootnote).toBe(false);
      expect(changed).toBe(2);
      create(d => d.infoFootnote = true);
      expect(footnote().checked).toBe(true);
   });
});
