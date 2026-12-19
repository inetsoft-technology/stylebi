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
import { SlideOutComponent } from "./slide-out.component";
import { ComponentRef, ViewRef } from "@angular/core";
import { deepActiveElement, restoreFocus } from "./slide-out-focus";

/**
 * Local copy of ng-bootstrap's internal ContentRef type. The original
 * `@ng-bootstrap/ng-bootstrap/util/popup` deep import is no longer accessible
 * starting with ng-bootstrap 17 (the package's `exports` field restricts deep
 * imports to the root entry point).
 */
export class ContentRef {
   constructor(public nodes: Node[][],
               public viewRef?: ViewRef,
               public componentRef?: ComponentRef<any>) {}
}

/**
 * A reference to a newly opened slide out component. (Equivalent to NgbModalRef)
 */
export class SlideOutRef {
   private resolve: (result?: any) => void;
   private reject: (reason?: any) => void;
   private _changedByOthers: boolean = false;

   /** The element that had focus when the slide out was opened, focused again on close. */
   opener: Element = null;

   get objectId(): string {
      return this._objectId;
   }

   set objectId(id: string) {
      this.slideOutRef.instance.renameTitle(this._objectId, id);
      this._objectId = id;
   }

   get changedByOthers(): boolean {
      return this._changedByOthers;
   }

   set changedByOthers(changedByOthers: boolean) {
      this._changedByOthers = changedByOthers;
      this.slideOutRef.instance.changedByOthers = changedByOthers;
   }

   /**
    * The instance of component used as slide out's content.
    * Undefined when a TemplateRef is used.
    */
   get componentInstance(): any {
      if(this.contentRef.componentRef) {
         return this.contentRef.componentRef.instance;
      }
   }

   set componentInstance(instance: any) {}

   /**
    * A promise that is resolved when the component is closed
    * and rejected when the component is dismissed.
    */
   result: Promise<any>;

   constructor(private slideOutRef: ComponentRef<SlideOutComponent>,
               private contentRef: ContentRef,
               private backdropCmptRef: ComponentRef<any>,
               private _objectId: string,
               public sheetId: string,
               private beforeDismiss?: Function)
   {
      this.slideOutRef.instance.dismiss
         .subscribe((reason: any) => {
            this.dismiss(reason);
      });

      this.result = new Promise((resolve, reject) => {
         this.resolve = resolve;
         this.reject = reject;
      });
      this.result.then(null, () => {});
   }

   get title(): string {
      return this.slideOutRef.instance.title;
   }

   /**
    * Can be used to close slide, passing an optional result.
    */
   close(result?: any): void {
      if(this.slideOutRef) {
         this.resolve(result);
         this.removeSlideOut();
      }
   }

   /**
    * Can be used to dismiss slide, passing an optional reason.
    */
   dismiss(reason?: any): void {
      if(this.slideOutRef) {
         if(!this.beforeDismiss || this.beforeDismiss() !== false) {
            this.reject(reason);
            this.removeSlideOut();
         }
      }
   }

   setExpanded(expanded: boolean): void {
      if(this.slideOutRef) {
         this.slideOutRef.instance.setExpanded(expanded);
      }
   }

   setVisible(vis: boolean) {
      if(this.slideOutRef) {
         this.slideOutRef.instance.visible = vis;
      }
   }

   // set z-index to place slide out on top of others.
   setOnTop(onTop: boolean) {
      if(this.slideOutRef) {
         this.slideOutRef.instance.setOnTop(onTop);
      }
   }

   isOnTop(): boolean {
      return this.slideOutRef && this.slideOutRef.instance.isOnTop();
   }

   isExpanded(): boolean {
      return this.slideOutRef && this.slideOutRef.instance.isExpanded();
   }

   private removeSlideOut(): void {
      const slideContainer = this.slideOutRef.location.nativeElement;
      // Give the focus back to the element that opened the panel, but only when the focus
      // is still in the panel (or lost with it), never when the user already moved on.
      const active = deepActiveElement();
      const opener = this.opener;
      const giveBackFocus = !!opener && (!active || active === document.body ||
         slideContainer.contains(active));

      if(this.backdropCmptRef) {
         slideContainer.parentNode.removeChild(this.backdropCmptRef.location.nativeElement);
         this.backdropCmptRef.destroy();
      }

      slideContainer.parentNode.removeChild(slideContainer);
      this.slideOutRef.destroy();

      if (this.contentRef && this.contentRef.viewRef) {
         this.contentRef.viewRef.destroy();
      }

      this.backdropCmptRef = null;
      this.slideOutRef = null;
      this.contentRef = null;
      this.opener = null;

      if(giveBackFocus) {
         restoreFocus(opener);
      }
   }
}
