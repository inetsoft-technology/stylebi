/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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
import { NO_ERRORS_SCHEMA, provideZonelessChangeDetection } from "@angular/core";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { By } from "@angular/platform-browser";
import { provideRouter } from "@angular/router";
import { NgbModal } from "@ng-bootstrap/ng-bootstrap";
import { BehaviorSubject } from "rxjs";
import { DownloadService } from "../../../../../shared/download/download.service";
import { FullScreenService } from "../../common/services/full-screen.service";
import { ComponentTool } from "../../common/util/component-tool";
import { ViewsheetClientService } from "../../common/viewsheet-client";
import { ShowHyperlinkService } from "../../vsobjects/show-hyperlink.service";
import { FixedDropdownService } from "../../widget/fixed-dropdown/fixed-dropdown.service";
import { InteractService } from "../../widget/interact/interact.service";
import { DebounceService } from "../../widget/services/debounce.service";
import { DialogService } from "../../widget/slide-out/dialog-service.service";
import { TooltipService } from "../../widget/tooltip/tooltip.service";
import { EmbedViewerComponent } from "./embed-viewer.component";

declare const window: any;

const OVERLAY_ID = "inetsoft-viewer-overlay";

describe("EmbedViewerComponent", () => {
   let fixture: ComponentFixture<EmbedViewerComponent>;
   let component: EmbedViewerComponent;
   let connected: BehaviorSubject<boolean>;
   let debounceCallbacks: Array<() => void>;
   let debounceService: { debounce: ReturnType<typeof vi.fn> };
   let dialogService: { ngOnDestroy: ReturnType<typeof vi.fn>, container: any };
   let tooltipService: { container: any };
   let dropdownService: { container: any, allowPositionOutsideContainer: boolean };
   let fullScreenService: { fullScreenMode: boolean };
   let showHyperlinkService: { inEmbed: boolean };

   function create(inputs: { [name: string]: any } = {}): void {
      fixture = TestBed.createComponent(EmbedViewerComponent);
      component = fixture.componentInstance;

      Object.keys(inputs).forEach(name => fixture.componentRef.setInput(name, inputs[name]));
   }

   beforeEach(() => {
      connected = new BehaviorSubject<boolean>(true);
      window.inetsoftConnected = connected;
      debounceCallbacks = [];
      debounceService = {
         debounce: vi.fn((key: string, callback: () => void) => debounceCallbacks.push(callback))
      };
      dialogService = { ngOnDestroy: vi.fn(), container: null };
      tooltipService = { container: null };
      dropdownService = { container: null, allowPositionOutsideContainer: false };
      fullScreenService = { fullScreenMode: false };
      showHyperlinkService = { inEmbed: false };

      TestBed.configureTestingModule({
         providers: [
            provideZonelessChangeDetection(),
            provideRouter([]),
            { provide: ViewsheetClientService, useValue: {} },
            { provide: FullScreenService, useValue: fullScreenService },
            { provide: ShowHyperlinkService, useValue: showHyperlinkService }
         ]
      });
      // the real viewer-app, loading display and download target are covered by their own specs
      TestBed.overrideComponent(EmbedViewerComponent, {
         set: {
            imports: [],
            schemas: [NO_ERRORS_SCHEMA],
            providers: [
               { provide: DownloadService, useValue: {} },
               { provide: TooltipService, useValue: tooltipService },
               { provide: NgbModal, useValue: {} },
               { provide: DialogService, useValue: dialogService },
               { provide: FixedDropdownService, useValue: dropdownService },
               { provide: InteractService, useValue: {} },
               { provide: DebounceService, useValue: debounceService }
            ]
         }
      });
   });

   afterEach(() => {
      fixture?.destroy();
      document.getElementById(OVERLAY_ID)?.remove();
      delete window.inetsoftConnected;
      vi.useRealTimers();
      vi.restoreAllMocks();
   });

   describe("boolean inputs", () => {
      it("has the embed defaults", () => {
         create();

         expect(component.hideToolbar).toBe(true);
         expect(component.hideMiniToolbar).toBe(true);
         expect(component.globalLoadingIndicator).toBe(true);
         expect(component.hideLoadingIndicator).toBe(false);
         expect(component.scale).toBe(false);
      });

      it.each(["hideToolbar", "hideMiniToolbar", "globalLoadingIndicator",
         "hideLoadingIndicator", "scale"])("reads %s from an html attribute string", (name) => {
         create();

         // html attributes are always strings: "" is a bare attribute such as <embed-viewer scale>
         for(const [value, expected] of [[true, true], ["true", true], ["", true],
            [false, false], ["false", false], ["no", false]] as [any, boolean][])
         {
            fixture.componentRef.setInput(name, value);
            expect((component as any)[name], `${name} = ${JSON.stringify(value)}`).toBe(expected);
         }
      });
   });

   describe("hideEditActions", () => {
      const viewerAppFlag = (): any => {
         fixture.detectChanges();
         return (fixture.nativeElement.querySelector("viewer-app") as any).hideEditActions;
      };

      it("is off by default and reaches viewer-app", () => {
         create({ url: "global/dashboard" });

         expect(component.hideEditActions).toBe(false);
         expect(viewerAppFlag()).toBe(false);
      });

      it("reaches viewer-app from an html attribute string", () => {
         create({ url: "global/dashboard", hideEditActions: "true" });

         expect(component.hideEditActions).toBe(true);
         expect(viewerAppFlag()).toBe(true);
      });
   });

   describe("url", () => {
      it("opens the dashboard asset given in the url", () => {
         create({ url: "global/folder/dashboard" });
         fixture.detectChanges();

         expect(component.assetId).toBe("1^128^__NULL__^folder/dashboard");
      });

      it("always disables the parameter sheet", () => {
         create({ url: "global/dashboard" });
         fixture.detectChanges();

         expect(component.queryParams.get("disableParameterSheet")).toEqual(["true"]);
      });

      it("passes the query parameters of the url to the viewer, keeping repeated values", () => {
         create({ url: "global/dashboard?region=east&region=west&year=2024" });
         fixture.detectChanges();

         expect(component.queryParams.get("region")).toEqual(["east", "west"]);
         expect(component.queryParams.get("year")).toEqual(["2024"]);
      });

      it("scales the viewer to the screen only when scale is set", () => {
         create({ url: "global/dashboard" });
         fixture.detectChanges();
         expect(component.queryParams.has("__scaleToScreen__")).toBe(false);

         fixture.destroy();
         create({ url: "global/dashboard", scale: "" });
         fixture.detectChanges();
         expect(component.queryParams.get("__scaleToScreen__")).toEqual(["true"]);
      });

      it("does not open anything and does not wait for the connection without a url", () => {
         delete window.inetsoftConnected;
         create();

         expect(() => fixture.detectChanges()).not.toThrow();
         expect(component.assetId).toBeUndefined();
         expect(component.queryParams).toBeUndefined();
      });
   });

   // Bug #81645: EMBED_VIEWER_URL_MATCHER returns null for a url without path segments, and ngOnInit reads
   // result.posParams without a null check on result, so it throws a TypeError. The chart
   // component has the same line.
   describe("url without a path", () => {
      const urls = ["?region=east", "/", "/?region=east"];

      urls.forEach((url) => {
         it.skip(`does not fail for the url '${url}'`, () => {
            create({ url });

            expect(() => fixture.detectChanges()).not.toThrow();
            expect(component.assetId).toBeUndefined();
         });
      });
   });

   describe("connection", () => {
      beforeEach(() => vi.useFakeTimers());

      it("is connected right away when the client is already connected", () => {
         create({ url: "global/dashboard" });
         fixture.detectChanges();

         expect(component.connected).toBe(true);
         expect(component.showError).toBe(false);
      });

      it("shows an error after two seconds without a connection", () => {
         const error = vi.spyOn(console, "error").mockImplementation(() => {});
         connected.next(false);
         create({ url: "global/dashboard" });
         fixture.detectChanges();

         vi.advanceTimersByTime(1999);
         expect(component.showError).toBeFalsy();

         vi.advanceTimersByTime(1);
         expect(component.showError).toBe(true);
         expect(component.connected).toBe(false);
         expect(error).toHaveBeenCalledWith(
            "InetSoft client not connected. Please make sure to login first.");
      });

      it("shows no error when the connection arrives in time", () => {
         const error = vi.spyOn(console, "error").mockImplementation(() => {});
         connected.next(false);
         create({ url: "global/dashboard" });
         fixture.detectChanges();

         vi.advanceTimersByTime(1000);
         connected.next(true);
         vi.advanceTimersByTime(5000);

         expect(component.connected).toBe(true);
         expect(component.showError).toBe(false);
         expect(error).not.toHaveBeenCalled();
      });

      it("hides the error once the connection arrives late", () => {
         vi.spyOn(console, "error").mockImplementation(() => {});
         connected.next(false);
         create({ url: "global/dashboard" });
         fixture.detectChanges();
         vi.advanceTimersByTime(2000);
         expect(component.showError).toBe(true);

         connected.next(true);

         expect(component.connected).toBe(true);
         expect(component.showError).toBe(false);
      });
   });

   // Bug #81644: the viewer subscribes to window.inetsoftConnected in ngOnInit and never unsubscribes, and its
   // 2 s "not connected" timer is not cleared in ngOnDestroy, so a removed viewer still logs the
   // error and refreshes its destroyed view.
   describe("removed before the client is connected", () => {
      beforeEach(() => vi.useFakeTimers());

      it.skip("stops listening for the connection when destroyed", () => {
         connected.next(false);
         create({ url: "global/dashboard" });
         fixture.detectChanges();
         expect(connected.observed).toBe(true);

         fixture.destroy();

         expect(connected.observed).toBe(false);
      });

      it.skip("does not report a missing connection after it was removed", () => {
         const error = vi.spyOn(console, "error").mockImplementation(() => {});
         connected.next(false);
         create({ url: "global/dashboard" });
         fixture.detectChanges();

         vi.advanceTimersByTime(1000);
         fixture.destroy();
         vi.advanceTimersByTime(5000);

         expect(error).not.toHaveBeenCalled();
      });
   });

   describe("errors from the viewer", () => {
      beforeEach(() => {
         create();
         fixture.detectChanges();
      });

      it("shows the message and stops the loading indicator", () => {
         const error = vi.spyOn(console, "error").mockImplementation(() => {});
         component.loading = true;

         component.onEmbedError("could not open dashboard");

         expect(component.showError).toBe(true);
         expect(component.loading).toBe(false);
         expect(error).toHaveBeenCalledWith("could not open dashboard");
      });

      it("clears the error when the message is empty", () => {
         const error = vi.spyOn(console, "error").mockImplementation(() => {});
         component.showError = true;

         component.onEmbedError("");

         expect(component.showError).toBe(false);
         expect(error).not.toHaveBeenCalled();
      });
   });

   describe("loading indicator", () => {
      beforeEach(() => {
         create();
         fixture.detectChanges();
      });

      it("shows the indicator immediately when something starts loading", () => {
         component.onLoadingStateChanged({ name: "chart1", loading: true });

         expect(component.loading).toBe(true);
         expect(debounceService.debounce).not.toHaveBeenCalled();
      });

      it("keeps the indicator until the last object has finished, debouncing the hide", () => {
         // the first start shows the indicator immediately, nothing is debounced
         component.onLoadingStateChanged({ name: "chart1", loading: true });
         expect(component.loading).toBe(true);
         expect(debounceService.debounce).toHaveBeenCalledTimes(0);

         // the indicator is already showing, so every later event goes through the debounce
         component.onLoadingStateChanged({ name: "table1", loading: true });
         expect(debounceService.debounce).toHaveBeenCalledTimes(1);

         component.onLoadingStateChanged({ name: "chart1", loading: false });
         expect(debounceService.debounce).toHaveBeenCalledTimes(2);
         expect(debounceService.debounce).toHaveBeenLastCalledWith(
            "embed-viewer-loading", expect.any(Function), 500, []);
         debounceCallbacks[debounceCallbacks.length - 1]();
         expect(component.loading).toBe(true);

         component.onLoadingStateChanged({ name: "table1", loading: false });
         expect(debounceService.debounce).toHaveBeenCalledTimes(3);
         debounceCallbacks[debounceCallbacks.length - 1]();
         expect(component.loading).toBe(false);
      });

      it("ignores a finished event for an object that was never loading", () => {
         component.onLoadingStateChanged({ name: "chart1", loading: false });

         expect(component.loading).toBeFalsy();
      });
   });

   describe("overlay container", () => {
      it("creates a single overlay container in the document body", () => {
         create();
         fixture.detectChanges();

         const overlay = document.getElementById(OVERLAY_ID);
         expect(overlay).not.toBeNull();
         expect(overlay.parentElement).toBe(document.body);
         expect(component.overlayContainer).toBe(overlay);
      });

      it("reuses the overlay container of another viewer", () => {
         create();
         fixture.detectChanges();
         const first = component.overlayContainer;

         const second = TestBed.createComponent(EmbedViewerComponent);
         second.detectChanges();

         expect(second.componentInstance.overlayContainer).toBe(first);
         expect(document.querySelectorAll("#" + OVERLAY_ID).length).toBe(1);
         second.destroy();
      });

      it("shows dialogs, dropdowns and tooltips inside the overlay's wrapper (#85352)", () => {
         create();
         fixture.detectChanges();

         // the wrapper is the overlay's child, so viz-shell-dark can key on a descendant of it
         const overlay = document.getElementById(OVERLAY_ID);
         const wrapper = overlay.querySelector(":scope > .inetsoft-viewer-overlay-wrapper");
         expect(wrapper).not.toBeNull();
         expect(tooltipService.container).toBe(wrapper);
         expect(dropdownService.container).toBe(wrapper);
         expect(dropdownService.allowPositionOutsideContainer).toBe(true);
         expect(dialogService.container).toBe(wrapper);
      });

      it("keeps one wrapper when a second viewer joins the overlay", () => {
         create();
         fixture.detectChanges();
         const second = TestBed.createComponent(EmbedViewerComponent);
         second.detectChanges();

         expect(document.querySelectorAll("." + "inetsoft-viewer-overlay-wrapper").length).toBe(1);
         second.destroy();
      });
   });

   // Feature #85352
   describe("host theme and shell classes", () => {
      const state = (over: any = {}) => ({
         modern: true, density: "dense", accessible: false, darkGate: false, ...over
      });
      const hostOf = () => fixture.nativeElement as HTMLElement;
      const wrapper = () => document.querySelector("#" + OVERLAY_ID + " > .inetsoft-viewer-overlay-wrapper");
      const inner = () => hostOf().querySelector(".embed-viewer");

      it("14a: writes no class to the page body, only to the host and the overlay", () => {
         create();
         fixture.detectChanges();
         const before = document.body.className;

         component.onEmbedShellState(state({ density: "compact", accessible: true, darkGate: true }));

         expect(document.body.className).toBe(before);
         for(const el of [hostOf(), document.getElementById(OVERLAY_ID)]) {
            expect(el.classList.contains("viz-shell")).toBe(true);
            expect(el.classList.contains("viz-classic")).toBe(false);
            expect(el.classList.contains("viz-density-compact")).toBe(true);
            expect(el.classList.contains("accessible")).toBe(true);
            // no attribute: shell-dark is not written, the gate dark only moves viz-shell-dark as before
            expect(el.classList.contains("shell-dark")).toBe(false);
         }
      });

      it("B3: with no attribute the org dark gate still gives viz-shell-dark, on the wrappers", () => {
         create();
         fixture.detectChanges();

         component.onEmbedShellState(state({ darkGate: true }));

         expect(inner().classList.contains("viz-shell-dark")).toBe(true);
         expect(wrapper().classList.contains("viz-shell-dark")).toBe(true);
         expect(hostOf().classList.contains("viz-shell-dark")).toBe(false);
         expect(hostOf().classList.contains("shell-dark")).toBe(false);
      });

      it("D25: a classic gate writes viz-classic instead of viz-shell", () => {
         create();
         fixture.detectChanges();

         component.onEmbedShellState(state({ modern: false, density: null }));

         expect(hostOf().classList.contains("viz-classic")).toBe(true);
         expect(hostOf().classList.contains("viz-shell")).toBe(false);
         expect(hostOf().className).not.toContain("viz-density");
      });

      it("14c/D26: theme dark puts shell-dark on the host and the overlay, viz-shell-dark on the wrappers", () => {
         create({ theme: "Dark" });
         fixture.detectChanges();
         component.onEmbedShellState(state());

         expect(hostOf().classList.contains("shell-dark")).toBe(true);
         expect(document.getElementById(OVERLAY_ID).classList.contains("shell-dark")).toBe(true);
         expect(inner().classList.contains("viz-shell-dark")).toBe(true);
         expect(wrapper().classList.contains("viz-shell-dark")).toBe(true);
         expect(hostOf().classList.contains("viz-shell-dark")).toBe(false);
      });

      it("D8: theme light wins over a dark org gate", () => {
         create({ theme: "LIGHT" });
         fixture.detectChanges();
         component.onEmbedShellState(state({ darkGate: true }));

         expect(hostOf().classList.contains("shell-dark")).toBe(false);
         expect(inner().classList.contains("viz-shell-dark")).toBe(false);
         expect(wrapper().classList.contains("viz-shell-dark")).toBe(false);
      });

      it("7b: an unsupported theme is ignored and follows the dashboard, with the warning", () => {
         const warn = vi.spyOn(console, "warn").mockImplementation(() => {});
         create({ theme: "auto" });
         fixture.detectChanges();
         component.onEmbedShellState(state({ darkGate: true }));

         expect(warn).toHaveBeenCalledWith(
            'inetsoft element: theme="auto" is not supported; use "light" or "dark". Following the dashboard.');
         expect(hostOf().classList.contains("shell-dark")).toBe(false);
         expect(inner().classList.contains("viz-shell-dark")).toBe(true);
      });

      it("first paint: the attribute alone gives shell-dark before the dashboard says anything", () => {
         create({ theme: "dark" });
         fixture.detectChanges();

         expect(hostOf().classList.contains("shell-dark")).toBe(true);
      });

      it("8a: theme dark on a classic dashboard stays unchanged: no shell-dark, no viz-shell-dark", () => {
         create({ theme: "dark" });
         fixture.detectChanges();
         expect(hostOf().classList.contains("shell-dark")).toBe(true);

         component.onEmbedShellState(state({ modern: false, density: null }));

         expect(hostOf().classList.contains("shell-dark")).toBe(false);
         expect(document.getElementById(OVERLAY_ID).classList.contains("shell-dark")).toBe(false);
         expect(inner().classList.contains("viz-shell-dark")).toBe(false);
         expect(wrapper().classList.contains("viz-shell-dark")).toBe(false);
      });

      it("8a/C7: the real flow - viewer-app reports the theme ignored on a modern-gate classic dashboard", () => {
         create({ theme: "dark", url: "global/dashboard" });
         fixture.detectChanges();
         // the org gate is modern, so the shell state alone does not say the dashboard is classic
         component.onEmbedShellState(state({ modern: true, darkGate: false }));
         expect(hostOf().classList.contains("shell-dark")).toBe(true);

         fixture.debugElement.query(By.css("viewer-app")).triggerEventHandler("embedThemeIgnored", undefined);

         const overlay = document.getElementById(OVERLAY_ID);
         for(const el of [hostOf(), overlay]) {
            expect(el.classList.contains("shell-dark")).toBe(false);
            expect(el.hasAttribute("theme-ignored")).toBe(true);
            expect(el.classList.contains("viz-shell")).toBe(true);
         }
         expect(inner().classList.contains("viz-shell-dark")).toBe(false);
         expect(wrapper().classList.contains("viz-shell-dark")).toBe(false);

         // a later shell state does not bring the dark back
         component.onEmbedShellState(state({ modern: true, darkGate: false }));
         expect(hostOf().classList.contains("shell-dark")).toBe(false);

         // a live change clears the marker and a valid theme works again
         fixture.componentRef.setInput("theme", "light");
         fixture.detectChanges();
         expect(hostOf().hasAttribute("theme-ignored")).toBe(false);
         expect(overlay.hasAttribute("theme-ignored")).toBe(false);
         fixture.componentRef.setInput("theme", "dark");
         fixture.detectChanges();
         expect(hostOf().classList.contains("shell-dark")).toBe(true);
      });

      it("15: the shared overlay follows the viewer in use", () => {
         create({ theme: "dark" });
         fixture.detectChanges();
         component.onEmbedShellState(state());
         const overlay = document.getElementById(OVERLAY_ID);
         expect(overlay.classList.contains("shell-dark")).toBe(true);

         const second = TestBed.createComponent(EmbedViewerComponent);
         second.componentRef.setInput("theme", "light");
         second.detectChanges();
         second.componentInstance.onViewerActivated();
         expect(overlay.classList.contains("shell-dark")).toBe(false);
         expect(wrapper().classList.contains("viz-shell-dark")).toBe(false);

         component.onViewerActivated();
         expect(overlay.classList.contains("shell-dark")).toBe(true);
         expect(wrapper().classList.contains("viz-shell-dark")).toBe(true);
         second.destroy();
      });

      it("13: changing the theme on a live viewer re-creates the viewer (a new open)", () => {
         create({ url: "global/dashboard" });
         fixture.detectChanges();
         const reload = vi.spyOn(component as any, "reloadViewer");

         fixture.componentRef.setInput("theme", "dark");
         fixture.componentRef.setInput("theme", "DARK");

         expect(reload).toHaveBeenCalledTimes(1);
      });
   });

   describe("host setup and teardown", () => {
      it("tells the hyperlink service that the viewer is embedded", () => {
         create();

         expect(showHyperlinkService.inEmbed).toBe(true);
      });

      it("closes open dialogs when destroyed", () => {
         create();
         fixture.detectChanges();

         fixture.destroy();

         expect(dialogService.ngOnDestroy).toHaveBeenCalledTimes(1);
      });
   });

   describe("sizing", () => {
      beforeEach(() => {
         create();
         fixture.detectChanges();
      });

      it("uses the size reported by the viewer", () => {
         component.onViewerSizeChanged({ width: 640, height: 480 });

         expect(component.width).toBe(640);
         expect(component.height).toBe(480);
      });

      it("offsets popups by the position of the embedded viewer in the page", () => {
         component.embedViewer = {
            nativeElement: { getBoundingClientRect: () => ({ left: 100, top: 40 }) }
         } as any;

         expect(component.viewerOffsetFunc()).toEqual({
            x: 100,
            y: 40,
            width: window.innerWidth - 100,
            height: window.innerHeight - 40,
            scrollLeft: 0,
            scrollTop: 0
         });
      });

      it("provides the offset function only outside of full screen mode", () => {
         fullScreenService.fullScreenMode = false;
         expect(component.getViewerOffsetFunc()).toBe(component.viewerOffsetFunc);

         fullScreenService.fullScreenMode = true;
         expect(component.getViewerOffsetFunc()).toBeNull();
      });
   });

   describe("data tip and downloads", () => {
      beforeEach(() => {
         create();
         fixture.detectChanges();
      });

      it("tracks whether a data tip popup is visible", () => {
         component.onDataTipPopComponentVisible(true);
         expect(component.dataTipPopComponentVisible).toBe(true);

         component.onDataTipPopComponentVisible(false);
         expect(component.dataTipPopComponentVisible).toBe(false);
      });

      it("clears data tip popups when the mouse leaves the element", () => {
         const clear = vi.fn();
         component.viewerApp = { clearDataTipPopComponents: clear } as any;

         component.onMouseLeave(new MouseEvent("mouseleave"));

         expect(clear).toHaveBeenCalledTimes(1);
      });

      it("does not fail when the mouse leaves before the viewer has loaded", () => {
         component.viewerApp = undefined;

         expect(() => component.onMouseLeave(new MouseEvent("mouseleave"))).not.toThrow();
      });

      it("tells the user that the download has started", () => {
         const show = vi.spyOn(ComponentTool, "showMessageDialog").mockResolvedValue(null);

         component.downloadStarted("download/url");

         expect(show).toHaveBeenCalledTimes(1);
      });
   });
});
