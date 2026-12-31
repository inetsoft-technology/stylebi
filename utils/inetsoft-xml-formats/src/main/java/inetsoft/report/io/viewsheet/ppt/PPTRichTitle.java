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
package inetsoft.report.io.viewsheet.ppt;

import inetsoft.report.Painter;
import inetsoft.report.StyleFont;
import inetsoft.report.internal.Common;
import inetsoft.report.io.viewsheet.VSFontHelper;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.apache.poi.common.usermodel.fonts.FontGroup;
import org.apache.poi.sl.draw.SLGraphics;
import org.apache.poi.sl.usermodel.Insets2D;
import org.apache.poi.sl.usermodel.PictureData.PictureType;
import org.apache.poi.sl.usermodel.ShapeType;
import org.apache.poi.sl.usermodel.TextParagraph.TextAlign;
import org.apache.poi.sl.usermodel.TextShape.TextAutofit;
import org.apache.poi.sl.usermodel.VerticalAlignment;
import org.apache.poi.xslf.usermodel.*;
import org.openxmlformats.schemas.drawingml.x2006.main.CTTextParagraph;
import org.openxmlformats.schemas.drawingml.x2006.main.CTTextParagraphProperties;
import org.openxmlformats.schemas.presentationml.x2006.main.CTGroupShape;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.font.FontRenderContext;
import java.awt.font.LineMetrics;
import java.awt.geom.*;
import java.awt.image.*;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.text.Bidi;
import java.text.BreakIterator;
import java.util.List;
import java.util.*;
import java.util.function.Consumer;

import static inetsoft.report.io.viewsheet.PoiExportUtil.clean;

/**
 * Writes a resolved rich title, or its footnote, to a slide as one group of native shapes and
 * editable text boxes.
 */
final class PPTRichTitle {
   /**
    * Writes a title. Nothing is left on the slide when it fails.
    * @param bounds the title's content box on the slide, in points.
    * @param alt the sentence for assistive technology, or null.
    */
   static XSLFGroupShape title(XSLFSlide slide, ResolvedRichTitle rich, Rectangle2D bounds,
                               String alt)
   {
      return write(slide, bounds, alt, out -> out.writeTitle(rich));
   }

   /**
    * Writes a KPI card, its frame and its pieces, as one group. Nothing is left on the slide when
    * it fails.
    * @param frame draws the card's fill, stripes and border.
    * @param bounds the whole card on the slide, in points.
    * @param rich the card's pieces.
    * @param content the box of the pieces on the slide, in points, or null for no pieces.
    * @param alt the sentence for assistive technology, or null.
    */
   static XSLFGroupShape card(XSLFSlide slide, Painter frame, Rectangle2D bounds,
                              ResolvedRichTitle rich, Rectangle2D content, String alt)
   {
      return write(slide, bounds, alt, out -> {
         out.writeFrame(frame);

         if(content != null) {
            new PPTRichTitle(out.group, content).writeTitle(rich);
         }
      });
   }

   /**
    * Writes a footnote. Nothing is left on the slide when it fails.
    * @param bounds the footnote's box on the slide, in points.
    * @param alt the notes for assistive technology, or null.
    */
   static XSLFGroupShape footnote(XSLFSlide slide, ResolvedFootnote footnote, Rectangle2D bounds,
                                  String alt)
   {
      return write(slide, bounds, alt, out -> out.writeFootnote(footnote));
   }

   private static XSLFGroupShape write(XSLFSlide slide, Rectangle2D bounds, String alt,
                                       Consumer<PPTRichTitle> content)
   {
      XSLFGroupShape group = slide.createGroup();

      try {
         group.setAnchor(bounds);
         // the same as the anchor, as a group's scale would not reach the font sizes
         group.setInteriorAnchor(bounds);

         if(alt != null) {
            ((CTGroupShape) group.getXmlObject()).getNvGrpSpPr().getCNvPr().setDescr(clean(alt));
         }

         content.accept(new PPTRichTitle(group, bounds));
         return group;
      }
      catch(RuntimeException ex) {
         slide.removeShape(group);
         throw ex;
      }
   }

   private PPTRichTitle(XSLFGroupShape group, Rectangle2D bounds) {
      this.group = group;
      this.bounds = bounds;
      this.lane = new Rectangle2D.Double(0, 0, bounds.getWidth() / SCALE,
                                         bounds.getHeight() / SCALE);
   }

   private void writeFrame(Painter frame) {
      ShapeGraphics g = new ShapeGraphics(group);
      g.translate(bounds.getX(), bounds.getY());
      g.scale(SCALE, SCALE);
      frame.paint(g, 0, 0, (int) Math.round(lane.getWidth()), (int) Math.round(lane.getHeight()));
   }

   // all shapes, then all text: no text lies under a shape
   private void writeTitle(ResolvedRichTitle rich) {
      ShapeGraphics g = new ShapeGraphics(group);
      g.clip(bounds);
      g.translate(bounds.getX(), bounds.getY());
      g.scale(SCALE, SCALE);
      new RichTitlePainter(rich, null, (g2, text, x, baseline) -> {}) {
         // a symbol goes with the text of its line
         @Override
         protected boolean isSymbolShown(ResolvedCell cell, ResolvedLine line) {
            Rectangle2D clip = getClip(rich, cell);
            double top = rich.getOffsetY() + cell.getY() + line.getTop();
            List<ResolvedRun> texts = line.getRuns().stream()
               .filter(run -> run.getKind() == null).toList();
            return texts.isEmpty() || texts.stream().anyMatch(
               run -> isOnLine(top + run.getTop() + run.getAscent(), clip));
         }
      }.paint(g, 0, 0, rich.getWidth(), (int) Math.ceil(lane.getHeight()));

      for(ResolvedCell cell : rich.getCells()) {
         Rectangle2D clip = getClip(rich, cell);

         for(ResolvedLine line : cell.getLines()) {
            writeLine(cell, line, clip, rich.getOffsetY(), g.getRoundShapes());
         }
      }
   }

   private Rectangle2D getClip(ResolvedRichTitle rich, ResolvedCell cell) {
      return new Rectangle2D.Double(
         cell.getX(), rich.getOffsetY() + cell.getY(), cell.getWidth(),
         cell.getHeight()).createIntersection(lane);
   }

   // a text is written only when its baseline is inside
   private static boolean isOnLine(double baseline, Rectangle2D clip) {
      return baseline > clip.getMinY() && baseline <= clip.getMaxY();
   }

   private void writeLine(ResolvedCell cell, ResolvedLine line, Rectangle2D clip, int offsetY,
                          List<XSLFAutoShape> pills)
   {
      double lx = cell.getX() + line.getX();
      double ly = offsetY + cell.getY() + line.getTop();
      List<List<Piece>> stretches = new ArrayList<>();
      List<Piece> open = new ArrayList<>();
      boolean textOnly = true;

      for(ResolvedRun run : line.getRuns()) {
         double x = lx + run.getX();
         double top = ly + run.getTop();
         double baseline = top + run.getAscent();

         if(run.getKind() == null) {
            Piece piece = new Piece(run.getText(), run.getAwtFont(), run.getAwtColor(), x,
                                    run.getWidth(), baseline, run.getAscent(), run.getHeight());

            if(!open.isEmpty() && !open.get(open.size() - 1).joins(piece)) {
               stretches.add(open);
               open = new ArrayList<>();
            }

            open.add(piece);
            continue;
         }

         textOnly = false;
         stretches.add(open);
         open = new ArrayList<>();

         if("badge".equals(run.getKind())) {
            writeBadge(run, x, top, clip, pills);
         }
         else if("key".equals(run.getKind())) {
            for(ResolvedKeyEntry entry : run.getEntries()) {
               stretches.add(List.of(keyPiece(run, entry.getLabel(), x + entry.getTextX(),
                                              baseline + entry.getTop())));
            }

            if(run.getMore() != null) {
               int moreTop = run.getMoreTop() == null ? 0 : run.getMoreTop();
               stretches.add(List.of(keyPiece(run, run.getMore(), x + run.getMoreX(),
                                              baseline + moreTop)));
            }
         }
      }

      stretches.add(open);
      stretches.removeIf(List::isEmpty);
      TextAlign align = textOnly && stretches.size() == 1 ? getAlign(cell, stretches.get(0)) :
         TextAlign.LEFT;

      for(List<Piece> stretch : stretches) {
         writeStretch(stretch, clip, align);
      }
   }

   private static Piece keyPiece(ResolvedRun run, String text, double x, double baseline) {
      return new Piece(text, run.getAwtFont(), run.getAwtColor(), x,
                       Math.ceil(Common.stringWidth(text, run.getAwtFont())), baseline,
                       run.getAscent(), Common.getHeight(run.getAwtFont()));
   }

   // a badge's text goes in its pill, or in a box of its own when the pill is cut or not drawn
   private void writeBadge(ResolvedRun run, double x, double top, Rectangle2D clip,
                           List<XSLFAutoShape> pills)
   {
      ResolvedBadge badge = run.getBadge();
      double textTop = top + badge.getTextTop();
      Piece piece = new Piece(run.getText(), run.getAwtFont(), run.getAwtColor(),
                              x + badge.getTextX(),
                              Math.ceil(Common.stringWidth(run.getText(), run.getAwtFont())),
                              textTop + run.getAscent(), run.getAscent(), badge.getTextHeight());
      Rectangle2D box = toSlide(x, top, run.getWidth(), run.getHeight());
      XSLFAutoShape pill = null;

      for(XSLFAutoShape shape : pills) {
         if(shape.getText().isEmpty() && isSame(shape.getAnchor(), box)) {
            pill = shape;
         }
      }

      if(pill == null || badge.getAwtFill() == null) {
         writeStretch(List.of(piece), clip, TextAlign.LEFT);
      }
      else if(!isBlank(List.of(piece))) {
         // a round corner moves the shape's own text area in
         double corner = Math.min(run.getWidth(), run.getHeight()) / 2.0;
         double inset = Math.min(badge.getRadius(), corner) * (1 - Math.sqrt(0.5));
         setText(pill, List.of(piece), (badge.getTextX() - inset) * SCALE,
                 (getTop(piece.baseline(), List.of(piece)) - top - inset) * SCALE,
                 TextAlign.LEFT);
      }
   }

   private void writeFootnote(ResolvedFootnote footnote) {
      for(int i = 0; i < footnote.getLines().size(); i++) {
         List<ResolvedFootnote.Run> runs = footnote.getLines().get(i).runs();
         double baseline = i * footnote.getLineHeight() + footnote.getAscent();
         List<Piece> stretch = new ArrayList<>();

         for(int k = 0; k < runs.size(); k++) {
            ResolvedFootnote.Run run = runs.get(k);
            double width = k + 1 < runs.size() ? runs.get(k + 1).x() - run.x() :
               Common.stringWidth(run.text(), run.font());
            Piece piece = new Piece(run.text(), run.font(), run.color(), run.x(), width, baseline,
                                    footnote.getAscent(), footnote.getLineHeight());

            if(!stretch.isEmpty() && !stretch.get(stretch.size() - 1).joins(piece)) {
               writeStretch(stretch, lane, TextAlign.LEFT);
               stretch = new ArrayList<>();
            }

            stretch.add(piece);
         }

         writeStretch(stretch, lane, TextAlign.LEFT);
      }
   }

   private void writeStretch(List<Piece> stretch, Rectangle2D clip, TextAlign align) {
      List<Piece> pieces = new ArrayList<>();

      for(Piece piece : stretch) {
         Piece shown = piece.cut(clip);

         if(shown != null) {
            pieces.add(shown);
         }
      }

      if(isBlank(pieces)) {
         return;
      }

      Piece first = pieces.get(0);
      double top = getTop(first.baseline(), pieces);
      double right = first.x();
      double bottom = top;

      for(Piece piece : pieces) {
         right = Math.max(right, piece.x() + piece.width());
         bottom = Math.max(bottom, piece.baseline() - piece.ascent() + piece.height());
      }

      XSLFTextBox box = group.createTextBox();
      box.setAnchor(toSlide(first.x(), top, right - first.x(), bottom - top));
      setText(box, pieces, 0, 0, align);
   }

   private static boolean isBlank(List<Piece> pieces) {
      return pieces.stream().allMatch(p -> clean(p.text()).isBlank());
   }

   // the top of a box without insets whose first line sits on the baseline; PowerPoint makes a
   // line 1.2 times the font size, and shares it as the font's ascent and descent
   private static double getTop(double baseline, List<Piece> pieces) {
      double rise = 0;

      for(Piece piece : pieces) {
         LineMetrics metrics = piece.font().getLineMetrics("H", FONT_CONTEXT);
         double share = metrics.getAscent() / (metrics.getAscent() + metrics.getDescent());
         rise = Math.max(rise, LINE_HEIGHT * piece.font().getSize2D() * share);
      }

      return baseline - rise;
   }

   /**
    * Writes one line of text that never wraps or shrinks.
    */
   private static void setText(XSLFTextShape shape, List<Piece> pieces, double left, double top,
                               TextAlign align)
   {
      shape.setInsets(new Insets2D(top, left, 0, 0));
      shape.setWordWrap(false);
      shape.setTextAutofit(TextAutofit.NONE);
      shape.setVerticalAlignment(VerticalAlignment.TOP);
      shape.clearText();
      XSLFTextParagraph paragraph = shape.addNewTextParagraph();
      paragraph.setTextAlign(align);

      if(pieces.get(0).isRightToLeft()) {
         CTTextParagraph xml = paragraph.getXmlObject();
         CTTextParagraphProperties props = xml.isSetPPr() ? xml.getPPr() : xml.addNewPPr();
         props.setRtl(true);
      }

      for(int i = 0; i < pieces.size(); i++) {
         Piece piece = pieces.get(i);
         String text = clean(piece.text());
         double gap = i + 1 < pieces.size() ?
            pieces.get(i + 1).x() - piece.x() - piece.width() : 0;

         if(piece.isBidi()) {
            addBidiRuns(paragraph, piece);
            continue;
         }

         if(gap <= 0 || text.isEmpty()) {
            addRun(paragraph, piece, text);
            continue;
         }

         // spacing applies after a character, so the gap goes on the last one
         BreakIterator chars = BreakIterator.getCharacterInstance();
         chars.setText(text);
         chars.last();
         int last = chars.previous();

         if(last > 0) {
            addRun(paragraph, piece, text.substring(0, last));
         }

         addRun(paragraph, piece, text.substring(last)).setCharacterSpacing(gap * SCALE);
      }
   }

   // PowerPoint orders digits, spaces and brackets by their run's language, so each direction
   // gets runs of its own
   private static void addBidiRuns(XSLFTextParagraph paragraph, Piece piece) {
      boolean[] rtl = piece.directions().rtl();

      for(int start = 0, end = 1; end <= rtl.length; end++) {
         if(end < rtl.length && rtl[end] == rtl[start]) {
            continue;
         }

         XSLFTextRun run = addRun(paragraph, piece, clean(piece.text().substring(start, end)));

         if(rtl[start]) {
            run.getRPr(true).setLang(piece.directions().language());
         }

         start = end;
      }
   }

   private static XSLFTextRun addRun(XSLFTextParagraph paragraph, Piece piece, String text) {
      Font font = piece.font();
      XSLFTextRun run = paragraph.addNewTextRun();
      run.setText(text);
      String family = VSFontHelper.getExportFontFamily(font);

      // else a script without a font of its own takes the theme's
      for(FontGroup script : SCRIPTS) {
         run.setFontFamily(family, script);
      }

      run.setFontSize(Math.max(1, font.getSize2D() * SCALE));
      run.setFontColor(piece.color());

      if(font.isBold()) {
         run.setBold(true);
      }

      if(font.isItalic()) {
         run.setItalic(true);
      }

      if(font instanceof StyleFont) {
         if((font.getStyle() & StyleFont.UNDERLINE) != 0) {
            run.setUnderlined(true);
         }

         if((font.getStyle() & StyleFont.STRIKETHROUGH) != 0) {
            run.setStrikethrough(true);
         }
      }

      return run;
   }

   // the alignment a line's place in its cell shows, so another font drifts away from the edge
   private static TextAlign getAlign(ResolvedCell cell, List<Piece> stretch) {
      boolean box = cell.getBackgroundColor() != null && cell.getBoxWidth() > 0;
      double left = cell.getX() + (box ? cell.getBoxX() : 0);
      double width = box ? cell.getBoxWidth() : cell.getWidth();
      Piece last = stretch.get(stretch.size() - 1);
      double before = stretch.get(0).x() - left;
      double after = left + width - last.x() - last.width();

      if(before > 1 && after > 1 && Math.abs(before - after) <= 1) {
         return TextAlign.CENTER;
      }

      return before > 1 && after <= 1 ? TextAlign.RIGHT : TextAlign.LEFT;
   }

   private Rectangle2D toSlide(double x, double y, double width, double height) {
      return new Rectangle2D.Double(bounds.getX() + x * SCALE, bounds.getY() + y * SCALE,
                                    width * SCALE, height * SCALE);
   }

   private static boolean isSame(Rectangle2D a, Rectangle2D b) {
      return Math.abs(a.getX() - b.getX()) < NEAR && Math.abs(a.getY() - b.getY()) < NEAR &&
         Math.abs(a.getWidth() - b.getWidth()) < NEAR &&
         Math.abs(a.getHeight() - b.getHeight()) < NEAR;
   }

   /**
    * The directions of a text that is reordered to be shown, by character.
    * @param base true when the text as a whole runs right to left.
    * @param language the language of its right-to-left characters.
    * @param levels the embedding levels.
    * @param rtl the characters that belong to right-to-left text, its numbers included.
    */
   private record Directions(boolean base, String language, byte[] levels, boolean[] rtl) {
      /**
       * @return the directions, or null for a text that is shown as it is written.
       */
      static Directions of(String text) {
         if(!Bidi.requiresBidi(text.toCharArray(), 0, text.length())) {
            return null;
         }

         Bidi bidi = new Bidi(text, Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT);
         byte[] levels = new byte[text.length()];
         boolean[] rtl = new boolean[text.length()];

         for(int i = 0; i < bidi.getRunCount(); i++) {
            int start = bidi.getRunStart(i);
            int end = bidi.getRunLimit(i);
            int level = bidi.getRunLevel(i);
            boolean number = level > 0 && text.substring(start, end).codePoints().noneMatch(
               c -> Character.getDirectionality(c) == Character.DIRECTIONALITY_LEFT_TO_RIGHT ||
                  // PowerPoint swaps a currency sign and its number in right-to-left text
                  !bidi.baseIsLeftToRight() && Character.getType(c) == Character.CURRENCY_SYMBOL);
            Arrays.fill(levels, start, end, (byte) level);
            Arrays.fill(rtl, start, end, level % 2 == 1 || number);
         }

         boolean hebrew = text.codePoints().anyMatch(
            c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.HEBREW);
         return new Directions(!bidi.baseIsLeftToRight(), hebrew ? "he-IL" : "ar-SA", levels, rtl);
      }

      /**
       * @return the directions of the characters that are left, unchanged by the cut.
       */
      Directions keep(SortedMap<Integer, String> rest) {
         int length = rest.values().stream().mapToInt(String::length).sum();
         byte[] levels = new byte[length];
         boolean[] rtl = new boolean[length];
         int to = 0;

         for(Map.Entry<Integer, String> part : rest.entrySet()) {
            int n = part.getValue().length();
            System.arraycopy(this.levels, part.getKey(), levels, to, n);
            System.arraycopy(this.rtl, part.getKey(), rtl, to, n);
            to += n;
         }

         return new Directions(base, language, levels, rtl);
      }
   }

   /**
    * A piece of text in one font, in pixels from the title's top left.
    * @param directions its directions, or null when it is shown as it is written.
    */
   private record Piece(String text, Font font, Color color, double x, double width,
                        double baseline, double ascent, double height, Directions directions)
   {
      Piece(String text, Font font, Color color, double x, double width, double baseline,
            double ascent, double height)
      {
         this(text, font, color, x, width, baseline, ascent, height, Directions.of(text));
      }

      // text that needs reordering stays apart, else its neighbours would move with it
      boolean joins(Piece next) {
         return !isBidi() && !next.isBidi() && Math.abs(baseline - next.baseline) <= 1;
      }

      boolean isBidi() {
         return directions != null;
      }

      boolean isRightToLeft() {
         return isBidi() && directions.base();
      }

      /**
       * @return the piece without the characters that cross the clip's sides, or null when none
       *         is left or the baseline is outside.
       */
      Piece cut(Rectangle2D clip) {
         if(!isOnLine(baseline, clip) || x >= clip.getMaxX() || x + width <= clip.getMinX()) {
            return null;
         }

         Piece piece = this;

         if(x + width > clip.getMaxX()) {
            piece = piece.shorten(clip.getMaxX() - x, false);
         }

         if(piece != null && x < clip.getMinX()) {
            piece = piece.shorten(piece.x + piece.width - clip.getMinX(), true);
         }

         return piece;
      }

      /**
       * Drops characters from one side as the text is shown.
       * @param room the width to fit.
       * @param keepRight true to drop from the left and keep the right edge, else the reverse.
       */
      private Piece shorten(double room, boolean keepRight) {
         TreeMap<Integer, String> rest = new TreeMap<>();
         BreakIterator chars = BreakIterator.getCharacterInstance();
         chars.setText(text);

         for(int i = 0, end = chars.next(); end != BreakIterator.DONE; end = chars.next()) {
            rest.put(i, text.substring(i, end));
            i = end;
         }

         Integer[] shown = rest.keySet().toArray(new Integer[0]);

         if(isBidi()) {
            byte[] levels = new byte[shown.length];

            for(int i = 0; i < levels.length; i++) {
               levels[i] = directions.levels()[shown[i]];
            }

            Bidi.reorderVisually(levels, 0, shown, 0, shown.length);
         }

         String left = text;
         double w = Common.stringWidth(left, font);

         for(int i = 0; i < shown.length && w > room; i++) {
            rest.remove(shown[keepRight ? i : shown.length - 1 - i]);
            left = String.join("", rest.values());
            w = Common.stringWidth(left, font);
         }

         return left.isEmpty() ? null :
            new Piece(left, font, color, keepRight ? x + width - w : x, w, baseline, ascent,
                      height, isBidi() ? directions.keep(rest) : null);
      }
   }

   /**
    * Makes a shape in the group for each fill, clipped and at its place on the slide. Text is
    * not drawn.
    */
   static final class ShapeGraphics extends SLGraphics {
      ShapeGraphics(XSLFGroupShape group) {
         super(group);
         this.group = group;
      }

      /**
       * @return the rectangles and rounded rectangles drawn whole, in drawing order.
       */
      List<XSLFAutoShape> getRoundShapes() {
         return roundShapes;
      }

      // the copy's transform is shared, and changed in place
      @Override
      public Graphics create() {
         ShapeGraphics copy = (ShapeGraphics) super.create();
         copy.setTransform(getTransform());
         return copy;
      }

      @Override
      public void clip(Shape shape) {
         if(shape == null) {
            clip = null;
            return;
         }

         Area area = new Area(getTransform().createTransformedShape(shape));

         if(clip != null) {
            area.intersect(clip);
         }

         clip = area;
      }

      @Override
      public void clipRect(int x, int y, int width, int height) {
         clip(new Rectangle(x, y, width, height));
      }

      @Override
      public void setClip(Shape shape) {
         clip = null;
         clip(shape);
      }

      @Override
      public void setClip(int x, int y, int width, int height) {
         setClip(new Rectangle(x, y, width, height));
      }

      @Override
      public Shape getClip() {
         if(clip == null) {
            return null;
         }

         try {
            return clip.createTransformedArea(getTransform().createInverse());
         }
         catch(NoninvertibleTransformException ex) {
            return new Area();
         }
      }

      @Override
      public Rectangle getClipBounds() {
         Shape shape = getClip();
         return shape == null ? null : shape.getBounds();
      }

      @Override
      public void draw(Shape shape) {
         fill(getStroke().createStrokedShape(shape));
      }

      @Override
      public void fill(Shape shape) {
         AffineTransform transform = getTransform();
         Rectangle2D box = transform.createTransformedShape(shape).getBounds2D();

         if(box.getWidth() < NEAR || box.getHeight() < NEAR) {
            return;
         }

         int radius = getRadius(shape, transform);

         if(radius >= 0 && covers(box)) {
            XSLFAutoShape rect = group.createAutoShape();
            rect.setAnchor(box);
            rect.setFillColor(getFill());

            if(radius == 0) {
               rect.setShapeType(ShapeType.RECT);
            }
            else {
               PPTVSUtil.applyRoundCorner(rect, radius, box);
            }

            roundShapes.add(rect);
            return;
         }

         Area area = new Area(transform.createTransformedShape(shape));

         if(clip != null) {
            area.intersect(clip);
         }

         box = area.getBounds2D();

         if(box.getWidth() < NEAR || box.getHeight() < NEAR) {
            return;
         }

         XSLFFreeformShape form = group.createFreeform();
         form.setPath(new Path2D.Double(area));
         form.setAnchor(box);
         form.setFillColor(getFill());
      }

      // a line's symbol is painted with a gradient between two equal colors
      private Color getFill() {
         return getPaint() instanceof GradientPaint gradient ? gradient.getColor1() : getColor();
      }

      // the corner radius in pixels a preset shape can have, or -1
      private static int getRadius(Shape shape, AffineTransform transform) {
         if(!(shape instanceof RoundRectangle2D round) || transform.getShearX() != 0 ||
            transform.getShearY() != 0 || transform.getScaleX() != Math.abs(transform.getScaleY()))
         {
            return -1;
         }

         double arc = Math.min(round.getArcWidth(), round.getWidth());

         if(arc != Math.min(round.getArcHeight(), round.getHeight())) {
            return -1;
         }

         double radius = arc / 2 * transform.getScaleX() / SCALE;
         boolean pill = arc >= Math.min(round.getWidth(), round.getHeight());
         return pill ? (int) Math.ceil(radius) :
            Math.abs(radius - Math.rint(radius)) < NEAR ? (int) Math.rint(radius) : -1;
      }

      private boolean covers(Rectangle2D box) {
         if(clip == null) {
            return true;
         }

         Rectangle2D area = clip.getBounds2D();
         return clip.isRectangular() ?
            box.getMinX() > area.getMinX() - NEAR && box.getMinY() > area.getMinY() - NEAR &&
            box.getMaxX() < area.getMaxX() + NEAR && box.getMaxY() < area.getMaxY() + NEAR :
            clip.contains(box);
      }

      // an image has no native shape, so it becomes a picture of the part inside the clip
      @Override
      public boolean drawImage(Image image, AffineTransform xform, ImageObserver observer) {
         addPicture(xform, image.getWidth(observer), image.getHeight(observer),
                    g -> g.drawImage(image, xform, observer));
         return true;
      }

      @Override
      public void drawRenderedImage(RenderedImage image, AffineTransform xform) {
         addPicture(xform, image.getWidth(), image.getHeight(),
                    g -> g.drawRenderedImage(image, xform));
      }

      private void addPicture(AffineTransform xform, int width, int height,
                              Consumer<Graphics2D> painter)
      {
         if(width <= 0 || height <= 0) {
            return;
         }

         AffineTransform transform = getTransform();
         AffineTransform full = new AffineTransform(transform);

         if(xform != null) {
            full.concatenate(xform);
         }

         Rectangle2D box = full.createTransformedShape(
            new Rectangle(width, height)).getBounds2D();

         if(clip != null) {
            box = box.createIntersection(clip.getBounds2D());
         }

         if(box.getWidth() < NEAR || box.getHeight() < NEAR) {
            return;
         }

         BufferedImage raster = new BufferedImage(
            (int) Math.ceil(box.getWidth() * PICTURE_SCALE),
            (int) Math.ceil(box.getHeight() * PICTURE_SCALE), BufferedImage.TYPE_INT_ARGB);
         Graphics2D g = raster.createGraphics();

         try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                               RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.scale(raster.getWidth() / box.getWidth(), raster.getHeight() / box.getHeight());
            g.translate(-box.getX(), -box.getY());

            if(clip != null) {
               g.clip(clip);
            }

            g.transform(transform);
            painter.accept(g);
         }
         finally {
            g.dispose();
         }

         ByteArrayOutputStream out = new ByteArrayOutputStream();

         try {
            ImageIO.write(raster, "png", out);
         }
         catch(IOException ex) {
            throw new UncheckedIOException(ex);
         }

         XSLFPictureData data = group.getSheet().getSlideShow().addPicture(out.toByteArray(),
                                                                           PictureType.PNG);
         group.createPicture(data).setAnchor(box);
      }

      private final XSLFGroupShape group;
      // shared by the copies
      private final List<XSLFAutoShape> roundShapes = new ArrayList<>();
      // in slide points, replaced and never changed
      private Area clip;
   }

   private static final double SCALE = PPTVSUtil.PIXEL_TO_POINT;
   // the pixels per point of a picture
   private static final int PICTURE_SCALE = 4;
   private static final double NEAR = 0.01;
   private static final double LINE_HEIGHT = 1.2;
   private static final FontRenderContext FONT_CONTEXT = new FontRenderContext(null, true, true);
   private static final FontGroup[] SCRIPTS = {
      FontGroup.LATIN, FontGroup.EAST_ASIAN, FontGroup.COMPLEX_SCRIPT
   };

   private final XSLFGroupShape group;
   private final Rectangle2D bounds;
   // the clip of the whole title, in its own pixels
   private final Rectangle2D lane;
}
