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
 * LinearColorPane — single pass
 *
 * Risk-first coverage:
 *   Group 1 [Risk 2] — ngOnInit/resetEditors: capture originalFrame and emit onChangeColorFrame
 *   Group 2 [Risk 2] — setBrewerColor/get*HueModel: map frame clazz to brewer category getters
 *   Group 3 [Risk 2] — switchColorModel: gradient css preservation and heat model switch
 *   Group 4 [Risk 2] — syncColors: copy from/to colors when gradient frame selected
 *   Group 5 [Risk 1] — isSelectedFrame/gmodel: selected frame exposes live frame reference
 *   Group 6 [Risk 3] — hiddenFrames filtering: modern-mark chart hides legacy ramps but never
 *     the currently selected one (hide-never-remove)
 *   Group 7 [Risk 3] — flat house rows under a modern mark: each row checks and switches its ramp
 *
 * HTTP: MSW inline server.use() for GET ../api/composer/chart/hiddenlinearframes; a beforeEach
 *   default returns [] so Groups 1-5 (which don't care about hiding) see every ramp offered.
 *
 * Out of scope:
 *   apply output — template-only emit, no component method entry point
 */

import { provideHttpClient } from "@angular/common/http";
import { By } from "@angular/platform-browser";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { render, screen, waitFor } from "@testing-library/angular";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { server } from "@test-mocks/server";
import * as V from "../../../../common/data/visual-frame-model";
import { LinearColorDropdown } from "./linear-color-dropdown.component";
import { LinearColorPane } from "./linear-color-pane.component";

const RESET_DEFAULT = "_#(Reset to Default)";
const CUSTOM = "_#(Custom)";
const SINGLE_HUE = "_#(Single Hue)";
const MULTI_HUE = "_#(Multi-Hue)";
const DIVERGING = "_#(Diverging)";
const HEAT = "_#(Heat)";

const HIDDEN_LINEAR_FRAMES_URI = "*/api/composer/chart/hiddenlinearframes";

const SINGLE_HUE_HIDDEN = [
   "BluesColorModel", "GreensColorModel", "GreysColorModel",
   "OrangesColorModel", "PurplesColorModel", "RedsColorModel",
];
const DIVERGING_HIDDEN = [
   "BrBGColorModel", "PiYGColorModel", "PRGnColorModel", "PuOrColorModel",
   "RdBuColorModel", "RdGyColorModel", "RdYlGnColorModel", "SpectralColorModel", "RdYlBuColorModel",
];
const MULTI_HUE_HIDDEN = [
   "BuGnColorModel", "BuPuColorModel", "GnBuColorModel", "OrRdColorModel", "PuBuColorModel",
   "PuBuGnColorModel", "PuRdColorModel", "RdPuColorModel", "YlGnBuColorModel", "YlGnColorModel",
   "YlOrBrColorModel", "YlOrRdColorModel",
];
const ALL_HIDDEN = [
   ...SINGLE_HUE_HIDDEN, ...DIVERGING_HIDDEN, ...MULTI_HUE_HIDDEN, "HeatColorModel"
];
const TEAL = "_#(Teal)";
const AMBER = "_#(Amber)";
const VARIANCE = "_#(Variance)";

beforeEach(() => {
   server.use(http.get(HIDDEN_LINEAR_FRAMES_URI, () => HttpResponse.json([])));
});

async function renderPane(frame?: V.ColorFrameModel, props: Record<string, unknown> = {}) {
   return render(LinearColorPane, {
      providers: [
         provideHttpClient(),
         { provide: NgbModal, useValue: {} },
      ],
      componentProperties: { ...(frame ? { frame } : {}), ...props }
   });
}

function dropdowns(fixture: any): LinearColorDropdown[] {
   return fixture.debugElement.queryAll(By.directive(LinearColorDropdown))
      .map((de: any) => de.componentInstance as LinearColorDropdown);
}

function gradientEditorButtons(container: HTMLElement): HTMLButtonElement[] {
   return Array.from(container.querySelectorAll("gradient-color-editor static-color-editor button"));
}

function radioByLabel(label: string): HTMLInputElement {
   return screen.getByLabelText(label) as HTMLInputElement;
}

describe("LinearColorPane — ngOnInit and resetEditors [Group 1, Risk 2]", () => {
   it("should snapshot original frame and emit on init", async () => {
      const frame = new V.GradientColorModel();
      frame.fromColor = "#111111";
      frame.toColor = "#222222";
      const changed = vi.fn();
      const { fixture } = await render(LinearColorPane, {
         componentProperties: { frame },
         detectChangesOnRender: false
      });
      fixture.componentInstance.onChangeColorFrame.subscribe(changed);
      fixture.detectChanges();

      const comp = fixture.componentInstance as any;
      expect(comp.isSelectedFrame(comp.gradientModel)).toBe(true);
      expect(changed).toHaveBeenCalledWith(frame);
      expect(comp.originalFrame).toBe(frame);
   });

   it("should restore original frame and re-emit on resetEditors", async () => {
      const frame = new V.BluesColorModel();
      const changed = vi.fn();
      const { fixture, container } = await renderPane(frame);
      fixture.componentInstance.onChangeColorFrame.subscribe(changed);
      changed.mockClear();

      await userEvent.click(radioByLabel(HEAT));
      await userEvent.click(screen.getByTitle(RESET_DEFAULT));
      fixture.detectChanges();

      expect(radioByLabel(SINGLE_HUE)).toBeChecked();
      expect(changed).toHaveBeenCalled();
      expect(container.querySelector("linear-color-dropdown")).toBeTruthy();
   });
});

describe("LinearColorPane — brewer model getters [Group 2, Risk 2]", () => {
   it("should classify single-hue brewer frames", async () => {
      await renderPane(new V.BluesColorModel());

      expect(radioByLabel(SINGLE_HUE)).toBeChecked();
   });

   it("should classify multi-hue brewer frames", async () => {
      await renderPane(new V.BuGnColorModel());
      expect(radioByLabel(MULTI_HUE)).toBeChecked();
   });

   it("should classify diverging brewer frames", async () => {
      await renderPane(new V.BrBGColorModel());
      expect(radioByLabel(DIVERGING)).toBeChecked();
   });
});

describe("LinearColorPane — switchColorModel [Group 3, Risk 2]", () => {
   // 🔁 Regression-sensitive: Bug #19192 — custom gradient colors must survive model switch
   it("should preserve css gradient endpoints when switching back to gradient model", async () => {
      const frame = new V.GradientColorModel();
      frame.cssFromColor = "#d84d3f";
      frame.cssToColor = "#008000";
      const { fixture } = await renderPane(frame);

      fixture.componentInstance.switchColorModel(fixture.componentInstance.heatModel.clazz);
      fixture.componentInstance.switchColorModel(fixture.componentInstance.gradientModel.clazz);
      fixture.detectChanges();

      const gradient = fixture.componentInstance.frame as V.GradientColorModel;
      expect(gradient.cssFromColor).toBe("#d84d3f");
      expect(gradient.cssToColor).toBe("#008000");
      expect(radioByLabel(CUSTOM)).toBeChecked();
   });

   it("should switch to heat color model", async () => {
      const changed = vi.fn();
      const { fixture } = await renderPane(new V.GradientColorModel());
      fixture.componentInstance.onChangeColorFrame.subscribe(changed);

      await userEvent.click(radioByLabel(HEAT));

      expect(radioByLabel(HEAT)).toBeChecked();
      expect(changed).toHaveBeenCalled();
   });

   it("should mark a ramp model changed when the author picks it", async () => {
      const emitted: V.ColorFrameModel[] = [];
      const { fixture } = await renderPane(new V.GradientColorModel());
      fixture.componentInstance.onChangeColorFrame.subscribe((f: V.ColorFrameModel) => emitted.push(f));

      fixture.componentInstance.switchColorModel(fixture.componentInstance.TealColorModel.clazz);

      const frame = emitted[emitted.length - 1];
      expect(frame.clazz).toBe(fixture.componentInstance.TealColorModel.clazz);
      expect(frame.changed).toBe(true);
   });

   it("should not mark the gradient model changed", async () => {
      const emitted: V.ColorFrameModel[] = [];
      const { fixture } = await renderPane(new V.TealColorModel());
      fixture.componentInstance.onChangeColorFrame.subscribe((f: V.ColorFrameModel) => emitted.push(f));

      fixture.componentInstance.switchColorModel(fixture.componentInstance.gradientModel.clazz);

      const frame = emitted[emitted.length - 1];
      expect(frame.clazz).toBe(fixture.componentInstance.gradientModel.clazz);
      expect(frame.changed).toBe(false);
   });
});

describe("LinearColorPane — syncColors [Group 4, Risk 2]", () => {
   it("should copy frame endpoints into gradient editor model", async () => {
      const frame = new V.GradientColorModel();
      frame.fromColor = "#aaaaaa";
      frame.toColor = "#bbbbbb";
      const { fixture, container } = await renderPane(frame);

      fixture.componentInstance.syncColors(false);
      fixture.detectChanges();

      const buttons = gradientEditorButtons(container);
      expect(buttons[0]?.style.background).toMatch(/rgb\(170, 170, 170\)|#aaaaaa/i);
      expect(buttons[1]?.style.background).toMatch(/rgb\(187, 187, 187\)|#bbbbbb/i);
   });
});

describe("LinearColorPane — isSelectedFrame and gmodel [Group 5, Risk 1]", () => {
   it("should expose live frame through gmodel when gradient is selected", async () => {
      const { fixture } = await renderPane(new V.GradientColorModel());
      const comp = fixture.componentInstance as any;

      expect(comp.isSelectedFrame(comp.gradientModel)).toBe(true);
      expect(comp.gmodel).toBe(comp.frame);
   });

   it("should return editor gradient model when another frame type is selected", async () => {
      const { fixture } = await renderPane(new V.BluesColorModel());
      const comp = fixture.componentInstance as any;

      expect(comp.isSelectedFrame(comp.gradientModel)).toBe(false);
      expect(comp.gmodel).toBe(comp.gradientModel);
   });
});

describe("LinearColorPane — hiddenFrames filtering [Group 6, Risk 3]", () => {
   it("should list the house ramps as flat rows and drop the family rows under a modern mark", async () => {
      server.use(
         http.get(HIDDEN_LINEAR_FRAMES_URI, () => HttpResponse.json(ALL_HIDDEN))
      );
      const { fixture } = await renderPane(new V.GradientColorModel(),
         { vsId: "vs1", assemblyName: "Chart1" });

      await waitFor(() => {
         expect(fixture.componentInstance.hiddenFrames).toEqual(ALL_HIDDEN);
      });
      fixture.detectChanges();

      expect(dropdowns(fixture)).toHaveLength(0);
      expect(radioByLabel(CUSTOM)).toBeInTheDocument();
      expect(radioByLabel(TEAL)).toBeInTheDocument();
      expect(radioByLabel(AMBER)).toBeInTheDocument();
      expect(radioByLabel(VARIANCE)).toBeInTheDocument();
      expect(screen.queryByLabelText(SINGLE_HUE)).toBeNull();
      expect(screen.queryByLabelText(MULTI_HUE)).toBeNull();
      expect(screen.queryByLabelText(DIVERGING)).toBeNull();
      expect(screen.queryByLabelText(HEAT)).toBeNull();
   });

   it("should offer every ramp and render every row when nothing is hidden", async () => {
      const { fixture } = await renderPane(new V.GradientColorModel(),
         { vsId: "vs1", assemblyName: "Chart1" });

      await waitFor(() => {
         expect(fixture.componentInstance.hiddenFrames).toEqual([]);
      });
      fixture.detectChanges();

      const [singleHueDropdown, multiHueDropdown, divergingDropdown] = dropdowns(fixture);
      expect(singleHueDropdown.colorFrames).toHaveLength(8);
      expect(multiHueDropdown.colorFrames).toHaveLength(12);
      expect(divergingDropdown.colorFrames).toHaveLength(10);
      expect(screen.getByLabelText(HEAT)).toBeInTheDocument();
      expect(screen.queryByLabelText(TEAL)).toBeNull();
   });

   it("should keep a hidden ramp offered and selected when the frame is already on it", async () => {
      server.use(
         http.get(HIDDEN_LINEAR_FRAMES_URI, () => HttpResponse.json(ALL_HIDDEN))
      );
      const { fixture } = await renderPane(new V.SpectralColorModel(),
         { vsId: "vs1", assemblyName: "Chart1" });

      await waitFor(() => {
         expect(fixture.componentInstance.hiddenFrames).toEqual(ALL_HIDDEN);
      });
      fixture.detectChanges();

      // the family layout stays, minus the emptied Multi-Hue column
      const [singleHueDropdown, divergingDropdown] = dropdowns(fixture);
      expect(singleHueDropdown.colorFrames).toEqual(["AmberColorModel", "TealColorModel"]);
      expect(divergingDropdown.colorFrames).toContain("SpectralColorModel");
      expect(divergingDropdown.colorFrame).toBe("SpectralColorModel");
      expect(radioByLabel(DIVERGING)).toBeChecked();
      expect(screen.queryByLabelText(MULTI_HUE)).toBeNull();
   });

   it("should keep the Multi-Hue column and its ramp selected when the frame is already on one",
      async () => {
         server.use(
            http.get(HIDDEN_LINEAR_FRAMES_URI, () => HttpResponse.json(ALL_HIDDEN))
         );
         const { fixture } = await renderPane(new V.BuGnColorModel(),
            { vsId: "vs1", assemblyName: "Chart1" });

         await waitFor(() => {
            expect(fixture.componentInstance.hiddenFrames).toEqual(ALL_HIDDEN);
         });
         fixture.detectChanges();

         const [, multiHueDropdown] = dropdowns(fixture);
         expect(multiHueDropdown.colorFrames).toEqual(["BuGnColorModel"]);
         expect(multiHueDropdown.colorFrame).toBe("BuGnColorModel");
         expect(radioByLabel(MULTI_HUE)).toBeChecked();
      });

   // the Heat row is a radio and a fixed image rather than a dropdown entry, so it has no
   // family list to keep it in - without its own escape a chart on Heat under a modern mark
   // would leave all four radios unchecked and no route back
   it("should keep the Heat row rendered and checked when the frame is already on Heat", async () => {
      server.use(
         http.get(HIDDEN_LINEAR_FRAMES_URI, () => HttpResponse.json(ALL_HIDDEN))
      );
      const { fixture, container } = await renderPane(new V.HeatColorModel(),
         { vsId: "vs1", assemblyName: "Chart1" });

      await waitFor(() => {
         expect(fixture.componentInstance.hiddenFrames).toEqual(ALL_HIDDEN);
      });
      fixture.detectChanges();

      expect(screen.getByLabelText(HEAT)).toBeInTheDocument();
      expect(radioByLabel(HEAT)).toBeChecked();

      // the row's width toggle reads the same getter, so it cannot drift from the row itself
      const divergingHost =
         container.querySelectorAll("linear-color-dropdown")[1].parentElement;
      expect(divergingHost.classList.contains("col-4")).toBe(true);
      expect(divergingHost.classList.contains("col-10")).toBe(false);
   });
});

describe("LinearColorPane — flat house rows under a modern mark [Group 7, Risk 3]", () => {
   async function renderModern(frame: V.ColorFrameModel) {
      server.use(
         http.get(HIDDEN_LINEAR_FRAMES_URI, () => HttpResponse.json(ALL_HIDDEN))
      );
      const result = await renderPane(frame, { vsId: "vs1", assemblyName: "Chart1" });

      await waitFor(() => {
         expect(result.fixture.componentInstance.hiddenFrames).toEqual(ALL_HIDDEN);
      });
      result.fixture.detectChanges();
      return result;
   }

   it("should check the row of the house ramp the frame is on", async () => {
      await renderModern(new V.VarianceColorModel());

      expect(radioByLabel(VARIANCE)).toBeChecked();
      expect(radioByLabel(TEAL)).not.toBeChecked();
      expect(radioByLabel(AMBER)).not.toBeChecked();
   });

   it("should switch to Amber when its row is clicked", async () => {
      const { fixture } = await renderModern(new V.TealColorModel());
      expect(radioByLabel(TEAL)).toBeChecked();

      await userEvent.click(radioByLabel(AMBER));
      fixture.detectChanges();

      expect(fixture.componentInstance.frame.clazz).toMatch(/\.AmberColorModel$/);
      expect(radioByLabel(AMBER)).toBeChecked();
   });

   it("should switch to Variance when its row is clicked", async () => {
      const { fixture } = await renderModern(new V.TealColorModel());

      await userEvent.click(radioByLabel(VARIANCE));
      fixture.detectChanges();

      expect(fixture.componentInstance.frame.clazz).toMatch(/\.VarianceColorModel$/);
      expect(radioByLabel(VARIANCE)).toBeChecked();
   });

   it("should return to the flat rows once a chart on a hidden ramp picks a house ramp", async () => {
      const { fixture } = await renderModern(new V.SpectralColorModel());
      expect(dropdowns(fixture).length).toBeGreaterThan(0);

      fixture.componentInstance.switchColorModel(fixture.componentInstance.TealColorModel.clazz);
      fixture.detectChanges();
      // ngModel writes a new radio's checked state on a later tick
      await fixture.whenStable();
      fixture.detectChanges();

      expect(dropdowns(fixture)).toHaveLength(0);
      expect(radioByLabel(TEAL)).toBeChecked();
   });
});

describe("LinearColorPane — Custom ramp blend [Group 8, Risk 3]", () => {
   const SMOOTH = "_#(Smooth blend)";

   function smoothOf(fixture: any): boolean {
      return (fixture.componentInstance.frame as V.GradientColorModel).smooth;
   }

   it("should start a new Custom ramp smooth under a modern mark", async () => {
      server.use(http.get(HIDDEN_LINEAR_FRAMES_URI, () => HttpResponse.json(ALL_HIDDEN)));
      const { fixture } = await renderPane(new V.TealColorModel(),
         { vsId: "vs1", assemblyName: "Chart1" });
      await waitFor(() => {
         expect(fixture.componentInstance.hiddenFrames).toEqual(ALL_HIDDEN);
      });

      fixture.componentInstance.switchColorModel(fixture.componentInstance.gradientModel.clazz);

      expect(smoothOf(fixture)).toBe(true);
   });

   it("should start a new Custom ramp classic when nothing is hidden", async () => {
      const { fixture } = await renderPane(new V.BluesColorModel(),
         { vsId: "vs1", assemblyName: "Chart1" });

      fixture.componentInstance.switchColorModel(fixture.componentInstance.gradientModel.clazz);

      expect(smoothOf(fixture)).toBe(false);
   });

   it("should keep the blend of a Custom ramp the chart already holds", async () => {
      server.use(http.get(HIDDEN_LINEAR_FRAMES_URI, () => HttpResponse.json(ALL_HIDDEN)));
      const saved = new V.GradientColorModel();
      saved.smooth = false;
      const { fixture } = await renderPane(saved, { vsId: "vs1", assemblyName: "Chart1" });
      await waitFor(() => {
         expect(fixture.componentInstance.hiddenFrames).toEqual(ALL_HIDDEN);
      });

      fixture.componentInstance.switchColorModel(fixture.componentInstance.TealColorModel.clazz);
      fixture.componentInstance.switchColorModel(fixture.componentInstance.gradientModel.clazz);

      expect(smoothOf(fixture)).toBe(false);
   });

   it("should show the checkbox checked for a smooth ramp and emit when it is cleared", async () => {
      const saved = new V.GradientColorModel();
      saved.smooth = true;
      const emitted: V.ColorFrameModel[] = [];
      const { fixture } = await renderPane(saved);
      fixture.componentInstance.onChangeColorFrame.subscribe((f: V.ColorFrameModel) => emitted.push(f));
      await fixture.whenStable();
      fixture.detectChanges();

      expect(radioByLabel(SMOOTH)).toBeChecked();

      await userEvent.click(radioByLabel(SMOOTH));

      expect(smoothOf(fixture)).toBe(false);
      expect((emitted[emitted.length - 1] as V.GradientColorModel).smooth).toBe(false);
   });

   it("should disable the checkbox while another ramp is selected", async () => {
      await renderPane(new V.BluesColorModel());

      expect(radioByLabel(SMOOTH)).toBeDisabled();
   });
});

// ---------------------------------------------------------------------------
// The modern dialog and the main dialog it replaces, by the organization's modern switch
// ---------------------------------------------------------------------------

describe("LinearColorPane — the modern dialog [shell switch on]", () => {
   beforeEach(() => document.body.classList.add("viz-shell"));
   afterEach(() => document.body.classList.remove("viz-shell"));

   async function renderModern(frame: V.ColorFrameModel) {
      server.use(
         http.get(HIDDEN_LINEAR_FRAMES_URI, () => HttpResponse.json(ALL_HIDDEN))
      );
      const result = await renderPane(frame, { vsId: "vs1", assemblyName: "Chart1" });

      await waitFor(() => {
         expect(result.fixture.componentInstance.hiddenFrames).toEqual(ALL_HIDDEN);
      });
      result.fixture.detectChanges();
      return result;
   }

   it("should have the shell of the dimension color dialog and not the main layout", async () => {
      const { container } = await renderModern(new V.TealColorModel());

      expect(container.querySelector(".linear-pane")).not.toBeNull();
      expect(container.querySelector(".popup-editor__container")).toBeNull();
   });

   it("should ring the strip of the house ramp the frame is on, and only that one", async () => {
      const { container, fixture } = await renderModern(new V.VarianceColorModel());
      const ringed = () => Array.from(container.querySelectorAll(".linear-pane__strip--selected img"))
         .map(i => i.getAttribute("src"));

      expect(ringed()).toEqual(["assets/Variance.png"]);

      await userEvent.click(radioByLabel(TEAL));
      fixture.detectChanges();

      expect(ringed()).toEqual(["assets/Teal.png"]);
   });

   it("should choose a ramp from its strip as well as from its radio", async () => {
      const { container, fixture } = await renderModern(new V.TealColorModel());

      await userEvent.click(container.querySelector('.linear-pane__strip img[src="assets/Amber.png"]'));
      fixture.detectChanges();

      expect(fixture.componentInstance.frame.clazz).toMatch(/\.AmberColorModel$/);
   });

   it("should end with Reset to Default and Apply, like the dimension color dialog", async () => {
      const { fixture, container } = await renderModern(new V.TealColorModel());
      const applied: boolean[] = [];
      fixture.componentInstance.apply.subscribe((v: boolean) => applied.push(v));

      const footer = container.querySelector(".linear-pane__footer");
      expect(Array.from(footer.querySelectorAll("button")).map(b => b.textContent.trim()))
         .toEqual(["_#(Reset to Default)", "_#(Apply)"]);

      await userEvent.click(screen.getByTitle("_#(Apply)"));

      expect(applied).toEqual([false]);
   });

   it("should have no bare reset and close icons at the top", async () => {
      const { container } = await renderModern(new V.TealColorModel());

      expect(container.querySelector(".reset-icon, .close-icon")).toBeNull();
   });

   it("should lay the family rows out in the same shell when nothing is hidden", async () => {
      const { container } = await renderPane(new V.BluesColorModel());

      expect(container.querySelector(".linear-pane")).not.toBeNull();
      expect(container.querySelectorAll(".linear-pane__row").length).toBeGreaterThanOrEqual(4);
      expect(radioByLabel(HEAT)).toBeInTheDocument();
   });
});

describe("LinearColorPane — the main dialog [shell switch off]", () => {
   it("should keep the main layout: the 650px editor with the reset and close icons, no footer", async () => {
      const { container } = await renderPane(new V.BluesColorModel());

      expect(container.querySelector(".popup-editor__container")).not.toBeNull();
      expect(container.querySelector(".popup-editor__button-group .reset-icon")).not.toBeNull();
      expect(container.querySelector(".popup-editor__button-group .close-icon")).not.toBeNull();
      expect(container.querySelector(".linear-pane, .linear-pane__footer")).toBeNull();
   });
});

// ---------------------------------------------------------------------------
// Issue #83363: a dark contour's Teal drawn mirrored, and the click rules on a marked contour
// ---------------------------------------------------------------------------

describe("LinearColorPane - dark contour Teal [#83363]", () => {
   beforeEach(() => document.body.classList.add("viz-shell"));
   afterEach(() => document.body.classList.remove("viz-shell"));

   async function renderContour(frame: V.ColorFrameModel, props: Record<string, unknown> = {}) {
      server.use(
         http.get(HIDDEN_LINEAR_FRAMES_URI, () => HttpResponse.json(ALL_HIDDEN))
      );
      const result = await renderPane(frame, { vsId: "vs1", assemblyName: "Chart1", ...props });

      await waitFor(() => {
         expect(result.fixture.componentInstance.hiddenFrames).toEqual(ALL_HIDDEN);
      });
      result.fixture.detectChanges();
      return result;
   }

   function tealStrip(container: HTMLElement): HTMLElement {
      return container.querySelector('.linear-pane__strip img[src="assets/Teal.png"]').parentElement;
   }

   function reversedStrips(container: HTMLElement): string[] {
      return Array.from(container.querySelectorAll(".linear-pane__strip--reversed img"))
         .map(i => i.getAttribute("src"));
   }

   function flaggedTeal(): V.TealColorModel {
      const teal = new V.TealColorModel();
      teal.darkDirection = true;
      return teal;
   }

   function emissions(fixture: any): V.ColorFrameModel[] {
      const emitted: V.ColorFrameModel[] = [];
      fixture.componentInstance.onChangeColorFrame.subscribe((f: V.ColorFrameModel) => emitted.push(f));
      return emitted;
   }

   const DARK = { contourModern: true, darkContour: true };
   const LIGHT = { contourModern: true, darkContour: false };

   // AC10a: the current flagged Teal is mirrored; the ring stays on the strip
   it("mirrors the current flagged Teal of a dark contour, on the image only", async () => {
      const { container } = await renderContour(flaggedTeal(), DARK);
      const strip = tealStrip(container);

      expect(strip.classList.contains("linear-pane__strip--reversed")).toBe(true);
      expect(strip.classList.contains("linear-pane__strip--selected")).toBe(true);
      expect(reversedStrips(container)).toEqual(["assets/Teal.png"]);
   });

   // AC10b: Teal is not current, its row is mirrored
   it("mirrors the Teal row when Teal is not the current ramp", async () => {
      const { container } = await renderContour(new V.AmberColorModel(), DARK);

      expect(reversedStrips(container)).toEqual(["assets/Teal.png"]);
      expect(tealStrip(container).classList.contains("linear-pane__strip--selected")).toBe(false);
   });

   // AC10c: not mirrored for an unflagged or author Teal, a light contour or a light surface
   it("does not mirror an unflagged current Teal", async () => {
      const { container } = await renderContour(new V.TealColorModel(), DARK);
      expect(reversedStrips(container)).toEqual([]);
   });

   it("does not mirror an author Teal", async () => {
      const author = new V.TealColorModel();
      author.changed = true;
      const { container } = await renderContour(author, DARK);
      expect(reversedStrips(container)).toEqual([]);
   });

   it("does not mirror a light contour or one over a light surface", async () => {
      const { container } = await renderContour(flaggedTeal(), LIGHT);
      expect(reversedStrips(container)).toEqual([]);
   });

   // AC11: a Teal pick from another ramp emits changed=false and darkDirection=true, dark and light
   it.each([["dark", DARK], ["light", LIGHT]])(
      "emits an unchanged Teal with the dark direction when Teal is picked (%s)",
      async (_name, props) => {
         const { fixture, container } = await renderContour(new V.AmberColorModel(), props);
         const emitted = emissions(fixture);

         await userEvent.click(radioByLabel(TEAL));
         fixture.detectChanges();

         const last = emitted[emitted.length - 1];
         expect(last.clazz).toMatch(/\.TealColorModel$/);
         expect(last.changed).toBe(false);
         expect(last.darkDirection).toBe(true);
         expect(reversedStrips(container)).toEqual(props.darkContour ? ["assets/Teal.png"] : []);
      });

   // AC11: clicking the current ramp by radio or strip emits nothing
   it("emits nothing when the current ramp is clicked by its radio or its strip", async () => {
      const frame = flaggedTeal();
      const { fixture, container } = await renderContour(frame, DARK);
      const emitted = emissions(fixture);

      await userEvent.click(radioByLabel(TEAL));
      await userEvent.click(container.querySelector('.linear-pane__strip img[src="assets/Teal.png"]'));
      fixture.detectChanges();

      expect(emitted).toEqual([]);
      expect(fixture.componentInstance.frame).toBe(frame);
   });

   // AC11: another ramp is an author pick
   it("emits a changed frame when another ramp is picked", async () => {
      const { fixture } = await renderContour(flaggedTeal(), DARK);
      const emitted = emissions(fixture);

      await userEvent.click(radioByLabel(AMBER));

      const last = emitted[emitted.length - 1];
      expect(last.clazz).toMatch(/\.AmberColorModel$/);
      expect(last.changed).toBe(true);
      expect(last.darkDirection).toBeFalsy();
   });

   // AC10d: family layout with an author Blues current
   it("in the family layout, re-clicking Blues emits nothing, Teal is mirrored and its pick emits Teal", async () => {
      const blues = new V.BluesColorModel();
      blues.changed = true;
      const { fixture } = await renderContour(blues, DARK);
      const single = dropdowns(fixture)[0];
      expect(single.colorFrame).toBe("BluesColorModel");
      expect(single.reversedFrame).toBe("TealColorModel");

      const emitted = emissions(fixture);
      single.colorFrameChange.emit("BluesColorModel");
      expect(emitted).toEqual([]);

      single.colorFrameChange.emit("TealColorModel");
      const last = emitted[emitted.length - 1];
      expect(last.clazz).toMatch(/\.TealColorModel$/);
      expect(last.changed).toBe(false);
      expect(last.darkDirection).toBe(true);
   });

   // AC12: with the shell switch off the main markup is unchanged and unmirrored, the clicks follow
   // the chart's mark
   it("keeps the main markup unmirrored with the shell switch off, and the click rules", async () => {
      document.body.classList.remove("viz-shell");
      const frame = flaggedTeal();
      const { fixture, container } = await renderContour(frame, DARK);
      const emitted = emissions(fixture);

      expect(container.querySelector(".popup-editor__container")).not.toBeNull();
      expect(container.querySelector('[class*="reversed"]')).toBeNull();
      expect(container.querySelector('.color-strip img[src="assets/Teal.png"]').getAttribute("class"))
         .toBeNull();

      await userEvent.click(radioByLabel(TEAL));
      expect(emitted).toEqual([]);

      await userEvent.click(radioByLabel(AMBER));
      await userEvent.click(radioByLabel(TEAL));
      const last = emitted[emitted.length - 1];
      expect(last.changed).toBe(false);
      expect(last.darkDirection).toBe(true);
      expect(container.querySelector('[class*="reversed"]')).toBeNull();
   });

   // AC11 / AC26: a host without contourModern and a classic contour work as today
   it("works as today for a host without contourModern and for a classic contour", async () => {
      const { fixture } = await renderContour(new V.TealColorModel());
      const emitted = emissions(fixture);

      await userEvent.click(radioByLabel(AMBER));
      await userEvent.click(radioByLabel(TEAL));
      const last = emitted[emitted.length - 1];
      expect(last.clazz).toMatch(/\.TealColorModel$/);
      expect(last.changed).toBe(true);
      expect(last.darkDirection).toBeFalsy();

      // a re-click still emits, as today
      const before = emitted.length;
      fixture.componentInstance.switchColorModel(fixture.componentInstance.TealColorModel.clazz);
      expect(emitted.length).toBe(before + 1);
   });

   // AC11: Reset to Default behaves as today, the original frame comes back
   it("restores the original frame on Reset to Default", async () => {
      const frame = new V.TealColorModel();
      const { fixture } = await renderContour(frame, DARK);
      const emitted = emissions(fixture);

      await userEvent.click(radioByLabel(AMBER));
      await userEvent.click(screen.getByTitle(RESET_DEFAULT));

      expect(fixture.componentInstance.frame).toBe(frame);
      expect(emitted[emitted.length - 1]).toBe(frame);
   });
});

describe("LinearColorDropdown - mirrored menu thumbnail [#83363]", () => {
   it("mirrors only the thumbnail named by reversedFrame", async () => {
      const { container, fixture } = await render(LinearColorDropdown, {
         componentProperties: {
            colorFrames: ["AmberColorModel", "TealColorModel"],
            colorFrame: "BluesColorModel",
            reversedFrame: "TealColorModel"
         }
      });

      expect(container.querySelector("button img").classList.contains("color-thumbnail--reversed"))
         .toBe(false);

      await userEvent.click(container.querySelector("button"));
      fixture.detectChanges();

      await waitFor(() => {
         expect(document.querySelector('.thumbnail-item img[src="assets/Teal.png"]')).not.toBeNull();
      });
      expect(document.querySelector('.thumbnail-item img[src="assets/Teal.png"]').classList
         .contains("color-thumbnail--reversed")).toBe(true);
      expect(document.querySelector('.thumbnail-item img[src="assets/Amber.png"]').classList
         .contains("color-thumbnail--reversed")).toBe(false);
   });
});

// ---------------------------------------------------------------------------
// Feature #85036: a dark chart's pane shows Teal and Amber with the dark stops
// ---------------------------------------------------------------------------

describe("LinearColorPane - dark ramps [#85036]", () => {
   afterEach(() => document.body.classList.remove("viz-shell"));

   async function renderDark(frame: V.ColorFrameModel, shell: boolean, darkRamp: boolean) {
      document.body.classList.toggle("viz-shell", shell);
      server.use(
         http.get(HIDDEN_LINEAR_FRAMES_URI, () => HttpResponse.json(ALL_HIDDEN))
      );
      const result = await renderPane(frame, { vsId: "vs1", assemblyName: "Chart1", darkRamp });

      await waitFor(() => {
         expect(result.fixture.componentInstance.hiddenFrames).toEqual(ALL_HIDDEN);
      });
      result.fixture.detectChanges();
      return result;
   }

   function rampImages(container: HTMLElement, shell: boolean): string[] {
      return Array.from(container.querySelectorAll(`${shell ? ".linear-pane__strip" : ".color-strip"} img`))
         .map(i => i.getAttribute("src"));
   }

   for(const shell of [true, false]) {
      it(`shows the dark swatches in the rows, before and after a pick (shell ${shell})`, async () => {
         const { container, fixture } = await renderDark(new V.VarianceColorModel(), shell, true);
         const dark = ["assets/Teal_dark.png", "assets/Amber_dark.png", "assets/Variance.png"];
         expect(rampImages(container, shell)).toEqual(dark);

         await userEvent.click(radioByLabel(AMBER));
         fixture.detectChanges();
         expect(radioByLabel(AMBER)).toBeChecked();
         expect(rampImages(container, shell)).toEqual(dark);
      });

      it(`shows today's swatches without the input (shell ${shell})`, async () => {
         const { container } = await renderDark(new V.TealColorModel(), shell, false);
         expect(rampImages(container, shell))
            .toEqual(["assets/Teal.png", "assets/Amber.png", "assets/Variance.png"]);
      });

      it(`tells the single-hue dropdown in the family layout (shell ${shell})`, async () => {
         const { fixture } = await renderDark(new V.BluesColorModel(), shell, true);
         const single = dropdowns(fixture)[0];
         expect(single.colorFrames).toContain("TealColorModel");
         expect(single.dark).toBe(true);
         expect(single.getSrc("TealColorModel")).toBe("assets/Teal_dark.png");
         expect(single.getSrc("AmberColorModel")).toBe("assets/Amber_dark.png");
         expect(single.getSrc("BluesColorModel")).toBe("assets/Blues.png");
      });
   }
});
