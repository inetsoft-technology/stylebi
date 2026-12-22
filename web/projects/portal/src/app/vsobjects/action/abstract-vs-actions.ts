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
import { ContextProvider } from "../context-provider.service";
import { VSObjectModel } from "../model/vs-object-model";
import { ActionStateProvider } from "./action-state-provider";
import { AssemblyAction } from "../../common/action/assembly-action";
import { AssemblyActionGroup } from "../../common/action/assembly-action-group";
import { AssemblyActions } from "./assembly-actions";
import { DataTipService } from "../objects/data-tip/data-tip.service";
import { GuiTool } from "../../common/util/gui-tool";
import { PopComponentService } from "../objects/data-tip/pop-component.service";
import { ACTION_FLOOR, anchoredLaneHeight, isAnchoredChromeSuppressed, isAnchoredDesign, isCornerKebab, MiniToolbarService }
   from "../objects/mini-toolbar/mini-toolbar.service";
import { ToolbarActionsHandler } from "../toolbar-actions-handler";

/**
 * Base class for viewsheet assembly context actions.
 */
export abstract class AbstractVSActions<T extends VSObjectModel> extends AssemblyActions<T> {
   private assemblyToolbarActions: AssemblyActionGroup[];
   private assemblyMenuActions: AssemblyActionGroup[];
   private assemblyClickAction: AssemblyAction;
   private assemblyScriptAction: AssemblyAction;
   private initedActions: boolean = false;
   // Set by createToolbarActions() under the model.vizModern gate; consumed by createMenuActions()
   // to surface the same action there instead of at toolbar index 0. See the comments at both
   // sites.
   private hideMiniToolbarAction: AssemblyAction = null;
   protected mobileDevice: boolean = GuiTool.isMobileDevice();
   showing: AssemblyActionGroup[] = [];
   more: AssemblyActionGroup[] = [];
   moreAction: AssemblyAction = null;
   hideEditActions: boolean = false;

   // Height bands for the anchored strip. Only ACTION_FLOOR is derived: a 26px control needs 4px of
   // clearance above and below, so below 34px no control fits. ACTIONS_MIN (56) is judgement —
   // the height at which a strip stops feeling like it owns the card — and is the number in this
   // ladder most likely to be wrong. Validate against real dashboards before trusting it; a 56px card
   // is common in a KPI row.
   private static readonly ACTIONS_MIN = 56;
   // Action buttons, kebab excluded. allowedActionsNum() returns slots, not actions — see there.
   private static readonly MAX_TOOLBAR_ACTIONS = 3;

   /**
    * Creates a new instance of AbstractVSActions.
    *
    * @param model the assembly model.
    * @param viewer true if the assembly is in the viewer.
    * @param composer true if the assembly is in the composer.
    * @param binding true if the assembly is in the binding editor.
    * @param preview true if the assembly is in a composer preview.
    * @param securityEnabled true if security is enabled.
    * @param stateProvider the action state provider.
    */
   constructor(protected model: T,
               protected contextProvider: ContextProvider,
               protected securityEnabled: boolean,
               protected stateProvider: ActionStateProvider,
               private dataTipService: DataTipService,
               private popService: PopComponentService,
               private miniToolbarService: MiniToolbarService)
   {
      super();
   }

   protected get viewer(): boolean {
      return this.contextProvider.viewer;
   }

   protected get composer(): boolean {
      return this.contextProvider.composer;
   }

   protected get binding(): boolean {
      return this.contextProvider.binding;
   }

   protected get preview(): boolean {
      return this.contextProvider.preview;
   }

   protected get composerBinding(): boolean {
      return this.contextProvider.composerBinding;
   }

   protected get vsWizardPreview(): boolean {
      return this.contextProvider.vsWizardPreview;
   }

   protected get embed(): boolean {
      return this.contextProvider.embed;
   }

   public get toolbarActions(): AssemblyActionGroup[] {
      if(!this.assemblyToolbarActions) {
         this.assemblyToolbarActions = this.createToolbarActions([]);

         if(this.assemblyToolbarActions) {
            this.assemblyToolbarActions.forEach((group) =>
                                                this.addActionHandlers(group, this.model));
         }
      }

      return this.assemblyToolbarActions;
   }

   public get menuActions(): AssemblyActionGroup[] {
      if(this.isDataTip() || this.isPopComponent()) {
         this.assemblyMenuActions = [];
         this.initedActions = false;
      }
      else if(!this.assemblyMenuActions || !this.initedActions) {
         this.initedActions = true;
         this.assemblyMenuActions = this.createMenuActions([]);

         if(this.assemblyMenuActions) {
            this.assemblyMenuActions.forEach(g => this.addActionHandlers(g, this.model));
         }
      }

      return this.assemblyMenuActions;
   }

   // The gate-and-type half of the anchored design, without the lane term the container's
   // isKebabResident adds. This list is rendered by six mount sites and only one of them anchors;
   // keying the strip's shape on a lane the other five never use made a short lane change how many
   // buttons a floating strip carried, and made the suppression below empty it outright.
   private get resident(): boolean {
      return isAnchoredDesign(this.model.objectType, this.model.vizModern);
   }

   // True only in the host that anchors the strip into a lane. The five floating hosts overlay the
   // strip and are unaffected by lane height. Two of them set viewer while floating, and are
   // excluded by name: the embedded chart, and the binding pane opened from the viewer rather
   // than the composer.
   private get anchoringHost(): boolean {
      return (this.viewer || this.preview) && !this.binding &&
         !this.contextProvider.embedAssembly;
   }

   // A short or hidden lane in the anchoring host: the kebab sits in the card's corner and opens
   // the whole inventory, so the toolbar gets no slots.
   private get cornerKebab(): boolean {
      return this.anchoringHost &&
         isCornerKebab(this.model.objectType, this.model.vizModern,
                       anchoredLaneHeight(this.model), this.model.objectFormat.height);
   }

   /**
    * Whether the viewer toolbar is drawing the one Back to dashboard control for an enlarged modern
    * card (its right group, before the bookmark), so the strip carries no second, icon-only way
    * back (#84760). Where the toolbar is not shown (hidden by the host, an embedded viewer, no
    * Toolbar permission) or touch, the strip keeps its own button. The menu entry (right-click and kebab text item) and Esc
    * are unaffected.
    */
   protected get exitInToolbar(): boolean {
      return this.anchoringHost && this.resident && !this.mobileDevice &&
         !!(<any> this.model).maxMode && this.contextProvider.maxModeBackInToolbar();
   }

   // Below the height floor in the anchoring host nothing is drawn, so the dismissal would name a
   // control that does not exist.
   private get chromeSuppressed(): boolean {
      return this.anchoringHost &&
         isAnchoredChromeSuppressed(this.model.objectType, this.model.vizModern,
                                    anchoredLaneHeight(this.model),
                                    this.model.objectFormat.height);
   }

   /**
    * Whether this assembly type's anchored strip is the kebab alone — no action buttons, at any
    * width. A permanent property of the type, not a rollout stage.
    */
   protected get kebabOnly(): boolean {
      return false;
   }

   /**
    * The ids of the toolbar actions an enlarged component keeps beside its kebab, in order, or null
    * for a type that keeps the kebab alone. Only the modern floating strip of a kebab-only type
    * uses it (see enlargedStrip), and an id with no visible action simply draws no button.
    */
   protected get enlargedStripIds(): string[] {
      return null;
   }

   /**
    * The fixed action buttons of an enlarged modern component, one group, or null when this
    * assembly keeps the kebab alone: not enlarged, touch (the kebab is the whole strip there), or a
    * type with no enlargedStripIds. Taken from the toolbar's own action objects, so a button acts
    * exactly as its toolbar twin, and the kebab (getMoreActions) leaves it out as it does for any
    * button on the strip.
    */
   private enlargedStrip(): AssemblyActionGroup {
      const ids = this.enlargedStripIds;

      if(!ids || !this.resident || this.mobileDevice || !(<any> this.model).maxMode) {
         return null;
      }

      const byId = new Map<string, AssemblyAction>();
      this.toolbarActions.forEach(group => group.actions.forEach(a => byId.set(a.id(), a)));

      return new AssemblyActionGroup(ids.map(id => byId.get(id)).filter(a => !!a));
   }

   /**
    * The number of toolbar *slots*, not action buttons. ToolbarActionsHandler.getShowingActions()
    * spends one of the slots it is handed on the overflow control (it decrements before slicing, so
    * n slots yield n-1 action buttons whenever anything overflows), and the width term below is in
    * the same units — floor(width / actionWidth) is how many buttons of any kind fit. So a cap of
    * k action buttons is k + 1 slots; passing k straight through capped the strip at k-1 buttons.
    */
   allowedActionsNum(): number {
      let actionWidth: number = Math.floor(this.miniToolbarService.getActionsWidth(this.toolbarActions) /
         this.miniToolbarService.getActionCount(this.toolbarActions));

      let num: number = Math.floor(this.model.objectFormat.width / actionWidth);

      if(!this.resident) {
         return num;
      }

      // Kebab-only types never get an action button, so neither the height bands nor the cap
      // arithmetic below apply; the corner kebab is the same case. Placed after the resident guard
      // on purpose: keyed on kebabOnly alone this would also fire gate-off, stripping a floating
      // toolbar users already have.
      if(this.kebabOnly || this.cornerKebab) {
         return 0;
      }

      const height = this.model.objectFormat.height;

      // Below the control floor nothing fits; between the floor and ACTIONS_MIN the kebab is the
      // whole strip, so no action buttons are allowed. Zero slots still leaves the kebab — it is
      // appended by showingActions outside this budget, and is always the last thing to go.
      //
      // Touch is the same case: mini-toolbar renders the action-button groups inside
      // @if (!mobileDevice), so no action button exists there and the kebab is the only control.
      // Without this the budget would claim the leading actions were on the strip and
      // getMoreActions() would skip them — leaving the kebab opening a short list, or nothing at
      // all when three or fewer are visible. Same GuiTool.isMobileDevice() read the template's
      // guard evaluates.
      if(this.mobileDevice || height < AbstractVSActions.ACTIONS_MIN) {
         return 0;
      }

      // The budget must be sized off how many real (non-wrapper) actions are actually visible, not
      // off the flat cap: the trailing "menu actions" wrapper is the only group meant to overflow
      // into the kebab, and getMarkPoint() (ToolbarActionsHandler) only overflows a group once the
      // cumulative visible count reaches the budget. A table typically has fewer real actions than
      // MAX_TOOLBAR_ACTIONS, so the flat cap + 1 was never reached and the wrapper stayed stuck on
      // the strip beside the (separately, always-appended) kebab, which then opened empty. The "+ 1"
      // here is the slot reserved for the wrapper itself, so it is exactly the one thing that
      // overflows once real actions fill the rest of the budget.
      const realActions = ToolbarActionsHandler.getVisibleToolbarActions(this.toolbarActions)
         .reduce((count, group) =>
            count + group.actions.filter(a => a.id() !== "menu actions").length, 0);

      return Math.min(num, Math.min(AbstractVSActions.MAX_TOOLBAR_ACTIONS, realActions) + 1);
   }

   /**
    * Whether which actions the strip shows depends on state that changes without the actions or
    * the width changing (for a chart, the selection), so the mini-toolbar must re-read
    * showingActions on every check rather than only when its inputs change.
    */
   get selectionDriven(): boolean {
      return false;
   }

   get showingActions(): AssemblyActionGroup[] {
      if(!this.toolbarActions) {
         return this.showing;
      }

      const modern = this.resident;

      // No chrome at all below the control floor — a 26px control with 4px clearance does not fit,
      // and right-click becomes the only route. This is the one rung that removes the kebab.
      //
      // A lane too short to host the strip moves the kebab to the corner rather than drawing
      // nothing; that call is the anchoring mount site's, not this list's: see isCornerKebab and
      // isAnchoredChromeSuppressed.
      if(modern && this.model.objectFormat.height < ACTION_FLOOR) {
         ToolbarActionsHandler.copyActions([], this.showing);
         return this.showing;
      }

      if(!modern && this.model.objectFormat.width >=
         this.miniToolbarService.getActionsWidth(this.toolbarActions))
      {
         return this.toolbarActions;
      }

      // An enlarged selection list or tree: the strip is its fixed buttons, not the first few
      // toolbar actions (which are the way back and the search bar, in that order).
      const strip = modern ? this.enlargedStrip() : null;
      const actions = strip ? [strip] : ToolbarActionsHandler.getShowingActions(this.toolbarActions,
         this.allowedActionsNum());
      ToolbarActionsHandler.copyActions(actions, this.showing);

      // Under the gate the kebab is resident, not an overflow control: it is the permanent "this
      // object has actions" signal, the only touch route, and the only resting keyboard target.
      // The two entry points do not show the same list. The kebab opens getMoreActions() — the
      // overflowed toolbar actions, with the menu inlined once the trailing "menu actions" wrapper
      // itself overflows — while right-click opens menuActions directly. What makes the lower rungs
      // safe is that the wrapper is the last toolbar group and its childAction() is menuActions, so
      // the full menu is always one click away: either the wrapper is still on the strip, or it has
      // overflowed into the kebab. It is not a guarantee that the kebab is non-empty — when nothing
      // overflows, getMoreActions() is empty and the wrapper on the strip carries the menu instead.
      // ...and only where it opens onto something. resident reads the mark and the assembly type,
      // never the host, so this branch fired for every marked assembly of an anchored type
      // whether anything had overflowed or not. That was survivable while the trailing "menu
      // actions" wrapper stayed on the strip to carry the menu, and it is not survivable in hosts
      // that hide the wrapper: there the kebab opened an empty dropdown.
      const needsKebab = (modern || this.model.objectFormat.width <
         this.miniToolbarService.getActionsWidth(this.toolbarActions)) && this.kebabHasContent();

      if(needsKebab) {
         // getShowingActions(groups, 0) can leave this.showing empty (e.g. every toolbar action
         // suppressed via actionNames) — guard the trailing-group access rather than assume it.
         if(this.showing.length === 0) {
            this.showing.push(new AssemblyActionGroup());
         }

         if(this.moreAction == null) {
            this.moreAction = this.createMoreAction();
         }

         this.showing[this.showing.length - 1].actions.push(this.moreAction);
         this.addActionHandler(this.moreAction, this.model);
      }

      return this.showing;
   }

   /**
    * Whether the kebab would open onto any visible action, asked of the very list it opens —
    * getMoreActions() — rather than of a second copy of the overflow arithmetic.
    *
    * Emptiness cannot be read off the array's length: ToolbarActionsHandler.getMoreActions() pads
    * its result with one empty group per overflowed slot, so a kebab with nothing visible in it
    * still arrives as a non-empty array of empty groups.
    *
    * Where the kebab is the entire strip — touch, and the 32-56px band, both allowedActionsNum()
    * 0 — getMoreActions() returns the flattened list carrying the whole menu, so that route keeps
    * its kebab.
    */
   private kebabHasContent(): boolean {
      return this.getMoreActions().some(
         group => group.actions.some(action => action.visible()));
   }

   getMoreActions(): AssemblyActionGroup[] {
      if(!this.toolbarActions) {
         return this.more;
      }

      const actions = ToolbarActionsHandler.getMoreActions(this.toolbarActions,
         this.allowedActionsNum());
      ToolbarActionsHandler.copyActions(actions, this.more);

      // The resident kebab already is "More", so it never nests the menu behind a second "More"
      // row: wherever the "menu actions" wrapper overflows into it, its menu is inlined. Keyed on
      // the wrapper being in the overflow rather than on the host, so a host that does not offer
      // the wrapper (the wizard preview, or a script hiding Menu Actions) gains no menu here.
      return this.resident && (this.allowedActionsNum() === 0 || this.wrapperOverflowed())
         ? this.flattenedMoreActions() : this.more;
   }

   /**
    * Whether the trailing "menu actions" wrapper is in the overflow. Asked of the list
    * getMoreActions() has just built, so it cannot disagree with it.
    */
   private wrapperOverflowed(): boolean {
      return this.more.some(group => group.actions.some(
         action => action.id() === "menu actions" && action.visible()));
   }

   /**
    * The resident kebab's contents: the overflowed toolbar actions and the menu in one panel.
    * Leaving the menu nested behind a "More" row costs an extra hop to reach something the strip
    * exists to put one click away, and inside a kebab it is a "More" within "More".
    *
    * It also showed the same entries twice. The menu-reachability fix put the max-mode pair,
    * show-details and export into createMenuActions with the ids their toolbar twins already use,
    * so the overflowed toolbar list and the menu behind "More" repeated each other in adjacent
    * panels. Flattening merges the two into one panel: overflowed toolbar actions first, then the
    * menu, with the wrapper dropped and ids deduplicated.
    *
    * Deduplicating by id is exact rather than a heuristic — the menu entries were copied verbatim
    * from the toolbar entries, ids and visibility predicates alike, so an id is visible in both
    * places or neither.
    */
   private flattenedMoreActions(): AssemblyActionGroup[] {
      // Seeded with what the strip is already rendering, so the kebab does not repeat buttons
      // sitting an inch from it. The menu carries copies of the toolbar actions by design — that is
      // what keeps them reachable on a card too short for any chrome, where right-click is the
      // only route — but a copy whose original is on screen is noise. Where no action button
      // renders at all (touch, the kebab-only band and the corner kebab) showing holds none,
      // nothing is excluded, and the kebab stays the whole inventory.
      const seen = new Set<string>(
         this.showing.reduce(
            (ids, group) => ids.concat(group.actions.map(action => action.id())), [] as string[]));

      return this.arrangeKebab([...this.more, ...this.menuActions]
         .map(group => AbstractVSActions.withHeading(new AssemblyActionGroup(group.actions.filter(action => {
            const id = action.id();

            if(id === "menu actions" || seen.has(id)) {
               return false;
            }

            seen.add(id);
            return true;
         }), group.label, group.icon), group.heading))
         .filter(group => group.actions.length > 0));
   }

   /**
    * Lets a subclass regroup the kebab's de-duplicated contents. The default keeps the order the
    * overflow and the menu gave it.
    */
   protected arrangeKebab(groups: AssemblyActionGroup[]): AssemblyActionGroup[] {
      return groups;
   }

   /**
    * Regroups the kebab by id. Each list in lead becomes one divided group, in order and filled in
    * the list's own order; each list in trail does the same after everything else. An action named
    * in neither keeps the group it arrived in, between the two, so groups of their own (the
    * composer's Properties, Remove, Edit and Order) stay separate. Empty groups are dropped;
    * visibility is still decided per action when the kebab draws.
    */
   protected regroupKebab(groups: AssemblyActionGroup[], lead: string[][],
                          trail: string[][]): AssemblyActionGroup[]
   {
      const named = new Set<string>([...lead, ...trail].reduce((a, l) => a.concat(l), []));
      const pick = (ids: string[]) => new AssemblyActionGroup(
         ids.map(id => groups.reduce((found, g) => found || g.actions.find(a => a.id() === id),
                                     null as AssemblyAction))
            .filter(a => !!a));
      const rest = groups.map(g => AbstractVSActions.withHeading(new AssemblyActionGroup(
         g.actions.filter(a => !named.has(a.id())), g.label, g.icon), g.heading));

      return [...lead.map(pick), ...rest, ...trail.map(pick)]
         .filter(g => g.actions.length > 0);
   }

   private static withHeading(group: AssemblyActionGroup, heading: string): AssemblyActionGroup {
      if(heading) {
         group.heading = heading;
      }

      return group;
   }

   public resetAssemblyMenuActions(): void {
      this.assemblyMenuActions = null;
   }

   protected isDataTip(): boolean {
      return (this.viewer || this.preview) && this.dataTipService && this.model &&
         (this.dataTipService.isDataTip(this.model.absoluteName) ||
          this.model.container && this.dataTipService.isDataTip(this.model.container));
   }

   protected isPopComponent(): boolean {
      return this.popService && this.popService.getPopComponent() &&
         (this.popService.getPopComponent() == this.model.absoluteName ||
          this.popService.getPopComponent() == this.model.container);
   }

   public get clickAction(): AssemblyAction {
      if(!this.assemblyClickAction) {
         this.assemblyClickAction = this.createClickAction();

         if(this.assemblyClickAction) {
            this.addActionHandler(this.assemblyClickAction, this.model);
         }
      }

      return this.assemblyClickAction;
   }

   public get scriptAction(): AssemblyAction {
      if(!this.assemblyScriptAction) {
         this.assemblyScriptAction = this.createScriptAction();

         if(this.assemblyScriptAction) {
            this.addActionHandler(this.assemblyScriptAction, this.model);
         }
      }

      return this.assemblyScriptAction;
   }

   /**
    * Determines if a menu separator should be displayed before the specified action
    * group;
    *
    * @param group the group to check.
    *
    * @return <tt>true</tt> to add a separator before the group; <tt>false</tt> otherwise.
    */
   public requiresMenuSeparator(group: AssemblyActionGroup): boolean {
      let result: boolean = false;

      for(let menuGroup of this.menuActions) {
         if(menuGroup == group) {
            break;
         }

         if(menuGroup.visible) {
            result = true;
            break;
         }
      }

      return result;
   }

   public getModel(): T {
      return this.model;
   }

   public updateModel(model: T): void {
      this.model = model;
      this.assemblyToolbarActions = null;
      this.assemblyMenuActions = null;
      this.assemblyClickAction = null;
      this.assemblyScriptAction = null;
      this.initedActions = false;
   }

   /**
    * Determines if the action is visible. Actions can be individually turned on/off
    * through the script.
    *
    * @param actionNames list of action names that should be disabled
    * @param action      the name of the action to test
    */
   public static isActionVisible(actionNames: string[], action: string, oname?: string): boolean {
      return !(actionNames && (actionNames.indexOf(action) >= 0 || actionNames.indexOf(oname) >= 0));
   }

   protected getEditScriptActionId(): string {
      return null;
   }

   /**
    * Creates the toolbar actions for this type of assembly.
    */
   protected createToolbarActions(groups: AssemblyActionGroup[], addMenuActions?: boolean,
                                  label?: string): AssemblyActionGroup[]
   {
      this.hideMiniToolbarAction = null;

      if(groups && groups.length > 0 && !GuiTool.isMobileDevice() && this.model.containerType != "VSSelectionContainer")
      {
         let othersGroups = [...groups];

         const hideMiniToolbar: AssemblyAction = {
            id: () => "vs-assembly hide-mini-toolbar",
            // modern: the one wording "Hide Toolbar". The action-visibility name stays
            // "Hide MiniToolbar", which scripts and settings already use.
            label: () => this.model.vizModern ? "_#(js:Hide Toolbar)" : "_#(js:Hide MiniToolbar)",
            icon: () => "close-icon",
            enabled: () => true,
            visible: () => this.isActionVisible("Hide MiniToolbar") && !this.chromeSuppressed &&
               othersGroups && othersGroups.length > 0 &&
               othersGroups.some(group => group.actions.some(action => action.visible())),
            action: () => this.hideMiniToolbar(),
         };

         if(this.model.vizModern && !this.binding && !this.vsWizardPreview) {
            // The dismissal is something done to the strip, not to the assembly, and at toolbar
            // index 0 it ate a slot ahead of show-data under a cap on toolbar length. It moves to
            // the menu instead of splicing at index 0 here; createMenuActions() below reads this
            // field to surface it there. Gated on the assembly's own model.vizModern, with no
            // type test — so under the gate this reaches every assembly type, not only the
            // anchored ones. A type outside the set has no resident kebab, so it reaches the
            // dismissal by right-click; the adhoc range slider is now the only one.
            // Not in the binding pane or the wizard's preview, where the strip should look the
            // same marked or not. The dismissal is the only entry the mark moves there, so leaving
            // it on the toolbar keeps the marked strip identical to the unmarked one. In the
            // wizard the move also strands it: the menu wrapper that would surface it is itself
            // hidden by !vsWizardPreview, so it would relocate to somewhere unreachable.
            this.hideMiniToolbarAction = hideMiniToolbar;
         }
         else {
            groups.splice(0, 0, new AssemblyActionGroup([hideMiniToolbar]));
         }
      }

      if(groups && addMenuActions) {
         if(this.model.containerType == "VSSelectionContainer") {
            this.menuActions.forEach(m => groups.push(m));
         }
         else {
            groups.push(new AssemblyActionGroup([
               {
                  id: () => "menu actions",
                  label: () => label ? label : "_#(js:More)",
                  icon: () => "menu-horizontal-icon",
                  enabled: () => true,
                  visible: () => !this.vsWizardPreview && !this.mobileDevice
                     && this.isActionVisibleInViewer("Menu Actions")
                     && AssemblyActionGroup.anyVisible(this.menuActions),
                  childAction: () => this.menuActions
               }
            ]));
         }
      }

      return groups;
   }

   /**
    * Creates the menuActions for this type of assembly.
    */
   protected createMenuActions(groups: AssemblyActionGroup[]): AssemblyActionGroup[] {
      // Counterpart to the gated branch in createToolbarActions(): reading this.toolbarActions
      // forces that method to run (it is a cached getter, so this is a no-op if it already has),
      // which populates hideMiniToolbarAction under the same gate before we look for it here.
      if(this.model.vizModern && !GuiTool.isMobileDevice() &&
         this.model.containerType != "VSSelectionContainer" &&
         this.toolbarActions && this.toolbarActions.length > 0)
      {
         if(this.hideMiniToolbarAction) {
            groups.push(new AssemblyActionGroup([this.hideMiniToolbarAction]));
         }
      }

      return groups;
   }

   private createMoreAction(): AssemblyAction {
      return {
         id: () => "more actions",
         label: () => "_#(js:More)...",
         icon: () => "menu-vertical-icon",
         enabled: () => true,
         visible: () => true
      };
   }

   protected createScriptAction(): AssemblyAction {
      const id = this.getEditScriptActionId();

      if(id) {
         return {
            id: () => id,
            label: () => "_#(js:Edit Script)",
            icon: () => "script-icon",
            enabled: () => true,
            visible: () => this.composer && (!!this.model.script || (<any>this.model).hasOnClick)
         };
      }

      return null;
   }

   protected createDefaultEditMenuActions(
      isCopyEnabled: () => boolean = () => true,
      isCopyVisible: () => boolean = () => this.composer,
      isCutEnabled: () => boolean = () => true,
      isCutVisible: () => boolean = () => this.composer,
      isRemoveEnabled: () => boolean = () => true,
      isRemoveVisible: () => boolean = () => this.composer,
      isGroupEnabled: () => boolean = () => this.isStateEnabled("vs-object group"),
      isGroupVisible: () => boolean = () => this.composer,
      isUngroupEnabled: () => boolean = () => this.isStateEnabled("vs-object ungroup"),
      isUngroupVisible: () => boolean = () => this.composer): AssemblyActionGroup
   {
      return new AssemblyActionGroup([
         {
            id: () => "vs-object copy",
            label: () => "_#(js:Copy)",
            icon: () => "place-holder-icon",
            enabled: isCopyEnabled,
            visible: isCopyVisible
         },
         {
            id: () => "vs-object cut",
            label: () => "_#(js:Cut)",
            icon: () => "place-holder-icon",
            enabled: isCutEnabled,
            visible: isCutVisible
         },
         {
            id: () => "vs-object remove",
            label: () => "_#(js:Remove)",
            icon: () => "place-holder-icon",
            enabled: isRemoveEnabled,
            visible: isRemoveVisible
         },
         {
            id: () => "vs-object group",
            label: () => "_#(js:Group)",
            icon: () => "place-holder-icon",
            enabled: isGroupEnabled,
            visible: isGroupVisible
         },
         {
            id: () => "vs-object ungroup",
            label: () => "_#(js:Ungroup)",
            icon: () => "place-holder-icon",
            enabled: isUngroupEnabled,
            visible: isUngroupVisible
         }]);
   }

   protected createDefaultOrderMenuActions(
      isBringToFrontEnabled: () => boolean = () => this.isStateEnabled("vs-object bring-to-front"),
      isBringToFrontVisible: () => boolean = () => this.composer,
      isSendToBackEnabled: () => boolean = () => this.isStateEnabled("vs-object send-to-back"),
      isSendToBackVisible: () => boolean = () => this.composer): AssemblyActionGroup
   {
      return new AssemblyActionGroup([
         {
            id: () => "vs-object bring-forward",
            label: () => "_#(js:Bring Forward)",
            icon: () => "place-holder-icon",
            enabled: isBringToFrontEnabled,
            visible: isBringToFrontVisible
         },
         {
            id: () => "vs-object bring-to-front",
            label: () => "_#(js:Bring to Front)",
            icon: () => "place-holder-icon",
            enabled: isBringToFrontEnabled,
            visible: isBringToFrontVisible
         },
         {
            id: () => "vs-object send-backward",
            label: () => "_#(js:Send Backward)",
            icon: () => "place-holder-icon",
            enabled: isSendToBackEnabled,
            visible: isSendToBackVisible
         },
         {
            id: () => "vs-object send-to-back",
            label: () => "_#(js:Send to Back)",
            icon: () => "place-holder-icon",
            enabled: isSendToBackEnabled,
            visible: isSendToBackVisible
         }]);
   }

   protected createClickAction(): AssemblyAction {
      return null;
   }

   /**
    * Determines if the action is visible. Actions can be individually turned on/off
    * through the script.
    *
    * @param name name of the action
    */
   protected isActionVisible(name: string, oname: string = null): boolean {
      return AbstractVSActions.isActionVisible(this.model.actionNames, name, oname);
   }

   protected isActionVisibleInViewer(name: string, oname: string = null): boolean {
      return !(this.viewer || this.preview) || this.isActionVisible(name, oname);
   }

   protected isStateEnabled(id: string, defaultValue: boolean = true): boolean {
      if(this.stateProvider) {
         return this.stateProvider.isActionEnabled(id, this.model);
      }

      return defaultValue;
   }

   protected isStateVisible(id: string, defaultValue: boolean = true): boolean {
      if(this.stateProvider) {
         return this.stateProvider.isActionVisible(id, this.model);
      }

      return defaultValue;
   }

   protected createDefaultAnnotationMenuActions(): AssemblyActionGroup {
      if(this.embed) {
         return new AssemblyActionGroup([]);
      }

      return new AssemblyActionGroup([
         {
            id: () => "annotation edit" + this.selectedAnnotationName,
            label: () => "_#(js:Edit)",
            icon: () => "edit-icon",
            enabled: () => true,
            visible: () => !this.mobileDevice && this.annotationsSelected
         },
         {
            id: () => "annotation format" + this.selectedAnnotationName,
            label: () => "_#(js:Format)",
            icon: () => "format-painter-icon",
            enabled: () => true,
            visible: () => !this.mobileDevice && this.annotationsSelected
         },
         {
            id: () => "annotation remove" + this.selectedAnnotationName,
            label: () => "_#(js:Remove)",
            icon: () => "trash-icon",
            enabled: () => true,
            visible: () => !this.mobileDevice && this.annotationsSelected
         }
      ]);
   }

   protected get annotationsSelected(): boolean {
      return this.model.selectedAnnotations != null && this.model.selectedAnnotations.length > 0;
   }

   private get selectedAnnotationName(): string {
      return this.model.selectedAnnotations &&
         this.model.selectedAnnotations.find((name) => name != null) || "";
   }

   protected get inSelectionContainer(): boolean {
      return this.model.containerType == "VSSelectionContainer";
   }

   protected get inContainer(): boolean {
      return this.model.containerType === "VSSelectionContainer" ||
         this.model.containerType === "VSTab";
   }

   protected get menuActionHelperTextVisible(): boolean {
      return !this.embed || this.embed && !this.annotationsSelected;
   }

   private hideMiniToolbar() {
      this.miniToolbarService?.hideMiniToolbar(this.model.absoluteName);
   }
}
