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
package inetsoft.web.composer.vs.richtitle;

import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleEvaluationTest {
   @Test
   void aSingleTextRunIsNotEvaluated() throws Exception {
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      String value = RichTitleEvaluation.plainValue(box, "Chart1", titleOf(new TextRun("r", "=x")),
                                                    new VSCompositeFormat());

      assertEquals("=x", value);
      verify(box, never()).executeDynamicValues(any(), any());
   }

   @Test
   void aSingleBadgeIsEvaluated() throws Exception {
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      BadgeRun badge = new BadgeRun("b", "OK");
      badge.setLeading(SymbolShape.UP);
      String value = RichTitleEvaluation.plainValue(box, "Chart1", titleOf(badge),
                                                    new VSCompositeFormat());

      assertEquals("up OK", value);
      verify(box, atLeastOnce()).executeDynamicValues(eq("Chart1"), any());
   }

   private static RichTitle titleOf(TitleRun run) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.AUTO, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(run);
      title.getCells().add(cell);
      return title;
   }
}
