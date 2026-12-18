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
package inetsoft.report.composition.graph;

import inetsoft.graph.guide.legend.LegendItem;
import inetsoft.uql.viewsheet.internal.richtitle.KeySwatch;
import inetsoft.util.graphics.SVGSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Element;

import javax.xml.XMLConstants;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.io.StringWriter;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A key swatch that paints a legend item's symbol.
 */
final class LegendKeySwatch implements KeySwatch {
   LegendKeySwatch(LegendItem item) {
      this.item = item;
      this.symbolWidth = item.getKeySymbolWidth();
      this.symbolSize = item.getKeySymbolSize();
      // the legend's own size, also the equality key
      this.svg = createSvg(symbolSize);

      if(svg != null) {
         svgs.put(symbolSize, svg);
      }
   }

   @Override
   public int width(int height) {
      return (int) Math.round(height * symbolWidth / symbolSize);
   }

   @Override
   public int height(int base) {
      return Math.max(1, Math.round(base * symbolSize / (float) LegendItem.DEFAULT_SYMBOL_SIZE));
   }

   @Override
   public int labelGap(int base) {
      return item.getKeyLabelGap();
   }

   @Override
   public void paint(Graphics2D g, int x, int y, int height) {
      Graphics2D g2 = (Graphics2D) g.create();

      try {
         // the legend paints y-up
         g2.translate(x, y + height);
         g2.scale(1, -1);
         item.paintKeySymbol(g2, 0, 0, height / (double) symbolSize);
      }
      finally {
         g2.dispose();
      }
   }

   @Override
   public String svg(int height) {
      // without SVG support no height gives one
      return svg == null ? null : svgs.computeIfAbsent(height, this::createSvg);
   }

   @Override
   public boolean equals(Object obj) {
      if(obj == this) {
         return true;
      }

      // without an SVG nothing tells two items apart
      return obj instanceof LegendKeySwatch swatch && svg != null && svg.equals(swatch.svg) &&
         symbolWidth == swatch.symbolWidth && symbolSize == swatch.symbolSize;
   }

   @Override
   public int hashCode() {
      return Objects.hash(symbolWidth, symbolSize, svg);
   }

   // the symbol painted height pixels tall as an SVG document, or null without SVG support
   private String createSvg(int height) {
      try {
         SVGSupport support = SVGSupport.getInstance();
         Graphics2D g = support.createSVGGraphics();

         try {
            int width = width(height);
            support.setCanvasSize(g, new Dimension(width, height));
            g.translate(0, height);
            g.scale(1, -1);
            item.paintKeySymbol(g, 0, 0, height / (double) symbolSize);
            Element root = support.getSVGRootElement(g);
            root.setAttributeNS(null, "viewBox", "0 0 " + width + " " + height);
            return write(root);
         }
         finally {
            g.dispose();
         }
      }
      catch(Exception | LinkageError ex) {
         LOG.debug("Failed to draw the key swatch as SVG", ex);
         return null;
      }
   }

   // the root as text, as streaming the graphics drops the viewBox
   private static String write(Element root) throws Exception {
      // an in-memory DOM, external access cleared in createFactory
      // nosemgrep: java.lang.security.audit.xxe.transformerfactory-dtds-not-disabled.transformerfactory-dtds-not-disabled
      Transformer transformer = FACTORY.get().newTransformer();
      transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");
      transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
      StringWriter out = new StringWriter();
      transformer.transform(new DOMSource(root), new StreamResult(out));
      return out.toString();
   }

   private static TransformerFactory createFactory() {
      TransformerFactory factory = TransformerFactory.newInstance();

      for(String attr : new String[] { XMLConstants.ACCESS_EXTERNAL_DTD,
                                       XMLConstants.ACCESS_EXTERNAL_STYLESHEET })
      {
         try {
            factory.setAttribute(attr, "");
         }
         catch(IllegalArgumentException ex) {
            LOG.debug("Transformer attribute {} not supported", attr, ex);
         }
      }

      return factory;
   }

   private final LegendItem item;
   private final double symbolWidth;
   private final int symbolSize;
   private final String svg;
   // the SVG at each height asked for
   private final Map<Integer, String> svgs = new ConcurrentHashMap<>();
   private static final Logger LOG = LoggerFactory.getLogger(LegendKeySwatch.class);
   // one per thread, as a factory is not guaranteed thread-safe
   private static final ThreadLocal<TransformerFactory> FACTORY =
      ThreadLocal.withInitial(LegendKeySwatch::createFactory);
}
