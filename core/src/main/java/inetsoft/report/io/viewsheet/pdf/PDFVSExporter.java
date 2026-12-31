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
package inetsoft.report.io.viewsheet.pdf;

import inetsoft.graph.VGraph;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.internal.GTool;
import inetsoft.report.*;
import inetsoft.report.Painter;
import inetsoft.report.composition.VSTableLens;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.report.gui.viewsheet.*;
import inetsoft.report.internal.*;
import inetsoft.report.internal.license.LicenseManager;
import inetsoft.report.io.viewsheet.*;
import inetsoft.report.io.viewsheet.excel.ExcelVSUtil;
import inetsoft.report.pdf.PDF3Generator;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.util.TableLoadException;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.uql.viewsheet.vslayout.PrintLayout;
import inetsoft.uql.viewsheet.vslayout.PrintLayoutResolver;
import inetsoft.util.*;
import inetsoft.util.graphics.SVGSupport;
import inetsoft.util.script.ScriptException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;

/**
 * The class is used to export pdf.
 *
 * @version 10.1, 13/01/2009
 * @author InetSoft Technology Corp
 */
public class PDFVSExporter extends AbstractVSExporter {
   /**
    * Constructor.
    * @param stream the specified OutputStream.
    */
   public PDFVSExporter(LibManagerProvider libManagerProvider, Cluster cluster, FileSystemService fileSystemService, DataSpace dataSpace, OutputStream stream) {
      this.libManagerProvider = libManagerProvider;
      this.cluster = cluster;
      this.fileSystemService = fileSystemService;
      this.dataSpace = dataSpace;
      helper = new PDFCoordinateHelper(stream);
      generator = PDF3Generator.getPDFGenerator(stream);
      genLink = SreeEnv.getProperty("pdf.generate.links").equalsIgnoreCase("true");
      Objects.requireNonNull(generator).getPrinter().
         setBackground(helper.getPrinter().getBackground());
   }

   @Override
   public int getFileFormatType() {
      return FileFormatInfo.EXPORT_TYPE_PDF;
   }

   @Override
   protected boolean supportsLightExport() {
      return true;
   }

   /**
    * Whether a sheet inherits a print layout depends on runtime visibility, which can differ
    * between the exported states, and write() emits either the print layout reports or the
    * canvas pages, never both. So the inheritance has to be decided over all states. (#78131)
    */
   @Override
   public boolean isPrepareStatesRequired() {
      return true;
   }

   /**
    * Decide whether the exported states inherit the print layout of an embedded viewsheet.
    * They do only when every state without a print layout of its own would inherit one;
    * when any of them would draw the canvas, all of them draw the canvas, so no state is
    * dropped and the print layout reports are never written after canvas pages. (#78131)
    * @param boxes the sandboxes of every state, in export order.
    */
   @Override
   public void prepareStates(List<ViewsheetSandbox> boxes) {
      inheritedBoxes.clear();
      boolean inherit = true;

      for(ViewsheetSandbox box : boxes) {
         PrintLayout playout = box.getViewsheet().getLayoutInfo().getPrintLayout();

         // the own print layout is part of the definition, the same for every state
         if(playout != null && !playout.isEmpty()) {
            continue;
         }

         ViewsheetSandbox embeddedBox = getInheritedLayoutBox(box);

         if(embeddedBox == null) {
            inherit = false;
            break;
         }

         inheritedBoxes.put(box, embeddedBox);
      }

      if(!inherit) {
         inheritedBoxes.clear();
      }

      inheritLayout = inherit;
   }

   /**
    * Get the sandbox of the embedded viewsheet whose print layout is used to export the
    * state, or <tt>null</tt> to export the canvas.
    * @param box the sandbox of the state being exported.
    */
   private ViewsheetSandbox getExportLayoutBox(ViewsheetSandbox box) {
      // prepareStates() found a state that draws the canvas
      if(Boolean.FALSE.equals(inheritLayout)) {
         return null;
      }

      // a caller that did not call prepareStates() exported a canvas state already; the
      // print layout reports would replace its page, so keep drawing the canvas
      if(canvasExported) {
         return null;
      }

      // reuse the decision of prepareStates(), so a state can't resolve differently now
      ViewsheetSandbox embeddedBox = inheritedBoxes.get(box);
      return embeddedBox != null ? embeddedBox : getInheritedLayoutBox(box);
   }

   /**
    * Get the sandbox of the embedded viewsheet whose non-empty print layout the exported
    * sheet inherits, or <tt>null</tt> if it inherits none.
    * @param box the sandbox of the sheet being exported.
    */
   private ViewsheetSandbox getInheritedLayoutBox(ViewsheetSandbox box) {
      ViewsheetSandbox embeddedBox = getInheritedLayoutSandbox(box, box.getViewsheet());
      Viewsheet embeddedVS = embeddedBox == null ? null : embeddedBox.getViewsheet();
      PrintLayout embeddedLayout = embeddedVS == null ?
         null : embeddedVS.getLayoutInfo().getPrintLayout();

      // the sandbox is not guaranteed to hold the same viewsheet instance the layout was
      // resolved from, so validate the layout that is actually going to be rendered
      return embeddedLayout != null && !embeddedLayout.isEmpty() ? embeddedBox : null;
   }

   /**
    * Export one single viewsheet to document.
    * @param box the viewsheet sandbox.
    * @param sheet the sheet name.
    * @param index the sheet index, Current View is 0, bookmark1 is 1, etc.
    */
   @Override
   public void export(ViewsheetSandbox box, String sheet, int index, XPortalHelper helper)
         throws Exception
   {
      Viewsheet viewsheet = box.getViewsheet();
      ViewsheetSandbox layoutBox = box;
      PrintLayout playout = viewsheet.getLayoutInfo().getPrintLayout();

      if(playout != null && playout.isEmpty()) {
         LOG.warn("Empty print layout ignored.");
         playout = null;
      }

      if(playout == null) {
         // the sheet being exported may be a thin wrapper around a reusable viewsheet that
         // carries the print layout; render that one instead of falling back to the canvas
         ViewsheetSandbox embeddedBox = getExportLayoutBox(box);

         if(embeddedBox != null) {
            layoutBox = embeddedBox;
            viewsheet = embeddedBox.getViewsheet();
            playout = viewsheet.getLayoutInfo().getPrintLayout();
            LOG.debug("Exporting with the print layout of embedded viewsheet {}.",
                      viewsheet.getName());
         }
      }

      if(playout != null) {
         // a failing component script is skipped while the print layout reads its data, as in
         // the canvas export (Bug #81796)
         try(ViewsheetSandbox.ExportScriptSkip skip = ViewsheetSandbox.skipScriptErrorsForExport()) {
            Consumer<Viewsheet> look = getExportLook(box);

            if(look != null) {
               exportLightPrintLayout(box, layoutBox, look);
            }
            else {
               exportPrintLayout(box, viewsheet, layoutBox, playout);
            }
         }
         finally {
            box.clearExportSkippedScript();
         }

         return;
      }

      canvasExported = true;
      super.export(box, sheet, index, helper);
   }

   /**
    * Exports the print layout from a light copy of the sheet, in a private view of its sandbox. The
    * as designed export below works on the sheet itself.
    */
   private void exportLightPrintLayout(ViewsheetSandbox box, ViewsheetSandbox layoutBox,
                                      Consumer<Viewsheet> look)
      throws Exception
   {
      synchronized(getExportLock()) {
         ViewsheetSandbox view = box.createExportView(look);
         ViewsheetSandbox layoutView = layoutBox == box ? view :
            view.getSandbox(layoutBox.getViewsheet().getAbsoluteName());
         Viewsheet viewsheet = layoutView.getViewsheet();

         try {
            exportPrintLayout(view, viewsheet, layoutView,
                              viewsheet.getLayoutInfo().getPrintLayout());
         }
         finally {
            view.clearExportSkippedScript();
         }
      }
   }

   private void exportPrintLayout(ViewsheetSandbox box, Viewsheet viewsheet,
                                  ViewsheetSandbox layoutBox, PrintLayout playout)
      throws Exception
   {
      try {
         executeViewDynamicValues(viewsheet, layoutBox);
      }
      catch(Exception ex) {
         // fail on a table that failed to load, as the canvas path does (#78518)
         TableLoadException.rethrow(ex);
         rethrowCardStop(ex);

         // say so on the document, as for a failed component script (#82120)
         if(ex instanceof ScriptException) {
            layoutBox.skipExportDynamicValueError(viewsheet.getName(), (ScriptException) ex);
         }

         LOG.error("Failed to execute dynamic values", ex);
      }

      viewsheet.updateCSSFormat("pdf", null, layoutBox);

      // the canvas path records a failed onLoad script in prepareSheet(), which this branch
      // never reaches. The script belongs to the sheet being exported, not to the embedded
      // sheet whose layout is rendered, so take the error from the outer sandbox. (#78219)
      box.prepareForExport();

      VsToReportConverter converter = createReportConverter(layoutBox);

      if(box.getExportScriptError() != null) {
         converter.setScriptErrorMessage(
            Catalog.getCatalog().getString("vs.export.onLoadScriptFailed"));
      }

      ReportSheet report = converter.generateReport();

      // Build a list of report sheets instead of generating a printlayout
      // pdf here so we can build a CompositeSheet later; see write()
      reportList.add(report);
   }

   /**
    * Get the sandbox of the embedded viewsheet whose print layout the exported sheet inherits.
    * Returns <tt>null</tt> when nothing is inherited or the embedded sandbox is unavailable, in
    * which case the caller falls back to the master layout.
    *
    * The owner is the absolute name of the embedded viewsheet, which may sit below a thin
    * intermediate wrapper. Every embedded sandbox is kept by the root sandbox under its absolute
    * name, so one lookup on the root sandbox returns the one that was reset for the export.
    * Looking it up level by level with relative names would create a duplicate sandbox, or with
    * colliding names return the intermediate wrapper's. (#78132)
    * @param box the sandbox of the sheet being exported.
    * @param viewsheet the sheet being exported.
    */
   private ViewsheetSandbox getInheritedLayoutSandbox(ViewsheetSandbox box, Viewsheet viewsheet) {
      String owner = PrintLayoutResolver.getInheritedOwner(viewsheet);

      if(owner == null) {
         return null;
      }

      ViewsheetSandbox embeddedBox = box.getSandbox(owner);

      if(embeddedBox == null) {
         LOG.warn("Ignoring the print layout of embedded viewsheet {}, its sandbox is " +
                     "not available.", owner);
      }

      return embeddedBox;
   }

   /**
    * The print-layout converter, reading each table's card inset through this exporter.
    */
   protected VsToReportConverter createReportConverter(ViewsheetSandbox box) {
      VsToReportConverter converter =
         new VsToReportConverter(box, libManagerProvider, cluster, fileSystemService, dataSpace);
      converter.setTableCardInsets(this::getTableCardInset);
      return converter;
   }

   /**
    * Write text with format.
    * @param assembly the specified VSAssembly.
    */
   @Override
   protected void writeCalendar(CalendarVSAssembly assembly) {
      if(isDateFieldText(assembly) ||
         assembly.getShowType() == CalendarVSAssemblyInfo.DROPDOWN_SHOW_TYPE)
      {
         writeCalendarTitle(assembly);
         return;
      }

      writePicture(assembly);
   }

   /**
    * Write the single calendar title cell.
    */
   private void writeCalendarTitle(CalendarVSAssembly assembly) {
      try {
         CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo)
            assembly.getVSAssemblyInfo();
         VSCompositeFormat format = getCalendarTitleFormat(info);
         String txt = info.rendersAsDateField() ? getDateFieldText(info) : info.getDisplayValue();
         Dimension size = info.getPixelSize();

         // calculate the area the String will cover
         Dimension pixsize = calculateSizeInPixel(info);
         Font styleFont = format.getFont() == null ?
            VSFontHelper.getDefaultFont() : format.getFont();
         FontMetrics fontMetrics = Common.getFontMetrics(styleFont);
         int totalLength = fontMetrics.stringWidth(txt) == 0 ?
            (int) pixsize.getWidth() : fontMetrics.stringWidth(txt);
         double height = Math.ceil((totalLength / pixsize.getWidth()) * AssetUtil.defh);
         height = Math.max(height, size.getHeight());
         pixsize = new Dimension((int) info.getPixelSize().getWidth(), (int) height);
         format.getUserDefinedFormat().setWrapping(true);
         Rectangle2D bounds =
            helper.createBounds(info.getViewsheet().getPixelPosition(info), pixsize);
         helper.drawTextBox(bounds, bounds, format, txt, true, info.getTitlePadding());
      }
      catch(Exception e) {
         LOG.error("Failed to write calendar title: " + assembly.getAbsoluteName(), e);
      }
   }

   @Override
   protected boolean supportChartSlices() {
      return false;
   }

   /**
    * Write slice chart.
    */
   @Override
   protected void writeSliceChart(ChartVSAssembly assembly, DataSet data,
                                  VGraphPair pair, boolean match, boolean imgOnly)
   {
      // match is true for a chart expanded for export, whose re-generated expanded
      // graph may be larger than the assembly (77224)
      VGraph graph = match ? pair.getRealSizeVGraph() : pair.getExpandedVGraph();
      // pdf do not need to slice chart
      writeChart(assembly, graph, data, imgOnly);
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
   @Override
   protected void writeChart(ChartVSAssembly originalAsm, ChartVSAssembly asm,
                             VGraph graph, DataSet data, BufferedImage img, boolean firstTime,
                             boolean imgOnly)
   {
      // do nothing, pdf paint image out directory
   }

   @Override
   protected void writeChart(ChartVSAssembly chartAsm, VGraph vgraph,
                             DataSet data, boolean imgOnly)
   {
      VSChart chart = new VSChart(viewsheet);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chartAsm.getVSAssemblyInfo();
      chart.setViewsheet(info.getViewsheet());
      chart.setTheme(theme);
      chart.setAssemblyInfo(info);
      Rectangle2D bounds = helper.getBounds(chartAsm.getVSAssemblyInfo());
      Graphics2D g2 = Common.getGraphics2D(helper.getPrinter().create());
      g2.setClip(bounds);

      // avoid huge pdf when number of points is large (46101).
      if(data.getRowCount() <= 10000) {
         writeChart(g2, chart, vgraph, bounds);
      }
      else {
         int w = (int) bounds.getWidth() * 4;
         int h = (int) bounds.getHeight() * 4;
         BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
         Graphics2D g3 = (Graphics2D) img.getGraphics();
         writeChart(g3, chart, vgraph, new Rectangle2D.Double(0, 0, w, h), 4);
         g3.dispose();
         g2.drawImage(img, (int) bounds.getX(), (int) bounds.getY(), (int) bounds.getWidth(),
                      (int) bounds.getHeight(), null);
      }

      g2.dispose();

      final int theight = getTitleHeight(info);
      final Insets2D border = getBorderOffset(info.getFormat());

      if(genLink) {
         Insets padding = info.getLayoutPadding();
         Rectangle2D bounds2 = new Rectangle2D.Double(
            bounds.getX() + padding.left + border.left,
            bounds.getY() + padding.top + border.top + theight,
            bounds.getWidth() - padding.left - padding.right - border.left - border.right,
            bounds.getHeight() - padding.top - padding.bottom - border.top - border.bottom - theight);
         processHyperlink(vgraph, data, info, bounds2);
      }
   }

   /**
    * Set the hyperlink into the helper.
    */
   @Override
   protected void setHyperlink(VGraph vgraph, Rectangle2D bounds, Hyperlink.Ref hyperlink,
                               Shape shape)
   {
      if(hyperlink == null || hyperlink.getLinkType() != Hyperlink.WEB_LINK) {
         return;
      }

      LinkArea area = new LinkArea(shape,
         GTool.getFlipYTransform(vgraph), bounds.getX(),
         bounds.getY(), getPageHeightPts());
      helper.setLinks(area, hyperlink);
   }

   @Override
   protected void writeEmptyPlotHyperlink(Hyperlink.Ref ref, VGraph vgraph,
                                          Rectangle2D chartBounds)
   {
      if(!genLink || ref == null || ref.getLinkType() != Hyperlink.WEB_LINK) {
         return;
      }

      float pH = getPageHeightPts();

      if(vgraph != null) {
         // map plot bounds to PDF page coords same as per-region chart links
         Rectangle2D plot = vgraph.getPlotBounds();
         LinkArea area = new LinkArea(plot, GTool.getFlipYTransform(vgraph),
                                      chartBounds.getX(), chartBounds.getY(), pH);
         helper.setLinks(area, ref);
      }
      else {
         // no VGraph (empty dataset), fall back to chart content area
         LinkArea area = new LinkArea(chartBounds, new AffineTransform(), 0, 0, pH);
         helper.setLinks(area, ref);
      }
   }

   /**
    * Write CheckBox VSAssembly.
    * @param assembly the specified VSAssembly.
    */
   @Override
   protected void writeCheckBox(CheckBoxVSAssembly assembly) {
      writeInputWithLabel(assembly);
   }

   /**
    * Write comboBox assembly.
    * @param assembly the specified ComboBoxVSAssembly.
    */
   @Override
   protected void writeComboBox(ComboBoxVSAssembly assembly) {
      writeInputWithLabel(assembly);
   }

   /**
    * Write cylinder assembly.
    * @param assembly the specified VSAssembly.
    */
   @Override
   protected void writeCylinder(CylinderVSAssembly assembly) {
      writePicture(assembly);
   }

   /**
    * Write gauge assembly.
    * @param assembly the specified VSAssembly.
    */
   @Override
   protected void writeGauge(GaugeVSAssembly assembly) {
      writePicture(assembly);
   }

   /**
    * Write image assembly.
    * @param assembly the ImageVSAssembly to be written.
    */
   @Override
   protected void writeImageAssembly(ImageVSAssembly assembly,
                                     XPortalHelper phelper)
   {
      ImageVSAssemblyInfo info =
         (ImageVSAssemblyInfo) assembly.getVSAssemblyInfo();
      Rectangle2D bounds = helper.getBounds(info);

      try {
         String path = info.getImage();

         if(info.getImage() == null) {
            helper.getPrinter().setClip(helper.getPrinter().getClip());
            return;
         }

         boolean isSVG = path.toLowerCase().endsWith(".svg");

         if(isSVG && (path.startsWith(ImageVSAssemblyInfo.UPLOADED_IMAGE) ||
                      path.startsWith(ImageVSAssemblyInfo.SKIN_IMAGE) ||
                      path.startsWith(ImageVSAssemblyInfo.SERVER_IMAGE)))
         {
            try {
               Viewsheet vs = getViewsheet();
               byte[] svg = null;

               if(path.startsWith(ImageVSAssemblyInfo.UPLOADED_IMAGE)) {
                  svg = vs.getUploadedImageBytes(
                     path.substring(ImageVSAssemblyInfo.UPLOADED_IMAGE.length()));
               }
               else if(path.startsWith(ImageVSAssemblyInfo.SKIN_IMAGE)) {
                  svg = vs.getUploadedImageBytes(
                     path.substring(ImageVSAssemblyInfo.SKIN_IMAGE.length()));
               }
               else if(path.startsWith(ImageVSAssemblyInfo.SERVER_IMAGE)) {
                  String name = path.substring(ImageVSAssemblyInfo.SERVER_IMAGE.length());
                  final String dir = SreeEnv.getProperty("html.image.directory");

                  if(!Tool.isEmptyString(dir)) {
                     final String imagePath = fileSystemService.getPath(dir, name).toString();

                     try(final InputStream stream = dataSpace.getInputStream(null, imagePath)) {
                        svg = new byte[stream.available()];
                        stream.read(svg);
                     }
                  }
               }

               if(svg != null) {
                  double x = bounds.getX();
                  double y = bounds.getY();
                  double width = bounds.getWidth();
                  double height = bounds.getHeight();

                  Graphics g = helper.getPrinter();
                  Document doc =
                     SVGSupport.getInstance().createSVGDocument(new ByteArrayInputStream(svg));
                  Graphics2D g2 = (Graphics2D) g.create();
                  Element root = doc.getDocumentElement();
                  String alphaStr = info.getImageAlpha();

                  if(alphaStr != null && !alphaStr.equals("100")) {
                     try {
                        float alpha = Integer.parseInt(alphaStr) / 100.0f;
                        root.setAttribute("fill-opacity", String.valueOf(alpha));
                        root.setAttribute("stroke-opacity", String.valueOf(alpha));
                     }
                     catch(NumberFormatException e) {
                        root.setAttribute("fill-opacity", "1.0");
                        root.setAttribute("stroke-opacity", "1.0");
                     }
                  }

                  MetaImage.printSVG(g2, x, y, width, height, doc);
                  g2.dispose();
               }
            }
            catch(Exception ex) {
               LOG.debug("Failed to create temp file: " + ex, ex);
            }
         }
         else {
            VSImage image = new VSImage(info.getViewsheet());
            image.setTheme(theme);
            image.setAssemblyInfo(info);
            Image rimg = VSUtil.getVSImage(info,
                                           assembly.getViewsheet(),
                                           image.getContentWidth(),
                                           image.getContentHeight(),
                                           image.getAssemblyInfo().getFormat(),
                                           phelper);
            image.setRawImage(rimg);
            BufferedImage img = (BufferedImage) image.getImage(true);
            helper.drawImage(img, bounds, info.getImageAlpha());
         }
      }
      catch(Exception ex) {
         LOG.error("Failed to write image: " + assembly.getAbsoluteName(), ex);
      }
   }

   /**
    * Write submit assembly.
    * @param assembly the specified VSAssembly.
    */
   @Override
   protected void writeSubmit(SubmitVSAssembly assembly) {
      // it is unnecessray to export submit assembly
      helper.getPrinter().setClip(helper.getPrinter().getClip());
   }

   /**
    * Write RadioButton VSAssembly.
    * @param assembly the specified VSAssembly.
    */
   @Override
   protected void writeRadioButton(RadioButtonVSAssembly assembly) {
      writeInputWithLabel(assembly);
   }

   /**
    * Write selection list assembly.
    * @param assembly the specified SelectionListVSAssembly.
    */
   @Override
   protected void writeSelectionList(SelectionListVSAssembly assembly) {
      PDFSelectionListHelper selectionListHelper = new PDFSelectionListHelper(helper);
      selectionListHelper.setExporter(this);
      selectionListHelper.write(assembly);
   }

   /**
    * Write selection list assembly.
    * @param assembly the specified SelectionListVSAssembly.
    */
   @Override
   protected void writeSelectionTree(SelectionTreeVSAssembly assembly) {
      PDFSelectionTreeHelper selectionTreeHelper = new PDFSelectionTreeHelper(helper);
      selectionTreeHelper.setExporter(this);
      selectionTreeHelper.write(assembly);
   }

   /**
    * Write slider assembly.
    * @param assembly the SliderVSAssembly.
    */
   @Override
   protected void writeSlider(SliderVSAssembly assembly) {
      writeInputWithLabel(assembly);
   }

   /**
    * Write SlidingScale assembly.
    * @param assembly the specified VSAssembly.
    */
   @Override
   protected void writeSlidingScale(SlidingScaleVSAssembly assembly) {
      writePicture(assembly);
   }

   /**
    * Write spinner assembly.
    * @param assembly the spinnerVSAssembly.
    */
   @Override
   protected void writeSpinner(SpinnerVSAssembly assembly) {
      writeInputWithLabel(assembly);
   }

   /**
    * Write table assembly.
    * @param assembly the specified TableVSAssembly.
    * @param lens the specified VSTableLens.
    */
   @Override
   protected void writeTable(TableVSAssembly assembly, VSTableLens lens) {
      PDFTableHelper thelper = new PDFTableHelper(helper, assembly.getViewsheet(), assembly);
      thelper.setExporter(this);
      thelper.write(assembly, lens);
      setMaxRows(thelper.getMaxRows());
   }

   /**
    * Write crosstab assembly.
    * @param assembly the specified CrosstabVSAssembly.
    * @param lens the specified VSTableLens.
    */
   @Override
   protected void writeCrosstab(CrosstabVSAssembly assembly, VSTableLens lens) {
      PDFCrosstabHelper thelper = new PDFCrosstabHelper(helper, assembly.getViewsheet(), assembly);
      thelper.setExporter(this);
      thelper.write(assembly, lens);
   }

   /**
    * Write calctable assembly.
    * @param assembly the specified CalcTableVSAssembly.
    */
   @Override
   protected void writeCalcTable(CalcTableVSAssembly assembly,
                                 VSTableLens lens)
   {
      PDFCrosstabHelper thelper = new PDFCrosstabHelper(helper, assembly.getViewsheet(), assembly);
      thelper.setExporter(this);
      thelper.write(assembly, lens);
   }

   /**
    * Write textinput with format.
    * @param assembly the specified VSAssembly.
    */
   @Override
   protected void writeTextInput(TextInputVSAssembly assembly) {
      VSAssemblyInfo info = assembly.getVSAssemblyInfo();
      Object value = ((TextInputVSAssemblyInfo) info).getText();
      String txt = value == null ? "" : Tool.getDataString(value, assembly.getDataType());
      txt = ((TextInputVSAssemblyInfo) info).getExportText(txt);

      if(!writeTextInputWithLabel(info, txt)) {
         writeText(assembly, txt);
      }
   }

   /**
    * Write text with format.
    * @param assembly the specified VSAssembly.
    */
   @Override
   protected void writeText(VSAssembly assembly, String txt) {
      VSAssemblyInfo info = assembly.getVSAssemblyInfo();

      if(info != null) {
         VSCompositeFormat fmt = info.getFormat();

         if(assembly instanceof TextVSAssembly && fmt != null && fmt.getPresenter() != null) {
            writePicture(assembly);
            return;
         }

         boolean shadow = false;

         if(assembly instanceof TextVSAssembly) {
            shadow = ((TextVSAssemblyInfo) info).isShadow();
         }

         Rectangle2D bounds = helper.getBounds(info);
         helper.drawTextBox(bounds, bounds, getTextFormat(info), txt, null, info.getPadding(), shadow);
      }
   }

   /**
    * Write text with format.
    * @param text the specified text.
    * @param pos the specified position.
    * @param size the specified text size.
    * @param format the specified text format.
    */
   @Override
   protected void writeText(String text, Point pos, Dimension size,
                            VSCompositeFormat format) {
      Rectangle2D bounds = helper.getBounds(pos, size);
      helper.drawTextBox(bounds, format, text);
   }

   /**
    * Write thermometer assembly.
    * @param assembly the specified VSAssembly.
    */
   @Override
   protected void writeThermometer(ThermometerVSAssembly assembly) {
      writePicture(assembly);
   }

   /**
    * Expand the table data assembly to show data without scrolling.
    * @param table the specified table.
    * @param exprow true to expand row, false to expand column.
    */
   @Override
   protected void expandTable(TableDataVSAssembly obj, VSTableLens table, boolean exprow) {
      if(table == null) {
         return;
      }

      if(!exprow) {
         super.expandTable(obj, table, exprow);
         return;
      }

      table.moreRows(Integer.MAX_VALUE);

      int n = getExpandTableHeight(obj, table);
      // @by stephenwebster, For bug1409232608443, comment out setting a minimum of 500
      // This appears to be an artificial value to prevent the table from being too
      // large.  Added logic to the PDFCoordinateHelper createPage method to
      // restrict the size of the PDF according to the PDF specification.
      // n = Math.min(n, 500);
      Dimension size = (Dimension) obj.getPixelSize().clone();
      int more = Math.max(0, n - size.height);
      Dimension nsize = new Dimension(size.width, Math.max(size.height, n));
      obj.setPixelSize(nsize);
      insertRowCol(obj, size, more, 0);
   }

   /**
    * Write a range slider.
    */
   @Override
   protected void writeTimeSlider(TimeSliderVSAssembly assembly) {
      TimeSliderVSAssemblyInfo info =
         (TimeSliderVSAssemblyInfo) assembly.getVSAssemblyInfo();

      if(info == null) {
         return;
      }

      if(assembly.getContainer() instanceof CurrentSelectionVSAssembly) {
         FormatInfo finfo = info.getFormatInfo();
         VSCompositeFormat format = new VSCompositeFormat();

         if(finfo != null) {
            format = finfo.getFormat(
               new TableDataPath(-1, TableDataPath.TITLE), false);
         }

         format.getUserDefinedFormat().setBackground(
            ExportUtil.getBackGroundColor(format, info.getFormat()));
         Rectangle2D bounds = helper.getBounds(assembly, CoordinateHelper.TITLE);

         if(bounds == null) {
            return;
         }

         if(info.isTitleVisible()) {
            CurrentSelectionVSAssemblyInfo cinfo = (CurrentSelectionVSAssemblyInfo)
               assembly.getContainer().getInfo();
            helper.drawTextBox(bounds, bounds, format,
               ExportUtil.getTextInTitleCell(Tool.localize(info.getTitle()),
                  assembly.getDisplayValue(true, true), (int) bounds.getWidth(),
                                             format.getFont(), cinfo.getTitleRatio()), true,
                                             info.getTitlePadding());
         }

         if(assembly.getPixelSize().height > info.getTitleHeight()) {
            double h = 0;

            if(!info.isTitleVisible()) {
               h = helper.getBounds(assembly, CoordinateHelper.TITLE).getHeight();
            }

            Rectangle2D abounds = helper.getBounds(assembly, CoordinateHelper.ALL);
            bounds = helper.getBounds(assembly, CoordinateHelper.DATA);
            bounds = new Rectangle2D.Double(
               bounds.getX(), bounds.getY() - h, bounds.getWidth(),
               (CoordinateHelper.getAssemblySize(assembly, null).height - info.getTitleHeight()) *
               helper.getScale());

            if(bounds.getY() + bounds.getHeight() > abounds.getY() + abounds.getHeight()) {
               return;
            }

            helper.drawImage(getImage(assembly), bounds);
         }
      }
      else {
         writePicture(assembly);
      }
   }

   /**
    * Write VSTab assembly.
    * @param assembly the VSTabAssembly.
    */
   @Override
   protected void writeVSTab(TabVSAssembly assembly) {
      writePicture(assembly);
   }

   @Override
   protected void writeAdditionalTipMessage() {
      PDFPrinter printer = this.helper.getPrinter();

      if(printer.isOutOfMaxPageSize()) {
         double y = printer.getPageSize().height * PDFPrinter.RESOLUTION - 30;
         double width = printer.getPageSize().width * PDFPrinter.RESOLUTION;
         Rectangle2D bounds = new Rectangle2D.Double(0, y, width, 30);
         VSCompositeFormat format = new VSCompositeFormat();
         format.getUserDefinedFormat().setForeground(Color.RED);
         Font font0 = printer.getFont();
         printer.setFont(VSFontHelper.getDefaultFont());
         // name the axis that actually overflowed; the long-standing message only
         // speaks of height, which is wrong for a viewsheet that is too wide (#76780)
         String key = helper.isOutOfMaxPageWidth()
            ? "vs.export.pdftable.outOfWidth" : "vs.export.pdftable.outOfLength";
         helper.drawTextBox(bounds, format, Catalog.getCatalog().getString(key));
         printer.setFont(font0);
      }
   }

   /**
    * implements the AbstractVSExporter to writeText warning.
    * @param assemblies the Assembly array.
    * @param warning the String of warning.
    * @param format the VSCompositeFormat.
    */
   @Override
   protected void writeWarningText(Assembly[] assemblies, String warning,
                                   VSCompositeFormat format) {
      Point textPos = new Point(0, 0);

      for(Assembly value : assemblies) {
         VSAssembly assembly = (VSAssembly) value;
         prepareAssembly(assembly, true);
         Rectangle2D bounds = helper.getBounds(assembly.getVSAssemblyInfo());
         textPos.x = Math.max((int) (bounds.getX() + bounds.getWidth()),
                              textPos.x);
         textPos.y = Math.max((int) (bounds.getY() + bounds.getHeight()),
                              textPos.y);
      }

      Dimension size = new Dimension(270, 20);
      textPos.x -= Math.min(size.width, textPos.x);

      Font styleFont = format == null || format.getFont() == null ?
         VSFontHelper.getDefaultFont() : format.getFont();
      FontMetrics fontMetrics = Common.getFontMetrics(styleFont);

      textPos.y += Math.max(size.height, fontMetrics.getHeight());
      Rectangle2D bounds = new Rectangle2D.Double(textPos.x, textPos.y,
                                                  size.width, size.height);

      if(warning != null && !warning.equals("")) {
         Font font0 = helper.getPrinter().getFont();
         helper.getPrinter().setFont(VSFontHelper.getDefaultFont());
         helper.drawTextBox(bounds, format, warning);
         helper.getPrinter().setFont(font0);
      }
   }

   /**
    * Write shape assembly.
    * @param assembly the specified ShapeVSAssembly.
    */
   @Override
   protected void writeShape(ShapeVSAssembly assembly) {
      writePicture(assembly);
   }

   @Override
   protected void drawRichTitle(RichTitleAssemblyInfo info, TextVSAssembly box,
                                ResolvedRichTitle rich, Insets insets, String alt)
   {
      drawTitle(new RichTitlePainter(rich, alt, new PDFTitlePen()), box, insets, alt);
   }

   @Override
   protected void drawFootnote(ChartVSAssemblyInfo info, TextVSAssembly box,
                               ResolvedFootnote footnote, String alt)
   {
      drawTitle(new RichTitleFootnotePainter(footnote, alt, new PDFTitlePen()), box,
                new Insets(0, 0, 0, 0), alt);
   }

   @Override
   protected boolean drawsCards() {
      return true;
   }

   // a frame with pieces says nothing, so it is an artifact
   @Override
   protected void drawCard(KpiCardDrawing card) {
      drawTitle(card.frame(), card.box(), new Insets(0, 0, 0, 0), card.frameAlt());
      drawCardTitle(card);
   }

   /**
    * Draw a title over its box as text and shapes. A tagged PDF makes a title with alternative
    * text a figure, any other title an artifact.
    */
   private void drawTitle(Painter painter, TextVSAssembly box, Insets insets, String alt) {
      PDFPrinter printer = helper.getPrinter();
      Rectangle2D bounds = getTitleImageBounds(getHelper(), box, insets);
      boolean figure = printer.isAccessible() && alt != null;
      // a table's title stays in its rounded card, and leaves the printer's clip alone
      Shape card = helper.getRoundCornerClip();
      Shape clip = card != null ? null : printer.getClip();

      if(card == null) {
         printer.setClip(bounds);
      }

      if(figure) {
         printer.startFigure(alt);
      }
      else {
         printer.startArtifact();
      }

      Graphics2D g = (Graphics2D) printer.create();

      try {
         if(card != null) {
            g.clip(card);
            g.clip(bounds);
         }

         // an earlier translucent composite must not fade the title
         g.setComposite(AlphaComposite.SrcOver);
         // the bounds may be fractional
         g.translate(bounds.getX(), bounds.getY());
         painter.paint(g, 0, 0, (int) Math.round(bounds.getWidth()),
                       (int) Math.round(bounds.getHeight()));
      }
      finally {
         g.dispose();

         if(figure) {
            printer.endFigure();
         }
         else {
            printer.endArtifact();
         }

         if(card == null) {
            printer.setClip(clip);
         }
      }
   }

   private void writeHyperlink(Hyperlink.Ref link, Object linkBounds,
                               double pgH, int page)
   {
      String hlink = Util.createURL(link);
      hlink = ExcelVSUtil.fixLink(hlink, link.getLinkType());

      int linkid = 0;
      String linkobj = null;

      if(link.getLinkType() == Hyperlink.WEB_LINK) {
         if(linkBounds instanceof Rectangle2D) {
            Rectangle2D bounds = (Rectangle2D) linkBounds;
            double llx = (bounds).getX();
            double lly = pgH - bounds.getY() - bounds.getHeight();
            double urx = llx + bounds.getWidth();
            double ury = lly + bounds.getHeight();
            linkobj = "<<\n/A << /S /URI /URI (" + hlink +
            ")>>\n/Type /Annot\n/Subtype /Link\n/Rect [ " + llx + " " + lly +
            " " + urx + " " + ury + " ]\n/Border [ 0 0 0 ]\n/H /I\n>>";
         }
         else if(linkBounds instanceof LinkArea) {
            LinkArea area = (LinkArea) linkBounds;
            linkobj = "<<\n/A << /S /URI /URI (" + hlink +
               ")>>\n/Type /Annot\n/Subtype /Link\n" + area.getRectArray() +
               // this adds a lot of text but doesn't seem to do anything since the
               // hit area is defined by /Rect instead of /QuadPoints. there is also
               // no reference of using QuadPoints in /Annot Link type.
               //"\n" + area.getQuadPointsArray() +
               "\n/Border [ 0 0 0 ]\n/H /I\n>>";
         }

         linkid = helper.getPrinter().getNextObjectID();
      }

      if(linkobj != null) {
         helper.getPrinter().addAnnotation(linkid, page);
         helper.getPrinter().addObject(linkid, linkobj);
      }
   }

   @Override
   protected void prepareAssembly(VSAssembly assembly) {
      prepareAssembly(assembly, false);
   }

   /**
    * This method is called before writing the specified assembly.
    */
   protected void prepareAssembly(VSAssembly assembly, boolean warning) {
      super.prepareAssembly(assembly);

      helper.setViewsheet(assembly.getViewsheet());
      VSAssemblyInfo info = assembly.getVSAssemblyInfo();
      Rectangle2D bounds = helper.getBounds(info);

      if(!warning && genLink) {
         try {
            Hyperlink.Ref ref = info.getHyperlinkRef();

            if(ref != null) {
               helper.setLinks(bounds, ref);
            }
         }
         catch(Exception ex) {
            LOG.error("Failed to prepare assembly: " + assembly.getAbsoluteName(), ex);
         }
      }
   }

   @Override
   protected CoordinateHelper getHelper() {
      return helper;
   }

   @Override
   protected void writePicture(VSAssembly assembly) {
      VSAssemblyInfo info = assembly.getVSAssemblyInfo();

      if(info != null) {
         // a shape's shadow can fall outside the assembly's own bounds; a
         // no-op for everything else
         Rectangle2D bounds = ShapeShadowUtil.expandForShadow(
            helper.getBounds(info), info, helper.getScale());
         helper.drawImage(getImage(assembly), bounds);
      }
   }

   /**
    * Write VSGroupContainer assembly.
    * @param assembly the VSGroupContainerAssembly.
    */
   @Override
   protected void writeGroupContainer(GroupContainerVSAssembly assembly,
                                      XPortalHelper phelper) {
      GroupContainerVSAssemblyInfo info =
         (GroupContainerVSAssemblyInfo) assembly.getVSAssemblyInfo();
      Rectangle2D bounds = helper.getBounds(info);

      try {
         String path = info.getBackgroundImage();

         if(path == null) {
            writePicture(assembly);
            return;
         }

         VSGroupContainer container = new VSGroupContainer(info.getViewsheet());
         container.setTheme(theme);
         container.setAssemblyInfo(info);
         Image rimg = VSUtil.getVSImage(null, path, assembly.getViewsheet(),
                                        container.getContentWidth(),
                                        container.getContentHeight(),
                                        container.getAssemblyInfo().getFormat(),
                                        phelper);
         container.setRawImage(rimg);

         if(info.isTile()) {
            int iw = rimg.getWidth(null);
            int ih = rimg.getHeight(null);

            for(int y = 0; y < bounds.getHeight(); y += ih) {
               for(int x = 0; x < bounds.getWidth(); x += iw) {
                  helper.drawImage(rimg, new Rectangle2D.Double(bounds.getX() + x,
                     bounds.getY() + y, iw, ih));
               }
            }
         }
         else {
            helper.drawImage(container.getImage(true), bounds);
         }
      }
      catch(Exception ex) {
         LOG.error("Failed to write group container: " +
            assembly.getAbsoluteName(), ex);
      }
   }

   /**
    * Write annotation assembly.
    * @param assembly the specified AnnotationVSAssembly.
    */
   @Override
   protected void writeAnnotation(AnnotationVSAssembly assembly) {
      super.writeAnnotation(assembly);

      AnnotationVSAssemblyInfo info =
         (AnnotationVSAssemblyInfo) assembly.getVSAssemblyInfo();
      Assembly base = AnnotationVSUtil.getBaseAssembly(viewsheet, info.getAbsoluteName());

      if(isMatchLayout() && ExportUtil.annotationIsOuterTable(base, info, helper)) {
         return;
      }

      // Bug #74471, skip DATA-type annotations on cells truncated by table.output.maxcol/maxrow
      if(info.getType() == AnnotationVSAssemblyInfo.DATA && base instanceof TableDataVSAssembly) {
         if(info.getCol() >= VSTableLens.getConfiguredMaxCols()) {
            return;
         }

         try {
            VSTableLens baseLens = box.getVSTableLens(base.getAbsoluteName(), false);

            if(baseLens != null && info.getRow() >= baseLens.getRowCount()) {
               return;
            }
         }
         catch(Exception e) {
            LOG.debug("Failed to get table lens for annotation row check on '{}'",
                      base.getAbsoluteName(), e);
         }
      }

      writeAnnotation0(info);
   }

   /**
    * Write annotation assembly.
    * @param ainfo the specified AnnotationVSAssemblyInfo.
    */
   public void writeAnnotation0(VSAssemblyInfo ainfo) {
      if(!(ainfo instanceof AnnotationVSAssemblyInfo)) {
         return;
      }

      AnnotationVSAssemblyInfo info = (AnnotationVSAssemblyInfo) ainfo;
      String line = info.getLine();

      if(line != null) {
         AnnotationLineVSAssembly lineAss =
            (AnnotationLineVSAssembly) viewsheet.getAssembly(line);

         if(lineAss != null && "show".equals(((VSAssemblyInfo)
            lineAss.getInfo()).getVisibleValue()))
         {
            writeShape(lineAss);
         }
      }

      String rectangle = info.getRectangle();

      if(rectangle != null) {
         AnnotationRectangleVSAssembly recAss =
            (AnnotationRectangleVSAssembly) viewsheet.getAssembly(rectangle);

         if(recAss != null) {
            writeShape(recAss);

            AnnotationRectangleVSAssemblyInfo recInfo =
               (AnnotationRectangleVSAssemblyInfo) recAss.getVSAssemblyInfo();

            if(recInfo != null) {
               Rectangle2D bounds = helper.getBounds(recInfo);
               VSCompositeFormat format = getTextFormat(recInfo);

               //surround content in html tags so that swing will render it
               String content =
                  AnnotationVSUtil.getAnnotationHTMLContent(viewsheet, recInfo, bounds);
               content = "<html>" + content + "</html>";
               boolean containsCJK = false;

               for(int i = 0; i < content.length(); i++) {
                  char c = content.charAt(i);

                  if(Common.isInCJKCharacters(c)) {
                     containsCJK = true;
                     break;
                  }
               }

               int textAlign = AnnotationVSUtil.getAnnotationTextAlignment(recInfo.getContent());

               // if contains CJK Characters, use "SimSun" font as the default
               // font
               if(containsCJK) {
                  Font f = new Font("SimSun", Font.PLAIN, 11);
                  format.getUserDefinedFormat().setFont(f);
               }

               format.getUserDefinedFormat().setWrapping(true);
               bounds = new Rectangle2D.Double(bounds.getX() + 2,
                  bounds.getY() + 2, bounds.getWidth() - 4,
                  bounds.getHeight() - 4);

               Rectangle rect = bounds.getBounds();
               JLabel jLabel = new JLabel();
               jLabel.setBounds(rect);
               jLabel.setHorizontalAlignment(ExportUtil.getHorizontalAlignment(textAlign));
               jLabel.setVerticalAlignment(ExportUtil.getVerticalAlignment(format.getAlignment()));

               //set text last as setting format after text might cause html not to render
               jLabel.setText(content);

               //translate graphics object because you can only paint at the origin
               Graphics gfx = helper.getPrinter().create((int) rect.getX(), (int) rect.getY(),
                                                         (int) rect.getWidth(),
                                                         (int) rect.getHeight());
               jLabel.paint(gfx);
               gfx.dispose();
            }
         }
      }
   }

   /**
    * Specify the size and cell size of sheet.
    * @param vsheet the Viewsheet to be exported.
    * @param sheet the specified sheet name.
    * @param box the specified viewsheet sandbox.
    */
   @Override
   public void prepareSheet(Viewsheet vsheet, String sheet,
                            ViewsheetSandbox box) throws Exception
   {
      super.prepareSheet(vsheet, sheet, box);
      Dimension size = adjustSizeForInputLabels(
         viewsheet, viewsheet.getPreferredSize(false, true));
      // grow the page before it is created/filled so a shape shadow at the edge fits
      size = adjustSizeForShapeShadows(viewsheet, size, true);

      helper.setViewsheet(vsheet);
      helper.createPage(size);

      // PDFPrinter.setClip() starts a page, so it must come after createPage() sets the
      // dashboard-sized page. Calling it before leaves an extra blank default-size page. (#81058)
      if(isAllHidden(viewsheet, box)) {
         helper.getPrinter().
            setClip(new Rectangle(0, 0, size.width, size.height));
      }

      final TableDataPath dataPath = new TableDataPath(-1, TableDataPath.OBJECT);
      final VSCompositeFormat format = viewsheet.getFormatInfo().getFormat(dataPath);

      if(format != null) {
         final Color background = format.getBackground();
         final PDFPrinter printer = helper.getPrinter();

         if(printer != null && (background != null || printer.getBackground() == null)) {
            final Color originalColor = printer.getColor();
            printer.setColor(background != null ? background : Color.WHITE);
            printer.fillRect(0, 0, size.width, size.height);
            printer.setColor(originalColor);
         }
      }
   }

   /**
    * Check if all the assemblies are hidden.
    */
   private boolean isAllHidden(Viewsheet viewsheet, ViewsheetSandbox box) {
      Assembly[] assemblies = viewsheet.getAssemblies();

      for(Assembly assembly : assemblies) {
         if(!assembly.isVisible()) {
            continue;
         }

         if(assembly instanceof ChartVSAssembly) {
            try {
               String name = assembly.getAbsoluteName();
               VGraphPair pair = box.getVGraphPair(name);
               DataSet data = pair.getData();

               if(data != null && data.getRowCount() != 0 &&
                  data.getColCount() != 0) {
                  return false;
               }
            }
            catch(Exception ex) {
               LOG.debug("Failed to determine if chart is hidden: {}",
                         assembly.getAbsoluteName(), ex);
            }
         }
         else {
            return false;
         }
      }

      return true;
   }

   /**
    * Write given VSCurrentSelection to worksheet.
    * @param assembly the specified VSCurrentSelection.
    */
   @Override
   protected void writeCurrentSelection(CurrentSelectionVSAssembly assembly) {
      new PDFCurrentSelectionHelper(helper).write(assembly);
   }

   /**
    * Write the in-mem document (workbook or show) to OutputStream.
    */
   @Override
   public void write() throws IOException {
      if(!reportList.isEmpty()) {
         if(canvasExported) {
            LOG.warn("The PDF export mixes print layout and canvas states, the canvas " +
                        "pages are dropped. Export the states in separate files.");
         }

         // Generate closes the output stream so we need to build a CompositeSheet
         // from the currentview, bookmarks, etc, then call generate only once
         generator.setPrintLayoutMode(true);
         generator.setPrintOnOpen(isPrintOnOpen());
         ReportSheet[] reportSheets = reportList.toArray(new ReportSheet[0]);
         CompositeSheet compositeSheet = new CompositeSheet(reportSheets, libManagerProvider, cluster);
         generator.generate(compositeSheet);
         return;
      }

      LicenseManager licenseManager = LicenseManager.getInstance();

      if(licenseManager.isElasticLicense() && licenseManager.getElasticRemainingHours() == 0) {
         Size pageSize = helper.getPrinter().getPageSize();
         Dimension pageDimension = new Dimension((int) pageSize.width * 72,
            (int) pageSize.height * 72);
         Util.drawWatermark(helper.getPrinter(), pageDimension);
      }

      helper.write();
      float pageH = getPageHeightPts();

      if(genLink) {
         for(int i = 0; i <= helper.getPage(); i++) {
            LinkedHashMap<Object, Hyperlink.Ref> links = helper.getLinks(i);

            if(links != null) {
               for(Object bound : links.keySet()) {
                  Hyperlink.Ref hlink = links.get(bound);

                  if(hlink.getLinkType() == Hyperlink.WEB_LINK) {
                     writeHyperlink(hlink, bound, pageH, i);
                  }
               }
            }
         }
      }

      helper.getPrinter().close();
   }

   /**
    * Sets whether the print dialog should be displayed when the generated PDF
    * is opened.
    *
    * @param printOnOpen <tt>true</tt> to print when opened.
    */
   public void setPrintOnOpen(boolean printOnOpen) {
      helper.setPrintOnOpen(printOnOpen);
   }

   /**
    * Determines if the print dialog should be displayed when the generated PDF
    * is opened.
    *
    * @return <tt>true</tt> to print when opened.
    */
   public boolean isPrintOnOpen() {
      return helper.isPrintOnOpen();
   }

   @Override
   protected void writeChartBackgroundShape(ChartVSAssembly chart, ChartVSAssemblyInfo info,
                                            Point pos, Dimension size)
   {
      // no-op
   }

   /**
    * Determines whether current cell background will overlay object background.
    * @param fmt the specify cell format.
    * @param parentFmt parent assembly format.
    */
   static boolean isBackgroundNeed(VSCompositeFormat fmt,
                                   VSCompositeFormat parentFmt)
   {
      if(fmt == null || parentFmt == null) {
         return false;
      }

      return !Tool.equals(fmt.getBackground(), parentFmt.getBackground());
   }

   private final LibManagerProvider libManagerProvider;
   private final Cluster cluster;
   private final FileSystemService fileSystemService;
   private final DataSpace dataSpace;
   // page height in PDF points (1 inch = 72 points)
   private float getPageHeightPts() {
      return helper.getPrinter().getPageSize().height * 72;
   }

   private PDFCoordinateHelper helper;
   private PDF3Generator generator;
   private boolean genLink;
   private ArrayList<ReportSheet> reportList = new ArrayList<>();
   // the decision of prepareStates(), null if it was not called (#78131)
   private Boolean inheritLayout;
   // the state sandbox -> the embedded sandbox whose print layout it inherits
   private final Map<ViewsheetSandbox, ViewsheetSandbox> inheritedBoxes = new IdentityHashMap<>();
   // true once a state was drawn on the canvas
   private boolean canvasExported;

   private static final Logger LOG =
      LoggerFactory.getLogger(PDFVSExporter.class);
}
