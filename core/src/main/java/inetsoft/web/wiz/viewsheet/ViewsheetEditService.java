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
package inetsoft.web.wiz.viewsheet;

import inetsoft.analytic.composition.event.VSEventUtil;
import inetsoft.sree.security.IdentityID;
import inetsoft.uql.asset.AbstractSheet;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.asset.AssetContent;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.viewsheet.AbstractContainerVSAssembly;
import inetsoft.uql.viewsheet.AbstractSelectionVSAssembly;
import inetsoft.uql.viewsheet.CurrentSelectionVSAssembly;
import inetsoft.uql.viewsheet.GroupContainerVSAssembly;
import inetsoft.uql.viewsheet.LockableVSAssembly;
import inetsoft.uql.viewsheet.SelectionVSAssembly;
import inetsoft.uql.viewsheet.TableDataVSAssembly;
import inetsoft.uql.viewsheet.TabVSAssembly;
import inetsoft.uql.viewsheet.TitledVSAssembly;
import inetsoft.uql.viewsheet.VSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.TabVSAssemblyInfo;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.util.Catalog;
import inetsoft.web.wiz.WizUtil;
import inetsoft.web.wiz.dispatch.AssetScriptFailureWarnings;
import inetsoft.web.wiz.dispatch.CapturingCommandDispatcher;
import inetsoft.web.composer.vs.event.CopyVSObjectsEvent;
import inetsoft.web.composer.vs.objects.controller.ClipboardControllerService;
import inetsoft.web.composer.vs.objects.controller.ComposerGroupService;
import inetsoft.web.composer.vs.objects.controller.ComposerObjectService;
import inetsoft.web.composer.vs.objects.controller.GroupingService;
import inetsoft.web.composer.vs.objects.controller.VSObjectPropertyService;
import inetsoft.web.composer.vs.objects.event.*;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.web.viewsheet.controller.VSRefreshService;
import inetsoft.web.viewsheet.event.RefreshVSAssemblyEvent;
import inetsoft.web.viewsheet.event.VSRefreshEvent;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import inetsoft.web.wiz.service.RenderNotReadyException;
import inetsoft.web.wiz.service.RenderWaitSupport;
import inetsoft.web.wiz.viewsheet.model.AssemblyNode;
import inetsoft.web.wiz.viewsheet.model.ViewsheetModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.awt.Dimension;
import java.awt.Point;
import java.security.Principal;
import inetsoft.web.viewsheet.command.MessageCommand;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

/**
 * Applies structural edits by delegating to the Composer's own services.
 *
 * <p>Each {@code apply} call is exactly one {@code mutate}, so it is one undo checkpoint in
 * the human's Composer — matching what a single Composer action does.
 */
@Service
public class ViewsheetEditService {
   @Autowired
   public ViewsheetEditService(ViewsheetSessionService sessions,
                               ComposerObjectService objects,
                               ClipboardControllerService clipboard,
                               VSObjectPropertyService propertyService,
                               ViewsheetReadService reader,
                               ComposerGroupService groups,
                               GroupingService grouping,
                               VSRefreshService refreshService,
                               CoreLifecycleService coreLifecycleService)
   {
      this.sessions = sessions;
      this.objects = objects;
      this.clipboard = clipboard;
      this.propertyService = propertyService;
      this.reader = reader;
      this.groups = groups;
      this.grouping = grouping;
      this.refreshService = refreshService;
      this.coreLifecycleService = coreLifecycleService;
   }

   /** Ops this service understands, named in the error when an unknown one arrives. */
   static final List<String> OPS = List.of(
      "move", "resize", "resize_title", "add", "remove", "rename", "copy", "cut", "paste",
      "set_z_index", "set_lock", "set_title", "group", "group_as_tab",
      "group_as_selection_container", "add_to_selection_container", "reorder_container_children",
      "ungroup", "move_from_container", "select_tab", "align", "distribute", "resize_to", "refresh",
      "refresh_viewsheet");

   /**
    * What an edit produced.
    *
    * @param assembly the final name of the assembly created by op {@code add}, {@code null} for
    *                 every other op.
    * @param warnings the warnings {@link ViewsheetSessionService#mutate} returned, for every op;
    *                 empty when the op re-ran no table or nothing failed, never null.
    */
   public record EditResult(String assembly, List<String> warnings) {
      public EditResult {
         warnings = warnings == null ? List.of() : warnings;
      }
   }

   /**
    * @return the final name of the assembly created by op {@code add} (the generated name when no
    *         {@code assembly} was requested), and the warnings the edit produced.
    */
   public EditResult apply(String sessionToken, Principal user, EditRequest request, String linkUri)
      throws Exception
   {
      String op = request.op() == null ? "" : request.op().trim().toLowerCase();

      if("add".equals(op)) {
         return add(sessionToken, user, request, linkUri);
      }

      List<String> warnings = switch(op) {
      case "move" -> move(sessionToken, user, request, linkUri);
      case "resize" -> resize(sessionToken, user, request, linkUri);
      case "resize_title" -> resizeTitle(sessionToken, user, request, linkUri);
      case "remove" -> remove(sessionToken, user, request, linkUri);
      case "rename" -> rename(sessionToken, user, request, linkUri);
      case "copy", "cut" -> copyOrCut(sessionToken, user, request, linkUri, "cut".equals(op));
      case "paste" -> paste(sessionToken, user, request, linkUri);
      case "set_z_index" -> setZIndex(sessionToken, user, request);
      case "set_lock" -> setLock(sessionToken, user, request);
      case "set_title" -> setTitle(sessionToken, user, request);
      case "group" -> group(sessionToken, user, request, linkUri);
      case "group_as_tab" -> groupAsTab(sessionToken, user, request, linkUri);
      case "group_as_selection_container" ->
         groupAsSelectionContainer(sessionToken, user, request, linkUri);
      case "add_to_selection_container" ->
         addToSelectionContainer(sessionToken, user, request, linkUri);
      case "reorder_container_children" ->
         reorderContainerChildren(sessionToken, user, request, linkUri);
      case "ungroup" -> ungroup(sessionToken, user, request, linkUri);
      case "select_tab" -> selectTab(sessionToken, user, request, linkUri);
      case "move_from_container" -> moveFromContainer(sessionToken, user, request, linkUri);
      case "align", "distribute", "resize_to" -> arrange(sessionToken, user, request, linkUri, op);
      case "refresh" -> refresh(sessionToken, user, request, linkUri);
      case "refresh_viewsheet" -> refreshWholeSheet(sessionToken, user, linkUri);
      default -> throw new IllegalArgumentException(
         "Unknown edit op '" + request.op() + "'. Supported ops: " + String.join(", ", OPS) + ".");
      };

      return new EditResult(null, warnings);
   }

   private List<String> move(String sessionToken, Principal user, EditRequest request, String linkUri)
      throws Exception
   {
      requireAssembly(request);
      requireValues(request.op(), "x", request.x(), "y", request.y());
      // Nothing else stops an assembly being parked off-canvas, where the user can neither see
      // nor select it to put it back.
      requireNonNegative(request.op(), "x", request.x(), "y", request.y());

      return sessions.mutate(sessionToken, user, (rvs, runtimeId, dispatcher) -> {
         requireExisting(rvs, request.assembly());
         requireUnlocked(rvs, request);

         MoveVSObjectEvent move = new MoveVSObjectEvent();
         move.setName(request.assembly());
         move.setxOffset(request.x());
         move.setyOffset(request.y());

         // moveObject is what actually repositions the assembly. moveObjects (plural) only calls
         // updateAnchoredLines — it is the post-move fix-up hook, not the move itself, so calling
         // it alone returns cleanly and changes nothing. ComposerObjectController does both, in
         // this order; so must we.
         objects.moveObject(runtimeId, move, user, dispatcher, linkUri);

         MultiMoveVsObjectEvent event = new MultiMoveVsObjectEvent();
         event.setEvents(new MoveVSObjectEvent[]{ move });
         objects.moveObjects(runtimeId, event, user, dispatcher, linkUri);
      });
   }

   private List<String> resize(String sessionToken, Principal user, EditRequest request, String linkUri)
      throws Exception
   {
      requireAssembly(request);
      requireValues(request.op(), "width", request.width(), "height", request.height());
      requirePositive(request.op(), "width", request.width(), "height", request.height());

      return sessions.mutate(sessionToken, user, (rvs, runtimeId, dispatcher) -> {
         AssemblyNode current = requireExisting(rvs, request.assembly());
         requireUnlocked(rvs, request);
         requireOwnSize(rvs, request.assembly());
         ensureTableDataReady(rvs, request.assembly());

         ResizeVSObjectEvent event = new ResizeVSObjectEvent();
         event.setName(request.assembly());
         event.setWidth(request.width());
         event.setHeight(request.height());
         // resizeObject also *moves* the assembly to the event's offset
         // (`new Point(max(0, xOffset), max(0, yOffset))` then `move(...)`), so leaving these unset
         // silently teleports it to 0,0. Seed them from the assembly's current position.
         event.setxOffset(current.x());
         event.setyOffset(current.y());
         objects.resizeObject(runtimeId, event, user, dispatcher, linkUri);
      });
   }

   /**
    * Warms a {@code TableDataVSAssembly}'s query result before {@code resizeObject} runs, bounded
    * to a short wait, instead of letting {@code resizeObject}'s own unconditional
    * {@code loadTableLens} call — which has no bound of its own — block the request thread for
    * however long a first-time query execution takes.
    *
    * <p>{@code resizeObject} is shared with the human Composer's own resize path
    * ({@code ComposerObjectController}), so its synchronous contract is left alone; this only
    * guards the wiz agent's call to it, ahead of time, without touching that shared method.
    *
    * <p>On timeout this throws {@link RenderNotReadyException} <em>before</em> {@code resizeObject}
    * runs, so the resize itself is not applied yet — unlike the bug this fixes, where the mutation
    * landed underneath a response that reported failure, the caller now sees a live "not ready,
    * retry" signal and the resize is guaranteed not to have happened until a retry actually
    * succeeds.
    *
    * <p>A resize needs no lens, so a table whose script throws while it loads does not stop it:
    * the warm read reports that failure as {@code null} instead of rethrowing the
    * {@code ScriptException} (which was a masked 500 on the first call and a success on the
    * second), and {@code resizeObject}'s own load surfaces it as the script-failure warning
    * {@code mutate} already returns.
    */
   private void ensureTableDataReady(RuntimeViewsheet rvs, String name) throws Exception {
      Viewsheet vs = rvs == null ? null : rvs.getViewsheet();
      Assembly assembly = vs == null ? null : vs.getAssembly(name);

      if(!(assembly instanceof TableDataVSAssembly)) {
         return;
      }

      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(box.isEmpty()) {
         return;
      }

      RenderWaitSupport.awaitOrRetry(() -> TableLensGuard.lensOrNull(box.get(), name, false),
         TABLE_WARM_MAX_ATTEMPTS * TABLE_WARM_RETRY_SLEEP_MS,
         (int) Math.max(1, (TABLE_WARM_MAX_ATTEMPTS * TABLE_WARM_RETRY_SLEEP_MS) / 1000),
         RenderNotReadyException.Subject.TABLE);
   }

   /**
    * Resizes an assembly's title bar. {@code ResizeVSObjectTitleEvent} carries a title height
    * rather than a width/height pair, so this op reads {@code height} alone.
    */
   private List<String> resizeTitle(String sessionToken, Principal user, EditRequest request,
                            String linkUri) throws Exception
   {
      requireAssembly(request);

      if(request.height() == null) {
         throw new IllegalArgumentException(
            "Edit op 'resize_title' requires 'height' — the new title-bar height in pixels.");
      }

      requirePositive(request.op(), "height", request.height());

      return sessions.mutate(sessionToken, user, (rvs, runtimeId, dispatcher) -> {
         AssemblyNode current = requireExisting(rvs, request.assembly());
         requireTitled(rvs, request.assembly(), request.op());
         requireUnlocked(rvs, request);

         ResizeVSObjectTitleEvent event = new ResizeVSObjectTitleEvent();
         event.setName(request.assembly());
         event.setTitleHeight(request.height());
         // resizeObjectTitle delegates to resizeObject, which reads width/height/offset off this
         // same event. Setting only the title height left them at 0, so a "make the title taller"
         // call collapsed the whole assembly to 1x1 at 0,0. Seed the current geometry.
         event.setWidth(current.width());
         event.setHeight(current.height());
         event.setxOffset(current.x());
         event.setyOffset(current.y());
         objects.resizeObjectTitle(runtimeId, event, user, dispatcher, linkUri);
      });
   }

   private EditResult add(String sessionToken, Principal user, EditRequest request,
                          String linkUri)
      throws Exception
   {
      if(request.type() == null) {
         throw new IllegalArgumentException(
            "Edit op 'add' requires 'type' — the AbstractSheet asset code for the assembly " +
            "(e.g. 111 text, 112 image, 125 line, 126 rectangle, 127 oval).");
      }

      requireValues(request.op(), "x", request.x(), "y", request.y());
      requireNonNegative(request.op(), "x", request.x(), "y", request.y());

      boolean resizeRequested = request.width() != null || request.height() != null;

      if(resizeRequested) {
         requireValues(request.op(), "width", request.width(), "height", request.height());
         requirePositive(request.op(), "width", request.width(), "height", request.height());
      }

      AtomicReference<String> created = new AtomicReference<>();

      List<String> warnings = sessions.mutate(sessionToken, user, (rvs, runtimeId, dispatcher) -> {
         // Checked before addNewObject: a colliding name would otherwise leave an orphan
         // auto-named assembly and resize the pre-existing one; an invalid name likewise.
         if(request.assembly() != null && !request.assembly().isBlank()) {
            AssemblyNameRules.requireValid("Edit op 'add': 'assembly'", request.assembly());
         }

         if(request.assembly() != null && !request.assembly().isBlank() &&
            rvs.getViewsheet() != null && rvs.getViewsheet().containsAssembly(request.assembly()))
         {
            throw new IllegalArgumentException(
               "Edit op 'add' cannot name the new assembly '" + request.assembly() +
               "' — an assembly with that name already exists. Pick a different 'assembly' name.");
         }

         AddNewVSObjectEvent event = new AddNewVSObjectEvent();
         event.setType(request.type());
         event.setxOffset(request.x());
         event.setyOffset(request.y());

         if(request.type() == AbstractSheet.VIEWSHEET_ASSET) {
            event.setEntry(resolveEmbeddedViewsheetEntry(rvs, request, user));
         }

         String embeddedName = null;

         if(request.type() == AbstractSheet.VIEWSHEET_ASSET && rvs.getViewsheet() != null) {
            // addNewObject returns null for an embedded viewsheet; addEmbeddedViewsheet names it
            // with exactly this deterministic call, so predict the name to rename/resize it.
            embeddedName =
               AssetUtil.getNextName(rvs.getViewsheet(), AbstractSheet.VIEWSHEET_ASSET);
         }

         String name = objects.addNewObject(runtimeId, event, user, dispatcher, linkUri);

         if(name == null && embeddedName != null) {
            if(rvs.getViewsheet().getAssembly(embeddedName) == null) {
               throw new IllegalStateException(
                  "Edit op 'add' (viewsheet): could not locate the new embedded viewsheet '" +
                  embeddedName + "' to apply 'assembly'/'width'/'height'.");
            }

            name = embeddedName;
         }

         if(name == null) {
            return;
         }

         if(rvs.getViewsheet() != null) {
            // Bug #80479: keep the worksheet table an embedded table once it is bound
            EmbeddedTableFlag.flag(rvs.getViewsheet().getAssembly(name));
         }

         if(request.assembly() != null && !request.assembly().isBlank()) {
            Viewsheet vs = rvs.getViewsheet();
            VSAssembly assembly = vs == null ? null : (VSAssembly) vs.getAssembly(name);

            if(assembly != null) {
               if(!propertyService.editObjectProperty(
                  rvs, assembly.getVSAssemblyInfo(), name, request.assembly(), linkUri, user,
                  dispatcher, true, null))
               {
                  throw new IllegalArgumentException(
                     "Edit op 'add' could not rename the new assembly '" + name + "' to '" +
                     request.assembly() + "'; it was added under the name '" + name + "'.");
               }

               name = request.assembly();
            }
         }

         created.set(name);

         if(resizeRequested) {
            ResizeVSObjectEvent resize = new ResizeVSObjectEvent();
            resize.setName(name);
            resize.setWidth(request.width());
            resize.setHeight(request.height());
            // resizeObject also *moves* the assembly to the event's offset -- seed it from the
            // position add() already placed the assembly at (request.x()/y()), the same
            // 0,0-teleport pitfall resize()'s own wrapper above already guards against.
            resize.setxOffset(request.x());
            resize.setyOffset(request.y());
            objects.resizeObject(runtimeId, resize, user, dispatcher, linkUri);
         }
      });

      return new EditResult(created.get(), warnings);
   }

   /**
    * Resolves {@code path}/{@code scope} into a permission-checked {@link AssetEntry} naming the
    * existing viewsheet asset to embed, for {@code edit(op:"add", type:200)} — the type the
    * native Composer's own "Viewsheet" toolbox entry creates when a repository-tree viewsheet is
    * dragged onto another viewsheet's canvas ({@code AddNewVSObjectEvent.entry}, consumed by
    * {@code ComposerObjectService#addEmbeddedViewsheet}). Bug #76928: this agent surface exposed
    * no way to supply that entry at all, so every {@code type:200} attempt was refused up front by
    * the plugin's own client-side type whitelist. Same {@code path}/{@code scope} shape and
    * resolution as {@code ViewsheetAssemblyAgentController#resolveDataSourceEntry}'s
    * {@code "worksheet"} branch ({@code attach_base_worksheet}), applied to
    * {@link AssetEntry.Type#VIEWSHEET} instead of {@code WORKSHEET}.
    *
    * <p>Validated here, ahead of {@code addEmbeddedViewsheet}, because that method has no null/
    * not-found handling of its own — it asserts {@code entry.isViewsheet()} (a no-op unless
    * assertions are enabled) and otherwise flows an unresolved entry straight into a raw
    * {@code NullPointerException} once it dereferences the {@code null} sheet {@code getSheet}
    * would return for a nonexistent or unreadable path.
    *
    * @throws IllegalArgumentException naming the specific missing field or resolution failure —
    *                                  never a generic message.
    */
   private AssetEntry resolveEmbeddedViewsheetEntry(RuntimeViewsheet rvs, EditRequest request,
                                                     Principal user) throws Exception
   {
      String path = request.path();

      if(path == null || path.isBlank()) {
         throw new IllegalArgumentException(
            "Edit op 'add' with type:200 (viewsheet) requires 'path' — the existing viewsheet " +
            "asset to embed as a component (e.g. \"Sample Dashboards/Sales Summary\").");
      }

      String trimmedPath = path.trim();

      if(trimmedPath.indexOf('^') >= 0) {
         throw new IllegalArgumentException(
            "Edit op 'add' with type:200 (viewsheet): 'path' must not contain '^'.");
      }

      IdentityID uname = IdentityID.getIdentityIDFromKey(user.getName());
      int assetScope = WizUtil.resolveAssetScope(request.scope());
      IdentityID owner = assetScope == AssetRepository.USER_SCOPE ? uname : null;
      AssetEntry entry = new AssetEntry(assetScope, AssetEntry.Type.VIEWSHEET, trimmedPath, owner,
                                        uname.orgID);

      AssetRepository rep = rvs.getAssetRepository();
      Object resolved;

      try {
         resolved = rep.getSheet(entry, user, true, AssetContent.ALL, false);
      }
      catch(Exception e) {
         throw new IllegalArgumentException(
            "no viewsheet named '" + trimmedPath + "' was found, or you lack permission to " +
            "read it", e);
      }

      if(resolved == null) {
         throw new IllegalArgumentException(
            "no viewsheet named '" + trimmedPath + "' was found, or you lack permission to " +
            "read it");
      }

      if(Objects.equals(entry, rvs.getEntry())) {
         throw new IllegalArgumentException(
            Catalog.getCatalog().getString("common.selfUseForbidden") +
            " A viewsheet cannot embed itself ('" + trimmedPath + "').");
      }

      return entry;
   }

   private List<String> remove(String sessionToken, Principal user, EditRequest request, String linkUri)
      throws Exception
   {
      requireAssembly(request);

      return sessions.mutate(sessionToken, user, (rvs, runtimeId, dispatcher) -> {
         requireExisting(rvs, request.assembly());

         // An annotation is three linked assemblies. Removing one leaves the survivors
         // pointing at a name that no longer resolves, and nothing reports the orphaning.
         Viewsheet vs = rvs == null ? null : rvs.getViewsheet();
         VSAssembly target = vs == null ? null : vs.getAssembly(request.assembly());

         if(target != null && AnnotationFamily.isPart(target)) {
            throw AnnotationFamily.removeRefusal(request.assembly());
         }

         objects.removeObject(runtimeId, request.assembly(), linkUri, user, dispatcher);
      });
   }

   /**
    * Renames through the Composer's own property path, which also requalifies references to
    * the old name. The capturing dispatcher matters most here: a rename that the service
    * refuses — a dependency cycle, say — is reported as an ERROR command and a normal return,
    * so without capture it would look like success.
    */
   private List<String> rename(String sessionToken, Principal user, EditRequest request, String linkUri)
      throws Exception
   {
      requireAssembly(request);

      if(request.newName() == null || request.newName().isBlank()) {
         throw new IllegalArgumentException(
            "Edit op 'rename' requires 'newName' — the new assembly name.");
      }

      if(!request.assembly().equals(request.newName())) {
         AssemblyNameRules.requireValid("Edit op 'rename': 'newName'", request.newName());
      }

      return sessions.mutate(sessionToken, user, (rvs, runtimeId, dispatcher) -> {
         // Through the shared guard, so the message lists the names that do exist and every op
         // reports a bad name the same way.
         requireExisting(rvs, request.assembly());

         Viewsheet vs = rvs.getViewsheet();
         VSAssembly assembly = vs == null ? null : (VSAssembly) vs.getAssembly(request.assembly());

         if(assembly == null) {
            throw new IllegalArgumentException(
               "Unknown assembly '" + request.assembly() + "'.");
         }

         if(!request.assembly().equals(request.newName()) &&
            vs.containsAssembly(request.newName()))
         {
            throw new IllegalArgumentException(
               "Cannot rename '" + request.assembly() + "' to '" + request.newName() +
               "' — an assembly named '" + request.newName() + "' already exists.");
         }

         propertyService.editObjectProperty(rvs, assembly.getVSAssemblyInfo(),
                                            request.assembly(), request.newName(),
                                            linkUri, user, dispatcher);
      });
   }

   private List<String> copyOrCut(String sessionToken, Principal user, EditRequest request,
                          String linkUri, boolean cut) throws Exception
   {
      List<String> names = request.assemblies();

      if(names == null || names.isEmpty()) {
         throw new IllegalArgumentException(
            "Edit op '" + request.op() + "' requires 'assemblies' with at least one name.");
      }

      return sessions.mutate(sessionToken, user, (rvs, runtimeId, dispatcher) -> {
         CopyVSObjectsEvent event = new CopyVSObjectsEvent();
         event.setObjects(names.toArray(new String[0]));
         event.setCut(cut);
         clipboard.copyOrCut(runtimeId, event, user, dispatcher, linkUri);
      });
   }

   private List<String> paste(String sessionToken, Principal user, EditRequest request,
                              String linkUri)
      throws Exception
   {
      requireValues(request.op(), "x", request.x(), "y", request.y());
      requireNonNegative(request.op(), "x", request.x(), "y", request.y());

      return sessions.mutate(sessionToken, user, (rvs, runtimeId, dispatcher) ->
         clipboard.pasteObject(runtimeId, request.x(), request.y(), user, dispatcher, linkUri));
   }

   private List<String> setZIndex(String sessionToken, Principal user, EditRequest request)
      throws Exception
   {
      requireAssembly(request);

      if(request.zIndex() == null) {
         throw new IllegalArgumentException("Edit op 'set_z_index' requires 'zIndex'.");
      }

      return sessions.mutate(sessionToken, user, (rvs, runtimeId, dispatcher) -> {
         requireExisting(rvs, request.assembly());

         ChangeVSObjectLayerEvent event = new ChangeVSObjectLayerEvent();
         event.setName(request.assembly());
         event.setzIndex(request.zIndex());
         objects.changeZIndex(runtimeId, event, user, dispatcher);
      });
   }

   private List<String> setLock(String sessionToken, Principal user, EditRequest request)
      throws Exception
   {
      requireAssembly(request);

      if(request.locked() == null) {
         throw new IllegalArgumentException(
            "Edit op 'set_lock' requires 'locked' (true to lock, false to unlock).");
      }

      return sessions.mutate(sessionToken, user, (rvs, runtimeId, dispatcher) -> {
         requireExisting(rvs, request.assembly());
         requireLockable(rvs, request.assembly());

         LockVSObjectEvent event = new LockVSObjectEvent();
         event.setName(request.assembly());
         event.setLocked(request.locked());
         objects.changeLockState(runtimeId, event, user, dispatcher);
      });
   }

   private List<String> setTitle(String sessionToken, Principal user, EditRequest request)
      throws Exception
   {
      requireAssembly(request);

      if(request.title() == null) {
         throw new IllegalArgumentException("Edit op 'set_title' requires 'title'.");
      }

      return sessions.mutate(sessionToken, user, (rvs, runtimeId, dispatcher) -> {
         requireExisting(rvs, request.assembly());
         requireTitled(rvs, request.assembly(), request.op());

         ChangeVSObjectTextEvent event = new ChangeVSObjectTextEvent();
         event.setName(request.assembly());
         event.setText(request.title());
         // changeTitle builds nothing, so a chart whose script fails would read as a clean
         // success; guarded() reports it as the named warning (a non-chart is untouched).
         ChartRenderCheck.guarded(rvs, request.assembly(), dispatcher,
                                  () -> objects.changeTitle(runtimeId, event, user, dispatcher));
      });
   }

   private List<String> group(String sessionToken, Principal user, EditRequest request, String linkUri)
      throws Exception
   {
      List<String> names = request.assemblies();

      if(names == null || names.size() < 2) {
         throw new IllegalArgumentException(
            "Edit op 'group' requires 'assemblies' with at least two assembly names.");
      }

      return sessions.mutate(sessionToken, user, (rvs, runtimeId, dispatcher) -> {
         // Bug #79199: ComposerGroupService.groupComponents has no type check and the Composer
         // UI shared with it gates Group in the client (viewsheet-pane.component.ts,
         // isGroupActionEnabled: disabled when any focused object is a Selection Container, and
         // when fewer than two distinct objects are focused). Enforce those two rules here, before
         // anything is mutated. Resolving each name also turns an unknown name into a clear error
         // instead of the NullPointerException groupComponents raised.
         Viewsheet vs = rvs.getViewsheet();
         Set<String> distinct = new HashSet<>();

         for(String name : names) {
            VSAssembly assembly = requireVSAssembly(rvs, vs, name);

            if(assembly instanceof CurrentSelectionVSAssembly) {
               throw new IllegalArgumentException(
                  "'" + name + "' is a Selection Container, which cannot be grouped (the " +
                  "Composer disables Group for it). edit(op:'group') only combines other " +
                  "assemblies into a Group; to combine selection filters use " +
                  "edit(op:'group_as_selection_container').");
            }

            distinct.add(name);
         }

         if(distinct.size() < 2) {
            throw new IllegalArgumentException(
               "Edit op 'group' requires at least two different assembly names; got " + names + ".");
         }

         groups.groupComponents(runtimeId, GroupVSObjectsEvent.builder().objects(names).build(),
                                linkUri, user, dispatcher);
      });
   }

   /**
    * Creates a Tab combining the given assemblies -- the container the native Composer's
    * "combine components into a tabbed view" gesture produces. {@code group}'s
    * {@code ComposerGroupService} is architecturally incapable of producing one (it only ever
    * builds a {@code GroupContainer}); {@link GroupingService#groupComponents} is pairwise, so
    * the first two names form the tab and each subsequent name is folded into that same tab by
    * calling it again against the first assembly, which by then already resolves to a member of
    * the tab.
    */
   private List<String> groupAsTab(String sessionToken, Principal user, EditRequest request,
                           String linkUri) throws Exception
   {
      List<String> names = request.assemblies();

      if(names == null || names.size() < 2) {
         throw new IllegalArgumentException(
            "Edit op 'group_as_tab' requires 'assemblies' with at least two assembly names.");
      }

      return sessions.mutate(sessionToken, user, (rvs, runtimeId, dispatcher) -> {
         Viewsheet vs = rvs.getViewsheet();
         VSAssembly first = requireVSAssembly(rvs, vs, names.get(0));

         for(int i = 1; i < names.size(); i++) {
            VSAssembly next = requireVSAssembly(rvs, vs, names.get(i));
            grouping.groupComponents(rvs, first, next, false, linkUri, dispatcher);
         }
      });
   }

   /**
    * Chooses which member of a Tab is showing -- the state change the native Composer's click on
    * a tab button makes ({@code VSTabService.changeTab}). {@code group_as_tab} leaves the
    * last-added member selected, and nothing else reaches the Tab's selected page.
    * {@code assembly} may name the Tab or any of its members, which resolves to the Tab holding
    * it.
    */
   private List<String> selectTab(String sessionToken, Principal user, EditRequest request,
                                  String linkUri) throws Exception
   {
      requireAssembly(request);
      if(request.page() == null || request.page().isBlank()) {
         throw new IllegalArgumentException(
            "Edit op 'select_tab' requires 'page' — the Tab member to show.");
      }

      return sessions.mutate(sessionToken, user, (rvs, runtimeId, dispatcher) -> {
         Viewsheet vs = rvs.getViewsheet();
         VSAssembly assembly = requireVSAssembly(rvs, vs, request.assembly());
         Assembly resolved = assembly instanceof TabVSAssembly ? assembly : assembly.getContainer();

         if(!(resolved instanceof TabVSAssembly tab)) {
            throw new IllegalArgumentException(
               "'" + request.assembly() + "' is not a Tab, nor a member of one -- " +
               "edit(op:'select_tab') takes a Tab (from group_as_tab) or one of its members.");
         }

         List<String> pages = tab.getAssemblies() == null
            ? List.of() : List.of(tab.getAssemblies());

         if(!pages.contains(request.page())) {
            throw new IllegalArgumentException(
               "'" + request.page() + "' is not a page of Tab '" + tab.getAbsoluteName() +
               "' (pages: " + String.join(", ", pages) + ").");
         }

         TabVSAssemblyInfo info = (TabVSAssemblyInfo) tab.getVSAssemblyInfo();
         info.setSelectedValue(request.page());
         info.setSelected(null);
         coreLifecycleService.execute(
            rvs, tab.getAbsoluteName(), linkUri, VSAssembly.VIEW_CHANGED, dispatcher);
      });
   }

   /**
    * Creates a Selection Container ({@code CurrentSelectionVSAssembly}) combining the given
    * selection filters (one or more) -- the container the native Composer's "combine filters
    * into one compacted panel" gesture produces. Unlike {@link #groupAsTab}, {@code GroupingService}'s
    * {@code selection=true} mode has no lazy-create fallback (it asserts the container already
    * exists), so the container is built here first via the same factory {@code add} already
    * uses, then each named filter is folded in with the same call
    * {@code VSBindingService.addAssembly} uses for "drag a new filter onto an existing Selection
    * Container".
    */
   private List<String> groupAsSelectionContainer(String sessionToken, Principal user,
                                          EditRequest request, String linkUri) throws Exception
   {
      List<String> names = request.assemblies();

      if(names == null || names.isEmpty()) {
         throw new IllegalArgumentException(
            "Edit op 'group_as_selection_container' requires 'assemblies' with at least one " +
            "assembly name.");
      }

      if(new HashSet<>(names).size() != names.size()) {
         throw new IllegalArgumentException(
            "Edit op 'group_as_selection_container' requires distinct assembly names; got " +
            names + ".");
      }

      return sessions.mutate(sessionToken, user, (rvs, runtimeId, dispatcher) -> {
         Viewsheet vs = rvs.getViewsheet();
         List<VSAssembly> members = new ArrayList<>();

         for(String name : names) {
            VSAssembly assembly = requireVSAssembly(rvs, vs, name);

            if(!(assembly instanceof AbstractSelectionVSAssembly)) {
               throw new IllegalArgumentException(
                  "'" + name + "' is a " + assembly.getClass().getSimpleName() + ", not a " +
                  "selection filter -- edit(op:'group_as_selection_container') only combines " +
                  "Selection List, Selection Tree, Time Slider or Calendar assemblies.");
            }

            members.add(assembly);
         }

         CurrentSelectionVSAssembly container = (CurrentSelectionVSAssembly) VSEventUtil
            .createVSAssembly(rvs, AbstractSheet.CURRENTSELECTION_ASSET);
         Point[] locs = GroupContainerVSAssembly.getUpperLeftAndBottomRight(
            vs, names.toArray(new String[0]));
         container.setPixelOffset(locs[0]);
         container.setPixelSize(new Dimension(locs[1].x - locs[0].x, locs[1].y - locs[0].y));

         coreLifecycleService.addDeleteVSObject(rvs, container, dispatcher);

         for(VSAssembly member : members) {
            grouping.groupComponents(rvs, container, member, true, linkUri, dispatcher);
         }

         // groupComponents places each child at the container's bottom edge, i.e. outside the
         // container's own box (a single filter included); reflow under the title row, as
         // add_to_selection_container does.
         container.layout();
         coreLifecycleService.refreshVSAssembly(rvs, container, dispatcher);
      });
   }

   /**
    * Adds existing selection filters to an EXISTING Selection Container, optionally at a position
    * -- the native Composer's "drag a filter onto a container" gesture
    * ({@code LayoutOptionDialogService}), with the container itself left alone: title, Show
    * Current Selections, adhoc flag and every child's selected values are untouched, because
    * {@code GroupingService.groupComponents(selection=true)} writes only the filter's own layout
    * and the container's child list. {@code index} is the 0-based slot of the first added filter
    * (omitted: append); the k-th added filter lands at {@code index + k}, the same move
    * {@code VSBindingService.insertChild} makes.
    *
    * <p>Every check runs before the first mutation, so a bad later name never leaves the earlier
    * ones already moved. {@code groupComponents} is deliberately never handed a filter that is
    * already a child of this container: it would re-append it and drop the first occurrence,
    * silently moving it to the end.
    */
   private List<String> addToSelectionContainer(String sessionToken, Principal user,
                                                EditRequest request, String linkUri)
      throws Exception
   {
      String containerName = containerName(request);
      List<String> names = request.assemblies();

      if(names == null || names.isEmpty()) {
         throw new IllegalArgumentException(
            "Edit op 'add_to_selection_container' requires 'assemblies' with at least one " +
            "selection filter name to add.");
      }

      return sessions.mutate(sessionToken, user, (rvs, runtimeId, dispatcher) -> {
         Viewsheet vs = rvs.getViewsheet();
         CurrentSelectionVSAssembly container = requireSelectionContainer(
            rvs, vs, containerName, request.op());
         List<String> current = childrenOf(container);
         int size = current.size();
         int index = request.index() == null ? size : request.index();

         if(index < 0 || index > size) {
            throw new IllegalArgumentException(
               "'index' " + index + " is out of range for Selection Container '" + containerName +
               "', which has " + size + " child" + (size == 1 ? "" : "ren") +
               " -- use 0.." + size + " (" + size + " appends).");
         }

         List<VSAssembly> filters = new ArrayList<>();
         Set<String> seen = new HashSet<>();

         for(String name : names) {
            if(name == null || name.isBlank()) {
               throw new IllegalArgumentException(
                  "Edit op 'add_to_selection_container' 'assemblies' contains a blank name.");
            }

            if(name.equals(container.getAbsoluteName())) {
               throw new IllegalArgumentException(
                  "Selection Container '" + name + "' cannot be added to itself -- 'assemblies' " +
                  "lists the filters to add, 'assembly' names the container.");
            }

            if(!seen.add(name)) {
               throw new IllegalArgumentException(
                  "'" + name + "' is listed more than once in 'assemblies'.");
            }

            VSAssembly filter = requireVSAssembly(rvs, vs, name);

            if(!(filter instanceof AbstractSelectionVSAssembly)) {
               throw new IllegalArgumentException(
                  "'" + name + "' is a " + filter.getClass().getSimpleName() + ", not a " +
                  "selection filter -- edit(op:'add_to_selection_container') only adds " +
                  "Selection List, Selection Tree, Time Slider or Calendar assemblies.");
            }

            if(current.contains(name) || current.contains(filter.getName())) {
               throw new IllegalArgumentException(
                  "'" + name + "' is already a child of Selection Container '" + containerName +
                  "' -- to change its position use edit(op:'reorder_container_children').");
            }

            VSAssembly parent = filter.getContainer();

            if(parent != null && !(parent instanceof CurrentSelectionVSAssembly)) {
               throw new IllegalArgumentException(
                  "'" + name + "' is inside " + parent.getClass().getSimpleName()
                     .replace("VSAssembly", "") + " '" + parent.getAbsoluteName() + "' -- take " +
                  "it out first with edit(op:'move_from_container'), then add it to the " +
                  "Selection Container.");
            }

            filters.add(filter);
         }

         for(int k = 0; k < filters.size(); k++) {
            grouping.groupComponents(rvs, container, filters.get(k), true, linkUri, dispatcher);

            // groupComponents appends; move the filter from its appended slot to the requested
            // one. A plain append needs no move.
            if(index != size) {
               container.update(size + k, index + k, false);
            }
         }

         // The append path places a child at the container's bottom edge, the indexed path
         // re-flows every child from the title rows; reflow on both so the result does not depend
         // on whether an index was given.
         container.layout();
         coreLifecycleService.refreshVSAssembly(rvs, container, dispatcher);
      });
   }

   /**
    * Reorders the children of a Selection Container to the given complete order -- the native
    * Composer's drag-reorder ({@code VSSelectionContainerService.applySelection} for a
    * {@code MoveSelectionChildEvent}), applied as
    * {@code CurrentSelectionVSAssembly.update(from, to, false)} moves. Declarative:
    * {@code assemblies} must be a permutation of the current children, so a stale or partial list
    * fails with the current order instead of guessing. Already in that order is a no-op.
    */
   private List<String> reorderContainerChildren(String sessionToken, Principal user,
                                                 EditRequest request, String linkUri)
      throws Exception
   {
      String containerName = containerName(request);
      List<String> desired = request.assemblies();

      if(desired == null || desired.isEmpty()) {
         throw new IllegalArgumentException(
            "Edit op 'reorder_container_children' requires 'assemblies' -- the container's " +
            "complete children in the new order.");
      }

      return sessions.mutate(sessionToken, user, (rvs, runtimeId, dispatcher) -> {
         Viewsheet vs = rvs.getViewsheet();

         if(requireVSAssembly(rvs, vs, containerName) instanceof TabVSAssembly tab) {
            if(reorderTabPages(tab, desired)) {
               coreLifecycleService.execute(
                  rvs, tab.getAbsoluteName(), linkUri, VSAssembly.VIEW_CHANGED, dispatcher);
            }

            return;
         }

         CurrentSelectionVSAssembly container = requireSelectionContainer(
            rvs, vs, containerName, request.op());
         List<String> order = new ArrayList<>(childrenOf(container));

         if(new HashSet<>(desired).size() != desired.size() || desired.size() != order.size() ||
            !new HashSet<>(order).equals(new HashSet<>(desired)))
         {
            throw new IllegalArgumentException(
               "'assemblies' must list every child of Selection Container '" + containerName +
               "' exactly once, in the new order. Current children, in order: " + order + ".");
         }

         if(order.equals(desired)) {
            return;
         }

         for(int p = 0; p < desired.size(); p++) {
            int from = order.indexOf(desired.get(p));

            if(from != p) {
               container.update(from, p, false);
               order.add(p, order.remove(from));
            }
         }

         container.layout();
         coreLifecycleService.refreshVSAssembly(rvs, container, dispatcher);
      });
   }

   /**
    * Puts the pages of a Tab in the given complete order, as the tab list dialog's move up/down
    * does: the labels move with their pages (the dialog moves both lists by the same index), so
    * a page keeps its label. A tab with no labels stays without. A page that had no label while
    * others did gets its own name as its label, which is what the dialog stores on apply. The
    * selected page is kept by name.
    *
    * @return false when the tab was already in that order and nothing changed.
    */
   private static boolean reorderTabPages(TabVSAssembly tab, List<String> desired) {
      List<String> order = new ArrayList<>(childrenOf(tab));

      if(new HashSet<>(desired).size() != desired.size() || desired.size() != order.size() ||
         !new HashSet<>(order).equals(new HashSet<>(desired)))
      {
         throw new IllegalArgumentException(
            "'assemblies' must list every page of Tab '" + tab.getAbsoluteName() +
            "' exactly once, in the new order. Current pages, in order: " + order + ".");
      }

      if(order.equals(desired)) {
         return false;
      }

      String[] labels = tab.getLabelsValue();
      String[] moved = null;

      if(labels != null && labels.length > 0) {
         moved = new String[desired.size()];

         for(int p = 0; p < moved.length; p++) {
            int from = order.indexOf(desired.get(p));
            String label = from < labels.length ? labels[from] : null;
            moved[p] = label == null || label.isEmpty() ? desired.get(p) : label;
         }
      }

      tab.setAssemblies(desired.toArray(new String[0]));

      if(moved != null) {
         tab.setLabelsValue(moved);
      }

      return true;
   }

   /** The container name: {@code assembly}, or its alias {@code container}; a conflict is loud. */
   private static String containerName(EditRequest request) {
      String assembly = request.assembly() == null || request.assembly().isBlank()
         ? null : request.assembly();
      String container = request.container() == null || request.container().isBlank()
         ? null : request.container();

      if(assembly != null && container != null && !assembly.equals(container)) {
         throw new IllegalArgumentException(
            "Edit op '" + request.op() + "' got 'assembly' '" + assembly + "' and 'container' '" +
            container + "' -- they name the same thing (the Selection Container); pass one.");
      }

      if(assembly == null && container == null) {
         throw new IllegalArgumentException(
            "Edit op '" + request.op() + "' requires 'assembly' -- the Selection Container name.");
      }

      return assembly != null ? assembly : container;
   }

   private CurrentSelectionVSAssembly requireSelectionContainer(RuntimeViewsheet rvs, Viewsheet vs,
                                                                String name, String op)
   {
      VSAssembly assembly = requireVSAssembly(rvs, vs, name);

      if(!(assembly instanceof CurrentSelectionVSAssembly container)) {
         VSAssembly parent = assembly.getContainer();
         throw new IllegalArgumentException(
            "'" + name + "' is a " + assembly.getClass().getSimpleName().replace("VSAssembly", "") +
            ", not a Selection Container" +
            (parent instanceof CurrentSelectionVSAssembly
               ? " -- it is a child of Selection Container '" + parent.getAbsoluteName() +
                  "', pass that name as 'assembly'"
               : "") + ". edit(op:'" + op + "') works on a Selection Container " +
            "(edit op 'add' type 'SelectionContainer', or group_as_selection_container)" +
            ("reorder_container_children".equals(op) ? ", or on a Tab (group_as_tab)." : "."));
      }

      // groupComponents sends the filter to the GROUP when its target sits in one; a Tab is fine.
      VSAssembly parent = container.getContainer();

      if(parent != null && !(parent instanceof TabVSAssembly)) {
         throw new IllegalArgumentException(
            "Selection Container '" + name + "' is inside Group '" + parent.getAbsoluteName() +
            "' -- take it out first with edit(op:'move_from_container'), then edit its children.");
      }

      return container;
   }

   private static List<String> childrenOf(AbstractContainerVSAssembly container) {
      String[] children = container.getAssemblies();
      return children == null ? List.of() : List.of(children);
   }

   private VSAssembly requireVSAssembly(RuntimeViewsheet rvs, Viewsheet vs, String name) {
      requireExisting(rvs, name);
      VSAssembly assembly = vs == null ? null : (VSAssembly) vs.getAssembly(name);

      if(assembly == null) {
         throw new IllegalArgumentException("Unknown assembly '" + name + "'.");
      }

      return assembly;
   }

   private List<String> ungroup(String sessionToken, Principal user, EditRequest request, String linkUri)
      throws Exception
   {
      requireAssembly(request);

      return sessions.mutate(sessionToken, user, (rvs, runtimeId, dispatcher) -> {
         requireExisting(rvs, request.assembly());

         Viewsheet vs = rvs == null ? null : rvs.getViewsheet();
         VSAssembly assembly = vs == null ? null : (VSAssembly) vs.getAssembly(request.assembly());

         // group_as_tab produces a TabVSAssembly, not a GroupContainerVSAssembly --
         // ComposerGroupService.ungroup only unwraps the latter and silently no-ops on
         // anything else, which would otherwise make this op accept a Tab name and do nothing.
         if(assembly instanceof TabVSAssembly) {
            throw new IllegalArgumentException(
               "'" + request.assembly() + "' is a Tab, not a Group -- edit(op:'ungroup') only " +
               "reverses the GroupContainer that group creates; it does not undo a Tab created " +
               "by group_as_tab. To take an assembly out of the tab, use " +
               "edit(op:'move_from_container') on it instead -- the tab is removed " +
               "automatically once only one assembly remains in it.");
         }

         // Same failure class as the Tab guard above: group_as_selection_container produces a
         // CurrentSelectionVSAssembly, which ComposerGroupService.ungroup also does not unwrap.
         if(assembly instanceof CurrentSelectionVSAssembly) {
            throw new IllegalArgumentException(
               "'" + request.assembly() + "' is a Selection Container, not a Group -- " +
               "edit(op:'ungroup') only reverses the GroupContainer that group creates; it does " +
               "not undo a Selection Container created by group_as_selection_container. To take " +
               "an assembly out of it, use edit(op:'move_from_container') on it instead (to add " +
               "one, edit(op:'add_to_selection_container'); to reorder, " +
               "edit(op:'reorder_container_children')) -- " +
               "unlike a Tab or Group, the container is NOT removed automatically when it is " +
               "down to one member; remove it explicitly with edit(op:'remove') once empty.");
         }

         // ComposerGroupService.ungroup unwraps the assembly itself when it is a group, or its
         // container when that is a group (a child of a group), and silently no-ops otherwise.
         VSAssembly container = assembly == null ? null : assembly.getContainer();

         if(assembly != null && !(assembly instanceof GroupContainerVSAssembly) &&
            !(container instanceof GroupContainerVSAssembly))
         {
            throw new IllegalArgumentException(
               "'" + request.assembly() + "' is not a Group and is not inside one, so there is " +
               "nothing to ungroup -- edit(op:'ungroup') only reverses the GroupContainer that " +
               "group creates." +
               (container == null ? "" :
                  " It is inside '" + container.getName() + "'; to take it out of that " +
                  "container, use edit(op:'move_from_container') on it instead."));
         }

         groups.ungroup(runtimeId, request.assembly(), linkUri, user, dispatcher);
      });
   }

   /**
    * PVA-010: forces the named assembly to re-execute its query and re-render, picking up a
    * worksheet-side change (e.g. a ranking/aggregate edit) made after the chart was already
    * bound — the same mechanism {@code VSRefreshService.refreshVsAssembly} (reached via
    * {@code /vs/refresh/assembly}) already performs for the Composer's own UI when the binding
    * pane changes an assembly's binding, including resetting the sandbox and re-executing the
    * assembly's query, not merely re-rendering it.
    */
   private List<String> refresh(String sessionToken, Principal user, EditRequest request,
                                String linkUri)
      throws Exception
   {
      // Only set_title and refresh are chart-checked: refresh is an explicit "recompute this
      // chart", where a clean ok is most misleading. refresh_viewsheet names no chart, and
      // move/resize/rename/paste/group ops do not change what the chart reads, so they are left
      // out to avoid a graph build per layout call.
      requireAssembly(request);

      List<String> keptForms = new ArrayList<>();

      List<String> warnings = sessions.mutate(sessionToken, user, (rvs, runtimeId, dispatcher) -> {
         requireExisting(rvs, request.assembly());
         discardCachedSourceData(rvs, request.assembly());
         RefreshVSAssemblyEvent event = RefreshVSAssemblyEvent.builder()
            .vsRuntimeId(runtimeId)
            .assemblyName(request.assembly())
            .build();
         // Bug #80876: the re-execution calls ViewsheetSandbox.syncFormData for the assembly and
         // everything that depends on it, which drops a Form table's pending edits. Protect them
         // as refreshWholeSheet does (Bug #80482); a refresh changes no data or condition.
         ViewsheetSandbox box = rvs.getViewsheetSandbox().orElse(null);

         try {
            if(box != null) {
               keptForms.addAll(
                  FormTableProtection.protectBuiltChangedFormTables(box, rvs.getViewsheet()));
            }

            ChartRenderCheck.guarded(
               rvs, request.assembly(), dispatcher,
               () -> refreshService.refreshVsAssembly(runtimeId, event, dispatcher, linkUri,
                                                      user));
         }
         finally {
            if(box != null) {
               box.clearScriptChangedFormSet();
            }
         }
      });

      if(keptForms.isEmpty()) {
         return warnings;
      }

      List<String> result = new ArrayList<>(warnings == null ? List.of() : warnings);
      result.add("Form table " + String.join(", ", keptForms) + " has pending (not yet applied) " +
                 "row edits, which were kept, so it was NOT reloaded from its source by this " +
                 "refresh. Commit the edits with form_table_apply and refresh again to reload it.");
      return result;
   }

   /**
    * Bug #80147: makes the per-assembly refresh read the worksheet source afresh. The sandbox
    * serves a data-bound assembly's query result from a cache that is discarded only when the
    * runtime's touch timestamp passes the entry's creation time, and {@code refreshVsAssembly}
    * re-executes the assembly without ever advancing it, so a source changed after the first
    * load (then {@code refresh_data} on the worksheet) kept coming back stale. The whole-sheet
    * refresh advances both timestamps the same way. The timestamp is runtime-wide, so other
    * assemblies' cached results are also dropped at their next read, which is harmless. A
    * selection list/tree also keeps its values in per-table metadata that a timestamp does not
    * clear, so the metadata of the tables the refreshed selection filters is dropped too.
    */
   private static void discardCachedSourceData(RuntimeViewsheet rvs, String assemblyName) {
      Optional<ViewsheetSandbox> sandbox = rvs == null ? Optional.empty() : rvs.getViewsheetSandbox();

      if(sandbox.isEmpty()) {
         return;
      }

      ViewsheetSandbox box = sandbox.get();
      box.lockWrite();

      try {
         long now = System.currentTimeMillis();
         rvs.setTouchTimestamp(now);
         box.setTouchTimestamp(now);
         Viewsheet vs = rvs.getViewsheet();
         VSAssembly assembly = vs == null ? null : vs.getAssembly(assemblyName);

         if(assembly instanceof SelectionVSAssembly selection) {
            List<String> tables = selection.getTableNames();

            if(tables != null) {
               tables.forEach(box::resetTableMetaData);
            }
         }
      }
      finally {
         box.unlockWrite();
      }
   }

   /**
    * PSM-004 fix C: forces the WHOLE viewsheet to reset and re-render -- the same sheet-level
    * refresh {@code VSRefreshController}'s {@code /vs/refresh} performs for the Composer UI's
    * own Refresh toolbar button ({@code VSRefreshService.refreshViewsheet}), previously reachable
    * only by a human clicking that button. No assembly is named; this is a sibling of
    * {@code refresh} (per-assembly), not a synonym for it -- in particular it is the one MCP-only
    * recovery path from a wedged runtime (e.g. a failed whole-sheet
    * {@code get_viewsheet_image()}) that does not require a human at the browser UI.
    */
   private List<String> refreshWholeSheet(String sessionToken, Principal user, String linkUri)
      throws Exception
   {
      // assembly scripts that fail during the reset only land in ASSET_EXCEPTIONS (Bug #79623)
      // Bug #83824: a refresh is no edit, so it adds no undo checkpoint; otherwise each layout
      // write (which refreshes the Composer) costs the user one invisible Ctrl+Z.
      return AssetScriptFailureWarnings.collect(() ->
         sessions.mutateWithoutCheckpoint(sessionToken, user, (rvs, runtimeId, dispatcher) -> {
            // Bug #80482: the refresh calls ViewsheetSandbox.syncFormData for every Form table,
            // which drops each table's pending edits. Protect them the way Bug #80034 does for a
            // script run; a refresh changes no data or condition, so keeping them is sound.
            ViewsheetSandbox box = rvs.getViewsheetSandbox().orElse(null);

            try {
               if(box != null) {
                  FormTableProtection.protectBuiltChangedFormTables(box, rvs.getViewsheet());
               }

               refreshService.refreshViewsheet(
                  runtimeId, VSRefreshEvent.builder().confirmed(false).build(), user, dispatcher,
                  linkUri);

               // Bug #81549: the Composer's Layout dropdown is filled only from
               // SetViewsheetInfoCommand.layouts, which the sheet refresh does not resend, so a
               // print/device layout written by the agent stayed unlisted until a save. The
               // mutation dispatcher only captures commands, so push through the paired socket.
               sessions.broadcastViewsheetInfo(rvs, runtimeId, user);
            }
            finally {
               if(box != null) {
                  box.clearScriptChangedFormSet();
               }
            }
         }));
   }

   private List<String> moveFromContainer(String sessionToken, Principal user, EditRequest request,
                                  String linkUri) throws Exception
   {
      requireAssembly(request);
      requireValues(request.op(), "x", request.x(), "y", request.y());
      requireNonNegative(request.op(), "x", request.x(), "y", request.y());

      return sessions.mutate(sessionToken, user, (rvs, runtimeId, dispatcher) -> {
         AssemblyNode current = requireExisting(rvs, request.assembly());
         requireUnlocked(rvs, request);

         // 'container' was accepted and never read -- the Composer service infers the parent from
         // the assembly, so naming the wrong container, or one the assembly is not in, returned
         // ok. Checking it makes the parameter mean something instead of being decoration.
         if(request.container() != null && !request.container().isBlank() &&
            !request.container().equals(current.container()))
         {
            throw new IllegalArgumentException(
               "'" + request.assembly() + "' is not in container '" + request.container() +
               "'. It is " + (current.container() == null
                  ? "not in any container" : "in '" + current.container() + "'") +
               ". Omit 'container' to move it out of whichever container it is in.");
         }

         // Without a container the Composer service returns silently, so the call reported
         // "Applied" for an assembly that was never in a container.
         if(current.container() == null) {
            throw new IllegalArgumentException(
               "'" + request.assembly() + "' is not in any container, so there is nothing to " +
               "move it out of. Use edit(op:'move') to reposition it.");
         }

         MoveVSObjectEvent event = new MoveVSObjectEvent();
         event.setName(request.assembly());
         event.setxOffset(request.x());
         event.setyOffset(request.y());
         objects.moveFromContainer(runtimeId, event, user, dispatcher, linkUri);

         // The Composer service treats a drop point inside the container's rectangle as "dropped
         // back in" (java.awt.Rectangle.contains: left/top edges inside, right/bottom edges
         // outside) and returns without removing anything or reporting it. Check the outcome
         // rather than re-deriving the geometry, which can differ by layout.
         AssemblyNode after = requireExisting(rvs, request.assembly());

         if(current.container().equals(after.container())) {
            boolean group = reader.read(rvs).assemblies().stream()
               .anyMatch(n -> n.name().equals(current.container()) &&
                         "GroupContainer".equals(n.type()));

            if(!group) {
               throw new IllegalArgumentException(
                  "'" + request.assembly() + "' was not moved out of container '" +
                  current.container() + "': the point (" + request.x() + ", " + request.y() +
                  ") lies inside the container's rectangle, which the product treats as " +
                  "dropping it back in. Choose a point outside that rectangle (its left/top " +
                  "edges are inside, its right/bottom edges are outside).");
            }

            // Inside a Group container a drop only repositions the child within the group.
            MessageCommand command = new MessageCommand();
            command.setType(MessageCommand.Type.WARNING);
            command.setMessage("'" + request.assembly() + "' is still in Group '" +
               current.container() + "': the point lies inside the group, so it was only " +
               "repositioned within it. Use a point outside the group to take it out, or " +
               "edit(op:'ungroup') to dissolve the group.");
            dispatcher.sendCommand(request.assembly(), command);
         }
      });
   }

   /**
    * Align and distribute have no Composer service — they are position arithmetic. Compute the
    * targets from the current layout, then issue ONE move event so the whole arrangement is a
    * single undo checkpoint rather than one per assembly.
    */
   private List<String> arrange(String sessionToken, Principal user, EditRequest request,
                        String linkUri, String op) throws Exception
   {
      List<String> names = request.assemblies();

      if(names == null || names.size() < 2) {
         throw new IllegalArgumentException(
            "Edit op '" + op + "' requires 'assemblies' with at least two assembly names.");
      }

      String axis = request.axis() == null ? "" : request.axis().trim().toLowerCase();
      List<String> valid = switch(op) {
         case "align" -> List.of("left", "right", "top", "bottom", "center", "middle");
         case "resize_to" -> List.of("min_width", "max_width", "min_height", "max_height");
         default -> List.of("horizontal", "vertical");
      };

      if(!valid.contains(axis)) {
         throw new IllegalArgumentException(
            "Edit op '" + op + "' requires 'axis' to be one of: " + String.join(", ", valid) +
            ". Got '" + request.axis() + "'.");
      }

      return sessions.mutate(sessionToken, user, (rvs, runtimeId, dispatcher) -> {
         Map<String, AssemblyNode> byName = new LinkedHashMap<>();

         for(AssemblyNode node : reader.read(rvs).assemblies()) {
            byName.put(node.name(), node);
         }

         List<AssemblyNode> targets = new ArrayList<>();

         for(String name : names) {
            AssemblyNode node = byName.get(name);

            if(node == null) {
               throw new IllegalArgumentException(
                  "Unknown assembly '" + name + "'. Available: " + byName.keySet() + ".");
            }

            targets.add(node);
         }

         // Mirrors composer-toolbar.component.ts's layoutAlign/layoutDistribute, which filter
         // out `locked === true` objects AND objects with a non-null `container` (a Tab/
         // GroupContainer member) BEFORE computing the reference edge (align's base position,
         // distribute's topLeft/bottomRight bounds) from what remains -- so a locked or
         // grouped/tabbed assembly is excluded from both the moved set and the target the others
         // align/distribute against, not merely left unmoved while still anchoring everyone else.
         Viewsheet vs = rvs == null ? null : rvs.getViewsheet();
         List<AssemblyNode> unlocked = new ArrayList<>();

         for(AssemblyNode node : targets) {
            VSAssembly assembly = vs == null ? null : vs.getAssembly(node.name());

            boolean locked = isLocked(assembly);
            boolean inContainer = assembly != null && assembly.getContainer() != null;

            if(!locked && !inContainer) {
               unlocked.add(node);
            }
         }

         // composer-toolbar.component.ts's own enablement getters require align at >= 2 but
         // distribute at > 2 (i.e. >= 3) -- at exactly 2, the UI's Distribute button is disabled,
         // since "evenly distribute" between exactly two items is a degenerate, UI-forbidden
         // operation.
         int required = "distribute".equals(op) ? 3 : 2;

         if(unlocked.size() < required) {
            throw new IllegalArgumentException(
               "Edit op '" + op + "' needs at least " + required + " unlocked, non-grouped " +
               "assemblies among " + names + ", but only " + unlocked.size() + " of " +
               targets.size() + " qualify.");
         }

         if("resize_to".equals(op)) {
            resizeTo(rvs, runtimeId, dispatcher, user, linkUri, unlocked, axis);
            return;
         }

         MoveVSObjectEvent[] moves = "align".equals(op)
            ? alignMoves(unlocked, axis)
            : distributeMoves(unlocked, axis);

         // Same two-step contract as move(): moveObject actually repositions each assembly,
         // moveObjects afterwards only fixes up anchored lines. Calling the fix-up alone made
         // align and distribute no-ops that reported success.
         for(MoveVSObjectEvent each : moves) {
            objects.moveObject(runtimeId, each, user, dispatcher, linkUri);
         }

         MultiMoveVsObjectEvent event = new MultiMoveVsObjectEvent();
         event.setEvents(moves);
         objects.moveObjects(runtimeId, event, user, dispatcher, linkUri);
      });
   }

   /**
    * Resizes every target to the smallest or largest width/height among them, mirroring
    * composer-toolbar.component.ts's layoutResize. Each assembly keeps its current position.
    */
   private void resizeTo(RuntimeViewsheet rvs, String runtimeId,
                         CapturingCommandDispatcher dispatcher, Principal user, String linkUri,
                         List<AssemblyNode> targets, String axis)
      throws Exception
   {
      boolean width = axis.endsWith("width");
      boolean min = axis.startsWith("min");
      IntStream sizes = targets.stream().mapToInt(n -> width ? n.width() : n.height());
      int size = min ? sizes.min().orElseThrow() : sizes.max().orElseThrow();

      for(AssemblyNode node : targets) {
         requireOwnSize(rvs, node.name());
         ensureTableDataReady(rvs, node.name());
      }

      for(AssemblyNode node : targets) {
         int newWidth = width ? size : node.width();
         int newHeight = width ? node.height() : size;

         if(newWidth == node.width() && newHeight == node.height()) {
            continue;
         }

         ResizeVSObjectEvent event = new ResizeVSObjectEvent();
         event.setName(node.name());
         event.setWidth(newWidth);
         event.setHeight(newHeight);
         // resizeObject also moves the assembly to the event's offset; seed the current position.
         event.setxOffset(node.x());
         event.setyOffset(node.y());
         objects.resizeObject(runtimeId, event, user, dispatcher, linkUri);
      }
   }

   private static MoveVSObjectEvent[] alignMoves(List<AssemblyNode> targets, String axis) {
      int edge = switch(axis) {
         case "center" -> {
            int lo = targets.stream().mapToInt(AssemblyNode::x).min().orElseThrow();
            int hi = targets.stream().mapToInt(n -> n.x() + n.width()).max().orElseThrow();
            yield (lo + hi) / 2;
         }
         case "middle" -> {
            int lo = targets.stream().mapToInt(AssemblyNode::y).min().orElseThrow();
            int hi = targets.stream().mapToInt(n -> n.y() + n.height()).max().orElseThrow();
            yield (lo + hi) / 2;
         }
         case "left" -> targets.stream().mapToInt(AssemblyNode::x).min().orElseThrow();
         case "right" -> targets.stream().mapToInt(n -> n.x() + n.width()).max().orElseThrow();
         case "top" -> targets.stream().mapToInt(AssemblyNode::y).min().orElseThrow();
         default -> targets.stream().mapToInt(n -> n.y() + n.height()).max().orElseThrow();
      };

      MoveVSObjectEvent[] moves = new MoveVSObjectEvent[targets.size()];

      for(int i = 0; i < targets.size(); i++) {
         AssemblyNode node = targets.get(i);
         moves[i] = move(node.name(),
                         switch(axis) {
                            case "left" -> edge;
                            case "right" -> edge - node.width();
                            case "center" -> Math.max(0, edge - node.width() / 2);
                            default -> node.x();
                         },
                         switch(axis) {
                            case "top" -> edge;
                            case "bottom" -> edge - node.height();
                            case "middle" -> Math.max(0, edge - node.height() / 2);
                            default -> node.y();
                         });
      }

      return moves;
   }

   /**
    * Spreads the assemblies evenly between the first and last along {@code axis}, ordered by
    * their current position so the two outermost stay put and only the middle ones move.
    */
   private static MoveVSObjectEvent[] distributeMoves(List<AssemblyNode> targets, String axis) {
      boolean horizontal = "horizontal".equals(axis);
      List<AssemblyNode> ordered = new ArrayList<>(targets);
      ordered.sort(Comparator.comparingInt(horizontal ? AssemblyNode::x : AssemblyNode::y));

      // Equal GAPS, not equal edges. Spreading the left/top positions evenly looks correct only
      // when every assembly is the same size; with mixed sizes the visible spacing comes out
      // uneven, which is neither what Composer's distribute does nor what a caller asking to
      // "distribute horizontally" means. So the free space between the bounding boxes is what
      // gets divided.
      AssemblyNode firstNode = ordered.get(0);
      AssemblyNode lastNode = ordered.get(ordered.size() - 1);
      int start = horizontal ? firstNode.x() : firstNode.y();
      int end = horizontal ? lastNode.x() + lastNode.width() : lastNode.y() + lastNode.height();
      int occupied = ordered.stream()
         .mapToInt(node -> horizontal ? node.width() : node.height())
         .sum();
      int gaps = ordered.size() - 1;
      float gap = (end - start - occupied) / (float) gaps;
      MoveVSObjectEvent[] moves = new MoveVSObjectEvent[ordered.size()];
      float cursor = start;

      for(int i = 0; i < ordered.size(); i++) {
         AssemblyNode node = ordered.get(i);
         int position = i == 0 ? start
            : (i == gaps ? end - (horizontal ? node.width() : node.height())
                         : Math.round(cursor));
         moves[i] = horizontal
            ? move(node.name(), position, node.y())
            : move(node.name(), node.x(), position);
         cursor = position + (horizontal ? node.width() : node.height()) + gap;
      }

      return moves;
   }

   private static MoveVSObjectEvent move(String name, int x, int y) {
      MoveVSObjectEvent event = new MoveVSObjectEvent();
      event.setName(name);
      event.setxOffset(x);
      event.setyOffset(y);
      return event;
   }

   private static void requireNonNegative(String op, String firstName, Integer first,
                                          String secondName, Integer second)
   {
      if(first != null && first < 0 || second != null && second < 0) {
         throw new IllegalArgumentException(
            "Edit op '" + op + "' needs '" + firstName + "' and '" + secondName +
            "' to be zero or more, got " + first + " and " + second +
            ". A negative offset puts the assembly off-canvas, where it cannot be selected.");
      }
   }

   private static void requireAssembly(EditRequest request) {
      if(request.assembly() == null || request.assembly().isBlank()) {
         throw new IllegalArgumentException(
            "Edit op '" + request.op() + "' requires 'assembly' — the assembly name.");
      }
   }

   /**
    * Resolves an assembly by name, failing loud if it does not exist, and returns its current
    * geometry so callers can seed Composer events that read position/size.
    *
    * <p>This check cannot be delegated to the composer layer. {@code ComposerObjectService} looks
    * the assembly up with {@code viewsheet.getAssembly(name)}, gets null, falls through every
    * {@code instanceof} guard and returns normally — so a misspelled name produced a cheerful
    * "ok" on every op. Nothing downstream will ever complain, so we complain here.
    */
   /**
    * Refuses an op that needs a title bar (currently {@code set_title} and {@code resize_title})
    * on an assembly that has none.
    *
    * <p>{@code ComposerObjectService.changeTitle} casts to {@code TitledVSAssembly}, so a Text or
    * a shape produced a raw {@code ClassCastException} as a bare 500 — an internal type name, with
    * no hint that the op simply does not apply here. {@code resizeObjectTitle} does not cast, but
    * silently no-ops the title-height write for the same assemblies, which is just as misleading
    * since the op still reports success.
    *
    * <p>Tested with {@code instanceof} rather than a list of type names so it cannot drift from
    * whatever actually implements the interface. Charts, tables, crosstabs, selections and
    * calendars have titles; text, images and shapes do not — they ARE their content, so what
    * looks like a title on a Text is set through its own value, not this op.
    */
   private void requireTitled(RuntimeViewsheet rvs, String name, String op) {
      Viewsheet vs = rvs == null ? null : rvs.getViewsheet();
      VSAssembly assembly = vs == null ? null : vs.getAssembly(name);

      if(assembly != null && !(assembly instanceof TitledVSAssembly)) {
         throw new IllegalArgumentException(
            "'" + name + "' has no title bar, so '" + op + "' does not apply to it. Charts, " +
            "tables, crosstabs, selections and calendars have titles; text, images and shapes " +
            "do not — a text assembly's visible text is its own content, not a title.");
      }
   }

   /**
    * Refuses set_lock on an assembly that cannot actually be locked.
    *
    * <p>{@code ComposerObjectService.changeLockState} tests {@code instanceof ImageVSAssembly} /
    * {@code instanceof ShapeVSAssembly} with no {@code else} branch, so a Chart, Table, Crosstab,
    * Text, Gauge, CalcTable, etc. fell through every check and the lock write was silently
    * dropped while the op still reported success.
    *
    * <p>Tested against {@code LockableVSAssembly}, the marker interface both
    * {@code ImageVSAssembly} and {@code ShapeVSAssembly} implement, so this cannot drift from
    * whichever types the Composer's own lock control actually applies to.
    */
   private void requireLockable(RuntimeViewsheet rvs, String name) {
      Viewsheet vs = rvs == null ? null : rvs.getViewsheet();
      VSAssembly assembly = vs == null ? null : vs.getAssembly(name);

      if(assembly != null && !(assembly instanceof LockableVSAssembly)) {
         throw new IllegalArgumentException(
            "'" + name + "' is a " + assembly.getClass().getSimpleName() + ", so 'set_lock' " +
            "does not apply to it. Locking only applies to images and shapes (lines, " +
            "rectangles, ovals).");
      }
   }

   /**
    * Refuses {@code resize} on an assembly whose size is not its own but re-derived by layout:
    * a group container (always the bounding box of its members,
    * {@code GroupContainerVSAssembly.updateGridSize}) and an embedded viewsheet (always the size
    * of its own contents, reset by {@code Viewsheet.layout}).
    *
    * <p>{@code resizeObject} writes the new size anyway, and the next layout pass throws it
    * away — for a group container within the same call — so the op reported success while
    * nothing changed. The human Composer offers no resize for either: its
    * {@code isPreventResize()} withholds the resize handles for exactly these two types.
    * A tab or a selection container has a size of its own and resizes normally.
    */
   private void requireOwnSize(RuntimeViewsheet rvs, String name) {
      Viewsheet vs = rvs == null ? null : rvs.getViewsheet();
      VSAssembly assembly = vs == null ? null : vs.getAssembly(name);

      if(assembly instanceof GroupContainerVSAssembly) {
         throw new IllegalArgumentException(
            "'" + name + "' is a group container, so 'resize' does not apply to it: its size " +
            "is always the bounding box of its members. Resize the member assemblies instead " +
            "(the group re-fits to them), or use 'move' to move the whole group.");
      }

      if(assembly instanceof Viewsheet) {
         throw new IllegalArgumentException(
            "'" + name + "' is an embedded viewsheet, so 'resize' does not apply to it: its " +
            "size always follows the embedded viewsheet's own contents. Use 'move' to " +
            "reposition it.");
      }
   }

   /**
    * Refuses a drag-family op (move/resize/resize_title/move_from_container) on a locked
    * assembly. {@code LockableVSAssembly}'s own Javadoc says locking means "the object ...
    * can not be drag", but only {@link #arrange} (align/distribute) ever enforced that
    * server-side, mirroring {@code composer-toolbar.component.ts}'s own filtering — the human
    * Composer UI otherwise enforces the lock purely by withholding the draggable/resizable
    * handles client-side ({@code editable-object-container.component.ts}'s {@code isLocked()}),
    * so these four ops (unlike align/distribute) had no server-side check at all and silently
    * moved/resized a locked assembly while its {@code locked} flag stayed {@code true}.
    */
   private void requireUnlocked(RuntimeViewsheet rvs, EditRequest request) {
      Viewsheet vs = rvs == null ? null : rvs.getViewsheet();
      VSAssembly assembly = vs == null ? null : vs.getAssembly(request.assembly());

      if(isLocked(assembly)) {
         throw new IllegalArgumentException(
            "Edit op '" + request.op() + "' cannot be applied to '" + request.assembly() +
            "' — it is locked. Use edit(op:'set_lock', locked:false) first.");
      }
   }

   /** Whether the assembly is a lockable one (image, line, oval, rectangle) that is locked. */
   static boolean isLocked(VSAssembly assembly) {
      return assembly instanceof LockableVSAssembly lockable &&
         Boolean.TRUE.equals(lockable.islocked());
   }

   private AssemblyNode requireExisting(RuntimeViewsheet rvs, String name) {
      Map<String, AssemblyNode> byName = new LinkedHashMap<>();
      ViewsheetModel model = reader.read(rvs);

      for(AssemblyNode node : model == null ? List.<AssemblyNode>of() : model.assemblies()) {
         byName.put(node.name(), node);
      }

      AssemblyNode node = byName.get(name);

      if(node == null) {
         throw new IllegalArgumentException(
            "Unknown assembly '" + name + "'. Available: " + byName.keySet() + ".");
      }

      return node;
   }

   /**
    * Rejects non-positive dimensions. StyleBI clamps them to 1x1 rather than refusing, so
    * {@code resize -50 -20} silently destroyed the assembly's geometry and reported success.
    */
   private static void requirePositive(String op, String firstName, Integer first,
                                       String secondName, Integer second)
   {
      if(first != null && first <= 0 || second != null && second <= 0) {
         throw new IllegalArgumentException(
            "Edit op '" + op + "' requires '" + firstName + "' and '" + secondName +
            "' to be greater than zero — got " + first + " and " + second +
            ". Non-positive sizes are clamped to 1x1 rather than refused.");
      }
   }

   /** Single-value sibling of the pair check above, for ops like resize_title with one field. */
   private static void requirePositive(String op, String fieldName, Integer value) {
      if(value != null && value <= 0) {
         throw new IllegalArgumentException(
            "Edit op '" + op + "' requires '" + fieldName + "' to be greater than zero — got " +
            value + ". Non-positive sizes are clamped to 1x1 rather than refused.");
      }
   }

   private static void requireValues(String op, String firstName, Object first,
                                     String secondName, Object second)
   {
      if(first == null || second == null) {
         throw new IllegalArgumentException(
            "Edit op '" + op + "' requires both '" + firstName + "' and '" + secondName + "'.");
      }
   }

   // Mirrors ScriptImageService.RENDER_MAX_ATTEMPTS/RENDER_RETRY_SLEEP_MS: the same "how long is
   // acceptable to make a caller wait before answering retry-after" ceiling used for rendering.
   private static final int TABLE_WARM_MAX_ATTEMPTS = 4;
   private static final long TABLE_WARM_RETRY_SLEEP_MS = 500;

   private final ViewsheetSessionService sessions;
   private final ComposerObjectService objects;
   private final ClipboardControllerService clipboard;
   private final VSObjectPropertyService propertyService;
   private final ViewsheetReadService reader;
   private final ComposerGroupService groups;
   private final GroupingService grouping;
   private final VSRefreshService refreshService;
   private final CoreLifecycleService coreLifecycleService;
}
