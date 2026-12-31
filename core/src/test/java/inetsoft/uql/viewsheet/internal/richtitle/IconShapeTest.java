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

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The closed icon list: every name has its own outline, which every output draws the same.
 */
@Tag("core")
class IconShapeTest {
   private static final Color INK = new Color(0x0490FF);
   // pixels per grid unit
   private static final int ZOOM = 4;

   // stored in viewsheets: a name may be added, never changed or removed
   @Test
   void theNamesAreFrozen() {
      assertEquals(
         "mail message phone headset bell clock calendar coin currency-dollar credit-card " +
         "receipt percentage user users user-plus shopping-cart package truck building-store " +
         "tag star heart thumb-up trophy flag target circle-check circle-x alert-triangle " +
         "info-circle lock eye click world briefcase bolt gauge chart-bar file-text " +
         "clipboard-check",
         String.join(" ", Arrays.stream(IconShape.values()).map(IconShape::getName).toList()));
   }

   @Test
   void aNameIsMatchedExactly() {
      for(IconShape shape : IconShape.values()) {
         assertSame(shape, IconShape.of(shape.getName()));
         assertNull(IconShape.of(shape.name()), shape.name());
      }

      for(String name : new String[] { null, "", "rocket", "user_plus", " mail", "../x" }) {
         assertNull(IconShape.of(name), name);
      }
   }

   @Test
   void theResourceHoldsTheseIconsOnly() throws Exception {
      Properties paths = new Properties();

      try(InputStream in = IconShape.class.getResourceAsStream("icons.properties")) {
         paths.load(new InputStreamReader(in, StandardCharsets.UTF_8));
      }

      assertEquals(new TreeSet<>(Arrays.stream(IconShape.values()).map(IconShape::getName)
                                    .toList()), new TreeSet<>(paths.stringPropertyNames()));
   }

   // each time, as an exception and not as an Error
   @Test
   void aBrokenResourceIsNamed() throws Exception {
      for(String content : new String[] { null, "", "bell=M0 0Z" }) {
         Object mail = Arrays.stream(new BrokenBuild(content).loadClass(IconShape.class.getName())
            .getEnumConstants()).filter(icon -> "MAIL".equals(icon.toString())).findFirst()
            .orElseThrow();

         for(int i = 0; i < 2; i++) {
            Throwable thrown = assertThrows(
               InvocationTargetException.class,
               () -> mail.getClass().getMethod("outline").invoke(mail)).getCause();
            assertInstanceOf(IllegalStateException.class, thrown);
            assertTrue(thrown.getMessage().contains("icons.properties"), thrown.getMessage());
         }
      }
   }

   // loads the icons again, with another resource
   private static final class BrokenBuild extends ClassLoader {
      BrokenBuild(String content) {
         super(IconShape.class.getClassLoader());
         this.content = content;
      }

      @Override
      protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
         if(!name.equals(IconShape.class.getName())) {
            return super.loadClass(name, resolve);
         }

         Class<?> loaded = findLoadedClass(name);

         if(loaded != null) {
            return loaded;
         }

         try(InputStream in = IconShape.class.getResourceAsStream("IconShape.class")) {
            byte[] bytes = in.readAllBytes();
            return defineClass(name, bytes, 0, bytes.length);
         }
         catch(IOException ex) {
            throw new ClassNotFoundException(name, ex);
         }
      }

      @Override
      public InputStream getResourceAsStream(String name) {
         return content == null ? null :
            new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
      }

      private final String content;
   }

   @Test
   void everyOutlineIsMovesLinesAndCubicsInsideTheGrid() {
      for(IconShape shape : IconShape.values()) {
         assertTrue(shape.svgPath().matches(
            "(M-?[\\d.]+ -?[\\d.]+(L-?[\\d.]+ -?[\\d.]+|C-?[\\d.]+( -?[\\d.]+){5})+Z)+"),
                    shape.getName());
         Shape outline = shape.outline();
         assertTrue(new Rectangle2D.Double(0, 0, 24, 24).contains(outline.getBounds2D()),
                    shape + " " + outline.getBounds2D());
         assertEquals(shape.svgPath(), SymbolShape.svgPath(outline), "all of the path is read");
      }
   }

   @Test
   void everyIconIsVisibleAndCentred() {
      for(IconShape shape : IconShape.values()) {
         int ink = mask(shape.outline(), PathIterator.WIND_NON_ZERO).cardinality();
         double share = ink / Math.pow(24 * ZOOM, 2);
         assertTrue(share > 0.02 && share < 0.95, shape + " " + share);
         Rectangle2D bounds = shape.outline().getBounds2D();
         assertEquals(12, bounds.getCenterX(), 2, shape + " across");
         assertEquals(12, bounds.getCenterY(), 2, shape + " down");
      }
   }

   @Test
   void noTwoIconsLookAlike() {
      Map<IconShape, BitSet> masks = new EnumMap<>(IconShape.class);

      for(IconShape shape : IconShape.values()) {
         masks.put(shape, mask(shape.outline(), PathIterator.WIND_NON_ZERO));
      }

      for(IconShape a : IconShape.values()) {
         for(IconShape b : IconShape.values()) {
            if(a.compareTo(b) < 0) {
               BitSet differ = (BitSet) masks.get(a).clone();
               differ.xor(masks.get(b));
               BitSet either = (BitSet) masks.get(a).clone();
               either.or(masks.get(b));
               assertTrue(differ.cardinality() >= 0.1 * either.cardinality(), a + " " + b);
            }
         }
      }
   }

   // PowerPoint picks its own fill rule
   @Test
   void bothFillRulesDrawTheSame() {
      for(IconShape shape : IconShape.values()) {
         BitSet mask = mask(shape.outline(), PathIterator.WIND_NON_ZERO);
         int ink = mask.cardinality();
         mask.xor(mask(shape.outline(), PathIterator.WIND_EVEN_ODD));
         assertTrue(mask.cardinality() <= 0.01 * ink, shape + " " + mask.cardinality());
      }
   }

   @Test
   void aRingIsHollowAndRoundOnEverySide() {
      Shape ring = IconShape.INFO_CIRCLE.outline();

      for(int angle = 0; angle < 360; angle += 15) {
         double x = Math.cos(Math.toRadians(angle));
         double y = Math.sin(Math.toRadians(angle));
         assertTrue(ring.contains(12 + 9 * x, 12 + 9 * y), "on the ring at " + angle);
         assertFalse(ring.contains(12 + 7 * x, 12 + 7 * y), "inside the ring at " + angle);
         assertFalse(ring.contains(12 + 10.5 * x, 12 + 10.5 * y), "outside at " + angle);
      }
   }

   @Test
   void aPlainIconFillsItsBox() {
      for(int size : new int[] { 8, 16, 24, 64 }) {
         IconGlyph icon = IconGlyph.of(IconShape.MAIL, size, false, INK, false);
         assertEquals(size, icon.box());
         assertNull(icon.tint());
         List<ResolvedShape> shapes = icon.shapes(INK);
         assertEquals(1, shapes.size());
         assertEquals(INK, shapes.get(0).color());
         Rectangle2D grid = IconShape.MAIL.outline().getBounds2D();
         Rectangle2D drawn = shapes.get(0).shape().getBounds2D();
         assertEquals(grid.getX() * size / 24, drawn.getX(), 0.01);
         assertEquals(grid.getY() * size / 24, drawn.getY(), 0.01);
         assertEquals(grid.getMaxX() * size / 24, drawn.getMaxX(), 0.01);
         assertEquals(grid.getMaxY() * size / 24, drawn.getMaxY(), 0.01);
      }
   }

   @Test
   void aCircleLiesUnderTheGlyphAndAroundIt() {
      IconGlyph light = IconGlyph.of(IconShape.MAIL, 16, true, INK, false);
      assertEquals(26, light.box());
      assertEquals(new Color(0x04, 0x90, 0xFF, 31), light.tint(), "12 %");
      assertEquals(new Color(0x04, 0x90, 0xFF, 46),
                   IconGlyph.of(IconShape.MAIL, 16, true, INK, true).tint(), "18 %");

      for(IconShape shape : IconShape.values()) {
         for(int size : new int[] { 8, 16, 24, 64 }) {
            IconGlyph icon = IconGlyph.of(shape, size, true, INK, false);
            List<ResolvedShape> shapes = icon.shapes(INK);
            assertEquals(List.of(icon.tint(), INK),
                         shapes.stream().map(ResolvedShape::color).toList());
            assertEquals(new Rectangle2D.Double(0, 0, icon.box(), icon.box()),
                         shapes.get(0).shape().getBounds2D());
            Area outside = new Area(shapes.get(1).shape());
            // a hair wider, as the circle is curves
            outside.subtract(new Area(
               new Ellipse2D.Double(-0.1, -0.1, icon.box() + 0.2, icon.box() + 0.2)));
            assertTrue(outside.isEmpty(), shape + " leaves its circle at " + size);
         }
      }
   }

   private static BitSet mask(Shape outline, int rule) {
      Path2D path = new Path2D.Double(outline);
      path.setWindingRule(rule);
      int side = 24 * ZOOM;
      BufferedImage img = new BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = img.createGraphics();
      g.scale(ZOOM, ZOOM);
      g.fill(path);
      g.dispose();
      BitSet mask = new BitSet(side * side);

      for(int i = 0; i < side * side; i++) {
         mask.set(i, img.getRGB(i % side, i / side) >>> 24 != 0);
      }

      return mask;
   }
}
