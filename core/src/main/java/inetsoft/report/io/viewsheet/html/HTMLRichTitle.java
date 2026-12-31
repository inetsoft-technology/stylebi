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
package inetsoft.report.io.viewsheet.html;

import inetsoft.analytic.composition.VSCSSUtil;
import inetsoft.report.Hyperlink;
import inetsoft.report.internal.Common;
import inetsoft.report.io.viewsheet.excel.ExcelVSUtil;
import inetsoft.uql.viewsheet.internal.richtitle.*;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Makes the HTML of a resolved rich title or footnote: every box and piece of text sits at its
 * resolved position, as in the viewer's rich title component.
 */
final class HTMLRichTitle {
   private HTMLRichTitle() {
   }

   /**
    * @param bounds the title's content box on the page.
    * @param ref    the title's link, or null.
    * @param alt    the sentence read for the title, or null to have its text read.
    */
   static String title(ResolvedRichTitle rich, String id, Rectangle2D bounds, Hyperlink.Ref ref,
                       int zIndex, String alt)
   {
      StringBuilder buf = new StringBuilder();
      openWrapper(buf, id, bounds, ref, zIndex, alt);
      buf.append("<div style='position:absolute;");
      appendBox(buf, 0, rich.getOffsetY(), rich.getWidth(), rich.getContentHeight());
      buf.append("'>");

      for(ResolvedCell cell : rich.getCells()) {
         appendCell(buf, cell);
      }

      return buf.append("</div></div>").toString();
   }

   /**
    * @param bounds the footnote's band on the page.
    * @param alt    the notes in full, or null to have the text read.
    */
   static String footnote(ResolvedFootnote footnote, String id, Rectangle2D bounds, int zIndex,
                          String alt)
   {
      StringBuilder buf = new StringBuilder();
      openWrapper(buf, id, bounds, null, zIndex, alt);
      int top = 0;

      for(ResolvedFootnote.Line line : footnote.getLines()) {
         for(ResolvedFootnote.Run run : line.runs()) {
            appendText(buf, run.text(), run.x(), top, footnote.getLineHeight(),
                       footnote.getAscent(), run.font(),
                       VSCSSUtil.getBackgroundRGBA(run.color()), null);
         }

         top += footnote.getLineHeight();
      }

      return buf.append("</div>").toString();
   }

   private static void openWrapper(StringBuilder buf, String id, Rectangle2D bounds,
                                   Hyperlink.Ref ref, int zIndex, String alt)
   {
      buf.append("<div id='").append(HTMLEscape.attribute(id)).append("'");
      appendAlt(buf, alt);

      // fills are printed, or a badge's light text would be lost on paper
      buf.append(" style='position:absolute;overflow:hidden;text-align:left;" +
                 "-webkit-print-color-adjust:exact;print-color-adjust:exact;z-index:")
         .append(zIndex).append(";");
      appendBox(buf, bounds.getX(), bounds.getY(), bounds.getWidth(), bounds.getHeight());
      appendLink(buf, ref);
      buf.append("'>");
   }

   /**
    * Adds the attributes that make an open element an image to assistive technology, so the
    * sentence is read once and the runs are not.
    * @param alt the sentence, or null for none.
    */
   static void appendAlt(StringBuilder buf, String alt) {
      if(alt != null) {
         buf.append(" role='img' aria-label='").append(HTMLEscape.attribute(alt)).append("'");
      }
   }

   /**
    * Ends an open style attribute with the pointer of a link and opens its click handler, which
    * the caller closes. Adds nothing without a web link.
    */
   static void appendLink(StringBuilder buf, Hyperlink.Ref ref) {
      if(ref != null && ref.getLinkType() == Hyperlink.WEB_LINK) {
         // a drag that selects text does not open the link
         String script = "if(!window.getSelection().toString())window.open(\"" +
            escapeScript(ExcelVSUtil.getURL(ref)) + "\")";
         // the script's own quotes are safe in a single-quoted attribute
         buf.append("cursor:pointer' onclick='")
            .append(HTMLEscape.attribute(script).replace("&quot;", "\""));
      }
   }

   // the content of a double-quoted script string
   private static String escapeScript(String str) {
      return LINE_BREAKS.matcher(str).replaceAll("").replace("\\", "\\\\")
         .replace("\"", "\\x22");
   }

   private static void appendCell(StringBuilder buf, ResolvedCell cell) {
      buf.append("<div style='position:absolute;overflow:hidden;");
      appendBox(buf, cell.getX(), cell.getY(), cell.getWidth(), cell.getHeight());
      buf.append("'>");

      if(cell.getBackground() != null) {
         buf.append("<div style='position:absolute;");
         appendBox(buf, cell.getBoxX(), cell.getBoxY(), cell.getBoxWidth(), cell.getBoxHeight());
         appendFill(buf, cell.getBackground(), cell.getRadius());
         buf.append("'></div>");
      }

      for(ResolvedLine line : cell.getLines()) {
         buf.append("<div style='position:absolute;");
         appendBox(buf, line.getX(), line.getTop(), line.getWidth(), line.getHeight());
         buf.append("'>");

         for(ResolvedRun run : line.getRuns()) {
            appendRun(buf, run);
         }

         buf.append("</div>");
      }

      buf.append("</div>");
   }

   private static void appendRun(StringBuilder buf, ResolvedRun run) {
      if("symbol".equals(run.getKind())) {
         appendSymbol(buf, run);
      }
      else if("badge".equals(run.getKind())) {
         appendBadge(buf, run);
      }
      else if("key".equals(run.getKind())) {
         appendKey(buf, run);
      }
      else if("progress".equals(run.getKind())) {
         appendProgress(buf, run);
      }
      else if(run.getShapes() != null) {
         appendShapes(buf, run);
      }
      else {
         appendText(buf, run, run.getText(), run.getX(), run.getTop(), run.getHeight());
      }
   }

   private static void appendSymbol(StringBuilder buf, ResolvedRun run) {
      if(run.getPath() == null) {
         return;
      }

      buf.append("<svg viewBox='0 0 10 10' aria-hidden='true' style='position:absolute;");
      appendBox(buf, run.getX(), run.getTop(), run.getWidth(), run.getHeight());
      buf.append("'><path d='").append(run.getPath()).append("' fill='").append(run.getColor())
         .append("'/></svg>");
   }

   private static void appendBadge(StringBuilder buf, ResolvedRun run) {
      ResolvedBadge badge = run.getBadge();
      buf.append("<span style='position:absolute;");
      appendBox(buf, run.getX(), run.getTop(), run.getWidth(), run.getHeight());
      appendFill(buf, badge.getBackground(), badge.getRadius());
      buf.append("'>");

      if(badge.getSymbol() != null) {
         appendSymbol(buf, badge.getSymbol());
      }

      appendText(buf, run, run.getText(), badge.getTextX(), badge.getTextTop(),
                 badge.getTextHeight());
      buf.append("</span>");
   }

   private static void appendKey(StringBuilder buf, ResolvedRun run) {
      for(ResolvedKeyEntry entry : run.getEntries()) {
         String swatch = getSwatchUrl(entry);

         if(swatch != null) {
            buf.append("<img alt='' style='position:absolute;display:block;");
            appendBox(buf, run.getX() + entry.getSwatchX(), run.getTop() + entry.getSwatchTop(),
                      entry.getSwatchWidth(), entry.getSwatchHeight());
            buf.append("' src='").append(swatch).append("'>");
         }

         appendText(buf, run, entry.getLabel(), run.getX() + entry.getTextX(),
                    run.getTop() + entry.getTop(), run.getHeight() - entry.getTop());
      }

      if(run.getMore() != null) {
         int top = run.getMoreTop() == null ? 0 : run.getMoreTop();
         appendText(buf, run, run.getMore(), run.getX() + run.getMoreX(), run.getTop() + top,
                    run.getHeight() - top);
      }
   }

   private static void appendProgress(StringBuilder buf, ResolvedRun run) {
      int width = run.getWidth();
      int height = run.getHeight();
      // a fill narrower than the bar is high stays inside the round ends
      buf.append("<span style='position:absolute;overflow:hidden;");
      appendBox(buf, run.getX(), run.getTop(), width, height);
      appendFill(buf, run.getTrackColor(), Math.min(width, height) / 2.0);
      buf.append("'>");

      if(run.getFillWidth() != null && run.getFillWidth() > 0) {
         buf.append("<span style='position:absolute;");
         appendBox(buf, 0, 0, run.getFillWidth(), height);
         appendFill(buf, run.getColor(), Math.min(run.getFillWidth(), height) / 2.0);
         buf.append("'></span>");
      }

      buf.append("</span>");
   }

   private static void appendShapes(StringBuilder buf, ResolvedRun run) {
      buf.append("<svg viewBox='0 0 ").append(run.getWidth()).append(" ").append(run.getHeight())
         .append("' aria-hidden='true' style='position:absolute;");
      appendBox(buf, run.getX(), run.getTop(), run.getWidth(), run.getHeight());
      buf.append("'>");

      for(ResolvedShape shape : run.getShapes()) {
         buf.append("<path d='").append(shape.getPath()).append("' fill='")
            .append(shape.getCssColor()).append("'");

         if(shape.getOpacity() != null) {
            buf.append(" fill-opacity='").append(shape.getOpacity()).append("'");
         }

         buf.append("/>");
      }

      buf.append("</svg>");
   }

   private static void appendText(StringBuilder buf, ResolvedRun run, String text, int x, int top,
                                  int height)
   {
      appendText(buf, text, x, top, height, run.getAscent(), run.getAwtFont(), run.getColor(),
                 run.getDecoration());
   }

   private static void appendText(StringBuilder buf, String text, double x, double top,
                                  double height, double ascent, Font font, String color,
                                  String decoration)
   {
      if(text == null || text.isEmpty()) {
         return;
      }

      text = SPACING.matcher(text).replaceAll(" ");
      // ordered from its first letter's side, as the layout does
      String style = "white-space:pre;unicode-bidi:plaintext;font:" + getCssFont(font) +
         ";fill:" + color + (decoration == null ? "" : ";text-decoration:" + decoration);
      double width = Common.stringWidth(text, font);

      buf.append("<svg style='position:absolute;overflow:visible;");
      appendBox(buf, x, top, width, height);
      buf.append("'><text y='").append(number(ascent)).append("'");

      // a reader without the font gets another, which must keep to the text's place
      if(width > 0) {
         buf.append(" textLength='").append(number(width))
            .append("' lengthAdjust='spacingAndGlyphs'");
      }

      buf.append(" style='").append(style).append("'>").append(HTMLEscape.text(text))
         .append("</text></svg>");
   }

   static void appendBox(StringBuilder buf, double x, double y, double width,
                         double height)
   {
      buf.append("left:").append(px(x)).append(";top:").append(px(y))
         .append(";width:").append(px(width)).append(";height:").append(px(height)).append(";");
   }

   private static void appendFill(StringBuilder buf, String color, double radius) {
      if(color != null) {
         buf.append("background:").append(color).append(";");
      }

      buf.append("border-radius:").append(px(radius)).append(";");
   }

   static String px(double value) {
      return number(value) + "px";
   }

   private static String number(double value) {
      return value == Math.rint(value) ? Long.toString((long) value) : Double.toString(value);
   }

   /**
    * Gets the font for a style attribute. A family that is not a plain CSS name is quoted, as
    * it would void the whole font.
    */
   private static String getCssFont(Font font) {
      // text without its font would not keep the layout
      String css = VSCSSUtil.getFont(Objects.requireNonNull(font, "The text has no font"));
      int names = css.indexOf("px ") + 3;
      StringBuilder buf = new StringBuilder(css.substring(0, names));
      String separator = "";

      for(String name : css.substring(names).split(",")) {
         name = UNSAFE_NAME.matcher(name).replaceAll("").trim();

         if(!name.isEmpty()) {
            buf.append(separator)
               .append(PLAIN_NAME.matcher(name).matches() ? name : "\"" + name + "\"");
            separator = ", ";
         }
      }

      return HTMLEscape.attribute(buf.toString());
   }

   private static String getSwatchUrl(ResolvedKeyEntry entry) {
      if(entry.getSwatch() != null) {
         return "data:image/svg+xml;base64," + Base64.getEncoder().encodeToString(
            entry.getSwatch().getBytes(StandardCharsets.UTF_8));
      }

      if(entry.getKeySwatch() == null || entry.getSwatchWidth() <= 0 ||
         entry.getSwatchHeight() <= 0)
      {
         return null;
      }

      BufferedImage img = new BufferedImage(entry.getSwatchWidth() * SWATCH_SCALE,
                                            entry.getSwatchHeight() * SWATCH_SCALE,
                                            BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();

      try {
         g.scale(SWATCH_SCALE, SWATCH_SCALE);
         entry.getKeySwatch().paint(g, 0, 0, entry.getSwatchHeight());
      }
      finally {
         g.dispose();
      }

      ByteArrayOutputStream out = new ByteArrayOutputStream();

      try {
         ImageIO.write(img, "png", out);
      }
      catch(IOException ex) {
         throw new UncheckedIOException(ex);
      }

      return "data:image/png;base64," + Base64.getEncoder().encodeToString(out.toByteArray());
   }

   private static final int SWATCH_SCALE = 2;
   private static final Pattern LINE_BREAKS = Pattern.compile("\\R");
   // a tab has no width in the layout, and a wide one here
   private static final Pattern SPACING = Pattern.compile("\\R|\t");
   private static final Pattern UNSAFE_NAME = Pattern.compile("[\\p{Cntrl};{}<>\"'\\\\]");
   private static final Pattern PLAIN_NAME = Pattern.compile(
      "-?[A-Za-z_\\x{80}-\\x{10FFFF}][\\w\\x{80}-\\x{10FFFF}-]*" +
      "( +-?[A-Za-z_\\x{80}-\\x{10FFFF}][\\w\\x{80}-\\x{10FFFF}-]*)*");
}
