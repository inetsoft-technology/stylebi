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
package inetsoft.web.wiz.script;

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.VSTableLens;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.internal.ParameterTool;
import inetsoft.uql.VariableTable;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.Worksheet;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.CurrentSelectionVSAssembly;
import inetsoft.uql.viewsheet.FileFormatInfo;
import inetsoft.uql.viewsheet.GroupContainerVSAssembly;
import inetsoft.uql.viewsheet.SelectionListVSAssembly;
import inetsoft.uql.viewsheet.SelectionTreeVSAssembly;
import inetsoft.uql.viewsheet.SubmitVSAssembly;
import inetsoft.uql.viewsheet.TextVSAssembly;
import inetsoft.uql.viewsheet.VSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.GraphTypes;
import inetsoft.uql.viewsheet.graph.RelationChartInfo;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import inetsoft.uql.viewsheet.internal.SelectionListVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.SelectionVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.TitledVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.util.Tool;
import inetsoft.web.service.BinaryTransferService;
import inetsoft.web.viewsheet.controller.AssemblyImageService;
import inetsoft.web.viewsheet.service.ExportResponse;
import inetsoft.web.viewsheet.service.VSExportService;
import inetsoft.web.wiz.dispatch.ConsoleMessageCapture;
import inetsoft.web.wiz.pairing.PairingException;
import inetsoft.web.wiz.service.RenderNotReadyException;
import inetsoft.web.wiz.service.RenderWaitSupport;
import inetsoft.web.wiz.service.WizVsService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.security.Principal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Renders a viewsheet assembly — or the whole viewsheet — to a PNG snapshot the agent can
 * actually look at.
 *
 * <p>For assembly types {@link AssemblyImageService#downloadAssemblyImage} supports directly
 * (charts, gauges, thermometers, cylinders, sliding scales, images, shapes),
 * reuses that mechanism — the same lightweight, already-open-runtime render path the browser
 * itself uses for every on-screen assembly tile (via {@code GetImageController}) and that
 * {@code WizVisualizationService} already uses for the chart wizard's live preview/thumbnail.</p>
 *
 * <p>Group containers are also rendered by that path, but it paints only the container's own
 * background and border, never its member assemblies (the browser draws members as separate
 * tiles), so the result is a full-size image with nothing in it and the 1x1 placeholder check
 * below can't catch it. They are therefore routed to the whole-viewsheet fallback up front, with
 * a note saying so (Bug #80498).</p>
 *
 * <p>For types that path doesn't support (tables/crosstabs), falls back to rendering the whole
 * viewsheet instead of trying to crop the single assembly out of a full-page export. An earlier
 * version cropped to {@code assembly.getPixelOffset()}/{@code getPixelSize()} (mirroring
 * {@code WizVisualizationService.renderFallbackThumbnail}), but live testing found that those
 * values aren't guaranteed to agree with the exporter's own canvas-sizing/draw coordinates — the
 * exporter's {@code Viewsheet.getPreferredBounds()} can prefer a stale {@code layoutPosition}/
 * {@code layoutSize} left over from a Print Layout or device layout when sizing the canvas, while
 * the paint step always uses the raw pixel box, so the two can silently disagree and produce a
 * crop of the wrong region. Whole-viewsheet rendering doesn't compute any position of its own —
 * it's just what the exporter actually painted — so it has no equivalent failure mode. (The same
 * crop math is used by {@code WizVisualizationService.renderFallbackThumbnail}, which likely has
 * the same latent bug; out of scope to fix here.)</p>
 */
@Service
public class ScriptImageService {

   // Matches WizVisualizationService.DEFAULT_RENDER_WIDTH/HEIGHT — legible legends/axis labels
   // at a reasonable base64 token cost (~40-110K chars for an 800x600 PNG).
   private static final int DEFAULT_WIDTH = 800;
   private static final int DEFAULT_HEIGHT = 600;

   // Tighter than AssemblyImageService's browser-facing callers ever need — this response goes
   // into an LLM's context budget, not a monitor.
   private static final int MAX_DIMENSION = 1600;

   // Mirrors WizVisualizationService.RENDER_MAX_ATTEMPTS/RENDER_RETRY_SLEEP_MS exactly.
   private static final int RENDER_MAX_ATTEMPTS = 4;
   private static final long RENDER_RETRY_SLEEP_MS = 500;

   // a style attribute inside a tag: whitespace before the name, so data-style does not match,
   // and a tag opener before it, so a literal "style=" in a text node does not match
   private static final Pattern INLINE_STYLE =
      Pattern.compile("<[a-zA-Z][^<>]*\\sstyle\\s*=", Pattern.CASE_INSENSITIVE);

   // keeps the note short on a dashboard with many styled Text assemblies
   private static final int MAX_NAMED_TEXTS = 5;

   @Autowired
   public ScriptImageService(AssemblyImageService assemblyImageService,
                             BinaryTransferService binaryTransferService,
                             VSExportService vsExportService)
   {
      this.assemblyImageService = assemblyImageService;
      this.binaryTransferService = binaryTransferService;
      this.vsExportService = vsExportService;
   }

   /**
    * @param note non-null only when the requested assembly couldn't be rendered directly and this
    *        is a whole-viewsheet image instead — the caller should surface this to the user so
    *        they understand why the image shows more than just the assembly they asked for.
    */
   public record ChartImage(byte[] pngBytes, boolean isPng, int width, int height, String note,
                            int naturalWidth, int naturalHeight, double scale)
   {
      /** An image returned at its natural size (scale 1). */
      public ChartImage(byte[] pngBytes, boolean isPng, int width, int height, String note) {
         this(pngBytes, isPng, width, height, note, width, height, 1.0);
      }
   }

   /**
    * @throws RenderNotReadyException if the graph hasn't finished computing after
    *         {@value #RENDER_MAX_ATTEMPTS} retries — caller should map this to a retryable HTTP
    *         status, not treat it as a hard failure.
    * @throws PairingException if {@code assemblyName} doesn't exist or can't be rendered at all.
    */
   public ChartImage getAssemblyImage(RuntimeViewsheet rvs, String assemblyName,
                                      Integer width, Integer height, Principal principal)
      throws Exception
   {
      return getAssemblyImage(rvs, assemblyName, width, height, principal, false);
   }

   /**
    * @param svg render the assembly as SVG where StyleBI can (charts and gauges). The result's
    *        {@link ChartImage#isPng()} reports what the bytes really are: it is still true when
    *        the render fell back to a raster image, so a caller must not label the bytes SVG on
    *        the strength of having asked for it.
    */
   public ChartImage getAssemblyImage(RuntimeViewsheet rvs, String assemblyName,
                                      Integer width, Integer height, Principal principal,
                                      boolean svg)
      throws Exception
   {
      // the render re-runs assembly scripts, up to RENDER_MAX_ATTEMPTS times; a failure is
      // recorded into the Console buffer only under a scope (Bug #82316)
      return ConsoleMessageCapture.scope(rvs.getID(), () ->
         renderAssemblyImage(rvs, assemblyName, width, height, principal, svg));
   }

   private ChartImage renderAssemblyImage(RuntimeViewsheet rvs, String assemblyName,
                                          Integer width, Integer height, Principal principal,
                                          boolean svg)
      throws Exception
   {
      Viewsheet vs = rvs.getViewsheet();

      if(vs == null) {
         throw new PairingException("Viewsheet not found in runtime");
      }

      Assembly assembly = vs.getAssembly(assemblyName);

      if(assembly == null) {
         throw new PairingException("No such assembly \"" + assemblyName + "\"");
      }

      // The single-assembly render of a group container draws only the container's own
      // background/border, not its members, so it is a full-size image that looks blank. The
      // placeholder check further down only catches 1x1 images, so route it to the
      // whole-viewsheet render explicitly, and say so (Bug #80498).
      if(assembly instanceof GroupContainerVSAssembly) {
         return wholeViewsheetFallback(rvs, width, height, principal,
            "\"" + assemblyName + "\" is a group container; a single-assembly render draws " +
            "only its own background, not its members -- showing the whole viewsheet instead.");
      }

      // A chart with no source table has nothing bound to it at all - every field on a chart
      // comes from one source, so no source means no shelf can hold anything - and so it never
      // produces a graph. Without this, the loop below sleeps through all RENDER_MAX_ATTEMPTS
      // attempts and then raises RenderNotReadyException, telling the caller to retry something
      // that cannot become ready. Rendering right after each binding step is how a caller checks
      // its work, so a freshly added chart is the state it meets most often.
      //
      // Scoped to charts because only a chart can produce the condition this guards: the
      // retryAfter that drives the loop is set in exactly one place, inside
      // AssemblyImageService.processGetAssemblyImage's `assembly instanceof ChartVSAssembly`
      // branch (an incomplete VGraphPair). Every other DataVSAssembly - table, crosstab, calc
      // table - comes back with retryAfter <= 0 on the first attempt and, when the lightweight
      // path does not support it, falls back to the whole-viewsheet render below, which succeeds
      // whether or not a source is bound. Refusing those would take away a working image without
      // preventing any retry loop.
      //
      // The test is the bound source rather than the field lists on purpose: the shelves a chart
      // reads depend on its type, and a relation chart's source/target or a candlestick's
      // open/high/low/close are not reachable through getRTFields, so an empty field list is not
      // evidence of an unbound chart while an absent source is.
      if(assembly instanceof ChartVSAssembly chart) {
         String source = chart.getTableName();

         if(source == null || source.isBlank()) {
            throw new PairingException(
               "\"" + assemblyName + "\" has no source bound to it, so there is no graph to " +
               "render and no wait will produce one. Point it at a table first — " +
               "set_chart_source, or the 'table' argument of the shelf and aesthetic writes — " +
               "and render it after that.");
         }

         // A relation chart (tree/network/circular) also needs 'source' and 'target' — the two
         // shelves that identify each node/edge — bound before it can produce a graph at all.
         // RelationChartInfo.getSourceField()/getTargetField() are plain nullable fields with no
         // validation of their own (RelationVSChartInfo simply skips them, when null, in its own
         // getBindingRefs/getFields), so nothing upstream of this refuses the combination — it
         // falls into exactly the same "retryAfter=1 forever" trap the source-bound check above
         // exists to catch: AssemblyImageService's ChartVSAssembly branch cannot distinguish
         // "still computing" from "structurally can never complete" (bug 76647 / VCA-003).
         VSChartInfo chartInfo = chart.getVSChartInfo();

         if(chartInfo instanceof RelationChartInfo relationInfo &&
            GraphTypes.isRelation(chartInfo.getChartType()))
         {
            boolean missingSource = relationInfo.getSourceField() == null;
            boolean missingTarget = relationInfo.getTargetField() == null;

            if(missingSource || missingTarget) {
               String missing = missingSource && missingTarget ? "'source' and 'target'" :
                  missingSource ? "'source'" : "'target'";

               throw new PairingException(
                  "\"" + assemblyName + "\" is missing " + missing + " — a tree/network/circular " +
                  "chart needs both bound to identify each node/edge, so there is no graph to " +
                  "render and no wait will produce one. Bind " +
                  (missingSource && missingTarget ? "them" : "it") +
                  " with set_chart_single_shelf, then render it after that.");
            }
         }
      }

      int w = clamp(width != null && width > 0 ? width : DEFAULT_WIDTH);
      int h = clamp(height != null && height > 0 ? height : DEFAULT_HEIGHT);
      String aid = Tool.byteEncode(assemblyName);

      AssemblyImageService.ImageRenderResult result = null;

      for(int attempt = 0; attempt < RENDER_MAX_ATTEMPTS; attempt++) {
         result = assemblyImageService.processGetAssemblyImage(
            rvs, aid, w, h, w, h, null, 0, 0, 0, principal, svg, true);

         if(result == null || result.getRetryAfter() <= 0 || result.isTerminal()) {
            break;
         }

         Thread.sleep(RENDER_RETRY_SLEEP_MS);
      }

      if(result != null && result.isTerminal()) {
         throw terminalRenderFailure(vs, assembly, assemblyName, result.getTerminalReason());
      }

      if(result != null && result.getRetryAfter() > 0) {
         throw new RenderNotReadyException(result.getRetryAfter());
      }

      if(result == null || result.getImageData() == null) {
         throw new PairingException("Failed to render \"" + assemblyName + "\"");
      }

      byte[] bytes = binaryTransferService.getData(result.getImageData());

      if(bytes == null || bytes.length == 0) {
         throw new PairingException("Failed to render \"" + assemblyName + "\"");
      }

      // A 1x1 image is StyleBI's placeholder for assembly types downloadAssemblyImage doesn't
      // support directly (tables/crosstabs) — fall back to rendering the whole viewsheet instead
      // of guessing a crop rectangle (see class doc for why cropping isn't reliable here).
      if(result.isPng()) {
         BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(bytes));

         if(decoded == null || decoded.getWidth() <= 1 || decoded.getHeight() <= 1) {
            return wholeViewsheetFallback(rvs, width, height, principal,
               "\"" + assemblyName + "\" can't be rendered on its own — " +
               "showing the whole viewsheet instead.");
         }
      }

      // This tile render is the same title-less path the live browser uses for its own on-screen
      // assembly tile (title.getInfo() is drawn separately as a sibling DOM element there) — so
      // unlike a whole-viewsheet render, a titled assembly's own title bar never appears in these
      // bytes no matter what titleVisible is set to. Note it rather than silently returning a
      // plausible-but-incomplete image (see class doc's tables/crosstabs fallback for the same
      // pattern).
      String note = null;

      if(assembly.getInfo() instanceof TitledVSAssemblyInfo titledInfo && titledInfo.isTitleVisible()) {
         note = "\"" + assemblyName + "\" has its own title bar, which this single-assembly " +
            "render does not include — call get_viewsheet_image without a target to see the " +
            "whole viewsheet, including this assembly's title.";
      }

      return new ChartImage(bytes, result.isPng(), result.getWidth(), result.getHeight(), note);
   }

   /**
    * Exports one table/crosstab/freehand table the way the table title-bar Export button does
    * ({@link AssemblyImageService#exportViewsheetTable}). The result carries its own mime, suffix
    * and file name: it is an xlsx workbook by default but StyleBI switches to CSV for large
    * tables, so a caller must label the bytes from the result, not from the format it asked for.
    *
    * @return the export, or {@code null} when the viewsheet has no sandbox to export from
    */
   public AssemblyImageService.SheetExportResult exportTable(RuntimeViewsheet rvs,
                                                              String assemblyName, String agent,
                                                              Principal principal)
      throws Exception
   {
      // The Viewer shares exportViewsheetTable, so the guard lives here, on the wiz route only: a
      // table whose live query failed is otherwise exported as the fabricated design-time sample
      // row the failure is swallowed into (bug #80075). The lens read here is the one the export
      // reads next (cached by the sandbox).
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

      if(box.isPresent()) {
         WizVsService.checkFailedQuery(box.get().getVSTableLens(assemblyName, false), false);
      }

      return ConsoleMessageCapture.scope(rvs.getID(), () ->
         assemblyImageService.exportViewsheetTable(rvs.getID(), assemblyName, agent, principal));
   }

   /** Whole-viewsheet render returned in place of a single assembly, with {@code note} leading. */
   private ChartImage wholeViewsheetFallback(RuntimeViewsheet rvs, Integer width, Integer height,
                                             Principal principal, String note)
      throws Exception
   {
      ChartImage whole = getViewsheetImage(rvs, width, height, principal);
      String fallbackNote = whole.note() != null ? note + " " + whole.note() : note;
      return new ChartImage(whole.pngBytes(), whole.isPng(), whole.width(), whole.height(),
         fallbackNote, whole.naturalWidth(), whole.naturalHeight(), whole.scale());
   }

   /**
    * The graph finished but can never be plotted, so waiting would loop forever (Bug #78662).
    * Names the missing table only when the base is a worksheet that lacks it; other sources
    * (logical model, query, embedded) get the generic wording.
    */
   private static PairingException terminalRenderFailure(Viewsheet vs, Assembly assembly,
                                                         String assemblyName, int reason)
   {
      String table = assembly instanceof ChartVSAssembly chart ? chart.getTableName() : null;
      // the chart's own viewsheet, not the top-level one: an embedded chart (dotted name) is
      // bound to its embedded viewsheet's base worksheet.
      Viewsheet owner = assembly instanceof VSAssembly va && va.getViewsheet() != null ?
         va.getViewsheet() : vs;
      AssetEntry base = owner.getBaseEntry();
      Worksheet ws = owner.getBaseWorksheet();

      // only an ASSET source names a worksheet table; a VS_ASSEMBLY source names a viewsheet
      // assembly, which is never in the worksheet even when the data is fine
      boolean worksheetTable = assembly instanceof ChartVSAssembly c && c.getSourceInfo() != null &&
         c.getSourceInfo().getType() == inetsoft.uql.asset.SourceInfo.ASSET;

      if(worksheetTable && table != null && !table.isBlank() && base != null &&
         base.isWorksheet() && ws != null && ws.getAssembly(table) == null)
      {
         return new PairingException(
            "\"" + assemblyName + "\" is bound to table '" + table + "', which no longer exists " +
            "in its base worksheet, so there is no graph to render and no wait will produce one. " +
            "Rebind it to an existing table (list_bindable_fields shows what is available) or " +
            "reload the viewsheet.");
      }

      boolean noFields = assembly instanceof ChartVSAssembly chart &&
         chart.getVSChartInfo().getBindingRefs(false).length == 0;

      if(noFields) {
         return new PairingException(
            "\"" + assemblyName + "\" has a source but no x/y/group fields bound to it, so there is " +
            "nothing to draw and no wait will produce a graph. Bind fields with " +
            "set_chart_shelf, then render it again.");
      }

      if(reason == AssemblyImageService.ImageRenderResult.TERMINAL_NO_DATA) {
         return new PairingException(
            "\"" + assemblyName + "\" has no data to draw: its binding produced zero rows or " +
            "marks (check filters and the bound fields). This is final, not a wait.");
      }

      return new PairingException(
         "\"" + assemblyName + "\" is bound but finished without producing a graph, so " +
         "waiting will not help. Check its source table and field bindings.");
   }

   /**
    * Renders the whole viewsheet — every visible assembly, composed as it actually looks — to a
    * single PNG. There's no lightweight single-call equivalent to
    * {@link AssemblyImageService#downloadAssemblyImage} for "the whole sheet" (that path is
    * inherently per-assembly), so this always uses the full export pipeline. Acceptable here since
    * this is an explicit, occasional request, not something called after every script edit.
    *
    * <p>A table/crosstab whose query hasn't run yet in this runtime makes the export itself pay
    * that cost synchronously, with no bound of its own — unlike a chart, which has
    * {@code getAssemblyImage}'s own retry-after loop to fall back on. {@link RenderWaitSupport}
    * gives this the same "not ready yet, retry after N seconds" contract instead of blocking the
    * request thread for however long the query takes. The export keeps running in the background
    * and {@link InFlightViewsheetExport} keeps its result, so a retry joins it or takes its PNG
    * instead of starting over (Bug #81364: every export re-runs the root onLoad).
    */
   public ChartImage getViewsheetImage(RuntimeViewsheet rvs, Integer width, Integer height,
                                       Principal principal)
      throws Exception
   {
      int w = clamp(width != null && width > 0 ? width : DEFAULT_WIDTH);
      int h = clamp(height != null && height > 0 ? height : DEFAULT_HEIGHT);

      // the export runs on another thread, so the console scope is opened inside the task
      byte[] pngBytes = InFlightViewsheetExport.await(rvs, principal,
         () -> ConsoleMessageCapture.scope(rvs.getID(), () -> exportViewsheetToPng(rvs, principal)),
         RENDER_MAX_ATTEMPTS * RENDER_RETRY_SLEEP_MS,
         (int) Math.max(1, (RENDER_MAX_ATTEMPTS * RENDER_RETRY_SLEEP_MS) / 1000));
      BufferedImage full = decodePng(pngBytes, "the viewsheet");
      BufferedImage scaled = scaleToFit(full, w, h);
      byte[] encoded = encodePng(scaled, "the viewsheet");
      Viewsheet vs = rvs.getViewsheet();
      VariableTable vars = rvs.getViewsheetSandbox().map(ViewsheetSandbox::getVariableTable)
         .orElse(null);
      String note = joinNotes(scaleNote(full, scaled),
                              joinNotes(joinNotes(dropdownSelectionListNote(vs),
                                                  submitAssemblyNote(vs)),
                                        htmlStyleTextNote(vs, vars)));

      return new ChartImage(encoded, true, scaled.getWidth(), scaled.getHeight(), note,
                            full.getWidth(), full.getHeight(), scale(full, scaled));
   }

   /** The factor the image was shrunk by to fit the requested box; 1 when it was not. */
   static double scale(BufferedImage full, BufferedImage scaled) {
      return full.getWidth() <= 0 ? 1.0 : (double) scaled.getWidth() / full.getWidth();
   }

   /**
    * Says so when the image was shrunk, since a shrunk whole-sheet image can no longer be read at
    * the size it was drawn (small text, thin lines) and nothing in the picture itself shows it.
    */
   static String scaleNote(BufferedImage full, BufferedImage scaled) {
      if(scaled.getWidth() >= full.getWidth() && scaled.getHeight() >= full.getHeight()) {
         return null;
      }

      return "The viewsheet is " + full.getWidth() + "x" + full.getHeight() + " px and was " +
         "scaled down by " + String.format(java.util.Locale.ROOT, "%.2f", scale(full, scaled)) +
         " to " + scaled.getWidth() + "x" + scaled.getHeight() + " to fit the requested size, so " +
         "small text may be unreadable. Pass width/height up to " + MAX_DIMENSION +
         " for a larger image.";
   }

   /**
    * {@code VSSelectionListHelper.write} — the code every export format (SVG/PNG/HTML/PDF) shares
    * for drawing a selection list — only calls {@code writeList()} (the method that draws the
    * rows/values) when {@code getShowType() == SelectionVSAssemblyInfo.LIST_SHOW_TYPE}. For
    * {@code DROPDOWN_SHOW_TYPE}, nothing substitutes: no export format draws any arrow, border, or
    * selected-value chrome, so the assembly comes out as a blank box in this image. That's a real
    * gap in the export pipeline, not something this render can paper over — Composer/Viewer render
    * dropdown mode correctly, so note the discrepancy rather than let a blank box pass as a
    * plausible result (see class doc's title-bar/tables-crosstabs fallback for the same pattern).
    *
    * <p>A selection <em>list</em> inside a Selection Container ({@code CurrentSelectionVSAssembly})
    * is excluded: {@code VSSelectionListHelper.write} draws such a list as a "Title  selected
    * values" row through {@code writeTitleInContainer} whatever its show type, so it is not a blank
    * box. A list in a Tab or Group Container is drawn as a standalone list and is still named. The
    * tree half is deliberately unchanged: {@code VSSelectionTreeHelper} has no container branch.
    */
   private static String dropdownSelectionListNote(Viewsheet vs) {
      if(vs == null) {
         return null;
      }

      StringBuilder names = new StringBuilder();
      boolean lists = false;
      boolean trees = false;
      int count = 0;

      for(Assembly assembly : vs.getAssemblies(true, true)) {
         // same container test as VSSelectionListHelper.write (incs)
         boolean list = assembly instanceof SelectionListVSAssembly selectionList &&
            selectionList.getVSAssemblyInfo() instanceof SelectionListVSAssemblyInfo info &&
            info.getShowType() == SelectionVSAssemblyInfo.DROPDOWN_SHOW_TYPE &&
            !(selectionList.getContainer() instanceof CurrentSelectionVSAssembly);
         boolean tree = assembly instanceof SelectionTreeVSAssembly selectionTree &&
            selectionTree.getShowType() == SelectionVSAssemblyInfo.DROPDOWN_SHOW_TYPE;

         if((list || tree) && isExported(vs, (VSAssembly) assembly)) {
            if(names.length() > 0) {
               names.append(", ");
            }

            names.append('"').append(assembly.getAbsoluteName()).append('"');
            lists |= list;
            trees |= tree;
            count++;
         }
      }

      if(count == 0) {
         return null;
      }

      boolean plural = count > 1;
      String noun = lists && trees ? "selection lists/trees" :
         trees ? (plural ? "selection trees" : "selection tree") :
         (plural ? "selection lists" : "selection list");
      String article = plural ? "are" : "is a";
      String effect;

      if(!trees) {
         effect = "that will render as an empty box in this export";
      }
      else if(!lists) {
         effect = "whose values are not drawn in this export (at most a \"More...\" row)";
      }
      else {
         effect = "that will not show their values in this export (a list renders as an empty " +
            "box, a tree at most a \"More...\" row)";
      }

      return names + " " + article + " dropdown-mode " + noun + " " + effect + " — " +
         "StyleBI's export pipeline (SVG/PNG/HTML/PDF) doesn't draw dropdown chrome for any " +
         "format. The interactive Composer/Viewer renders " + (plural ? "them" : "it") +
         " correctly, including the arrow, border, and selected value; only this static image " +
         "is affected.";
   }

   /**
    * Mirrors {@code AbstractVSExporter.needExport}: an assembly the exporter skips (hidden by its
    * own flag, script, a hidden container or non-selected tab, a tip view or pop component, or
    * zero size) is not in the image, so it must not be named in a note about the image.
    */
   private static boolean isExported(Viewsheet vs, VSAssembly assembly) {
      // Bug 78704: iterated recursively like the exporter, so an embedded sheet's child is
      // checked against its own sheet, exactly as needExport does.
      if(VSUtil.isTipView(assembly.getAbsoluteName(), assembly.getViewsheet()) ||
         VSUtil.isPopComponent(assembly.getAbsoluteName(), assembly.getViewsheet()))
      {
         return false;
      }

      if(assembly.getVSAssemblyInfo() == null ||
         !vs.isVisible(assembly, Viewsheet.SHEET_RUNTIME_MODE))
      {
         return false;
      }

      Dimension size = vs.getPixelSize(assembly.getVSAssemblyInfo());
      return size.width > 0 && size.height > 0;
   }

   /**
    * Every export format's {@code writeSubmit} override (SVG/PNG, PDF, PowerPoint, Excel, HTML,
    * CSV) is a deliberate no-op — a Submit assembly is a pure interactive action-trigger with no
    * static appearance, so it reserves its footprint but draws nothing there, in every format,
    * including StyleBI's own Export toolbar button. Note the gap rather than let an empty area
    * pass as a plausible result (see {@link #dropdownSelectionListNote} for the same pattern).
    */
   private static String submitAssemblyNote(Viewsheet vs) {
      if(vs == null) {
         return null;
      }

      StringBuilder names = new StringBuilder();

      for(Assembly assembly : vs.getAssemblies(true, true)) {
         if(assembly instanceof SubmitVSAssembly submit && isExported(vs, submit)) {
            if(names.length() > 0) {
               names.append(", ");
            }

            names.append('"').append(submit.getAbsoluteName()).append('"');
         }
      }

      if(names.length() == 0) {
         return null;
      }

      boolean plural = names.indexOf(",") >= 0;

      return names + (plural ? " are Submit assemblies" : " is a Submit assembly") +
         " that will render as an empty area in this export — StyleBI's export pipeline " +
         "(SVG/PNG/Excel/PowerPoint/PDF/HTML/CSV) never draws Submit assemblies in any format. " +
         "This isn't specific to this tool; StyleBI's own Export toolbar button has the same " +
         "behavior.";
   }

   /**
    * A Text whose HTML carries an inline {@code style} attribute is painted by the export through
    * {@code HTMLPresenter}, which applies the CSS, while the interactive Viewer binds the same text
    * through Angular's HTML sanitizer, which removes {@code style}. The image then shows colors and
    * sizes the user never sees. The Viewer's stripping is a deliberate security behavior, so the
    * image is not changed; the difference is disclosed instead.
    *
    * <p>The scanned string is what the exporter paints: {@code TextVSAssembly.getText()} (the
    * runtime text, so script-set, localized and bound text are covered, unlike
    * {@code getTextValue()}, the design value) after the same parameter substitution
    * {@code AbstractVSExporter} applies. Only an HTML string ({@link VSTableLens#isHTML}, the
    * exporter's own test) with {@code style=} inside a tag is named, so plain text and a literal
    * "style=" in a text node never fire. Table and crosstab HTML cells have the same split but are
    * data, not a design-time property, and are not scanned.
    */
   private static String htmlStyleTextNote(Viewsheet vs, VariableTable vars) {
      if(vs == null) {
         return null;
      }

      ParameterTool ptool = new ParameterTool();
      List<String> names = new ArrayList<>();

      for(Assembly assembly : vs.getAssemblies(true, true)) {
         if(!(assembly instanceof TextVSAssembly text) || !isExported(vs, text)) {
            continue;
         }

         // same branch as SVGVSExporter.writeText: a Text whose format has a presenter is drawn
         // as a picture, not through HTMLPresenter, so its style is never applied
         if(text.getVSAssemblyInfo().getFormat() != null &&
            text.getVSAssemblyInfo().getFormat().getPresenter() != null)
         {
            continue;
         }

         String value = text.getText();

         if(value != null && vars != null && ptool.containsParameter(value)) {
            value = ptool.parseParameters(vars, value);
         }

         if(value != null && VSTableLens.isHTML(value) && INLINE_STYLE.matcher(value).find()) {
            names.add(assembly.getAbsoluteName());
         }
      }

      if(names.isEmpty()) {
         return null;
      }

      StringBuilder list = new StringBuilder();

      for(int i = 0; i < Math.min(names.size(), MAX_NAMED_TEXTS); i++) {
         if(i > 0) {
            list.append(", ");
         }

         list.append('"').append(names.get(i)).append('"');
      }

      if(names.size() > MAX_NAMED_TEXTS) {
         list.append(" and ").append(names.size() - MAX_NAMED_TEXTS).append(" more");
      }

      boolean plural = names.size() > 1;

      return list + (plural ? " are Text assemblies" : " is a Text assembly") +
         " whose HTML sets an inline style attribute. This export applies it, but the interactive " +
         "Viewer removes style attributes, so the image can show colors or sizes the Viewer does " +
         "not. Use font or b tags, or the Text's own format, for styling that must show in both.";
   }

   /** Joins two possibly-null notes with a space, so neither overwrites the other. */
   private static String joinNotes(String a, String b) {
      if(a == null) {
         return b;
      }

      if(b == null) {
         return a;
      }

      return a + " " + b;
   }

   /**
    * The exact call {@code WizVisualizationService.renderFallbackThumbnail} uses to export the
    * whole live viewsheet to an in-memory PNG: {@code match=true} for pixel-accurate geometry,
    * {@code current=true} because with no bookmarks and {@code current=false} the exporter's
    * {@code write()} produces 0 bytes.
    */
   private byte[] exportViewsheetToPng(RuntimeViewsheet rvs, Principal principal) throws Exception {
      ByteArrayOutputStream baos = new ByteArrayOutputStream();
      // an internal snapshot the agent takes to look at its own work, not a requested export
      ExportResponse response = new ExportResponse(baos);
      response.setAuditExport(false);
      vsExportService.exportViewsheet(rvs, FileFormatInfo.EXPORT_TYPE_PNG,
         true, false, true, false, false, null, false, response, principal);
      byte[] bytes = baos.toByteArray();

      if(bytes.length == 0) {
         throw new PairingException("Failed to export the viewsheet");
      }

      return bytes;
   }

   private static BufferedImage decodePng(byte[] bytes, String label) throws Exception {
      BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));

      if(image == null) {
         throw new PairingException("Failed to decode the exported image for \"" + label + "\"");
      }

      return image;
   }

   private static byte[] encodePng(BufferedImage image, String label) throws Exception {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      ImageIO.write(image, "PNG", out);
      byte[] bytes = out.toByteArray();

      if(bytes.length == 0) {
         throw new PairingException("Failed to encode the rendered image for \"" + label + "\"");
      }

      return bytes;
   }

   /** Downscales (never upscales) to fit within {@code maxWidth}x{@code maxHeight}, preserving aspect ratio. */
   private static BufferedImage scaleToFit(BufferedImage image, int maxWidth, int maxHeight) {
      if(image.getWidth() <= maxWidth && image.getHeight() <= maxHeight) {
         return image;
      }

      double scale = Math.min((double) maxWidth / image.getWidth(), (double) maxHeight / image.getHeight());
      int w = Math.max(1, (int) (image.getWidth() * scale));
      int h = Math.max(1, (int) (image.getHeight() * scale));
      BufferedImage scaled = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = scaled.createGraphics();

      try {
         g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
         g.drawImage(image, 0, 0, w, h, null);
      }
      finally {
         g.dispose();
      }

      return scaled;
   }

   private static int clamp(int value) {
      return Math.min(value, MAX_DIMENSION);
   }

   private final AssemblyImageService assemblyImageService;
   private final BinaryTransferService binaryTransferService;
   private final VSExportService vsExportService;
}
