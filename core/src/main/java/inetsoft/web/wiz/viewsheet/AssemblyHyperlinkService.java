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

import inetsoft.graph.data.BoxDataSet;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DataSetFilter;
import inetsoft.report.Hyperlink;
import inetsoft.report.TableDataDescriptor;
import inetsoft.report.TableDataPath;
import inetsoft.report.TableFilter;
import inetsoft.report.TableLens;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.VSTableLens;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.VSDataSet;
import inetsoft.report.internal.Util;
import inetsoft.report.internal.table.RuntimeCalcTableLens;
import inetsoft.report.internal.table.TableAttr;
import inetsoft.report.internal.table.TableHyperlinkAttr;
import inetsoft.report.lens.AttributeTableLens;
import inetsoft.report.script.viewsheet.VSAScriptable;
import inetsoft.report.script.viewsheet.ViewsheetScope;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.ResourceAction;
import inetsoft.uql.asset.AssetContent;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.DrillPath;
import inetsoft.uql.XDrillInfo;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.EmbeddedTableVSAssembly;
import inetsoft.uql.viewsheet.GaugeVSAssembly;
import inetsoft.uql.viewsheet.ImageVSAssembly;
import inetsoft.uql.viewsheet.TableDataVSAssembly;
import inetsoft.uql.viewsheet.TableVSAssembly;
import inetsoft.uql.viewsheet.TextVSAssembly;
import inetsoft.uql.viewsheet.VSAssembly;
import inetsoft.uql.viewsheet.VSBookmarkInfo;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.DataVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.RangeOutputVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.TableDataVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.TableVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.TextVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.util.MessageException;
import inetsoft.util.Tool;
import inetsoft.web.RecycleUtils;
import inetsoft.web.binding.drm.DataRefModel;
import inetsoft.web.composer.model.vs.HyperlinkDialogModel;
import inetsoft.web.composer.model.vs.InputParameterDialogModel;
import inetsoft.web.composer.vs.dialog.HyperlinkDialogService;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.security.Principal;
import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * An assembly's hyperlink.
 *
 * <p>Unlike the property engine, this is <b>region-addressed</b>: a hyperlink hangs off a cell,
 * an axis, a title, or the empty plot area rather than off the assembly as a whole. So it takes
 * a region selector instead of a dotted path, and gets its own tools.
 *
 * <p>{@code linkType} is an integer constant on the wire — 1 web, 8 viewsheet, 16 message — and
 * appears here as a token. Which value field matters depends on the type, and a link whose type
 * and value disagree is accepted by the dialog and then does nothing when clicked, so this
 * refuses the combination instead.
 *
 * <p><b>Highlights are deliberately not here.</b> {@code HighlightDialogModel} carries
 * {@code HighlightModel[]}, each with a condition list, and conditions are spec #4's
 * vocabulary. A second condition vocabulary in this class would put those semantics in two
 * places, which is the drift the property design exists to prevent — so highlights wait for #4.
 */
@Service
public class AssemblyHyperlinkService {
   private static final Logger LOG = LoggerFactory.getLogger(AssemblyHyperlinkService.class);

   /**
    * Agent-facing link types. The integers never appear in either direction.
    *
    * <p><b>{@code none} is {@link HyperlinkDialogService#NONE}, not 0.</b> That sentinel is what the
    * dialog service reports for an assembly with no link and what it tests to decide to clear one,
    * and mapping {@code none} to 0 instead broke this class in both directions at once. A read of a
    * never-linked assembly carried the sentinel 9, which matched no entry here and so reported
    * itself as {@code "unknown(9)"} rather than as {@code none}. A write of {@code none} sent 0, which
    * {@code HyperlinkDialogService.getHyperlink} does not recognise as "clear", so it built a real
    * {@code Hyperlink} carrying type 0. The link survived with its tooltip and target frame intact
    * while {@code tokenOf(0)} read it back as {@code "none"}: a clear that reported success and
    * cleared nothing.
    */
   private static final Map<String, Integer> LINK_TYPES = Map.of(
      "none", HyperlinkDialogService.NONE,
      "web", Hyperlink.WEB_LINK,
      "viewsheet", Hyperlink.VIEWSHEET_LINK,
      "message", Hyperlink.MESSAGE_LINK);

   @Autowired
   public AssemblyHyperlinkService(ViewsheetSessionService sessions,
                                   HyperlinkDialogService hyperlinkService)
   {
      this.sessions = sessions;
      this.hyperlinkService = hyperlinkService;
   }

   /**
    * A region within an assembly. All-defaults addresses the assembly itself, which is what a
    * caller naming only the assembly means.
    */
   public record Region(Integer row, Integer col, String colName, boolean axis, boolean text,
                        boolean titleLink, boolean emptyPlotLink) {
      /**
       * Normalizes a null row to <b>0</b> — on every construction path.
       *
       * <p>{@code HyperlinkDialogService.getHyperlinkDialogModel} dereferences row as an int
       * (through {@code getFields}), so nulls threw
       * {@code NullPointerException: … because "row" is null} and made set_hyperlink unusable at
       * assembly level for every assembly type. The Composer never sends null — its controller
       * declares {@code @RequestParam(value = "row", required = false, defaultValue = "0")} — so
       * calling the service directly means supplying that default ourselves.
       *
       * <p>This lives in the compact constructor rather than in {@link #whole()} because the
       * agent controller builds a Region straight from its nullable {@code @RequestParam}s and
       * never calls the factory — normalizing only there fixed nothing on the live path.
       *
       * <p>{@code col} is deliberately left nullable: a table cell addressed by {@code colName}
       * alone must be told apart from one addressed by an explicit {@code col: 0}, and collapsing
       * null to 0 here is what silently landed every colName-only table link on column 0 (bug
       * #77031). {@code resolveCol} supplies the 0 default the dialog service needs.
       */
      public Region {
         row = row == null ? 0 : row;
      }

      public static Region whole() {
         return new Region(0, 0, null, false, false, false, false);
      }
   }

   public Map<String, Object> read(String sessionToken, Principal user, String assemblyName,
                                   Region region) throws Exception
   {
      return readOnRuntime(sessions.resolve(sessionToken, user), user, assemblyName, region);
   }

   /**
    * {@link #read} against an already-resolved runtime, for callers that address a viewsheet by
    * runtime id rather than by a Composer pairing token (the wiz chat endpoints).
    */
   public Map<String, Object> readOnRuntime(RuntimeViewsheet rvs, Principal user,
                                            String assemblyName, Region region) throws Exception
   {
      Region target = region == null ? Region.whole() : region;
      int col = resolveCol(rvs, assemblyName, target);
      TableLensGuard.Cell cell = requireTableCell(rvs, assemblyName, target.row(), col);
      requireBoundChartColName(rvs, assemblyName, target);
      HyperlinkDialogModel model = hyperlinkService.getHyperlinkDialogModel(
         rvs.getID(), assemblyName, cell.row(), cell.col(), target.colName(), target.axis(),
         target.text(), target.titleLink(), target.emptyPlotLink(), user);
      Map<String, Object> out = describe(assemblyName, model, target,
         model == null ? null : tableLinkScope(rvs, assemblyName, cell, model.isApplyToRow()),
         chartSharesLinkSlot(rvs, assemblyName, target));
      List<Map<String, Object>> inherited = tableInheritedLinks(rvs, assemblyName, cell);

      if(inherited == null) {
         inherited = nonTableInheritedLinks(rvs, assemblyName, target);
      }

      if(inherited != null) {
         out.put("inheritedLinks", inherited);
      }

      // A freehand table cell is addressed by layout row/col and read at its runtime instance;
      // echo the cell the caller named, not the runtime one it rendered at.
      if(model != null && (cell.row() != target.row() || cell.col() != col)) {
         out.put("row", target.row());
         out.put("col", col);
      }

      return out;
   }

   /**
    * A chart colName matching no bound field read back as "no link", while the same name is
    * refused on a write; refused here too so a typo is not mistaken for a field with no link.
    * Kept out of the shared dialog read, which the Composer's own dialog also uses.
    */
   private static void requireBoundChartColName(RuntimeViewsheet rvs, String assemblyName,
                                                Region target)
   {
      Viewsheet vs = rvs.getViewsheet();
      VSAssembly assembly = vs == null ? null : vs.getAssembly(assemblyName);

      if(assembly instanceof ChartVSAssembly &&
         assembly.getVSAssemblyInfo() instanceof ChartVSAssemblyInfo info &&
         !target.titleLink() && !target.emptyPlotLink())
      {
         HyperlinkDialogService.requireChartColName(info, target.colName(), target.axis());
      }
   }

   /**
    * Whether a chart field's data-point and axis-label addresses resolve to one ChartRef; null
    * when there is no chart or colName to resolve, which leaves the caller's own answer.
    */
   private static Boolean chartSharesLinkSlot(RuntimeViewsheet rvs, String assemblyName,
                                              Region target)
   {
      Viewsheet vs = rvs.getViewsheet();
      VSAssembly assembly = vs == null ? null : vs.getAssembly(assemblyName);

      if(assembly instanceof ChartVSAssembly &&
         assembly.getVSAssemblyInfo() instanceof ChartVSAssemblyInfo info)
      {
         return HyperlinkDialogService.sharesLinkSlot(info, target.colName(), target.text());
      }

      return null;
   }

   /** One {@code sessions.mutate}, so one undo checkpoint. */
   public List<String> set(String sessionToken, Principal user, String assemblyName,
                           Region region, Map<String, Object> link, String linkUri)
      throws Exception
   {
      // Validated before the runtime is touched: a link whose type and value disagree costs
      // nothing to refuse here, and opens no checkpoint the caller then has to undo.
      String type = requireType(link);
      requireValueForType(type, link);
      requireBooleans(link);

      // Resolved here for the same reason, and it is the reason this ordering matters rather than
      // being tidy. A viewsheet link is stored by asset ID; resolving inside the mutate meant an
      // unresolvable target threw with the model already half-written, leaving the assembly
      // carrying linkType=viewsheet with a null destination -- precisely the broken link the
      // validation above exists to prevent, arrived at by another road.
      String assetId = "viewsheet".equals(type)
         ? resolveViewsheetTarget(link, sessions.resolve(sessionToken, user).getAssetRepository(),
                                  user)
         : null;

      // Also validated here, before the runtime is touched, and after assetId so it isn't
      // resolved twice: a bookmark that HyperlinkDialogService.getHyperlink would otherwise
      // silently drop (wrong linkType, or a name matching no VSBookmarkInfo) is refused instead.
      requireValidBookmark(type, link, assetId, user);

      // Refuse before mutate(): a refused call inside it still costs an undo step and a revision.
      // Checked again inside the mutation in case the assembly changed in between.
      if(!"none".equals(type)) {
         requireHyperlinkable(sessions.resolve(sessionToken, user), assemblyName);
      }

      List<String>[] extra = new List[1];
      List<String> warnings = sessions.mutate(sessionToken, user, (rvs, runtimeId, dispatcher) ->
         extra[0] = writeLink(rvs, runtimeId, dispatcher, user, assemblyName, region, link, type,
                              assetId, linkUri));

      List<String> out = warnings == null ? new ArrayList<>() : new ArrayList<>(warnings);

      if(extra[0] != null) {
         out.addAll(extra[0]);
      }

      return out;
   }

   /**
    * {@link #set} against an already-resolved runtime, for callers that address a viewsheet by
    * runtime id rather than by a Composer pairing token. The same validation runs, in the same
    * order, before the runtime is touched. There is no undo checkpoint or paired-browser
    * broadcast: those belong to a pairing session, which these callers do not have. Returns the
    * warnings the write itself produced (shared-by-kind scope, data-model trap).
    */
   public List<String> setOnRuntime(RuntimeViewsheet rvs, String runtimeId,
                                    CommandDispatcher dispatcher, Principal user,
                                    String assemblyName, Region region, Map<String, Object> link,
                                    String linkUri) throws Exception
   {
      String type = requireType(link);
      requireValueForType(type, link);
      requireBooleans(link);
      String assetId = "viewsheet".equals(type)
         ? resolveViewsheetTarget(link, rvs.getAssetRepository(), user) : null;
      requireValidBookmark(type, link, assetId, user);

      if(!"none".equals(type)) {
         requireHyperlinkable(rvs, assemblyName);
      }

      return writeLink(rvs, runtimeId, dispatcher, user, assemblyName, region, link, type,
                       assetId, linkUri);
   }

   private List<String> writeLink(RuntimeViewsheet rvs, String runtimeId,
                                  CommandDispatcher dispatcher, Principal user,
                                  String assemblyName, Region region, Map<String, Object> link,
                                  String type, String assetId, String linkUri) throws Exception
   {
      if(!"none".equals(type)) {
         requireHyperlinkable(rvs, assemblyName);
      }

      requireTableRendered(rvs, assemblyName);
      Region target = region == null ? Region.whole() : region;
      int col = resolveCol(rvs, assemblyName, target);
      TableLensGuard.Cell cell = requireTableCell(rvs, assemblyName, target.row(), col);
      HyperlinkDialogModel model = hyperlinkService.getHyperlinkDialogModel(
         runtimeId, assemblyName, cell.row(), cell.col(), target.colName(),
         target.axis(), target.text(), target.titleLink(), target.emptyPlotLink(), user);

      applyRowScope(assemblyName, model, link, rowLinkTarget(rvs, assemblyName, target.row()));
      CellLinkScope scope = tableLinkScope(rvs, assemblyName, cell, model.isApplyToRow());
      apply(rvs, assemblyName, model, type, link, assetId);
      model.setRejectDerivedMeasure(true);

      // Bug #80476: the Composer dialog asks before a plain Table link commits. Checked here,
      // before setHyperlinkDialogModel, which mutates the live info in place; the write is
      // applied either way. Crosstab, freehand-table, Text, Image and Gauge links have no native
      // check, and a Chart link is covered by the VSObjectPropertyService hook.
      String trap = tableLinkTrap(rvs, assemblyName, model, user).orElse(null);
      ChartRenderCheck.guarded(rvs, assemblyName, dispatcher, () ->
         hyperlinkService.setHyperlinkDialogModel(runtimeId, assemblyName, model, linkUri,
                                                  user, dispatcher));

      List<String> out = new ArrayList<>();

      // The caller addressed one cell; when the link it wrote is really the link of every cell of
      // that kind, say so (bug #78931), as get_hyperlink's cellLinkScope does on a read.
      if(scope != null && scope.sharedByKind()) {
         out.add("The link on '" + assemblyName + "' was " +
                 ("none".equals(type) ? "cleared" : "set") + " for " + scope.scope() + ".");
      }

      if(trap != null) {
         out.add(AgentTrapWarning.forCondition(trap));
      }

      return out;
   }

   /**
    * The trap, if any, that the link about to be written to a plain Table introduces. Both infos
    * are clones, so the live assembly is untouched (unlike the native checkVSTableTrap).
    */
   Optional<String> tableLinkTrap(RuntimeViewsheet rvs, String assemblyName,
                                  HyperlinkDialogModel model, Principal user)
      throws Exception
   {
      try {
         Viewsheet vs = rvs.getViewsheet();
         VSAssembly assembly = vs == null ? null : vs.getAssembly(assemblyName);

         if(!(assembly instanceof TableVSAssembly) ||
            !(assembly.getInfo() instanceof TableVSAssemblyInfo current))
         {
            return Optional.empty();
         }

         Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

         if(box == null || box.isEmpty()) {
            return Optional.empty();
         }

         TableVSAssemblyInfo oinfo = (TableVSAssemblyInfo) current.clone();
         TableVSAssemblyInfo ninfo = (TableVSAssemblyInfo) current.clone();
         Hyperlink hyperlink = hyperlinkService.getHyperlink(model, user);

         if(model.isApplyToRow()) {
            ninfo.setHyperlinkAttr(new TableHyperlinkAttr());
            ninfo.setRowHyperlink(hyperlink);
         }
         else {
            VSTableLens lens = box.get().getVSTableLens(assemblyName, false);

            if(lens == null) {
               return Optional.empty();
            }

            if(ninfo.getHyperlinkAttr() == null) {
               ninfo.setHyperlinkAttr(new TableHyperlinkAttr());
            }

            ninfo.getHyperlinkAttr().setHyperlink(
               lens.getTableDataPath(model.getRow(), model.getCol()), hyperlink);
            ninfo.setRowHyperlink(null);
         }

         return AgentTrapCheck.newTrap(rvs, DataSourceRegistry.getRegistry(), oinfo, ninfo);
      }
      catch(Exception e) {
         // A warning-only check must never turn a write into a failure; the write repeats the
         // same operations and reports any real error itself.
         LOG.warn("Data-model trap check of a table link failed; the write is not blocked", e);
         return Optional.empty();
      }
   }

   /**
    * Refuses a hyperlink on an assembly type the Composer offers no Hyperlink action for (Form
    * inputs, Submit, Shape, Cylinder, Thermometer, SlidingScale, selection and container types).
    *
    * <p>{@code HyperlinkDialogService} stores a link on the info of any assembly, but only
    * Table/Crosstab/CalcTable, Chart, Text, Image and Gauge read one back when they render, so the
    * write reported success and the link could never fire. An allow-list, so a future type is
    * refused until it renders hyperlinks. Skipped when clearing ({@code none}), so a stray link
    * already stored on such an assembly can still be removed; a missing assembly is left to the
    * later steps to report.
    */
   private static void requireHyperlinkable(RuntimeViewsheet rvs, String assemblyName) {
      Viewsheet vs = rvs == null ? null : rvs.getViewsheet();
      VSAssembly assembly = vs == null ? null : vs.getAssembly(assemblyName);

      if(assembly == null) {
         return;
      }

      if(assembly instanceof TableDataVSAssembly || assembly instanceof ChartVSAssembly ||
         assembly instanceof TextVSAssembly || assembly instanceof ImageVSAssembly ||
         assembly instanceof GaugeVSAssembly)
      {
         return;
      }

      VSAssemblyInfo info = assembly.getVSAssemblyInfo();
      String type = (info == null ? assembly : info).getClass().getSimpleName()
         .replaceFirst("VSAssembly(Info)?$", "");

      throw new IllegalArgumentException(
         "'" + assemblyName + "' is a " + type + ", which cannot carry a hyperlink -- the " +
         "Composer offers no Hyperlink for this type and nothing reads one when it is clicked. " +
         "Set the link on a Text, Image, Gauge, Table, Crosstab or Chart instead.");
   }

   /**
    * {@code HyperlinkDialogService}'s table branch dereferences the table's lens unguarded, so a
    * bound table that did not render (its script or condition threw while it loaded) surfaced as
    * an NPE, a masked 500. Refused by name instead, the same way a highlight on it is.
    */
   private static void requireTableRendered(RuntimeViewsheet rvs, String assemblyName)
      throws Exception
   {
      Viewsheet vs = rvs.getViewsheet();
      VSAssembly assembly = vs == null ? null : vs.getAssembly(assemblyName);

      SourceInfo source = assembly instanceof TableDataVSAssembly &&
         assembly.getInfo() instanceof DataVSAssemblyInfo info ? info.getSourceInfo() : null;

      if(source != null && !source.isEmpty() && rvs.getViewsheetSandbox().isPresent()) {
         TableLensGuard.requireRenderedLens(
            rvs, assembly, assemblyName, "its hyperlinks cannot be addressed (a cell link is " +
            "stored under the rendered cell's kind, its TableDataPath)");
      }
   }

   /**
    * The column a table/crosstab region addresses. {@code HyperlinkDialogService}'s table branch
    * locates a cell by row/col only and never reads colName, so a colName-only call used to land
    * on column 0 while the read-back echoed the requested name (bug #77031).
    *
    * <p>On a plain Table, colName is resolved to its rendered column by header text (or column
    * identifier), and must agree with an explicit col when both are given. A Crosstab/Freehand
    * Table has no one column per name -- a measure's cells can sit in any column, stacked by
    * row -- so colName is refused there rather than ignored. Every other assembly type (charts
    * read colName themselves) keeps the old pass-through, with a null col defaulting to 0.
    */
   static int resolveCol(RuntimeViewsheet rvs, String assemblyName, Region region)
      throws Exception
   {
      Integer col = region.col();
      String colName = region.colName() == null || region.colName().isBlank()
         ? null : region.colName();
      Viewsheet vs = colName == null || rvs == null ? null : rvs.getViewsheet();
      VSAssembly assembly = vs == null ? null : vs.getAssembly(assemblyName);

      if(!(assembly instanceof TableDataVSAssembly)) {
         return col == null ? 0 : col;
      }

      if(!(assembly instanceof TableVSAssembly)) {
         throw new IllegalArgumentException(
            "'colName' does not address a cell on '" + assemblyName + "': a crosstab or " +
            "freehand table has no single column per name, so the link would land on whatever " +
            "cell 'row'/'col' default to. Address the cell by 'row' and 'col' instead.");
      }

      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();
      VSTableLens lens = box == null || box.isEmpty()
         ? null : TableLensGuard.lensOrNull(box.get(), assemblyName, false);

      if(lens == null) {
         throw new IllegalArgumentException(
            "'" + colName + "' can't be resolved to a column on '" + assemblyName + "' -- the " +
            "table has no rendered data yet. Address the cell by 'row' and 'col' instead.");
      }

      List<Integer> matches = new ArrayList<>();

      for(int c = 0; c < lens.getColCount(); c++) {
         boolean match = colName.equals(lens.getColumnIdentifier(c));

         for(int r = 0; !match && r < lens.getHeaderRowCount(); r++) {
            Object header = lens.getObject(r, c);
            match = header != null && colName.equals(header.toString());
         }

         if(match) {
            matches.add(c);
         }
      }

      if(matches.size() != 1) {
         throw new IllegalArgumentException(
            "'" + colName + "' " + (matches.isEmpty() ? "is not a visible column" :
            "matches " + matches.size() + " columns " + matches) + " on '" + assemblyName +
            "'. Address the cell by 'row' and 'col' instead.");
      }

      int resolved = matches.get(0);

      if(col != null && col != resolved) {
         throw new IllegalArgumentException(
            "'colName' " + colName + " is column " + resolved + " on '" + assemblyName +
            "', but 'col' says " + col + ". Pass one of them, or make them agree.");
      }

      return resolved;
   }

   /**
    * The rendered cell a table-type assembly's (row, col) addresses, refused by name when it is
    * outside the table (bug #78719); see {@link TableLensGuard#requireRenderedCell}. Every other
    * assembly type passes through unchanged: its link is not stored per cell.
    */
   private static TableLensGuard.Cell requireTableCell(RuntimeViewsheet rvs, String assemblyName,
                                                       int row, int col) throws Exception
   {
      Viewsheet vs = rvs == null ? null : rvs.getViewsheet();
      VSAssembly assembly = vs == null ? null : vs.getAssembly(assemblyName);

      if(!(assembly instanceof TableDataVSAssembly table)) {
         return new TableLensGuard.Cell(row, col);
      }

      return TableLensGuard.requireRenderedCell(
         rvs, table, assemblyName, row, col,
         "no hyperlink can be addressed there (a table's links are stored under a rendered " +
         "cell's kind, its TableDataPath)");
   }

   /**
    * A table holds either one row hyperlink (Apply to Row -- every data cell of every row fires
    * it) or per-cell links, never both: {@code HyperlinkDialogService.setHyperlinkDialogModel}
    * clears the cell links when it writes a row link and clears the row link when it writes a
    * cell one. A data-cell read on a row-linked table returns the row link with
    * {@code applyToRow=true}, so a plain cell set used to inherit that flag and silently rewrite
    * the whole row's link (bug #77031).
    *
    * <p>{@code link.applyToRow} makes the intent explicit. Omitted on a row-linked table it is
    * refused, because either answer destroys something the caller may not know exists; omitted
    * anywhere else it means a cell link, as before. {@code true} is refused where the Composer's
    * own dialog does not offer the checkbox ({@code showRow}: a plain, non-embedded Table's
    * data cells only).
    */
   private static void applyRowScope(String assemblyName, HyperlinkDialogModel model,
                                     Map<String, Object> link, RowLinkTarget target)
   {
      boolean hasRowLink = target.hasRowLink();

      Object raw = link == null ? null : link.get("applyToRow");

      if(raw != null && !(raw instanceof Boolean)) {
         throw new IllegalArgumentException(
            "'applyToRow' must be true or false, got '" + raw + "'.");
      }

      if(raw == null) {
         // A header cell never reads the row link (applyToRow reads false there), yet writing it
         // still clears the row link, so the persisted link is what decides, not the model.
         if(model.isApplyToRow() || hasRowLink) {
            String prefix = "'" + assemblyName + "' has a row hyperlink, which every data cell " +
               "of the table fires, and setting a link on this cell would remove it. ";
            String cellOnly = "link.applyToRow:false to set a cell link instead -- shared by " +
               "every cell of this cell's kind (get_hyperlink's cellLinkScope names them), and " +
               "it removes the row link, since a table holds one or the other.";

            // Advise only what the showRow check below accepts (bug #78400): applyToRow:true is
            // refused on a header row and on an embedded table, so it isn't offered there.
            if(model.isShowRow()) {
               throw new IllegalArgumentException(
                  prefix + "Pass link.applyToRow:true to change that row link, or " + cellOnly);
            }

            throw new IllegalArgumentException(prefix + notARowLinkCell(target) +
               " Pass " + cellOnly);
         }

         return;
      }

      boolean applyToRow = (Boolean) raw;

      if(applyToRow && !model.isShowRow()) {
         String why = target.tableCell() ? " " + notARowLinkCell(target) : "";

         throw new IllegalArgumentException(
            "'applyToRow' only applies to a data cell of a plain (non-embedded) Table -- the " +
            "same cells the Composer's hyperlink dialog offers 'Apply to Row' on." + why);
      }

      model.setApplyToRow(applyToRow);
   }

   /**
    * Why this table cell can't carry the row link, and where one that can is. Called only when
    * {@code showRow} is false: an embedded table (no cell can), or a header row of a plain Table.
    */
   private static String notARowLinkCell(RowLinkTarget target) {
      if(target.embedded()) {
         return "This is an embedded table, which can't take a row link on any cell " +
            "(link.applyToRow:true is refused here).";
      }

      String dataRows = target.headerRows() > 0
         ? "a data cell (row >= " + target.headerRows() + ")"
         : "a data cell (a row below the header rows)";

      return "Row " + target.row() + " is a header row (an omitted 'row' is 0, the header), " +
         "which the row link doesn't cover. To change the row link, call set_hyperlink on " +
         dataRows + " with link.applyToRow:true.";
   }

   /**
    * What {@code applyRowScope} needs to know about the addressed table cell: whether the table
    * has a persisted row link, whether it is embedded, and its header row count (-1 if unknown).
    */
   private record RowLinkTarget(boolean hasRowLink, boolean tableCell, boolean embedded,
                                int headerRows, int row)
   {
   }

   private static RowLinkTarget rowLinkTarget(RuntimeViewsheet rvs, String assemblyName, int row)
      throws Exception
   {
      Viewsheet vs = rvs == null ? null : rvs.getViewsheet();
      VSAssembly assembly = vs == null ? null : vs.getAssembly(assemblyName);
      boolean hasRowLink = assembly != null &&
         assembly.getVSAssemblyInfo() instanceof TableDataVSAssemblyInfo info &&
         info.getRowHyperlink() != null;
      boolean tableCell = assembly instanceof TableVSAssembly;
      int headerRows = -1;

      if(tableCell) {
         Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();
         VSTableLens lens = box == null || box.isEmpty()
            ? null : TableLensGuard.lensOrNull(box.get(), assemblyName, false);
         headerRows = lens == null ? -1 : lens.getHeaderRowCount();
      }

      return new RowLinkTarget(hasRowLink, tableCell,
                               assembly instanceof EmbeddedTableVSAssembly, headerRows, row);
   }

   private static final String[] BOOLEAN_KEYS = {
      "self", "sendViewsheetParameters", "sendSelectionsAsParameters", "disableParameterPrompt"
   };

   /**
    * The link booleans must be real booleans: a string such as {@code "false"} used to be skipped
    * by an {@code instanceof Boolean} test and the field silently kept its read default.
    */
   private static void requireBooleans(Map<String, Object> link) {
      for(String key : BOOLEAN_KEYS) {
         Object value = link.get(key);

         if(value != null && !(value instanceof Boolean)) {
            throw new IllegalArgumentException(
               "'" + key + "' must be true or false, got '" + value + "'.");
         }
      }
   }

   public Map<String, Object> linkTypes() {
      List<String> names = new ArrayList<>(LINK_TYPES.keySet());
      Collections.sort(names);
      return Map.of("linkTypes", names);
   }

   /**
    * Enumerates the viewsheet asset paths a {@code "viewsheet"}-type {@link #set} call will
    * actually accept as {@code assetLinkPath} — the same two scopes, same
    * {@link AssetEntry.Type#VIEWSHEET} filter, same resolution order {@link #resolveViewsheetTarget}
    * uses, so a path this method returns can never be one the write path then refuses.
    *
    * <p>Deliberately does not dedupe a name that exists in both scopes: a caller needs to see the
    * collision in order to reach for {@code assetLinkId} instead, and silently picking one (even by
    * {@code resolveViewsheetTarget}'s own global-first tie-break) would hide exactly the ambiguity
    * {@code assetLinkId} exists to resolve.
    */
   public Map<String, Object> listLinkTargets(String sessionToken, Principal user, String folder,
                                              String query, Integer limit) throws Exception
   {
      return listLinkTargets(sessions.resolve(sessionToken, user).getAssetRepository(), user,
                             folder, query, limit);
   }

   /** {@link #listLinkTargets(String, Principal, String, String, Integer)} against a repository. */
   public Map<String, Object> listLinkTargets(AssetRepository repository, Principal user,
                                              String folder, String query, Integer limit)
      throws Exception
   {
      IdentityID owner = IdentityID.getIdentityIDFromKey(user.getName());
      int cap = limit == null ? 200 : limit;
      String root = folder == null || folder.isEmpty() ? "/" : folder;
      List<Map<String, Object>> targets = new ArrayList<>();
      boolean truncated = false;

      List<Map.Entry<String, AssetEntry>> scopes = List.of(
         Map.entry("global", new AssetEntry(
            AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.REPOSITORY_FOLDER, root, null)),
         Map.entry("user", new AssetEntry(
            AssetRepository.USER_SCOPE, AssetEntry.Type.REPOSITORY_FOLDER, root, owner)));

      for(Map.Entry<String, AssetEntry> scope : scopes) {
         // A folder that only exists in one scope is normal, not a mistake -- so the scope
         // missing it is skipped rather than erroring.
         if(!repository.containsEntry(scope.getValue())) {
            continue;
         }

         truncated |= walk(repository, user, scope.getValue(), scope.getKey(), query, cap, targets);
      }

      targets.sort(Comparator.comparing(t -> (String) t.get("path")));
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("targets", targets);
      out.put("truncated", truncated);
      return out;
   }

   /**
    * Plain DFS over {@code getEntries}, collecting {@code VIEWSHEET} leaves whose name matches
    * {@code query} and descending into every {@code REPOSITORY_FOLDER} regardless of its own
    * name's match, since a match can be several levels deeper. Returns {@code true} once
    * {@code targets} hits {@code cap} — the same signal the caller reports back as {@code truncated}.
    */
   private static boolean walk(AssetRepository repository, Principal user, AssetEntry folder,
                               String scope, String query, int cap,
                               List<Map<String, Object>> targets) throws Exception
   {
      AssetEntry[] entries = repository.getEntries(folder, user, ResourceAction.READ, SELECTOR);

      for(AssetEntry entry : entries) {
         if("Recycle Bin".equals(entry.getName())) {
            continue;
         }

         if(entry.getType() == AssetEntry.Type.REPOSITORY_FOLDER) {
            if(walk(repository, user, entry, scope, query, cap, targets)) {
               return true;
            }
         }
         else if(entry.getType() == AssetEntry.Type.VIEWSHEET) {
            if(query != null && !entry.getName().toLowerCase().contains(query.toLowerCase())) {
               continue;
            }

            Map<String, Object> target = new LinkedHashMap<>();
            target.put("path", entry.getPath());
            target.put("assetLinkId", entry.toIdentifier());
            target.put("scope", scope);
            targets.add(target);

            if(targets.size() >= cap) {
               return true;
            }
         }
      }

      return false;
   }

   private static final AssetEntry.Selector SELECTOR = new AssetEntry.Selector(
      AssetEntry.Type.REPOSITORY_FOLDER, AssetEntry.Type.VIEWSHEET);

   /**
    * A single target's bookmarks and declared parameters -- the two pieces of data the Composer's
    * own Hyperlink dialog shows (its Bookmark dropdown and its Parameter dialog's name dropdown)
    * that {@link #listLinkTargets} and {@link #set} never surface: a target's bookmark names
    * otherwise leak only through a rejected {@link #set} call's error text, and its parameter
    * names are never surfaced at all (bug #80474).
    *
    * <p>Resolves {@code assetLinkPath}/{@code assetLinkId} the same way {@link #set}'s
    * {@link #resolveTargetId} does, but checks READ explicitly
    * ({@code assetRepository.checkAssetPermission}, mirroring
    * {@code HyperlinkDialogController.getBookmarks}'s own gate) rather than relying on
    * {@code containsEntry}, which does no permission checking at all -- reusing the write path's
    * resolution as-is here would leak a target's bookmarks/parameters for a viewsheet the caller
    * cannot read.
    *
    * <p>A missing, unresolvable or unreadable target answers with empty lists rather than
    * throwing, matching both UI endpoints this mirrors ({@code getBookmarks},
    * {@code getViewsheetParameters}): the response must not distinguish "exists but unreadable"
    * from "doesn't exist", so a caller cannot use this to probe for an asset's existence.
    *
    * <p>A <b>recycled</b> target is deliberately answered like any other readable one (unlike
    * {@link #set}, which refuses a recycled target outright): a recycled-but-still-readable
    * asset's bookmarks/parameters are real data, whereas {@code set}'s concern is not creating a
    * new link that goes nowhere -- a concern this read-only method has no reason to share.
    */
   public Map<String, Object> describeTarget(String sessionToken, Principal user,
                                             String assetLinkPath, String assetLinkId)
      throws Exception
   {
      if(isBlankTarget(assetLinkPath, assetLinkId)) {
         return emptyTargetDetails();
      }

      return describeTarget(sessions.resolve(sessionToken, user).getAssetRepository(), user,
                            assetLinkPath, assetLinkId);
   }

   private static boolean isBlankTarget(String assetLinkPath, String assetLinkId) {
      return (assetLinkPath == null || assetLinkPath.isBlank()) &&
         (assetLinkId == null || assetLinkId.isBlank());
   }

   /** {@link #describeTarget(String, Principal, String, String)} against a repository. */
   public Map<String, Object> describeTarget(AssetRepository repository, Principal user,
                                             String assetLinkPath, String assetLinkId)
      throws Exception
   {
      if(isBlankTarget(assetLinkPath, assetLinkId)) {
         return emptyTargetDetails();
      }

      String assetId;

      try {
         assetId = resolveTargetId(assetLinkPath, assetLinkId, repository, user, true);
      }
      catch(IllegalArgumentException e) {
         return emptyTargetDetails();
      }

      AssetEntry entry = AssetEntry.createAssetEntry(assetId);

      if(entry == null) {
         return emptyTargetDetails();
      }

      try {
         repository.checkAssetPermission(user, entry, ResourceAction.READ, true);
      }
      catch(MessageException e) {
         return emptyTargetDetails();
      }

      IdentityID currentUser = IdentityID.getIdentityIDFromKey(user.getName());
      List<Map<String, Object>> bookmarks = new ArrayList<>();

      for(VSBookmarkInfo bookmark : VSUtil.getBookmarks(assetId, currentUser)) {
         Map<String, Object> out = new LinkedHashMap<>();
         out.put("name", bookmark.getName());
         out.put("owner", VSUtil.getUserAlias(bookmark.getOwner()));
         bookmarks.add(out);
      }

      List<Map<String, Object>> parameters = new ArrayList<>();
      Viewsheet vs;

      try {
         vs = (Viewsheet) repository.getSheet(entry, user, true, AssetContent.NO_DATA);
      }
      catch(MessageException e) {
         vs = null;
      }

      if(vs != null) {
         for(UserVariable variable : vs.getAllVariables()) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("name", variable.getName());
            out.put("type", variable.getTypeNode() == null ? null : variable.getTypeNode().getType());
            parameters.add(out);
         }
      }

      Map<String, Object> result = new LinkedHashMap<>();
      result.put("parameters", parameters);
      result.put("bookmarks", bookmarks);
      return result;
   }

   private static Map<String, Object> emptyTargetDetails() {
      Map<String, Object> result = new LinkedHashMap<>();
      result.put("parameters", new ArrayList<>());
      result.put("bookmarks", new ArrayList<>());
      return result;
   }

   // ── vocabulary ────────────────────────────────────────────────────────────

   private static String requireType(Map<String, Object> link) {
      Object raw = link == null ? null : link.get("linkType");
      String type = raw == null ? "" : String.valueOf(raw).trim().toLowerCase();

      if(!LINK_TYPES.containsKey(type)) {
         throw new IllegalArgumentException(
            "'linkType' must be one of " + new TreeSet<>(LINK_TYPES.keySet()) + ", got '" +
            raw + "'. Integer constants are not accepted — the words are the vocabulary.");
      }

      return type;
   }

   /**
    * Which field carries the destination depends on the type. A link with a type but no
    * matching value is accepted by the dialog and then does nothing when clicked, which reads
    * as a broken report rather than a bad call.
    */
   private static void requireValueForType(String type, Map<String, Object> link) {
      switch(type) {
         case "web" -> require(link, "webLink", type);
         case "viewsheet" -> require(link, "assetLinkPath", type);
         case "message" -> require(link, "webLink", type);
         default -> { /* none clears the link, so it needs no destination */ }
      }
   }

   /**
    * Turns the {@code assetLinkPath} a caller naturally supplies into the asset ID a viewsheet link
    * is actually stored by.
    *
    * <p>{@code HyperlinkDialogService.getHyperlink} stores {@code getAssetLinkId()} as the link
    * value and hands the same string to {@code VSUtil.getBookmarks}. Nothing here ever set it, so
    * every viewsheet link died inside that lookup on a null — a raw
    * {@code NullPointerException: … because "this.text" is null} reaching the caller, with the
    * dialog model already partly written.
    *
    * <p>Both scopes are tried, because a path alone does not say which one it means: global first,
    * then the caller's own user scope, which is where a sheet under My Dashboards lives. An
    * explicit {@code assetLinkId} short-circuits the whole thing for a caller that already holds
    * one — the Composer's own dialog works that way, from its asset tree.
    *
    * <p>A path that resolves to nothing is refused, naming both scopes that were tried. That is the
    * one behaviour this method must not soften: the tool's contract says a link with no matching
    * destination is refused, because such a link is accepted by the dialog and then does nothing
    * when clicked.
    */
   private static String resolveViewsheetTarget(Map<String, Object> link,
                                                AssetRepository repository, Principal user)
      throws Exception
   {
      return resolveTargetId(str(link, "assetLinkPath"), str(link, "assetLinkId"), repository,
                             user, false);
   }

   /**
    * The scope-trying logic {@link #resolveViewsheetTarget} and {@link #describeTarget} both
    * need: an explicit {@code explicitId} is validated and returned as-is; otherwise {@code path}
    * is tried in the caller's own user scope (the {@code My Dashboards/} form
    * {@code resolveViewsheetTarget}'s own javadoc explains), then the global scope, then the
    * caller's personal scope again without the prefix.
    *
    * <p>{@code allowRecycled} is false for the write path, which must keep refusing a link to a
    * deleted viewsheet (unchanged behavior, pinned by existing tests). It is true for
    * {@code describeTarget}: a recycled-but-still-readable target's bookmarks/parameters are real
    * data, unlike a new link to it going nowhere, so a read tool answers rather than refusing.
    */
   public static String resolveTargetId(String path, String explicitId, AssetRepository repository,
                                         Principal user, boolean allowRecycled) throws Exception
   {
      if(explicitId != null) {
         requireOpenableAssetId(explicitId, path, repository, user, allowRecycled);
         return explicitId;
      }

      if(!allowRecycled) {
         requireNotRecycled(path);
      }

      IdentityID owner = IdentityID.getIdentityIDFromKey(user.getName());

      // get_hyperlink reads a link to the caller's own sheet back as "My Dashboards/<path>"
      // (HyperlinkDialogService.getHyperlinkDialogModel), so that form has to be accepted here
      // or the read-back value cannot be passed straight back (bug #77031). The prefix names the
      // user scope explicitly, so it is tried there first, before the literal-path lookup below.
      String myPrefix = Tool.MY_DASHBOARD + "/";

      if(path.startsWith(myPrefix)) {
         AssetEntry mine = new AssetEntry(
            AssetRepository.USER_SCOPE, AssetEntry.Type.VIEWSHEET,
            path.substring(myPrefix.length()), owner);

         if(repository.containsEntry(mine) && isReadable(repository, user, mine)) {
            return mine.toIdentifier();
         }
      }

      AssetEntry global = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, path, null);

      if(repository.containsEntry(global) && isReadable(repository, user, global)) {
         return global.toIdentifier();
      }

      AssetEntry personal = new AssetEntry(
         AssetRepository.USER_SCOPE, AssetEntry.Type.VIEWSHEET, path, owner);

      if(repository.containsEntry(personal) && isReadable(repository, user, personal)) {
         return personal.toIdentifier();
      }

      throw new IllegalArgumentException(
         "No viewsheet at '" + path + "'. Looked in the global scope and in " + owner.getName() +
         "'s own scope. A link to a viewsheet that does not exist is accepted by the dialog and " +
         "then does nothing when clicked, so it is refused here instead. Use a path from " +
         "list_hyperlink_targets; to pin a scope, pass its 'assetLinkId' together with the " +
         "matching 'assetLinkPath'.");
   }

   /**
    * True when {@code path} is under the Recycle Bin folder: first segment, optionally after the
    * {@code My Dashboards/} prefix. Anchored on purpose -- {@code RecycleUtils.isInRecycleBin} is
    * a substring test and would also match a legitimate "Reports/Recycle Bin Analysis".
    */
   static boolean isRecycledPath(String path) {
      if(path == null) {
         return false;
      }

      String p = path;
      String myPrefix = Tool.MY_DASHBOARD + "/";

      if(p.startsWith(myPrefix)) {
         p = p.substring(myPrefix.length());
      }

      String bin = RecycleUtils.RECYCLE_BIN_FOLDER;
      return p.equals(bin) || p.startsWith(bin + "/");
   }

   private static void requireNotRecycled(String path) {
      if(isRecycledPath(path)) {
         throw new IllegalArgumentException(
            "The viewsheet at '" + path + "' is in the Recycle Bin (deleted). A link to a " +
            "deleted viewsheet does nothing when clicked, so it is refused. Restore the " +
            "viewsheet first, or link to a viewsheet listed by list_hyperlink_targets.");
      }
   }

   /**
    * Validates an explicit {@code assetLinkId}: it must parse as a viewsheet asset identifier,
    * must not point into the Recycle Bin, must name the same asset as {@code assetLinkPath}
    * (bug #78934: a path for one sheet with the id of another was stored as the id's sheet), and
    * must exist. The existence check is skipped for an id carrying another organization's id: the
    * Composer dialog passes cross-org ids and {@code containsEntry} was never verified to accept
    * them, so only the path agreement is enforced there.
    */
   private static void requireOpenableAssetId(String id, String path, AssetRepository repository,
                                              Principal user, boolean allowRecycled)
      throws Exception
   {
      AssetEntry entry;

      try {
         entry = AssetEntry.createAssetEntry(id);
      }
      catch(RuntimeException e) {
         entry = null;
      }

      if(entry == null || entry.getType() != AssetEntry.Type.VIEWSHEET || entry.getPath() == null) {
         throw new IllegalArgumentException(
            "'" + id + "' is not a valid viewsheet asset identifier. Pass an 'assetLinkId' " +
            "exactly as list_hyperlink_targets returns it, or use 'assetLinkPath'.");
      }

      if(!allowRecycled) {
         requireNotRecycled(entry.getPath());
      }

      String expected = entry.getPath();
      String given = path;
      String myPrefix = Tool.MY_DASHBOARD + "/";

      if(given != null && entry.getScope() == AssetRepository.USER_SCOPE &&
         given.startsWith(myPrefix))
      {
         given = given.substring(myPrefix.length());
      }

      if(given != null && !expected.equals(given)) {
         throw new IllegalArgumentException(
            "'assetLinkPath' ('" + path + "') and 'assetLinkId' ('" + id + "', path '" +
            expected + "') name different viewsheets. Pass the assetLinkId together with the " +
            "assetLinkPath of the same entry from list_hyperlink_targets.");
      }

      String entryOrg = entry.getOrgID();
      String callerOrg = IdentityID.getIdentityIDFromKey(user.getName()).getOrgID();
      boolean otherOrg = entryOrg != null && callerOrg != null &&
         !entryOrg.equalsIgnoreCase(callerOrg);

      // An existing-but-unreadable target must be indistinguishable from a missing one: same
      // text, so a caller cannot probe for another user's dashboards (or, via the bookmark
      // validation that follows, learn their bookmark names). Another user's private dashboard
      // (My Dashboards) counts as unreadable for every caller, an Administrator included
      // (bug #80639), exactly as list_hyperlink_targets never offers it.
      if(isForeignUserScope(entry, user) ||
         (!otherOrg && !repository.containsEntry(entry)) ||
         !isReadable(repository, user, entry))
      {
         throw new IllegalArgumentException(
            "No viewsheet with assetLinkId '" + id + "'. A link to a viewsheet that does not " +
            "exist is accepted by the dialog and then does nothing when clicked, so it is " +
            "refused here instead. Use an assetLinkId from list_hyperlink_targets.");
      }
   }

   /**
    * True when {@code entry} is a private (user-scope, My Dashboards) asset owned by someone other
    * than {@code user}, in any organization. The READ rule alone cannot express "never": it lets a
    * system administrator read every user's private entries, whereas a link to another user's
    * private dashboard is offered to nobody. {@link #listLinkTargets} walks only the caller's own
    * user scope ({@code owner} built from {@code user.getName()}), so this is the same ownership
    * test, applied to an explicit id (bug #80639).
    */
   private static boolean isForeignUserScope(AssetEntry entry, Principal user) {
      return entry.getScope() == AssetRepository.USER_SCOPE &&
         !IdentityID.getIdentityIDFromKey(user.getName()).equals(entry.getUser());
   }

   /**
    * True when {@code user} may READ {@code entry}. {@code containsEntry} is a permission-free
    * storage lookup, so the write path needs this gate to match the read tools
    * ({@link #describeTarget}, {@code getBookmarks}). A system administrator passes by product
    * design; the owner-only rule for private dashboards is {@link #isForeignUserScope}.
    */
   private static boolean isReadable(AssetRepository repository, Principal user, AssetEntry entry) {
      try {
         repository.checkAssetPermission(user, entry, ResourceAction.READ, true);
         return true;
      }
      catch(MessageException e) {
         return false;
      }
      catch(Exception e) {
         LOG.warn("Failed to check READ permission on {}", entry, e);
         return false;
      }
   }

   private static boolean isRecycledId(String id) {
      if(id == null) {
         return false;
      }

      try {
         AssetEntry entry = AssetEntry.createAssetEntry(id);
         return entry != null && isRecycledPath(entry.getPath());
      }
      catch(RuntimeException e) {
         return false;
      }
   }

   /**
    * {@code bookmark} is only ever wired into persistence for a {@code viewsheet}-type link
    * ({@code HyperlinkDialogService.getHyperlink}'s bookmark block sits inside an
    * {@code if(linkType == VIEWSHEET_LINK)}), and even there it silently no-ops -- no exception,
    * no signal -- when the supplied name matches no {@link VSBookmarkInfo} for that viewsheet.
    * Both are refused here instead, at the agent-facing layer, rather than in the shared
    * {@code HyperlinkDialogService} the real Composer dialog also uses.
    */
   private static void requireValidBookmark(String type, Map<String, Object> link, String assetId,
                                            Principal user)
   {
      String bookmark = str(link, "bookmark");

      if(bookmark == null) {
         return;
      }

      if(!"viewsheet".equals(type)) {
         throw new IllegalArgumentException(
            "'bookmark' only applies to a 'viewsheet' hyperlink, got linkType '" + type + "'. " +
            "It is silently ignored at persist time for any other type, so it is refused here " +
            "instead.");
      }

      IdentityID currentUser = IdentityID.getIdentityIDFromKey(user.getName());
      VSBookmarkInfo[] bookmarks = VSUtil.getBookmarks(assetId, currentUser);

      // Mirrors HyperlinkDialogService.getHyperlink's own parsing exactly, so a name this
      // validation accepts is guaranteed to be one persistence itself would also match: a
      // trailing "(Owner)" (the composer bookmark dropdown's own display form) is stripped
      // before comparing.
      int userIdx = bookmark.lastIndexOf('(') > 0 ? bookmark.lastIndexOf('(') : bookmark.length();
      String bookmarkName = bookmark.substring(0, userIdx);
      boolean matches = Arrays.stream(bookmarks).anyMatch(b -> b.getName().equals(bookmarkName));

      if(!matches) {
         List<String> names = Arrays.stream(bookmarks)
            .map(VSBookmarkInfo::getName)
            .collect(Collectors.toList());
         Collections.sort(names);
         throw new IllegalArgumentException(
            "No bookmark named '" + bookmark + "' on this viewsheet. A name that matches none " +
            "is silently ignored at persist time, so it is refused here instead. Known " +
            "bookmarks: " + names);
      }
   }

   private static void require(Map<String, Object> link, String field, String type) {
      if(str(link, field) == null) {
         throw new IllegalArgumentException(
            "A '" + type + "' hyperlink needs '" + field + "'. Without it the link is stored " +
            "and then does nothing when clicked, which reads as a broken report rather than a " +
            "bad call.");
      }
   }

   private static void apply(RuntimeViewsheet rvs, String assemblyName, HyperlinkDialogModel model,
                             String type, Map<String, Object> link, String assetId)
      throws Exception
   {
      model.setLinkType(LINK_TYPES.get(type));

      if("none".equals(type)) {
         // With the type now set to the sentinel the dialog service recognises, it discards the
         // whole Hyperlink and none of this model survives -- so these nulls, and the tooltip and
         // target frame that used to linger beside them, no longer decide anything. Kept because a
         // model handed on with a stale destination still reads wrong to anything that looks.
         model.setWebLink(null);
         model.setAssetLinkPath(null);
         model.setAssetLinkId(null);
         model.setBookmark(null);
         model.setTargetFrame(null);
         model.setTooltip(null);
         model.setParamList(null);
         return;
      }

      if(link.containsKey("webLink")) {
         String webLink = str(link, "webLink");
         requireValidWebLinkField(rvs, assemblyName, webLink);
         requireValidWebLinkExpression(rvs, assemblyName, webLink);
         model.setWebLink(webLink);
      }

      if(link.containsKey("assetLinkPath")) {
         model.setAssetLinkPath(str(link, "assetLinkPath"));
      }

      // The ID is what getHyperlink actually stores and what VSUtil.getBookmarks looks up; the path
      // is the display half. Setting only the path is what made every viewsheet link fail.
      if(assetId != null) {
         model.setAssetLinkId(assetId);
      }

      if(link.containsKey("bookmark")) {
         model.setBookmark(str(link, "bookmark"));
      }

      if(link.containsKey("targetFrame")) {
         model.setTargetFrame(str(link, "targetFrame"));
      }

      if(link.containsKey("tooltip")) {
         model.setTooltip(str(link, "tooltip"));
      }

      if(link.get("self") instanceof Boolean self) {
         model.setSelf(self);
      }

      if(link.get("sendViewsheetParameters") instanceof Boolean send) {
         model.setSendViewsheetParameters(send);
      }

      if(link.get("sendSelectionsAsParameters") instanceof Boolean send) {
         model.setSendSelectionsAsParameters(send);
      }

      if(link.get("disableParameterPrompt") instanceof Boolean disable) {
         model.setDisableParameterPrompt(disable);
      }

      if(link.containsKey("paramList")) {
         model.setParamList(parseParamList(link.get("paramList"), model));
      }

      // HyperlinkDialog.submit() (the Angular dialog) treats "self" as pure UI sugar: checking
      // it rewrites targetFrame to "SELF" right before the model is sent, and
      // HyperlinkDialogService.setHyperlinkDialogModel only ever reads targetFrame -- it never
      // reads getSelf(). Without this, a caller sending self:true (and nothing else) gets ok:true
      // and a link that does nothing when clicked, since the boolean this method stores above is
      // discarded at persist time. Applying the same rewrite here, unconditionally and after every
      // other field, is what makes self:true behave the way the checkbox does -- including
      // overriding an explicit targetFrame in the same call, exactly like the checkbox overrides
      // the dialog's own free-text field.
      //
      // A call that names neither self nor targetFrame keeps what the read found (bug #77031).
      // getHyperlinkDialogModel reports a SELF link as targetFrame "" + self=true, and "" is
      // _blank at click time (hyperlink-model.ts), so passing the read model straight through
      // turned every partial update of a SELF link into a new-tab link. self=true is also the
      // read's default for a cell with no link yet, which is the dialog's own default for a new
      // link (its Self checkbox starts checked), so a new link opens in place here too.
      if(Boolean.TRUE.equals(link.get("self")) ||
         (!(link.get("self") instanceof Boolean) && !link.containsKey("targetFrame") &&
          model.isSelf()))
      {
         model.setTargetFrame("SELF");
      }
   }

   private static final String FIELD_PREFIX = "hyperlink:";
   private static final String EXPRESSION_PREFIX = "=";

   /**
    * A {@code "hyperlink:<field>"} webLink value is resolved by substituting the named field's
    * value at click time -- {@code VSDataSet.getHyperlink0} for a chart, {@code
    * Hyperlink.getColumnValue} (with its base-table fallback) for a table/crosstab cell. Neither
    * of those reads {@code model.getFields()}/{@code getAvailableRefs}: that list is scoped for
    * {@link #parseParamList}'s own, narrower purpose -- restricting a *parameter* to dimensions
    * already fixed at the point the link fires -- and is demonstrably narrower than what actually
    * resolves at click time (it truncates a dimension's own axis at the target field's position).
    * Validating against it here would refuse a same-axis dimension positioned after the target, a
    * dimension on the other axis, or a column reachable only through the base-table fallback --
    * false rejections of field names that work. So this reads the same runtime column set those
    * two click-time methods actually iterate, via the same {@code ViewsheetSandbox} the render
    * path itself uses.
    */
   private static void requireValidWebLinkField(RuntimeViewsheet rvs, String assemblyName,
                                                String webLink)
      throws Exception
   {
      if(webLink == null || !webLink.startsWith(FIELD_PREFIX)) {
         return;
      }

      String field = webLink.substring(FIELD_PREFIX.length());
      Set<String> columns = runtimeColumnNames(rvs, assemblyName);

      // No runtime data to check against yet (a sourceless assembly, or an assembly type this
      // does not cover) -- nothing here refuses what it cannot verify.
      if(columns == null) {
         return;
      }

      if(!columns.contains(field)) {
         throw new IllegalArgumentException(
            "'webLink' value 'hyperlink:" + field + "' does not name a column this assembly's " +
            "data actually returns at click time. Known columns: " + new TreeSet<>(columns));
      }
   }

   /**
    * The column names {@code VSDataSet.getHyperlink0} (chart) or {@code
    * Hyperlink.getColumnValue} (table/crosstab, including its base-table fallback) actually
    * iterate for this assembly right now, or {@code null} if there is no runtime data to check
    * against yet (no sandbox, no resolved assembly, or an assembly type neither click-time path
    * covers).
    */
   private static Set<String> runtimeColumnNames(RuntimeViewsheet rvs, String assemblyName)
      throws Exception
   {
      Viewsheet vs = rvs.getViewsheet();
      VSAssembly assembly = vs == null ? null : vs.getAssembly(assemblyName);
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(assembly == null || box.isEmpty()) {
         return null;
      }

      Set<String> columns = new HashSet<>();

      if(assembly instanceof TableDataVSAssembly) {
         collectTableColumns(TableLensGuard.lensOrNull(box.get(), assemblyName, false), columns);
      }
      else if(assembly instanceof ChartVSAssembly) {
         Object data;

         try {
            data = box.get().getData(assemblyName);
         }
         catch(Exception e) {
            // A chart whose script fails cannot be checked against its data; the write itself
            // reports that failure, so skip the column check rather than fail it here.
            if(ChartRenderCheck.isScriptFailure(e)) {
               return null;
            }

            throw e;
         }

         if(data instanceof DataSet ds) {
            for(int i = 0; i < ds.getColCount(); i++) {
               String header = ds.getHeader(i);

               if(header != null) {
                  columns.add(header);
               }
            }
         }
      }
      else {
         return null;
      }

      return columns.isEmpty() ? null : columns;
   }

   /**
    * Walks into every base table the way {@code Hyperlink.getColumnValue}'s own fallback does
    * when a field is not on the top-level table -- deliberately a superset of that fallback
    * (every nested table's headers, not just the first match it would stop at), because the
    * failure mode this class must avoid is refusing a field name that actually resolves, not
    * admitting one extra name that does not.
    */
   private static void collectTableColumns(TableLens lens, Set<String> out) {
      if(lens == null) {
         return;
      }

      int cols = lens.getColCount();

      for(int i = 0; i < cols; i++) {
         Object header = lens.getObject(0, i);

         if(header != null) {
            out.add(String.valueOf(header));
         }

         String identifier = lens.getColumnIdentifier(i);

         if(identifier != null) {
            out.add(identifier);
         }
      }

      if(lens instanceof TableFilter filter) {
         collectTableColumns(filter.getTable(), out);
      }
   }

   /**
    * A {@code "=<expr>"} webLink value is otherwise only checked one layer downstream, at the
    * next view refresh ({@code ViewsheetSandbox.executeDynamicValue}, which catches a script
    * failure and surfaces it as a {@code hyperlinkScriptFailed} viewer message -- a check this
    * tool's own {@code ok:true} write response never sees). This runs the identical
    * script-execution call synchronously at write time instead, so a broken expression is
    * refused here rather than silently persisting a write that only fails later, one render
    * downstream, with no signal back to the caller that made it.
    */
   private static void requireValidWebLinkExpression(RuntimeViewsheet rvs, String assemblyName,
                                                      String webLink)
      throws Exception
   {
      if(webLink == null || !webLink.startsWith(EXPRESSION_PREFIX)) {
         return;
      }

      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(box.isEmpty()) {
         return;
      }

      String script = webLink.substring(EXPRESSION_PREFIX.length());
      ViewsheetScope scope = box.get().getScope();
      VSAScriptable scriptable = scope.getVSAScriptable(assemblyName);

      try {
         scope.execute(script, scriptable, false);
      }
      catch(Exception e) {
         throw new IllegalArgumentException(
            "'webLink' expression '" + webLink + "' failed to execute: " + e.getMessage());
      }
   }

   /**
    * Maps the agent's {@code paramList} entries -- {@code {name, value, valueSource, type}} --
    * onto {@link InputParameterDialogModel}, the same shape {@code HyperlinkDialogService} reads
    * when building the persisted {@link Hyperlink}'s custom parameters.
    *
    * <p>Only two {@code valueSource} values exist on the real dialog
    * ({@code InputParameterDialog.changeValueSource}): {@code constant} (a literal value, typed
    * by {@code type}) and {@code field} (an existing bindable field's name, matching one of
    * {@code model.getFields()} by {@link DataRefModel#getName()} -- the same identifier
    * {@code InputParameterDialog.ok()} matches against). A {@code field} entry naming a column
    * this assembly cannot actually bind is refused here rather than accepted and silently
    * producing a parameter with no data behind it.
    */
   private static List<InputParameterDialogModel> parseParamList(Object raw,
                                                                  HyperlinkDialogModel model)
   {
      if(!(raw instanceof List<?> rawList)) {
         throw new IllegalArgumentException(
            "'paramList' must be an array of {name, value, valueSource, type} objects, got '" +
            raw + "'.");
      }

      Set<String> fieldNames = model.getFields().stream()
         .map(DataRefModel::getName)
         .collect(Collectors.toSet());
      List<InputParameterDialogModel> params = new ArrayList<>();

      for(Object entry : rawList) {
         if(!(entry instanceof Map<?, ?> rawEntry)) {
            throw new IllegalArgumentException(
               "Each 'paramList' entry must be an object with 'name' and 'value', got '" + entry +
               "'.");
         }

         @SuppressWarnings("unchecked")
         Map<String, Object> paramMap = (Map<String, Object>) rawEntry;
         String name = str(paramMap, "name");

         if(name == null) {
            throw new IllegalArgumentException("Each 'paramList' entry needs a 'name'.");
         }

         String source = str(paramMap, "valueSource");
         source = source == null ? "constant" : source.trim().toLowerCase();

         if(!"constant".equals(source) && !"field".equals(source)) {
            throw new IllegalArgumentException(
               "paramList entry '" + name + "': 'valueSource' must be 'constant' or 'field', " +
               "got '" + source + "'.");
         }

         String value = str(paramMap, "value");

         if(value == null) {
            throw new IllegalArgumentException("paramList entry '" + name + "' needs a 'value'.");
         }

         if("field".equals(source) && !fieldNames.contains(value)) {
            throw new IllegalArgumentException(
               "paramList entry '" + name + "': 'value' must name a field this assembly can " +
               "bind (see list_bindable_fields), got '" + value + "'. Known fields: " +
               new TreeSet<>(fieldNames));
         }

         InputParameterDialogModel param = new InputParameterDialogModel();
         param.setName(name);
         param.setValueSource(source);
         param.setValue(value);

         // A constant entry always needs a type -- Hyperlink.getParameterType(name) returning
         // null is how HyperlinkDialogService.getHyperlinkDialogModel's read path infers
         // valueSource "field" (type == null ? "field" : "constant"). Leaving type null here for
         // an agent that (naturally) omitted it would round-trip a constant param back as a
         // "field" one on the very next read, and this class's own field-name validation above
         // would then refuse it on resubmission -- rejecting a param that worked. XSchema.STRING
         // matches what the real dialog itself defaults to (InputParameterDialog: every
         // newly-created or "constant"-switched-to param starts as XSchema.STRING).
         String type = str(paramMap, "type");
         param.setType("constant".equals(source) ? (type == null ? XSchema.STRING : type) : null);
         params.add(param);
      }

      return params;
   }

   private static Map<String, Object> describe(String assemblyName, HyperlinkDialogModel model,
                                               Region asked, CellLinkScope scope,
                                               Boolean chartSharesLinkSlot)
   {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("assembly", assemblyName);

      // Echoed so a client can tell a text-element read from an older server that ignores the
      // text flag and answers with the field's plain link (bug #79852).
      if(asked != null && asked.text()) {
         out.put("text", true);
      }

      if(model == null) {
         out.put("linkType", "none");
         return out;
      }

      out.put("linkType", tokenOf(model.getLinkType()));
      out.put("webLink", model.getWebLink());
      out.put("assetLinkPath", model.getAssetLinkPath());
      // The model carries this correctly (HyperlinkDialogService.getHyperlinkDialogModel sets it
      // on every read), but it was never copied into this response -- a caller could set an
      // explicit assetLinkId and then never see it come back, unable to confirm which of two
      // same-named assets across scopes a link actually resolved to.
      out.put("assetLinkId", model.getAssetLinkId());
      out.put("bookmark", model.getBookmark());

      // Deleting a viewsheet moves it to the Recycle Bin and the dependency transformer rewrites
      // links to it, so the stored target reads back as "Recycle Bin/<uuid>" with no signal.
      if(model.getLinkType() == Hyperlink.VIEWSHEET_LINK &&
         (isRecycledPath(model.getAssetLinkPath()) || isRecycledId(model.getAssetLinkId())))
      {
         out.put("targetDeleted", true);
         out.put("warning", "The linked viewsheet was deleted and is in the Recycle Bin; " +
                 "this link will not open. Restore the viewsheet or set a new target.");
      }

      // model.isSelf() is dialog-model UI sugar: HyperlinkDialogService.getHyperlinkDialogModel
      // blanks targetFrame to "" and sets self=true whenever the persisted Hyperlink.targetFrame
      // was the literal "SELF", so it must be reconstructed here for this class's own wire
      // contract to hold. But self=true is ALSO the default for a never-linked assembly (line 182
      // of that class, hyperlink == null) -- guarding on linkType != NONE mirrors the real
      // Angular dialog's own rewrite (hyperlink-dialog.component.ts:309-310), which only fires
      // when there is an actual link, so an unlinked assembly still reads back an absent/blank
      // targetFrame rather than a fabricated "SELF".
      boolean selfWithARealLink =
         model.isSelf() && model.getLinkType() != HyperlinkDialogService.NONE;
      out.put("targetFrame", selfWithARealLink ? "SELF" : model.getTargetFrame());
      out.put("tooltip", model.getTooltip());
      out.put("self", model.isSelf());
      out.put("disableParameterPrompt", model.isDisableParameterPrompt());
      out.put("sendViewsheetParameters", model.isSendViewsheetParameters());
      out.put("sendSelectionsAsParameters", model.isSendSelectionsAsParameters());
      out.put("paramList", describeParamList(model.getParamList()));
      // A table's row hyperlink is read back from every data cell, so without this a caller
      // could not tell a cell's own link from the row link it would rewrite (bug #77031).
      out.put("applyToRow", model.isApplyToRow());
      out.put("row", model.getRow());
      out.put("col", model.getCol());
      // The dialog service does not echo colName back into the model, so reporting only the model's
      // value meant a caller that addressed a cell BY NAME read back null and could not confirm it
      // had read the same cell it wrote. Falling back to what was asked for is the honest answer:
      // it is the name this read was scoped to, whether or not the model repeats it.
      out.put("colName", model.getColName() != null ? model.getColName()
                 : asked == null ? null : asked.colName());
      // A chart field's data-point link and its axis-label link are the same underlying storage:
      // HyperlinkRef (VSChartAggregateRef/VSChartDimensionRef) declares exactly one Hyperlink
      // field, with no second, axis-specific slot, and HyperlinkDialogService.getHyperlinkDialogModel
      // only sets model.colName from its chart branch -- so a non-null model colName here, outside
      // a title/empty-plot-link request, is exactly the shape where axis:true resolves to the same
      // ChartRef (and therefore the same Hyperlink) as a plain colName call. Setting one overwrites
      // the other's destination. This is the "fail loud" half of VHL-001 (bug #76580): a caller is
      // told plainly rather than silently losing the other link. Not so where the two addresses
      // resolve to different refs (a treemap-family chart's group field vs its color field), so
      // the resolved answer, when there is one, overrides the shape test.
      out.put("axisAndDataPointShareLink",
              model.getColName() != null &&
              !(asked != null && (asked.titleLink() || asked.emptyPlotLink())) &&
              (chartSharesLinkSlot == null || chartSharesLinkSlot));

      // A table cell's link is stored under the cell's kind, not its position, so the row/col
      // above only address it; these say which rendered cells actually fire it (bug #78931).
      if(scope != null) {
         out.put("cellLinkScope", scope.scope());
         out.put("cellLinkSharedByKind", scope.sharedByKind());
      }

      return out;
   }

   /**
    * Which rendered cells fire the link a table-type assembly holds at a cell, in words, and
    * whether that is more than the one cell by its nature (bug #78931).
    *
    * <p>{@code HyperlinkDialogService} stores a cell link in {@code TableHyperlinkAttr} under the
    * cell's {@link TableDataPath}, exactly as the Composer's hyperlink dialog does, and the
    * Viewer fires it on every cell that path matches. That path names a cell's kind, never a
    * row or a value, so a link set "on a cell" is the link of a whole set of cells.
    */
   record CellLinkScope(String scope, boolean sharedByKind) {
   }

   /** {@code null} for a non-table assembly or a table that did not render. */
   private static CellLinkScope tableLinkScope(RuntimeViewsheet rvs, String assemblyName,
                                               TableLensGuard.Cell cell, boolean rowLink)
      throws Exception
   {
      Viewsheet vs = rvs == null ? null : rvs.getViewsheet();
      VSAssembly assembly = vs == null ? null : vs.getAssembly(assemblyName);

      if(!(assembly instanceof TableDataVSAssembly)) {
         return null;
      }

      if(rowLink) {
         return rowLinkScope(assembly.getVSAssemblyInfo() instanceof TableVSAssemblyInfo info &&
                             info.getFormValue());
      }

      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();
      VSTableLens lens = box == null || box.isEmpty()
         ? null : TableLensGuard.lensOrNull(box.get(), assemblyName, false);
      return lens == null ? null : cellLinkScope(lens, cell.row(), cell.col());
   }

   /**
    * Auto Drill links the data model attaches to the addressed cell (bug #80475); {@code null}
    * for a non-table assembly (see {@link #nonTableInheritedLinks}) or a table that did not
    * render. They are not part of the cell's
    * own stored hyperlink (the dialog model never carries them), yet the Viewer shows them.
    */
   private static List<Map<String, Object>> tableInheritedLinks(RuntimeViewsheet rvs,
                                                                String assemblyName,
                                                                TableLensGuard.Cell cell)
      throws Exception
   {
      Viewsheet vs = rvs == null ? null : rvs.getViewsheet();
      VSAssembly assembly = vs == null ? null : vs.getAssembly(assemblyName);

      if(!(assembly instanceof TableDataVSAssembly)) {
         return null;
      }

      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();
      VSTableLens lens = box == null || box.isEmpty()
         ? null : TableLensGuard.lensOrNull(box.get(), assemblyName, false);
      return lens == null ? null : inheritedLinks(lens, cell.row(), cell.col());
   }

   /**
    * The drill paths at a rendered cell, read the way the Viewer reads them
    * ({@code BaseTableCellModel}/{@code VSTableLens.getCellHyperlink}): from the inner table
    * under the {@link AttributeTableLens}, falling back to the filter's own source. Empty when
    * the cell has no drill info (a header cell, or a descriptor that does not know the
    * attribute metadata).
    */
   static List<Map<String, Object>> inheritedLinks(TableLens lens, int row, int col) {
      List<Map<String, Object>> links = new ArrayList<>();

      if(lens == null) {
         return links;
      }

      TableLens inner = Util.getNestedTable(lens, AttributeTableLens.class);

      if(inner == null) {
         inner = lens instanceof TableFilter filter ? filter.getTable() : lens;
      }

      return drillPathLinks(inner == null ? null : inner.getXDrillInfo(row, col), null);
   }

   /**
    * The Auto Drill links of a chart field, Text or Gauge-family assembly (bug #80805), read the
    * way the Viewer reads them; {@code null} when this assembly type or region does not carry
    * them, or when the assembly did not render. An empty list means it rendered and has none.
    *
    * <p>A chart's drill belongs to a bound field, not to the assembly, so it is reported only
    * when the region names one ({@code colName}); a whole-assembly, title or empty-plot read
    * has no field to look up and reports nothing rather than a guess. Inherited links are
    * supplementary, so a failure to render the data is never an error here.
    */
   static List<Map<String, Object>> nonTableInheritedLinks(RuntimeViewsheet rvs,
                                                           String assemblyName, Region target)
   {
      Viewsheet vs = rvs == null ? null : rvs.getViewsheet();
      VSAssembly assembly = vs == null ? null : vs.getAssembly(assemblyName);
      boolean chart = assembly instanceof ChartVSAssembly;
      boolean output = assembly instanceof TextVSAssembly || assembly instanceof GaugeVSAssembly;

      if(!chart && !output) {
         return null;
      }

      String colName = target == null ? null : target.colName();

      if(chart && (colName == null || colName.isBlank() || target.titleLink() ||
                   target.emptyPlotLink()))
      {
         return null;
      }

      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(box == null || box.isEmpty()) {
         return null;
      }

      try {
         Object data = box.get().getData(assemblyName);

         if(chart) {
            return data instanceof DataSet ds ? chartInheritedLinks(ds, colName) : null;
         }

         // The drill info of a Text or Gauge is filled in on its info while its data is
         // computed, which the getData call above did.
         return outputInheritedLinks(assembly.getVSAssemblyInfo());
      }
      catch(Exception e) {
         LOG.debug("Inherited links of {} are unavailable: its data did not render",
                   assemblyName, e);
         return null;
      }
   }

   /**
    * The drill paths of a Text or Gauge-family info, as {@code OutputVSAssemblyInfo.getHyperlinks}
    * hands them to the Viewer. {@code null} for any other info. A Text drops a drill path whose
    * web link is a bare {@code hyperlink:column} reference (or has no link), as {@code
    * VSTextModel.isValidLink} does; a Gauge keeps every path.
    */
   static List<Map<String, Object>> outputInheritedLinks(VSAssemblyInfo info) {
      if(info instanceof TextVSAssemblyInfo text) {
         return drillPathLinks(text.getXDrillInfo(), AssemblyHyperlinkService::isRenderedTextLink);
      }

      if(info instanceof RangeOutputVSAssemblyInfo range) {
         return drillPathLinks(range.getXDrillInfo(), null);
      }

      return null;
   }

   private static boolean isRenderedTextLink(DrillPath path) {
      if(path.getLinkType() != DrillPath.WEB_LINK) {
         return true;
      }

      String link = path.getLink();
      return link != null && !link.matches("^hyperlink:\\w+$");
   }

   /**
    * The drill paths of the chart field {@code colName}, found the way {@code
    * GraphUtil.getDrillLinks} finds a field's drill info: the data set column of that header, then
    * the drill info the base table keeps for that column. Drill info is column metadata, so the
    * first data row stands for the whole column. {@code null} when the data is not a viewsheet
    * data set or the field is not one of its columns.
    */
   static List<Map<String, Object>> chartInheritedLinks(DataSet data, String colName) {
      DataSet root = data;

      while(root instanceof DataSetFilter filter && filter.getRootDataSet() != root) {
         root = filter.getRootDataSet();
      }

      if(root instanceof BoxDataSet box) {
         root = box.getDataSet();
      }

      if(!(root instanceof VSDataSet vsData)) {
         return null;
      }

      int col = vsData.indexOfHeader(colName);

      for(int i = 0; col < 0 && i < vsData.getColCount(); i++) {
         if(colName.equalsIgnoreCase(vsData.getHeader(i))) {
            col = i;
         }
      }

      if(col < 0) {
         return null;
      }

      TableLens lens = vsData.getTable();

      if(lens == null || col >= lens.getColCount() || !lens.moreRows(lens.getHeaderRowCount())) {
         return new ArrayList<>();
      }

      return drillPathLinks(lens.getXDrillInfo(lens.getHeaderRowCount(), col), null);
   }

   /**
    * One shared conversion for every assembly type, so the shape reported for a table cell, a
    * chart field, a Text and a Gauge cannot drift apart.
    */
   private static List<Map<String, Object>> drillPathLinks(XDrillInfo info,
                                                           Predicate<DrillPath> keep)
   {
      List<Map<String, Object>> links = new ArrayList<>();

      if(info == null) {
         return links;
      }

      for(int i = 0; i < info.getDrillPathCount(); i++) {
         DrillPath path = info.getDrillPath(i);

         if(path == null || keep != null && !keep.test(path)) {
            continue;
         }

         Map<String, Object> link = new LinkedHashMap<>();
         link.put("source", "dataModel");
         link.put("name", path.getName());
         int type = path.getLinkType();
         link.put("linkType", type == DrillPath.WEB_LINK ? "web"
            : type == DrillPath.VIEWSHEET_LINK ? "viewsheet" : (Object) type);
         link.put("target", path.getLink());
         link.put("targetFrame", path.getTargetFrame());
         link.put("tooltip", path.getToolTip());
         List<Map<String, Object>> params = new ArrayList<>();
         Enumeration<String> names = path.getParameterNames();

         while(names != null && names.hasMoreElements()) {
            String name = names.nextElement();
            Map<String, Object> param = new LinkedHashMap<>();
            param.put("name", name);
            param.put("field", path.getParameterField(name));
            param.put("type", path.getParameterType(name));
            param.put("hardCoded", path.isParameterHardCoded(name));
            params.add(param);
         }

         link.put("parameters", params);
         links.add(link);
      }

      return links;
   }

   /**
    * A row link: {@code BaseTableService.getRowHyperlinks} sends it for every data row, except
    * on a Form table, where it is never sent.
    */
   static CellLinkScope rowLinkScope(boolean form) {
      String stored = "a table holding a row link has no cell links (writing one removed every " +
         "cell link in the table, header cells and other columns included)";

      if(form) {
         return new CellLinkScope(
            "the table's row hyperlink (Apply to Row), which no cell fires: this is a Form " +
            "table, and the Viewer does not fire a row hyperlink on one; " + stored, true);
      }

      return new CellLinkScope(
         "the table's row hyperlink (Apply to Row): every data cell of every row fires it; " +
         stored, true);
   }

   /**
    * The scope of the cell link at a rendered cell, matched the way the Viewer matches it
    * ({@code TableHyperlinkAttr.HyperlinkTableLens}): on a crosstab and a freehand table, every
    * cell whose path equals this one; on a plain table, every row of the right type in the
    * <b>first</b> column whose header equals the path's ({@code TableAttr.getColumns}), which on
    * a duplicate header is not the addressed column. {@code null} when the cell has no path.
    *
    * <p>{@code sharedByKind} is whether more than one rendered cell matches right now, counted
    * by that same rule, never assumed from the cell's kind: a kind that repeats in one crosstab
    * (a column header) can be a single cell in another (the measure title of a crosstab with no
    * column dimension, or a grand total).
    */
   static CellLinkScope cellLinkScope(TableLens lens, int row, int col) {
      TableDataDescriptor desc = lens == null ? null : lens.getDescriptor();
      TableDataPath path = desc == null ? null : desc.getCellDataPath(row, col);
      String[] names = path == null ? null : path.getPath();

      if(names == null || names.length == 0) {
         return null;
      }

      return switch(desc.getType()) {
         case TableDataDescriptor.CROSSTAB_TABLE -> crosstabScope(lens, path, row, col);
         case TableDataDescriptor.CALC_TABLE -> calcScope(lens, names[0]);
         default -> plainScope(lens, path, col);
      };
   }

   private static CellLinkScope plainScope(TableLens lens, TableDataPath path, int col) {
      String header = path.getPath()[0];
      boolean headerCell = path.getType() == TableDataPath.HEADER;
      String rows = headerCell ? "every header row"
         : path.getType() == TableDataPath.TRAILER ? "every summary (trailer) row"
         : "every data row";
      String stored = "a table's cell link is stored per column header, not per cell";
      int[] cols = TableAttr.getColumns(lens, header);
      int fires = cols == null || cols.length == 0 ? -1 : cols[0];

      if(fires == col) {
         if(matchingRows(lens, path, col) > 1) {
            return new CellLinkScope(
               rows + " of column " + col + " ('" + header + "'), not just this row: " + stored +
               ", so every row of the column fires the same link", true);
         }

         return new CellLinkScope(
            "this " + (headerCell ? "header " : "") + "cell only (column " + col + ", '" +
            header + "'), the only such row right now" + (headerCell ? "" : "; " + stored +
            ", so " + rows + " the column gets would fire it too"), false);
      }

      return new CellLinkScope(
         "no cell of column " + col + ": " + stored + ", and the Viewer fires a link stored " +
         "under '" + header + "' on " + (fires < 0 ? "no column at all" : rows + " of column " +
         fires + ", the first column with that header") + ". Rename one of the duplicate " +
         "headers to link this column", true);
   }

   /**
    * How many rows of column {@code col} the Viewer fires a plain-table link stored under
    * {@code path} on, counting up to 2: whether it is shared is all that matters, and stopping
    * there keeps a large table from being loaded in full. A header or data path finds its second
    * row at once; only a trailer path, at the end of the table, reads to the end.
    */
   private static int matchingRows(TableLens lens, TableDataPath path, int col) {
      TableDataDescriptor desc = lens.getDescriptor();
      int matches = 0;

      for(int r = 0; matches < 2 && lens.moreRows(r); r++) {
         if(path.getType() == TableDataPath.HEADER && r >= lens.getHeaderRowCount()) {
            break;
         }

         matches += desc.isCellDataPathType(r, col, path) ? 1 : 0;
      }

      return matches;
   }

   /**
    * Whether another rendered cell has this crosstab cell's path (the Viewer's match). Only this
    * cell's row and column need scanning: a crosstab path fixes the row and column group depth
    * (and the measure), so if a cell (r2, c2) elsewhere matched, so would (row, c2) on this row,
    * and a header cell's path fixes its header row or column outright.
    */
   private static boolean sharesCrosstabPath(TableLens lens, TableDataPath path, int row,
                                             int col)
   {
      TableDataDescriptor desc = lens.getDescriptor();

      for(int c = 0; c < lens.getColCount(); c++) {
         if(c != col && path.equals(desc.getCellDataPath(row, c))) {
            return true;
         }
      }

      for(int r = 0; lens.moreRows(r); r++) {
         if(r != row && path.equals(desc.getCellDataPath(r, col))) {
            return true;
         }
      }

      return false;
   }

   private static CellLinkScope crosstabScope(TableLens lens, TableDataPath path, int row,
                                              int col)
   {
      String[] names = path.getPath();
      String last = names[names.length - 1];
      boolean colHeader = row < lens.getHeaderRowCount();
      boolean header = colHeader || col < lens.getHeaderColCount();

      if(path.getType() == TableDataPath.HEADER && last.startsWith("Cell [")) {
         return new CellLinkScope("this cell only (a corner or empty header cell, which is " +
                                  "stored by its position)", false);
      }

      if(!sharesCrosstabPath(lens, path, row, col)) {
         return new CellLinkScope(
            "this cell only, the only rendered cell of its kind right now; a crosstab's cell " +
            "link is stored per kind of cell (its fields, group level and measure -- never its " +
            "values), so a cell of the same kind added later would fire it too", false);
      }

      String kind = switch(path.getType()) {
         case TableDataPath.HEADER ->
            "every label cell of measure '" + last + "', not just this one -- the label " +
            "repeats once per column group (once per row group when measures are stacked in " +
            "rows), and every repeat fires it";
         case TableDataPath.GROUP_HEADER -> colHeader
            ? "every column-header cell of this column dimension at this level -- each of its " +
              "values, across every column -- not just this one"
            : "every row-header cell of this row dimension at this level -- each of its " +
              "values, on every row -- not just this one";
         case TableDataPath.SUMMARY -> header
            ? "every subtotal ('Total') label cell of this group level, not just this one"
            : "every aggregate cell of measure '" + last + "' at this same row- and " +
              "column-group level: every row of that kind (for a subtotal cell, every " +
              "subtotal row of that level) and, when the crosstab has column headers, every " +
              "column group of that measure -- not just this cell or this column";
         case TableDataPath.GRAND_TOTAL -> header
            ? "the grand-total label cell(s) of this grand-total row or column"
            : "every grand-total cell of measure '" + last + "' along this grand-total row " +
              "or column, not just this one";
         default -> "every cell of this cell's kind (" + path + "), not just this one";
      };

      return new CellLinkScope(kind + ": a crosstab's cell link is stored per kind of cell " +
         "(its fields, group level and measure -- never its values), not per cell", true);
   }

   /** A freehand cell's path is its layout cell, {@code "Cell [r,c]"}; count its copies. */
   private static CellLinkScope calcScope(TableLens lens, String cellPath) {
      RuntimeCalcTableLens runtime =
         (RuntimeCalcTableLens) Util.getNestedTable(lens, RuntimeCalcTableLens.class);
      String layoutCell = cellPath.substring(Math.max(0, cellPath.indexOf('[')));
      String stored = "a freehand table's cell link is stored per layout cell, so every " +
         "rendered copy of it fires the same link";
      int copies = -1;

      try {
         String[] rc = cellPath.substring(cellPath.indexOf('[') + 1, cellPath.indexOf(']'))
            .split(",");
         int layoutRow = Integer.parseInt(rc[0].trim());
         int layoutCol = Integer.parseInt(rc[1].trim());
         int rows = 0;
         int cols = 0;

         for(int r = 0; runtime != null && runtime.moreRows(r); r++) {
            rows += runtime.getRow(r) == layoutRow ? 1 : 0;
         }

         for(int c = 0; runtime != null && c < runtime.getColCount(); c++) {
            cols += runtime.getCol(c) == layoutCol ? 1 : 0;
         }

         copies = runtime == null ? -1 : rows * cols;
      }
      catch(RuntimeException ignore) {
         // not a "Cell [r,c]" path: the number of copies stays unknown
      }

      if(copies == 1) {
         return new CellLinkScope(
            "this cell only, layout cell " + layoutCell + ", which renders once right now (" +
            stored + ", should a group it sits in expand)", false);
      }

      return new CellLinkScope(
         "every rendered copy of layout cell " + layoutCell +
         (copies > 1 ? " -- " + copies + " cells right now, since a group it sits in expands" : "") +
         " -- not just one of them: " + stored, true);
   }

   private static List<Map<String, Object>> describeParamList(
      List<InputParameterDialogModel> paramList)
   {
      List<Map<String, Object>> out = new ArrayList<>();

      for(InputParameterDialogModel param : paramList) {
         Map<String, Object> entry = new LinkedHashMap<>();
         entry.put("name", param.getName());
         entry.put("valueSource", param.getValueSource());
         entry.put("value", param.getValue());
         entry.put("type", param.getType());
         out.add(entry);
      }

      return out;
   }

   /** An unrecognized constant reads back as itself rather than as a guessed token. */
   private static String tokenOf(int value) {
      for(Map.Entry<String, Integer> entry : LINK_TYPES.entrySet()) {
         if(entry.getValue() == value) {
            return entry.getKey();
         }
      }

      return "unknown(" + value + ")";
   }

   private static String str(Map<String, Object> link, String key) {
      Object value = link == null ? null : link.get(key);
      String text = value == null ? "" : String.valueOf(value).trim();
      return text.isEmpty() ? null : text;
   }

   private final ViewsheetSessionService sessions;
   private final HyperlinkDialogService hyperlinkService;
}
