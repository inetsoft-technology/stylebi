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
import { Component, Input } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { FormsModule } from "@angular/forms";
import { DynamicComboBox } from "../../widget/dynamic-combo-box/dynamic-combo-box.component";
import { draftFromPlain } from "./rich-title/rich-title-draft-ops";
import { TitlePropPane } from "./title-prop-pane.component";
import { TitlePropPaneModel } from "../model/title-prop-pane-model";

@Component({
   selector: "dynamic-combo-box",
   template: "<span class=\"combo-stub\"></span>",
})
class DynamicComboBoxStub {
   @Input() editable: boolean;
   @Input() variables: string[];
   @Input() vsId: string;
   @Input() columnTreeRoot: any;
   @Input() functionTreeRoot: any;
   @Input() isCondition: boolean;
   @Input() operatorTreeRoot: any;
   @Input() scriptDefinitions: any;
   @Input() value: string;
}

describe("TitlePropPane rich title", () => {
   let fixture: ComponentFixture<TitlePropPane>;

   function render(model: TitlePropPaneModel): HTMLElement {
      fixture = TestBed.createComponent(TitlePropPane);
      fixture.componentInstance.model = model;
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
   }

   beforeEach(() => {
      TestBed.configureTestingModule({imports: [TitlePropPane]})
         .overrideComponent(TitlePropPane, {
            remove: {imports: [DynamicComboBox]},
            add: {imports: [DynamicComboBoxStub, FormsModule]}
         });
   });

   it("shows a read-only flat title and the button on a marked rich chart", () => {
      const el = render({
         visible: true, title: "Chart", richTitle: draftFromPlain("x"),
         richTitleMarked: true, flatTitle: "Orders · Total"
      });
      const flat = el.querySelector("input.rich-title-flat") as HTMLInputElement;
      const button = el.querySelector("button.rich-title-button") as HTMLButtonElement;

      expect(flat).not.toBeNull();
      expect(flat.readOnly).toBe(true);
      expect(flat.value).toBe("Orders · Total");
      expect(el.querySelector("dynamic-combo-box")).toBeNull();
      expect(button.textContent.trim()).toBe("_#(js:Rich Title)...");
   });

   it("shows the button on a marked plain chart", () => {
      const el = render({visible: true, title: "Chart", richTitleMarked: true});

      expect(el.querySelector("dynamic-combo-box")).not.toBeNull();
      expect(el.querySelector("input.rich-title-flat")).toBeNull();
      expect(el.querySelector("button.rich-title-button")).not.toBeNull();
   });

   it("shows neither on other hosts", () => {
      const el = render({visible: true, title: "Chart"});

      expect(el.querySelector("dynamic-combo-box")).not.toBeNull();
      expect(el.querySelector("input.rich-title-flat")).toBeNull();
      expect(el.querySelector("button.rich-title-button")).toBeNull();
   });

   it("emits editRichTitle when the button is clicked", () => {
      const el = render({visible: true, title: "Chart", richTitleMarked: true});
      const emitted = vi.fn();
      fixture.componentInstance.editRichTitle.subscribe(emitted);

      (el.querySelector("button.rich-title-button") as HTMLButtonElement).click();

      expect(emitted).toHaveBeenCalledTimes(1);
   });
});
