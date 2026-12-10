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
import inetsoft.uql.viewsheet.VSCompositeFormat;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Font;

import static org.junit.jupiter.api.Assertions.assertEquals;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleResolverScaleTest {
   private static int runHeight(float scale) {
      RichTitle rt = new RichTitle();
      rt.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      rt.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      TextRun run = new TextRun("r1", "Revenue");
      run.setFont(new StyleFont("Dialog", Font.PLAIN, 20));
      cell.getRuns().add(run);
      rt.getCells().add(cell);
      VSCompositeFormat fmt = new VSCompositeFormat();
      fmt.setRScaleFont(scale);
      ResolvedRichTitle resolved =
         RichTitleResolver.resolve(rt, fmt, null, 400, 0, 0, new FakeTextMeasurer());
      return resolved.getCells().get(0).getLines().get(0).getRuns().get(0).getHeight();
   }

   @Test
   void anExplicitRunFontScalesWithTheLayout() {
      assertEquals(14, runHeight(0.5f));
   }

   @Test
   void anUnscaledFormatKeepsTheRunFont() {
      assertEquals(24, runHeight(1f));
   }
}
