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
package inetsoft.report;

import java.awt.Color;
import java.awt.geom.*;
import java.util.*;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * What the pages of an uncompressed PDF written by {@link PDFPrinter} draw, in the printer's own
 * coordinates (from the page's top left, y down). Reading fails on content that is not balanced
 * or that builds a path inside a text object.
 */
public final class PdfContent {
   /**
    * A text operator.
    * @param spacing the letter spacing in force.
    * @param clip    the bounds of the clip in force, or null for none.
    */
   public record Text(String text, double x, double baseline, double size, double spacing,
                      Color color, float alpha, Rectangle2D clip)
   {
   }

   /**
    * A filled or stroked path, by the bounds of its points.
    */
   public record Path(Rectangle2D bounds, Color color, float alpha, Rectangle2D clip) {
   }

   /**
    * @param pdf the PDF's bytes as ISO-8859-1 text.
    */
   public PdfContent(String pdf) {
      Map<String, Float> alphas = extGStateAlphas(pdf);
      Matcher pages = PAGE.matcher(pdf);
      assertTrue(pages.find(), "precondition: an uncompressed page");

      do {
         read(pages.group(1), alphas);
      }
      while(pages.find());
   }

   public List<Text> texts() {
      return texts;
   }

   public List<Path> fills() {
      return fills;
   }

   /**
    * @return the outline of every fill, in the order of {@link #fills}.
    */
   public List<Path2D> fillShapes() {
      return fillShapes;
   }

   public List<Path> strokes() {
      return strokes;
   }

   /**
    * @return the fill alpha in force at each image, in order.
    */
   public List<Float> imageAlphas() {
      return imageAlphas;
   }

   /**
    * @return the text of every text operator, in order.
    */
   public String text() {
      StringBuilder all = new StringBuilder();
      texts.forEach(t -> all.append(t.text()));
      return all.toString();
   }

   /**
    * @return the operator a text starts with; the text may go on in the operators after it.
    */
   public Text find(String text) {
      for(int i = 0; i < texts.size(); i++) {
         StringBuilder joined = new StringBuilder();

         for(int j = i; j < texts.size() && joined.length() < text.length(); j++) {
            joined.append(texts.get(j).text());
         }

         if(joined.toString().startsWith(text)) {
            return texts.get(i);
         }
      }

      throw new AssertionError("no text \"" + text + "\" in " + texts);
   }

   /**
    * @return the fills in the colour.
    */
   public List<Path> fills(Color color) {
      return fills.stream().filter(f -> color.equals(f.color())).toList();
   }

   private void read(String content, Map<String, Float> alphas) {
      Deque<State> saved = new ArrayDeque<>();
      State state = new State();
      List<Object> args = new ArrayList<>();
      Rectangle2D path = null;
      Path2D outline = new Path2D.Double();
      boolean text = false;
      boolean clipping = false;
      int marks = 0;
      double height = Double.NaN;
      double[] at = null;
      Matcher tokens = TOKEN.matcher(content);

      while(tokens.find()) {
         String token = tokens.group();
         char c = token.charAt(0);

         if(c == '(' || c == '<' && !token.equals("<<") || c == '/' || c == '[') {
            args.add(token);
            continue;
         }
         else if(NUMBER.matcher(token).matches()) {
            args.add(Double.parseDouble(token));
            continue;
         }

         switch(token) {
         case "q" -> saved.push(state.copy());
         case "Q" -> {
            assertFalse(saved.isEmpty(), "a restore without a save");
            state = saved.pop();
         }
         case "cm" -> {
            double[] m = numbers(args, 6);

            if(Double.isNaN(height)) {
               // the first matrix puts the origin at the page's top
               height = m[5];
            }

            state.matrix.concatenate(new AffineTransform(m));
         }
         case "gs" -> {
            state.alpha = alphas.get(((String) args.get(args.size() - 1)).substring(1));
         }
         case "g" -> {
            float v = (float) numbers(args, 1)[0];
            state.color = new Color(v, v, v);
         }
         case "rg" -> {
            double[] v = numbers(args, 3);
            state.color = new Color((float) v[0], (float) v[1], (float) v[2]);
         }
         case "BT" -> {
            assertFalse(text, "a text object in a text object");
            text = true;
         }
         case "ET" -> {
            assertTrue(text, "the end of no text object");
            text = false;
         }
         case "Tf" -> state.size = numbers(args, 1)[0];
         case "Tc" -> state.spacing = numbers(args, 1)[0];
         case "Tm" -> at = numbers(args, 6);
         case "Tj" -> {
            assertTrue(text, "text outside a text object");
            Point2D p = point(state, height, at[4], at[5]);
            texts.add(new Text(string((String) args.get(args.size() - 1)), p.getX(), p.getY(),
                               state.size, state.spacing, state.color, state.alpha, state.clip));
         }
         case "m", "l", "c", "v", "re" -> {
            assertFalse(text, "a path in a text object, at \"" +
               content.substring(Math.max(0, tokens.start() - 80), tokens.end()) + "\"");
            double[] v = args.stream().filter(Double.class::isInstance)
               .mapToDouble(Double.class::cast).toArray();

            if("re".equals(token)) {
               v = new double[] { v[0], v[1], v[0] + v[2], v[1] + v[3] };
            }

            append(outline, token, v, state, height);

            for(int i = 0; i < v.length; i += 2) {
               Point2D p = point(state, height, v[i], v[i + 1]);

               if(path == null) {
                  path = new Rectangle2D.Double(p.getX(), p.getY(), 0, 0);
               }
               else {
                  path.add(p);
               }
            }
         }
         case "h" -> outline.closePath();
         case "W", "W*" -> clipping = true;
         case "n", "f", "f*", "S", "s" -> {
            assertNotNull(path, "\"" + token + "\" without a path");

            if(clipping) {
               state.clip = state.clip == null ? path : state.clip.createIntersection(path);
            }
            else if(token.startsWith("f")) {
               fills.add(new Path(path, state.color, state.alpha, state.clip));
               outline.setWindingRule("f*".equals(token) ? Path2D.WIND_EVEN_ODD :
                                         Path2D.WIND_NON_ZERO);
               fillShapes.add(outline);
            }
            else if(!"n".equals(token)) {
               strokes.add(new Path(path, state.color, state.alpha, state.clip));
            }

            clipping = false;
            path = null;
            outline = new Path2D.Double();
         }
         case "Do" -> imageAlphas.add(state.alpha);
         case "BDC", "BMC" -> marks++;
         case "EMC" -> marks--;
         default -> {
         }
         }

         args.clear();
      }

      assertTrue(saved.isEmpty(), "every saved state is restored: " + saved.size());
      assertFalse(text, "the last text object is ended");
      assertEquals(0, marks, "marked content is balanced");
   }

   private static void append(Path2D outline, String token, double[] v, State state,
                              double height)
   {
      Point2D[] p = new Point2D[v.length / 2];

      for(int i = 0; i < p.length; i++) {
         p[i] = point(state, height, v[2 * i], v[2 * i + 1]);
      }

      switch(token) {
      case "m" -> outline.moveTo(p[0].getX(), p[0].getY());
      case "l" -> outline.lineTo(p[0].getX(), p[0].getY());
      case "c" -> outline.curveTo(p[0].getX(), p[0].getY(), p[1].getX(), p[1].getY(),
                                  p[2].getX(), p[2].getY());
      case "v" -> outline.curveTo(outline.getCurrentPoint().getX(),
                                  outline.getCurrentPoint().getY(), p[0].getX(), p[0].getY(),
                                  p[1].getX(), p[1].getY());
      default -> {
         Rectangle2D box = new Rectangle2D.Double(p[0].getX(), p[0].getY(), 0, 0);
         box.add(p[1]);
         outline.append(box, false);
      }
      }
   }

   private static Point2D point(State state, double height, double x, double y) {
      Point2D p = state.matrix.transform(new Point2D.Double(x, y), null);
      return new Point2D.Double(p.getX(), height - p.getY());
   }

   private static double[] numbers(List<Object> args, int count) {
      return args.subList(args.size() - count, args.size()).stream()
         .mapToDouble(Double.class::cast).toArray();
   }

   // the character codes of a literal or hex string
   private static String string(String token) {
      StringBuilder text = new StringBuilder();

      if(token.charAt(0) == '<') {
         for(int i = 1; i + 1 < token.length() - 1; i += 2) {
            text.append((char) Integer.parseInt(token.substring(i, i + 2), 16));
         }

         return text.toString();
      }

      for(int i = 1; i < token.length() - 1; i++) {
         char c = token.charAt(i);

         if(c == '\\') {
            Matcher octal = OCTAL.matcher(token).region(i + 1, token.length() - 1);

            if(octal.lookingAt()) {
               text.append((char) Integer.parseInt(octal.group(), 8));
               i += octal.group().length();
               continue;
            }

            c = token.charAt(++i);
         }

         text.append(c);
      }

      return text.toString();
   }

   // each ExtGState name of the page and its fill alpha; GS1 is the opaque default
   private static Map<String, Float> extGStateAlphas(String pdf) {
      Map<String, Float> byObject = new HashMap<>();
      Matcher objects = Pattern.compile("(\\d+) 0 obj\\s*<<\\s*/Type /ExtGState\\s*/ca ([0-9.]+)")
         .matcher(pdf);

      while(objects.find()) {
         byObject.put(objects.group(1), Float.parseFloat(objects.group(2)));
      }

      Map<String, Float> byName = new HashMap<>();
      byName.put("GS1", 1f);
      Matcher names = Pattern.compile("/(GS\\d+) (\\d+) 0 R").matcher(pdf);

      while(names.find()) {
         Float alpha = byObject.get(names.group(2));

         if(alpha != null) {
            byName.put(names.group(1), alpha);
         }
      }

      return byName;
   }

   private static final class State {
      private State copy() {
         State copy = new State();
         copy.matrix = new AffineTransform(matrix);
         copy.color = color;
         copy.alpha = alpha;
         copy.size = size;
         copy.spacing = spacing;
         copy.clip = clip;
         return copy;
      }

      private AffineTransform matrix = new AffineTransform();
      private Color color = Color.BLACK;
      private Float alpha = 1f;
      private double size;
      private double spacing;
      private Rectangle2D clip;
   }

   private final List<Text> texts = new ArrayList<>();
   private final List<Path> fills = new ArrayList<>();
   private final List<Path2D> fillShapes = new ArrayList<>();
   private final List<Path> strokes = new ArrayList<>();
   private final List<Float> imageAlphas = new ArrayList<>();

   // a page's content starts with the default state
   private static final Pattern PAGE =
      Pattern.compile("[^d]stream\\s+(BX /GS1 gs EX.*?)endstream", Pattern.DOTALL);
   private static final Pattern TOKEN = Pattern.compile(
      "\\((?:[^()\\\\]|\\\\.)*+\\)|<<|>>|<[0-9A-Fa-f]*>|\\[[^\\]]*\\]|/[^\\s/<>\\[\\]()]+|" +
      "[^\\s/<>\\[\\]()]+", Pattern.DOTALL);
   private static final Pattern NUMBER = Pattern.compile("[-+]?[0-9]*\\.?[0-9]+(?:E-?\\d+)?");
   private static final Pattern OCTAL = Pattern.compile("[0-7]{1,3}");
}
