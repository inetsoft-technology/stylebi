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
 * The Border popup of the Format panel in the modern look (Bug #84170, criterion numbers 1-37 of
 * the issue in the test names). Expected values are the issue's sentences and attributes. Messages
 * are not localized in unit tests (`_#(js:Top)` stays as written), so plain() reads a text the way
 * the catalog would show it.
 */

import { render } from "@testing-library/angular";
import userEvent from "@testing-library/user-event";
import { BindingBorderPane } from "./binding-border-pane.component";
import { FormatInfoModel } from "../../common/data/format-info-model";
import { BaseHrefService } from "../../common/services/base-href.service";
import { StyleConstants } from "../../common/util/style-constants";
import { Tool } from "../../../../../shared/util/tool";

const THIN = String(StyleConstants.THIN_LINE);
const THICK = String(StyleConstants.THICK_LINE);
const DASH = String(StyleConstants.DASH_LINE);

// the message text the catalog would give: the innermost _#(js:...) first
function plain(text: string | null): string {
   let out = text ?? "";
   let prev: string;

   do {
      prev = out;
      out = out.replace(/_#\((?:js:)?([^()]*)\)/g, "$1");
   }
   while(out !== prev);

   return out.trim();
}

function model(styles: (string | null)[] = [null, null, null, null],
               colors: string[] = ["#DADADA", "#DADADA", "#DADADA", "#DADADA"]): FormatInfoModel
{
   // top, left, bottom, right
   return {
      borderTopStyle: styles[0], borderLeftStyle: styles[1],
      borderBottomStyle: styles[2], borderRightStyle: styles[3],
      borderTopColor: colors[0], borderLeftColor: colors[1],
      borderBottomColor: colors[2], borderRightColor: colors[3],
   } as FormatInfoModel;
}

async function renderPanel(formatModel: FormatInfoModel = model(), objectKey = "vs1|chart1") {
   document.body.classList.add("viz-shell");
   const result = await render(BindingBorderPane, {
      providers: [{ provide: BaseHrefService, useValue: { getBaseHref: () => "" } }],
      componentInputs: { formatModel, composerPane: true, footer: true, objectKey },
   });
   const el: HTMLElement = result.fixture.nativeElement;
   const radios = () => Array.from(el.querySelectorAll<HTMLElement>("[role=radio]"));
   const radio = (side: string) => el.querySelector<HTMLElement>(`[role=radio][data-side=${side}]`)!;
   const styleButton = () => el.querySelector<HTMLElement>("[data-test=border-style-dropdown]")!;
   const colourButton = () => el.querySelector<HTMLElement>(".color-picker button")!;
   const caption = () => plain(el.querySelector("[data-test=border-caption]")!.textContent);
   const checked = () => radios().filter(r => r.getAttribute("aria-checked") === "true")
      .map(r => r.getAttribute("data-side"));
   const comp = result.fixture.componentInstance as BindingBorderPane;
   const refresh = () => result.fixture.detectChanges();
   return { ...result, el, comp, radios, radio, styleButton, colourButton, caption, checked,
            refresh, user: userEvent.setup() };
}

beforeEach(() => {
   vi.spyOn(Tool, "formatCatalogString").mockImplementation(
      (format: string, strs: any[]) => strs.reduce(
         (r: string, v: any, i: number) => r.split("{" + i + "}").join(v), format));
});

afterEach(() => {
   vi.restoreAllMocks();
   document.body.classList.remove("viz-shell");
});

describe("Border popup, radio group and keyboard (A, B, C)", () => {
   it("[7] is a radiogroup named Border sides with five radios in reading order, glyphs hidden",
      async () => {
         const { el, radios } = await renderPanel();
         const group = el.querySelector("[role=radiogroup]")!;

         expect(plain(group.getAttribute("aria-label"))).toBe("Border sides");
         expect(radios().map(r => plain(r.textContent)))
            .toEqual(["Top", "Left", "All sides", "Right", "Bottom"]);
         expect(radios().map(r => r.getAttribute("data-side")))
            .toEqual(["top", "left", "all", "right", "bottom"]);
         expect(radios().every(r => r.hasAttribute("aria-checked"))).toBe(true);

         for(const glyph of Array.from(el.querySelectorAll(".border-popup__glyph"))) {
            expect(glyph.getAttribute("aria-hidden")).toBe("true");
         }
      });

   it("[8] one tab stop: Top when none is checked, the checked radio otherwise", async () => {
      const { radios, radio, user } = await renderPanel();
      expect(radios().map(r => r.tabIndex)).toEqual([0, -1, -1, -1, -1]);

      await user.click(radio("right"));
      expect(radios().map(r => r.tabIndex)).toEqual([-1, -1, -1, 0, -1]);
   });

   it("[8] Tab goes group, Line style, Colour, Default, Apply, also in the empty state", async () => {
      const { el, radio, styleButton, colourButton, user } = await renderPanel();
      const footer = el.querySelectorAll<HTMLElement>(".fp-footer button");
      radio("top").focus();

      for(const next of [styleButton(), colourButton(), footer[0], footer[1]]) {
         await user.tab();
         expect(document.activeElement).toBe(next);
      }
   });

   it("[9] Right and Down move to the next radio and choose it, Left and Up to the previous",
      async () => {
         const { radio, checked, user } = await renderPanel();
         radio("top").focus();

         await user.keyboard("{ArrowRight}");
         expect(checked()).toEqual(["left"]);
         expect(document.activeElement).toBe(radio("left"));
         await user.keyboard("{ArrowDown}");
         expect(checked()).toEqual(["all"]);
         await user.keyboard("{ArrowLeft}");
         expect(checked()).toEqual(["left"]);
         await user.keyboard("{ArrowUp}");
         expect(checked()).toEqual(["top"]);
      });

   it("[9] the arrows wrap: Bottom to Top and Top to Bottom", async () => {
      const { radio, checked, user } = await renderPanel();
      radio("top").focus();

      await user.keyboard("{ArrowLeft}");
      expect(checked()).toEqual(["bottom"]);
      expect(document.activeElement).toBe(radio("bottom"));
      await user.keyboard("{ArrowRight}");
      expect(checked()).toEqual(["top"]);
      expect(document.activeElement).toBe(radio("top"));
   });

   it("[9] Space and Enter choose the focused radio", async () => {
      const { radio, checked, user } = await renderPanel();
      radio("top").focus();
      await user.keyboard(" ");
      expect(checked()).toEqual(["top"]);

      radio("top").blur();
      radio("bottom").focus();
      await user.keyboard("{Enter}");
      expect(checked()).toEqual(["bottom"]);
   });

   it("[10] choosing the chosen radio changes nothing, All sides does not clear", async () => {
      const { radio, checked, user, comp } = await renderPanel();
      const repaint = vi.spyOn(comp, "repaintBorder");

      await user.click(radio("all"));
      expect(checked()).toEqual(["all"]);
      await user.click(radio("all"));
      expect(checked()).toEqual(["all"]);
      await user.click(radio("top"));
      await user.click(radio("top"));
      expect(checked()).toEqual(["top"]);
      expect(repaint).not.toHaveBeenCalled();
   });

   it("[15] after a side is chosen no click or key returns to the empty state", async () => {
      const { radio, radios, checked, user } = await renderPanel();
      await user.click(radio("left"));

      for(const r of radios()) {
         await user.click(r);
         expect(checked()).toHaveLength(1);
      }

      radio("all").focus();
      await user.keyboard("{ArrowRight}{ArrowRight}{ArrowRight}{ArrowRight}{ArrowRight}");
      expect(checked()).toHaveLength(1);
   });
});

describe("Border popup, Line style and Colour (A, B, C)", () => {
   it("[12] are named, aria-disabled without a native disabled attribute while nothing is chosen",
      async () => {
         const { el, styleButton, colourButton, caption } = await renderPanel();

         expect(plain(styleButton().getAttribute("aria-label"))).toBe("Line style");
         expect(plain(colourButton().getAttribute("aria-label"))).toBe("Colour");

         for(const button of [styleButton(), colourButton()]) {
            expect(button.getAttribute("aria-disabled")).toBe("true");
            expect(button.hasAttribute("disabled")).toBe(false);
            const description = el.querySelector("#" + button.getAttribute("aria-describedby"))!;
            expect(description.getAttribute("data-test")).toBe("border-caption");
         }

         expect(el.querySelector("[data-test=border-caption]")!.getAttribute("aria-live"))
            .toBe("polite");
         expect(caption()).toBe("Pick a side or All sides to set its line.");
      });

   it("[12] ignore click and Enter while nothing is chosen: no list, no colour popup", async () => {
      const { styleButton, colourButton, user } = await renderPanel();

      for(const button of [styleButton(), colourButton()]) {
         await user.click(button);
         button.focus();
         await user.keyboard("{Enter}");
         await user.keyboard(" ");
      }

      expect(document.querySelector("[role=menu]")).toBeNull();
      expect(document.querySelector("cp-color-pane")).toBeNull();
   });

   it("[12] enable with a chosen side: aria-disabled is gone", async () => {
      const { styleButton, colourButton, radio, user, refresh } = await renderPanel();
      await user.click(radio("top"));
      refresh();

      expect(styleButton().hasAttribute("aria-disabled")).toBe(false);
      expect(colourButton().hasAttribute("aria-disabled")).toBe(false);
      expect(plain(colourButton().getAttribute("aria-label"))).toBe("Colour");
   });
});

describe("Border popup, empty selection on open and on object change (A, B, C)", () => {
   it("[13] starts empty with Line style and Colour dimmed and the empty caption", async () => {
      const { el, checked, caption } = await renderPanel();

      expect(checked()).toEqual([]);
      expect(caption()).toBe("Pick a side or All sides to set its line.");
      expect(el.querySelector(".border-popup__disabled")).not.toBeNull();
      expect(el.querySelector("border-style-pane > .disabled")).not.toBeNull();
   });

   it("[13] a choice is gone after close and reopen (the host calls resetSelection on open)",
      async () => {
         const { comp, radio, checked, user, refresh, caption } = await renderPanel();
         await user.click(radio("top"));
         expect(checked()).toEqual(["top"]);

         comp.resetSelection();
         refresh();
         expect(checked()).toEqual([]);
         expect(caption()).toBe("Pick a side or All sides to set its line.");
      });

   it("[13] a choice is gone when another object is formatted", async () => {
      const { radio, radios, checked, user, rerender } = await renderPanel();
      await user.click(radio("top"));
      expect(checked()).toEqual(["top"]);

      await rerender({ componentInputs: { formatModel: model(), objectKey: "vs1|chart2",
                                          composerPane: true, footer: true } });
      expect(radios()).toHaveLength(5);
      expect(checked()).toEqual([]);
   });

   it("[13] a new model of the same object (server refresh) keeps the choice", async () => {
      const { radio, checked, user, rerender } = await renderPanel();
      await user.click(radio("top"));

      await rerender({ componentInputs: { formatModel: model([THIN, null, null, null]),
                                          objectKey: "vs1|chart1", composerPane: true,
                                          footer: true } });
      expect(checked()).toEqual(["top"]);
   });

   it("[13] opening and closing without a choice writes no value", async () => {
      const m = model([THIN, null, THICK, null]);
      const before = JSON.stringify(m);
      const { comp, refresh } = await renderPanel(m);

      comp.resetSelection();
      refresh();
      expect(JSON.stringify(m)).toBe(before);
   });

   it("[14] the empty state previews the borders the object has", async () => {
      const { el } = await renderPanel(model([THIN, null, null, null]));
      const edges = Array.from(el.querySelectorAll("[data-edge]")).map(e => e.getAttribute("data-edge"));

      expect(edges).toEqual(["top"]);
   });
});

describe("Border popup, states (A, B, C)", () => {
   it.each([["top", "Top"], ["left", "Left"], ["right", "Right"], ["bottom", "Bottom"]])(
      "[16] %s chosen: only it is checked and the caption names it", async (side, label) => {
         const { radio, checked, caption, user } = await renderPanel();
         await user.click(radio(side));

         expect(checked()).toEqual([side]);
         expect(caption()).toBe(`Line style and colour apply to: ${label}.`);
      });

   it("[16] shows that side's style and colour", async () => {
      const m = model([THIN, DASH, null, null], ["#FF0000", "#00FF00", "#DADADA", "#DADADA"]);
      const { radio, user, el, comp, refresh } = await renderPanel(m);
      await user.click(radio("left"));
      refresh();

      expect(el.querySelector("[data-test=border-style-dropdown] .line-style-DASH_LINE")).not.toBeNull();
      expect(comp.paletteColor).toBe("#00ff00");
   });

   it("[17] All sides chosen: the four side radios stay unchecked and the caption says so",
      async () => {
         const { radio, checked, caption, user } = await renderPanel(
            model([THIN, THIN, THIN, THIN]));
         await user.click(radio("all"));

         expect(checked()).toEqual(["all"]);
         expect(caption()).toBe("Line style and colour apply to: All sides.");
      });

   it("[18] four distinct styles: the dropdown reads Mixed, the swatch is neutral, the caption " +
      "says the sides differ, nothing is saved until a choice", async () => {
         const m = model([THIN, THICK, DASH, "4098"],
                         ["#FF0000", "#FF0000", "#FF0000", "#FF0000"]);
         const before = JSON.stringify(m);
         const { radio, user, el, caption, comp } = await renderPanel(m);
         await user.click(radio("all"));

         expect(plain(el.querySelector("[data-test=border-style-dropdown] .line-label")!.textContent))
            .toBe("Mixed");
         expect(comp.paletteColor).toBe("#dadada");
         expect(caption()).toBe("Sides differ; a choice sets all four.");
         expect(JSON.stringify(m)).toBe(before);
      });

   it("[18] four Thin with different colours: the dropdown also reads Mixed (new)", async () => {
      const m = model([THIN, THIN, THIN, THIN], ["#FF0000", "#00FF00", "#0000FF", "#FFFF00"]);
      const { radio, user, el, caption, comp } = await renderPanel(m);
      await user.click(radio("all"));

      expect(plain(el.querySelector("[data-test=border-style-dropdown] .line-label")!.textContent))
         .toBe("Mixed");
      expect(comp.paletteColor).toBe("#dadada");
      expect(caption()).toBe("Sides differ; a choice sets all four.");
   });

   it("[18] choosing a colour for All sides sets all four and Mixed goes away", async () => {
      const m = model([THIN, THIN, THIN, THIN], ["#FF0000", "#00FF00", "#0000FF", "#FFFF00"]);
      const { radio, user, comp, refresh, caption, el } = await renderPanel(m);
      await user.click(radio("all"));
      comp.repaintBorder("#123456");
      refresh();

      expect([m.borderTopColor, m.borderLeftColor, m.borderBottomColor, m.borderRightColor])
         .toEqual(["#123456", "#123456", "#123456", "#123456"]);
      expect(caption()).toBe("Line style and colour apply to: All sides.");
      expect(el.querySelector("[data-test=border-style-dropdown] .line-style-THIN_LINE")).not.toBeNull();
   });

   it("[19] the default object (four empty styles) previews only the frame", async () => {
      const { el } = await renderPanel(model());

      expect(el.querySelectorAll("[data-edge]")).toHaveLength(0);
   });

   it("[20] style None: the dropdown reads None and the side has no preview line", async () => {
      const { el, radio, user, refresh } = await renderPanel(model(["0", null, null, null]));
      await user.click(radio("top"));
      refresh();

      expect(plain(el.querySelector("[data-test=border-style-dropdown] .line-label")!.textContent))
         .toBe("None");
      expect(el.querySelectorAll("[data-edge]")).toHaveLength(0);
   });

   it("[21] an unknown style: the preview draws a line, the dropdown reads None, nothing changes",
      async () => {
         const thinThin = String(StyleConstants.THIN_THIN_LINE);
         const m = model([thinThin, null, null, null]);
         const { el, radio, user, refresh } = await renderPanel(m);
         await user.click(radio("top"));
         refresh();

         expect(Array.from(el.querySelectorAll("[data-edge]")).map(e => e.getAttribute("data-edge")))
            .toEqual(["top"]);
         expect(plain(el.querySelector("[data-test=border-style-dropdown] .line-label")!.textContent))
            .toBe("None");
         expect(m.borderTopStyle).toBe(thinThin);
      });

   it("[4] the preview draws no colour of the user's: its lines carry no inline colour", async () => {
      const { el } = await renderPanel(model([THIN, THIN, THIN, THIN],
                                             ["#FF0000", "#FF0000", "#FF0000", "#FF0000"]));
      const box = el.querySelector(".border-popup__preview")!;

      expect(box.querySelectorAll("[data-edge]")).toHaveLength(4);
      expect(box.innerHTML.toLowerCase()).not.toContain("ff0000");
      expect(box.querySelector("canvas")).toBeNull();
      expect(el.querySelector("canvas")).toBeNull();
   });

   it("[24] there is no colour chip and no tooltip in the pane", async () => {
      const { el } = await renderPanel();

      expect(el.querySelector("[title]:not(.fp-footer .btn-primary)")).toBeNull();
   });
});

describe("Border popup, unchanged writes (A, B, C)", () => {
   it("[29] a side's style and colour are written as before: Top Thin writes only the top", async () => {
      const m = model([null, null, null, null], ["#ABCDEF", "#DADADA", "#DADADA", "#DADADA"]);
      const { radio, user, el } = await renderPanel(m);
      await user.click(radio("top"));
      const style = el.querySelector<HTMLElement>("[data-test=border-style-dropdown]")!;
      await user.click(style);
      const thin = Array.from(document.querySelectorAll<HTMLElement>("li.line-style"))
         .find(li => li.querySelector(".line-style-THIN_LINE"))!;
      await user.click(thin);

      expect(m.borderTopStyle).toBe(THIN);
      expect(m.borderLeftStyle).toBeNull();
      expect(m.borderTopColor).toBe("#ABCDEF");
   });

   it("[29] Default writes four empty styles and four #DADADA colours", async () => {
      const m = model([THIN, THICK, DASH, THIN], ["#FF0000", "#00FF00", "#0000FF", "#FFFF00"]);
      const { el, user } = await renderPanel(m);
      await user.click(el.querySelector<HTMLElement>(".fp-footer .btn-default")!);

      expect([m.borderTopStyle, m.borderLeftStyle, m.borderBottomStyle, m.borderRightStyle])
         .toEqual([null, null, null, null]);
      expect([m.borderTopColor, m.borderLeftColor, m.borderBottomColor, m.borderRightColor])
         .toEqual(["#DADADA", "#DADADA", "#DADADA", "#DADADA"]);
   });

   it("[29] Apply emits onApply", async () => {
      const { el, user, comp } = await renderPanel();
      const applied = vi.fn();
      comp.onApply.subscribe(applied);
      await user.click(el.querySelector<HTMLElement>(".fp-footer .btn-primary")!);

      expect(applied).toHaveBeenCalledWith(true);
   });
});

describe("Border popup, colour popup anchor (A, B, C)", () => {
   // the cards wrapInCard puts under body: the fixture cleanup removes the panel inside one, not the
   // card, and a card left in the shared window is the first .dropdown-pane that a later spec file's
   // document.querySelector(".dropdown-pane") finds
   const cards: HTMLElement[] = [];

   afterEach(() => {
      cards.splice(0).forEach(card => card.remove());
   });

   function wrapInCard(el: HTMLElement): HTMLElement {
      const card = document.createElement("div");
      cards.push(card);
      card.className = "dropdown-pane";
      el.parentElement!.insertBefore(card, el);
      card.appendChild(el);
      return card;
   }

   it("[26] the colour popup anchors to the outer .dropdown-pane card, not the style row", async () => {
      const { el, comp, refresh, fixture } = await renderPanel();
      const card = wrapInCard(el);
      refresh();
      fixture.detectChanges();

      expect(comp.cardAnchor).toBe(card);
      const dropdown = el.querySelector("color-dropdown")!;
      expect(dropdown).not.toBeNull();
      expect(card.contains(el.querySelector(".shell-form-row"))).toBe(true);
      expect(comp.cardAnchor).not.toBe(el.querySelector(".shell-form-row"));
      expect(comp.cardAnchor).not.toBe(el.querySelector(".popup-editor__container"));
   });

   it("[26] the swatch opens the popup once a side is chosen; Escape closes only it and the " +
      "focus returns to the Colour swatch", async () => {
         const { el, user, radio, colourButton, refresh } = await renderPanel();
         wrapInCard(el);
         await user.click(radio("top"));
         refresh();
         await user.click(colourButton());
         await vi.waitFor(() => expect(document.querySelector("cp-color-pane")).not.toBeNull());

         await user.keyboard("{Escape}");
         await vi.waitFor(() => expect(document.querySelector("cp-color-pane")).toBeNull());
         await vi.waitFor(() => expect(document.activeElement).toBe(colourButton()));
         expect(el.querySelector("[role=radiogroup]")).not.toBeNull();
      });
});
