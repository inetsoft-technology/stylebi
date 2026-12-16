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

import { TestBed } from "@angular/core/testing";
import { NoopAnimationsModule } from "@angular/platform-browser/animations";
import { PresentationAISettingsModel } from "./presentation-ai-settings-model";
import { PresentationAISettingsViewComponent } from "./presentation-ai-settings-view.component";

/**
 * The wiz settings of the AI Integration card (wiz migration D33) are shown only when the server
 * sends them: a server with the wiz service always sends both keys (a missing URL as null), a
 * community server sends neither, and then the card shows only its own settings.
 */
describe("PresentationAISettingsViewComponent — wiz settings", () => {
   const COMMUNITY: PresentationAISettingsModel = {
      aiAssistantVisible: true,
      chatAppInternalUrl: "http://chat:3000",
      chatAppServerUrl: "https://chat.example.com",
      chatAppTitle: "Assistant",
      chatAppVendorName: "Vendor",
      chatAppLogoUrl: null,
   } as PresentationAISettingsModel;

   function renderCard(model: PresentationAISettingsModel): HTMLElement {
      TestBed.configureTestingModule({
         imports: [NoopAnimationsModule, PresentationAISettingsViewComponent]
      });
      const fixture = TestBed.createComponent(PresentationAISettingsViewComponent);
      fixture.componentInstance.model = model;
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
   }

   function labels(element: HTMLElement): string[] {
      return Array.from(element.querySelectorAll("mat-checkbox, mat-label"))
         .map(e => e.textContent.trim());
   }

   it("shows only the community settings when the server sends no wiz keys", () => {
      const element = renderCard({ ...COMMUNITY });

      expect(labels(element)).toEqual([
         "_#(ai.assistant.visible)",
         "_#(AI Assistant Internal URL)",
         "_#(AI Assistant Server URL)",
         "_#(AI Assistant Title)",
         "_#(AI Assistant Vendor Name)",
         "_#(AI Assistant Logo URL)",
      ]);
      expect(element.textContent).not.toContain("wiz");
   });

   it("shows the wiz settings when the server sends them, a missing URL included", () => {
      const element = renderCard({ ...COMMUNITY, wizPortalVisible: false, wizServiceUrl: null });

      expect(labels(element)).toContain("_#(wiz.portal.visible)");
      expect(labels(element)).toContain("_#(Wiz Service URL)");
   });

   it("does not add wiz keys to a community model it sends back", () => {
      TestBed.configureTestingModule({
         imports: [NoopAnimationsModule, PresentationAISettingsViewComponent]
      });
      const fixture = TestBed.createComponent(PresentationAISettingsViewComponent);
      const model = { ...COMMUNITY };
      fixture.componentInstance.model = model;
      const emitted: any[] = [];
      fixture.componentInstance.modelChanged.subscribe(change => emitted.push(change.model));
      fixture.detectChanges();

      fixture.componentInstance.emitModel();

      expect(Object.keys(emitted[0]).sort()).toEqual(Object.keys(COMMUNITY).sort());
   });
});
