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
package inetsoft.report.io.viewsheet;

import inetsoft.analytic.composition.event.VSEventUtil;
import inetsoft.graph.VGraph;
import inetsoft.graph.Visualizable;
import inetsoft.graph.coord.Coordinate;
import inetsoft.graph.data.AttributeDataSet;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.guide.VLabel;
import inetsoft.graph.guide.axis.*;
import inetsoft.graph.guide.legend.Legend;
import inetsoft.graph.guide.legend.LegendGroup;
import inetsoft.graph.internal.*;
import inetsoft.graph.scale.Scale;
import inetsoft.graph.visual.*;
import inetsoft.report.*;
import inetsoft.report.composition.*;
import inetsoft.report.composition.execution.*;
import inetsoft.report.composition.graph.*;
import inetsoft.report.gui.viewsheet.*;
import inetsoft.report.gui.viewsheet.cylinder.VSCylinder;
import inetsoft.report.gui.viewsheet.gauge.VSGauge;
import inetsoft.report.gui.viewsheet.slidingscale.VSSlidingScale;
import inetsoft.report.gui.viewsheet.thermometer.VSThermometer;
import inetsoft.report.internal.Common;
import inetsoft.report.internal.ParameterTool;
import inetsoft.report.internal.Util;
import inetsoft.report.internal.table.TableHighlightAttr.HighlightTableLens;
import inetsoft.report.lens.ExportedColumnsTableLens;
import inetsoft.report.lens.FailedQueryInspector;
import inetsoft.report.io.excel.SheetMaxRowsException;
import inetsoft.report.io.viewsheet.excel.CSVVSExporter;
import inetsoft.report.io.viewsheet.excel.ExcelVSUtil;
import inetsoft.report.io.viewsheet.html.HTMLVSExporter;
import inetsoft.report.io.viewsheet.pdf.PDFVSExporter;
import inetsoft.report.io.viewsheet.svg.PNGVSExporter;
import inetsoft.report.painter.PresenterPainter;
import inetsoft.report.script.viewsheet.ChartVSAScriptable;
import inetsoft.report.script.viewsheet.ViewsheetScope;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.security.IdentityID;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.util.TableLoadException;
import inetsoft.uql.util.XSessionService;
import inetsoft.uql.util.XUtil;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.ResolvedFootnote;
import inetsoft.uql.viewsheet.internal.richtitle.ResolvedRichTitle;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitleFootnotePainter;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitlePainter;
import inetsoft.uql.viewsheet.internal.richtitle.TitleFooter;
import inetsoft.uql.viewsheet.vslayout.LayoutInfo;
import inetsoft.util.*;
import inetsoft.util.audit.*;
import inetsoft.util.css.CSSConstants;
import inetsoft.util.log.LogContext;
import inetsoft.util.log.LogUtil;
import inetsoft.util.script.ScriptException;
import inetsoft.util.script.graal.ScriptTimeoutGuard;
import inetsoft.util.swap.DataUnavailable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.OutputStream;
import java.sql.Date;
import java.sql.Timestamp;
import java.util.List;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Abstract exporter for viewsheet.
 *
 * @version 8.5, 8/23/2006
 * @author InetSoft Technology Corp
 */
public abstract class AbstractVSExporter implements VSExporter {
   /**
    * Get viewsheet exporter. Setup workbook and show level exporter and stream
    * etc. This is the builder method to return appropriate type of exporter.
    * @param type excel or ppt.
    * @param theme flex color theme, e.g. blue, vista, ...
    * @param stream the specified OutputStream.
    */
   public static VSExporter getVSExporter(int type, String theme,
                                          OutputStream stream)
   {
      return getVSExporter(type, theme, stream, false);
   }

   /**
    * Get viewsheet exporter. Setup workbook and show level exporter and stream
    * etc. This is the builder method to return appropriate type of exporter.
    * @param type excel or ppt.
    * @param theme flex color theme, e.g. blue, vista, ...
    * @param stream the specified OutputStream.
    * @param print flag that provides a hint to the exporter that the file is
    *              being printed.
    */
   public static VSExporter getVSExporter(int type, String theme,
                                          OutputStream stream, boolean print)
   {
      return getVSExporter(type, theme, stream, print, null);
   }

   /**
    * Get viewsheet exporter. Setup workbook and show level exporter and stream
    * etc. This is the builder method to return appropriate type of exporter.
    * @param type excel or ppt.
    * @param theme flex color theme, e.g. blue, vista, ...
    * @param stream the specified OutputStream.
    * @param print flag that provides a hint to the exporter that the file is
    *              being printed.
    */
   public static VSExporter getVSExporter(int type, String theme,
                                          OutputStream stream, boolean print, Object extraConfig)
   {
      AbstractVSExporter exporter = null;
      fileType = type;

      if(type == FileFormatInfo.EXPORT_TYPE_EXCEL) {
         exporter = OfficeExporterFactory.getInstance().createExcelExporter(stream);
      }
      else if(type == FileFormatInfo.EXPORT_TYPE_POWERPOINT) {
         exporter = OfficeExporterFactory.getInstance().createPowerpointExporter(stream);
      }
      else if(type == FileFormatInfo.EXPORT_TYPE_PDF) {
         exporter = new PDFVSExporter(LibManagerProvider.getInstance(), Cluster.getInstance(), FileSystemService.getInstance(), DataSpace.getDataSpace(), stream);
         ((PDFVSExporter) exporter).setPrintOnOpen(print);
      }
      else if(type == FileFormatInfo.EXPORT_TYPE_PNG) {
         exporter = new PNGVSExporter(stream);
      }
      else if(type == FileFormatInfo.EXPORT_TYPE_HTML) {
         exporter = new HTMLVSExporter(stream);
      }
      else if(type == FileFormatInfo.EXPORT_TYPE_CSV) {
         exporter = new CSVVSExporter(stream, extraConfig);
      }
      else {
         throw new RuntimeException("Unsupported document format: " + type);
      }

      try {
         exporter.theme = new FlexTheme(theme);
      }
      catch(Exception ex) {
         LOG.error("Failed to create theme", ex);
      }

      return exporter;
   }

   /**
    * Execute the dynamic properties so it could be applied differently
    * for export/print.
    */
   protected void executeViewDynamicValues(Viewsheet vsheet, ViewsheetSandbox box)
         throws Exception
   {
      Assembly[] assemblies = vsheet.getAssemblies(false);
      // a failing dynamic value must not skip the dynamic values of the assemblies after it. In
      // an export scope the failure is recorded for the warning text; outside one it is
      // rethrown after the loop, as before. (#82120)
      ScriptException failure = null;

      for(int i = 0; box != null && i < assemblies.length; i++) {
         VSAssembly assembly = (VSAssembly) assemblies[i];

         // make sure EGraph is populated from binding if script accesses it (48662).
         if(assembly instanceof ChartVSAssembly) {
            ViewsheetScope scope = box.getScope();
            ChartVSAScriptable chartScope = (ChartVSAScriptable)
               scope.getVSAScriptable(assembly.getName());
            // a chart whose graph fails, e.g. a hidden chart over a table that failed to load,
            // is handled as in prepareSheet(), so its failure does not fail the export now
            // that a load failure in a dynamic value does (#78518)
            VGraphPair graphPair = getPreparedGraphPair(box, assembly);

            if(chartScope != null && graphPair != null && graphPair.isChangedByScript0()) {
               chartScope.setGraphCreator(graphPair.getGraphCreator());
            }
         }

         try {
            if(assembly instanceof Viewsheet) {
               executeViewDynamicValues((Viewsheet) assembly,
                                        box.getSandbox(assembly.getName()));
            }
            else {
               executeViewDynamicValues(assembly, box);
            }
         }
         catch(ScriptException ex) {
            // a stop and a failed table load still fail the export
            TableLoadException.rethrow(ex);
            ScriptTimeoutGuard.rethrowStop(ex);

            if(!box.skipExportDynamicValueError(assembly.getName(), ex) && failure == null) {
               failure = ex;
            }
         }
      }

      if(failure != null) {
         throw failure;
      }
   }

   private void executeViewDynamicValues(VSAssembly assembly, ViewsheetSandbox box)
      throws Exception
   {
      try {
         box.executeViewDynamicValues(assembly.getName(), assembly);
      }
      catch(Exception ex) {
         if(assembly.getInfo() instanceof TextVSAssemblyInfo text && text.isCard()) {
            try {
               KpiCardDrawing.rethrowStop(ex);
            }
            catch(RuntimeException stop) {
               cardStop = stop;
               throw stop;
            }
         }

         throw ex;
      }
   }

   /**
    * Rethrow what a KPI card threw to end the export while its data was read, e.g. a cancel. Going
    * on would leave out the values of the objects after the card.
    */
   protected final void rethrowCardStop(Exception ex) {
      if(cardStop != null && ex == cardStop) {
         throw cardStop;
      }
   }

   /**
    * Get the graph pair of a chart while preparing the sheet, which does this for every chart,
    * hidden or not. A chart whose graph fails to initialize (e.g. bound to a column its table
    * lacks) fails on every request for its pair (78220), so the failure is logged here and the
    * chart treated as having no pair: a chart that is not exported must not fail the export.
    * An exported chart still fails it when its graph is created for writing (77227).
    * <p>
    * A {@link MessageException} is a chart failure too: the graph generators report an invalid
    * binding with one, and {@code VGraphPair} wraps a failure of a chart with a script ("Script
    * failed") or of its plot in one. A lost sandbox lock, a confirm (e.g. wait for the MV being
    * created), a lock stall or a lost swap file, a stopped script or a cancel is not a chart
    * failure and is rethrown, also when such a wrapper holds it. (78727)
    *
    * @return the graph pair, or {@code null} if it could not be created.
    */
   static VGraphPair getPreparedGraphPair(ViewsheetSandbox box, Assembly chart)
      throws Exception
   {
      try {
         return box.getVGraphPair(chart.getAbsoluteName());
      }
      catch(Exception ex) {
         Throwable t = ex;

         for(int depth = 0; t != null && depth < 16; t = t.getCause(), depth++) {
            if(t instanceof LockRestoreException || t instanceof ConfirmException) {
               throw (RuntimeException) t;
            }
         }

         DataUnavailable.rethrow(ex);
         ScriptTimeoutGuard.rethrowStop(ex);
         CancelledException cancel = CancelledException.find(ex);

         if(cancel != null) {
            throw cancel;
         }

         LOG.error("Failed to create the graph of chart {} for export", chart.getAbsoluteName(),
                   ex);
         return null;
      }
   }

   /**
    * Specify the size and cell size of sheet.
    * @param vsheet the Viewsheet to be exported.
    * @param sheet the specified sheet name.
    * @param box the specified viewsheet sandbox.
    */
   protected void prepareSheet(Viewsheet vsheet, String sheet, ViewsheetSandbox box)
      throws Exception
   {
      box.prepareForExport();
      Assembly[] assemblies = viewsheet.getAssemblies(true);

      for(int i = 0; box != null && i < assemblies.length; i++) {
         VSAssembly assembly = (VSAssembly) assemblies[i];

         // make sure EGraph is populated from binding if script accesses it (48662).
         if(assembly instanceof ChartVSAssembly) {
            ViewsheetScope scope = box.getScope();
            ChartVSAScriptable chartScope = (ChartVSAScriptable)
               scope.getVSAScriptable(assembly.getName());
            VGraphPair graphPair = getPreparedGraphPair(box, assembly);

            if(chartScope != null && graphPair != null && graphPair.isChangedByScript0()) {
               chartScope.setGraphCreator(graphPair.getGraphCreator());
            }
         }

         // a failing script is skipped, logged and marked on the document, naming the assembly,
         // see ViewsheetSandbox.skipScriptErrorsForExport() (Bug #81796) and
         // executeScriptForExport() (#76765)
         try(ViewsheetSandbox.ExportScriptSkip skip = ViewsheetSandbox.skipScriptErrorsForExport()) {
            box.executeScriptForExport(assembly);
         }

         if(assembly instanceof CalcTableVSAssembly) {
            continue;
         }

         if(assembly instanceof TableDataVSAssembly ) {
            // for crosstab assembly, the info can not make sure
            // absolute correct, like column count and column width,
            // so here just update the info same as flex
            updateColumns((TableDataVSAssembly) assembly, box);
         }
      }

      if(!isMatchLayout()) {
         List<VSAssembly> expandable = new ArrayList<>();

         // here add all expand able assemblies, then sort them by bottom or
         // right comparator, and expand each assembly by order
         for(int i = 0; box != null && i < assemblies.length; i++) {
            VSAssembly assembly = (VSAssembly) assemblies[i];

            if(needExport(assembly)) {
               // fitCharts: a chart keeps its assembly size (Bug #84880)
               if(assembly instanceof TableDataVSAssembly ||
                  assembly instanceof ChartVSAssembly && !fitCharts)
               {
                  expandable.add(assembly);
               }
               else if(isExpandSelections() &&
                  (assembly instanceof CurrentSelectionVSAssembly ||
                     assembly instanceof SelectionListVSAssembly ||
                     assembly instanceof SelectionTreeVSAssembly))
               {
                  expandable.add(assembly);
               }
            }
         }

         expandable.sort(bottomComparator);
         expandAll(expandable, box, true);
         expandable.sort(rightComparator);
         expandAll(expandable, box, false);
      }
      else {
         for(Assembly assembly : assemblies) {
            if(!(assembly instanceof ChartVSAssembly)) {
               continue;
            }

            VGraphPair pair = getPreparedGraphPair(box, assembly);

            // fitCharts: a chart is never expanded, even when it needs expanding to be readable
            // (Bug #84880)
            if(!fitCharts && ExportUtil.needExpandChart(pair)) {
               expandChart((ChartVSAssembly) assembly, box, true);
               expandChart((ChartVSAssembly) assembly, box, false);
            }
         }
      }

      applyShrunkBottomTabsShift(assemblies, box);
      addTableMaxRowMessage(assemblies, box);
      addScriptErrorMessage(box);
      TextVSAssembly warningText = viewsheet.getWarningTextAssembly(false);

      if(warningText != null) {
         VSUtil.setAutoSizeTextHeight(warningText.getInfo(), viewsheet);
         viewsheet.adjustWarningTextPosition();
      }

      ArrayList<Viewsheet> list = new ArrayList<>();
      getViewsheets(viewsheet, list);

      for(Viewsheet vs : list) {
         vs.getInfo().setPixelSize(null);
         vs.layout();
      }

      prepareAnnotation(box);
   }

   /**
    * Keep shrunk tables in a bottom-tabs container flush with the tab strip,
    * matching viewer {@code BaseTable.getObjectTop()}.
    */
   private void applyShrunkBottomTabsShift(Assembly[] assemblies, ViewsheetSandbox box) {
      if(assemblies == null || box == null) {
         return;
      }

      for(Assembly assembly : assemblies) {
         if(!(assembly instanceof TableDataVSAssembly tableAssembly) ||
            !needExport(tableAssembly))
         {
            continue;
         }

         try {
            VSTableLens lens = box.getVSTableLens(
               tableAssembly.getAbsoluteName(), false, 1);

            if(lens == null) {
               continue;
            }

            lens.initTableGrid((TableDataVSAssemblyInfo) tableAssembly.getVSAssemblyInfo());
            VSTableDataHelper.applyShrunkBottomTabsShift(
               tableAssembly, lens, getTableCardInset(tableAssembly.getTableDataVSAssemblyInfo()),
               getTableTitleHeight(tableAssembly, lens));
         }
         catch(Exception ex) {
            LOG.debug("Failed to apply bottom-tabs shrink shift for {}",
               tableAssembly.getAbsoluteName(), ex);
         }
      }
   }

   /**
    * Put a failed sheet onLoad script on the exported document itself.
    *
    * <p>{@link ViewsheetSandbox#prepareForExport()} catches that failure so the
    * export still produces a file, but an onLoad script commonly computes the
    * query parameters the sheet is filtered by. Without this the result is a
    * well-formed export of unfiltered data that looks entirely normal -- the case
    * that produced a 200 inch PDF page with no error anywhere. Reuse the warning
    * text assembly the table row-limit messages already use so the message travels
    * with the document, including to the recipient of a scheduled export. (#76780)
    */
   private void addScriptErrorMessage(ViewsheetSandbox box) {
      if(box == null) {
         return;
      }

      boolean onLoadFailed = box.getExportScriptError() != null;
      List<String> failedAssemblies = box.getExportFailedAssemblies();
      boolean scriptSkipped = box.getExportSkippedScript() != null;

      if(!onLoadFailed && failedAssemblies.isEmpty() && !scriptSkipped) {
         return;
      }

      TextVSAssembly warningText = viewsheet.getWarningTextAssembly();

      if(warningText == null) {
         return;
      }

      if(onLoadFailed) {
         addWarningMessage(warningText,
                           Catalog.getCatalog().getString("vs.export.onLoadScriptFailed"));
      }

      for(String name : failedAssemblies) {
         addWarningMessage(warningText,
                           Catalog.getCatalog().getString("vs.export.assemblyScriptFailed", name));
      }

      if(scriptSkipped) {
         addWarningMessage(warningText,
                           Catalog.getCatalog().getString("vs.export.componentScriptFailed"));
      }
   }

   /**
    * Append a message to an export's warning text on its own line, unless the text already
    * contains it. Shared with the print layout PDF, which builds its own warning text. (#78219)
    */
   public static void addWarningMessage(TextVSAssembly warningText, String message) {
      String text = warningText.getTextValue();

      if(text == null || text.isEmpty()) {
         warningText.setTextValue(message);
      }
      else if(!text.contains(message)) {
         warningText.setTextValue(text + "\n" + message);
      }
   }

   private void addTableMaxRowMessage(Assembly[] assemblies, ViewsheetSandbox box)
      throws Exception
   {
      if(assemblies != null && box != null) {
         VSTableLens lens;
         TextVSAssembly textVSAssembly = null;

         for(Assembly assembly : assemblies) {
            String name = assembly.getAbsoluteName();

            if(assembly instanceof TableDataVSAssembly && this.needExport((VSAssembly) assembly)) {
               lens = box.getVSTableLens(name, false, 1);
               lens = getRegionTableLens(lens, (TableDataVSAssembly) assembly, box);

               if(lens != null) {
                  VSEventUtil.addWarningText(lens, box, name, true);
               }
            }
            else if(this.needExport((VSAssembly) assembly)) {
               String limitMessage = box.getLimitMessage(name);

               if(Tool.isEmptyString(limitMessage)) {
                  continue;
               }

               textVSAssembly = textVSAssembly == null ? box.getViewsheet().getWarningTextAssembly()
                  : textVSAssembly;

               if(textVSAssembly != null && textVSAssembly.getTextValue() != null &&
                  !textVSAssembly.getTextValue().contains(limitMessage))
               {
                  textVSAssembly.setTextValue(textVSAssembly.getTextValue() + "\n" + limitMessage);
               }
            }
         }
      }
   }

   /**
    * Prepare annotation.
    */
   private void prepareAnnotation(ViewsheetSandbox box) throws Exception {
      Assembly[] assemblies = viewsheet.getAssemblies(true, true);

      for(int i = 0; box != null && i < assemblies.length; i++) {
         VSAssembly assembly = (VSAssembly) assemblies[i];

         if(!(assembly instanceof AnnotationVSAssembly)) {
            continue;
         }

         AnnotationVSAssemblyInfo ainfo = (AnnotationVSAssemblyInfo) assembly.getInfo();
         VSAssembly base = (VSAssembly) AnnotationVSUtil.getBaseAssembly(
            viewsheet, assembly.getAbsoluteName());

         if(base == null || !(base.getInfo() instanceof BaseAnnotationVSAssemblyInfo)) {
            continue;
         }

         if(!needExport(base) || !base.isEnabled()) {
            ainfo.setVisible(false);
            continue;
         }

         if(ainfo.getType() == AnnotationVSAssemblyInfo.DATA) {
            String name = base.getAbsoluteName();

            if(base instanceof TableDataVSAssembly) {
               // this should match the AnnotationVSUtil.getAnnotationDataValue
               // otherwise value formatting may cause cell not to match
               // fix Bug #32150, should get TableLens that just have visiable rows and cols.
               TableLens lens = box.getVSTableLens(name, false, 1);
               lens = getRegionTableLens(lens, (TableDataVSAssembly) base, box);
               int[] ridx = AnnotationVSUtil.getRuntimeIndex(box, base, lens, ainfo);
               ainfo.setVisible(ridx != null);

               if(ridx != null) {
                  ainfo.setRow(ridx[0]);
                  ainfo.setCol(ridx[1]);
               }
            }
            else if(base instanceof ChartVSAssembly) {
               ChartVSAssembly chart = (ChartVSAssembly) base;
               ChartVSAssemblyInfo info =
                  (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
               info.setScalingRatio(new DimensionD(1.0, 1.0));
               VGraphPair pair = box.getVGraphPair(name);
               DataSet data = pair != null ? pair.getData() : (DataSet) box.getData(name);
               int ridx = AnnotationVSUtil.getRuntimeRowIndex(data, ainfo, chart);
               ainfo.setVisible(ridx != -1);

               if(ridx > -1) {
                  ainfo.setRow(ridx);

                  if(pair != null) {
                     boolean hscrollable =
                        GraphUtil.isHScrollable(pair.getRealSizeVGraph(), info.getVSChartInfo());
                     boolean vscrollable =
                        GraphUtil.isVScrollable(pair.getRealSizeVGraph(), info.getVSChartInfo());

                     if((fitCharts || isMatchLayout() && !ExportUtil.needExpandChart(pair)) &&
                        (hscrollable || vscrollable))
                     {
                        AnnotationVSUtil.adjustAnnotationPosition(box.getViewsheet(), ainfo, pair);
                     }
                  }

                  // don't move annotation inside since bounds include annotation already
                  /*
                  VSChartInfo cinfo = chart.getVSChartInfo();
                  ChartArea area = pair == null || !pair.isCompleted()
                     ? null : new ChartArea(pair, null, cinfo, null, false);

                  if(area != null) {
                     AnnotationVSUtil.resetAnnotationPosition(viewsheet, base, area, ainfo, ridx, null);

                     // position is reset relative to the base assembly. need to modify the position
                     // to be relative to the parent viewsheet top/left.
                     final Point chartPos = info.getViewsheet().getPixelPosition(info);
                     final Assembly line = viewsheet.getAssembly(ainfo.getLine());
                     final Assembly rectangle = viewsheet.getAssembly(ainfo.getRectangle());

                     if(line != null) {
                        line.getInfo().getPixelOffset().translate(chartPos.x, chartPos.y);
                     }

                     // this change rectangle position is absulate position.
                     if(rectangle != null) {
                        rectangle.getInfo().getPixelOffset().translate(chartPos.x, chartPos.y);
                     }

                     if(fileType != FileFormatInfo.EXPORT_TYPE_EXCEL &&
                        fileType != FileFormatInfo.EXPORT_TYPE_SNAPSHOT)
                     {
                        Rectangle viewRect = new Rectangle(viewsheet.getPreferredBounds(true));
                        viewRect.translate(chartPos.x, chartPos.y);
                        Point newPos = moveAnnotationWithinRect(ainfo, viewRect);
                        Point oldPos = new Point(ainfo.getPixelOffset());

                        if(line != null) {
                           int offX = newPos.x - oldPos.x;
                           int offY = newPos.y - oldPos.y;
                           LineVSAssemblyInfo linfo = (LineVSAssemblyInfo) line.getInfo();
                           linfo.getEndPos().translate(-offX, -offY);
                           ((LineVSAssembly) line).updateAnchor(viewsheet);
                        }

                        AnnotationVSUtil.refreshAnnoPosition(viewsheet, ainfo, newPos);
                     }
                  }
                  */
               }
            }
         }

         if(ainfo.getType() == AnnotationVSAssemblyInfo.ASSEMBLY ||
            ainfo.getType() == AnnotationVSAssemblyInfo.DATA)
         {
            AnnotationVSUtil.refreshAssemblyAnnoPosition(viewsheet, ainfo);
         }
      }
   }

   /**
    * Expand assembly.
    */
   private void expandAll(List<VSAssembly> expandable, ViewsheetSandbox box, boolean exprow)
      throws Exception
   {
      for(int i = 0; i < expandable.size(); i++) {
         VSAssembly assembly = expandable.get(i);

         if(assembly instanceof TableDataVSAssembly) {
            expandTable((TableDataVSAssembly) assembly, box, exprow);
         }
         else if(assembly instanceof ChartVSAssembly) {
            expandChart(assembly, box, exprow);
         }
         else if(exprow && (assembly instanceof SelectionListVSAssembly ||
            assembly instanceof SelectionTreeVSAssembly))
         {
            expandSelectionAssembly(assembly);
         }
      }

      for(int i = 0; i < expandable.size(); i++) {
         VSAssembly assembly = expandable.get(i);

         if(exprow && assembly instanceof CurrentSelectionVSAssembly) {
            expandCurrentSelection((CurrentSelectionVSAssembly) assembly);
         }
      }
   }

   /**
    * Update the crosstab column count and column widths.
    */
   private void updateColumns(TableDataVSAssembly ass, ViewsheetSandbox box) throws Exception {
      VSAssemblyInfo vinfo = ass == null ? null : ass.getVSAssemblyInfo();

      if(!(vinfo instanceof TableDataVSAssemblyInfo)) {
         return;
      }

      TableDataVSAssemblyInfo info = (TableDataVSAssemblyInfo) vinfo;
      int pixelW = ass.getViewsheet().getPixelSize(info).width;
      int ncolumn = 0;
      VSTableLens lens = box.getVSTableLens(ass.getAbsoluteName(), false);

      if(lens == null) {
         return;
      }

      lens.initTableGrid(info);
      TableDataDescriptor desc = lens.getDescriptor();
      Set<TableDataPath> processed = new HashSet<>();
      int colCount = lens.getColCount();
      int headerRowCount = lens.getHeaderRowCount();

      for(int i = 0; pixelW > 0 && i < colCount; i++) {
         boolean useDefault = false;
         double cw = info.getColumnWidth2(i, lens);

         if(Double.isNaN(cw)) {
            useDefault = true;
         }

         cw = useDefault ? AssetUtil.defw : cw;

         if(isMatchLayout()) {
            if(lens.moreRows(headerRowCount)) {
               Object data = lens.getObject(headerRowCount, i);

               // Bug #36640. The table last col should be filled with width.
               if(info instanceof TableVSAssemblyInfo
                  && data instanceof PresenterPainter
                  && i == colCount - 1)
               {
                  // -1: BaseTable.updateDisplayColumnWidth
                  // -4: VSTableCell.presenter
                  cw = pixelW - 5; // cw = pixelW -1 -4
               }
            }

            // make sure when match layout, the bounds will not out, and
            // when not match layout, the next cell will just match the default width
            // last column should fill the remaining width when width of it is not defined.
            if(i == colCount - 1 && useDefault) {
               cw = pixelW;
            }
            else {
               cw = Math.min(cw, pixelW);
            }
         }

         boolean isHiddenColumn = isHiddenColumn(info, lens, i);

         if(desc != null && !processed.contains(desc.getColDataPath(i)) && !isHiddenColumn) {
            info.setColumnWidthValue2(i, cw, lens);
            processed.add(desc.getColDataPath(i));
         }

         pixelW -= cw;
         ncolumn++;
      }

      if(vinfo instanceof CrosstabVSAssemblyInfo) {
         CrosstabVSAssemblyInfo cinfo = (CrosstabVSAssemblyInfo) vinfo;
         cinfo.setColumnCount(ncolumn);
      }
   }

   // Check column is hidden or not, for calctable, hidden column can only create by convert from
   // crosstab to calc, it can not create on its own action.
   private boolean isHiddenColumn(TableDataVSAssemblyInfo info, TableLens lens, int col) {
      if(info instanceof CrosstabVSAssemblyInfo) {
         return ((CrosstabVSAssemblyInfo) info).isColumnHidden(col, lens);
      }

      if(info instanceof CalcTableVSAssemblyInfo) {
         CalcTableVSAssemblyInfo cinfo = (CalcTableVSAssemblyInfo) info;
         double w = cinfo.getColumnWidth(col);

         if(w == 0 && !Double.isNaN(w)) {
            return true;
         }
      }

      return false;
   }

   /**
    * Check is user defined column width(s).
    */
   private boolean isUserDefinedWidth(VSAssemblyInfo vinfo) {
      if(vinfo instanceof TableDataVSAssemblyInfo) {
         TableDataVSAssemblyInfo info = (TableDataVSAssemblyInfo) vinfo;
         return info.isUserDefinedWidth();
      }

      return false;
   }

   private void getViewsheets(Viewsheet vs, ArrayList<Viewsheet> list) {
      Assembly[] assemblies = vs.getAssemblies();

      for(Assembly assembly : assemblies) {
         if(assembly instanceof Viewsheet) {
            getViewsheets((Viewsheet) assembly, list);
         }
      }

      list.add(vs);
   }

   /**
    * Get image of specified assembly.
    */
   protected BufferedImage getImage(VSAssembly assembly) {
      return getImage(assembly, null);
   }

   /**
    * Get image of specified assembly.
    */
   protected BufferedImage getImage(VSAssembly assembly, Image rawImage) {
      VSAssemblyInfo info = assembly.getVSAssemblyInfo();
      Viewsheet vs = info.getViewsheet();
      int type = assembly.getAssemblyType();
      VSObject obj = null;
      BufferedImage img = null;

      switch(type) {
      case AbstractSheet.RADIOBUTTON_ASSET:
         obj = new VSRadioButton(vs);
         break;
      case AbstractSheet.CHECKBOX_ASSET:
         obj = new VSCheckBox(vs);
         break;
      case AbstractSheet.CALENDAR_ASSET:
         obj = new VSCalendar(vs);
         break;
      case AbstractSheet.CHART_ASSET:
         obj = new VSChart(viewsheet);
         obj.setDpiScale(2); // should match AbstractVSExporter pair.getImage()
         ((VSChart) obj).setRawImage(rawImage);
         break;
      case AbstractSheet.COMBOBOX_ASSET:
         obj = new VSComboBox(vs);
         break;
      case AbstractSheet.CYLINDER_ASSET:
         obj = VSCylinder.getCylinder(((CylinderVSAssemblyInfo) info).getFace());
         break;
      case AbstractSheet.GAUGE_ASSET:
         obj = VSGauge.getGauge(((GaugeVSAssemblyInfo) info).getFace());
         VSGauge.setGaugeName(info.getName());
         break;
      case AbstractSheet.IMAGE_ASSET:
         obj = new VSImage(vs);
         ((VSImage) obj).setRawImage(rawImage);
         break;
      case AbstractSheet.SLIDER_ASSET:
         obj = new VSSlider(vs);
         break;
      case AbstractSheet.SLIDING_SCALE_ASSET:
         obj = VSSlidingScale.getSlidingScale(
            ((SlidingScaleVSAssemblyInfo) info).getFace());
         break;
      case AbstractSheet.SPINNER_ASSET:
         obj = new VSSpinner(vs);
         break;
      case AbstractSheet.THERMOMETER_ASSET:
         obj = VSThermometer.getThermometer(
            ((ThermometerVSAssemblyInfo) info).getFace());
         break;
      case AbstractSheet.TIME_SLIDER_ASSET:
         obj = new VSTimeSlider(vs);
         ((VSTimeSlider) obj).setInsetsCard(insetsTableCard());
         break;
      case AbstractSheet.TAB_ASSET:
         while(vs.isEmbedded()) {
            vs = vs.getViewsheet();
         }

         VSUtil.fixSelected((TabVSAssemblyInfo) info, vs, true);
         obj = new VSTab(vs);
         break;
      case AbstractSheet.GROUPCONTAINER_ASSET:
         obj = new VSGroupContainer(vs);
         break;
      case AbstractSheet.LINE_ASSET:
      case AbstractSheet.ANNOTATION_LINE_ASSET:
         obj = new VSLine(vs);
         break;
      case AbstractSheet.RECTANGLE_ASSET:
      case AbstractSheet.ANNOTATION_RECTANGLE_ASSET:
         obj = new VSRectangle(vs);
         break;
      case AbstractSheet.OVAL_ASSET:
         obj = new VSOval(vs);
         break;
      case AbstractSheet.TEXT_ASSET:
         img = getPresenterImage((TextVSAssembly) assembly);
         break;
      }

      if(obj != null) {
         obj.setViewsheet(vs);
         obj.setTheme(theme);
         obj.setAssemblyInfo(info);

         resetTimeSliderSize(assembly, obj);

         if(obj instanceof VSFloatable) {
            // background should be drawn after shadow.
            if(obj instanceof VSGauge) {
               ((VSGauge) obj).setDrawbg(false);
            }

            img = (BufferedImage) ((VSFloatable) obj).getImage(true);
         }
         else if(obj instanceof VSCompound) {
            img = (BufferedImage) ((VSCompound) obj).getImage();
         }
      }

      return img;
   }

   protected BufferedImage getPresenterImage(TextVSAssembly assembly) {
      VSAssemblyInfo info = assembly.getVSAssemblyInfo();
      PresenterPainter painter = VSUtil.createPainter(assembly);
      Dimension size = info.getPixelSize();

      return ExportUtil.getPainterImage(painter, size.width, size.height,
                                        info.getFormat());
   }

   /**
    * Recalculate the time slider size in pixel layout.
    */
   protected void resetTimeSliderSize(VSAssembly assembly, VSObject obj) {
      int type = assembly.getAssemblyType();

      if(isPixelLayout() && type == AbstractSheet.TIME_SLIDER_ASSET &&
         assembly.getContainer() instanceof CurrentSelectionVSAssembly)
      {
         VSAssemblyInfo info = assembly.getVSAssemblyInfo();
         VSAssembly cassembly = assembly.getContainer();
         VSAssemblyInfo cinfo = cassembly.getVSAssemblyInfo();
         Dimension pixelsize = cinfo.getPixelSize();
         pixelsize = new Dimension(pixelsize.width, info.getPixelSize().height);
         obj.setPixelSize(pixelsize);
      }
   }

   /**
    * Set whether a chart is fitted into its assembly region (all the rows/columns of a chart that
    * scrolls on the page are squeezed into the region, like the print layout export) instead of
    * being expanded to its full content size. Off by default. It applies with and without match
    * layout, so a chart is not expanded when the export is forced to match layout either.
    * @param fitCharts <tt>true</tt> to fit the charts into their assemblies.
    */
   public void setFitCharts(boolean fitCharts) {
      this.fitCharts = fitCharts;
   }

   /**
    * Check if the charts are fitted into their assembly regions.
    */
   public boolean isFitCharts() {
      return fitCharts;
   }

   /**
    * Check if matches layout.
    * @return <tt>true</tt> if matches layout, <tt>false</tt> otherwise.
    */
   @Override
   public boolean isMatchLayout() {
      return match;
   }

   /**
    * Set whether matches layout.
    * @param match <tt>true</tt> if matches layout, <tt>false</tt> otherwise.
    */
   @Override
   public void setMatchLayout(boolean match) {
      this.match = match;
   }

   @Override
   public boolean isExpandSelections() {
      return expandSelections;
   }

   @Override
   public void setExpandSelections(boolean expandSelections) {
      this.expandSelections = expandSelections;
   }

   @Override
   public boolean isOnlyDataComponents() {
      return onlyDataComponents;
   }

   @Override
   public void setOnlyDataComponents(boolean onlyDataComponents) {
      this.onlyDataComponents = onlyDataComponents;
   }

   /**
    * Check if output is laid out in at pixel position or grid position.
    */
   protected boolean isPixelLayout() {
      return true;
   }

   /**
    * Check if should log execution.
    * @return <tt>true</tt> if should log, <tt>false</tt> otherwise.
    */
   @Override
   public boolean isLogExecution() {
      return log;
   }

   /**
    * Set whether should log execution.
    * @param log <tt>true</tt> if should log, <tt>false</tt> otherwise.
    */
   @Override
   public void setLogExecution(boolean log) {
      this.log = log;
   }

   /**
    * Check if should log export.
    * @return <tt>true</tt> if should log, <tt>false</tt> otherwise.
    */
   @Override
   public boolean isLogExport() {
      return logExport;
   }

   /**
    * Set whether should log export.
    * @param log <tt>true</tt> if should log, <tt>false</tt> otherwise.
    */
   @Override
   public void setLogExport(boolean log) {
      this.logExport = log;
   }

   /**
    * Set whether an export must fail on a table whose live query failed, instead of writing
    * the design-time sample rows (e.g. integer 999 and the current timestamp) AssetQuery
    * substitutes for it.
    */
   public void setFailOnFailedQuery(boolean failOnFailedQuery) {
      this.failOnFailedQuery = failOnFailedQuery;
   }

   /**
    * Fail the export when the table data assembly's lens is a failed-query fallback.
    */
   private void checkFailedQuery(VSAssembly assembly, VSTableLens lens) {
      if(!failOnFailedQuery || lens == null) {
         return;
      }

      String cause = FailedQueryInspector.findFailedQueryCause(lens);

      if(cause == null) {
         return;
      }

      StringBuilder message = new StringBuilder("Cannot export '")
         .append(assembly.getAbsoluteName())
         .append("': its query failed, so the rows it would show are fabricated sample data");

      if(!cause.isBlank()) {
         message.append(" (").append(cause).append(")");
      }

      message.append('.');

      if(assembly instanceof DynamicBindableVSAssembly bindable &&
         bindable.getPreConditionList() != null)
      {
         ConditionList conditions = bindable.getPreConditionList();
         List<String> parts = new ArrayList<>();

         for(int i = 0; i < conditions.getSize(); i += 2) {
            DataRef attr = conditions.getAttribute(i);

            if(attr != null) {
               parts.add(attr.getName());
            }
         }

         UserVariable[] vars = conditions.getAllVariables();

         if(!parts.isEmpty() || vars.length > 0) {
            message.append(" Check its filter condition(s) on ")
               .append(String.join(", ", parts));

            if(vars.length > 0) {
               message.append(" and variable operand(s) ").append(
                  Arrays.stream(vars).map(UserVariable::getName)
                     .collect(Collectors.joining(", ")));
            }

            message.append('.');
         }
      }

      throw new IllegalArgumentException(message.toString());
   }

   /**
    * Apply table.output.maxcol limit to a VSTableLens before wrapping in RegionTableLens.
    * Must be called before getRegionTableLens(), which captures column count at construction time.
    */
   private void applyMaxColsLimit(VSTableLens lens, String assemblyName) {
      if(lens == null) {
         return;
      }

      int maxCols = VSTableLens.getConfiguredMaxCols();

      if(lens.getColCount() > maxCols) {
         LOG.warn("Table '{}' column count {} exceeds table.output.maxcol limit {}, truncating export.",
            assemblyName, lens.getColCount(), maxCols);
         lens.setMaxCols(maxCols);
      }
   }

   /**
    * Set the observer that is shown each table lens just before the table is written (Bug
    * #80500), so a caller can tell when max.cell.size cut a cell.
    */
   public void setTableObserver(BiConsumer<String, TableLens> tableObserver) {
      this.tableObserver = tableObserver;
   }

   /**
    * Whether the writer shows each table to the table observer itself, with its own column
    * set. Such an exporter (CSV) must not also be observed by the shared export loop, or one
    * table would be reported twice with different column sets.
    */
   protected boolean observesTablesInWriter() {
      return false;
   }

   /**
    * Show a table to the table observer. Must be called on the lens returned by
    * {@code getVSTableLens()}, before {@link #getRegionTableLens}: the region lens is not a
    * table filter, so the cap layer can no longer be found through it.
    */
   protected void observeTable(TableDataVSAssembly assembly, VSTableLens lens) {
      if(tableObserver == null || lens == null || observesTablesInWriter()) {
         return;
      }

      try {
         TableLens observed = lens;

         // a plain table's header row holds its column names; limit the report to the columns
         // the export writes. A crosstab or calc table's columns do not map to the base table.
         if(assembly instanceof TableVSAssembly) {
            lens.initTableGrid(assembly.getVSAssemblyInfo());
            int cols = Math.min(lens.getColCount(),
                                needRegionLens() ? getRegionColCount(assembly, lens) :
                                lens.getColCount());
            int[] widths = lens.getColumnWidths();
            Set<String> headers = new HashSet<>();

            for(int col = 0; col < cols; col++) {
               if(widths == null || col >= widths.length || widths[col] > 0) {
                  headers.add(Tool.toString(lens.getObject(0, col)));
               }
            }

            observed = new ExportedColumnsTableLens(lens, headers);
         }

         tableObserver.accept(assembly.getAbsoluteName(), observed);
      }
      catch(Exception e) {
         LOG.warn("Failed to inspect table for the cell size cap: {}",
                  assembly.getAbsoluteName(), e);
      }
   }

   /**
    * Get the region table lens.
    * @param data the specified table lens.
    * @param table the specified table data assembly.
    */
   protected VSTableLens getRegionTableLens(TableLens data, TableDataVSAssembly table,
                                            ViewsheetSandbox box)
   {
      HighlightTableLens hlens = (HighlightTableLens) Util.getNestedTable(
         data, HighlightTableLens.class);

      if(hlens != null) {
         hlens.setQuerySandbox(box.getConditionAssetQuerySandbox(table.getViewsheet()));
      }

      if(!needRegionLens() && data instanceof VSTableLens || data == null) {
         return (VSTableLens) data;
      }

      VSAssemblyInfo info = table.getVSAssemblyInfo();

      if(data instanceof VSTableLens) {
         ((VSTableLens) data).initTableGrid(info);
      }

      int width = getRegionColCount(table, data);
      int height = getRegionRowCount(table, data);
      return new RegionTableLens(data, height, width);
   }

   /**
    * Check need use the region table lens or not.
    */
   protected boolean needRegionLens() {
      return match;
   }

   /**
    * Get the number of cols to display in a table.
    */
   protected int getRegionColCount(TableDataVSAssembly table, TableLens data) {
      if(isMatchLayout()) {
         TableDataVSAssemblyInfo info =
            (TableDataVSAssemblyInfo) table.getVSAssemblyInfo();

         Insets inset = getTableCardInset(info);
         int totalWidth = table.getPixelSize().width - inset.left - inset.right;
         int w = 0;
         int idx = 0;

         for(idx = 0; idx < data.getColCount(); idx++) {
            w += Double.isNaN(info.getColumnWidth2(idx, data)) ?
               AssetUtil.defw : info.getColumnWidth2(idx, data);

            if(w >= totalWidth) {
               break;
            }
         }

         return idx + 1;
      }
      else {
         return data.getColCount();
      }
   }

   /**
    * Get the number of rows to display in a table.
    */
   protected int getRegionRowCount(TableDataVSAssembly table, TableLens data) {
      if(isMatchLayout() && data instanceof VSTableLens) {
         Dimension size = table.getPixelSize();
         VSTableLens vdata = (VSTableLens) data;

         if(!isPixelLayout()) {
            return Math.max(size.height - AssetUtil.defh, 0);
         }

         TableDataVSAssemblyInfo info =
            (TableDataVSAssemblyInfo) table.getInfo();

         int hrow = 1;

         if(table instanceof CrosstabVSAssembly) {
            VSCrosstabInfo vsinfo =
               ((CrosstabVSAssembly) table).getVSCrosstabInfo();
            hrow = vsinfo != null ?
               Math.max(1, vsinfo.getRuntimeColHeaders().length) : 0;
         }
         else if(table instanceof CalcTableVSAssembly) {
            hrow = ((CalcTableVSAssemblyInfo) info).getHeaderRowCount();
         }

         Viewsheet vs = table.getViewsheet();
         int h = 0;
         int expandH = 0;
         int headerHeight = 0;

         // @by yanie:
         // consider the header row height is set to 0 via script
         // if in this case, we have to add more details rows
         // int invisibleHR = 0;
         // @by klause:
         // when warp text, the header's line count may be not 1.
         int hLineCount = 0;
         int realLineCount = 0;

         for(int i = 0; i < hrow; i++) {
            int rh = AssetUtil.defh;
            int dh = vs.getDisplayRowHeight(true, table.getName(), i);
            int lineCount = vdata.getLineCount(i);
            realLineCount += lineCount;

            if(dh == 0) {
               continue;
            }
            else if(rh < dh) {
               expandH += dh - rh;
            }

            hLineCount += lineCount;
            headerHeight += dh;
         }

         Insets inset = getTableCardInset(info);
         int tableRowsHeight = size.height - headerHeight - inset.top - inset.bottom -
            getTableTitleHeight(table, vdata);

         int displayRowCount = 0;
         // fix bug#77237 The bug#53192 blank-row exemption below is decided by
         // isBlankRowHeightExempt(): crosstabs only by default (bug#53192 was a
         // date-comparison crosstab), and off for exporters whose writers do not clip at the
         // design pixel height (bug#77287). In freehand (calc), plain and embedded tables a
         // blank cell is ordinary data (a formula returning '', a sparse column, a spacer
         // row) and the row is still written, so every row counts toward the design height
         // budget; exempting it lets the export overflow into the assemblies below.
         boolean exemptBlankRows = isBlankRowHeightExempt(table);
         boolean[] significantColumns =
            exemptBlankRows ? findSignificantColumns(data, hLineCount) : null;

         for(int i = hLineCount; i < data.getRowCount(); i++) {
            // fix bug#53192 If the current line contains a null value, the line should not be displayed when export,
            // so the total line height should not accumulate the current line height.
            // When calculating the number of display rows, should add the current row.
            if(exemptBlankRows && !checkDisplayRow(data, i, significantColumns)) {
               displayRowCount++;

               continue;
            }

            h += vs.getDisplayRowHeight(false, table.getName());

            if(h >= tableRowsHeight) {
               h = tableRowsHeight;
               break;
            }
         }

         int displayRowHeight =
            vs.getDisplayRowHeight(false, table.getName());

         // @by stephenwebster, For Bug #8610
         // If all the header rows are hidden, we have to make sure we get the correct
         // first detail row height instead of the first header row height.
         if(hLineCount == 0) {
            displayRowHeight = vs.getDisplayRowHeight(false, table.getName());

            // @by stephenwebster, special case when all header rows are not visible.
            // Make sure to include the number of header row lines in the row count.
            // Use realLineCount to keep track of the real height that the header rows
            // would consume.  This is necessary since printing iterates all rows
            // including header rows.  If the row count for the RegionTableLens does not
            // include the header rows, and you hide the header rows, you end up short
            // when calculating the printing. Stop-gap solution here.
            if(displayRowHeight > 0) {
               hLineCount = realLineCount;
            }
         }

         // @by klause:
         // if the first detail row height is 0, the other detail row height
         // is alse 0, so the region row number is header line count row number.
         // a card shorter than its inset, title and header fits no rows
         return displayRowHeight == 0 ? hLineCount :
            Math.max(0, (int) Math.round((double) h / displayRowHeight) + hLineCount + displayRowCount);
      }
      else {
         data.moreRows(Integer.MAX_VALUE);
         return data.getRowCount();
      }
   }

   /**
    * Determine whether getRegionRowCount() applies the bug#53192 blank-row exemption to
    * the specified table, i.e. whether a data row with a blank cell is left out of the
    * design-height budget (but still included in the returned row count).
    * <p>
    * fix bug#77287 The exemption only inflates the region row count, which is harmless for
    * exporters whose writers clip each table at its design pixel height (PDF, SVG, PNG).
    * Exporters whose writers do not clip at the design pixel height (Excel, PowerPoint)
    * write every row of the region lens, so they must override this to return false,
    * otherwise the table overflows its design height into the assemblies below.
    */
   protected boolean isBlankRowHeightExempt(TableDataVSAssembly table) {
      return table instanceof CrosstabVSAssembly;
   }

   private boolean checkDisplayRow(TableLens tableLens, int row, boolean[] significantColumns) {
      for(int i = 0; i < tableLens.getColCount(); i++) {
         // A column that is blank in every row over the range checkDisplayRow() is
         // ever called for (no cellBinding ever populates it, e.g. a structural gap
         // column) carries no per-row signal at all -- it can never distinguish a
         // genuinely hidden/filtered row (bug#53192) from a normal one, so it must
         // not be allowed to exempt a row on its own.
         if(!significantColumns[i]) {
            continue;
         }

         Object object = tableLens.getObject(row, i);

         if(Tool.equals(Tool.toString(object), "") && !isMergedContinuationCell(tableLens, row, i)) {
            return false;
         }
      }

      return true;
   }

   /**
    * Determine which columns ever hold a non-blank value across the row range
    * checkDisplayRow() is evaluated over (data rows only; header rows are handled
    * separately and never passed to checkDisplayRow()). A column that is blank in
    * every one of those rows (e.g. a design column with no cellBinding defined at
    * all) is excluded from checkDisplayRow()'s blank-column exemption check, since
    * it can never carry a genuine hidden/filtered-row signal.
    */
   private boolean[] findSignificantColumns(TableLens tableLens, int startRow) {
      int colCount = tableLens.getColCount();
      boolean[] significant = new boolean[colCount];
      int remaining = colCount;

      for(int r = startRow; r < tableLens.getRowCount() && remaining > 0; r++) {
         for(int c = 0; c < colCount; c++) {
            if(!significant[c] && !Tool.equals(Tool.toString(tableLens.getObject(r, c)), "")) {
               significant[c] = true;
               remaining--;
            }
         }
      }

      return significant;
   }

   /**
    * Check if the cell at (row, col) is blank because it's a continuation row of a
    * vertically spanning (merged) cell anchored at an earlier row, as opposed to being
    * genuinely empty/hidden. Such rows should not be exempted from the height budget in
    * getRegionRowCount(), since a merged-cell group still occupies real vertical space.
    */
   private boolean isMergedContinuationCell(TableLens tableLens, int row, int col) {
      for(int r = row - 1; r >= 0; r--) {
         Object object = tableLens.getObject(r, col);

         if(!Tool.equals(Tool.toString(object), "")) {
            Dimension span = tableLens.getSpan(r, col);
            return span != null && r + span.height > row;
         }
      }

      return false;
   }

   /**
    * Export one single viewsheet to document.
    * @param box the viewsheet sandbox.
    * @parma sheet the sheet name.
    */
   @Override
   public void export(ViewsheetSandbox box, String sheet, XPortalHelper helper)
         throws Exception
   {
      export(box, sheet, 0, helper);
   }

   /**
    * Export one single viewsheet to document.
    * @param box the viewsheet sandbox.
    * @parma sheet the sheet name.
    * @parma index the sheet index, Current View is 0, bookmark1 is 1, etc.
    */
   @Override
   public void export(ViewsheetSandbox box, String sheet, int index,
                      XPortalHelper helper)
      throws Exception
   {
      export(box, sheet, index, helper, true);
   }

   /**
    * Export one single viewsheet to document.
    * @param box the viewsheet sandbox.
    * @parma sheet the sheet name.
    * @parma index the sheet index, Current View is 0, bookmark1 is 1, etc.
    */
   public void export(ViewsheetSandbox box, String sheet, int index,
                      XPortalHelper helper, boolean cloneVs)
      throws Exception
   {
      // the export replaces the sheet of the runtime viewsheet until it is done. An overlapping
      // export would take the replacement for the original and leave it in the viewer (#85033)
      synchronized(getExportLock()) {
         // a failing component script is skipped, not fatal, anywhere in the export (Bug #81796)
         try(ViewsheetSandbox.ExportScriptSkip skip = ViewsheetSandbox.skipScriptErrorsForExport()) {
            Consumer<Viewsheet> look = getExportLook(box);

            if(look != null) {
               // drawn from a private view of the sandbox, which nobody else reads or changes. The
               // colours go in before CSS and scripts run, which then win over them
               export0(box.createExportView(look), box, sheet, index, helper, false);
            }
            else {
               export0(box, box, sheet, index, helper, cloneVs);
            }
         }
         finally {
            box.clearExportSkippedScript();
         }
      }
   }

   /**
    * @param box the sandbox to draw from.
    * @param source the sandbox the caller exports, the same or the one that box is a view of.
    */
   private void export0(ViewsheetSandbox box, ViewsheetSandbox source, String sheet, int index,
                        XPortalHelper helper, boolean cloneVs)
      throws Exception
   {
      this.index = index;
      this.box = box;
      expandedCharts.clear();
      cappedCharts.clear();
      darkOptOutTitles.clear();
      darkCards.clear();
      Viewsheet origViewsheet = box.getViewsheet();
      Viewsheet exported = null;
      box.beginExport();

      try {
         // vs may be modified (e.g. expand table) so we should make
         // a copy. otherwise exporting from scheduler may carry the
         // email setting in subsequent save-to-server
         Viewsheet viewsheet = box.getViewsheet();
         LogUtil.PerformanceLogEntry logEntry = new LogUtil.PerformanceLogEntry();

         if(cloneVs) {
            viewsheet = viewsheet.clone();
         }

         exported = viewsheet;
         box.setViewsheet(viewsheet, false);
         this.viewsheet = viewsheet;
         LayoutInfo layoutInfo = viewsheet.getLayoutInfo();

         if(layoutInfo != null && layoutInfo.hasViewsheetLayout()) {
            viewsheet.clearLayoutState();
         }

         if(rvs != null && viewsheet.getAssemblies() != null) {
            if(box != source) {
               // a private view of the sandbox, see getExportLook
               refreshLightAnnotations(box, source);
            }
            else {
               rvs.showExportCopy(viewsheet);
               refreshAnnotations(viewsheet);

               // Nothing below reads the runtime viewsheet. A bookmark is drawn from its own sandbox,
               // so give the viewer its sheet back before the drawing
               if(rvs.getViewsheetSandbox().filter(rbox -> rbox == source).isEmpty()) {
                  rvs.hideExportCopy();
               }
            }
         }

         rmap = new HashMap<>();
         cmap = new HashMap<>();

         // log viewsheet execution
         Date execTimestamp = null;
         ExecutionRecord executionRecord = null;

         if(log) {
            XSessionService sessionService = XSessionService.getService();
            String userSessionID = box.getUser() == null ?
                                   sessionService.createSessionID(XSessionService.USER, null) :
                                   ((XPrincipal) box.getUser()).getSessionID();
            String objectName = entry.getDescription();
            String execSessionID = sessionService.createSessionID(
               XSessionService.EXPORE_VIEW, entry.getName());
            String objectType = ExecutionRecord.OBJECT_TYPE_VIEW;
            String execType = ExecutionRecord.EXEC_TYPE_START;
            execTimestamp = new Date(System.currentTimeMillis());
            logEntry.setStartTime(execTimestamp.getTime());

            executionRecord = new ExecutionRecord(execSessionID,
                                                  userSessionID, objectName, objectType, execType,
                                                  execTimestamp,
                                                  ExecutionRecord.EXEC_STATUS_SUCCESS, null);
            Audit.getInstance().auditExecution(executionRecord, box.getUser());
            executionRecord = new ExecutionRecord(execSessionID,
                                                  userSessionID, objectName, objectType,
                                                  ExecutionRecord.EXEC_TYPE_FINISH,
                                                  execTimestamp,
                                                  ExecutionRecord.EXEC_STATUS_SUCCESS, null);
         }

         Thread thread = Thread.currentThread();

         if(thread instanceof GroupedThread) {
            GroupedThread pthread = (GroupedThread) thread;

            if(executionRecord == null) {
               pthread.addRecord(LogContext.DASHBOARD, sheet);
            }
            else {
               if(pthread.getRecord(executionRecord) != null) {
                  pthread.removeRecord(executionRecord);
               }

               pthread.addRecord(executionRecord);
            }
         }

         try {
            if(log && executionRecord != null) {
               execTimestamp = new Date(System.currentTimeMillis());
               executionRecord.setExecTimestamp(execTimestamp);
               executionRecord.setExecStatus(ExecutionRecord.EXEC_STATUS_SUCCESS);
               executionRecord.setExecError(sheet);
            }
         }
         catch(Exception ex) {
            LOG.error("Failed to update execution record", ex);

            if(log && executionRecord != null) {
               execTimestamp = new Date(System.currentTimeMillis());
               executionRecord.setExecTimestamp(execTimestamp);
               executionRecord.setExecStatus(ExecutionRecord.EXEC_STATUS_FAILURE);
               executionRecord.setExecError(ex.getMessage());
            }
         }
         finally {
            if(log && executionRecord != null) {
               Audit.getInstance().auditExecution(executionRecord, box.getUser());
            }

            if(executionRecord != null && executionRecord.getExecTimestamp() != null) {
               logEntry.setFinishTime(executionRecord.getExecTimestamp().getTime());
               LogUtil.logPerformance(logEntry);
            }
         }

         String ftype = getFileType(fileType);

         // log export action
         if(logExport) {
            XPrincipal principal = (XPrincipal) box.getUser();
            Timestamp exportTimestamp = new Timestamp(System.currentTimeMillis());
            ExportRecord exportRecord = null;
            String objectName = entry.getDescription();

            if(principal != null) {
               IdentityID principalID = principal == null ? null : IdentityID.getIdentityIDFromKey(principal.getName());
               exportRecord = new ExportRecord(principalID.getName(), objectName,
                                               ExportRecord.OBJECT_TYPE_VIEWSHEET, ftype,
                                               exportTimestamp, Tool.getHost());
            }

            if(exportRecord != null) {
               Audit.getInstance().auditExport(exportRecord, principal);
            }

            setLogExport(false);
         }

         viewsheet.setPrintMode(true);
         box.setExportFormat(ftype);
         viewsheet.updateCSSFormat(ftype, null, box);
         AssetQuerySandbox assetQuerySandbox = box.getAssetQuerySandbox();

         if(assetQuerySandbox != null) {
            assetQuerySandbox.setActive(true);
         }

         try {
            executeViewDynamicValues(viewsheet, box);
         }
         catch(ScriptException scriptException) {
            // a dynamic value that read a table that failed to load for a reader that has to
            // fail, e.g. a scheduled run, has no value: exporting past it would leave the
            // property unset, e.g. a blank text (#78518)
            TableLoadException.rethrow(scriptException);
            // say so on the document, as for a failed component script (#82120)
            box.skipExportDynamicValueError(viewsheet.getName(), scriptException);
            LOG.warn("Failed to execute dynamic values: {}", scriptException.getMessage());
         }
         catch(Exception ex) {
            TableLoadException.rethrow(ex);
            rethrowCardStop(ex);
            LOG.error("Failed to execute dynamic values", ex);
         }

         prepareSheet(viewsheet, sheet, box);
         viewsheet = this.viewsheet; // maybe cloned
         viewsheet.calcChildZIndex();
         Assembly[] assemblies = viewsheet.getAssemblies(true, true);
         sortAssemblies(assemblies);

         try {
            for(int i = 0; i < assemblies.length; i++) {
               try {
                  VSAssembly assembly = (VSAssembly) assemblies[i];

                  if(!needExport(assembly) ||
                     viewsheet.getWarningTextAssembly(false) == assembly)
                  {
                     continue;
                  }

                  prepareAssembly(assembly);

                  int type = assembly.getAssemblyType();
                  String name = assembly.getAbsoluteName();
                  VSTableLens lens = null;

                  switch(type) {
                  case AbstractSheet.IMAGE_ASSET:
                     writeImageAssembly((ImageVSAssembly) assembly, helper);
                     break;
                  case AbstractSheet.THERMOMETER_ASSET:
                     writeThermometer((ThermometerVSAssembly) assembly);
                     break;
                  case AbstractSheet.GAUGE_ASSET:
                     writeGauge((GaugeVSAssembly) assembly);
                     break;
                  case AbstractSheet.SLIDING_SCALE_ASSET:
                     writeSlidingScale((SlidingScaleVSAssembly) assembly);
                     break;
                  case AbstractSheet.CYLINDER_ASSET:
                     writeCylinder((CylinderVSAssembly) assembly);
                     break;
                  case AbstractSheet.TEXT_ASSET:
                     TextVSAssembly text = (TextVSAssembly) assembly;

                     if(drawsCards() && KpiCardDrawing.isDrawn(text)) {
                        writeCard(text, box.getVariableTable());
                     }
                     else {
                        writeText(box.getVariableTable(), text.toFlatText());
                     }

                     break;
                  case AbstractSheet.TEXTINPUT_ASSET:
                     writeTextInput((TextInputVSAssembly) assembly);
                     break;
                  case AbstractSheet.SPINNER_ASSET:
                     writeSpinner((SpinnerVSAssembly) assembly);
                     break;
                  case AbstractSheet.COMBOBOX_ASSET:
                     writeComboBox((ComboBoxVSAssembly) assembly);
                     break;
                  case AbstractSheet.CHECKBOX_ASSET:
                     writeCheckBox((CheckBoxVSAssembly) assembly);
                     break;
                  case AbstractSheet.RADIOBUTTON_ASSET:
                     writeRadioButton((RadioButtonVSAssembly) assembly);
                     break;
                  case AbstractSheet.TAB_ASSET:
                     writeVSTab((TabVSAssembly) assembly);
                     break;
                  case AbstractSheet.SLIDER_ASSET:
                     writeSlider((SliderVSAssembly) assembly);
                     break;
                  case AbstractSheet.TIME_SLIDER_ASSET:
                     writeTimeSlider((TimeSliderVSAssembly) assembly);
                     break;
                  case AbstractSheet.CALENDAR_ASSET:
                     writeCalendar((CalendarVSAssembly) assembly);
                     break;
                  case AbstractSheet.SELECTION_LIST_ASSET:
                     writeSelectionList((SelectionListVSAssembly) assembly);
                     break;
                  case AbstractSheet.SELECTION_TREE_ASSET:
                     writeSelectionTree((SelectionTreeVSAssembly) assembly);
                     break;
                  case AbstractSheet.TABLE_VIEW_ASSET:
                  case AbstractSheet.EMBEDDEDTABLE_VIEW_ASSET:
                     lens = box.getVSTableLens(name, false, 1);
                     checkFailedQuery(assembly, lens);
                     // Bug #74374, apply table.output.maxcol limit before getRegionTableLens(),
                     // which captures column count at construction time in its own ccount field,
                     // bypassing VSTableLens.maxCols. Same fix pattern as VsToReportConverter (Bug #74000).
                     applyMaxColsLimit(lens, assembly.getName());
                     observeTable((TableDataVSAssembly) assembly, lens);
                     lens = getRegionTableLens(lens, (TableVSAssembly) assembly, box);
                     writeTable((TableVSAssembly) assembly, lens);
                     break;
                  case AbstractSheet.CROSSTAB_ASSET:
                     lens = box.getVSTableLens(name, false, 1);
                     checkFailedQuery(assembly, lens);
                     applyMaxColsLimit(lens, assembly.getName());
                     observeTable((TableDataVSAssembly) assembly, lens);
                     lens = getRegionTableLens(lens, (CrosstabVSAssembly) assembly, box);
                     writeCrosstab((CrosstabVSAssembly) assembly, lens);
                     break;
                  case AbstractSheet.FORMULA_TABLE_ASSET:
                     lens = box.getVSTableLens(name, false, 1);
                     checkFailedQuery(assembly, lens);
                     applyMaxColsLimit(lens, assembly.getName());
                     observeTable((TableDataVSAssembly) assembly, lens);
                     lens = getRegionTableLens(lens, (CalcTableVSAssembly) assembly, box);
                     writeCalcTable((CalcTableVSAssembly) assembly, lens);
                     break;
                  case AbstractSheet.CHART_ASSET:
                     ChartVSAssembly chart = (ChartVSAssembly) assembly;
                     ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
                     TextVSAssembly titleObj = null;
                     ResolvedRichTitle rich = null;
                     ResolvedFootnote footnote = null;
                     int footerBand = 0;
                     info.setScalingRatio(new DimensionD(1.0, 1.0));
                     Point pos = viewsheet.getPixelPosition(info);
                     Dimension size = info.getPixelSize();

                     writeChartBackgroundShape(chart, info, pos, size);

                     if(info.isTitleVisible()) {
                        chart = chart.clone();
                        info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();

                        String title = info.getTitle();
                        int theight = info.getExportTitleHeight();
                        TableDataPath tpath = new TableDataPath(-1, TableDataPath.TITLE);

                        titleObj = new TextVSAssembly();
                        TextVSAssemblyInfo titleInfo = (TextVSAssemblyInfo) titleObj.getInfo();

                        Insets padding = info.getPadding();
                        titleInfo.setPixelOffset(new Point(pos.x + padding.left,
                                                           pos.y + padding.top));
                        titleInfo.setPixelSize(
                           new Dimension(size.width - padding.left - padding.right, theight));
                        // a rich title keeps the lane chrome and is drawn over it as an image
                        titleObj.setTextValue(info.isRichTitleActive() ? "" : title);
                        titleInfo.setFormatInfo(info.getFormatInfo());

                        // the chart title is drawn via writeText using its OBJECT format, so seed the
                        // resolved modern title background/foreground onto a private object-format copy
                        // (the chart body format is untouched); gated + defaults-only, gate-off is
                        // byte-identical
                        VizContext ctx = VizContext.of(info);

                        if(ctx.modern) {
                           VSCompositeFormat titleFmt = info.getFormatInfo().getFormat(tpath, false);
                           FormatInfo titleFmtInfo = titleInfo.getFormatInfo().clone();
                           VSCompositeFormat objFmt =
                              titleFmtInfo.getFormat(VSAssemblyInfo.OBJECTPATH);
                           objFmt = objFmt == null ? new VSCompositeFormat() : objFmt.clone();

                           if(titleFmt != null && titleFmt.getBackground() != null) {
                              objFmt.getDefaultFormat().setBackgroundValue(String.format(
                                 "0x%06x", titleFmt.getBackground().getRGB() & 0xFFFFFF));
                           }

                           if(titleFmt != null && titleFmt.getForeground() != null) {
                              objFmt.getDefaultFormat().setForegroundValue(String.format(
                                 "0x%06x", titleFmt.getForeground().getRGB() & 0xFFFFFF));
                           }

                           titleFmtInfo.setFormat(VSAssemblyInfo.OBJECTPATH, objFmt);
                           titleInfo.setFormatInfo(titleFmtInfo);
                        }

                        titleInfo.setPadding(info.getTitlePadding());
                        titleInfo.setZIndex(info.getZIndex());

                        Hyperlink titleLink = info.getTitleLinkValue();

                        if(titleLink != null) {
                           titleInfo.setHyperlink(titleLink);
                        }
                     }

                     // fitCharts: no expanded graph is needed, the real size graph is written
                     // (Bug #84880)
                     VGraphPair pair = box.getVGraphPair(name, true, null, true, 1, fitCharts);

                     // the title takes its series colours from the plot just built
                     if(titleObj != null) {
                        ChartSeriesTable.record(pair, info);
                        rich = info.resolveRichTitle(richTitleDark(info, name), true);
                        footnote = info.getFootnote(size.width, size.height,
                                                    footerDark(info, name));
                     }

                     // the footer shows when the data of that plot was read, with any title
                     ChartDataTime.record(pair, info);
                     ResolvedRichTitle footer = info.resolveFooter(
                        size.width, size.height, false, footerDark(info, name));

                     if(footer != null) {
                        footerBand = footer.getLaneHeight() + TitleFooter.GAP;
                     }

                     DataSet data = (DataSet) box.getData(name);
                     boolean imgOnly = exportChartAsImage(chart);
                     data = data == null && pair != null ? pair.getData() : data;

                     VGraph graph = null;
                     boolean realSize = isRealSizeChart(name);

                     if(data != null && !(data.getRowCount() <= 0 && data.getColCount() <= 0)) {
                        graph = getChartGraph(name, pair);
                     }

                     Hyperlink emptyPlotLink = info.getEmptyPlotLinkValue();

                     // emit before writeChart so per-region links overlay on top
                     if(emptyPlotLink != null) {
                        int titleHeight = info.isTitleVisible() ? info.getExportTitleHeight() : 0;
                        int band = footerBand + (footnote == null ? 0 : footnote.getBand());
                        // the plot area, so the same padding the graph is laid out and drawn with
                        Insets padding = info.getLayoutPadding();
                        Insets2D border = getBorderOffset(info.getFormat());
                        Rectangle2D chartBounds = new Rectangle2D.Double(
                           pos.x + padding.left + border.left,
                           pos.y + padding.top + border.top + titleHeight,
                           size.width - padding.left - padding.right - border.left - border.right,
                           size.height - padding.top - padding.bottom - border.top - border.bottom - titleHeight - band);
                        writeEmptyPlotHyperlink(new Hyperlink.Ref(emptyPlotLink), graph, chartBounds);
                     }

                     if(graph != null) {
                        Rectangle2D bounds = graph.getBounds();
                        // chart not included in onlyDataComponents. (59989)
                        boolean needSlice = !isMatchLayout() && !isOnlyDataComponents() &&
                           bounds.getWidth() * bounds.getHeight() > EXPORT_SIZE * EXPORT_SIZE;
                        // an expanded graph can run past the plot, it stops at the bands under it
                        chartFootnote = footnote;
                        chartFooterBand = footerBand;

                        try {
                           if(!needSlice) {
                              writeChart(chart, graph, data, imgOnly);
                           }
                           else {
                              writeSliceChart(chart, data, pair, realSize, imgOnly);
                           }
                        }
                        finally {
                           chartFootnote = null;
                           chartFooterBand = 0;
                        }
                     }

                     if(titleObj != null) {
                        titleObj.setViewsheet(assembly.getViewsheet());
                        prepareAssembly(titleObj);
                        writeText(titleObj);

                        if(rich != null) {
                           writeRichTitle(titleObj, info, rich);
                        }

                        if(footnote != null) {
                           // above the footer
                           writeFootnote(assembly, info, footnote, pos,
                                         new Dimension(size.width, size.height - footerBand));
                        }
                     }

                     if(footer != null) {
                        writeFooter(assembly, info, footer, pos, size);
                     }

                     break;
                  case AbstractSheet.GROUPCONTAINER_ASSET:
                     writeGroupContainer((GroupContainerVSAssembly) assembly, helper);
                     break;
                  case AbstractSheet.LINE_ASSET:
                  case AbstractSheet.RECTANGLE_ASSET:
                  case AbstractSheet.OVAL_ASSET:
                     writeShape((ShapeVSAssembly) assembly);
                     break;
                  case AbstractSheet.CURRENTSELECTION_ASSET:
                     writeCurrentSelection((CurrentSelectionVSAssembly) assembly);
                     break;
                  case AbstractSheet.SUBMIT_ASSET:
                     writeSubmit((SubmitVSAssembly) assembly);
                     break;
                  case AbstractSheet.ANNOTATION_ASSET:
                     writeAnnotation((AnnotationVSAssembly) assembly);
                     break;
                  case AbstractSheet.ANNOTATION_LINE_ASSET:
                  case AbstractSheet.ANNOTATION_RECTANGLE_ASSET:
                     break;
                  default:
                     throw new RuntimeException("Unsupported assembly found:" +
                                                   assembly);
                  }
               }
               catch(SheetMaxRowsException maxrows) {
                  // only this component is cut by the row limit; keep writing the remaining
                  // components, the warning is written once after the loop
                  setMaxRows(maxrows.getMaxRows());
               }
            }

            TextVSAssembly warningText = viewsheet.getWarningTextAssembly(false);

            if(warningText != null) {
               VSUtil.setAutoSizeTextHeight(warningText.getInfo(), viewsheet);
               viewsheet.adjustWarningTextPosition();
               writeText(box.getVariableTable(), warningText);
            }
         }
         catch(SheetMaxRowsException maxrows) {
            setMaxRows(maxrows.getMaxRows());
         }

         if(isExceedQueryMax(assemblies, box)) {
            String vsobj = XUtil.VS_ASSEMBLY.get();
            String mstr = SreeEnv.getProperty("query.runtime.maxrow");
            String warning = Catalog.getCatalog().getString(
               "viewer.viewsheet.common.maxRows",
               (vsobj != null) ? vsobj : "Viewsheet", mstr);
            VSCompositeFormat format = new VSCompositeFormat();
            format.getUserDefinedFormat().setForeground(Color.RED);
            writeWarningText(assemblies, warning, format);
         }

         writeAdditionalTipMessage();

         if(getMaxRows() != 0) {
            String warning = "";

            if(fileType == FileFormatInfo.EXPORT_TYPE_POWERPOINT ||
               fileType == FileFormatInfo.EXPORT_TYPE_PDF)
            {
               warning = Catalog.getCatalog().getString("vs.export.pdfppttable", getMaxRows());
            }
            else if(fileType == FileFormatInfo.EXPORT_TYPE_EXCEL) {
               warning = Catalog.getCatalog().getString("vs.export.excel.maxrows", getMaxRows());
            }

            VSCompositeFormat format = new VSCompositeFormat();
            format.getUserDefinedFormat().setForeground(Color.RED);
            writeWarningText(assemblies, warning, format);
         }

         box.setExportFormat(null);
      }
      finally {
         box.endExport();

         if(rvs != null) {
            rvs.hideExportCopy();
         }

         // a refresh or a bookmark may have replaced the copy, which then is out of use
         if(exported != null && box.getViewsheet() == exported) {
            box.setViewsheet(origViewsheet, false);
         }

         fixFileError();
      }
   }

   /**
    * The lock to hold while the sheet of the exported sandbox is replaced: the export lock of the
    * runtime viewsheet, as in the services that export its current view, or this exporter when there
    * is none.
    */
   protected final Object getExportLock() {
      return rvs == null ? this : RuntimeViewsheet.getExportLock(rvs);
   }

   private void refreshAnnotations(Viewsheet viewsheet) throws Exception {
      for(Assembly assembly : viewsheet.getAssemblies()) {
         if(assembly instanceof VSAssembly) {
            AnnotationVSUtil.refreshAllAnnotations(rvs, (VSAssembly) assembly, null, null);
         }
      }
   }

   /**
    * Place the annotations as an export as designed does, from the data of the runtime viewsheet's
    * sandbox, but without showing the light copy to other requests.
    */
   private void refreshLightAnnotations(ViewsheetSandbox box, ViewsheetSandbox source)
      throws Exception
   {
      ViewsheetSandbox live = rvs.getViewsheetSandbox().orElse(null);
      ViewsheetSandbox view =
         live == null || live == source ? box : live.createExportView(box.getViewsheet());
      rvs.runWithExportView(view, () -> {
         refreshAnnotations(box.getViewsheet());
         return null;
      });
   }

   @Override
   public final void setLightExport(boolean light) {
      this.light = light && supportsLightExport();
   }

   /**
    * Whether MODERN_DARK content is exported with the MODERN_LIGHT look.
    */
   protected final boolean isLightExport() {
      return light;
   }

   /**
    * The change that a private copy of the sheet needs before this export draws it, or null when
    * the export draws the sheet as it is. It lightens dark content when the option asks for it
    * (PDF), and brings a Follow dashboard that shows its viewer's dark look back to the canonical
    * light state, as a scheduled run draws it, in every format that has a look. Always dark and
    * Always light dashboards keep what they show.
    */
   protected final Consumer<Viewsheet> getExportLook(ViewsheetSandbox box) {
      boolean follow = drawsLook() && box != null && FollowPortal.needsCanonicalLight(box.getViewsheet());

      if(!light && !follow) {
         return null;
      }

      return copy -> {
         if(follow) {
            FollowPortal.toCanonicalLight(copy);
         }

         if(light) {
            VizModernizeUtil.applyLightForExport(copy);
         }
      };
   }

   /**
    * Whether this format draws the colours of a dashboard. A data only format has no look to
    * bring back to the canonical light state.
    */
   protected boolean drawsLook() {
      return true;
   }

   /**
    * Whether this format can export dark content light.
    */
   protected boolean supportsLightExport() {
      return false;
   }

   protected boolean supportChartSlices() {
      return true;
   }

   /**
    * Check if the real size graph should be written for the chart instead of the
    * expanded graph.
    * @param name the absolute name of the chart assembly.
    */
   protected boolean isRealSizeChart(String name) {
      // the chart assembly has been expanded to show the whole chart. the pair is
      // re-generated at the expanded size and the real size graph is laid out to fill
      // the expanded assembly. the expanded graph of the new pair may still be larger
      // than the assembly (e.g. the plot resize ratio is a percent of the current plot
      // size) and would be clipped. (77224)
      // if the expanded size is capped, the real size graph would squeeze all the
      // rows/columns into the capped size, write the expanded graph (clipped) at its
      // natural size instead. (77978)
      // fitCharts: the real size graph is laid out at the assembly size, all the rows/columns
      // squeezed into the region, same as the print layout export (Bug #84880)
      return fitCharts || isMatchLayout() ||
         expandedCharts.contains(name) && !cappedCharts.contains(name);
   }

   /**
    * Get the graph to write for the chart.
    * @param name the absolute name of the chart assembly.
    * @param pair the graph pair of the chart.
    */
   protected VGraph getChartGraph(String name, VGraphPair pair) {
      return !isRealSizeChart(name) && supportChartSlices() ?
         pair.getExpandedVGraph() : pair.getRealSizeVGraph();
   }

   /**
    * Write slice chart.
    */
   protected void writeSliceChart(ChartVSAssembly assembly, DataSet data,
                                  VGraphPair pair, boolean match,
                                  boolean imgOnly) {
      VGraph graph = match ? pair.getRealSizeVGraph() : pair.getExpandedVGraph();
      ChartVSAssembly nassembly = assembly.clone();
      ChartVSAssemblyInfo ninfo = (ChartVSAssemblyInfo) nassembly.getVSAssemblyInfo();
      Viewsheet vs = ninfo.getViewsheet();
      BufferedImage img;

      Dimension pixelSize = ninfo.getPixelSize();
      Point pixelOff = ((FloatableVSAssemblyInfo) ninfo).getPixelOffset();

      final VSChart chart = new VSChart(vs);
      chart.setViewsheet(vs);
      chart.setTheme(theme);
      chart.setAssemblyInfo(ninfo.clone());

      Integer[] xs = slice(ninfo, true);
      Integer[] ys = slice(ninfo, false);

      pixelOff = pixelOff == null ? new Point(0, 0) : pixelOff;
      pixelOff = new Point(Math.max(0, pixelOff.x), Math.max(0, pixelOff.y));
      // position and end position of the chart info
      Integer sx = ninfo.getPixelOffset().x;
      Integer sy = ninfo.getPixelOffset().y;
      Integer ex = ninfo.getPixelOffset().x + ninfo.getPixelSize().width;
      Integer ey = ninfo.getPixelOffset().y + ninfo.getPixelSize().height;
      // the pieces paint the whole box, their graph stops at the bands under the plot
      double graphBottom = hasChartBands() ? getChartBandsTop(ninfo) : Double.NaN;
      boolean firstTime = true;

      for(int i = 0; i < ys.length; i++) {
         for(int j = 0; j < xs.length; j++) {
            // next row and column
            Integer nr = i == ys.length - 1 ? ey : ys[i + 1];
            Integer nc = j == xs.length - 1 ? ex : xs[j + 1];
            // current vschart's info position and size
            Point infostart = new Point(xs[j].intValue(), ys[i].intValue());
            Dimension infosize = new Dimension(nc.intValue() - xs[j].intValue(),
                                               nr.intValue() - ys[i].intValue());
            // current piece image's position and size
            Point chartstart = new Point(Math.max(0,infostart.x - pixelOff.x),
                                         Math.max(0, infostart.y - pixelOff.y));
            Dimension chartsize = getSize(xs[j], nc, ys[i], nr, vs);

            if(chartsize.width > 0 && chartsize.height > 0) {
               updateAssembly(nassembly, infostart, infosize);
               img = hasChartBands() ?
                  pair.getImage(match, chartstart, chartsize, chart, graphBottom) :
                  pair.getImage(match, chartstart, chartsize, chart);
               // here do not need the param for image position and size,
               // the nassembly will handle it
               writeChart(assembly, nassembly, graph, data, img, firstTime, imgOnly);
               firstTime = false;
            }
         }
      }
   }

   /**
    * Get the height the info footnote and the footer of the chart being written take off its
    * plot, with the gaps above them.
    */
   protected int getChartBands() {
      return chartFooterBand + (chartFootnote == null ? 0 : chartFootnote.getBand());
   }

   private boolean hasChartBands() {
      return getChartBands() > 0;
   }

   // the top of what is drawn under the chart's plot, from the top of its box
   private double getChartBandsTop(ChartVSAssemblyInfo info) {
      return info.getPixelSize().height - info.getFootnoteInsets().bottom - getChartBands() +
         ResolvedFootnote.GAP;
   }

   /**
    * Get the image with padding defined in chart info.
    * @param graph graph rendering without padding.
    */
   protected BufferedImage getImageWithPadding(ChartVSAssemblyInfo info, BufferedImage graph) {
      Insets padding = info.getLayoutPadding();
      // dpi is x2
      BufferedImage outer = new BufferedImage(
         graph.getWidth() + padding.left * 2 + padding.right * 2,
         graph.getHeight() + padding.top * 2 + padding.bottom * 2,
         BufferedImage.TYPE_INT_ARGB);

      VSCompositeFormat fmt = info.getFormat();
      Graphics2D g = (Graphics2D) outer.getGraphics();
      final Color background = fmt.getBackground();

      if(background != null) {
         g.setColor(background);
      }
      else {
         g.setColor(new Color(255, 255, 255, 0));
      }

      g.fillRect(0, 0, outer.getWidth(), outer.getHeight());
      g.drawImage(graph, padding.left * 2, padding.top * 2, null);
      g.dispose();

      return outer;
   }

   /**
    * Update the assembly.
    */
   private void updateAssembly(ChartVSAssembly assembly, Point infostart, Dimension infosize) {
      assembly.setPixelSize(infosize);
      assembly.setPixelOffset(infostart);
   }

   /**
    * Get piece chart size.
    * @param col the current slice image's start column.
    * @param ncol the next slice image's start column.
    * @param row the current slice image's start row.
    * @param nrow the next slice image's start row.
    * @param vs the viewsheet.
    */
   private Dimension getSize(Integer col, Integer ncol,
                             Integer row, Integer nrow, Viewsheet vs) {
      Dimension size = new Dimension(ncol.intValue() - col.intValue(),
                                     nrow.intValue() - row.intValue());
      return size;
   }

   /**
    * Slice the rows or columns, make sure after slice, each row or column is
    * just in grid.
    * @param info the assembly info
    * @param sliceWidth identify to slice width or height, true to slice width, false
    *  to slcie height.
    */
   private Integer[] slice(VSAssemblyInfo info, boolean sliceWidth) {
      // Deprecated exporter logic, needs updating
      // @damianwysocki, Bug #9543
      // Removed grid, this logic needs to be updated
      Viewsheet vs = info.getViewsheet();
      Point start = info.getPixelOffset();
      Dimension size = info.getPixelSize();

      java.util.List slices = new ArrayList();
      int from = sliceWidth ? start.x : start.y;
      int to = sliceWidth ? size.width : size.height;
      to = from + to;

      int current = from;
      slices.add(current);
      double sz = 0;

      for(int i = from + 1; i <= to; i++) {
         Dimension dim = new Dimension(sliceWidth ? i - current : 0, sliceWidth ? 0 : i - current);
         sz = sliceWidth ? dim.width : dim.height;

         if(sz > EXPORT_SIZE) {
            // if the one col or row larger than EXPORT_SIZE, force to export
            if(i == current + 1) {
               current = i;
            }
            else {
               i--;
               current = i;
            }

            slices.add(current);
         }
      }

      Integer[] ints = new Integer[slices.size()];
      slices.toArray(ints);

      return ints;
   }

   /**
    * Write the slice chart.
    * @param originalAsm the original chart vs assembly.
    * @param asm the slice chart vs assembly.
    * @param graph the vgraph to paint chart.
    * @param data the data set.
    * @param img the buffered image of the slice chart.
    * @param firstTime the first to write a slice chart of the whole chart.
    */
   protected abstract void writeChart(ChartVSAssembly originalAsm,
                                      ChartVSAssembly asm, VGraph graph,
                                      DataSet data, BufferedImage img,
                                      boolean firstTime, boolean imgOnly);

   /**
    * Write the warning text.
    */
   protected abstract void writeWarningText(Assembly[] assemblies,
                                            String warning,
                                            VSCompositeFormat format);

   /**
    * Write the additional tip message.
    */
   protected void writeAdditionalTipMessage(){}

   /**
    * Set max rows.
    */
   protected void setMaxRows(int maxRows) {
      this.maxRows = maxRows;
   }

   /**
    * Get max rows.
    */
   protected int getMaxRows() {
      return maxRows;
   }

   /**
    * Where a container child's match-layout clip and visibility are measured from. A marked list
    * is measured from where the container draws it, which is where the viewer stacks it too; its
    * stored offset is an old stacking the container no longer draws. Any other child keeps the
    * stored offset.
    */
   private static int getContainerChildTop(CurrentSelectionVSAssembly container, VSAssembly child) {
      if(child.getAssemblyType() == Viewsheet.SELECTION_LIST_ASSET &&
         child.getVSAssemblyInfo().getVizMark() != null)
      {
         return (int) CoordinateHelper.getContainerChildTop(
            container, child, container.getPixelOffset().y, null);
      }

      return child.getPixelOffset().y;
   }

   /**
    * This method is called before writing the specified assembly.
    */
   protected void prepareAssembly(VSAssembly assembly) {
      if(match && (assembly.getAssemblyType() == Viewsheet.TIME_SLIDER_ASSET ||
         assembly.getAssemblyType() == Viewsheet.SELECTION_LIST_ASSET))
      {
         Assembly container = assembly.getContainer();

         if(container instanceof CurrentSelectionVSAssembly) {
            CurrentSelectionVSAssembly csAssembly =
               (CurrentSelectionVSAssembly) container;
            int end = csAssembly.getPixelSize().height + csAssembly.getPixelOffset().y;
            Dimension size = assembly.getPixelSize();
            int top = getContainerChildTop(csAssembly, assembly);

            if(end - top > 0 && end - top - size.height < 0) {
               size.height = end - top;
            }
         }
      }

      // A seeded dark neutral assumes a surface behind it. A spreadsheet paints none, so its cells
      // are unfilled white and the ink has to go back to the legacy near-black. Every per-widget
      // title draw reads the title format from this one assembly, so doing it here covers all
      // titled assemblies at once - and the slider joins them because VSSlider paints its labels
      // from format.getForeground(). The viewsheet is cloned upstream, so nothing persisted moves.
      VSAssemblyInfo vinfo = assembly.getVSAssemblyInfo();
      VSCompositeFormat objFormat = vinfo == null ? null : vinfo.getFormat();
      boolean cardTint = substitutesCardTint() && objFormat != null && objFormat.isDefaultCardTint();
      // the opaque fill written in place of the tint, or null where the cells stay unfilled
      Color cardFill = cardTint ? cardTintSubstitute(vinfo) : null;

      if(!paintsPageBackground() && vinfo != null && vinfo.getFormatInfo() != null
         && VizContext.of(vinfo).dark)
      {
         Color card = cardTint ? cardFill : objFormat == null ? null :
            VSObjectChromeDefaults.flattenOver(objFormat.getBackground(), null);

         if(card != null && PageMarkCheck.isDark(card)) {
            darkCards.add(assembly.getAbsoluteName());
         }

         if(vinfo instanceof TitledVSAssemblyInfo) {
            Color fill = getTitleFill(assembly, card, cardTint);

            // a title on a dark fill, the card's or an author's, keeps its modern ink
            if(fill == null || !PageMarkCheck.isDark(fill)) {
               applyDarkOptOutInPlace(
                  vinfo.getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH));
               darkOptOutTitles.add(assembly.getAbsoluteName());
            }
         }

         // an unstyled table's cells read the object foreground, which a dark table seeds light
         // (TableDataVSAssemblyInfo), and a spreadsheet's cells are unfilled white
         if(vinfo instanceof TableDataVSAssemblyInfo) {
            applyDarkOptOutInPlace(vinfo.getFormatInfo().getFormat(VSAssemblyInfo.OBJECTPATH));
         }

         // the painted sliders: both draw their labels from the object foreground rather than a
         // cell path
         if(vinfo instanceof SliderVSAssemblyInfo || vinfo instanceof TimeSliderVSAssemblyInfo) {
            applyDarkOptOutInPlace(vinfo.getFormatInfo().getFormat(VSAssemblyInfo.OBJECTPATH));
         }

         // an input widget's item labels, which sit on unfilled white cells like a selection cell
         if(vinfo instanceof ListInputVSAssemblyInfo linfo) {
            applyDarkOptOutInPlace(vinfo.getFormatInfo().getFormat(
               new TableDataPath(-1, TableDataPath.DETAIL)));
            // the painters read a per-item array built during query execution, not the DETAIL
            // composite - and clone(shallow) leaves that array pointing at the ORIGINAL formats,
            // so this must replace it with substituted copies rather than write through it
            linfo.setFormats(darkOptOutCopy(linfo.getFormats()));
         }

         // a calendar's weekday names, days and months. Its month/year header is seeded with a dark
         // band of its own, so the header keeps its light ink
         if(vinfo instanceof CalendarVSAssemblyInfo) {
            Color surface = cardTint ? cardFill : objFormat == null ? null :
               VSObjectChromeDefaults.flattenOver(objFormat.getBackground(), null);

            for(TableDataPath path : List.of(CalendarVSAssemblyInfo.CALENDAR_MONTH_PATH,
                                             CalendarVSAssemblyInfo.CALENDAR_YEAR_PATH))
            {
               applyDarkOptOutUnlessDarkFill(
                  vinfo.getFormatInfo().getFormat(path, false), surface);
            }
         }
      }

      // swapped once here, so no format reader sees the tint
      if(cardTint) {
         VSFormat def = objFormat.getDefaultFormat();
         def.setBackgroundValue(
            cardFill == null ? null : String.format("#%06x", cardFill.getRGB() & 0xFFFFFF));
         def.setAlphaValue(100);
      }
   }

   /**
    * Get the fill a spreadsheet shows behind an assembly's title. Excel drops the alpha of a cell's
    * or a text box's fill, but a picture keeps it.
    * @param card the opaque colour of the assembly's card, or null for no fill.
    * @param cardTint true if the card colour replaces the default card tint.
    * @return the fill, or null if the title is on unfilled white.
    */
   private static Color getTitleFill(VSAssembly assembly, Color card, boolean cardTint) {
      VSAssemblyInfo info = assembly.getVSAssemblyInfo();
      FormatInfo formats = info.getFormatInfo();

      // a cell written without the object's fill, see getCalendarTitleFormat
      if(info instanceof CalendarVSAssemblyInfo calendar && isCalendarText(calendar)) {
         VSCompositeFormat title = formats.getFormat(VSAssemblyInfo.TITLEPATH);
         return title == null ? null : title.getBackground();
      }

      // a copy, as this lookup stores the object's fill in the title format
      VSCompositeFormat title = formats.clone().getFormat(VSAssemblyInfo.TITLEPATH, false);
      Color fill = title == null ? null : title.getBackground();

      // a text box with a fully transparent fill is written without a fill
      if(info instanceof ChartVSAssemblyInfo) {
         return fill == null || fill.getAlpha() == 0 ? card : fill;
      }

      // drawn in a picture
      if(info instanceof CalendarVSAssemblyInfo || info instanceof ListInputVSAssemblyInfo ||
         info instanceof TimeSliderVSAssemblyInfo && !isInSelectionContainer(assembly))
      {
         return fill == null ? card : VSObjectChromeDefaults.flattenOver(fill, card);
      }

      if(fill == null) {
         fill = cardTint || info.getFormat() == null ? card : info.getFormat().getBackground();
      }

      return fill;
   }

   /**
    * Whether an assembly's rich title tones resolve dark: the assembly's look, unless its title
    * ink went back to near-black.
    */
   protected boolean richTitleDark(VSAssemblyInfo info, String name) {
      return VizContext.of(info).dark && !darkOptOutTitles.contains(name);
   }

   /**
    * Check if a chart's footer and footnote are drawn in the dark look's ink. They sit on the
    * chart's card, or on a page that may have no fill, whatever fill the title has of its own.
    * @param name the absolute name of the chart.
    */
   private boolean footerDark(VSAssemblyInfo info, String name) {
      return VizContext.of(info).dark && (paintsPageBackground() || darkCards.contains(name));
   }

   /**
    * Whether this format replaces a default-tier card tint before writing, because it cannot show
    * the tint as the viewer does.
    */
   protected boolean substitutesCardTint() {
      return false;
   }

   /**
    * The opaque fill that replaces the card tint of this assembly, or null for no fill.
    */
   protected Color cardTintSubstitute(VSAssemblyInfo info) {
      return null;
   }

   /**
    * Whether this format paints a surface behind the ink it draws. A PDF page, a PPT slide and a
    * PNG all do; a spreadsheet does not - its cells are unfilled white, so a seeded dark-mode
    * neutral is invisible on them and has to be substituted back. Names the distinction rather
    * than testing for Excel, which is what lets one branch answer for a title cell and a painted
    * picture alike.
    */
   protected boolean paintsPageBackground() {
      return true;
   }

   /**
    * Whether this format insets a table's grid from its card edge. A spreadsheet's fixed row
    * grid cannot represent an 8-16px inset, and CSV has no geometry.
    */
   protected boolean insetsTableCard() {
      return true;
   }

   @Override
   public Insets getTableCardInset(TableDataVSAssemblyInfo info) {
      Insets padding = info == null || !insetsTableCard() ? null : info.getPadding();
      return padding == null ? new Insets(0, 0, 0, 0) : (Insets) padding.clone();
   }

   /**
    * The card inset a selection draws its rows inside, or zero where this format does not inset a
    * card. Gated on the same predicate the table card uses: Excel and CSV are cell grids, where a
    * pixel inset means nothing.
    */
   @Override
   public Insets getSelectionCardInset(VSAssemblyInfo info) {
      Insets padding = info == null || !insetsTableCard() ? null : info.getPadding();
      return padding == null ? new Insets(0, 0, 0, 0) : (Insets) padding.clone();
   }

   /**
    * The card inset plus the browser row's leading offset, one value for lists and trees, since no
    * format here draws a tree's expand toggle. Zero where the format insets no card.
    */
   @Override
   public int getSelectionTitleIndent(SelectionBaseVSAssemblyInfo info) {
      return insetsTableCard() && info != null && info.isTitleOverRows() ?
         getSelectionCardInset(info).left + SELECTION_TITLE_ROW_OFFSET : 0;
   }

   /**
    * Put the legacy near-black back on a dark-marked format's DEFAULT tier, in place. The export
    * copy is cloned upstream, so this mutates nothing persisted. A USER or CSS colour outranks the
    * DEFAULT tier and is therefore untouched by construction.
    */
   static void applyDarkOptOutInPlace(VSCompositeFormat format) {
      if(format != null) {
         format.getDefaultFormat().setForegroundValue(
            VSObjectChromeDefaults.legacyCellForegroundValue());
      }
   }

   /**
    * The opt-out for cells whose fill is painted with them: an author's dark fill, on the cells or
    * on the object under them, keeps the light ink that is readable on it.
    *
    * @param surface the opaque colour under the cells, or null for white.
    */
   private static void applyDarkOptOutUnlessDarkFill(VSCompositeFormat format, Color surface) {
      Color fill = format == null ? null :
         VSObjectChromeDefaults.flattenOver(format.getBackground(), surface);
      fill = fill == null ? surface : fill;

      if(fill == null || !PageMarkCheck.isDark(fill)) {
         applyDarkOptOutInPlace(format);
      }
   }

   /**
    * The opt-out over an input widget's per-item format array, as substituted copies. Cloning is
    * mandatory rather than stylistic: an assembly info's shallow clone shares this array with the
    * original, so writing through it would reach the live viewsheet's own formats. Returns the
    * argument untouched when there is nothing to copy.
    */
   static VSCompositeFormat[] darkOptOutCopy(VSCompositeFormat[] formats) {
      if(formats == null || formats.length == 0) {
         return formats;
      }

      VSCompositeFormat[] copy = new VSCompositeFormat[formats.length];

      for(int i = 0; i < formats.length; i++) {
         copy[i] = formats[i] == null ? null : formats[i].clone();
         applyDarkOptOutInPlace(copy[i]);
      }

      return copy;
   }

   /**
    * Judge the query.runtime.maxrow take effect or not.
    * @param assemblies the assemblies containing in viewsheet.
    */
   private boolean isExceedQueryMax(Assembly[] assemblies, ViewsheetSandbox box)
   {
      try {
         int qmax = Util.getRuntimeMaxRows();

         for(int i = 0; i < assemblies.length; i++) {
            int type = assemblies[i].getAssemblyType();
            String name = assemblies[i].getAbsoluteName();
            TableLens lens = null;

            switch(type) {
            // table
            case AbstractSheet.TABLE_VIEW_ASSET:
            case AbstractSheet.EMBEDDEDTABLE_VIEW_ASSET:
            case AbstractSheet.CROSSTAB_ASSET:
               lens = box.getVSTableLens(name, false, 1);
               break;
            case AbstractSheet.CHART_ASSET:
               Object data = (assemblies[i] instanceof TableDataVSAssembly) ?
                  box.getVSTableLens(name, false, 1) :
                  box.getData(name, false, DataMap.NORMAL);
               lens = (TableLens) data;
               break;
            case AbstractSheet.TIME_SLIDER_ASSET:
            case AbstractSheet.CALENDAR_ASSET:
            case AbstractSheet.SELECTION_LIST_ASSET:
            case AbstractSheet.SELECTION_TREE_ASSET:
               lens = (TableLens) box.getData(name, false, DataMap.DETAIL);
               break;
            default:
               break;
            }

            if(lens != null) {
               int amax = Util.getAppliedMaxRows(lens);

               if(amax > 0 && amax == qmax) {
                  return true;
               }
            }
         }

         return false;
      }
      catch(Exception e) {
         return false;
      }
   }

   /**
    * Convert the size of control from cell unit to pixcel.
    * @param info the VSAssemblyInfo containing size and pos info.
    */
   protected Dimension calculateSizeInPixel(VSAssemblyInfo info) {
      return info.getViewsheet().getPixelSize(info);
   }

   /**
    * Get the corresponding asset entry of the viewsheet.
    * @return asset entry.
    */
   @Override
   public AssetEntry getAssetEntry() {
      return entry;
   }

   /**
    * Set the corresponding asset entry of the viewsheet.
    * @param entry the specified asset entry.
    */
   @Override
   public void setAssetEntry(AssetEntry entry) {
      this.entry = entry;
   }

   /**
    * Get the text format, including highlight.
    */
   protected VSCompositeFormat getTextFormat(VSAssemblyInfo info) {
      VSCompositeFormat chartTitleFormat = null;
      FormatInfo formatInfo = info.getFormatInfo();

      if(formatInfo != null) {
         VSCompositeFormat fmt =
            formatInfo.getFormat(VSAssemblyInfo.OBJECTPATH);

         if(CSSConstants.CHART.equals(fmt.getCSSFormat().getCSSType())) {
            TableDataPath tpath = new TableDataPath(-1, TableDataPath.TITLE);
            chartTitleFormat = formatInfo.getFormat(tpath, false);
         }
      }

      VSCompositeFormat fmt = chartTitleFormat != null ? chartTitleFormat : info.getFormat();

      if(fmt != null && info instanceof TextVSAssemblyInfo) {
         TextVSAssemblyInfo tinfo = (TextVSAssemblyInfo) info;

         fmt = fmt.clone();

         if(tinfo.getHighlightForeground() != null) {
            fmt.getUserDefinedFormat().setForeground(
               tinfo.getHighlightForeground());
         }

         if(tinfo.getHighlightBackground() != null) {
            fmt.getUserDefinedFormat().setBackground(
               tinfo.getHighlightBackground());
         }

         if(tinfo.getHighlightFont() != null) {
            fmt.getUserDefinedFormat().setFont(tinfo.getHighlightFont());
         }
      }

      return fmt;
   }

   /**
    * Write text assembly.
    */
   protected void writeText(TextVSAssembly assembly) {
      writeText(assembly, assembly.getText());
   }

   /**
    * Write text assembly.
    */
   protected void writeText(VariableTable variableTable, TextVSAssembly assembly) {
      writeText(assembly, getDisplayText(variableTable, assembly.getText()));
   }

   // one card must not stop the export
   private void writeCard(TextVSAssembly card, VariableTable vars) {
      try {
         drawCard(getCardDrawing(card, vars));
      }
      catch(Exception ex) {
         KpiCardDrawing.rethrowStop(ex);
         LOG.error("Failed to write the card {}", card.getAbsoluteName(), ex);
      }
   }

   /**
    * Work out what this format draws for a KPI card.
    * @param vars the values of the parameters inside the card's texts.
    */
   protected KpiCardDrawing getCardDrawing(TextVSAssembly card, VariableTable vars) {
      return KpiCardDrawing.of(card, vars);
   }

   /**
    * Check whether this format draws KPI cards. Any other gets the card as a normal text, e.g. the
    * alerts of a schedule, which are checked when the text is written.
    */
   protected boolean drawsCards() {
      return false;
   }

   /**
    * Draw a KPI card, when {@link #drawsCards}. A failure is logged by the caller, so an override
    * must leave its output clean when it throws.
    */
   protected void drawCard(KpiCardDrawing card) {
   }

   /**
    * Draw the pieces of a KPI card over its frame, as this format draws a rich title.
    */
   protected final void drawCardTitle(KpiCardDrawing card) {
      if(card.hasPieces()) {
         drawRichTitle(card.info(), card.box(), card.title(), card.insets(), card.alt());
      }
   }

   private String getDisplayText(VariableTable variableTable, String text) {
      ParameterTool ptool = new ParameterTool();

      if(ptool.containsParameter(text)) {
         return ptool.parseParameters(variableTable, text);
      }

      return text;
   }

   /**
    * Expand Chart.
    */
   private void expandChart(VSAssembly chart, ViewsheetSandbox box, boolean expandrow)
      throws Exception
   {
      String name = chart.getAbsoluteName();
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      info.setScalingRatio(new DimensionD(1.0, 1.0));
      VGraphPair vpair = box.getVGraphPair(name);

      if(vpair != null && vpair.isCompleted()) {
         // here should use real size graph preferred size, because
         // in VGraphPair the expand graph size depends on the real
         // size graph's preferred size
         VGraph vgraph = vpair.getRealSizeVGraph();
         VGraph evgraph = vpair.getExpandedVGraph();
         VSChartInfo cinfo = info.getVSChartInfo();
         boolean hscrollable = GraphUtil.isHScrollable(vgraph, cinfo);
         boolean vscrollable = GraphUtil.isVScrollable(vgraph, cinfo);

         if(!hscrollable && !vscrollable) {
            return;
         }

         double w = Math.min(10000, evgraph.getSize().getWidth());
         double h = Math.min(10000, evgraph.getSize().getHeight());
         int titleHeight = getTitleHeight(info);
         h += titleHeight;
         // the info footnote's band, with its notes in full, so the graph keeps its height
         h += info.getFootnoteBand(info.getPixelSize().width, Integer.MAX_VALUE);
         h += info.getFooterBand(info.getPixelSize().width, Integer.MAX_VALUE, false);
         // the graph was laid out with the layout padding, so the page is sized with it too
         Insets padding = info.getLayoutPadding();

         if(padding != null) {
            w += padding.left + padding.right;
            h += padding.top + padding.bottom;
         }

         Dimension pixelsize = info.getPixelSize();
         Dimension osize = new Dimension(pixelsize.width, pixelsize.height);

         int insertRow = 0;
         int insertCol = 0;
         boolean wchanged = false;
         boolean hchanged = false;

         if(!expandrow && pixelsize.width < w && hscrollable) {
            wchanged = true;

            while(true) {
               if(pixelsize.width >= w) {
                  break;
               }

               insertCol++;
               pixelsize.width = pixelsize.width + AssetUtil.defw;
            }
         }

         if(expandrow && pixelsize.height < h && vscrollable) {
            hchanged = true;

            while(true) {
               if(pixelsize.height >= h) {
                  break;
               }

               insertRow++;
               pixelsize.height += AssetUtil.defh;
            }
         }

         Dimension pixelsize2 = new Dimension((int) w, (int) h);

         // use original pixel size width
         if(!wchanged) {
            pixelsize2.width = pixelsize.width;
         }

         if(!hchanged) {
            pixelsize2.height = pixelsize.height;
         }

         if(wchanged || hchanged) {
            expandedCharts.add(name);
         }

         if(wchanged && evgraph.getSize().getWidth() > 10000 ||
            hchanged && evgraph.getSize().getHeight() > 10000)
         {
            cappedCharts.add(name);
         }

         info.setPixelSize(pixelsize2);
         insertRowCol(chart, osize, expandrow ? insertRow * AssetUtil.defh : 0,
                      expandrow ? 0 : insertCol * AssetUtil.defw);
      }
   }

   /**
    * Expand currentSelection.
    */
   private void expandCurrentSelection(CurrentSelectionVSAssembly cs) {
      String[] children = cs.getAssemblies();
      int insertRow = 0;
      Dimension osize = new Dimension(cs.getPixelSize().width, cs.getPixelSize().height);

      if(children.length > 0) {
         Assembly assembly =
            cs.getViewsheet().getAssembly(children[children.length - 1]);

         if(assembly != null) {
            Dimension size = cs.getPixelSize();

            if(!isPixelLayout()) {
               int nheight = assembly.getPixelOffset().y +
                  assembly.getPixelSize().height - cs.getPixelOffset().y;
               insertRow = nheight - size.height;
               size.height = Math.max(size.height, nheight);
            }
            else {
               Viewsheet vs = cs.getViewsheet();
               CoordinateHelper helper = new CoordinateHelper();
               helper.setViewsheet(vs);
               Rectangle2D lastbounds = helper.getBounds(
                  (AbstractVSAssembly) assembly, CoordinateHelper.ALL,
                  false, true, null);
               double endY = lastbounds.getY() + lastbounds.getHeight();
               Rectangle2D csbounds = helper.getBounds(cs.getVSAssemblyInfo());
               int csEndY = (int) (csbounds.getY() + csbounds.getHeight());

               while(true) {
                  if(csEndY >= endY) {
                     break;
                  }

                  insertRow++;
                  cs.getPixelSize().height += AssetUtil.defh;
                  csEndY += AssetUtil.defh;
               }

               insertRow = insertRow * AssetUtil.defh;
            }
         }
      }

      insertRowCol(cs, osize, insertRow, 0);
   }

   /**
    * Expand selection list to make all rows visible.
    */
   private void expandSelectionAssembly(VSAssembly assembly) {
      SelectionBaseVSAssemblyInfo info = (SelectionBaseVSAssemblyInfo) assembly.getVSAssemblyInfo();

      if(info.getShowType() == SelectionListVSAssemblyInfo.DROPDOWN_SHOW_TYPE) {
         return;
      }

      Dimension oldSize = (Dimension) info.getPixelSize().clone();
      List<Double> rowHeights;

      if(info instanceof SelectionListVSAssemblyInfo) {
         SelectionListVSAssemblyInfo listInfo = (SelectionListVSAssemblyInfo) info;
         rowHeights = listInfo.getRowHeights();
      }
      else  {
         SelectionTreeVSAssemblyInfo treeInfo = (SelectionTreeVSAssemblyInfo) info;
         rowHeights = treeInfo.getRowHeights();
      }

      boolean isInContainer = assembly.getContainer() instanceof CurrentSelectionVSAssembly;
      double newHeight = getSelectionHeight(info, rowHeights, isInContainer);

      // find new height by adding one cell height for each displayed row
      int addRows = (int)newHeight - oldSize.height;
      assembly.setPixelSize(new Dimension(oldSize.width,
                                          (int) Math.max(oldSize.height, newHeight)));
      insertRowCol(assembly, oldSize, addRows, 0);
   }

   protected double getSelectionHeight(SelectionBaseVSAssemblyInfo info, List<Double> rowHeights,
      boolean isInContainer)
   {
      // Add title height if it is visible
      double newHeight = getTitleHeight(info);

      for(int i = 0; i < rowHeights.size(); i++) {
         newHeight += rowHeights.get(i);
      }

      // the rows are drawn inside the card inset, so the expanded box has to carry the inset as
      // well - sized to the rows alone, the last row falls past the content bottom and the helper
      // drops it, which is exactly what Expand exists to prevent. Zero where the format draws no
      // inset, and zero for an unmarked selection
      Insets inset = getSelectionCardInset(info);
      newHeight += inset.top + inset.bottom;

      return newHeight;
   }

   /**
    * Write image assembly.
    * @param assembly the ImageVSAssembly to be written.
    */
   protected abstract void writeImageAssembly(ImageVSAssembly assembly,
                                              XPortalHelper helper);

   /**
    * Write Textinput assembly.
    * @param assembly the specified TextInputVSAssembly.
    */
   protected abstract void writeTextInput(TextInputVSAssembly assembly);

   /**
    * Write text with format.
    * @param assembly the specified VSAssembly.
    */
   protected abstract void writeText(VSAssembly assembly, String txt);

   /**
    * Write text with format.
    * @param text the specified text.
    * @param pos the specified position.
    * @param size the specified text size.
    * @param format the specified text format.
    */
   protected abstract void writeText(String text, Point pos,
                                     Dimension size, VSCompositeFormat format);

   /**
    * Write a range slider.
    */
   protected abstract void writeTimeSlider(TimeSliderVSAssembly assm);

   /**
    * Write a calendar.
    */
   protected abstract void writeCalendar(CalendarVSAssembly assm);

   /**
    * Write gauge assembly.
    * @param assembly the specified VSAssembly.
    */
   protected abstract void writeGauge(GaugeVSAssembly assembly);

   /**
    * Write thermometer assembly.
    * @param assembly the specified VSAssembly.
    */
   protected abstract void writeThermometer(ThermometerVSAssembly assembly);

   /**
    * Write cylinder assembly.
    * @param assembly the specified VSAssembly.
    */
   protected abstract void writeCylinder(CylinderVSAssembly assembly);

   /**
    * Write SlidingScale assembly.
    * @param assembly the specified VSAssembly.
    */
   protected abstract void writeSlidingScale(SlidingScaleVSAssembly assembly);

   /**
    * Write RadioButton VSAssembly.
    * @param assembly the specified VSAssembly.
    */
   protected abstract void writeRadioButton(RadioButtonVSAssembly assembly);

   /**
    * Write CheckBox VSAssembly.
    * @param assembly the specified VSAssembly.
    */
   protected abstract void writeCheckBox(CheckBoxVSAssembly assembly);

   /**
    * Write slider assembly.
    * @param assembly the SliderVSAssembly.
    */
   protected abstract void writeSlider(SliderVSAssembly assembly);

   /**
    * Write spinner assembly.
    * @param assembly the spinnerVSAssembly.
    */
   protected abstract void writeSpinner(SpinnerVSAssembly assembly);

   /**
    * Write comboBox assembly.
    * @param assembly the specified ComboBoxVSAssembly.
    */
   protected abstract void writeComboBox(ComboBoxVSAssembly assembly);

   /**
    * Write selection list assembly.
    * @param assembly the specified SelectionListVSAssembly.
    */
   protected abstract void writeSelectionList(SelectionListVSAssembly assembly);

   /**
    * Write selection list assembly.
    * @param assembly the specified SelectionListVSAssembly.
    */
   protected abstract void writeSelectionTree(SelectionTreeVSAssembly assembly);

   /**
    * Write table assembly.
    * @param assembly the specified TableVSAssembly.
    * @param lens the specified VSTableLens.
    */
   protected abstract void writeTable(TableVSAssembly assembly,
      VSTableLens lens);

   /**
    * Write annotation assembly.
    * @param assembly the specified AnnotationVSAssembly.
    */
   protected void writeAnnotation(AnnotationVSAssembly assembly) {
      AnnotationVSAssemblyInfo ainfo = (AnnotationVSAssemblyInfo) assembly.getVSAssemblyInfo();
      String lineName = ainfo.getLine();

      if(lineName != null) {
         AnnotationLineVSAssembly line = (AnnotationLineVSAssembly) viewsheet.getAssembly(lineName);

         if(line != null) {
            AnnotationLineVSAssemblyInfo info =
               (AnnotationLineVSAssemblyInfo) line.getVSAssemblyInfo();
            VSUtil.refreshLineInfo(viewsheet, info);
         }
      }
   }

   /**
    * Write crosstab assembly.
    * @param assembly the specified CrosstabVSAssembly.
    */
   protected abstract void writeCrosstab(CrosstabVSAssembly assembly,
      VSTableLens lens);

   /**
    * Write calctable assembly.
    * @param assembly the specified CalcTableVSAssembly.
    */
   protected abstract void writeCalcTable(CalcTableVSAssembly assembly,
      VSTableLens lens);

   /**
    * Write chart assembly.
    * @param chartAsm the specified ChartVSAssembly.
    * @param vgraph the graph object
    * @param data the dataset
    */
   protected abstract void writeChart(ChartVSAssembly chartAsm, VGraph vgraph,
                                      DataSet data, boolean imgOnly);

   /**
    * Draw a chart as one image, at twice its size where the image stays within
    * {@link #MAX_CHART_IMAGE_PIXELS}.
    * @param chartAsm the chart assembly.
    * @param vgraph the chart's vgraph.
    * @return the chart image.
    */
   protected BufferedImage getChartImage(ChartVSAssembly chartAsm, VGraph vgraph) {
      final Dimension size = chartAsm.getPixelSize();
      final double scale = getChartImageScale(size, 2);
      final BufferedImage img = new BufferedImage((int) (size.width * scale),
         (int) (size.height * scale), BufferedImage.TYPE_4BYTE_ABGR);
      final Graphics2D g2 = ((Graphics2D) img.getGraphics());

      writeChart(g2, chartAsm, vgraph, scale);
      g2.dispose();

      return img;
   }

   /**
    * Draw a chart as one image, as {@link #getChartImage} does, and pass it to the writer.
    * The heap the image needs is taken from the JVM-wide {@link ImageMemoryBudget} before
    * the image is allocated and returned after the writer has written it, so concurrent
    * exports (such as the actions of a scheduled task) wait for each other instead of
    * running out of heap with several large chart images at once (Bug #81607).
    * @param chartAsm the chart assembly.
    * @param vgraph the chart's vgraph.
    * @param writer writes the image, for example encodes it into the document.
    * @throws CancellationException if the thread is interrupted while it waits; the
    *                               interrupt flag is set again.
    */
   protected void writeChartImage(ChartVSAssembly chartAsm, VGraph vgraph,
                                  ChartImageWriter writer) throws Exception
   {
      final Dimension size = chartAsm.getPixelSize();
      final double scale = getChartImageScale(size, 2);
      final long bytes = ImageMemoryBudget.estimateImageBytes(
         (int) (size.width * scale), (int) (size.height * scale));
      final ImageMemoryBudget.Permit permit;

      try {
         permit = ImageMemoryBudget.getInstance().acquire(bytes);
      }
      catch(InterruptedException e) {
         Thread.currentThread().interrupt();
         CancellationException cancel = new CancellationException(
            "Interrupted while waiting for memory to draw chart " + chartAsm.getAbsoluteName());
         cancel.initCause(e);
         throw cancel;
      }

      try(permit) {
         writer.write(getChartImage(chartAsm, vgraph));
      }
   }

   /**
    * Writes a chart image drawn by {@link #writeChartImage}.
    */
   @FunctionalInterface
   protected interface ChartImageWriter {
      void write(BufferedImage image) throws Exception;
   }

   /**
    * Get the scale to draw a chart image at. A chart expanded to show all its content
    * (up to 10000 pixels on each side) is drawn as one image when the export is not sliced,
    * for example in a match layout Excel export, and the image and its PNG encoding need about
    * 12 bytes per pixel at the same time. The scale is reduced so the image has no more than
    * {@link #MAX_CHART_IMAGE_PIXELS} pixels; an export of a 1445 x 10000 chart at twice its
    * size needed about 750 MB of heap (Bug #81607).
    * @param size the chart size in pixels.
    * @param scale the preferred scale.
    * @return the preferred scale, or a smaller one for a large chart.
    */
   public static double getChartImageScale(Dimension size, double scale) {
      double pixels = (double) size.width * size.height;

      if(pixels <= 0 || pixels * scale * scale <= MAX_CHART_IMAGE_PIXELS) {
         return scale;
      }

      return Math.sqrt(MAX_CHART_IMAGE_PIXELS / pixels);
   }

   /**
    * The maximum number of pixels of a chart image drawn by {@link #getChartImage}, about
    * 192 MB of heap while it is encoded.
    */
   public static final double MAX_CHART_IMAGE_PIXELS = 4000d * 4000d;

   protected void writeChart(Graphics2D g2, ChartVSAssembly chartAsm, VGraph vgraph, double scale) {
      final VSChart chart = new VSChart(viewsheet);
      final ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chartAsm.getVSAssemblyInfo();
      chart.setViewsheet(info.getViewsheet());
      chart.setTheme(theme);
      chart.setAssemblyInfo(info);

      writeChart(g2, chart, vgraph, new Rectangle2D.Double(), scale);
   }

   protected void writeChart(Graphics2D g2, VSChart chart, VGraph vgraph, Rectangle2D bounds) {
      writeChart(g2, chart, vgraph, bounds, 1);
   }

   protected void writeChart(Graphics2D g2, VSChart chart, VGraph vgraph,
                             Rectangle2D bounds, double scale)
   {
      final ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getAssemblyInfo();
      Color ocolor = g2.getBackground();
      g2.scale(scale, scale);
      g2.translate((int) bounds.getX(), (int) bounds.getY());
      final int titleHeight = getTitleHeight(info);
      final Insets2D border = getBorderOffset(info.getFormat());
      chart.paint(g2);

      // a graph that runs past the plot stops at the bands under it; only the bottom is cut
      if(hasChartBands()) {
         final double far = 100000;
         g2.clip(new Rectangle2D.Double(-far, -far, 2 * far, far + getChartBandsTop(info)));
      }

      // draw at the same offset the graph was laid out with (see ChartVSAssemblyInfo.getLayoutPadding)
      final Insets layoutPadding = info.getLayoutPadding();
      g2.translate(layoutPadding.left, layoutPadding.top + titleHeight);
      g2.translate(border.left, border.top);
      g2.setColor(ocolor);

      vgraph.paintGraph(g2, false);
      LegendGroup legends = vgraph.getLegendGroup();
      final double height = vgraph.getSize().getHeight();
      g2.translate(0, height);
      g2.transform(GDefaults.FLIPY);
      VSChartInfo cinfo = info.getVSChartInfo();
      boolean isDonut = cinfo.isDonut();

      for(int i = 0; legends != null && i < legends.getLegendCount(); i++) {
         Legend legend = legends.getLegend(i);

         if(isDonut && legend.getVisualFrame() instanceof MultiMeasureColorFrame) {
            Scale legendScale = legend.getVisualFrame().getScale();
            Object[] values = legendScale == null ? null : legendScale.getValues();
            boolean shouldIgnore = values != null && Arrays.stream(values)
               .filter(v -> v instanceof String && ((String) v).contains("Total@"))
               .findAny().isPresent();

            if(shouldIgnore) {
               continue;
            }
         }

         legend.paint(g2);
      }
   }

   /**
    * Write tab assembly.
    * @param assembly the specified TabVSAssembly.
    */
   protected abstract void writeVSTab(TabVSAssembly assembly);

   /**
    * Write group container assembly.
    * @param assembly the specified GroupContainerVSAssembly.
    */
   protected abstract void writeGroupContainer(
      GroupContainerVSAssembly assembly, XPortalHelper helper);

   /**
    * Write shape assembly.
    * @param assembly the specified ShapeVSAssembly.
    */
   protected abstract void writeShape(ShapeVSAssembly assembly);

   /**
    * Write current selection assembly.
    * @param assembly the specified CurrentSelectionVSAssembly.
    */
   protected abstract void writeCurrentSelection(
      CurrentSelectionVSAssembly assembly);

   /**
    * Write submit assembly.
    * @param assembly the specified SubmitVSAssembly.
    */
   protected abstract void writeSubmit(SubmitVSAssembly assembly);

   /**
    * Check the assembly should export or not.
    */
   protected boolean needExport(VSAssembly assembly) {
      if(VSUtil.isTipView(assembly.getAbsoluteName(), assembly.getViewsheet())
         || VSUtil.isPopComponent(assembly.getAbsoluteName(),
                                  assembly.getViewsheet()))
      {
         return false;
      }

      if(assembly.isEmbedded() &&
         (assembly instanceof AnnotationVSAssembly ||
         assembly  instanceof AnnotationRectangleVSAssembly ||
         assembly  instanceof AnnotationLineVSAssembly))
      {
         return false;
      }

      if(assembly.getVSAssemblyInfo() != null &&
         viewsheet.isVisible(assembly, AbstractSheet.SHEET_RUNTIME_MODE))
      {
         Dimension psize = viewsheet.getPixelSize(assembly.getVSAssemblyInfo());

         if((psize.width <= 0 || psize.height <= 0) &&
            !(assembly instanceof AnnotationVSAssembly))
         {
            return false;
         }

         if(assembly.getAssemblyType() == Viewsheet.SELECTION_LIST_ASSET ||
            assembly.getAssemblyType() == Viewsheet.TIME_SLIDER_ASSET)
         {
            // For expand table and chart, it will expand selection list, so container will expand
            // to large, should not hide selection over container.
            if(!match) {
               return true;
            }

            if(assembly instanceof SelectionListVSAssembly &&
               ((SelectionListVSAssembly) assembly).getShowType() ==
               SelectionListVSAssemblyInfo.DROPDOWN_SHOW_TYPE)
            {
               return true;
            }

            Assembly container = assembly.getContainer();

            if(container instanceof CurrentSelectionVSAssembly) {
               CurrentSelectionVSAssembly csAssembly =
                  (CurrentSelectionVSAssembly) container;
               int gap = getContainerChildTop(csAssembly, assembly) -
                  csAssembly.getPixelOffset().y;
               // with the title lane dropped, the first child sits at the container's top
               boolean inside = gap > 0 || gap == 0 &&
                  ((CurrentSelectionVSAssemblyInfo) csAssembly.getVSAssemblyInfo()).isTitleLaneDropped();
               return inside && gap < csAssembly.getPixelSize().height;
            }
         }

         return true;
      }

      return false;
   }

   /**
    * Get the viewsheet for exporting.
    */
   @Override
   public Viewsheet getViewsheet() {
      return viewsheet;
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public void setSandbox(ViewsheetSandbox box) {
      this.box = box;
   }

   public void setRuntimeViewsheet(RuntimeViewsheet rvs) {
      this.rvs = rvs;
   }

   /**
    * Get the table assembly max row count.
    */
   protected int getMaxRow(int start) {
      return Integer.MAX_VALUE;
   }

   /**
    * Get the table assembly max col count.
    */
   protected int getMaxCol(int start) {
      return Integer.MAX_VALUE;
   }

   /**
    * Get the table assembly expand max height.
    * @param obj the table assembly
    * @param table the table data
    */
   protected int getExpandTableHeight(TableDataVSAssembly obj, XTable table) {
      final int ypos = obj.getPixelOffset().y;
      int rowCount = 0;
      TableDataVSAssemblyInfo info = (TableDataVSAssemblyInfo) obj.getVSAssemblyInfo();
      final int titleRow = info.isTitleVisible() ? 1 : 0;

      if(!isPixelLayout()) {
         rowCount = Math.min(table.getRowCount() + titleRow, getMaxRow(ypos));
      }
      else {
         int hrow = 1;

         if(obj instanceof CrosstabVSAssembly) {
            VSCrosstabInfo vsinfo = ((CrosstabVSAssembly) obj).getVSCrosstabInfo();
            hrow = vsinfo != null ? Math.max(1, vsinfo.getRuntimeColHeaders().length) : 0;
         }

         int tableLineCount = table.getRowCount() - hrow;
         rowCount = Math.min(tableLineCount, getMaxRow(ypos));
      }

      int expandedHeight = 0;

      for(int i = 0; i < rowCount; i++) {
         double rowHeight = info.getRowHeight(i);

         if(Double.isNaN(rowHeight) && table instanceof VSTableLens) {
            rowHeight = getCellHeight(i, (VSTableLens) table, info);
         }

         expandedHeight += Double.isNaN(rowHeight) ? AssetUtil.defh : rowHeight;
      }

      if(!match) {
         int total = getTotalHeight(obj, table);
         expandedHeight = Math.max(expandedHeight, total);
      }

      Insets inset = getTableCardInset(info);
      // the card holds the rows plus its inset
      return expandedHeight + inset.top + inset.bottom;
   }

   private int getCellHeight(int r, VSTableLens lens, TableDataVSAssemblyInfo info) {
      // get cell height from table lens.
      if(lens == null || lens.getRowHeights() == null || r >= lens.getRowHeights().length) {
         return lens != null ? (int) lens.getRowHeightWithPadding(AssetUtil.defh, r, info) :
            AssetUtil.defh;
      }

      int h = lens.getWrappedHeight(r, true);
      return (int) lens.getRowHeightWithPadding(Double.isNaN(h) ? AssetUtil.defh : h, r, info);
   }

   private int getTotalHeight(TableDataVSAssembly obj, XTable table) {
      TableDataVSAssemblyInfo info = (TableDataVSAssemblyInfo) obj.getVSAssemblyInfo();
      VSTableLens lens = (VSTableLens) table;
      int[] hs = new int[lens.getRowCount()];
      int[] heights = lens.getRowHeights();
      int totalHeight = 0;

      for(int i = 0; i < hs.length; i++) {
         int h = 0;

         if(heights == null || i >= heights.length) {
            h = AssetUtil.defh;
         }
         else {
            h = lens.getWrappedHeight(i, true);
         }

         totalHeight += lens.getRowHeightWithPadding(h, i, info);
      }

      return totalHeight + getExpandedTitleHeight(obj, lens);
   }

   /**
    * Get the height an expanded table keeps for its title, 0 when hidden. A rich title is
    * measured at the width the columns expand to, and not cut, as the card grows with it.
    */
   protected int getExpandedTitleHeight(TableDataVSAssembly obj, VSTableLens lens) {
      TableDataVSAssemblyInfo info = (TableDataVSAssemblyInfo) obj.getVSAssemblyInfo();

      if(!info.isTitleVisible()) {
         return 0;
      }

      if(!info.isRichTitleActive()) {
         return info.getTitleHeight();
      }

      int width = getExpandWidth(obj, lens, info.getPixelSize().width,
                                 getExpandTableWidth(obj, lens));

      int[] columns = getTableColumnWidths(obj, lens, info.getPixelSize().width);
      int[] expanded = getTableColumnWidths(obj, lens, width);
      return getRichTitleHeight(info, TableTitles.getCardWidth(info, columns, width),
                                TableTitles.getGridWidth(info, expanded, width),
                                Integer.MAX_VALUE);
   }

   /**
    * Get the height this format gives a table's title before the table is written.
    * @return the height, 0 when the title is hidden.
    */
   private int getTableTitleHeight(TableDataVSAssembly table, VSTableLens lens) {
      TableDataVSAssemblyInfo info = (TableDataVSAssemblyInfo) table.getVSAssemblyInfo();
      // only a rich title depends on the columns
      boolean columns = info.isTitleVisible() && info.isRichTitleActive();
      return getTableTitleHeight(
         info, columns ? getTableColumnWidths(table, lens, info.getPixelSize().width) : null);
   }

   /**
    * Get the pixel widths of the columns, as the table's helper lays them out.
    * @param width the table's width, which an expanded table takes on later.
    */
   private int[] getTableColumnWidths(TableDataVSAssembly table, VSTableLens lens, int width) {
      TableDataVSAssemblyInfo info = (TableDataVSAssemblyInfo) table.getVSAssemblyInfo();
      Insets inset = getTableCardInset(info);
      return ExcelVSUtil.calculateColumnWidths(
         table.getViewsheet(), info, lens, true, isMatchLayout(), false, inset.left + inset.right,
         width);
   }

   /**
    * Gets the number of lines, if there is cell wrapping, in all table content
    * rows.
    */
   private static int getExpandTableLineCount(
      XTable table, TableDataVSAssembly obj, int titleRow, int hrow,
      boolean isMatch)
   {
      final int totalHeight = (table.getRowCount() - hrow) * AssetUtil.defh;

      int h = 0;
      int gridRowCounter = titleRow + hrow;
      int tableLineCount = 0;

      boolean isTable = obj instanceof TableVSAssembly;

      while(h < totalHeight) {
         int lines = 1;

         if(isTable) {
            h += AssetUtil.defh;
            VSTableLens vsTable = (VSTableLens) table;
            lines = vsTable.getLineCount(gridRowCounter - titleRow, false);
         }
         else {
            h += AssetUtil.defh;
         }

         tableLineCount += lines;
         gridRowCounter++;
      }

      // @by ankitmathur, Bug #1282, ensure we have enough lines to fit
      // all data rows and header rows.
      if(tableLineCount < gridRowCounter && !isMatch) {
         tableLineCount = Math.max(gridRowCounter, tableLineCount);
      }

      return tableLineCount;
   }

   /**
    * Gets the number of lines, if wrapped, in all header rows.
    */
   private static int getExpandTableHeaderLineCount(XTable table, int hrow) {
      int lineCount = hrow;

      if(table instanceof VSTableLens) {
         final VSTableLens vsTable = (VSTableLens) table;
         lineCount -= hrow;

         for(int i = 0; i < hrow; i++) {
            int headerLines = vsTable.getLineCount(i, false);
            lineCount += headerLines;
         }
      }

      return lineCount;
   }

   /**
    * Get the table assembly expand column count.
    */
   private int getExpandTableWidth(TableDataVSAssembly obj, VSTableLens table) {
      Point pos = obj.getPixelOffset();
      int ccount = table.getColCount();
      int colCount = 0;
      TableDataVSAssemblyInfo tinfo =
         (TableDataVSAssemblyInfo) obj.getVSAssemblyInfo();

      if(!isPixelLayout() || !(tinfo instanceof CrosstabVSAssemblyInfo) ||
         !isUserDefinedWidth(tinfo))
      {
         colCount = Math.min(ccount, getMaxCol(pos.x));
      }
      else {
         CrosstabVSAssemblyInfo info = (CrosstabVSAssemblyInfo) tinfo;
         Dimension size = obj.getPixelSize();
         int count = info.getColumnCount();
         int tableColumns  = 0;
         int w = 0;

         while(w < size.width && tableColumns < ccount) {
            double colWidth = tinfo.getColumnWidth2(tableColumns, table);
            w += Double.isNaN(colWidth) ? AssetUtil.defw : colWidth;
            tableColumns++;
         }

         if(count >= ccount) {
            colCount = Math.min(tableColumns, getMaxCol(pos.x));
         }
         else {
            /* shouldn't override the column width since crosstab column width is set on
               column datapath. (49726)
            for(int i = count; i < ccount; i++) {
               info.setColumnWidthValue2(i, AssetUtil.defw, table);
            }
            */

            colCount = Math.min(tableColumns + ccount - count, getMaxCol(pos.x));
         }
      }

      int expandedWidth = 0;
      int i = 0;

      while(i < colCount) {
         double colWidth = tinfo.getColumnWidth2(i, table);
         expandedWidth += table.getColumnWidthWithPadding(
            Double.isNaN(colWidth) ? AssetUtil.defw : colWidth, i);
         i++;
      }

      Insets inset = getTableCardInset(tinfo);
      return expandedWidth + inset.left + inset.right;
   }

   /**
    * Check if the calendar is exported as the Date field's text (Bug #85437). A Date field is
    * never written as a picture, whatever its stored Show as value is.
    */
   protected boolean isDateFieldText(CalendarVSAssembly assembly) {
      return ((CalendarVSAssemblyInfo) assembly.getVSAssemblyInfo()).rendersAsDateField();
   }

   /**
    * Check if the assembly is in a selection container, where a spreadsheet writes a range slider's
    * title as a cell above its picture.
    */
   protected static boolean isInSelectionContainer(VSAssembly assembly) {
      return assembly.getContainer() instanceof CurrentSelectionVSAssembly;
   }

   /**
    * Check if a spreadsheet writes the calendar as one text cell, not as a picture.
    */
   protected static boolean isCalendarText(CalendarVSAssemblyInfo info) {
      return info.rendersAsDateField() ||
         info.getShowType() == CalendarVSAssemblyInfo.DROPDOWN_SHOW_TYPE;
   }

   /**
    * Get the text a Date field is exported as: the resolved dates in the control's own date
    * format, "start - end" joined with an en dash for a range, the one date alone for Single
    * date or a begin-only range. Never only the quick range token. When nothing is selected
    * the title is written (as the dropdown calendar does) when it is visible, else nothing.
    */
   protected String getDateFieldText(CalendarVSAssemblyInfo info) {
      String text = info.getSelectedText();

      if(text != null && !text.isEmpty()) {
         return text;
      }

      String title = info.isTitleVisible() ? info.getTitle() : null;
      return title == null ? "" : title;
   }

   /**
    * Get the calendar title format.
    */
   protected VSCompositeFormat getCalendarTitleFormat(CalendarVSAssemblyInfo info) {
      VSCompositeFormat format = new VSCompositeFormat();

      if(info == null) {
         return format;
      }

      FormatInfo finfo = info.getFormatInfo();

      if(finfo != null) {
         VSCompositeFormat oformat = finfo.getFormat(
            new TableDataPath(-1, TableDataPath.OBJECT));
         format = finfo.getFormat(new TableDataPath(-1, TableDataPath.TITLE));
         Insets oborder = oformat.getBorders();
         BorderColors ocolor = oformat.getBorderColors();
         Insets border = format.getBorders();
         BorderColors color = format.getBorderColors();

         BorderColors defbcolors = new BorderColors(
            VSAssemblyInfo.DEFAULT_BORDER_COLOR,
            VSAssemblyInfo.DEFAULT_BORDER_COLOR,
            VSAssemblyInfo.DEFAULT_BORDER_COLOR,
            VSAssemblyInfo.DEFAULT_BORDER_COLOR);

         if(ocolor == null) {
            ocolor = (BorderColors) defbcolors.clone();
         }

         if(color == null) {
            color = (BorderColors) defbcolors.clone();
         }

         if(border != null && oborder != null) {
            border.left = border.left == 0 ? oborder.left : border.left;
            border.right = border.right == 0 ? oborder.right : border.right;
            border.top = border.top == 0 ? oborder.top : border.top;
            border.bottom = border.bottom == 0 ? oborder.bottom : border.bottom;
         }

         color.topColor = mergeDarkColor(color.topColor, ocolor.topColor);
         color.bottomColor = mergeDarkColor(color.bottomColor,
                                            ocolor.bottomColor);
         color.leftColor = mergeDarkColor(color.leftColor, ocolor.leftColor);
         color.rightColor = mergeDarkColor(color.rightColor, ocolor.rightColor);
      }

      return format;
   }

   /**
    * Merge the two color and return the dark value.
    */
   private Color mergeDarkColor(Color c1, Color c2) {
      if(c1 == null) {
         return c2;
      }
      else if(c2 == null) {
         return c1;
      }

      return new Color(Math.min(c1.getRed(), c2.getRed()),
                       Math.min(c1.getGreen(), c2.getGreen()),
                       Math.min(c1.getBlue(), c2.getBlue()),
                       Math.min(c1.getAlpha(), c2.getAlpha()));
   }

   /**
    * Expand tables to make all rows/columns visible.
    */
   private void expandTable(TableDataVSAssembly assembly, ViewsheetSandbox box, boolean exprow)
      throws Exception
   {
      String name = assembly.getAbsoluteName();
      VSTableLens olens = box.getVSTableLens(name, false, 1);
      VSTableLens lens = getRegionTableLens(olens, assembly, box);

      // a table whose data failed to load (e.g. a condition expression that throws) has no lens;
      // leave it at its original size instead of failing the whole export (bug #78260)
      if(lens == null) {
         return;
      }

      //lens may not be initialized for expand table
      lens.initTableGrid(assembly.getVSAssemblyInfo());

      expandTable(assembly, lens, exprow);
   }

   /**
    * Expand the table data assembly to show data without scrolling.
    * @param obj the table assembly.
    * @param table the specified table.
    * @param exprow true to expand row, false to expand column.
    */
   protected void expandTable(TableDataVSAssembly obj, VSTableLens table, boolean exprow) {
      if(table == null) {
         return;
      }

      table.moreRows(Integer.MAX_VALUE);
      int n = exprow ? getExpandTableHeight(obj, table) :
                       getExpandTableWidth(obj, table);
      Dimension size = (Dimension) obj.getPixelSize().clone();

      // @by yanie: bug1430948796260
      // if the expand table's total columns width is still less than
      // the assmebly's width, we should not expand the assembly's width
      // otherwise, some extra useless column will be introduced.
      int expandWidth = exprow ? size.width : getExpandWidth(obj, table, size.width, n);

      // when expanding table, if it pushes directly to the assembly below, it could cause
      // cell overlapping in excel. add 1 row in between to avoid this problem. (43986)
      int more = exprow ? n - size.height + 1: expandWidth - size.width;
      Dimension nsize = exprow
         ? new Dimension(size.width, Math.max(size.height, n))
         : new Dimension(expandWidth, size.height);
      obj.setPixelSize(nsize);
      insertRowCol(obj, size, exprow ? more : 0, exprow ? 0 : more);
   }

   /**
    * Get the width of the table assembly after expand
    * @param obj the specified TableAssembly obj
    * @param table the expand table.
    * @param ow the original table assembly width
    * @param ew the expand width
    */
   private int getExpandWidth(TableDataVSAssembly obj, XTable table, int ow, int ew) {
      if(!(table instanceof VSTableLens) || obj == null || ow >= ew) {
         return Math.max(ow, ew);
      }

      VSTableLens lens = (VSTableLens) table;
      TableDataVSAssemblyInfo info = (TableDataVSAssemblyInfo) obj.getInfo();
      Insets inset = getTableCardInset(info);
      int insetW = inset.left + inset.right;
      int[] ws = new int[lens.getColCount()];
      int[] widths = lens.getColumnWidths();
      int totalWidth = 0;

      // calculate the total columns' width of the expand table
      for(int i = 0; i < ws.length; i++) {
         double w = info.getColumnWidth2(i, table);

         if(Double.isNaN(w)) {
            w = ExcelVSUtil.DEFAULT_COLWIDTH;
         }

         if(widths != null && i < widths.length) {
            w = lens.getColumnWidthInGrid(i, info, insetW);
         }

         w = lens.getColumnWidthWithPadding(w, i);
         ws[i] = (int) w;
         totalWidth += w;
      }

      // the columns fill the grid inside the card inset
      if(ow - insetW >= totalWidth) {
         return ow;
      }

      return ew;
   }

   /**
    * Get row/column count to insert. The result is more minus the row/columns a
    * previous insert already added directly below (or right of) this assembly,
    * i.e. only those recorded at a position inside {@code (top, bottom]} of this
    * assembly. An insert at or before the assembly's top moved the assembly
    * itself along with everything after it, and an insert after its bottom left
    * the assemblies in between where they were; neither opened room here, so
    * neither is netted out.
    * @param expanded the row/column insert map.
    * @param obj the object assembly cause the viewsheet to insert row/column.
    * @param size the obj assembly old grid size.
    * @param more the insert row/column count.
    * @param exprow inset row or column.
    */
   protected int getMore(Map<String, Map<Integer, Integer>> expanded,
      VSAssembly obj, Dimension size, int more, boolean exprow)
   {
      if(obj == null || obj.getViewsheet() == null) {
         return more;
      }

      Map<Integer, Integer> vexpand =
         expanded.get(obj.getViewsheet().getAbsoluteName());

      if(vexpand == null) {
         return more;
      }

      Set keys = vexpand.keySet();

      if(keys == null) {
         return more;
      }

      int start = exprow ? obj.getPixelOffset().y : obj.getPixelOffset().x;
      // the position this assembly inserts at, same as the key used in addMore()
      int insertPos = start + (exprow ? size.height : size.width);
      int added = 0;
      Iterator<Integer> iterator = keys.iterator();

      while(iterator.hasNext()) {
         int pos = iterator.next();

         // only an earlier insert made at a position inside (start, insertPos] added
         // room directly below/right of this assembly: an insert at or before start
         // moved this assembly together with everything after it, and an insert after
         // insertPos left the assemblies between insertPos and that position where
         // they were, so netting it out here under-shifts them. (77208, 71211)
         if(pos > start && pos <= insertPos) {
            added += vexpand.get(pos);
         }
      }

      return more - added;
   }

   /**
    * Add more row/column.
    */
   protected void addMore(Map<String, Map<Integer, Integer>> expanded,
                          VSAssembly obj, Dimension size, int more,
                          boolean exprow)
   {
      if(obj == null || obj.getViewsheet() == null) {
         return;
      }

      Map<Integer, Integer> vexpand = expanded.get(obj.getViewsheet().getAbsoluteName());

      if(vexpand == null) {
         vexpand = new HashMap<>();
         expanded.put(obj.getViewsheet().getAbsoluteName(), vexpand);
      }

      int pos = exprow ? obj.getPixelOffset().y + size.height :
                         obj.getPixelOffset().x + size.width;
      Integer added = vexpand.get(pos);

      if(added != null) {
         more = more + added;
      }

      vexpand.put(pos, more);
   }

   /**
    * Get the assembly's grid point on top level viewsheet.
    */
   private Point getPointInTopViewsheet(VSAssembly ass, boolean leftTop) {
      Point gridp = ass.getPixelOffset();
      Viewsheet vs = ass.getViewsheet();

      if(vs.isEmbedded()) {
         return viewsheet.getPixelPosition(ass.getVSAssemblyInfo());
      }
      else if(!leftTop && ass instanceof FloatableVSAssembly) {
         Point pixelOff = ass.getPixelOffset();

         if(pixelOff != null) {
            int x = gridp.x;
            int y = gridp.y;
            x = pixelOff.x > 0 ? x + 1 : x;
            y = pixelOff.y > 0 ? y + 1 : y;
            gridp = new Point(x, y);
         }
      }

      return gridp;
   }

   /**
    * Get the assembly's grid point on top level viewsheet.
    */
   private Point getPointInViewsheet(VSAssembly ass, boolean leftTop) {
      Point gridp = ass.getPixelOffset();

      if(!leftTop && ass instanceof FloatableVSAssembly) {
         Point pixelOff = ass.getPixelOffset();

         if(pixelOff != null) {
            int x = gridp.x;
            int y = gridp.y;
            x = pixelOff.x > 0 ? x + 1 : x;
            y = pixelOff.y > 0 ? y + 1 : y;
            gridp = new Point(x, y);
         }
      }

      return gridp;
   }

   /**
    * Insert row and column when expand assembly.
    * @param obj the expand assembly.
    * @param size the obj's size original size.
    * @param insertrow the rows to be insert.
    * @param insertcol the columns to be insert.
    */
   protected void insertRowCol(VSAssembly obj, Dimension size, int insertrow,
                             int insertcol) {
      /*
        For example insert row to viewsheet, the step:
        1: get all assemblies in the viewsheet which same as obj.
        2: move the position of all the assemblies if needed.
        3: insert rows for the viewsheet which the obj in.
        4: if the viewsheet is embedded, then the viewsheet will cause the
           parent viewsheet to expand(just same as a object assembly).
        5: loop 1->2->3->4.

        functions:
        insert()-->
           moveAssemblies()-->
              addGrid()-->
                 expandParent()-->
                    goto moveAssemblies()
       */
      insert(obj, size, insertrow, true);
      insert(obj, size, insertcol, false);
   }

   /**
    * Insert row or column.
    * @param obj the object assembly cause the viewsheet to insert row/column.
    * @param size the obj assembly old grid size.
    * @param more expand row/column count by grid.
    * @param exprow inset row or column.
    */
   private void insert(VSAssembly obj, Dimension size, int more, boolean exprow) {
      if(more > 0) {
         more = getMore(exprow ? rmap : cmap, obj, size, more, exprow);
      }

      if(more <= 0) {
         return;
      }

      addMore(exprow ? rmap : cmap, obj, size, more, exprow);
      Dimension oldSize = getViewsheetSize(obj.getViewsheet(), true);
      moveAssemblies(obj, size, more, exprow);
      addGrid(obj, size, more, exprow);
      expandParent(obj.getViewsheet(), oldSize, exprow);
   }

   /**
    * Move all assembies which in the same viewsheet with the assembly.
    * @param obj the expand object assembly cause the move assemby.
    * @param size the obj old size by grid.
    * @param more move row/column count.
    * @param exprow to move row or column direction.
    */
   protected void moveAssemblies(VSAssembly obj, Dimension size, int more, boolean exprow) {
      Viewsheet vs = obj == null ? null : obj.getViewsheet();

      if(vs == null) {
         return;
      }

      Point tpos = getPointInViewsheet(obj, true);
      int next = exprow ? tpos.y + size.height : tpos.x + size.width;
      Assembly[] objs = vs.getAssemblies(false);

      // fix bug1256630642885(children assemblies display
      // in uncorrect position in container)
      objs = removeChildrenInContainer(vs, objs, obj);

      for(int i = 0; i < objs.length; i++) {
         // annotation position base on assembly, so don't move it
         if(objs[i] == null || objs[i] instanceof AnnotationVSAssembly ||
            objs[i] instanceof AnnotationLineVSAssembly ||
            objs[i] instanceof AnnotationRectangleVSAssembly)
         {
            continue;
         }

         Point p2 = objs[i].getPixelOffset();
         Point topp2 = getPointInViewsheet((VSAssembly) objs[i], false);
         int pos2 = exprow ? topp2.y : topp2.x;

         if(pos2 >= next) {
            if(exprow) {
               objs[i].setPixelOffset(new Point(p2.x, p2.y + more));
            }
            else {
               objs[i].setPixelOffset(new Point(p2.x + more, p2.y));
            }
         }
      }
   }

   /**
    * Remove assemblies contained in container assembly to avoid children
    * assemblies's position being caculated again.
    * @param vs view sheet.
    * @param objs all assemblies in current view sheet.
    */
   private Assembly[] removeChildrenInContainer(Viewsheet vs, Assembly[] objs,
                                                VSAssembly source) {
      List<Assembly> assemblies = Arrays.stream(objs).collect(Collectors.toList());
      List<Assembly> children = new ArrayList<>();

      for(int i = assemblies.size() - 1; i >= 0; i--) {
         Assembly current = assemblies.get(i);

         if(current instanceof ContainerVSAssembly) {
            ContainerVSAssembly parent = (ContainerVSAssembly) current;

            if(!parent.containsAssembly(source.getName())) {
               String[] childNames = parent.getAssemblies();

               for(int j = childNames.length - 1; j >= 0; j--) {
                  children.add(vs.getAssembly(childNames[j]));
               }
            }
         }
      }

      for(int i = children.size() - 1; i >= 0; i--) {
         assemblies.remove(children.get(i));
      }

      return assemblies.toArray(new Assembly[] {});
   }

   /**
    * Add grid for the viewsheet which the assembly in.
    * @param obj the object assembly cause the viewsheet to add grid.
    * @param size the object old size by grid, to tag where start add grid.
    * @param more add grid row/column count.
    * @param exprow add row or column.
    */
   private void addGrid(VSAssembly obj, Dimension size, int more,
                        boolean exprow) {
      Viewsheet vs = obj == null ? null : obj.getViewsheet();

      if(vs == null) {
         return;
      }

      if(vs.isEmbedded()) {
         ViewsheetVSAssemblyInfo vinfo = (ViewsheetVSAssemblyInfo) vs.getInfo();
         Dimension pixelsize = getViewsheetSize(vs, false);

         if(exprow) {
            pixelsize.height = pixelsize.height + more;
         }
         else {
            pixelsize.width = pixelsize.width + more;
         }

         vinfo.setPixelSize(pixelsize);
      }
   }

   /**
    * Expand the parent viewsheet which the viewsheet in.
    * @param vs the expanded viewsheet cause parent viewsheet to expand.
    * @param osize the expanded viewsheet old size.
    * @param exprow expand row or column direction.
    */
   protected void expandParent(Viewsheet vs, Dimension osize, boolean exprow) {
      Viewsheet pvs = vs == null ? null : vs.getViewsheet();

      if(pvs == null) {
         return;
      }

      Dimension nsize = getViewsheetSize(vs, true);
      int more = exprow ? nsize.height - osize.height :
                 nsize.width - osize.width;
      // @by davyc, for embedded viewsheet, may expand more times, so
      // its hard to maintain the really more insert columns, so here
      // just ignore it
      //more = getMore(expanded, vs, osize, more, exprow);

      if(more <= 0) {
         return;
      }

      //addMore(expanded, vs, osize, more, exprow);
      moveAssemblies(vs, osize, more, exprow);
      Dimension posize = getViewsheetSize(pvs, true);
      addGrid(vs, osize, more, exprow);
      expandParent(pvs, posize, exprow);
   }

   /**
    * Check whether an assembly is child of another assembly.
    */
   private boolean isChildOfContainer(Assembly child, Assembly parent,
                                      Viewsheet vs) {
      if(!(parent instanceof ContainerVSAssembly)) {
         return false;
      }

      ContainerVSAssembly container = (ContainerVSAssembly) parent;

      if(container.containsAssembly(child.getName())) {
         return true;
      }
      else {
         String[] children = container.getAssemblies();

         for(int i = 0; i < children.length; i++) {
            Assembly assembly = vs.getAssembly(children[i]);

            if(isChildOfContainer(child, assembly, vs)) {
               return true;
            }
         }
      }

      return false;
   }

   /**
    * Check if an assembly overlaps with others.
    * @param ignoreContainer indicates whether ignore the container the assembly
    * belongs to.
    */
   protected boolean isOverlaps(VSAssembly assembly, Viewsheet vs,
                                boolean ignoreContainer) {
      Rectangle ibounds = assembly.getBounds();
      Assembly[] assemblies = vs.getAssemblies();

      for(int i = 0; i < assemblies.length; i++) {
         Assembly asm = assemblies[i];

         if(asm.equals(assembly) || !needExport((VSAssembly) asm) ||
            AnnotationVSUtil.isAnnotation((VSAssembly) asm))
         {
            continue;
         }

         Rectangle bounds = asm.getBounds();

         if(isIntersect(ibounds, bounds, true) &&
            isIntersect(ibounds, bounds, false))
         {
            if(ignoreContainer && (isChildOfContainer(assembly, asm, vs) ||
               isChildOfContainer(asm, assembly, vs)))
            {
               continue;
            }
            else {
               if(!isExportedAsText(asm)) {
                  continue;
               }
               else {
                  return true;
               }
            }
         }
      }

      return false;
   }

   /**
    * Bug #26801. All assemblies are floatable assemblies in 12-3.
    *    When exporting to Excel, because the text is written into the cell,
    * image will overwrite the text display, so add a hook to determine whether to
    * export as text when the assembly is exported to Excel. If it is exported as text,
    * and If image overlaps, image is not exported.
    */
   protected boolean isExportedAsText(Assembly assembly) {
      return false;
   }

   /**
    * Write the image to the output stream.
    * @param img  the image to write
    * @param out  the output stream to write to
    * @throws IOException  if writing to the output stream failed
    */
   protected void writeSheetImage(BufferedImage img, OutputStream out) throws Exception {
      byte[] buf = VSUtil.getImageBytes(img, 72 * 2);
      out.write(buf);
   }

   /**
    * Check two rectangle is x/y interaction.
    */
   private boolean isIntersect(Rectangle rect1, Rectangle rect2, boolean x) {
      if(x) {
         return rect2.x >= rect1.x && rect2.x < rect1.x + rect1.width ||
                rect1.x >= rect2.x && rect1.x < rect2.x + rect2.width;
      }
      else {
         return rect2.y >= rect1.y && rect2.y < rect1.y + rect1.height ||
                rect1.y >= rect2.y && rect1.y < rect2.y + rect2.height;
      }
   }

   /**
    * Get pixel/grid size of the viewsheet.
    * @param grid identify to get grid size or pixel size.
    */
   private Dimension getViewsheetSize(Viewsheet vs, boolean grid) {
      if(vs == null || vs.getViewsheet() == null) {
         return new Dimension(0, 0);
      }

      ViewsheetVSAssemblyInfo info = (ViewsheetVSAssemblyInfo) vs.getInfo();
      return (Dimension) info.getPixelSize().clone();
   }

   /**
    * Add hyperlink to the chart.
    * @param vgraph graph info
    * @param data the data set
    * @param info chart info
    * @param bounds chart bounds
    */
   protected void processHyperlink(VGraph vgraph, DataSet data,
                                 VSAssemblyInfo info, Rectangle2D bounds)
   {
      if(!(data instanceof AttributeDataSet)) {
         return;
      }

      VSChartInfo vsinfo = ((ChartVSAssemblyInfo) info).getVSChartInfo();
      AttributeDataSet adata = (AttributeDataSet) data;

      for(int i = 0; i < vgraph.getVisualCount(); i++) {
         Visualizable v = vgraph.getVisual(i);

         if(v instanceof ElementVO) {
            if(v instanceof GraphVO) {
               ArrayList subvos = new ArrayList();
               VGraph subgraph =((GraphVO) v).getVGraph();
               subvos.addAll(GTool.getVOs(subgraph));
               DataSet sub = subgraph.getCoordinate().getDataSet();

               for(int j = 0; j < subvos.size(); j++) {
                  Object vo = subvos.get(j);

                  if(vo instanceof ElementVO) {
                     processGraphVO((ElementVO) vo, adata, vgraph, sub, bounds);
                  }
               }
            }
            else {
               processGraphVO((ElementVO) v, adata, vgraph, null, bounds);
            }
         }
      }

      processAxisLink(vgraph, bounds, vsinfo);
      drawLinkUnderLine(vgraph, data, vsinfo, VizContext.of(info).modern);
   }

   /**
    * Draw the underline of hyperlink.
    * @param vo elementvo
    * @param data the data set
    * @param vgraph graph info
    * @param sub dataset
    * @param bounds chart bounds
    */
   private void processGraphVO(ElementVO vo, AttributeDataSet data, VGraph vgraph,
                               DataSet sub, Rectangle2D bounds)
   {
      processElementVOLink(vo, data, vgraph, sub, bounds);
      processVOTextLink(vo, data, vgraph, sub, bounds);
   }

   /**
    * Draw the underline of hyperlink.
    * @param vgraph graph info
    * @param data the data set
    * @param vsinfo chart info
    */
   private void drawLinkUnderLine(VGraph vgraph, DataSet data, VSChartInfo vsinfo,
                                  boolean modern)
   {
      GraphUtil.processHyperlink(vsinfo, vgraph, data, modern);
   }

   /**
    * Add hyperlink to dimension label.
    * @param vgraph graph info
    * @param bounds chart bounds
    * @param vsinfo chart info
    */
   private void processAxisLink(VGraph vgraph, Rectangle2D bounds,
                                VSChartInfo vsinfo)
   {
      Hyperlink.Ref hyperlink = null;
      Map<String,Hyperlink> links = new HashMap<>();
      addDimensionHyperlink(vsinfo.getRTAxisFields(), links);
      Object[] axises = Tool.mergeArray(
         vgraph.getAxesAt(Coordinate.TOP_AXIS),
         vgraph.getAxesAt(Coordinate.BOTTOM_AXIS));
      axises = Tool.mergeArray(axises,
                               vgraph.getAxesAt(Coordinate.RIGHT_AXIS));
      axises = Tool.mergeArray(axises,
                               vgraph.getAxesAt(Coordinate.LEFT_AXIS));

      for(int i = 0; i < axises.length; i++) {
         Axis axis = (DefaultAxis) axises[i];
         VLabel[] labels = axis.getLabels();

         for(int j = 0; j < labels.length; j++) {
            if(!(labels[j] instanceof VDimensionLabel)) {
               continue;
            }

            VDimensionLabel dlabel = (VDimensionLabel) labels[j];
            Shape shape = dlabel.getTransformedBounds();
            VDimensionLabel vlbl = (VDimensionLabel) labels[j];
            String dimName = vlbl.getDimensionName();
            Object value = Tool.getDataString(vlbl.getValue(), false);
            Hyperlink link = links.get(dimName);

            if(dimName != null && value != null && link != null) {
               HashMap map = new HashMap();
               map.put(dimName, value);
               hyperlink = new Hyperlink.Ref(link, map);
               setHyperlink(vgraph, bounds, hyperlink, shape);
            }
         }
      }
   }

   /**
    * Add link in the ElementVO.
    * @param evo elementvo
    * @param data the dataset
    * @param vgraph graph info
    * @param sub dataset
    * @param bounds chart bounds
    */
   private void processElementVOLink(ElementVO evo, AttributeDataSet data,
                                     VGraph vgraph, DataSet sub, Rectangle2D bounds)
   {
      Shape[] shapes = evo.getShapes();

      if(GraphTypeUtil.supportPoint(evo) || GraphUtil.supportSubSection(evo)) {
         int[] arr = evo.getRowIndexes();

         for(int i = 0; i < shapes.length; i++) {
            if(i >= arr.length) { // script chart
               break;
            }

            Hyperlink.Ref hyperlink = getHyperlink(evo, evo.getColIndex(), data, sub, false);
            setHyperlink(vgraph, bounds, hyperlink, shapes[i]);
         }
      }
      else {
         for(Shape shape : shapes) {
            Hyperlink.Ref hyperlink = getHyperlink(evo, -1, data, sub, false);
            setHyperlink(vgraph, bounds, hyperlink, shape);
         }
      }
   }

   /**
    * Add link in the VOTexts which belong to the ElementVO.
    * @param evo elementvo
    * @param data the dataset
    * @param vgraph graph info
    * @param sub dataset
    * @param bounds chart bounds
    */
   private void processVOTextLink(ElementVO evo, AttributeDataSet data,
                                  VGraph vgraph, DataSet sub, Rectangle2D bounds)
   {
      VOText[] texts = {};

      if(evo instanceof LineVO) {
         texts = evo.getVOTexts();
      }
      else if(evo instanceof Pie3DVO) {
         texts = evo.getVOTexts();
      }
      else {
         texts = new VOText[] {evo.getVOText()};
      }

      if(GraphTypeUtil.supportPoint(evo) || GraphUtil.supportSubSection(evo)) {
         int[] arr = evo.getRowIndexes();

         for(int i = 0; i < texts.length; i++) {
            if(texts[i] == null || texts[i].getZIndex() < 0) {
               continue;
            }

            if(i >= arr.length) {
               break;
            }

            Hyperlink.Ref hyperlink = getHyperlink(evo, evo.getColIndex(),
                                                   data, sub, true);
            setHyperlink(vgraph, bounds, hyperlink,
                         texts[i].getTransformedBounds());
         }
      }
      else {
         for(int i = 0; i < texts.length; i++) {
            if(texts[i] == null || texts[i].getZIndex() < 0) {
               continue;
            }

            Hyperlink.Ref hyperlink = getHyperlink(evo, -1, data, sub, true);
            setHyperlink(vgraph, bounds, hyperlink,
                         texts[i].getTransformedBounds());
         }
      }
   }

   /**
    * Get hyperlink.
    * @param elemVO elementvo
    * @param col column index
    * @param data the dataset
    * @param sub dataset
    * @param text
    * @return the hyperlink ref
    */
   private Hyperlink.Ref getHyperlink(ElementVO elemVO, int col,
                                      AttributeDataSet data, DataSet sub, boolean text) {
      String measure = GraphUtil.getHyperlinkMeasure(elemVO, text);

      if(measure == null) {
         return null;
      }

      Object ref = null;

      if(data instanceof VSDataSet) {
         int subidx = GraphUtil.getSubRowIndex(elemVO, col);
         Hyperlink link = ((VSDataSet) data).getHyperlink(measure);
         sub = sub == null ? data : sub;
         ref = GraphUtil.getHyperlink(link, sub, subidx);
      }

      return (Hyperlink.Ref) ref;
   }

   /**
    * Add the hyperlink to the file.
    * @param vgraph vgraph
    * @param bounds the chart bounds
    * @param hyperlink the hyperlink to link to
    * @param shape the shape of the hyperlink area
    */
   protected void setHyperlink(VGraph vgraph, Rectangle2D bounds,
                             Hyperlink.Ref hyperlink, Shape shape)
   {
      if(hyperlink == null || hyperlink.getLinkType() != Hyperlink.WEB_LINK) {
         return;
      }
   }

   /**
    * Emit the empty-plot hyperlink. The link should be registered on the plot
    * rectangle only (not the axes or legends). Default is a no-op; subclasses
    * override.
    *
    * @param ref          the hyperlink reference
    * @param vgraph       the rendered VGraph; use {@code vgraph.getPlotBounds()}
    *                     (graph-local coords) to derive the actual plot rectangle
    * @param chartBounds  on-page chart rectangle excluding title, padding and border
    */
   protected void writeEmptyPlotHyperlink(Hyperlink.Ref ref, VGraph vgraph,
                                          Rectangle2D chartBounds)
   {
      // subclasses override to emit the link
   }

   /**
    * Add dimension hyperlink.
    * @param refs refs
    * @param links hyperlinks
    */
   private void addDimensionHyperlink(VSDataRef[] refs, Map<String,Hyperlink> links) {
      if(refs == null || refs.length <= 0) {
         return;
      }

      for(int i = 0; i < refs.length; i++) {
         if(refs[i] instanceof XDimensionRef && refs[i] instanceof HyperlinkRef)
         {
            HyperlinkRef dim = (HyperlinkRef) refs[i];
            Hyperlink hyper = dim.getHyperlink();

            if(hyper != null) {
               links.put(((ChartRef) dim).getFullName(), hyper);
            }
         }
      }
   }

   // compare bottom of the table
   protected Comparator<VSAssembly> bottomComparator = Comparator.comparingInt(
      obj -> getPointInTopViewsheet(obj, false).y);

   // compare right side of the table
   protected Comparator<VSAssembly> rightComparator = Comparator.comparingInt(
      obj -> getPointInTopViewsheet(obj, false).x);

   protected void writeChartBackgroundShape(ChartVSAssembly chart, ChartVSAssemblyInfo info,
                                            Point pos, Dimension size)
   {
      // draw background and border
      RectangleVSAssembly outer = new RectangleVSAssembly(chart.getViewsheet(), "");
      RectangleVSAssemblyInfo outerInfo = (RectangleVSAssemblyInfo) outer.getInfo();
      outerInfo.setLineStyle(0);
      Color background = info.getFormat().getBackground();
      outerInfo.getFormat().getUserDefinedFormat().setBackground(background);
      outerInfo.getFormat().getUserDefinedFormat()
         .setBorders(info.getFormat().getBorders());
      outerInfo.getFormat().getUserDefinedFormat()
         .setBorderColors(info.getFormat().getBorderColors());
      outerInfo.setPixelOffset(pos);
      outerInfo.setPixelSize(new Dimension(size.width + 1, size.height));
      writeShape(outer);
   }

   /**
    * @param info the info to get the title height of.
    *
    * @return the title height if the info has a visible title, otherwise 0.
    */
   protected int getTitleHeight(VSAssemblyInfo info) {
      if(info instanceof TitledVSAssemblyInfo) {
         final TitledVSAssemblyInfo titledInfo = (TitledVSAssemblyInfo) info;

         if(titledInfo.isTitleVisible()) {
            // a chart's lane as the export draws it
            return titledInfo instanceof ChartVSAssemblyInfo chartInfo ?
               chartInfo.getExportTitleHeight() : titledInfo.getTitleHeight();
         }
      }

      return 0;
   }

   /**
    * @param format the format to get the border offsets of.
    *
    * @return the border offsets of the format.
    */
   protected Insets2D getBorderOffset(VSCompositeFormat format) {
      double top = 0;
      double left = 0;

      if(format != null && format.getBorders() != null) {
         if(format.getBorders().top == StyleConstants.THICK_LINE) {
            top = 2.5;
         }
         else if(format.getBorders().top == StyleConstants.MEDIUM_LINE) {
            top = 2;
         }
         else {
            top = 1;
         }

         if(format.getBorders().left == StyleConstants.THICK_LINE) {
            left = 4;
         }
         else if(format.getBorders().left == StyleConstants.MEDIUM_LINE) {
            left = 2;
         }
         else {
            left = 1;
         }
      }

      // bottom, right not yet needed for export layout so ignored.
      return new Insets2D(top, left, 0, 0);
   }

   /**
    * @return if only export chart as image.
    */
   protected boolean exportChartAsImage(ChartVSAssembly chart) {
      return true; // ExcelBuilder.exportChartAsImage() always returns true now
   }

   /*
    * Some operations may damage the file. Solve the file corruption problem here
    */
   protected void fixFileError() {}

   /**
    * Sort assemblies by the row count when export to html (54547).
    * Export the larger row count after the less row count, to avoid other assemblies not
    * renderred util the larget row count assembly render finished.
    */
   private void sortAssemblies(Assembly[] assemblies) {
      if(!(this instanceof HTMLVSExporter)) {
         return;
      }

      Arrays.sort(assemblies, new Comparator<Assembly>() {
         @Override
         public int compare(Assembly assembly1, Assembly assembly2) {
            if(assembly1 == null || assembly2 == null) {
               return 0;
            }

            int level_1 = assembly1 instanceof TableDataVSAssembly ? 1 : 0;
            int level_2 = assembly2 instanceof TableDataVSAssembly ? 1 : 0;

            if(level_1 == 0 && level_2 == 0) {
               try {
                  TableLens lens = box.getVSTableLens(assembly1.getAbsoluteName(), false, 1);
                  lens = getRegionTableLens(lens, (TableDataVSAssembly) assembly1, box);

                  if(lens != null) {
                     lens.moreRows(Integer.MAX_VALUE);
                     level_1 = lens.getRowCount();
                  }
               }
               catch(Exception ignore) {
               }

               try {
                  TableLens lens = box.getVSTableLens(assembly2.getAbsoluteName(), false, 1);
                  lens = getRegionTableLens(lens, (TableDataVSAssembly) assembly2, box);

                  if(lens != null) {
                     lens.moreRows(Integer.MAX_VALUE);
                     level_2 = lens.getRowCount();
                  }
               }
               catch(Exception ignore) {
               }
            }

            return level_1 < level_2 ? -1 : 1;
         }
      });
   }

   public static String getFileType(int type) {
      String ftype = null;

      switch(type) {
      case FileFormatInfo.EXPORT_TYPE_EXCEL:
         ftype = "xlsx";
         break;
      case FileFormatInfo.EXPORT_TYPE_POWERPOINT:
         ftype = "pptx";
         break;
      case FileFormatInfo.EXPORT_TYPE_PDF:
         ftype = "pdf";
         break;
      case FileFormatInfo.EXPORT_TYPE_PNG:
         ftype = "png";
         break;
      case FileFormatInfo.EXPORT_TYPE_HTML:
         ftype = "html";
         break;
      case FileFormatInfo.EXPORT_TYPE_CSV:
         ftype = "csv";
         break;
      default:
      }

      return ftype;
   }

   /**
    * Get the coordinate helper for this exporter. Returns null by default;
    * subclasses with a coordinate helper should override.
    */
   protected CoordinateHelper getHelper() {
      return null;
   }

   /**
    * Draw a rich title over the content box of its title lane.
    * @param titleObj the title text box, already written with empty text.
    */
   protected void writeRichTitle(TextVSAssembly titleObj, RichTitleAssemblyInfo info,
                                 ResolvedRichTitle rich)
   {
      Insets insets = info.getRichTitleInsets();
      int width = rich.getWidth();
      int height = getRichTitleContentHeight(titleObj, rich, insets);

      // no content box to draw into
      if(width <= 0 || height <= 0) {
         return;
      }

      try {
         drawRichTitle(info, titleObj, rich, insets, info.getSpokenTitle());
      }
      catch(CancellationException | SheetMaxRowsException ex) {
         throw ex;
      }
      // one title must not stop the export
      catch(Exception ex) {
         LOG.error("Failed to write the rich title of {}", info.getAbsoluteName(), ex);
      }
   }

   /**
    * Get the height of a rich title's content box. A table's title cell can be lower than the
    * lane the title was laid out in.
    * @param box the title text box.
    * @param insets the title border and padding, in pixels.
    */
   protected static int getRichTitleContentHeight(TextVSAssembly box, ResolvedRichTitle rich,
                                                  Insets insets)
   {
      int height = Math.min(rich.getLaneHeight(), box.getPixelSize().height);
      return height - insets.top - insets.bottom;
   }

   /**
    * Get the height this format gives a table's title.
    * @param columnWidths the widths of the drawn columns, or null when they aren't known.
    * @return the height, 0 when the title is hidden.
    */
   protected int getTableTitleHeight(TableDataVSAssemblyInfo info, int[] columnWidths) {
      return TableTitles.getHeight(info, columnWidths, getTableCardInset(info), this);
   }

   /**
    * Get the text this format writes in the title cell of a table with a rich title.
    * @return the text, or null where the title is drawn over the empty cell.
    */
   protected String getTableTitleText(TableDataVSAssemblyInfo info) {
      return null;
   }

   /**
    * Draw a table's rich title over its title cell, already written with empty text.
    * @param vs the table's viewsheet.
    * @param cardWidth the width of the table's card.
    * @param height the height of the title cell.
    * @param cardInset the inset the format draws the grid in.
    */
   void writeTableTitle(Viewsheet vs, TableDataVSAssemblyInfo info, int cardWidth, int height,
                        Insets cardInset)
   {
      ResolvedRichTitle rich = info.resolveRichTitle(
         info.getRichTitleLaneWidth(cardWidth), richTitleDark(info, info.getAbsoluteName()), true);

      if(rich == null || height <= 0) {
         return;
      }

      // a box at the title cell's bounds; it is never written itself
      Point pos = info.getPixelOffset();
      TextVSAssembly box = new TextVSAssembly();
      TextVSAssemblyInfo boxInfo = (TextVSAssemblyInfo) box.getInfo();
      boxInfo.setPixelOffset(new Point(pos.x + cardInset.left, pos.y + cardInset.top));
      boxInfo.setPixelSize(new Dimension(
         Math.max(0, cardWidth - cardInset.left - cardInset.right), height));
      boxInfo.setZIndex(info.getZIndex());
      box.setViewsheet(vs);
      writeRichTitle(box, info, rich);
   }

   /**
    * Draw a chart's info footnote at the bottom of the chart's content box.
    * @param pos the chart's position, as its title text box is placed from.
    * @param size the chart's size.
    */
   protected void writeFootnote(VSAssembly chart, ChartVSAssemblyInfo info,
                                ResolvedFootnote footnote, Point pos, Dimension size)
   {
      int width = footnote.getWidth();
      int height = footnote.getHeight();

      if(width <= 0 || height <= 0) {
         return;
      }

      TextVSAssembly box = createBandBox(chart, info, pos, size, width, height);

      try {
         drawFootnote(info, box, footnote, footnote.getText());
      }
      catch(CancellationException | SheetMaxRowsException ex) {
         throw ex;
      }
      catch(Exception ex) {
         LOG.error("Failed to write the footnote of {}", info.getAbsoluteName(), ex);
      }
   }

   /**
    * Draw a chart's footer at the bottom of the chart's content box.
    * @param pos the chart's position, as its title text box is placed from.
    * @param size the chart's size.
    */
   protected void writeFooter(VSAssembly chart, ChartVSAssemblyInfo info,
                              ResolvedRichTitle footer, Point pos, Dimension size)
   {
      int width = footer.getWidth();
      int height = footer.getLaneHeight();

      if(width <= 0 || height <= 0) {
         return;
      }

      TextVSAssembly box = createBandBox(chart, info, pos, size, width, height);

      try {
         drawFooter(info, box, footer, info.getSpokenFooter());
      }
      catch(CancellationException | SheetMaxRowsException ex) {
         throw ex;
      }
      // one footer must not stop the export
      catch(Exception ex) {
         LOG.error("Failed to write the footer of {}", info.getAbsoluteName(), ex);
      }
   }

   // a box at the bottom of the chart's content box, placed as the title text box is
   private TextVSAssembly createBandBox(VSAssembly chart, ChartVSAssemblyInfo info, Point pos,
                                        Dimension size, int width, int height)
   {
      Insets insets = info.getFootnoteInsets();
      TextVSAssembly box = new TextVSAssembly();
      TextVSAssemblyInfo boxInfo = (TextVSAssemblyInfo) box.getInfo();
      boxInfo.setPixelOffset(new Point(pos.x + insets.left,
                                       pos.y + size.height - insets.bottom - height));
      boxInfo.setPixelSize(new Dimension(width, height));
      boxInfo.setZIndex(info.getZIndex());
      box.setViewsheet(chart.getViewsheet());
      prepareAssembly(box);
      return box;
   }

   /**
    * Draw a rich title over its title text box. The default draws it as an image. A failure is
    * logged by the caller, so an override must leave its output clean when it throws.
    * @param box the title text box.
    * @param insets the title border and padding, in pixels.
    * @param alt the title's alternative text, or null for none.
    */
   protected void drawRichTitle(RichTitleAssemblyInfo info, TextVSAssembly box,
                                ResolvedRichTitle rich, Insets insets, String alt)
   {
      int height = getRichTitleContentHeight(box, rich, insets);
      BufferedImage img = RichTitlePainter.toImage(rich, rich.getWidth(), height,
                                                   RICH_TITLE_IMAGE_SCALE);
      writeTitleImage(info, box, img, insets, alt, false);
   }

   /**
    * Draw an info footnote over its band. The default draws it as an image. A failure is
    * handled as for the title.
    * @param box a text box at the band's bounds.
    * @param alt the footnote's alternative text, or null for none.
    */
   protected void drawFootnote(ChartVSAssemblyInfo info, TextVSAssembly box,
                               ResolvedFootnote footnote, String alt)
   {
      BufferedImage img = RichTitleFootnotePainter.toImage(footnote, footnote.getWidth(),
                                                           footnote.getHeight(),
                                                           RICH_TITLE_IMAGE_SCALE);
      writeTitleImage(info, box, img, new Insets(0, 0, 0, 0), alt, true);
   }

   /**
    * Draw a chart's footer over its band. The default draws it as the format draws a title. A
    * failure is handled as for the title.
    * @param box a text box at the band's bounds.
    * @param alt the footer's alternative text, or null for none.
    */
   protected void drawFooter(ChartVSAssemblyInfo info, TextVSAssembly box,
                             ResolvedRichTitle footer, String alt)
   {
      drawRichTitle(info, box, footer, new Insets(0, 0, 0, 0), alt);
   }

   /**
    * Write a rich title image over the title text box, inset by the title border and
    * padding. Draws through the coordinate helper, if any; formats without one override this.
    * @param box the text box the image is drawn over.
    * @param insets the title border and padding, in pixels.
    * @param alt the image's alternative text, or null for none.
    * @param footnote true for the footnote image, false for the title image.
    */
   protected void writeTitleImage(RichTitleAssemblyInfo info, TextVSAssembly box,
                                  BufferedImage img, Insets insets, String alt,
                                  boolean footnote)
   {
      CoordinateHelper helper = getHelper();

      if(helper == null) {
         return;
      }

      helper.drawImage(img, getTitleImageBounds(helper, box, insets));
   }

   /**
    * The bounds the title text box is drawn with, inset by the title border and padding in
    * output units.
    */
   protected static Rectangle2D getTitleImageBounds(CoordinateHelper helper,
                                                    TextVSAssembly titleObj, Insets insets)
   {
      Rectangle2D box = helper.getBounds(titleObj.getVSAssemblyInfo());
      double scale = helper.getScale();
      return new Rectangle2D.Double(
         box.getX() + insets.left * scale, box.getY() + insets.top * scale,
         box.getWidth() - (insets.left + insets.right) * scale,
         box.getHeight() - (insets.top + insets.bottom) * scale);
   }

   /**
    * Write an input assembly, rendering the label text and widget image
    * at split bounds. Falls back to writePicture() when no label is visible.
    * Subclasses must override writePicture() and may override this method
    * for format-specific rendering (e.g. HTML).
    */
   protected void writeInputWithLabel(VSAssembly assembly) {
      VSAssemblyInfo info = assembly.getVSAssemblyInfo();

      if(info == null) {
         return;
      }

      if(!hasVisibleLabel(info)) {
         writePicture(assembly);
         return;
      }

      CoordinateHelper helper = getHelper();

      if(helper == null) {
         return;
      }

      InputVSAssemblyInfo inputInfo = (InputVSAssemblyInfo) info;
      LabelInfo labelInfo = inputInfo.getLabelInfo();
      Rectangle2D fullBounds = expandBoundsForLabel(helper.getBounds(info), labelInfo);
      Rectangle2D[] bounds = splitInputBounds(fullBounds, labelInfo);
      Rectangle2D labelBounds = bounds[0];
      Rectangle2D widgetBounds = bounds[1];

      // Draw the assembly background and border around the full area (label + widget).
      // In the browser the outer wrapper element carries the assembly format (background,
      // border, round corner), so both the label and the widget share one visual boundary.
      helper.drawTextBox(fullBounds, fullBounds, info.getFormat(), null, null, null, false);

      // Draw the label text with its own label-specific format.
      helper.drawTextBox(labelBounds, getLabelFormat(labelInfo), labelInfo.getLabelText());

      if(isZeroSize(widgetBounds)) {
         return;
      }

      Dimension widgetSize = new Dimension(
         (int) Math.round(widgetBounds.getWidth()),
         (int) Math.round(widgetBounds.getHeight()));

      // Render the widget without the assembly background/border — they were drawn above
      // around the full (label + widget) bounds so the widget image must not repeat them.
      BufferedImage img = getInputImageNoAssemblyStyle(assembly, info, widgetSize);

      if(img != null) {
         helper.drawImage(img, widgetBounds);
      }
      else {
         LOG.warn("No image for input assembly: {}", assembly.getAbsoluteName());
      }
   }

   /**
    * Render a widget image with the assembly-level background and borders suppressed.
    * Used by {@link #writeInputWithLabel} which draws those styles around the full
    * (label + widget) bounds instead.
    *
    * <p>Both the runtime value (rValue) and the design-time value (dValue) must be
    * cleared for the suppression to take effect:
    * <ul>
    *   <li>{@code ClazzHolder.getRValue()} (used by borders) falls back to dValue
    *       when rValue is null, so setting rValue to null alone leaves the border
    *       visible.</li>
    *   <li>{@code DynamicValue.getRValue()} (used by background) auto-assigns dValue
    *       to rValue when rValue is null and dValue is a literal string, so setting
    *       rValue to null alone allows dValue to re-appear on the next read.</li>
    * </ul>
    */
   private BufferedImage getInputImageNoAssemblyStyle(VSAssembly assembly,
      VSAssemblyInfo info, Dimension widgetSize)
   {
      VSCompositeFormat fmt = info.getFormat();

      if(fmt == null) {
         return getInputImage(assembly, widgetSize);
      }

      VSFormat udf = fmt.getUserDefinedFormat();
      Color savedBg = udf.getBackground();
      boolean savedBgDefined = udf.isBackgroundDefined();
      String savedBgValue = udf.getBackgroundValue();
      boolean savedBgValDefined = udf.isBackgroundValueDefined();
      Insets savedBorders = udf.getBorders();
      boolean savedBordersDefined = udf.isBordersDefined();
      Insets savedBordersValue = udf.getBordersValue();
      boolean savedBordersValDefined = udf.isBordersValueDefined();

      // Clear both rValue and dValue so neither ClazzHolder nor DynamicValue
      // can resurrect the original value during widget image rendering.
      udf.setBackground(null);
      udf.setBackgroundValue(null);
      udf.setBorders(null);
      udf.setBordersValue(null);

      try {
         return getInputImage(assembly, widgetSize);
      }
      finally {
         udf.setBackground(savedBg, savedBgDefined);
         udf.setBackgroundValue(savedBgValue, savedBgValDefined);
         udf.setBorders(savedBorders, savedBordersDefined);
         udf.setBordersValue(savedBordersValue, savedBordersValDefined);
      }
   }

   /**
    * Write an assembly as a picture. Subclasses should override.
    */
   protected void writePicture(VSAssembly assembly) {
      // no-op, overridden in subclasses
   }

   /**
    * Draw the input label and render the widget text at the split bounds.
    * @return true if the label was drawn and widget text rendered, false otherwise.
    */
   protected boolean writeTextInputWithLabel(VSAssemblyInfo info, String txt) {
      Rectangle2D widgetBounds = writeInputLabelText(info);

      if(widgetBounds == null) {
         return false;
      }

      if(isZeroSize(widgetBounds)) {
         LOG.warn("Widget bounds too small for text input: {}", info.getAbsoluteName());
         return true;
      }

      getHelper().drawTextBox(widgetBounds, widgetBounds, getTextFormat(info),
         txt, null, info.getPadding(), false);
      return true;
   }

   /**
    * Draw the input label via the coordinate helper if visible.
    * @return the widget-only bounds if a label was drawn, null otherwise.
    * @see HTMLVSExporter#writeInputLabel — HTML variant using Writer
    */
   protected Rectangle2D writeInputLabelText(VSAssemblyInfo info) {
      if(!hasVisibleLabel(info)) {
         return null;
      }

      CoordinateHelper helper = getHelper();

      if(helper == null) {
         return null;
      }

      InputVSAssemblyInfo inputInfo = (InputVSAssemblyInfo) info;
      LabelInfo labelInfo = inputInfo.getLabelInfo();
      Rectangle2D fullBounds = expandBoundsForLabel(helper.getBounds(info), labelInfo);

      Rectangle2D[] bounds = splitInputBounds(fullBounds, labelInfo);
      helper.drawTextBox(bounds[0], getLabelFormat(labelInfo),
         labelInfo.getLabelText());

      return bounds[1];
   }

   /**
    * Check if an assembly has a visible, non-empty input label.
    */
   protected static boolean hasVisibleLabel(VSAssemblyInfo info) {
      if(!(info instanceof InputVSAssemblyInfo)) {
         return false;
      }

      LabelInfo labelInfo = ((InputVSAssemblyInfo) info).getLabelInfo();
      return labelInfo != null && labelInfo.isLabelVisible() &&
         labelInfo.getLabelText() != null && !labelInfo.getLabelText().isEmpty();
   }

   /**
    * Check if bounds have zero or negative width/height.
    */
   protected static boolean isZeroSize(Rectangle2D bounds) {
      return bounds.getWidth() <= 0 || bounds.getHeight() <= 0;
   }

   /**
    * Get the font to use for rendering an input label. This is the single font
    * source for both drawing and measurement (getLabelDimensions), and matches
    * the fallback used by LabelInfo.getRenderedHeight().
    */
   protected static Font getLabelFont(LabelInfo labelInfo) {
      VSCompositeFormat fmt = labelInfo.getLabelFormat();

      if(fmt != null && fmt.getFont() != null) {
         return fmt.getFont();
      }

      return VSAssemblyInfo.getDefaultFont(Font.PLAIN, 11);
   }

   /**
    * Get the label format, returning a default if null. The returned format always
    * has an explicit font so the drawing path uses the same font as the measurement
    * path (PDFPrinter.setFont ignores null, so an unset font would silently fall
    * back to whatever font was previously on the printer).
    */
   protected static VSCompositeFormat getLabelFormat(LabelInfo labelInfo) {
      VSCompositeFormat fmt = labelInfo.getLabelFormat();

      if(fmt != null && fmt.getFont() != null) {
         return fmt;
      }

      VSCompositeFormat result = fmt != null ? fmt.clone() : new VSCompositeFormat();
      result.getUserDefinedFormat().setFont(getLabelFont(labelInfo));
      return result;
   }

   /**
    * Split the full assembly bounds into label and widget regions.
    * @return [labelBounds, widgetBounds]
    */
   protected static Rectangle2D[] splitInputBounds(Rectangle2D fullBounds,
      LabelInfo labelInfo)
   {
      double x = fullBounds.getX();
      double y = fullBounds.getY();
      double fullW = fullBounds.getWidth();
      double fullH = fullBounds.getHeight();

      int[] dims = getLabelDimensions(labelInfo);
      int labelW = dims[0];
      int labelH = dims[1];
      int gap = Math.max(0, labelInfo.getLabelGap());

      Rectangle2D labelBounds;
      Rectangle2D widgetBounds;

      switch(labelInfo.getLabelPosition()) {
      case LabelInfo.TOP:
         labelBounds = new Rectangle2D.Double(x, y, fullW, labelH);
         widgetBounds = new Rectangle2D.Double(x, y + labelH + gap, fullW,
            Math.max(0, fullH - labelH - gap));
         break;
      case LabelInfo.BOTTOM:
         labelBounds = new Rectangle2D.Double(x, y + fullH - labelH, fullW, labelH);
         widgetBounds = new Rectangle2D.Double(x, y, fullW,
            Math.max(0, fullH - labelH - gap));
         break;
      case LabelInfo.RIGHT:
         // Center the label text vertically relative to the widget height,
         // matching the Angular preview which uses flexbox vertical centering.
         labelBounds = new Rectangle2D.Double(x + fullW - labelW,
            y + (fullH - labelH) / 2.0, labelW, labelH);
         widgetBounds = new Rectangle2D.Double(x, y,
            Math.max(0, fullW - labelW - gap), fullH);
         break;
      case LabelInfo.LEFT:
      default:
         // Center the label text vertically relative to the widget height,
         // matching the Angular preview which uses flexbox vertical centering.
         labelBounds = new Rectangle2D.Double(x, y + (fullH - labelH) / 2.0,
            labelW, labelH);
         widgetBounds = new Rectangle2D.Double(x + labelW + gap, y,
            Math.max(0, fullW - labelW - gap), fullH);
         break;
      }

      return new Rectangle2D[] { labelBounds, widgetBounds };
   }

   /**
    * Expand assembly bounds to include label + gap space for top/bottom labels.
    * Left/right labels squeeze within the existing pixelSize on the frontend
    * (via flex-shrink), so no expansion is needed for those positions.
    */
   protected static Rectangle2D expandBoundsForLabel(Rectangle2D bounds,
      LabelInfo labelInfo)
   {
      String pos = labelInfo.getLabelPosition();

      if(!LabelInfo.TOP.equals(pos) && !LabelInfo.BOTTOM.equals(pos)) {
         return bounds;
      }

      int[] dims = getLabelDimensions(labelInfo);
      int gap = Math.max(0, labelInfo.getLabelGap());

      // both TOP and BOTTOM add height: the label sits outside the widget area
      return new Rectangle2D.Double(
         bounds.getX(), bounds.getY(),
         bounds.getWidth(), bounds.getHeight() + dims[1] + gap);
   }

   /**
    * Adjust the export page size to account for input labels that extend
    * beyond the stored pixelSize. Mirrors the filtering logic in
    * Viewsheet.getPreferredBounds() to skip invisible/container assemblies.
    */
   public static Dimension adjustSizeForInputLabels(Viewsheet vs,
      Dimension size)
   {
      int maxW = size.width;
      int maxH = size.height;

      for(Assembly assembly : vs.getAssemblies()) {
         if(!(assembly instanceof VSAssembly vsAssembly)) {
            continue;
         }

         if(!vsAssembly.isVisible()) {
            continue;
         }

         String name = vsAssembly.getAbsoluteName();

         // skip float/popup/tip-view, embedded non-primary, and selection
         // container children to match Viewsheet.getPreferredBounds()
         if(VSUtil.isPopComponent(name, vs) || VSUtil.isTipView(name, vs)) {
            continue;
         }

         if(vs.isEmbedded() && !isAssemblyPrimary(vsAssembly)) {
            continue;
         }

         if(vsAssembly.getContainer() instanceof CurrentSelectionVSAssembly) {
            continue;
         }

         VSAssemblyInfo info = vsAssembly.getVSAssemblyInfo();

         if(!hasVisibleLabel(info)) {
            continue;
         }

         InputVSAssemblyInfo inputInfo = (InputVSAssemblyInfo) info;
         LabelInfo labelInfo = inputInfo.getLabelInfo();

         Dimension asmSize = info.getLayoutSize();
         Point pos = info.getLayoutPosition();

         if(asmSize == null) {
            asmSize = vs.getPixelSize(info);
         }

         if(pos == null) {
            pos = vs.getPixelPosition(info);
         }

         // skip off-screen assemblies (hidden data tips)
         if(pos.y < 0 && -pos.y > asmSize.height ||
            pos.x < 0 && -pos.x > asmSize.width)
         {
            continue;
         }

         Rectangle2D expanded = expandBoundsForLabel(
            new Rectangle2D.Double(pos.x, pos.y, asmSize.width, asmSize.height),
            labelInfo);

         maxW = Math.max(maxW, (int) Math.ceil(expanded.getMaxX()));
         maxH = Math.max(maxH, (int) Math.ceil(expanded.getMaxY()));

         // A LEFT/RIGHT label taller than the widget row is centered on it and so overhangs
         // the assembly (splitInputBounds), and those positions are not covered by
         // expandBoundsForLabel. Include the label box itself so the page is not cut through
         // it. An overhang above/left of the origin cannot be represented here -- the page
         // has no room to grow in that direction -- so only the far edges are extended.
         Rectangle2D labelBounds = splitInputBounds(expanded, labelInfo)[0];
         maxW = Math.max(maxW, (int) Math.ceil(labelBounds.getMaxX()));
         maxH = Math.max(maxH, (int) Math.ceil(labelBounds.getMaxY()));
      }

      return new Dimension(maxW, maxH);
   }

   /**
    * Adjust the export page size so the drop shadow of a shape at the right or
    * bottom edge of the content is not cut off. The shape writers draw the
    * shadow outside the assembly's own bounds (ShapeShadowUtil.expandForShadow),
    * while Viewsheet.getPreferredSize() only covers the assembly bounds.
    * Only the far edges can grow; a shadow bleeding above/left of the origin
    * cannot be represented by a page size. The filtering mirrors
    * Viewsheet.getPreferredBounds(). Shapes inside an embedded viewsheet are not
    * visited (the loop is not recursive, like adjustSizeForInputLabels).
    *
    * @param includeAnnotation whether annotation shapes are considered, matching
    *                          the flag the caller passed to getPreferredSize.
    */
   public static Dimension adjustSizeForShapeShadows(Viewsheet vs, Dimension size,
                                                     boolean includeAnnotation)
   {
      int maxW = size.width;
      int maxH = size.height;

      for(Assembly assembly : vs.getAssemblies(false, false, true, false, true)) {
         if(!(assembly instanceof VSAssembly vsAssembly) || !vsAssembly.isVisible()) {
            continue;
         }

         VSAssemblyInfo info = vsAssembly.getVSAssemblyInfo();

         if(!ShapeShadowUtil.isShapeShadow(info)) {
            continue;
         }

         if(!includeAnnotation && vsAssembly instanceof AnnotationRectangleVSAssembly) {
            continue;
         }

         String name = vsAssembly.getAbsoluteName();

         if(VSUtil.isPopComponent(name, vs) || VSUtil.isTipView(name, vs)) {
            continue;
         }

         if(vs.isEmbedded() && !isAssemblyPrimary(vsAssembly)) {
            continue;
         }

         if(vsAssembly.getContainer() instanceof CurrentSelectionVSAssembly) {
            continue;
         }

         Dimension asmSize = info.getLayoutSize();
         Point pos = info.getLayoutPosition();

         if(asmSize == null) {
            asmSize = vs.getPixelSize(info);
         }

         if(pos == null) {
            pos = vs.getPixelPosition(info);
         }

         // skip off-screen assemblies, like Viewsheet.getPreferredBounds()
         if(pos.y < 0 && -pos.y > asmSize.height || pos.x < 0 && -pos.x > asmSize.width) {
            continue;
         }

         Rectangle2D shadow = expandForShadowInk(
            new Rectangle2D.Double(pos.x, pos.y, asmSize.width, asmSize.height), info, 1);

         maxW = Math.max(maxW, (int) Math.ceil(shadow.getMaxX()));
         maxH = Math.max(maxH, (int) Math.ceil(shadow.getMaxY()));
      }

      return maxW == size.width && maxH == size.height ? size : new Dimension(maxW, maxH);
   }

   /**
    * Grow the bounds of a shape by the part of its drop shadow that can
    * actually hold ink, as opposed to ShapeShadowUtil.expandForShadow which
    * returns the whole (partly empty) image rectangle the writers draw into.
    * The blur is a gaussian kernel of exactly blurRadius on each side
    * (ShapeShadowUtil.getGaussianBlurFilter), so the offset shadow copy never
    * reaches further than offset + radius past the shape on the shadow side and
    * radius - offset on the opposite side. Returns the bounds unchanged for
    * anything that is not a shape drawing a shadow.
    *
    * @param scale the coordinate scale applied to the bounds.
    */
   public static Rectangle2D expandForShadowInk(Rectangle2D bounds, VSAssemblyInfo info,
                                                double scale)
   {
      if(bounds == null || !ShapeShadowUtil.isShapeShadow(info)) {
         return bounds;
      }

      Insets ink = getShadowInkInsets(info);

      return new Rectangle2D.Double(
         bounds.getX() - ink.left * scale,
         bounds.getY() - ink.top * scale,
         bounds.getWidth() + (ink.left + ink.right) * scale,
         bounds.getHeight() + (ink.top + ink.bottom) * scale);
   }

   /**
    * Get how far, in unscaled destination pixels, the shadow ink of a shape can
    * reach past each side of it. Never more than ShapeShadowUtil.getShadowInsets,
    * which is the extent of the image actually drawn.
    */
   static Insets getShadowInkInsets(VSAssemblyInfo info) {
      ShapeShadow shadow = ShapeShadowUtil.isShapeShadow(info) ?
         ((ShapeVSAssemblyInfo) info).getShadowInfo() : null;

      if(shadow == null) {
         return new Insets(0, 0, 0, 0);
      }

      Insets full = ShapeShadowUtil.getShadowInsets(info);
      // the shadow layer is built with the scaled insets and then mapped onto the
      // unscaled destination (VSShape/VSFloatable), so an ink extent measured in the
      // layer stretches by full / scaled
      Insets scaled = ShapeShadowUtil.getScaledShadowInsets(info);
      int radius = shadow.getBlurRadius();
      int offX = shadow.getOffsetX();
      int offY = shadow.getOffsetY();

      return new Insets(inkExtent(radius - offY, full.top, scaled.top),
                        inkExtent(radius - offX, full.left, scaled.left),
                        inkExtent(radius + offY, full.bottom, scaled.bottom),
                        inkExtent(radius + offX, full.right, scaled.right));
   }

   private static int inkExtent(int ink, int full, int scaled) {
      if(ink <= 0 || full <= 0 || scaled <= 0) {
         return 0;
      }

      return Math.min(full, (int) Math.ceil(ink * (double) full / scaled));
   }

   private static boolean isAssemblyPrimary(VSAssembly assembly) {
      if(!assembly.isPrimary()) {
         return false;
      }

      VSAssembly container = assembly.getContainer();
      return container == null || isAssemblyPrimary(container);
   }

   /**
    * Split an input assembly's pixel bounds into [labelBounds, widgetBounds].
    * Returns null if the assembly has no visible label.
    * The returned bounds are in the viewsheet pixel coordinate space.
    */
   protected static Rectangle2D[] splitInputPixelBounds(VSAssemblyInfo info, Viewsheet vs) {
      if(!hasVisibleLabel(info)) {
         return null;
      }

      InputVSAssemblyInfo inputInfo = (InputVSAssemblyInfo) info;
      LabelInfo labelInfo = inputInfo.getLabelInfo();
      Dimension size = info.getLayoutSize() != null ? info.getLayoutSize() : vs.getPixelSize(info);
      Point pos = info.getLayoutPosition() != null ? info.getLayoutPosition() : vs.getPixelPosition(info);
      Rectangle2D pixelBounds = new Rectangle2D.Double(pos.x, pos.y, size.width, size.height);
      Rectangle2D fullBounds = expandBoundsForLabel(pixelBounds, labelInfo);
      return splitInputBounds(fullBounds, labelInfo);
   }

   /**
    * Get [width, height] for the label, matching VsToReportConverter.addInputLabel().
    * The height is derived from the label font (not a fixed grid row height) so the
    * space reserved for the label tracks the font size, the way the browser does with
    * line-height on .vs-input-label.
    */
   private static int[] getLabelDimensions(LabelInfo labelInfo) {
      Font font = getLabelFont(labelInfo);
      int labelW = (int) Common.stringWidth(labelInfo.getLabelText(), font) + 6;
      int labelH = getLabelHeight(font);
      return new int[] { labelW, labelH };
   }

   /**
    * Get the rendered height of a label drawn with the given font. Matches
    * LabelInfo.getRenderedHeight(), which is used by the layout code.
    */
   protected static int getLabelHeight(Font font) {
      return (int) Math.ceil(Common.getHeight(font));
   }

   /**
    * Get image of an input assembly at a specific widget size,
    * excluding the label area.
    */
   protected BufferedImage getInputImage(VSAssembly assembly,
      Dimension widgetSize)
   {
      VSAssemblyInfo info = assembly.getVSAssemblyInfo();
      Viewsheet vs = info.getViewsheet();
      int type = assembly.getAssemblyType();
      VSObject obj = null;

      switch(type) {
      case AbstractSheet.RADIOBUTTON_ASSET:
         obj = new VSRadioButton(vs);
         break;
      case AbstractSheet.CHECKBOX_ASSET:
         obj = new VSCheckBox(vs);
         break;
      case AbstractSheet.COMBOBOX_ASSET:
         obj = new VSComboBox(vs);
         break;
      case AbstractSheet.SLIDER_ASSET:
         obj = new VSSlider(vs);
         break;
      case AbstractSheet.SPINNER_ASSET:
         obj = new VSSpinner(vs);
         break;
      default:
         return null;
      }

      obj.setViewsheet(vs);
      obj.setTheme(theme);
      obj.setAssemblyInfo(info);
      obj.setPixelSize(widgetSize);
      // resetTimeSliderSize not needed: none of the above types are time sliders

      if(obj instanceof VSFloatable) {
         return (BufferedImage) ((VSFloatable) obj).getImage(true);
      }
      else if(obj instanceof VSCompound) {
         return (BufferedImage) ((VSCompound) obj).getImage();
      }

      return null;
   }

   // viewsheet name --> map, map: insert row/column place --> insert number
   protected Map<String, Map<Integer, Integer>> rmap = new HashMap<>();
   protected Map<String, Map<Integer, Integer>> cmap = new HashMap<>();
   protected Viewsheet viewsheet; // base viewsheet
   protected AssetEntry entry; // corresponding asset entry of the viewsheet
   protected ViewsheetSandbox box;
   protected RuntimeViewsheet rvs;
   private boolean light;
   private boolean match; // match layout flag
   protected BiConsumer<String, TableLens> tableObserver;
   private boolean expandSelections; // expand selection list/tree
   protected boolean log = false; // should log execution
   private boolean logExport = false;
   private boolean failOnFailedQuery = false;
   protected FlexTheme theme;
   // the sheet index, Current View is 0, bookmark1 is 1, etc.
   // To fix bug1205749332140 caused by poi bug
   protected int index;
   protected int maxRows = 0;
   protected boolean onlyDataComponents;
   // fit the charts into their assembly regions instead of expanding them
   private boolean fitCharts;
   // charts expanded to the full chart size in the current sheet
   private final Set<String> expandedCharts = new HashSet<>();
   // expanded charts whose expanded size is capped (10000px) in the current sheet
   private final Set<String> cappedCharts = new HashSet<>();
   // assemblies whose title ink prepareAssembly put back to near-black in the current sheet
   private final Set<String> darkOptOutTitles = new HashSet<>();
   // dark assemblies with a dark card in the current sheet, when the page has no fill
   private final Set<String> darkCards = new HashSet<>();
   // what a card threw to end the export while its data was read
   private RuntimeException cardStop;
   // the info footnote drawn under the chart being written, or null
   ResolvedFootnote chartFootnote;
   // the height the footer takes off the plot of the chart being written, or 0
   int chartFooterBand;
   private static int fileType = -1;
   // the resolution of a rich title image, relative to its pixel size
   public static final int RICH_TITLE_IMAGE_SCALE = 2;
   // a browser selection row's 2px cell margin plus its 4px list indent
   private static final int SELECTION_TITLE_ROW_OFFSET = 6;

   private static final Logger LOG =
      LoggerFactory.getLogger(AbstractVSExporter.class);
}
