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
/*
 * Feature #85352: the host page's theme attribute on the six embedded elements (criteria D7, D8,
 * D15-D17, D19, 7a, 7b, 8a, 8b, 11, 13). Built off the prototype, as embed-crosstab.component.spec.ts
 * does, so the open request and the attribute handling are tested without the websocket wiring.
 */
import { EmbedChartComponent } from "./chart/embed-chart.component";
import { EmbedCrosstabComponent } from "./crosstab/embed-crosstab.component";
import { EmbedGaugeComponent } from "./gauge/embed-gauge.component";
import { EmbedImageComponent } from "./image/embed-image.component";
import { EmbedTableComponent } from "./table/embed-table.component";
import { EmbedTextComponent } from "./text/embed-text.component";
import { EMBED_THEME_CLASSIC_WARNING, EMBED_THEME_RUNTIME_ID_WARNING, EmbedTheme, parseEmbedTheme } from "./embed-theme";

const INVALID = (v: string) =>
   `inetsoft element: theme="${v}" is not supported; use "light" or "dark". Following the dashboard.`;

describe("embed theme helper", () => {
   afterEach(() => vi.restoreAllMocks());

   it("7a/D8: light and dark are accepted ignoring case", () => {
      expect(parseEmbedTheme("dark")).toBe("dark");
      expect(parseEmbedTheme("Dark")).toBe("dark");
      expect(parseEmbedTheme("LIGHT")).toBe("light");
      expect(parseEmbedTheme(" light ")).toBe("light");
   });

   it("7b: anything else is not a theme", () => {
      for(const v of ["auto", "blue", "", null, undefined]) {
         expect(parseEmbedTheme(v as any)).toBeNull();
      }
   });

   it("the three warning texts are exact", () => {
      expect(EMBED_THEME_CLASSIC_WARNING).toBe(
         "inetsoft element: theme ignored; the dashboard has no modern look; modernize it to use theme.");
      expect(EMBED_THEME_RUNTIME_ID_WARNING).toBe(
         "inetsoft element: theme ignored; theme is ignored for an element attached to an open runtime.");
   });

   it("7b/D15: an unsupported value warns with the value as written, an absent or empty one does not", () => {
      const warn = vi.spyOn(console, "warn").mockImplementation(() => {});
      const theme = new EmbedTheme();

      expect(theme.set("auto")).toBe(false);
      expect(theme.set("Blue")).toBe(false);
      expect(warn.mock.calls).toEqual([[INVALID("auto")], [INVALID("Blue")]]);

      warn.mockClear();
      theme.set(null);
      theme.set("");
      expect(warn).not.toHaveBeenCalled();
      expect(theme.value).toBeNull();
   });

   it("a valid value reports a change only when the effective theme changes", () => {
      const theme = new EmbedTheme();
      expect(theme.set("dark")).toBe(true);
      expect(theme.set("DARK")).toBe(false);
      expect(theme.set("light")).toBe(true);
      expect(theme.set(null)).toBe(true);
   });
});

const KINDS: [string, any][] = [
   ["chart", EmbedChartComponent], ["crosstab", EmbedCrosstabComponent],
   ["table", EmbedTableComponent], ["gauge", EmbedGaugeComponent],
   ["image", EmbedImageComponent], ["text", EmbedTextComponent]
];

describe.each(KINDS)("Embed %s theme attribute", (kind, Cls) => {
   let component: any;
   let opens: any[];
   let closes: number;

   beforeEach(() => {
      opens = [];
      closes = 0;
      component = Object.create(Cls.prototype);
      component.assetId = "1^128^__NULL__^a";
      component.assemblyName = "Obj1";
      component.queryParams = {};
      component.appSize = { width: 540, height: 300 };
      component.setAppSize = () => {};
      component.onResize = () => {};
      component.viewsheetClient = {
         sendEvent: (dest: string, event: any) => {
            if(dest === "/events/open") {
               opens.push(event);
            }
            else if(dest.endsWith("/close")) {
               closes++;
            }
         },
         sendOpenEvent: (dest: string, event: any) => opens.push(event),
         closeWhenRuntimeIdKnown: () => closes++,
         runtimeId: null
      };
      component._hideChartTitle = false;
      component.embedTheme = new EmbedTheme();
      component.themeOpenSent = false;
      component.themeReopenPending = false;
      vi.spyOn(console, "warn").mockImplementation(() => {});
   });

   afterEach(() => vi.restoreAllMocks());

   it("D19/D7: passes the attribute in the open request, normalised", () => {
      component.theme = "Dark";
      component.openViewsheet0();

      expect(opens).toHaveLength(1);
      expect(opens[0].embedTheme).toBe("dark");
      expect(component.theme).toBe("dark");
   });

   it("11: no attribute sends none", () => {
      component.openViewsheet0();
      expect(opens[0].embedTheme).toBeNull();
      expect(console.warn).not.toHaveBeenCalled();
   });

   it("7b: an unsupported value is not sent and warns", () => {
      component.theme = "auto";
      component.openViewsheet0();

      expect(opens[0].embedTheme).toBeNull();
      expect(console.warn).toHaveBeenCalledWith(INVALID("auto"));
   });

   it("8b: an element attached by runtime id warns and does not reopen", () => {
      component.inputRuntimeId = "rt-x";
      component.theme = "dark";

      expect(console.warn).toHaveBeenCalledWith(EMBED_THEME_RUNTIME_ID_WARNING);
      expect(opens).toHaveLength(0);
      expect(closes).toBe(0);
   });

   it("8a: the classic warning comes from the open reply's flag", () => {
      component.processSetRuntimeIdCommand({ runtimeId: "rt1", permissions: [] });
      expect(console.warn).not.toHaveBeenCalled();

      component.processSetRuntimeIdCommand({ runtimeId: "rt2", permissions: [], themeIgnoredClassic: true });
      expect(console.warn).toHaveBeenCalledWith(EMBED_THEME_CLASSIC_WARNING);
   });

   it("8a: once the theme is reported ignored (classic), the host carries theme-ignored; a changed theme clears it", () => {
      const host = document.createElement("div");
      component.elementRef = { nativeElement: host };
      component.theme = "dark";
      component.openViewsheet0();
      expect(host.hasAttribute("theme-ignored")).toBe(false);

      component.processSetRuntimeIdCommand({ runtimeId: "rt1", permissions: [], themeIgnoredClassic: true });
      expect(host.hasAttribute("theme-ignored")).toBe(true);

      // same effective value: still ignored
      component.theme = "DARK";
      expect(host.hasAttribute("theme-ignored")).toBe(true);

      // live change: the marker is cleared so a valid theme can work again
      component.theme = "light";
      expect(host.hasAttribute("theme-ignored")).toBe(false);
   });

   it("8a: a reply without the flag leaves the host unmarked", () => {
      const host = document.createElement("div");
      component.elementRef = { nativeElement: host };
      component.theme = "dark";
      component.processSetRuntimeIdCommand({ runtimeId: "rt1", permissions: [], themeIgnoredClassic: false });
      expect(host.hasAttribute("theme-ignored")).toBe(false);
   });

   it("8b: an element attached by runtime id marks the host ignored", () => {
      const host = document.createElement("div");
      component.elementRef = { nativeElement: host };
      component.inputRuntimeId = "rt-x";
      component.theme = "dark";
      expect(host.hasAttribute("theme-ignored")).toBe(true);
   });

   it("13: changing the attribute on an open element releases the old runtime and opens a new one", () => {
      component.theme = "dark";
      component.openViewsheet0();
      component.runtimeId = "rt-old";
      component.viewsheetClient.runtimeId = "rt-old";
      opens.length = 0;

      component.theme = "light";

      expect(closes).toBe(1);
      expect(opens).toHaveLength(1);
      expect(opens[0].embedTheme).toBe("light");
      expect(component.runtimeId).toBeNull();

      // removing the attribute opens once more, with none
      component.runtimeId = "rt-new";
      opens.length = 0;
      component.theme = null;
      expect(closes).toBe(2);
      expect(opens[0].embedTheme).toBeNull();
   });

   it("13: the same effective value does not reopen", () => {
      component.theme = "dark";
      component.openViewsheet0();
      component.runtimeId = "rt-old";
      opens.length = 0;

      component.theme = "DARK";

      expect(closes).toBe(0);
      expect(opens).toHaveLength(0);
   });

   it("13: a change before the open is sent only changes what the open will send", () => {
      component.theme = "dark";
      component.theme = "light";

      expect(opens).toHaveLength(0);
      expect(closes).toBe(0);
      component.openViewsheet0();
      expect(opens[0].embedTheme).toBe("light");
   });

   it("13: a change while the open is in flight replaces that runtime once its id arrives", () => {
      component.theme = "dark";
      component.openViewsheet0();
      opens.length = 0;

      component.theme = "light";
      expect(opens).toHaveLength(0);

      component.processSetRuntimeIdCommand({ runtimeId: "rt-first", permissions: [] });

      expect(closes).toBe(1);
      expect(opens).toHaveLength(1);
      expect(opens[0].embedTheme).toBe("light");
   });
});
