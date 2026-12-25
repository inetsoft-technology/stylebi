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
import {
   ChangeDetectionStrategy,
   ChangeDetectorRef,
   Component,
   ElementRef,
   EventEmitter,
   forwardRef,
   inject,
   Inject,
   Input,
   NgZone,
   OnDestroy,
   Optional,
   Output
} from "@angular/core";
import { Subscription } from "rxjs";
import { AssemblyActionGroup } from "../../common/action/assembly-action-group";
import { DropdownOptions } from "./dropdown-options";
import { DropdownRef } from "./fixed-dropdown-ref";
import { FixedDropdownService } from "./fixed-dropdown.service";
import { AssemblyAction } from "../../common/action/assembly-action";
import { OutOfZoneDirective } from "../directive/out-of-zone.directive";
import { NgClass } from "@angular/common";

/** Set on the trigger that an Escape in a keyboard-operated menu gave focus back to. */
export const ESCAPE_RETURNED_ATTR = "data-menu-escape-returned";

@Component({
    selector: "actions-contextmenu",
    templateUrl: "actions-contextmenu.component.html",
    styleUrls: ["actions-contextmenu.component.scss"],
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [OutOfZoneDirective, NgClass]
})
export class ActionsContextmenuComponent implements OnDestroy {
   @Input() sourceEvent: MouseEvent | TouchEvent;
   @Input() forceTab: boolean = false;
   @Input() set focused(value: any) {
      // When this component is created dynamically,
      // need to manually mark for change detection.
      this.changeDetectorRef.markForCheck();
      this.focusedGroup = value.group;
      this.focusedAction = value.action;
   }
   @Input() actionVisible: (action: AssemblyAction) => boolean;
   // Draws the dividers between groups; off by default so other menus render unchanged.
   @Input() groupDividers: boolean = false;
   // Opt-in (default false): the menu is operated from the keyboard (an axis label opens it that
   // way). Focus goes to the first item and Up/Down/Home/End/Enter/Space/Escape/Tab work in it. Every
   // other opener leaves it off and its markup and key handling are unchanged.
   @Input() keyboardNav: boolean = false;
   // Opt-in (default false), with keyboardNav: the focused item also gets the focus ring (modern
   // look). Only the viewer component menus ask for it, from their assembly's own modern mark.
   @Input() focusRing: boolean = false;
   @Output() onClose = new EventEmitter<void>();
   // keyboardNav: where focus goes back to when Escape or Tab closes the menu
   returnFocus: HTMLElement = null;
   private readonly elementRef: ElementRef<HTMLElement> = inject(ElementRef);
   private keydownListener: (e: KeyboardEvent) => void = null;
   private keyboardIndex = -1;
   visibleActions: AssemblyActionGroup[] = [];
   instance: ActionsContextmenuComponent;
   dropdownRef: DropdownRef;
   assemblyName: string;
   private _actions: AssemblyActionGroup[];
   private focusedGroup: number = -1;
   private focusedAction: number = -1;
   private childSubscription: Subscription;

   @Input() set actions(actions: AssemblyActionGroup[]) {
      this._actions = actions;

      if(actions != null) {
         this.visibleActions = actions.filter((group) => group && group.getVisible(this.actionVisible));
      }
      else {
         this.visibleActions = [];
      }
   }

   get actions(): AssemblyActionGroup[] {
      return this._actions;
   }

   constructor(public changeDetectorRef: ChangeDetectorRef,
      @Optional() @Inject(forwardRef(() => FixedDropdownService)) private dropdownService: FixedDropdownService,
               private zone: NgZone)
   {
   }

   ngOnDestroy(): void {
      this.stopKeyboard();

      if(this.childSubscription) {
         this.childSubscription.unsubscribe();
         this.childSubscription = null;
      }
   }

   onClick(action: any) {
      // disable-link only blocks the pointer, a click from a script or assistive
      // technology still gets here
      if(!action.enabled()) {
         return;
      }

      action.action(this.sourceEvent);
      this.onClose.emit();
   }

   /**
    * Check if the action should be focused on.
    */
   isFocused(group: number, action: number): boolean {
      return group == this.focusedGroup && action == this.focusedAction;
   }

   oozOpenChild(e: MouseEvent, action: any) {
      e.preventDefault();
      e.stopPropagation();
      let hasChild = action.childAction;
      let closed = false;

      if(this.dropdownRef) {
         closed = this.closeDescendants(<ActionsContextmenuComponent>this.instance);
      }

      let opened = false;

      if(hasChild) {
         let target = e.composedPath()[0] || e.target;
         let elem: ElementRef = new ElementRef(target);
         let top = this.getElementAbsoluteTop(elem);
         let left = this.getElementAbsoluteLeft(elem);

         let options: DropdownOptions = {
            position: {x: left, y: top},
            contextmenu: true,
            closeOnWindowResize: true,
         };

         if(!this.dropdownRef && !this.instance) {
            this.dropdownRef  = this.dropdownService.open(ActionsContextmenuComponent, options);
            opened = true;
            this.instance = this.dropdownRef.componentInstance;
            this.instance.sourceEvent = e;
            this.instance.actions = action.childAction();
            this.childSubscription = this.instance.onClose.subscribe(
              (event) => this.closeAll());
        }
      }

      if(closed || opened) {
         // Calling NgZone#run instead of ChangeDetectorRef#detectChanges because the newly attached or detached child
         // is not a child of this view, so we need to call this to refresh from the root.
         this.zone.run(() => {});
      }
   }

   closeSelf() {
      this.onClose.emit();
   }

   /**
    * The items in the order they are rendered, for the keyboard: an item the menu shows, and a
    * link item the menu shows after it.
    */
   private keyboardEntries(): { group: number, action: number, def: AssemblyAction,
                                link: boolean }[]
   {
      const entries = [];

      this.visibleActions.forEach((group, i) => group.actions.forEach((def, j) => {
         if(this.itemVisible(def)) {
            entries.push({ group: i, action: j, def, link: false });
         }

         if(def.visible() && def.link) {
            entries.push({ group: i, action: j, def, link: true });
         }
      }));

      return entries;
   }

   private keyboardAnchors(): HTMLElement[] {
      return Array.from(this.elementRef.nativeElement.querySelectorAll("a.dropdown-item"));
   }

   /**
    * keyboardNav: focus the first enabled item with the menu's focused-item style and listen for
    * the menu keys. Called once the menu is on the page.
    */
   focusFirst(): void {
      if(!this.keyboardNav) {
         return;
      }

      if(!this.keydownListener) {
         this.keydownListener = (e) => this.onKeyboard(e);
         this.elementRef.nativeElement.addEventListener("keydown", this.keydownListener);
      }

      const first = this.keyboardEntries().findIndex(e => e.def.enabled());

      if(first >= 0) {
         this.focusEntry(first);
      }
   }

   private stopKeyboard(): void {
      if(this.keydownListener) {
         this.elementRef.nativeElement.removeEventListener("keydown", this.keydownListener);
         this.keydownListener = null;
      }
   }

   private focusEntry(index: number): void {
      const entries = this.keyboardEntries();
      const entry = entries[index];

      if(!entry) {
         return;
      }

      this.keyboardIndex = index;
      this.focusedGroup = entry.group;
      this.focusedAction = entry.action;
      this.changeDetectorRef.detectChanges();
      this.keyboardAnchors()[index]?.focus({ preventScroll: true });
   }

   private step(direction: number): void {
      const entries = this.keyboardEntries();

      for(let i = this.keyboardIndex + direction; i >= 0 && i < entries.length; i += direction) {
         if(entries[i].def.enabled()) {
            this.focusEntry(i);
            return;
         }
      }
   }

   private onKeyboard(event: KeyboardEvent): void {
      if(event.altKey || event.ctrlKey || event.metaKey) {
         return;
      }

      const entries = this.keyboardEntries();
      const enabled = entries.map((e, i) => e.def.enabled() ? i : -1).filter(i => i >= 0);
      let handled = true;

      switch(event.key) {
      case "ArrowDown":
         this.step(1);
         break;
      case "ArrowUp":
         this.step(-1);
         break;
      case "Home":
         this.focusEntry(enabled[0]);
         break;
      case "End":
         this.focusEntry(enabled[enabled.length - 1]);
         break;
      case "Enter":
      case " ":
         if(entries[this.keyboardIndex]?.def.enabled()) {
            const entry = entries[this.keyboardIndex];
            // before the item runs and the menu closes, while the trigger's strip is still shown
            this.returnFocus?.focus?.();

            if(entry.link) {
               this.keyboardAnchors()[this.keyboardIndex]?.click();
            }
            else {
               this.onClick(entry.def);
            }
         }

         break;
      case "Escape":
         // Focus the trigger before closing: while the menu is open the trigger is aria-expanded
         // and its hover-only strip is kept revealed, and a hidden button cannot take focus.
         // The Escape key-up that follows must not also dismiss the strip the trigger sits in
         // (MiniToolbarComponent.onKeyUp reads and clears this; the timer is a backstop).
         const trigger = this.returnFocus;
         trigger?.focus?.();

         if(trigger && document.activeElement === trigger) {
            trigger.setAttribute?.(ESCAPE_RETURNED_ATTR, "true");
            setTimeout(() => trigger.removeAttribute?.(ESCAPE_RETURNED_ATTR), 1000);
         }

         this.closeSelf();
         break;
      case "Tab":
         // closes and moves on: the next Tab stop after the trigger, as a Tab from it would
         this.closeSelf();
         this.returnFocus?.focus?.();
         handled = false;
         break;
      default:
         handled = false;
      }

      if(handled) {
         event.preventDefault();
         event.stopPropagation();
      }
   }

   getElementAbsoluteTop(elem: ElementRef) {
      let nativeElement = elem.nativeElement;
      let nativeElementC = nativeElement;
      let top = 0;

      while(nativeElementC) {
         top += nativeElementC.offsetTop;
         nativeElementC = nativeElementC.offsetParent;
      }

      return top;
   }

   getElementAbsoluteLeft(elem: ElementRef) {
      let nativeElement = elem.nativeElement;
      let nativeElementC = nativeElement;
      let width = nativeElement.offsetWidth;
      let left = 0;

      while(nativeElementC) {
        left += nativeElementC.offsetLeft;
        nativeElementC = nativeElementC.offsetParent;
      }

      return left += width;
   }

   /**
    * Return true if closed, false otherwise.
    */
   public closeChild(): boolean {
      if(this.dropdownRef) {
         const closed = this.dropdownRef.close();
         this.dropdownRef = null;
         this.instance = null;

         return closed;
      }

      return false;
   }

   closeAll(){
      this.closeChild();
      this.onClose.emit();
   }

   /**
    * Return true if any descendants were closed, false otherwise.
    */
   closeDescendants(context: ActionsContextmenuComponent): boolean {
      let closed = false;

      while(context) {
        closed = context.closeChild() || closed;
        context = context.instance;
      }

      closed = this.closeChild() || closed;
      return closed;
   }

   itemVisible(action: AssemblyAction): boolean {
      if(this.actionVisible) {
         return action.action && action.visible() && this.actionVisible(action);
      }

      return action.action && action.visible();
   }
}
