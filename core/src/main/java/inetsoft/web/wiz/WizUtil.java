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

package inetsoft.web.wiz;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.graph.internal.LabelValue;
import inetsoft.report.filter.DCMergeCell;
import inetsoft.report.composition.ExpiredSheetException;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SRPrincipal;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.sree.security.SecurityException;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.MessageException;
import inetsoft.util.Tool;
import inetsoft.web.wiz.pairing.PairingException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.*;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.Base64;
import java.util.Locale;

public class WizUtil {
   /**
    * {@code securityEngine.checkPermission} for the request principal. The principal carries the
    * user's real roles, groups and organization, so the answer is the one a direct session of the
    * same user would get.
    */
   public static boolean checkPermission(SecurityEngine engine, Principal principal,
                                         ResourceType type, String resource,
                                         ResourceAction action)
      throws SecurityException
   {
      return engine.checkPermission(principal, type, resource, action);
   }

   /**
    * Refuses an agent save the real user could not make from the Composer, before anything is
    * written. It repeats the engine's own WRITE checks in {@code AbstractAssetEngine.setSheet}
    * up front so that a refusal comes before any folder is created: WRITE on the target when it
    * is already stored (overwrite), otherwise WRITE on its parent folder, or on the nearest
    * existing ancestor when the parent is missing. A non-wiz principal is left to the engine's
    * own checks.
    *
    * @param kind "viewsheet" or "worksheet", for the error text.
    */
   public static void requireSaveWritePermission(AssetRepository repository, AssetEntry entry,
                                                 XPrincipal user, String kind)
      throws PairingException
   {
      if(!SRPrincipal.isWizPrincipal(user)) {
         return;
      }

      XPrincipal real = user;

      try {
         AssetEntry target = entry;

         if(!repository.containsEntry(entry)) {
            target = entry.getParent();

            while(target != null && !target.isRoot() && !repository.containsEntry(target)) {
               target = target.getParent();
            }
         }

         if(target != null) {
            repository.checkAssetPermission(real, target, ResourceAction.WRITE);
         }
      }
      catch(MessageException e) {
         throw new PairingException("Failed to save " + kind + ": " + e.getMessage(), e);
      }
      catch(Exception e) {
         throw new PairingException(
            "Failed to check write permission for " + kind + " '" + entry.getPath() + "': " +
            e.getMessage(), e);
      }
   }

   public static String decodeId(String id) {
      String decodedId;

      if(id == null || id.isEmpty()) {
         decodedId = null;
      }
      else {
         try {
            decodedId = new String(Base64.getDecoder().decode(id), StandardCharsets.UTF_8);
         }
         catch(IllegalArgumentException e) {
            decodedId = null;
         }
      }

      return decodedId;
   }

   /**
    * Resolve the runtime viewsheet for a wiz modify operation, transparently restoring it when the
    * runtime has been reaped (TTL expiry / server restart).
    *
    * The runtime viewsheet is transient, but the viewsheet asset that {@code viewsheetIdentifier}
    * points to is durable (every wiz create/modify rewrites it via persistViewsheet), so a reaped
    * runtime can be reopened from the identifier into a fresh runtime carrying the same state. Callers
    * MUST read {@link RuntimeViewsheet#getID()} off the returned value to pick up the (possibly new)
    * runtimeId and echo it back to the client, so subsequent edits target the live runtime instead of
    * the reaped one.
    *
    * @param viewsheetService    the runtime registry (resolve + reopen).
    * @param runtimeId           the runtime id the client believes is active (may be reaped).
    * @param viewsheetIdentifier the durable asset identifier to restore from; may be null/empty.
    * @param user                the requesting principal.
    * @return the live RuntimeViewsheet (the existing one, or a freshly reopened one).
    * @throws ExpiredSheetException if the runtime is gone AND no identifier is available to restore from.
    */
   public static RuntimeViewsheet getViewsheetOrRestore(ViewsheetService viewsheetService,
                                                        String runtimeId, String viewsheetIdentifier,
                                                        Principal user)
      throws Exception
   {
      try {
         return viewsheetService.getViewsheet(runtimeId, user);
      }
      catch(ExpiredSheetException ex) {
         if(Tool.isEmptyString(viewsheetIdentifier)) {
            // Nothing durable to restore from (e.g. the asset was explicitly removed) — surface expiry.
            throw ex;
         }

         AssetEntry entry = AssetEntry.createAssetEntry(viewsheetIdentifier);

         if(entry == null) {
            throw ex;
         }

         String restoredId = viewsheetService.openViewsheet(entry, user, false);
         LOG.debug("Restored reaped runtime [{}] from identifier [{}] as [{}]",
                   runtimeId, viewsheetIdentifier, restoredId);
         return viewsheetService.getViewsheet(restoredId, user);
      }
   }

   /**
    * Applies max mode state to the primary assembly of a viewsheet without refreshing.
    * The caller is responsible for triggering a viewsheet refresh afterward.
    *
    * @param vs      the viewsheet.
    * @param maxSize the max mode dimensions.
    */
   public static void prepareMaxMode(Viewsheet vs, Dimension maxSize) {
      if(vs == null || vs.getWizInfo() == null || !vs.getWizInfo().isWizVisualization() ||
         maxSize == null || maxSize.width <= 0 || maxSize.height <= 0)
      {
         return;
      }

      for(Assembly assembly : vs.getAssemblies()) {
         if(!(assembly instanceof VSAssembly vsAssembly)) {
            continue;
         }

         VSAssemblyInfo info = vsAssembly.getVSAssemblyInfo();

         if(info instanceof ChartVSAssemblyInfo chartInfo) {
            chartInfo.setMaxSize(maxSize);
            vs.setMaxMode(true);
            setMaxModeZIndex(vs, info, maxSize);
            return;
         }
         else if(info instanceof TableDataVSAssemblyInfo tableInfo) {
            tableInfo.setMaxSize(maxSize);
            vs.setMaxMode(true);
            setMaxModeZIndex(vs, info, maxSize);
            return;
         }
      }
   }

   private static void setMaxModeZIndex(Viewsheet vs, VSAssemblyInfo info, Dimension maxSize) {
      if(maxSize == null) {
         return;
      }

      Assembly[] assemblies = vs.getAssemblies(true, true);

      if(assemblies == null || assemblies.length == 0) {
         return;
      }

      VSAssembly top = (VSAssembly) assemblies[assemblies.length - 1];
      int zIndex = top.getVSAssemblyInfo().getZIndex() + 1;

      if(info instanceof ChartVSAssemblyInfo chartInfo) {
         chartInfo.setMaxModeZIndex(zIndex);
      }
      else if(info instanceof TableDataVSAssemblyInfo tableInfo) {
         tableInfo.setMaxModeZIndex(zIndex);
      }
   }

   /**
    * Infix of the lookup table wiz injects purely to label a foreign key — {@code <source>__fk_<target>}
    * in fkJoinBatchRewrite. Deliberately does NOT match the join itself ({@code <source>__fkjoin}, no
    * trailing underscore), which carries the fact rows and must be capped like any other detail table.
    */
   private static final String FK_LABEL_LOOKUP_INFIX = "__fk_";

   /**
    * Applies the sampled-preview row cap to a worksheet's DETAIL tables, leaving any lookup table
    * injected purely to label a foreign key uncapped. Pass {@code maxRows <= 0} for full data, which
    * restores each table's own stored cap (including the "no limit" encoding), clearing a cap left by
    * an earlier sampled render on the same runtime. A positive sample never raises a table's own cap:
    * the effective cap is {@code min(own cap, sample)} (bug #83696).
    *
    * <p>Bug #75989. {@code WorksheetInfo.setDesignMaxRows} is worksheet-WIDE, so it capped every table
    * assembly independently — including the few-row lookup wiz injects to turn an FK id into a name.
    * Truncating the lookup side of an INNER join does not sample the facts, it destroys matches: every
    * fact row whose key was truncated away disappears. Measured on a 984-row table, same binding, only
    * the cap changed: 8 → <b>0 rows</b>, 12 → 12 rows, 20 → 20 rows; the lookup ({@code projects}) has
    * 13 rows, which is exactly where the behaviour turns.
    *
    * <p>What makes that a defect rather than a rough edge: the injection is only sound BECAUSE the join
    * is row-preserving — wiz probes for orphans and duplicate target keys before injecting, precisely so
    * that no unfiltered aggregate changes. A worksheet-wide cap silently voids that precondition. And
    * because the join is injected automatically, a caller who wrote a single-table worksheet and never
    * asked for a join could hit it.
    *
    * <p>Applying the cap per assembly keeps the documented semantics — "aggregate at most maxRows detail
    * rows" — while exempting the dimension tables that were never part of the sampled fact stream.
    */
   public static void applySampledPreviewCap(inetsoft.uql.asset.Worksheet ws, int maxRows) {
      if(ws == null) {
         return;
      }

      final int sample = Math.max(maxRows, 0);

      // Never worksheet-wide (that is the bug). Cleared unconditionally so a cap set by an earlier
      // render of this same runtime cannot linger once the caller asks for full data.
      ws.getWorksheetInfo().setDesignMaxRows(0);

      synchronized(PREVIEW_CAPS) {
         final PreviewCapState state = PREVIEW_CAPS.computeIfAbsent(ws, k -> new PreviewCapState());
         state.sample = sample;

         for(Assembly assembly : ws.getAssemblies()) {
            if(assembly instanceof inetsoft.uql.asset.TableAssembly table) {
               final var info = table.getTableInfo();
               final String name = table.getName();
               final int stored = info.getStoredMaxRows();
               int[] caps = state.tables.get(name);

               // #83696: a table's own cap (tabular/JDBC maxRows) lives in the same field as the
               // sample cap. Remember what the table had before the first sample write, and treat a
               // value this method did not write as a fresh user choice.
               if(caps == null || caps[1] != stored) {
                  caps = new int[] { stored, stored };
                  state.tables.put(name, caps);
               }

               final int original = caps[0];
               final boolean lookup = name != null && name.contains(FK_LABEL_LOOKUP_INFIX);
               final int target = lookup || sample == 0 ? original
                  : original > 0 ? Math.min(original, sample) : sample;

               info.setMaxRows(target);
               caps[1] = target;
            }
         }
      }
   }

   /**
    * The sampled-preview cap currently in effect on {@code ws}, or 0 for full data.
    *
    * Companion to {@link #applySampledPreviewCap} and the reason it exists: the cap can no longer be
    * read back off {@code designMaxRows}, because it is deliberately never set there any more (#75989).
    * Two call sites depend on reading it back — the {@code sampled}/{@code sampleMaxRows} flags that tell
    * the caller its Sum/Count is approximate, and the lazy re-fetch path that must keep a sampled render
    * sampled. Left reading designMaxRows, the first silently claimed a sampled chart was full data and
    * the second silently promoted it to full data.
    *
    * Returns the cap {@link #applySampledPreviewCap} was last asked for, not the tables' stored caps:
    * a table's own maxRows (#83696) is not a sample the caller can opt out of, and reporting it as one
    * would also re-apply it as a "sample" on the lazy re-fetch.
    */
   public static int sampledPreviewCap(inetsoft.uql.asset.Worksheet ws) {
      if(ws == null) {
         return 0;
      }

      synchronized(PREVIEW_CAPS) {
         final PreviewCapState state = PREVIEW_CAPS.get(ws);
         return state == null ? 0 : state.sample;
      }
   }

   /** Per-worksheet bookkeeping that lets the sample cap coexist with the tables' own caps. */
   private static final class PreviewCapState {
      int sample;
      /** table name -> {stored cap before any sample write, stored cap last written here} */
      final java.util.Map<String, int[]> tables = new java.util.HashMap<>();
   }

   private static final java.util.Map<inetsoft.uql.asset.Worksheet, PreviewCapState> PREVIEW_CAPS =
      new java.util.WeakHashMap<>();

   /**
    * Reduce one chart-data cell to something worth putting on the wire.
    *
    * <p>A DataSet cell is not always a scalar. A date comparison over CUSTOM ranges yields
    * {@link inetsoft.report.filter.DCMergeDatesCell} — a domain object carrying the merged dates, the
    * original value, and its {@link java.text.Format}. Handed to Jackson it is walked getter by getter,
    * and {@code getFormat()} drags in a {@code SimpleDateFormat} -> {@code DateFormatSymbols} ->
    * {@code zoneStrings}: the whole Java locale timezone table, <b>597 zones, ~67KB, per cell</b>.
    *
    * <p>Measured on a 14-row year-over-year comparison (openproject B6): each cell serialized to
    * ~69KB, of which 97% was zoneStrings; the 14 cells appeared twice (the rows array and the facts
    * table computed from it) for <b>~1.9M characters, 99.8% of the response</b>, to convey fourteen
    * short labels. It exceeded the caller's token limit outright, so the tool result could not be read.
    *
    * <p>{@link LabelValue#getText()} is what the chart actually draws for such a cell, and — because a
    * comparison plots every series against one shared axis — it is period-independent, which is what
    * lets a consumer pair the same grain point across periods. So it is the string emitted here, and it
    * matches what the plugin's own defensive scalarizer picks (stylebi-wiz #1495), leaving the figures
    * derived downstream unchanged. Note this is deliberately NOT {@code toString()}: on the outer cell
    * that joins EVERY merged date with "&" ("2025 Jun&2026 Jun") rather than naming the point.
    *
    * <p>Scalars pass through untouched, so the ordinary path is unaffected.
    */
   public static Object toResponseCell(Object value) {
      if(value == null || value instanceof Number || value instanceof String ||
         value instanceof Boolean || value instanceof java.util.Date)
      {
         return value;
      }

      if(value instanceof LabelValue label) {
         String text = label.getText();

         if(text != null && !text.isEmpty()) {
            return text;
         }
      }

      // Any other non-scalar (a merge cell without a usable label, a custom value object) still must
      // not reach Jackson as an object graph.
      if(value instanceof DCMergeCell || !(value instanceof Comparable)) {
         return value.toString();
      }

      return value;
   }

   /**
    * Refuses a caret in a caller-supplied asset path/name, before it is used to build any
    * {@link inetsoft.uql.asset.AssetEntry}.
    *
    * <p>{@code AssetEntry.toIdentifier()} joins its fields with a literal, unescaped
    * {@code '^'} ({@code scope^type^user^path^orgID}). {@code AssetEntry.createAssetEntry(String)}
    * recovers {@code path} correctly (it splits on the LAST {@code '^'} in the identifier), but
    * recovers {@code orgID} using the FIRST {@code '^'} found after the user field -- which, when
    * {@code path} itself contains a caret, is a caret embedded inside the path rather than the
    * true path/orgID boundary. The recovered {@code orgID} then silently absorbs the remainder of
    * the path plus the real orgID, corrupting it on any later round-trip through
    * {@code createAssetEntry(identifier)}. Mirrors the same rule the Composer's own asset-picker
    * dialogs (new-viewsheet-dialog, select-data-source-dialog, new-visualization-dialog) already
    * enforce client-side.
    *
    * @param value the path/name to check; {@code null}/empty is not this method's concern.
    * @param field the field name to name in the error, e.g. {@code "path"} or {@code "name"}.
    */
   public static void requireNoCaret(String value, String field) throws PairingException {
      if(value != null && value.indexOf('^') >= 0) {
         throw new PairingException(
            "'" + field + "' must not contain '^'. AssetEntry.toIdentifier() joins its fields " +
            "with a literal, unescaped '^', so a caret embedded in '" + field + "' corrupts the " +
            "orgID recovered on any later round-trip through AssetEntry.createAssetEntry(identifier).");
      }
   }

   /**
    * Normalizes an agent-supplied asset {@code scope} to an {@link AssetRepository} scope.
    * {@code null} means "not supplied" and resolves to global. Otherwise the value is trimmed and
    * case-folded and must be {@code "global"} or {@code "user"}; anything else (including
    * {@code "private"} and the empty string) is refused rather than silently resolved to the
    * global repository, which for a save would write into the shared tree.
    */
   public static int resolveAssetScope(String scope) throws PairingException {
      if(scope == null) {
         return AssetRepository.GLOBAL_SCOPE;
      }

      String normalized = scope.trim().toLowerCase(Locale.ROOT);

      if("user".equals(normalized)) {
         return AssetRepository.USER_SCOPE;
      }

      if("global".equals(normalized)) {
         return AssetRepository.GLOBAL_SCOPE;
      }

      throw new PairingException(
         "'scope' must be \"global\" or \"user\" (got \"" + scope + "\").");
   }

   public static final String ANNOTATION_RAW_DATA_MAX_ROW = "annotation.rawdata.maxrow";

   private static final Logger LOG = LoggerFactory.getLogger(WizUtil.class);
}
