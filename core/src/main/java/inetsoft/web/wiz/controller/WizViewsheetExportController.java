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
package inetsoft.web.wiz.controller;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.sree.security.SecurityException;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.viewsheet.FileFormatInfo;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.util.Tool;
import inetsoft.web.viewsheet.service.ExportResponse;
import inetsoft.web.viewsheet.service.VSExportService;
import inetsoft.web.wiz.WizPermissionDeniedException;
import inetsoft.web.wiz.model.WizExportReportEvent;
import inetsoft.web.wiz.service.PptxDeckMerger;
import inetsoft.web.wiz.service.WizPrintLayoutBuilder;
import inetsoft.web.wiz.service.WizVisualizationService;
import inetsoft.web.wiz.service.WizVsService;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ContentDisposition;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.ByteArrayOutputStream;
import java.security.Principal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/wiz")
public class WizViewsheetExportController {
   public WizViewsheetExportController(ViewsheetService viewsheetService,
                                       WizVsService wizVsService,
                                       WizPrintLayoutBuilder printLayoutBuilder,
                                       VSExportService exportService,
                                       SecurityEngine securityEngine,
                                       PptxDeckMerger pptxDeckMerger)
   {
      this.viewsheetService = viewsheetService;
      this.wizVsService = wizVsService;
      this.printLayoutBuilder = printLayoutBuilder;
      this.exportService = exportService;
      this.securityEngine = securityEngine;
      this.pptxDeckMerger = pptxDeckMerger;
   }

   @PostMapping("/viewsheet/export-report")
   public ResponseEntity<?> exportReport(@RequestBody WizExportReportEvent event, Principal principal,
                                         HttpServletResponse servletResponse)
   {
      String format = event.getFormat() == null ? "" : event.getFormat().toLowerCase();

      if(!format.equals("pdf") && !format.equals("pptx")) {
         return ResponseEntity.badRequest().body(Map.of(
            "error", "Unsupported format: " + event.getFormat() + " (pdf or pptx)"));
      }

      if(format.equals("pptx")) {
         return exportPptx(event, principal, servletResponse);
      }

      // pdf path below is unchanged from Phase 1 (uses a single composed dashboard viewsheet,
      // not the per-chart pptx flow above).
      AssetEntry entry;

      try {
         entry = Tool.isEmptyString(event.getDashboardId())
            ? null : AssetEntry.createAssetEntry(event.getDashboardId());
      }
      catch(RuntimeException e) {
         return ResponseEntity.badRequest().body(Map.of(
            "error", "dashboardId is not a valid asset identifier: " + event.getDashboardId()));
      }

      if(entry == null || entry.getPath() == null ||
         !entry.getPath().startsWith(WizVisualizationService.VISUALIZATION_COMPONENTS_FOLDER_PATH + "/"))
      {
         return ResponseEntity.badRequest().body(Map.of(
            "error", "dashboardId is not in the managed visualizations folder: " + event.getDashboardId()));
      }

      String runtimeId;

      try {
         runtimeId = viewsheetService.openViewsheet(entry, principal, true);
      }
      catch(Exception e) {
         // a refusal is not a failure to export: answer it as the 403 it is
         ResponseEntity<Map<String, Object>> denied = WizPermissionDeniedException.responseFor(e);

         if(denied != null) {
            return denied;
         }

         LOG.error("Failed to open composed dashboard for export: {}", event.getDashboardId(), e);
         return ResponseEntity.status(404).body(Map.of("error", "Dashboard not found: " + event.getDashboardId()));
      }

      try {
         if(!securityEngine.checkPermission(principal, ResourceType.VIEWSHEET_TOOLBAR_ACTION,
            "Export", ResourceAction.READ))
         {
            return ResponseEntity.status(403).body(Map.of(
               "error", "Permission denied: viewsheet export"));
         }

         RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
         Viewsheet viewsheet = rvs.getViewsheet();

         List<WizPrintLayoutBuilder.ChartCaption> charts = event.getCharts() == null
            ? List.of()
            : event.getCharts().stream()
               .map(c -> new WizPrintLayoutBuilder.ChartCaption(
                  c.getTitle(), c.getCaption(), c.getOrder(), c.getInsightsMarkdown()))
               .collect(Collectors.toList());

         var printLayout = printLayoutBuilder.build(
            viewsheet, event.getPageSize(), event.getTitle(), event.getRecap(), charts);
         viewsheet.getLayoutInfo().setPrintLayout(printLayout);
         wizVsService.persistViewsheet(viewsheet, event.getDashboardId(), principal);

         ByteArrayOutputStream out = new ByteArrayOutputStream();
         exportService.exportViewsheet(rvs, FileFormatInfo.EXPORT_TYPE_PDF, false, false, true,
            false, false, new String[0], false, new ExportResponse(out), principal);

         byte[] bytes = out.toByteArray();
         String filename = (event.getTitle() == null ? "board" : event.getTitle()) + ".pdf";
         // Write directly to the servlet response rather than returning a ResponseEntity<byte[]>
         // (or ResponseEntity<ByteArrayResource>, also confirmed failing live). WebConfig's
         // registered converters have no combination that can write an arbitrary byte[]/Resource
         // body as application/pdf: the app's ByteArrayHttpMessageConverter bean is restricted to
         // octet-stream/text-plain/openmetrics-text, and ResourceHttpMessageConverter (which does
         // declare application/pdf) only writes Resource bodies — neither matches, and Spring
         // throws HttpMessageNotWritableException for both (confirmed against a real running
         // StyleBI instance exporting a real board). This direct-response pattern mirrors the
         // enterprise ViewsheetApiController.exportViewsheet, which sidesteps the converter
         // pipeline entirely and is proven to work for exactly this kind of binary export in this
         // codebase. Returning null tells Spring MVC the response is already fully handled.
         servletResponse.setContentType(MediaType.APPLICATION_PDF_VALUE);
         // NOT setContentDispositionFormData equivalent — "attachment; filename=..." is what a
         // file download needs, not "form-data; name=...".
         servletResponse.setHeader("Content-Disposition",
            ContentDisposition.attachment().filename(filename).build().toString());
         servletResponse.setContentLength(bytes.length);
         servletResponse.getOutputStream().write(bytes);
         servletResponse.getOutputStream().flush();
         return null;
      }
      catch(SecurityException e) {
         LOG.warn("Board PDF export refused for dashboard {}: {}", event.getDashboardId(), e.getMessage());
         return ResponseEntity.status(403).body(Map.of("error", String.valueOf(e.getMessage())));
      }
      catch(IllegalArgumentException | IllegalStateException e) {
         // Logged, not just returned. This branch used to be silent, and because the body is JSON
         // while the caller asks for application/pdf, Spring answered 406 instead — so a real
         // failure reached the user as an unexplained "Couldn't export PDF" with NOTHING in any log
         // on either side. A 400 that leaves no trace is indistinguishable from a broken endpoint.
         LOG.error("Board PDF export rejected for dashboard {}", event.getDashboardId(), e);
         return ResponseEntity.status(400).body(Map.of("error", String.valueOf(e.getMessage())));
      }
      catch(Exception e) {
         // a refusal is not a failure to export: answer it as the 403 it is
         ResponseEntity<Map<String, Object>> denied = WizPermissionDeniedException.responseFor(e);

         if(denied != null) {
            return denied;
         }

         LOG.error("Failed to export board PDF for dashboard {}", event.getDashboardId(), e);
         return ResponseEntity.status(500).body(Map.of("error", "Failed to export board PDF"));
      }
      finally {
         try {
            viewsheetService.closeViewsheet(runtimeId, principal);
         }
         catch(Exception ignore) {
            LOG.warn("Failed to close runtime [{}] after export", runtimeId);
         }
      }
   }

   private ResponseEntity<?> exportPptx(WizExportReportEvent event, Principal principal,
                                        HttpServletResponse servletResponse)
   {
      try {
         if(!securityEngine.checkPermission(principal, ResourceType.VIEWSHEET_TOOLBAR_ACTION,
            "Export", ResourceAction.READ))
         {
            return ResponseEntity.status(403).body(Map.of(
               "error", "Permission denied: viewsheet export"));
         }
      }
      catch(SecurityException e) {
         return ResponseEntity.status(403).body(Map.of("error", e.getMessage()));
      }

      List<WizExportReportEvent.ChartEntry> charts = event.getCharts() == null
         ? List.of()
         : event.getCharts().stream()
            .sorted(Comparator.comparingInt(WizExportReportEvent.ChartEntry::getOrder))
            .collect(Collectors.toList());

      if(charts.isEmpty()) {
         return ResponseEntity.badRequest().body(Map.of(
            "error", "charts are required"));
      }

      List<PptxDeckMerger.ChartSlide> chartSlides = new ArrayList<>();

      for(int i = 0; i < charts.size(); i++) {
         chartSlides.add(exportOneChartForPptx(charts.get(i), principal, i == 0));
      }

      boolean allFailed = !chartSlides.isEmpty() &&
         chartSlides.stream().allMatch(PptxDeckMerger.ChartSlide::failed);

      if(allFailed) {
         return ResponseEntity.badRequest().body(Map.of(
            "error", "No renderable charts (all failed to export)"));
      }

      try {
         byte[] deck = pptxDeckMerger.mergeSlides(event.getTitle(), event.getRecap(), chartSlides);
         String filename = (event.getTitle() == null ? "board" : event.getTitle()) + ".pptx";
         servletResponse.setContentType(
            "application/vnd.openxmlformats-officedocument.presentationml.presentation");
         servletResponse.setHeader("Content-Disposition",
            ContentDisposition.attachment().filename(filename).build().toString());
         servletResponse.setContentLength(deck.length);
         servletResponse.getOutputStream().write(deck);
         servletResponse.getOutputStream().flush();
         return null;
      }
      catch(Exception e) {
         // a refusal is not a failure to export: answer it as the 403 it is
         ResponseEntity<Map<String, Object>> denied = WizPermissionDeniedException.responseFor(e);

         if(denied != null) {
            return denied;
         }

         LOG.error("Failed to merge pptx deck", e);
         return ResponseEntity.status(500).body(Map.of("error", "Failed to export board PowerPoint"));
      }
   }

   /** Opens and exports one chart's own saved visualization individually (not a composed
    *  dashboard). A failure here becomes a failed ChartSlide rather than propagating -- the
    *  caller decides whether the whole export aborts (only if every chart failed). An
    *  out-of-folder savedId is treated the same as an open/export failure: a per-chart
    *  placeholder, not a request-level abort (deliberate divergence from the pdf path's strict
    *  dashboardId guard, which gates the single asset the whole pdf export depends on).
    *  {@code isFirst} (bug-76110 round 3) marks the chart whose own slide will also carry the
    *  board's title/recap header (PoiPptxDeckMerger.addBoardHeader) -- see
    *  {@link #enlargeChartForSlide} for how that shrinks the chart's own rendered region to make
    *  room. */
   private PptxDeckMerger.ChartSlide exportOneChartForPptx(WizExportReportEvent.ChartEntry chart,
                                                           Principal principal, boolean isFirst)
   {
      AssetEntry entry;

      try {
         entry = Tool.isEmptyString(chart.getSavedId()) ? null : AssetEntry.createAssetEntry(chart.getSavedId());
      }
      catch(RuntimeException e) {
         LOG.warn("Chart savedId is not a valid asset identifier: {}", chart.getSavedId());
         return new PptxDeckMerger.ChartSlide(
            chart.getTitle(), chart.getCaption(), null, true, chart.getInsightsMarkdown());
      }

      if(entry == null || entry.getPath() == null ||
         !entry.getPath().startsWith(WizVisualizationService.VISUALIZATION_COMPONENTS_FOLDER_PATH + "/"))
      {
         LOG.warn("Chart savedId is not in the managed visualizations folder: {}", chart.getSavedId());
         return new PptxDeckMerger.ChartSlide(
            chart.getTitle(), chart.getCaption(), null, true, chart.getInsightsMarkdown());
      }

      String runtimeId;

      try {
         runtimeId = viewsheetService.openViewsheet(entry, principal, true);
      }
      catch(Exception e) {
         LOG.warn("Failed to open chart for pptx export: {}", chart.getSavedId(), e);
         return new PptxDeckMerger.ChartSlide(
            chart.getTitle(), chart.getCaption(), null, true, chart.getInsightsMarkdown());
      }

      try {
         RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
         boolean hasInsights = chart.getInsightsMarkdown() != null && !chart.getInsightsMarkdown().isBlank();
         enlargeChartForSlide(rvs, hasInsights, isFirst);
         ByteArrayOutputStream out = new ByteArrayOutputStream();
         exportService.exportViewsheet(rvs, FileFormatInfo.EXPORT_TYPE_POWERPOINT, false, false, true,
            false, false, new String[0], false, new ExportResponse(out), principal);
         return new PptxDeckMerger.ChartSlide(
            chart.getTitle(), chart.getCaption(), out.toByteArray(), false, chart.getInsightsMarkdown());
      }
      catch(Exception e) {
         LOG.warn("Failed to export chart for pptx: {}", chart.getSavedId(), e);
         return new PptxDeckMerger.ChartSlide(
            chart.getTitle(), chart.getCaption(), null, true, chart.getInsightsMarkdown());
      }
      finally {
         try {
            viewsheetService.closeViewsheet(runtimeId, principal);
         }
         catch(Exception ignore) {
            LOG.warn("Failed to close runtime [{}] after pptx chart export", runtimeId);
         }
      }
   }

   /**
    * Enlarge the chart/table assemblies in a to-be-exported single-viz runtime so the PPTX render
    * fills its reserved region of the merged 16:9 slide instead of landing at the small saved size
    * in the top-left corner. PPTVSExporter renders each chart at its assembly pixel size (scaled by
    * PIXEL_TO_POINT=0.75 to slide points) and sizes the slide to fit it, so a ~400px saved chart
    * becomes a small image on the 960x540pt deck. Sizing the assembly to
    * {@link #PPTX_CHART_W_PX}x{@link #PPTX_CHART_FULL_H_PX} below a caption-height offset makes the
    * exported chart fill the whole slide below PptxDeckMerger's caption band, at full resolution
    * (no upscaling) -- today's behavior for a chart with no insights of its own.
    * <p>{@code hasInsights} (bug-76110 round 2) picks a shorter
    * {@link #PPTX_CHART_WITH_INSIGHTS_H_PX} instead, leaving the bottom of the slide free for that
    * same chart's own insights text on the same slide (see
    * PoiPptxDeckMerger.CHART_INSIGHTS_TOP_PT/HEIGHT_PT, which must stay in sync with this height if
    * either changes) -- only worth shrinking for when something will actually occupy the freed
    * region; a chart with no insights markdown keeps the original full height instead of rendering
    * shorter for no reason.
    * <p>{@code isFirst} (bug-76110 round 3) additionally shifts the chart down by
    * {@link #PPTX_FIRST_CHART_HEADER_OFFSET_PX} and shrinks it by that same amount, freeing room
    * at the top of its slide for PoiPptxDeckMerger's shared board title/recap header
    * (addBoardHeader/BOARD_HEADER_HEIGHT_PT, which this offset must stay in sync with). Shifting
    * and shrinking by the identical amount keeps the chart's own BOTTOM edge exactly where it
    * would otherwise be, so CHART_INSIGHTS_TOP_PT needs no separate first-chart variant. Runtime-
    * only (a throwaway export runtime) — the saved asset is untouched.
    */
   private void enlargeChartForSlide(RuntimeViewsheet rvs, boolean hasInsights, boolean isFirst) {
      Viewsheet vs = rvs != null ? rvs.getViewsheet() : null;

      if(vs == null || vs.getAssemblies() == null) {
         return;
      }

      int yPx = PPTX_CHART_Y_PX;
      int heightPx = hasInsights ? PPTX_CHART_WITH_INSIGHTS_H_PX : PPTX_CHART_FULL_H_PX;

      if(isFirst) {
         yPx += PPTX_FIRST_CHART_HEADER_OFFSET_PX;
         heightPx -= PPTX_FIRST_CHART_HEADER_OFFSET_PX;
      }

      for(var assembly : vs.getAssemblies()) {
         // Charts render as a scaled image and tables/crosstabs as a native PPT table; both are
         // placed at the assembly's pixel bounds, so enlarging the assembly fills the slide for
         // either kind. (VSAssembly is the common base carrying setPixelOffset/setPixelSize.)
         if(assembly instanceof inetsoft.uql.viewsheet.ChartVSAssembly ||
            assembly instanceof inetsoft.uql.viewsheet.TableDataVSAssembly)
         {
            inetsoft.uql.viewsheet.VSAssembly vsa = (inetsoft.uql.viewsheet.VSAssembly) assembly;
            vsa.getVSAssemblyInfo().setPixelOffset(new java.awt.Point(PPTX_CHART_X_PX, yPx));
            vsa.getVSAssemblyInfo().setPixelSize(new java.awt.Dimension(PPTX_CHART_W_PX, heightPx));
         }
      }
   }

   // offset 40x96px = 30x72pt leaves room for the caption band that PptxDeckMerger adds at the
   // top of the merged 960x540pt slide.
   private static final int PPTX_CHART_X_PX = 40;
   private static final int PPTX_CHART_Y_PX = 96;
   private static final int PPTX_CHART_W_PX = 1200;
   // 1200x600px * 0.75 = 900x450pt: fills the whole slide below the caption band -- used when the
   // chart has no insights of its own, so there is nothing to reserve room for (today's original,
   // pre-bug-76110-round-2 behavior).
   private static final int PPTX_CHART_FULL_H_PX = 600;
   // 1200x300px * 0.75 = 900x225pt: stops well short of filling the slide (bug-76110 round 2), so
   // PptxDeckMerger.CHART_INSIGHTS_TOP_PT/HEIGHT_PT has real room below the chart for that same
   // chart's own insights text on the same slide. Only used when the chart actually has
   // insightsMarkdown to place there.
   private static final int PPTX_CHART_WITH_INSIGHTS_H_PX = 300;
   // 100px * 0.75 = 75pt = PoiPptxDeckMerger.BOARD_HEADER_HEIGHT_PT (bug-76110 round 3). Applied
   // only to the first chart's own slide, which also carries the board's title/recap header.
   private static final int PPTX_FIRST_CHART_HEADER_OFFSET_PX = 100;

   private final ViewsheetService viewsheetService;
   private final WizVsService wizVsService;
   private final WizPrintLayoutBuilder printLayoutBuilder;
   private final VSExportService exportService;
   private final SecurityEngine securityEngine;
   private final PptxDeckMerger pptxDeckMerger;
   private static final Logger LOG = LoggerFactory.getLogger(WizViewsheetExportController.class);
}
