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

/**
 * AutoCompleteText — single pass
 *
 * Risk-first coverage:
 *   Group 1 [Risk 3] — showAutoComplete / matchSomeParameter: parameter prefix filtering
 *   Group 2 [Risk 3] — editorKeyDown: arrow/enter navigation when list is open
 *   Group 3 [Risk 2] — hideAutoList / changeText emit contract
 *   Group 4 [Risk 2] — the no-fill mark the dark-dashboard rule reads (rendered)
 *   Group 5 [Risk 2] — the light-text mark the dark-dashboard rule reads (rendered)
 *
 * Groups 1-3: direct instantiation — dropdown template not rendered; DOM-heavy paths stubbed.
 *
 * Out of scope: initCursorPosition / getTextSize (require live Selection/Range APIs).
 */

import { Renderer2 } from "@angular/core";
import { render } from "@testing-library/angular";
import { AutoCompleteModel } from "./auto-complete-model";
import { AutoCompleteText } from "./auto-complete-text.component";
import { FixedDropdownService } from "../fixed-dropdown/fixed-dropdown.service";
import { DropdownRef } from "../fixed-dropdown/fixed-dropdown-ref";

function createAutoComplete(parameters = ["region", "revenue", "paramX"]) {
   const dropdownClose = vi.fn();
   const dropdownService = {
      open: vi.fn(() => ({
         close: dropdownClose,
         viewRef: { rootNodes: [] },
      })),
   };
   const comp = new AutoCompleteText(
      {} as Renderer2,
      dropdownService as unknown as FixedDropdownService,
   );
   comp.model = { parameters, text: "" } as AutoCompleteModel;
   comp.textArea = { nativeElement: document.createElement("div") };
   return { comp, dropdownService, dropdownClose };
}

function keyEvent(key: string): KeyboardEvent {
   return {
      key,
      stopPropagation: vi.fn(),
      preventDefault: vi.fn(),
   } as unknown as KeyboardEvent;
}

describe("AutoCompleteText — showAutoComplete filtering [Group 1, Risk 3]", () => {

   it("should list all parameters when cursor ends with parameter.", () => {
      const { comp } = createAutoComplete();
      comp.cursorString = "viewsheet parameter.";

      expect(comp.showAutoComplete()).toBe(true);
      expect(comp.filterParameters).toEqual(["region", "revenue", "paramX"]);
   });

   it("should return false when cursor string has no parameter prefix", () => {
      const { comp } = createAutoComplete();
      comp.cursorString = "plain text";

      expect(comp.showAutoComplete()).toBe(false);
   });

   it("should filter parameters by typed prefix after parameter.", () => {
      const { comp } = createAutoComplete();
      comp.cursorString = "x parameter.re";

      expect(comp.matchSomeParameter("re")).toBe(true);
      expect(comp.filterParameters).toEqual(["region", "revenue"]);
   });
});

describe("AutoCompleteText — editorKeyDown navigation [Group 2, Risk 3]", () => {

   it("should decrement selIndex on ArrowUp when autocomplete is open", () => {
      const { comp } = createAutoComplete();
      comp.autoCompleteShow = true;
      comp.filterParameters = ["a", "b", "c"];
      comp.selIndex = 2;
      comp.scrollToSelectedItem = vi.fn();

      comp.editorKeyDown(keyEvent("ArrowUp"));

      expect(comp.selIndex).toBe(1);
      expect(comp.scrollToSelectedItem).toHaveBeenCalled();
   });

   it("should apply selected parameter and hide list on Enter", () => {
      const { comp } = createAutoComplete();
      comp.autoCompleteShow = true;
      comp.filterParameters = ["region"];
      comp.selIndex = 0;
      comp.cursorPos = { x: 10, y: 0 };
      const textNode = document.createTextNode("parameter.");
      comp.textArea.nativeElement.appendChild(textNode);
      comp.focusNode = textNode;
      comp.focusOffset = 10;
      const hideSpy = vi.spyOn(comp, "hideAutoList");

      comp.editorKeyDown(keyEvent("Enter"));

      expect(textNode.textContent).toContain("region");
      expect(hideSpy).toHaveBeenCalled();
      expect(comp.autoCompleteValid).toBe(false);
   });

   it("should mark autocomplete valid when period is typed", () => {
      const { comp } = createAutoComplete();

      comp.editorKeyDown(keyEvent("."));

      expect(comp.autoCompleteValid).toBe(true);
   });
});

describe("AutoCompleteText — hide and commit [Group 3, Risk 2]", () => {

   it("should close dropdown ref and clear autoCompleteShow on hideAutoList", () => {
      const { comp, dropdownClose } = createAutoComplete();
      comp["autoCompleteRef"] = { close: dropdownClose } as unknown as DropdownRef;
      comp.autoCompleteShow = true;

      comp.hideAutoList();

      expect(dropdownClose).toHaveBeenCalled();
      expect(comp["autoCompleteRef"]).toBeNull();
      expect(comp.autoCompleteShow).toBe(false);
   });

   it("should emit commitText with editor text on blur changeText", () => {
      const { comp } = createAutoComplete();
      comp.model.text = "old";
      const emitSpy = vi.spyOn(comp.commitText, "emit");
      const target = document.createElement("div");
      target.innerText = "new text";

      comp.changeText({ target, stopPropagation: vi.fn() } as unknown as FocusEvent);

      expect(comp.model.text).toBe("new text");
      expect(emitSpy).toHaveBeenCalledWith("new text");
      expect(comp.focusIn).toBe(false);
   });
});

// On a dark dashboard the composer gives an editor with no fill of its own the dark viz surface
// (_composer-follow-dashboard.scss); the rule reads the class component-input--no-fill, so an author's fill is kept.
describe("AutoCompleteText — the no-fill mark [Group 4, Risk 2]", () => {
   const model = (background: string) => ({ parameters: [], text: "Text", background } as AutoCompleteModel);

   it("nullBackgroundCountsAsNone", async () => {
      const { container, rerender } = await render(AutoCompleteText, {
         componentInputs: { model: model("") },
         providers: [{ provide: FixedDropdownService, useValue: { open: vi.fn() } }],
      });
      const editor = () => container.querySelector(".component-input") as HTMLElement;
      const noFill = () => editor().classList.contains("component-input--no-fill");
      expect(editor(), "the editor").not.toBeNull();
      expect(noFill(), "no fill: \"\"").toBe(true);

      await rerender({ componentInputs: { model: model(null) }, partialUpdate: true });
      expect(noFill(), "no fill: null").toBe(true);

      await rerender({ componentInputs: { model: model("#FFF4CC") }, partialUpdate: true });
      expect(noFill(), "an author's fill").toBe(false);

      await rerender({ componentInputs: { model: model(undefined) }, partialUpdate: true });
      expect(noFill(), "no fill: undefined").toBe(true);
   });
});

// The dark surface (#252428, relative luminance 0.0181) suits only light text, so the rule also reads the class
// component-input--light-text. The editor sets it when its text colour's relative luminance is above the crossover
// (about 0.217) where the text's contrast on #252428 equals its contrast on white. Dark text keeps the white box.
describe("AutoCompleteText — the light-text mark [Group 5, Risk 2]", () => {
   const model = (color: string) => ({ parameters: [], text: "Text", background: "", color } as AutoCompleteModel);

   it("onlyLightTextTakesTheDarkSurface", async () => {
      const { container, rerender } = await render(AutoCompleteText, {
         componentInputs: { model: model("#000000") },
         providers: [{ provide: FixedDropdownService, useValue: { open: vi.fn() } }],
      });
      const editor = () => container.querySelector(".component-input") as HTMLElement;
      const lightText = () => editor().classList.contains("component-input--light-text");
      expect(editor(), "the editor").not.toBeNull();
      expect(lightText(), "#000000 (luminance 0)").toBe(false);

      const cases: [string, boolean, string][] = [
         ["#2B2B2B", false, "the classic default foreground (luminance 0.024)"],
         ["#808080", false, "a mid grey just below the crossover (luminance 0.2159)"],
         ["#818181", true, "a mid grey just above the crossover (luminance 0.2195)"],
         ["#E6E0E9", true, "the strong dark-theme text (luminance 0.760)"],
         ["#FFFFFF", true, "white (luminance 1)"],
         // no colour of its own: the editor inherits the shell text #35342F, 1.24:1 on #252428 (under 1.4.3 text
         // 4.5:1) against 12.47:1 on white, so it keeps the white box
         ["", false, "no colour of its own: inherits the shell text #35342F"],
         [null, false, "null: inherits the shell text #35342F"],
         [undefined, false, "undefined: inherits the shell text #35342F"],
         ["not-a-colour", false, "not a valid colour: inherits the shell text #35342F"],
      ];

      for(const [color, expected, why] of cases) {
         await rerender({ componentInputs: { model: model(color) }, partialUpdate: true });
         expect(lightText(), `${color}: ${why}`).toBe(expected);
      }
   });
});

// In the dark modern shell the focus border is #B4610F unless the editor's own fill is dark (_shell-contrast.scss);
// the rule reads the class component-input--dark-fill, set below the luminance (about 0.33) where #B4610F and the
// fallback #f6bb92 have the same contrast. A translucent fill is judged over black (Bug #85233).
describe("AutoCompleteText — the dark-fill mark [Group 6, Risk 2]", () => {
   const model = (background: string) => ({ parameters: [], text: "Text", background } as AutoCompleteModel);

   it("onlyADarkOwnFillIsMarked", async () => {
      const { container, rerender } = await render(AutoCompleteText, {
         componentInputs: { model: model("") },
         providers: [{ provide: FixedDropdownService, useValue: { open: vi.fn() } }],
      });
      const editor = () => container.querySelector(".component-input") as HTMLElement;
      const darkFill = () => editor().classList.contains("component-input--dark-fill");
      expect(darkFill(), "no fill: the white box").toBe(false);

      // the server sends a fill as rgba(r,g,b,alpha) (VSCSSUtil.getBackgroundRGBA)
      const cases: [string, boolean, string][] = [
         ["rgba(31,58,95,1.0)", true, "navy (luminance 0.040)"],
         ["rgba(102,102,102,1.0)", true, "a dark grey (luminance 0.133)"],
         ["rgba(154,154,154,1.0)", true, "a grey just below the crossover (luminance 0.323)"],
         ["rgba(157,157,157,1.0)", false, "a grey just above the crossover (luminance 0.337)"],
         ["rgba(255,244,229,1.0)", false, "a light fill"],
         ["#1f3a5f", true, "a highlight fill, sent as hex"],
         ["rgba(255,255,255,0.3)", true, "translucent white: dark over a dark dashboard"],
         ["rgba(255,255,255,0.8)", false, "nearly opaque white: light over any backdrop"],
         ["", false, "no fill"],
         [null, false, "null"],
         [undefined, false, "undefined"],
         ["not-a-colour", false, "not a valid colour"],
      ];

      for(const [background, expected, why] of cases) {
         await rerender({ componentInputs: { model: model(background) }, partialUpdate: true });
         expect(darkFill(), `${background}: ${why}`).toBe(expected);
      }
   });
});
