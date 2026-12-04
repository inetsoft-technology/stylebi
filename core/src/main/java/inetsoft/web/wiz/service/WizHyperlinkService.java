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

package inetsoft.web.wiz.service;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.Hyperlink;
import inetsoft.report.TableDataPath;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.VSTableLens;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.internal.table.TableHyperlinkAttr;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.Tool;
import inetsoft.web.wiz.WizUtil;
import inetsoft.web.wiz.dispatch.CapturingCommandDispatcher;
import inetsoft.web.wiz.dispatch.CommandErrorException;
import inetsoft.web.wiz.model.HyperlinkRequest;
import inetsoft.web.wiz.viewsheet.AssemblyHyperlinkService;
import org.springframework.stereotype.Service;

import java.security.Principal;
import java.util.*;

/**
 * Hyperlinks on a wiz chat visualization, addressed by runtime id.
 *
 * <p>The Composer agent API exposes the same operations behind a pairing session token; a wiz chat
 * has no pairing, so these entry points resolve the runtime the way the other
 * {@code /api/wiz/viewsheet/*} writes do (restore-aware, owner-checked) and hand it to
 * {@link AssemblyHyperlinkService}, so validation and behavior stay identical to the Composer's.
 *
 * <p>A chat caller names the spot by field, not by Composer cell coordinates; {@link #region}
 * translates it against the assembly's type and, for a table or crosstab, its rendered lens.
 */
@Service
public class WizHyperlinkService {
   public WizHyperlinkService(ViewsheetService viewsheetService, WizVsService wizVsService,
                              AssemblyHyperlinkService hyperlinks, AssetRepository engine)
   {
      this.viewsheetService = viewsheetService;
      this.wizVsService = wizVsService;
      this.hyperlinks = hyperlinks;
      this.engine = engine;
   }

   /**
    * Sets (or, with {@code linkType: "none"}, clears) a link and returns the read-back. The write
    * is persisted to the durable asset named by {@code viewsheetIdentifier}, as the highlight
    * write is, so a save or reopen sees it.
    */
   public Map<String, Object> setHyperlink(HyperlinkRequest request, Principal user)
      throws Exception
   {
      if(request.getLink() == null || request.getLink().isEmpty()) {
         throw new IllegalArgumentException("link is required");
      }

      RuntimeViewsheet rvs = open(request, user);
      boolean restored = !Objects.equals(request.getRuntimeId(), rvs.getID());
      Viewsheet vs = wizVsService.getValidatedViewsheet(rvs);
      VSAssembly assembly = wizVsService.resolveTargetAssembly(vs, request.getAssemblyName());
      String assemblyName = assembly.getName();
      AssemblyHyperlinkService.Region region = region(rvs, assembly, request);
      LinkSnapshot before = LinkSnapshot.of(assembly);
      List<String> warnings;
      Map<String, Object> out = new LinkedHashMap<>();

      try {
         warnings = CapturingCommandDispatcher.withCapturingDispatcher(user, dispatcher -> {
            List<String> list = new ArrayList<>(hyperlinks.setOnRuntime(
               rvs, rvs.getID(), dispatcher, user, assemblyName, region, request.getLink(),
               request.getLinkUri() == null ? "" : request.getLinkUri()));
            list.addAll(dispatcher.getWarnings());
            return list;
         });

         out.put("runtimeId", rvs.getID());
         out.put("restored", restored);
         out.put("assemblyName", assemblyName);
         out.put("visualizationType", typeName(assembly));
         out.put("hyperlink", hyperlinks.readOnRuntime(rvs, user, assemblyName, region));

         // Persist to the DURABLE asset the viewer reopens and save_viewsheet rebuilds from,
         // exactly as applyHighlight does: a wiz chart runs on a temporary runtime, so a write left
         // only there is gone on reopen.
         if(!Tool.isEmptyString(request.getViewsheetIdentifier())) {
            out.put("viewsheetIdentifier",
                    wizVsService.persistViewsheet(vs, request.getViewsheetIdentifier(), user));
         }
      }
      catch(Exception e) {
         // A refused or failed write (script check, persist failure) must not leave the link in
         // the live runtime: the caller was told it failed, and a later save would keep it.
         before.restore(assembly);

         if(e instanceof CommandErrorException) {
            // The Composer service reported a refusal as a dispatched ERROR; surfaced as a 400
            // with its own message instead of an opaque 500.
            throw new IllegalArgumentException(e.getMessage(), e);
         }

         throw e;
      }

      if(!warnings.isEmpty()) {
         out.put("warnings", warnings);
      }

      return out;
   }

   public Map<String, Object> readHyperlink(HyperlinkRequest request, Principal user)
      throws Exception
   {
      RuntimeViewsheet rvs = open(request, user);
      Viewsheet vs = wizVsService.getValidatedViewsheet(rvs);
      VSAssembly assembly = wizVsService.resolveTargetAssembly(vs, request.getAssemblyName());
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("runtimeId", rvs.getID());
      out.put("restored", !Objects.equals(request.getRuntimeId(), rvs.getID()));
      out.put("assemblyName", assembly.getName());
      out.put("visualizationType", typeName(assembly));
      out.put("hyperlink", hyperlinks.readOnRuntime(
         rvs, user, assembly.getName(), region(rvs, assembly, request)));
      return out;
   }

   /**
    * The viewsheet targets the caller can read, or with {@code describe} one target's parameters
    * and bookmarks. Needs no runtime: it only reads the caller's repository view.
    */
   public Map<String, Object> listTargets(String folder, String query, Integer limit,
                                          String describe, Principal user)
      throws Exception
   {
      if(limit != null && (limit < 1 || limit > 200)) {
         throw new IllegalArgumentException("limit must be between 1 and 200, got " + limit);
      }

      if(!Tool.isEmptyString(describe)) {
         if(!Tool.isEmptyString(folder) || !Tool.isEmptyString(query) || limit != null) {
            throw new IllegalArgumentException(
               "describe returns one target's parameters and bookmarks; folder, query and limit " +
               "apply to a listing only. Send describe alone.");
         }

         return hyperlinks.describeTarget(engine, user, describe, null);
      }

      return hyperlinks.listLinkTargets(engine, user, folder, query, limit);
   }

   private RuntimeViewsheet open(HyperlinkRequest request, Principal user) throws Exception {
      if(Tool.isEmptyString(request.getRuntimeId())) {
         throw new IllegalArgumentException("runtimeId is required");
      }

      return WizUtil.getViewsheetOrRestore(
         viewsheetService, request.getRuntimeId(), request.getViewsheetIdentifier(), user);
   }

   /**
    * Translates the caller's {@code field}/{@code target}/{@code header} into the region the
    * hyperlink dialog addresses. Every combination that does not fit the assembly's type is
    * refused by name rather than dropped, so a link never lands somewhere the caller did not mean.
    */
   static AssemblyHyperlinkService.Region region(RuntimeViewsheet rvs, VSAssembly assembly,
                                                 HyperlinkRequest request) throws Exception
   {
      String field = Tool.isEmptyString(request.getField()) ? null : request.getField().trim();
      String target = Tool.isEmptyString(request.getTarget())
         ? null : request.getTarget().trim();
      String name = assembly.getName();

      if(target != null && !TARGETS.contains(target)) {
         throw new IllegalArgumentException(
            "target '" + target + "' is not one of " + TARGETS + ".");
      }

      if(assembly instanceof ChartVSAssembly) {
         if(request.isHeader()) {
            throw new IllegalArgumentException(
               "header applies to a table's column header; '" + name + "' is a chart. Use " +
               "target 'axis' for a field's axis labels.");
         }

         String t = target == null ? "field" : target;

         switch(t) {
         case "title":
         case "emptyPlot":
            if(field != null) {
               throw new IllegalArgumentException(
                  "target '" + t + "' is the chart's own " + ("title".equals(t) ? "title" :
                  "empty plot area") + " and takes no field; drop field '" + field + "'.");
            }

            return new AssemblyHyperlinkService.Region(
               0, null, null, false, false, "title".equals(t), "emptyPlot".equals(t));
         case "whole":
            throw new IllegalArgumentException(
               "A chart has no single whole-chart link; name the bound field whose data points " +
               "(target 'field') or axis labels (target 'axis') carry it, or use target 'title' " +
               "or 'emptyPlot'.");
         default:
            if(field == null) {
               throw new IllegalArgumentException(
                  "field is required for target '" + t + "' on chart '" + name + "': name the " +
                  "bound field (get_current_chart_state lists them).");
            }

            return new AssemblyHyperlinkService.Region(
               0, null, field, "axis".equals(t), false, false, false);
         }
      }

      if(assembly instanceof TableDataVSAssembly) {
         if(target != null && !"field".equals(target)) {
            throw new IllegalArgumentException(
               "target '" + target + "' applies to charts only; '" + name + "' is a " +
               typeName(assembly) + ". Name the column with field (and header for its header).");
         }

         if(field == null) {
            throw new IllegalArgumentException(
               "field is required on " + typeName(assembly) + " '" + name + "': a table link " +
               "is set per column (a crosstab's per measure or dimension).");
         }

         if(assembly instanceof CrosstabVSAssembly) {
            if(request.isHeader()) {
               throw new IllegalArgumentException(
                  "header applies to a plain table's column header; on crosstab '" + name +
                  "' name the measure (its data cells) or the dimension (its header cells).");
            }

            VSTableLens lens = lens(rvs, assembly);

            if(!lens.moreRows(lens.getHeaderRowCount())) {
               throw new IllegalArgumentException(
                  "Crosstab '" + name + "' has no data rows, so no cell of '" + field +
                  "' can be addressed.");
            }

            int[] cell = findCrosstabCell(lens, field);

            if(cell == null) {
               throw new IllegalArgumentException(
                  "'" + field + "' is neither a measure nor a dimension shown by crosstab '" +
                  name + "'. Name a measure by its aggregate (e.g. \"Sum(Sales)\") or its " +
                  "base column, or a dimension as bound.");
            }

            return new AssemblyHyperlinkService.Region(
               cell[0], cell[1], null, false, false, false, false);
         }

         if(assembly instanceof TableVSAssembly) {
            VSTableLens lens = lens(rvs, assembly);
            int[] cell = WizVsService.findHighlightCell(lens, field, false);

            if(request.isHeader()) {
               // The header sits above the column's first data cell; with no data rows the
               // header text itself is resolved by the hyperlink service.
               return cell == null
                  ? new AssemblyHyperlinkService.Region(0, null, field, false, false, false, false)
                  : new AssemblyHyperlinkService.Region(0, cell[1], null, false, false, false,
                                                        false);
            }

            if(cell == null) {
               throw new IllegalArgumentException(
                  "No data cell of column '" + field + "' on table '" + name + "' (the column " +
                  "is not shown, or the table has no rows). Use header:true for its header.");
            }

            return new AssemblyHyperlinkService.Region(
               cell[0], cell[1], null, false, false, false, false);
         }

         throw new IllegalArgumentException(
            typeName(assembly) + " '" + name + "' is addressed by layout cell, which this " +
            "endpoint does not take; set its link in the Composer.");
      }

      // An output (text, image, gauge) carries one link for the whole assembly; any other type
      // carries none, and is refused here rather than told it takes a whole-object link.
      if(!(assembly instanceof TextVSAssembly || assembly instanceof ImageVSAssembly ||
           assembly instanceof GaugeVSAssembly))
      {
         throw new IllegalArgumentException(
            "'" + name + "' is a " + typeName(assembly) + ", which cannot carry a hyperlink. Set " +
            "the link on a chart, table, crosstab, text, image or gauge instead.");
      }

      if(field != null || request.isHeader() || (target != null && !"whole".equals(target))) {
         throw new IllegalArgumentException(
            "'" + name + "' is a " + typeName(assembly) + ", which carries one link for the " +
            "whole object: pass no field, header or target.");
      }

      return AssemblyHyperlinkService.Region.whole();
   }

   /**
    * A representative cell of {@code field} on a crosstab: a summary cell of a measure, else a
    * group-header cell of a dimension. A crosstab stores its links per cell kind (its
    * TableDataPath), so any cell of that kind addresses every one of them.
    */
   static int[] findCrosstabCell(VSTableLens lens, String field) {
      int[] measure = WizVsService.findHighlightCell(lens, field, true);

      if(measure != null) {
         return measure;
      }

      int rows = 0;

      for(int r = 0; lens.moreRows(r) && r < MAX_SCAN_ROWS; r++) {
         rows = r + 1;
      }

      for(int r = 0; r < rows; r++) {
         for(int c = 0; c < lens.getColCount(); c++) {
            TableDataPath path = lens.getTableDataPath(r, c);

            if(path == null || path.getType() != TableDataPath.GROUP_HEADER) {
               continue;
            }

            String[] parts = path.getPath();

            if(parts != null && parts.length > 0 && field.equals(parts[parts.length - 1])) {
               return new int[]{ r, c };
            }
         }
      }

      return null;
   }

   /**
    * The hyperlink state of one assembly, taken before a write so a failed write can be undone.
    * Restored field by field: {@code setVSAssemblyInfo} cannot be used, because a chart's
    * {@code copyInfo} compares its binding with {@code equalsContent}, which ignores the links on
    * the binding refs, and would keep the new link.
    */
   static final class LinkSnapshot {
      private Hyperlink outputLink;
      private VSChartInfo chartInfo;
      private Hyperlink titleLink;
      private Hyperlink emptyPlotLink;
      private TableHyperlinkAttr tableAttr;
      private Hyperlink rowLink;

      static LinkSnapshot of(VSAssembly assembly) {
         LinkSnapshot snap = new LinkSnapshot();
         VSAssemblyInfo info = assembly.getVSAssemblyInfo();
         snap.outputLink = copy(info.getHyperlinkValue());

         if(info instanceof ChartVSAssemblyInfo cinfo) {
            snap.chartInfo = cinfo.getVSChartInfo() == null ? null : cinfo.getVSChartInfo().clone();
            snap.titleLink = copy(cinfo.getTitleLinkValue());
            snap.emptyPlotLink = copy(cinfo.getEmptyPlotLinkValue());
         }
         else if(info instanceof TableDataVSAssemblyInfo tinfo) {
            snap.tableAttr = tinfo.getHyperlinkAttr() == null ? null : tinfo.getHyperlinkAttr().clone();
            snap.rowLink = copy(tinfo.getRowHyperlink());
         }

         return snap;
      }

      void restore(VSAssembly assembly) {
         VSAssemblyInfo info = assembly.getVSAssemblyInfo();
         info.setHyperlinkValue(outputLink);

         if(info instanceof ChartVSAssemblyInfo cinfo) {
            cinfo.setVSChartInfo(chartInfo);
            cinfo.setTitleLinkValue(titleLink);
            cinfo.setEmptyPlotLinkValue(emptyPlotLink);
         }
         else if(info instanceof TableDataVSAssemblyInfo tinfo) {
            tinfo.setHyperlinkAttr(tableAttr);
            tinfo.setRowHyperlink(rowLink);
         }
      }

      private static Hyperlink copy(Hyperlink link) {
         return link == null ? null : (Hyperlink) link.clone();
      }
   }

   private static VSTableLens lens(RuntimeViewsheet rvs, VSAssembly assembly) throws Exception {
      ViewsheetSandbox box = rvs.getViewsheetSandbox()
         .orElseThrow(() -> new IllegalStateException("ViewsheetSandbox is empty"));
      VSTableLens lens = box.getVSTableLens(assembly.getAbsoluteName(), false);

      if(lens == null) {
         throw new IllegalArgumentException(
            "'" + assembly.getName() + "' produced no table to address; its data did not load.");
      }

      return lens;
   }

   private static String typeName(VSAssembly assembly) {
      return assembly.getClass().getSimpleName().replaceFirst("VSAssembly$", "");
   }

   private static final List<String> TARGETS = List.of("field", "axis", "title", "emptyPlot", "whole");
   private static final int MAX_SCAN_ROWS = 1000;

   private final ViewsheetService viewsheetService;
   private final WizVsService wizVsService;
   private final AssemblyHyperlinkService hyperlinks;
   private final AssetRepository engine;
}
