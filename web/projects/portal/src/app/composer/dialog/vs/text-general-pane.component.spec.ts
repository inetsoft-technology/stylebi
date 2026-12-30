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
import { Component, Input, NO_ERRORS_SCHEMA } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { FormsModule, UntypedFormGroup } from "@angular/forms";
import { TextGeneralPaneModel } from "../../data/vs/text-general-pane-model";
import { PopComponentService } from "../../../vsobjects/objects/data-tip/pop-component.service";
import { CustomSelectComponent } from "../../../widget/custom-select/custom-select.component";
import { DynamicComboBox } from "../../../widget/dynamic-combo-box/dynamic-combo-box.component";
import { TextGeneralPane } from "./text-general-pane.component";
import { TextPane } from "./text-pane.component";

@Component({ selector: "dynamic-combo-box", standalone: true, template: "" })
class ComboStub {
   @Input() value: any;
}

describe("TextGeneralPane of a KPI card", () => {
   function model(textPane: any): TextGeneralPaneModel {
      return {
         popComponent: "Chart1", popComponents: ["Chart1"], popLocation: "MOUSE", alpha: 1,
         outputGeneralPaneModel: { generalPropPaneModel: { basicGeneralPaneModel: {
            showShadowCheckbox: true, shadow: true } } },
         textPaneModel: { text: "New MRR", autoSize: true, url: true, ...textPane },
         tipPaneModel: {}, sizePositionPaneModel: {}, paddingPaneModel: {}
      } as any;
   }

   function render(value: TextGeneralPaneModel): ComponentFixture<TextGeneralPane> {
      TestBed.overrideComponent(TextPane, {
         remove: { imports: [DynamicComboBox] }, add: { imports: [ComboStub] }
      });
      TestBed.overrideComponent(TextGeneralPane, {
         set: { imports: [TextPane, FormsModule, CustomSelectComponent], schemas: [NO_ERRORS_SCHEMA] }
      });
      TestBed.configureTestingModule({
         imports: [TextGeneralPane],
         providers: [{ provide: PopComponentService, useValue: { getPopLocationLabel: (k: string) => k } }]
      });
      const fixture = TestBed.createComponent(TextGeneralPane);
      fixture.componentInstance.model = value;
      fixture.componentInstance.form = new UntypedFormGroup({});
      fixture.componentInstance.variableValues = [];
      fixture.detectChanges();
      return fixture;
   }

   const shadowShown = (value: TextGeneralPaneModel): boolean =>
      value.outputGeneralPaneModel.generalPropPaneModel.basicGeneralPaneModel.showShadowCheckbox;

   it("should hide Text, Auto Size, URL and Shadow and send their values back unchanged", () => {
      const value = model({ card: true });
      const element = render(value).nativeElement;

      expect(element.querySelector("text-pane").children.length).toBe(0);
      expect(element.querySelector("#autoSizeBox")).toBeNull();
      expect(element.querySelector("#urlBox")).toBeNull();
      expect(shadowShown(value)).toBe(false);
      expect(value.textPaneModel).toEqual({ text: "New MRR", autoSize: true, url: true, card: true });
      expect(value.outputGeneralPaneModel.generalPropPaneModel.basicGeneralPaneModel.shadow).toBe(true);
   });

   it("should keep the popup options of a card whose text was a URL", () => {
      expect(render(model({ card: true })).componentInstance.showsUrl).toBe(false);
      TestBed.resetTestingModule();
      expect(render(model({})).componentInstance.showsUrl).toBe(true);
   });

   it("should show all of them for a normal text", () => {
      const value = model({});
      const element = render(value).nativeElement;

      expect(element.querySelector("dynamic-combo-box")).not.toBeNull();
      expect(element.querySelector("#autoSizeBox")).not.toBeNull();
      expect(element.querySelector("#urlBox")).not.toBeNull();
      expect(shadowShown(value)).toBe(true);
   });
});
