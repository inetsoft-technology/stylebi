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
import { BreakpointObserver } from "@angular/cdk/layout";
import { HttpClient, HttpErrorResponse } from "@angular/common/http";
import { Component, OnInit, ViewChild } from "@angular/core";
import { MatDialog } from "@angular/material/dialog";
import { forkJoin, Observable, of } from "rxjs";
import { map } from "rxjs/operators";
import { CommonKVModel } from "../../../../../../portal/src/app/common/data/common-kv-model";
import { DownloadService } from "../../../../../../shared/download/download.service";
import { Tool } from "../../../../../../shared/util/tool";
import { ErrorHandlerService } from "../../../common/util/error/error-handler.service";
import { MessageDialog, MessageDialogType } from "../../../common/util/message-dialog";
import { ContextHelp } from "../../../context-help";
import { PageHeaderService } from "../../../page-header/page-header.service";
import { Searchable } from "../../../searchable";
import { Secured } from "../../../secured";
import { AddThemeDialogComponent } from "./add-theme-dialog/add-theme-dialog.component";
import { CustomThemeModel } from "./custom-theme-model";
import { ThemeEditorViewComponent } from "./theme-editor-view/theme-editor-view.component";
import { ThemeListViewComponent } from "./theme-list-view/theme-list-view.component";
import { MatDrawerContainer, MatDrawer, MatDrawerContent } from "@angular/material/sidenav";

const SMALL_WIDTH_BREAKPOINT = 720;

interface CustomThemeList {
   themes: CustomThemeModel[];
}

@Secured({
   route: "/settings/presentation/themes",
   label: "Themes"
})
@Searchable({
   route: "/settings/presentation/themes",
   title: "Themes",
   keywords: ["Theme"]
})
@ContextHelp({
   route: "/settings/presentation/themes",
   link: "EMThemes"
})
@Component({
    selector: "em-presentation-themes-view",
    templateUrl: "./presentation-themes-view.component.html",
    styleUrls: ["./presentation-themes-view.component.scss"],
    imports: [MatDrawerContainer, MatDrawer, ThemeListViewComponent, MatDrawerContent, ThemeEditorViewComponent]
})
export class PresentationThemesViewComponent implements OnInit {
   @ViewChild(ThemeEditorViewComponent) themeEditor: ThemeEditorViewComponent;
   themes: CustomThemeModel[] = [];
   selectedTheme: CustomThemeModel;
   unselectedThemeNames: string[] = [];
   //For small device use only
   editing = false;
   isSiteAdmin = false;
   isMultiTenant = false;
   orgId: string = null;
   ids: string[] = [];

   get smallScreen(): boolean {
      return this.breakpointObserver.isMatched(`(max-width: ${SMALL_WIDTH_BREAKPOINT}px)`);
   }

   get themeModified(): boolean {
      if(!!this.selectedTheme) {
         const original = this.themes.find(t => t.id === this.selectedTheme.id);

         if(!!original) {
            return !Tool.isEquals(this.selectedTheme, original);
         }
      }

      return false;
   }

   constructor(private pageTitle: PageHeaderService, private breakpointObserver: BreakpointObserver,
               private http: HttpClient, private dialog: MatDialog,
               private downloadService: DownloadService,
               private errorService: ErrorHandlerService)
   {
   }

   ngOnInit(): void {
      this.pageTitle.title = "_#(js:Themes)";
      this.http.get<CustomThemeList>("../api/em/settings/presentation/themes")
         .subscribe(list => {
            this.setThemes(list.themes || []);
            this.unselectedThemeNames = this.themes.map(t => t.name);
         });

      forkJoin({
         userInfo: this.http.get<CommonKVModel<string, boolean>>("../api/em/navbar/userInfo"),
         isMultiTenant: this.http.get<boolean>("../api/em/navbar/isMultiTenant")
      }).subscribe(({ userInfo, isMultiTenant }) => {
         this.isSiteAdmin = userInfo.value;
         this.orgId = userInfo.key;
         this.isMultiTenant = isMultiTenant;
      });
   }

   onThemeSelected(id: string) {
      if(!!id) {
         if(id !== this.selectedTheme?.id) {
            this.confirmChange().subscribe(confirmed => {
               if(confirmed) {
                  const index = this.themes.findIndex(t => t.id === id);

                  if(index < 0) {
                     this.clearSelection();
                  }
                  else {
                     const uri = `../api/em/settings/presentation/themes/${Tool.byteEncode(id)}`;
                     this.http.get<CustomThemeModel>(uri).subscribe(theme => {
                        if(!!theme) {
                           const newThemes = this.themes.slice();
                           newThemes[index] = theme;
                           this.setThemes(newThemes);
                           this.setSelection(theme);
                        }
                        else {
                           this.clearSelection();
                        }
                     });
                  }
               }
            });
         }
      }
      else {
         this.clearSelection();
      }
   }

   deleteTheme(id: string) {
      const ref = this.dialog.open(MessageDialog, {
         width: "500px",
         data: {
            title: "_#(js:Confirm)",
            content: "_#(js:em.common.items.deleteSelectedItems)",
            type: MessageDialogType.CONFIRMATION
         }
      });

      ref.afterClosed().subscribe(result => {
         if(result) {
            const uri = `../api/em/settings/presentation/themes/${Tool.byteEncode(id)}`;
            this.http.delete(uri).subscribe(() => {
               this.themes = this.themes.filter(t => t.id !== id);
               this.clearSelection();
            });
         }
      });
   }

   downloadTheme(id: string) {
      const uri = `../em/settings/presentation/themes/download/${Tool.byteEncode(id)}`;
      this.downloadService.download(uri);
   }

   createTheme() {
      this.confirmChange().subscribe(confirmed => {
         if(!confirmed) {
            return;
         }

         this.http.get<string[]>("../api/em/settings/presentation/themes/ids").subscribe(ids => {
            this.ids = ids;

            const names = this.themes.map(t => t.name);
            const ref = this.dialog.open(AddThemeDialogComponent, {
               role: "dialog",
               disableClose: false,
               width: "400px",
               maxWidth: "70vw",
               maxHeight: "75vh",
               data: { ids: this.ids, names }
            });

            ref.afterClosed().subscribe(result => {
               if(!!result) {
                  result.global = this.isSiteAdmin && this.orgId == "host-org";
                  this.http.post<CustomThemeModel>("../api/em/settings/presentation/themes", result).subscribe({
                     next: model => {
                        const newThemes = this.themes.slice();
                        newThemes.push(model);
                        this.setThemes(newThemes);
                        this.setSelection(model)
                     },
                     error: (error: HttpErrorResponse) => this.showSaveError(error)
                  });
               }
            });
         });
      });
   }

   saveTheme(current: CustomThemeModel): void {
      if(!!current) {
         const uri = `../api/em/settings/presentation/themes/${Tool.byteEncode(current.id)}`;
         // the editor keeps changing current while the request is in progress, only what is sent
         // here counts as saved
         const saved = Tool.clone(current);
         this.http.put<CustomThemeModel>(uri, this.getSavePayload(saved)).subscribe({
            next: model => {
               const newThemes = this.themes.slice();
               const index = newThemes.findIndex(t => t.id === current.id);

               if(index < 0) {
                  this.clearSelection();
               }
               else {
                  // renaming a theme may change its id on the server (the id follows the
                  // name when they were initialized equal), so adopt the effective id from
                  // the response or subsequent delete/download/save would target a stale id
                  if(!!model?.id) {
                     current.id = saved.id = model.id;
                  }

                  newThemes[index] = saved;
                  const editedSinceApply = !Tool.isEquals(current, saved);

                  // if current theme is the new default theme then reset the defaultTheme property of
                  // other themes
                  if(saved.defaultThemeGlobal) {
                     for(let i = 0; i < newThemes.length; i++) {
                        if(i != index) {
                           newThemes[i].defaultThemeGlobal = false;
                        }
                     }
                  }

                  if(saved.defaultThemeOrg) {
                     for(let i = 0; i < newThemes.length; i++) {
                        if(i != index) {
                           newThemes[i].defaultThemeOrg = false;
                        }
                     }
                  }

                  this.setThemes(newThemes);
                  this.setSelection(current);

                  if(editedSinceApply) {
                     this.themeEditor?.restoreApplyState();
                  }
               }
            },
            // the edits are kept in the form, so they can be corrected and applied again
            error: (error: HttpErrorResponse) => {
               this.showSaveError(error);
               this.themeEditor?.restoreApplyState();
            }
         });
      }
   }

   /**
    * Gets the theme to send to the server when it is saved. "Default for All Organizations" is
    * only shown in single-tenant mode and to a site admin in the host organization, but the theme
    * still carries the flag that the server reported. Elsewhere that value is not the user's
    * choice and must not be sent back: if the theme is the global default and is private to the
    * current organization (left by an older version), the server rejects every save of it. A null
    * flag leaves the global default unchanged on the server.
    */
   private getSavePayload(current: CustomThemeModel): CustomThemeModel {
      if(!this.isMultiTenant || this.isSiteAdmin && this.orgId == "host-org") {
         return current;
      }

      return { ...current, defaultThemeGlobal: null };
   }

   private showSaveError(error: HttpErrorResponse): void {
      // a rejection (ResponseStatusException) arrives as a ProblemDetail with the reason in
      // "detail", other server errors carry "message", and some have no body at all
      const body = error?.error;
      const message = body?.detail || body?.message || "_#(js:em.presentation.theme.saveFailed)";
      this.errorService.showErrorDialog(message);
   }

   resetTheme(): void {
      if(!!this.selectedTheme) {
         const original = this.themes.find(t => t.id === this.selectedTheme.id);

         if(original) {
            this.selectedTheme = Tool.clone(original);
         }
         else {
            this.clearSelection();
         }
      }
   }

   cancel() {
      this.editing = false;
   }

   onThemeChanged(current: CustomThemeModel): void {
      // if jar has changed then get the css variables from the jar
      if(!!this.selectedTheme && !!current &&
         this.selectedTheme?.jar?.name != current?.jar?.name)
      {
         this.http.post<CustomThemeModel>("../api/em/settings/presentation/themes/css", current)
            .subscribe(model => {
               this.selectedTheme = current;
               this.selectedTheme.portalCss = model.portalCss;
               this.selectedTheme.emCss = model.emCss;
            });
      }
      else {
         if(this.selectedTheme && current) {
            Object.assign(this.selectedTheme, current);
         }
         else {
            this.selectedTheme = current;
         }
      }
   }

   private confirmChange(): Observable<boolean> {
      if(this.themeModified) {
         const ref = this.dialog.open(MessageDialog, {
            width: "500px",
            data: {
               title: "_#(js:Confirm)",
               content: "_#(js:em.presentation.theme.confirm)",
               type: MessageDialogType.CONFIRMATION
            }
         });

         return ref.afterClosed().pipe(map(result => !!result));
      }

      return of(true);
   }

   private clearSelection(): void {
      this.selectedTheme = null;
      this.unselectedThemeNames = this.themes.map(t => t.name);
      this.editing = false;
   }

   private setSelection(theme: CustomThemeModel): void {
      this.selectedTheme = Tool.clone(theme);
      this.unselectedThemeNames = this.themes.filter(t => t.id !== theme.id).map(t => t.name);
      this.editing = true;
   }

   private setThemes(newThemes: CustomThemeModel[]): void {
      this.themes = newThemes.sort((a, b) => {
         return a.name.localeCompare(b.name);
      });
   }
}
