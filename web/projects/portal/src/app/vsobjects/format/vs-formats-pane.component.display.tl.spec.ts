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
 * VSFormatsPane — Pass 3: Display / Labels / Conditional Visibility
 *
 * Risk-first coverage:
 *   Group 1  [Risk 3]  — isFormattingDisabled(): formatEnabled=false; VSTab/VSLine; viewer=true no asm;
 *                         chart editable; viewer=false no asm
 *   Group 2  [Risk 2]  — isFormatDisabled(): VSViewsheet/Thermometer; viewer=true; plain VSText
 *   Group 3  [Risk 2]  — getBorderLabel(): main look all-null styles → Default; any non-null → Custom\n *   Group 3b [Risk 3]  — getBorderLabel(): the modern summary (#84170), table of the issue
 *   Group 4  [Risk 1]  — updateFormat(): debounce+emit contract
 *   Group 5  [Risk 1]  — getColorLabel(): dynamic passthrough vs static label
 *   Group 6  [baseline] — closeFormat(): onCloseFormat emits ""
 *   Group 7  [baseline] — getCSSLabel(): None / cssID-only / cssClass-only / both
 *   Group 8  [baseline] — showPresenter(): table+row / table+title / VSText / no asm
 *   Group 9  [baseline] — getFormat(): delegates to FormatTool.getFormatString
 *
 * Confirmed bugs (it.fails): none
 *
 * Suspected bugs (header only): none
 *
 * In scope this pass:
 *   getFormat(), getColorLabel(), closeFormat(), isFormatDisabled(), updateFormat(),
 *   getBorderLabel(), isFormattingDisabled(), getCSSLabel(), showPresenter()
 */

import { FormatTool } from "../../common/util/format-tool";
import { FormatInfoModel } from "../../common/data/format-info-model";
import { TestUtils } from "../../common/test/test-utils";
import { DEBOUNCE_MOCK, resetMocks, renderComponent } from "./vs-formats-pane.test-fixtures";

beforeEach(() => resetMocks());

// ---------------------------------------------------------------------------
// Group 1 — isFormattingDisabled() [Risk 3]
// ---------------------------------------------------------------------------

describe("VSFormatsPane — isFormattingDisabled()", () => {
   // 🔁 Regression-sensitive: formatEnabled=false must short-circuit even when focused assemblies
   // could otherwise allow formatting.
   it("should return true when format.formatEnabled is false", async () => {
      const format = { ...TestUtils.createMockVSObjectFormatInfoModel(), formatEnabled: false };
      const { comp } = await renderComponent({ format });

      expect(comp.isFormattingDisabled()).toBe(true);
   });

   it("should return true when a VSTab assembly is focused", async () => {
      const { comp } = await renderComponent();
      comp.focusedAssemblies = [TestUtils.createMockVSObjectModel("VSTab", "tab1")];

      expect(comp.isFormattingDisabled()).toBe(true);
   });

   it("should return true when a VSLine assembly is focused", async () => {
      const { comp } = await renderComponent();
      comp.focusedAssemblies = [TestUtils.createMockVSObjectModel("VSLine", "line1")];

      expect(comp.isFormattingDisabled()).toBe(true);
   });

   it("should return false when viewer=true and no assemblies are focused", async () => {
      const { comp } = await renderComponent({ viewer: true });
      // no focusedAssemblies → falls through to !this.viewer = false

      expect(comp.isFormattingDisabled()).toBe(false);
   });

   // Chart with no VO selection → isChartEditableSelected() returns true → formatting enabled.
   it("should return false when a chart assembly is editable (no VO selected)", async () => {
      const { comp } = await renderComponent();
      // createMockVSChartModel has chartSelection=null → isNonEditableChartVOSelected=false
      comp.focusedAssemblies = [TestUtils.createMockVSChartModel("chart1")];

      expect(comp.isFormattingDisabled()).toBe(false);
   });

   it("should return true when viewer=false and no assemblies are focused", async () => {
      const { comp } = await renderComponent({ viewer: false });

      expect(comp.isFormattingDisabled()).toBe(true);
   });
});

// ---------------------------------------------------------------------------
// Group 2 — isFormatDisabled() [Risk 2]
// ---------------------------------------------------------------------------

describe("VSFormatsPane — isFormatDisabled()", () => {
   it("should return true when a VSViewsheet assembly is focused", async () => {
      const { comp } = await renderComponent();
      comp.focusedAssemblies = [TestUtils.createMockVSObjectModel("VSViewsheet", "vs1")];

      expect(comp.isFormatDisabled()).toBe(true);
   });

   it("should return true when a VSThermometer assembly is focused", async () => {
      const { comp } = await renderComponent();
      comp.focusedAssemblies = [TestUtils.createMockVSObjectModel("VSThermometer", "therm1")];

      expect(comp.isFormatDisabled()).toBe(true);
   });

   it("should return true when viewer=true and no assemblies are focused", async () => {
      const { comp } = await renderComponent({ viewer: true });

      expect(comp.isFormatDisabled()).toBe(true);
   });

   it("should return false when a VSText assembly is focused (viewer=false)", async () => {
      const { comp } = await renderComponent({ viewer: false });
      comp.focusedAssemblies = [TestUtils.createMockVSObjectModel("VSText", "text1")];

      expect(comp.isFormatDisabled()).toBe(false);
   });
});

// ---------------------------------------------------------------------------
// Group 3 — getBorderLabel() [Risk 2]
// ---------------------------------------------------------------------------

describe("VSFormatsPane — getBorderLabel(), main look", () => {
   // Modern visualization off: Default or Custom only, as on the main look (#84170 criterion 25)
   beforeEach(() => document.body.classList.remove("viz-shell"));

   it("should return Default when all four border styles are null", async () => {
      const format = {
         ...TestUtils.createMockVSObjectFormatInfoModel(),
         borderTopStyle: null,
         borderLeftStyle: null,
         borderBottomStyle: null,
         borderRightStyle: null,
      };
      const { comp } = await renderComponent({ format });

      expect(comp.getBorderLabel()).toBe("_#(js:Default)");
   });

   it("should return Custom when any border style is non-null", async () => {
      const format = {
         ...TestUtils.createMockVSObjectFormatInfoModel(),
         borderTopStyle: "DASHED",
         borderLeftStyle: null,
         borderBottomStyle: null,
         borderRightStyle: null,
      };
      const { comp } = await renderComponent({ format });

      expect(comp.getBorderLabel()).toBe("_#(js:Custom)");
   });

   // Empty string is not null: the default mock has borderTopStyle="" which counts as Custom.
   it("should return Custom when border styles are empty strings (not null)", async () => {
      // default mock has borderTopStyle: "" which is != null
      const { comp } = await renderComponent();

      expect(comp.getBorderLabel()).toBe("_#(js:Custom)");
   });

   it("should keep Custom for styles the modern summary would name", async () => {
      const format = {
         ...TestUtils.createMockVSObjectFormatInfoModel(),
         borderTopStyle: "4097", borderLeftStyle: "4097",
         borderBottomStyle: "4097", borderRightStyle: "4097",
      };
      const { comp } = await renderComponent({ format });

      expect(comp.getBorderLabel()).toBe("_#(js:Custom)");
   });
});

// ---------------------------------------------------------------------------
// Group 3b — getBorderLabel(), the modern summary (#84170 criteria 23-25)
// ---------------------------------------------------------------------------

describe("VSFormatsPane — getBorderLabel(), modern summary", () => {
   beforeEach(() => document.body.classList.add("viz-shell"));
   afterEach(() => document.body.classList.remove("viz-shell"));

   // the message text the catalog would give (unit tests do not localize); "Border Double" is the
   // key of the word Double (the existing key Double reads "Double - Decimal(HiRes)")
   const CATALOG: Record<string, string> = { "Border Double": "Double" };
   const plain = (text: string): string => {
      let out = text;
      let prev: string;

      do {
         prev = out;
         out = out.replace(/_#\((?:js:)?([^()]*)\)/g, (_m, id) => CATALOG[id] ?? id);
      }
      while(out !== prev);

      return out;
   };

   const SAME = ["#DADADA", "#DADADA", "#DADADA", "#DADADA"];
   // styles and colours in the order top, right, bottom, left
   const labelOf = async (styles: (string | null)[], colors: string[] = SAME) => {
      const format = {
         ...TestUtils.createMockVSObjectFormatInfoModel(),
         borderTopStyle: styles[0], borderRightStyle: styles[1],
         borderBottomStyle: styles[2], borderLeftStyle: styles[3],
         borderTopColor: colors[0], borderRightColor: colors[1],
         borderBottomColor: colors[2], borderLeftColor: colors[3],
      };
      const { comp } = await renderComponent({ format });
      return plain(comp.getBorderLabel());
   };

   it.each([
      ["all four empty", [null, null, null, null], SAME, "Default"],
      ["all four empty strings", ["", "", "", ""], SAME, "Default"],
      ["all four \"0\"", ["0", "0", "0", "0"], SAME, "None"],
      ["four Thin, equal colours", ["4097", "4097", "4097", "4097"], SAME, "All sides · Thin"],
      ["four distinct styles", ["4097", "4098", "4099", "4145"], SAME, "All sides · Mixed styles"],
      ["four Thin, different colours", ["4097", "4097", "4097", "4097"],
         ["#FF0000", "#00FF00", "#0000FF", "#FFFF00"], "All sides · Mixed colours"],
      ["Top and Bottom Thin", ["4097", null, "4097", null], SAME, "Top, Bottom · Thin"],
      ["Top Thin and Left Thick", ["4097", null, null, "4099"], SAME, "Top, Left · Mixed"],
      ["Top with an unknown style", ["528384", null, null, null], SAME, "Top · Custom line"],
      ["order is Top, Right, Bottom, Left", ["4097", "4097", "4097", null], SAME,
         "Top, Right, Bottom · Thin"],
      ["Left alone, Dashed", [null, null, null, "4145"], SAME, "Left · Dashed"],
      ["a Right line next to a \"0\" side", ["0", "8195", null, null], SAME, "Right · Double"],
   ])("[23] %s reads %s", async (_name, styles, colors, expected) => {
      expect(await labelOf(styles as (string | null)[], colors as string[])).toBe(expected);
   });

   it.each([
      ["4097", "Thin"], ["4098", "Medium"], ["4099", "Thick"], ["8195", "Double"],
      ["4113", "Dotted"], ["4145", "Dashed"], ["4193", "Medium dash"], ["4241", "Large dash"],
   ])("[23] style %s is named %s", async (style, word) => {
      expect(await labelOf([style, null, null, null])).toBe(`Top · ${word}`);
   });

   it("[23] reads only: the summary never rewrites the saved values", async () => {
      const format = {
         ...TestUtils.createMockVSObjectFormatInfoModel(),
         borderTopStyle: "528384", borderLeftStyle: null, borderBottomStyle: null,
         borderRightStyle: null,
      };
      const before = JSON.stringify(format);
      const { comp } = await renderComponent({ format });
      comp.getBorderLabel();

      expect(JSON.stringify(format)).toBe(before);
   });
});

// ---------------------------------------------------------------------------
// Group 4 — updateFormat() [Risk 1]
// ---------------------------------------------------------------------------

describe("VSFormatsPane — updateFormat()", () => {
   it("should call debounce with the vsId-scoped key and 50 ms delay", async () => {
      const { comp } = await renderComponent({ vsId: "vs-abc" });

      comp.updateFormat();

      expect(DEBOUNCE_MOCK.debounce).toHaveBeenCalledWith(
         "UpdateVSFormat.vs-abc",
         expect.any(Function),
         50,
      );
   });

   it("should emit the current format object via onChangeFormat when debounce fires", async () => {
      const format = TestUtils.createMockVSObjectFormatInfoModel();
      const { comp } = await renderComponent({ vsId: "vs-abc", format });
      const emitted: FormatInfoModel[] = [];
      comp.onChangeFormat.subscribe((v: FormatInfoModel) => emitted.push(v));

      comp.updateFormat();

      expect(emitted[0]).toBe(format);
   });
});

// ---------------------------------------------------------------------------
// Group 5 — getColorLabel() [Risk 1]
// ---------------------------------------------------------------------------

describe("VSFormatsPane — getColorLabel()", () => {
   it("should return the value as-is when it is a dynamic variable ($)", async () => {
      const { comp } = await renderComponent();

      expect(comp.getColorLabel("$myVariable")).toBe("$myVariable");
   });

   it("should return the value as-is when it is a dynamic expression (=)", async () => {
      const { comp } = await renderComponent();

      expect(comp.getColorLabel("=SomeExpr()")).toBe("=SomeExpr()");
   });

   it("should return the Static label when the value is a plain color", async () => {
      const { comp } = await renderComponent();

      expect(comp.getColorLabel("Static")).toBe("_#(js:Static)");
   });
});

// ---------------------------------------------------------------------------
// Group 6 — closeFormat() [baseline]
// ---------------------------------------------------------------------------

describe("VSFormatsPane — closeFormat()", () => {
   it("should emit an empty string on onCloseFormat", async () => {
      const { comp } = await renderComponent();
      const emitted: string[] = [];
      comp.onCloseFormat.subscribe((v: string) => emitted.push(v));

      comp.closeFormat({} as MouseEvent);

      expect(emitted).toEqual([""]);
   });
});

// ---------------------------------------------------------------------------
// Group 7 — getCSSLabel() [baseline]
// ---------------------------------------------------------------------------

describe("VSFormatsPane — getCSSLabel()", () => {
   it("should return None when cssID and cssClass are both absent", async () => {
      // default mock: cssID=null, cssClass=""
      // Note: cssClass="" is treated as falsy here, unlike borderTopStyle=""
      // which getBorderLabel() treats as non-null and returns "Custom" (see Group 3).
      const { comp } = await renderComponent();

      expect(comp.getCSSLabel()).toBe("_#(js:None)");
   });

   it("should return the cssID-prefixed string when only cssID is set", async () => {
      const format = { ...TestUtils.createMockVSObjectFormatInfoModel(), cssID: "myId", cssClass: "" };
      const { comp } = await renderComponent({ format });

      expect(comp.getCSSLabel()).toBe("#myId ");
   });

   it("should return the cssClass-prefixed string when only cssClass is set", async () => {
      const format = { ...TestUtils.createMockVSObjectFormatInfoModel(), cssID: null, cssClass: "myClass" };
      const { comp } = await renderComponent({ format });

      expect(comp.getCSSLabel()).toBe(".myClass");
   });

   it("should combine cssID and cssClass when both are set", async () => {
      const format = { ...TestUtils.createMockVSObjectFormatInfoModel(), cssID: "myId", cssClass: "myClass" };
      const { comp } = await renderComponent({ format });

      expect(comp.getCSSLabel()).toBe("#myId .myClass");
   });
});

// ---------------------------------------------------------------------------
// Group 8 — showPresenter() [baseline]
// ---------------------------------------------------------------------------

describe("VSFormatsPane — showPresenter()", () => {
   it("should return true for a VSTable with a selected row (no title selected)", async () => {
      const { comp } = await renderComponent();
      const table = TestUtils.createMockVSTableModel("table1");
      // default: firstSelectedRow=0 >= 0, titleSelected=undefined (falsy)
      comp.focusedAssemblies = [table];

      expect(comp.showPresenter()).toBe(true);
   });

   it("should return false for a VSTable when the title row is selected", async () => {
      const { comp } = await renderComponent();
      const table = { ...TestUtils.createMockVSTableModel("table1"), titleSelected: true };
      comp.focusedAssemblies = [table];

      expect(comp.showPresenter()).toBe(false);
   });

   it("should return true for a VSText assembly", async () => {
      const { comp } = await renderComponent();
      comp.focusedAssemblies = [TestUtils.createMockVSObjectModel("VSText", "text1")];

      expect(comp.showPresenter()).toBe(true);
   });

   it("should return false when no assemblies are focused", async () => {
      const { comp } = await renderComponent();
      // _focusedAssemblies is null by default

      expect(comp.showPresenter()).toBe(false);
   });
});

// ---------------------------------------------------------------------------
// Group 9 — getFormat() [baseline]
// ---------------------------------------------------------------------------

describe("VSFormatsPane — getFormat()", () => {
   it("should delegate to FormatTool.getFormatString and return its result", async () => {
      const format = TestUtils.createMockVSObjectFormatInfoModel();
      const { comp } = await renderComponent({ format });
      const spy = vi.spyOn(FormatTool, "getFormatString").mockReturnValue("DATE");
      try {
         expect(comp.getFormat()).toBe("DATE");
      } finally {
         spy.mockRestore();
      }
   });
});
