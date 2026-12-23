import { HttpClient } from "@angular/common/http";
import { Injectable } from "@angular/core";
import { Observable, Subject } from "rxjs";
import { filter, take } from "rxjs/operators";
import { WizDashboard } from "../../../data/vs/wizDashboard";
import { WizAvailabilityService } from "./wiz-availability.service";

@Injectable({
   providedIn: "root"
})
export class WizService {
   showingWiz: boolean = false;
   wizComposer: boolean = false;
   wizVizIds: string[] = [];
   sheetAgentPairingEnabled: boolean = false;
   private _openVisualization = new Subject<{value?: string, standaloneVisualization?: boolean}>();
   private _showVisualization = new Subject<WizDashboard>();
   private _saveVisualization = new Subject<WizDashboard>();
   private _exitVisualization = new Subject<void>();
   private _refreshFilters = new Subject<void>();
   private _refreshTree = new Subject<void>();

   constructor(private http: HttpClient, availability: WizAvailabilityService) {
      // Only a server with the wiz service has this endpoint (wiz migration D34). The Composer
      // learns that before this service is created, so the request goes out from here as it
      // always did; a viewer learns it from the viewsheet info and sends it then.
      availability.available$.pipe(filter(available => available), take(1)).subscribe(() => {
         this.http.get<{enabled: boolean}>("../api/wiz/pairing/feature").subscribe({
            next: (res) => this.sheetAgentPairingEnabled = availability.pairingEnabled = res.enabled,
            error: () => this.sheetAgentPairingEnabled = availability.pairingEnabled = false,
         });
      });
   }

   get openVisualization(): Observable<{value?: string, standaloneVisualization?: boolean}> {
      return this._openVisualization.asObservable();
   }

   onOpenVisualization(value?: string, standaloneVisualization?: boolean) {
      return this._openVisualization.next({value, standaloneVisualization});
   }

   get showVisualization(): Observable<WizDashboard> {
      return this._showVisualization.asObservable();
   }

   onShowVisualization(vs: WizDashboard): void {
      this._showVisualization.next(vs);
   }

   get saveVisualization(): Observable<WizDashboard> {
      return this._saveVisualization.asObservable();
   }

   onSaveVisualization(vs: WizDashboard): void {
      this._saveVisualization.next(vs);
   }

   get exitVisualization(): Observable<void> {
      return this._exitVisualization.asObservable();
   }

   onExitVisualization(): void {
      this._exitVisualization.next();
   }

   get refreshFilters(): Observable<void> {
      return this._refreshFilters.asObservable();
   }

   onRefreshFilters(): void {
      this._refreshFilters.next();
   }

   get refreshTree(): Observable<void> {
      return this._refreshTree.asObservable();
   }

   onRefreshTree(): void {
      this._refreshTree.next();
   }
}
