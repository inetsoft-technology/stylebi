/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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

package inetsoft.web.viewsheet.controller;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.cluster.*;
import inetsoft.report.Size;
import inetsoft.report.composition.*;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.internal.Bounds;
import inetsoft.report.internal.Common;
import inetsoft.report.internal.table.PresenterRef;
import inetsoft.report.painter.CCWRotatePresenter;
import inetsoft.report.painter.PresenterPainter;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.uql.viewsheet.vslayout.*;
import inetsoft.util.ObjectWrapper;
import inetsoft.util.cachefs.BinaryTransfer;
import inetsoft.web.composer.vs.controller.VSLayoutService;
import inetsoft.web.service.BinaryTransferService;
import org.apache.commons.io.output.DeferredFileOutputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.security.Principal;
import java.util.Optional;

@Service
@ClusterProxy
public class PresenterService {

   public PresenterService(ViewsheetService viewsheetService,
                           VSLayoutService vsLayoutService,
                           BinaryTransferService binaryTransferService)
   {
      this.viewsheetService = viewsheetService;
      this.vsLayoutService = vsLayoutService;
      this.binaryTransferService = binaryTransferService;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public BinaryTransfer getPresenterImage(@ClusterProxyKey String runtimeId, String assembly, int row, int column, int width,
                                           int height, int scale, Principal principal)
      throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();
      Viewsheet vs = rvs.getViewsheet();

      PresenterRef.CONVERTER.set(VSUtil.getPreConverter(vs));
      BufferedImage image;
      VSTableLens lens = null;

      if(box.isPresent()) {
         box.get().lockWrite();

         try {
            lens = box.get().getVSTableLens(assembly, false);
         }
         finally {
            box.get().unlockWrite();
         }
      }

      if(lens != null) {
         Object obj;

         // @by stephenwebster, For Bug #16195
         // Due to the nature of table painting on Flex, a background request
         // for an image (presenter) may request for a row/col outside the
         // bounds of the table (due to selection on VS).  The end result is
         // a unimportant message on the client side.
         try {
            obj = lens.getObject(row, column);
         }
         catch(Exception e) {
            LOG.debug("The object at ["+row+","+column+"] could not be loaded.", e);
            return null;
         }

         if(obj instanceof ObjectWrapper) {
            obj = ((ObjectWrapper) obj).unwrap();
         }

         int alpha = lens.getAlpha(row, column);

         if(alpha < 0) {
            alpha = lens.getTable().getAlpha(row, column);
         }

         // A modern table paints the cell's own background under the image, so the image is not
         // filled with it and the presenter is painted opaque (see presenterFill and
         // presenterPaintBackground)
         Assembly tableAssembly = vs.getAssembly(assembly);
         VSAssemblyInfo tableInfo = tableAssembly instanceof VSAssembly ?
            ((VSAssembly) tableAssembly).getVSAssemblyInfo() : null;
         boolean modern = tableInfo != null && VizContext.of(tableInfo).modern;

         image = paintTableCell(obj, lens.getBackground(row, column), lens.getFont(row, column),
                                lens.getForeground(row, column), lens.getAlignment(row, column),
                                alpha, width, height, scale, modern);
      }
      else {
         image = paintTableCell(null, null, null, null, 0, 100, width, height, scale);
      }

      String key = "/" + PresenterService.class.getName() + "_" + runtimeId + "_" + assembly + "_" + row + "_" + column;
      BinaryTransfer data = binaryTransferService.createBinaryTransfer(key);
      DeferredFileOutputStream out = binaryTransferService.createOutputStream(data);

      ImageIO.write(image, "png", out);  // "jpeg" is also fine
      binaryTransferService.closeOutputStream(data, out);
      return data;
   }

   /**
    * The alpha a presenter is painted with. A modern table's cell takes its alpha from the
    * translucent card tint of its background, which the background fill already carries, so the
    * presenter itself is painted opaque. A classic table keeps the alpha as it is.
    */
   static int presenterAlpha(int alpha, Color background, boolean modern) {
      // the alpha getAlpha derives from the background color's own alpha, not one the author set
      if(modern && alpha != 100 && background != null &&
         alpha == (int) ((background.getAlpha() / 255.0) * 100))
      {
         return 100;
      }

      return alpha;
   }

   /**
    * The color a presenter's image is filled with before the presenter paints, or null for no
    * fill. A modern table's cell already paints its own background, so the image is left clear
    * and does not double it. A classic table fills the image with the cell's background, or
    * with a clear color when it has none, as it always did.
    */
   static Color presenterFill(Color background, boolean modern) {
      if(modern) {
         return null;
      }

      return background != null ? background : new Color(255, 255, 255, 0);
   }

   /**
    * The background Common.paint is given for a presenter's image. It fills the area it paints in
    * with that color before the presenter draws, so a modern table, whose cell already paints its
    * own background, passes a clear one. A classic table passes the cell's background, as it
    * always did.
    */
   static Color presenterPaintBackground(Color background, boolean modern) {
      return modern ? new Color(255, 255, 255, 0) : background;
   }

   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public BinaryTransfer getPresenterImage(@ClusterProxyKey String runtimeId, String assembly,
                                 int width, int height, boolean layout, int layoutRegion,
                                 int scale, Principal principal) throws Exception
   {
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(runtimeId, principal);
      Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();
      Viewsheet vs = rvs.getViewsheet();
      TextVSAssembly text;

      if(layout) {
         PrintLayout printLayout = vs.getLayoutInfo().getPrintLayout();
         VSAssemblyLayout layoutAssembly =
            vsLayoutService.findAssemblyLayout(printLayout, assembly, layoutRegion)
               .orElse(null);

         if(!(layoutAssembly instanceof VSEditableAssemblyLayout)) {
            return null;
         }

         text = new TextVSAssembly(vs, layoutAssembly.getName());
         text.setVSAssemblyInfo(((VSEditableAssemblyLayout) layoutAssembly).getInfo());
      }
      else {
         text = (TextVSAssembly) vs.getAssembly(assembly);
      }


      if(box.isEmpty()) {
         return null;
      }

      PresenterRef.CONVERTER.set(VSUtil.getPreConverter(vs));
      PresenterPainter painter = VSUtil.createPainter(text);

      if(painter == null) {
         return null;
      }

      BufferedImage image = paintTextPresenter(
         painter, text.getVSAssemblyInfo().getFormat(), width, height, scale);

      String key = "/" + PresenterService.class.getName() + "_" + runtimeId + "_" + assembly + "_" + layoutRegion;
      BinaryTransfer data = binaryTransferService.createBinaryTransfer(key);
      DeferredFileOutputStream out = binaryTransferService.createOutputStream(data);

      ImageIO.write(image, "png", out);  // "jpeg" is also fine
      binaryTransferService.closeOutputStream(data, out);
      return data;
   }

   /**
    * Paint a table cell image or presenter into an image of (width * scale) x (height * scale)
    * pixels. The painting itself is done in logical (width x height) units, so the layout is the
    * same at every scale and only the resolution changes. An object that is neither an image nor
    * a presenter gives a blank image.
    *
    * @param scale the device pixels per CSS pixel of the client, limited to
    *              [1, MAX_PRESENTER_SCALE].
    */
   static BufferedImage paintTableCell(Object obj, Color bg, Font font, Color fg, int alignment,
                                       int alpha, int width, int height, int scale)
   {
      return paintTableCell(obj, bg, font, fg, alignment, alpha, width, height, scale, false);
   }

   /**
    * Same as {@link #paintTableCell(Object, Color, Font, Color, int, int, int, int, int)}, for a
    * cell of a modern or a classic table.
    *
    * @param modern true if the cell is in a modern table, whose cell already paints its own
    *               background: the image is then left clear and the presenter painted opaque
    *               (see {@link #presenterFill}, {@link #presenterPaintBackground} and
    *               {@link #presenterAlpha}).
    */
   static BufferedImage paintTableCell(Object obj, Color bg, Font font, Color fg, int alignment,
                                       int alpha, int width, int height, int scale,
                                       boolean modern)
   {
      int s = limitScale(scale, width, height);
      BufferedImage image = new BufferedImage(
         width * s, height * s, BufferedImage.TYPE_INT_ARGB);

      if(!(obj instanceof Image) && !(obj instanceof PresenterPainter)) {
         return image;
      }

      Graphics2D g = (Graphics2D) image.getGraphics();

      if(s > 1) {
         g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                            RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
         g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS,
                            RenderingHints.VALUE_FRACTIONALMETRICS_ON);
         g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                            RenderingHints.VALUE_INTERPOLATION_BICUBIC);
         g.scale(s, s);
      }

      if(obj instanceof Image) {
         g.drawImage((Image) obj, 0, 0, null);
         g.dispose();
         return image;
      }

      PresenterPainter ptr = (PresenterPainter) obj;
      Color cellBackground = bg;
      Color fill = presenterFill(cellBackground, modern);
      bg = presenterPaintBackground(bg != null ? bg : new Color(255, 255, 255, 0), modern);
      g.setFont(font);

      if(fill != null) {
         g.setColor(fill);
         g.fillRect(0, 0, width, height);
      }

      fg = fg == null ? Color.black : fg;
      g.setColor(fg);

      if(font != null) {
         g.setFont(font);
         ptr.getPresenter().setFont(font);
      }

      // @by stephenwebster, For bug1426021152663.
      // Same as ExportUtil.getPainterImage
      // Removed artificial padding around image.  This code should not
      // be concerned with positioning / sizing calculations.  It should
      // simply return the image from the presenter. Calling code needs to
      // handle the positioning based on output's needs.
      Bounds b = new Bounds(0, 0, width, height);
      Dimension psize = ptr.getPresenter().getPreferredSize(ptr.getObject());
      b = !ptr.getPresenter().isFill() && psize.width > 0 ? Common.alignPresenterCell(
         b, new Size(psize), alignment) : b;
      alpha = presenterAlpha(alpha, cellBackground, modern);

      if(alpha != 100) {
         g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha / 100f));
      }

      if(ptr.getPresenter() instanceof CCWRotatePresenter) {
         Common.paint(g, b.x, b.y, b.width, b.height, ptr,
                      -2f, -2f, b.width, b.height, b.width, b.height,
                      fg, bg, -b.y, height);
      }
      else {
         Common.paint(g, b.x, b.y, b.width, b.height, ptr,
                      0f, 0f, b.width, b.height, b.width, b.height,
                      fg, bg, -b.y, height);
      }

      g.dispose();
      return image;
   }

   /**
    * Limit the requested scale to [1, MAX_PRESENTER_SCALE], and lower it further so that the
    * bitmap does not exceed MAX_PRESENTER_PIXELS.
    */
   private static int limitScale(int scale, int width, int height) {
      int s = Math.min(MAX_PRESENTER_SCALE, Math.max(1, scale));

      while(s > 1 && (long) width * s * height * s > MAX_PRESENTER_PIXELS) {
         s--;
      }

      return s;
   }

   /**
    * Paint a text presenter into an image of (width * scale) x (height * scale) pixels. The
    * painting itself is done in logical (width x height) units, so the layout is the same at
    * every scale and only the resolution changes.
    *
    * @param scale the device pixel ratio of the client, limited to [1, MAX_PRESENTER_SCALE].
    */
   static BufferedImage paintTextPresenter(PresenterPainter painter, VSCompositeFormat fmt,
                                           int width, int height, int scale)
   {
      int s = limitScale(scale, width, height);
      BufferedImage image = new BufferedImage(
         width * s, height * s, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = (Graphics2D) image.getGraphics();
      g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                         RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS,
                         RenderingHints.VALUE_FRACTIONALMETRICS_ON);
      g.scale(s, s);
      g.setColor(fmt.getBackground());
      g.fillRect(0, 0, width, height);
      Color fg = fmt.getForeground();
      fg = fg == null ? Color.black : fg;
      g.setColor(fg);

      Bounds b = new Bounds(1, 1, width - 2, height - 2);
      Dimension psize = painter.getPresenter().getPreferredSize(
         painter.getObject());
      b = !painter.getPresenter().isFill() ?
         Common.alignCell(b, new Size(psize), fmt.getAlignment()) : b;

      if(painter.getPresenter() instanceof CCWRotatePresenter) {
         Common.paint(g, b.x, b.y, b.width, b.height, painter,
                      -2f, -2f, b.width, b.height, b.width, b.height,
                      fg, fmt.getBackground(), -b.y, height);
      }
      else {
         Common.paint(g, b.x, b.y, b.width, b.height, painter,
                      0f, 0f, b.width, b.height, b.width, b.height,
                      fg, fmt.getBackground(), -b.y, height);
      }

      g.dispose();
      return image;
   }

   private static final int MAX_PRESENTER_SCALE = 3;
   private static final long MAX_PRESENTER_PIXELS = 4L * 1024 * 1024;
   private static final Logger LOG = LoggerFactory.getLogger(PresenterController.class);
   private final ViewsheetService viewsheetService;
   private final VSLayoutService vsLayoutService;
   private final BinaryTransferService binaryTransferService;
}
