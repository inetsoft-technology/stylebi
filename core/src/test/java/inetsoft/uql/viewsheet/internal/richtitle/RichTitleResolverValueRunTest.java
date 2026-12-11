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

import inetsoft.report.StyleFont;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.XConstants;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Font;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;



@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleResolverValueRunTest {
   private static VSCompositeFormat format(int size, float scale) {
      VSCompositeFormat fmt = new VSCompositeFormat();
      fmt.getUserDefinedFormat().setFont(new StyleFont("Dialog", Font.PLAIN, size));
      fmt.setRScaleFont(scale);
      return fmt;
   }

   private static RunContent content(TitleRun run, VSCompositeFormat fmt) {
      RichTitle rt = new RichTitle();
      rt.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      rt.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(run);
      rt.getCells().add(cell);
      Map<String, RunContent> map = RichTitleResolver.content(rt, fmt, false);
      return map.get(run.getId());
   }

   private static TextRun valueRun() {
      TextRun run = new TextRun("r1", "=script");
      run.getValue().setRValue(4823117);
      run.setFormat(new XFormatInfo(XConstants.DECIMAL_FORMAT, "$#,##0"));
      run.setValueRun(true);
      return run;
   }

   @Test
   void aValueRunCarriesItsTextCompactTextAndFloor() {
      RunContent c = content(valueRun(), format(12, 1f));
      assertTrue(c.isValueRun());
      assertEquals("$4,823,117", c.getText());
      assertEquals("$4.82M", c.getCompactText());
      assertEquals(12f, c.getFloor(), 0.001f);
   }

   @Test
   void theFloorIsAtLeastTenPixels() {
      assertEquals(10f, content(valueRun(), format(8, 1f)).getFloor(), 0.001f);
   }

   @Test
   void theFloorFollowsTheFontScale() {
      assertEquals(8.8f, content(valueRun(), format(11, 0.8f)).getFloor(), 0.001f);
   }

   @Test
   void aBadgeIsNeverAValueRun() {
      BadgeRun badge = new BadgeRun("b1", "OK");
      badge.setValueRun(true);
      assertFalse(content(badge, format(12, 1f)).isValueRun());
   }

   @Test
   void anUnmarkedRunHasNoCompactTextOrFloor() {
      TextRun run = valueRun();
      run.setValueRun(false);
      RunContent c = content(run, format(12, 1f));
      assertFalse(c.isValueRun());
      assertNull(c.getCompactText());
      assertEquals(0f, c.getFloor(), 0f);
   }

   @Test
   void contentsWithTheSameFieldsAreEqual() {
      Font font = new Font("Dialog", Font.PLAIN, 12);
      RunContent a = RunContent.value("$4,823,117", "$4.82M", font, Color.BLACK, 12f);
      RunContent b = RunContent.value("$4,823,117", "$4.82M", font, Color.BLACK, 12f);
      assertEquals(a, b);
      assertEquals(a.hashCode(), b.hashCode());
      assertNotEquals(a, RunContent.value("$4,823,117", "$4.8M", font, Color.BLACK, 12f));
      assertNotEquals(a, RunContent.value("$4,823,117", "$4.82M", font, Color.BLACK, 10f));
   }
}
