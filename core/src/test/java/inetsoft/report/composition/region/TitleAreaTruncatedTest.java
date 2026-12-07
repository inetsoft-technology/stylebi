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
package inetsoft.report.composition.region;

import inetsoft.graph.guide.VLabel;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83488 criterion 21: the tooltip of a cut title shows the full text, so the area is
 * "truncated" when its bounds are smaller than the text, and not otherwise.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class TitleAreaTruncatedTest {
   private static final String TEXT = "Total revenue measured across every region";

   @Test
   void aWidthCutTitleIsTruncatedWithTheFullName() {
      VLabel title = label(TEXT);
      double pw = title.getPreferredWidth();
      title.setBounds(0, 0, pw / 2, title.getPreferredHeight());

      TitleArea area = area(title);

      assertTrue(truncated(area));
      assertEquals(TEXT, area.getChartAreaInfo().getProperty("titlename"));
   }

   @Test
   void anUncutTitleIsNotTruncated() {
      VLabel title = label(TEXT);
      title.setBounds(0, 0, title.getPreferredWidth(), title.getPreferredHeight());

      assertFalse(truncated(area(title)));
   }

   @Test
   void anUncutMultiLineBlockThatFitsIsNotTruncated() {
      VLabel title = label("first line\nsecond line");
      title.setBounds(0, 0, title.getPreferredWidth(), title.getPreferredHeight());

      assertFalse(truncated(area(title)));
   }

   @Test
   void aHeightClampedBlockIsTruncated() {
      VLabel title = label("first line\nsecond line\nthird line");
      title.setBounds(0, 0, title.getPreferredWidth(), title.getPreferredHeight() / 2);

      assertTrue(truncated(area(title)));
   }

   // the bounds keep the fraction (the label keeps floats), a width rounded to whole pixels
   // could flip the flag
   @Test
   void theBoundsAreNotRounded() {
      VLabel title = label(TEXT);
      double w = title.getPreferredWidth() - 0.4;
      title.setBounds(0, 0, w, title.getPreferredHeight());

      assertEquals(w, title.getBounds().getWidth(), 1e-4);
   }

   private static VLabel label(String text) {
      VLabel title = new VLabel(text);
      title.setEllipsis(true);
      return title;
   }

   private static TitleArea area(VLabel title) {
      Rectangle2D bounds = title.getBounds();
      return new TitleArea(title, "y", 0, new AffineTransform(), bounds);
   }

   private static boolean truncated(TitleArea area) {
      try {
         java.lang.reflect.Field field = TitleArea.class.getDeclaredField("truncated");
         field.setAccessible(true);
         return field.getBoolean(area);
      }
      catch(ReflectiveOperationException ex) {
         throw new AssertionError(ex);
      }
   }
}
