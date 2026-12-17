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
package inetsoft.uql.viewsheet.internal.richtitle;

import inetsoft.uql.viewsheet.VSCompositeFormat;

import java.awt.Color;
import java.awt.Font;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Builds the info footnote an export or print draws under a chart: one note per info symbol,
 * its label in bold, then its tooltip text.
 */
public final class RichTitleFootnote {
   /**
    * One note: the words the info symbol follows, or null, and its tooltip text.
    */
   public record Note(String label, String text) {
   }

   private RichTitleFootnote() {
   }

   /**
    * @return a note for each info symbol that shows, in reading order, cells hidden when
    *         narrow included.
    */
   public static List<Note> notes(RichTitle rt, VSCompositeFormat titleFormat) {
      return notes(rt, titleFormat, RunTranslator.NONE);
   }

   /**
    * @param tr the translator of the title's texts, or null for none.
    *
    * @return a note for each info symbol that shows, its label and text read through the
    *         translator.
    */
   public static List<Note> notes(RichTitle rt, VSCompositeFormat titleFormat, RunTranslator tr) {
      RunTranslator translator = tr == null ? RunTranslator.NONE : tr;
      List<TitleCell> cells = new ArrayList<>(rt.getCells());
      cells.sort(Comparator.comparingInt(TitleCell::getRow).thenComparingInt(TitleCell::getCol));
      List<Note> notes = new ArrayList<>();

      for(TitleCell cell : cells) {
         // the layout draws no cell outside the grid
         if(!rt.isInGrid(cell)) {
            continue;
         }

         for(TitleRun run : cell.getRuns()) {
            if(run instanceof SymbolRun symbol && symbol.getShape() == SymbolShape.INFO &&
               !symbol.isHidden())
            {
               notes.add(new Note(RichTitleText.infoLabel(cell, symbol, titleFormat, translator),
                                  RichTitleLocalization.tooltipText(symbol, translator)));
            }
         }
      }

      return notes;
   }

   /**
    * Wraps the notes to a width, each on a new line.
    * @param titleFont the title font; the notes are two pixels smaller, at least nine.
    * @param maxHeight the most height the lines may take.
    * @return the footnote, or null when there is nothing to draw.
    */
   public static ResolvedFootnote layout(List<Note> notes, Font titleFont, int width,
                                         int maxHeight, boolean dark, TextMeasurer m)
   {
      if(notes == null || notes.isEmpty() || maxHeight < 1 || width < 1) {
         return null;
      }

      int size = Math.max(MIN_SIZE, Math.round(titleFont.getSize2D()) - 2);
      Font plain = new Font(titleFont.getName(), Font.PLAIN, size);
      Font bold = new Font(titleFont.getName(), Font.BOLD, size);
      int lineHeight = (int) Math.ceil(Math.max(m.height(plain), m.height(bold)));
      float ascent = Math.max(m.ascent(plain), m.ascent(bold));
      Wrapper wrapper = new Wrapper(width, m);
      List<String> texts = new ArrayList<>();

      for(Note note : notes) {
         // no blank line at either end
         String text = note.text() == null ? "" : note.text().strip();
         String[] paragraphs = text.split("\r\n|\r|\n", -1);
         wrapper.newLine();

         if(note.label() != null) {
            wrapper.add(note.label() + ": ", bold);
         }

         for(int i = 0; i < paragraphs.length; i++) {
            if(i > 0) {
               wrapper.newLine();
            }

            wrapper.add(paragraphs[i], plain);
         }

         texts.add(note.label() == null ? text : note.label() + ": " + text);
      }

      List<List<Piece>> lines = wrapper.lines;
      int kept = Math.min(lines.size(), maxHeight / lineHeight);

      if(kept < 1) {
         return null;
      }

      if(kept < lines.size()) {
         lines = new ArrayList<>(lines.subList(0, kept));
         endInEllipsis(lines.get(kept - 1), plain, width, m);
      }

      Color ink = Tone.MUTED.ink(dark);
      List<ResolvedFootnote.Line> resolved = new ArrayList<>();

      for(List<Piece> line : lines) {
         List<ResolvedFootnote.Run> runs = new ArrayList<>();
         float x = 0;

         for(Piece piece : line) {
            String text = piece.text.toString();
            runs.add(new ResolvedFootnote.Run(text, piece.font, ink, x));
            x += m.width(text, piece.font);
         }

         resolved.add(new ResolvedFootnote.Line(runs));
      }

      return new ResolvedFootnote(resolved, lineHeight, ascent, width, String.join("\n", texts));
   }

   // the ellipsis after the line's last visible character, cut back until it fits
   private static void endInEllipsis(List<Piece> line, Font plain, int width, TextMeasurer m) {
      while(true) {
         trimEnd(line);

         if(line.isEmpty()) {
            line.add(new Piece(RichTitleLayout.ELLIPSIS, plain));
            return;
         }

         Piece last = line.get(line.size() - 1);
         last.text.append(RichTitleLayout.ELLIPSIS);

         if(width(line, m) <= width) {
            return;
         }

         // take back the ellipsis and the character before it
         int end = last.text.length() - RichTitleLayout.ELLIPSIS.length();
         last.text.setLength(last.text.offsetByCodePoints(end, -1));
      }
   }

   // drops trailing whitespace and the empty pieces it leaves
   private static void trimEnd(List<Piece> line) {
      while(!line.isEmpty()) {
         StringBuilder text = line.get(line.size() - 1).text;
         int end = text.length();

         while(end > 0 && Character.isWhitespace(text.charAt(end - 1))) {
            end--;
         }

         text.setLength(end);

         if(end > 0) {
            return;
         }

         line.remove(line.size() - 1);
      }
   }

   private static float width(List<Piece> line, TextMeasurer m) {
      float width = 0;

      for(Piece piece : line) {
         width += m.width(piece.text.toString(), piece.font);
      }

      return width;
   }

   // the text of a line in one font
   private static final class Piece {
      Piece(String text, Font font) {
         this.text = new StringBuilder(text);
         this.font = font;
      }

      final StringBuilder text;
      final Font font;
   }

   // greedy wrap at spaces; a word wider than the line breaks between letters
   private static final class Wrapper {
      Wrapper(int width, TextMeasurer m) {
         this.width = width;
         this.m = m;
      }

      void newLine() {
         line = new ArrayList<>();
         lines.add(line);
         pending = null;
      }

      void add(String text, Font font) {
         int i = 0;

         while(i < text.length()) {
            boolean space = Character.isWhitespace(text.charAt(i));
            int end = i;

            while(end < text.length() && Character.isWhitespace(text.charAt(end)) == space) {
               end++;
            }

            String token = text.substring(i, end);
            i = end;

            if(space) {
               // a line starts with no space
               if(!line.isEmpty()) {
                  pending = pending == null ? new Piece(token, font) : pending;
               }
            }
            else {
               addWord(token, font);
            }
         }
      }

      private void addWord(String word, Font font) {
         if(!line.isEmpty()) {
            if(fits(pending, word, font)) {
               append(pending);
               append(new Piece(word, font));
               pending = null;
               return;
            }

            newLine();
         }

         pending = null;

         // the line is empty: the longest prefix that fits, at least one letter
         while(!word.isEmpty()) {
            int n = prefix(word, font);
            append(new Piece(word.substring(0, n), font));
            word = word.substring(n);

            if(!word.isEmpty()) {
               newLine();
            }
         }
      }

      private int prefix(String word, Font font) {
         int n = word.offsetByCodePoints(0, 1);

         while(n < word.length()) {
            int next = word.offsetByCodePoints(n, 1);

            if(m.width(word.substring(0, next), font) > width) {
               break;
            }

            n = next;
         }

         return n;
      }

      private boolean fits(Piece space, String word, Font font) {
         List<Piece> copy = new ArrayList<>();

         for(Piece piece : line) {
            copy.add(new Piece(piece.text.toString(), piece.font));
         }

         merge(copy, space);
         merge(copy, new Piece(word, font));
         return RichTitleFootnote.width(copy, m) <= width;
      }

      private void append(Piece piece) {
         merge(line, piece);
      }

      private static void merge(List<Piece> pieces, Piece piece) {
         if(piece == null) {
            return;
         }

         Piece last = pieces.isEmpty() ? null : pieces.get(pieces.size() - 1);

         if(last != null && last.font.equals(piece.font)) {
            last.text.append(piece.text);
         }
         else {
            pieces.add(new Piece(piece.text.toString(), piece.font));
         }
      }

      private final int width;
      private final TextMeasurer m;
      private final List<List<Piece>> lines = new ArrayList<>();
      private List<Piece> line;
      // the space before the next word, dropped where the line breaks
      private Piece pending;
   }

   private static final int MIN_SIZE = 9;
}
