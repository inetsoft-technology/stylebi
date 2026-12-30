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
import { Injectable } from "@angular/core";
import { BehaviorSubject, Observable, Subject } from "rxjs";
import { AssetEntry } from "../../../../../shared/data/asset-entry";
import { OpenLibraryAssetEvent } from "../data/open-libraryAsset-event";
import { OpenSheetEvent } from "../data/open-sheet-event";

/** Where the manager should show: a folder, and optionally one row of it to select. */
export interface DatasourcesTarget {
   /** The folder path; "" is the root. */
   path: string;
   /** The path of a data source or folder row to select in that folder. */
   select?: string;
}

/** A "New Query" request from the manager; Composer opens the query dialog for it. */
export interface DatasourcesNewQuery {
   path: string;
   /** True for a database (JDBC) source, false for a tabular one. */
   database: boolean;
   typeLabel: string;
}

/**
 * The link between the Composer sidebar tree, the Data Sources workspace tab and the manager
 * page inside it. The tree asks to show a folder or a source; Composer opens or focuses the tab;
 * the manager reports the folder it is showing so the tree can follow.
 */
@Injectable({
   providedIn: "root"
})
export class DatasourcesManagerService {
   private readonly showSubject = new Subject<DatasourcesTarget | null>();
   private readonly navigateSubject = new Subject<DatasourcesTarget>();
   private readonly folderSubject = new BehaviorSubject<string | null>(null);
   private readonly newQuerySubject = new Subject<DatasourcesNewQuery>();
   private readonly changedSubject = new Subject<void>();
   private readonly openSheetSubject = new Subject<OpenSheetEvent>();
   private readonly newWorksheetSubject = new Subject<AssetEntry | null>();
   private readonly newViewsheetSubject = new Subject<AssetEntry | null>();
   private readonly openLibraryAssetSubject = new Subject<OpenLibraryAssetEvent>();
   private readonly newTableStyleSubject = new Subject<void>();
   private readonly newScriptSubject = new Subject<void>();
   private pending: DatasourcesTarget | null = null;

   private readonly rootFolderSubject =
      new BehaviorSubject<{ kind: "worksheet" | "dashboard", path: string } | null>(null);

   /** The sidebar asks a root page for one of its folders; null: the request is taken. */
   showRootFolder(kind: "worksheet" | "dashboard", path: string): void {
      this.rootFolderSubject.next(path == null ? null : { kind, path });
   }

   get rootFolder(): Observable<{ kind: "worksheet" | "dashboard", path: string } | null> {
      return this.rootFolderSubject.asObservable();
   }

   private readonly librarySectionSubject = new BehaviorSubject<string | null>(null);

   /** The sidebar asks the Library page for a tab; null: the request is taken. */
   showLibrarySection(path: string | null): void {
      this.librarySectionSubject.next(path);
   }

   get librarySection(): Observable<string | null> {
      return this.librarySectionSubject.asObservable();
   }

   /** Open or focus the Data Sources tab, optionally at a folder / row. */
   show(target?: DatasourcesTarget): void {
      this.showSubject.next(target ?? null);
   }

   /** For the Composer main component. */
   get showRequests(): Observable<DatasourcesTarget | null> {
      return this.showSubject.asObservable();
   }

   /** Composer: the tab is being created, the manager reads this on init. */
   setPending(target: DatasourcesTarget | null): void {
      this.pending = target;
   }

   takePending(): DatasourcesTarget | null {
      const target = this.pending;
      this.pending = null;
      return target;
   }

   /** Composer: the tab exists, move the manager. */
   navigate(target: DatasourcesTarget): void {
      this.navigateSubject.next(target);
   }

   get navigation(): Observable<DatasourcesTarget> {
      return this.navigateSubject.asObservable();
   }

   /** The manager reports the folder it shows; null when it is closed. */
   reportFolder(path: string | null): void {
      this.folderSubject.next(path);
   }

   get currentFolder(): Observable<string | null> {
      return this.folderSubject.asObservable();
   }

   /** The manager created, renamed, moved or deleted something: the sidebar tree reloads. */
   notifyChanged(): void {
      this.changedSubject.next();
   }

   get changes(): Observable<void> {
      return this.changedSubject.asObservable();
   }

   requestNewQuery(request: DatasourcesNewQuery): void {
      this.newQuerySubject.next(request);
   }

   get newQueryRequests(): Observable<DatasourcesNewQuery> {
      return this.newQuerySubject.asObservable();
   }

   /** A root page opens a worksheet in its editor tab; Composer opens it. */
   requestOpenSheet(event: OpenSheetEvent): void {
      this.openSheetSubject.next(event);
   }

   get openSheetRequests(): Observable<OpenSheetEvent> {
      return this.openSheetSubject.asObservable();
   }

   /**
    * The Data Worksheets page asks for a new worksheet; Composer creates it. The folder the page
    * shows is the one the first Save As proposes.
    */
   requestNewWorksheet(folder: AssetEntry = null): void {
      this.newWorksheetSubject.next(folder);
   }

   get newWorksheetRequests(): Observable<AssetEntry | null> {
      return this.newWorksheetSubject.asObservable();
   }

   /**
    * The Dashboards page asks for a new dashboard; Composer opens the new-dashboard dialog, and
    * the folder travels through it to the first Save As.
    */
   requestNewViewsheet(folder: AssetEntry = null): void {
      this.newViewsheetSubject.next(folder);
   }

   get newViewsheetRequests(): Observable<AssetEntry | null> {
      return this.newViewsheetSubject.asObservable();
   }

   /** The Library page opens a script or a table style in its editor tab; Composer opens it. */
   requestOpenLibraryAsset(event: OpenLibraryAssetEvent): void {
      this.openLibraryAssetSubject.next(event);
   }

   get openLibraryAssetRequests(): Observable<OpenLibraryAssetEvent> {
      return this.openLibraryAssetSubject.asObservable();
   }

   /** The Library page asks for a new table style, as the tree's New Table Style does. */
   requestNewTableStyle(): void {
      this.newTableStyleSubject.next();
   }

   get newTableStyleRequests(): Observable<void> {
      return this.newTableStyleSubject.asObservable();
   }

   /** The Library page asks for a new script function, as the tree's New Script Function does. */
   requestNewScript(): void {
      this.newScriptSubject.next();
   }

   get newScriptRequests(): Observable<void> {
      return this.newScriptSubject.asObservable();
   }
}
