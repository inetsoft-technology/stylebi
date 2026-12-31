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
import inetsoft.uql.XCondition;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.DynamicValue;
import inetsoft.uql.viewsheet.VSAssembly;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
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
      String value = RichTitleEvaluation.plainValue(box, chart(), titleOf(new TextRun("r", "=x")),
                                                    new VSCompositeFormat());

      assertEquals("=x", value);
      verify(box, never()).executeDynamicValues(anyString(), any());
   }

   @Test
   void aSingleBadgeIsEvaluated() throws Exception {
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      BadgeRun badge = new BadgeRun("b", "OK");
      badge.setLeading(SymbolShape.UP);
      String value = RichTitleEvaluation.plainValue(box, chart(), titleOf(badge),
                                                    new VSCompositeFormat());

      assertEquals("up OK", value);
      verify(box, atLeastOnce()).executeDynamicValues(eq("Chart1"), any());
   }

   @Test
   void evaluateRunsThenMatches() throws Exception {
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      // runs "=2" as the chart's scope would
      doAnswer(call -> {
         List<DynamicValue> values = call.getArgument(1);
         values.stream().filter(v -> "=2".equals(v.getDValue())).forEach(v -> v.setRValue(2));
         return null;
      }).when(box).executeDynamicValues(anyString(), any());
      doCallRealMethod().when(box).matchRichTitle(any(), any());
      TextRun run = new TextRun("r", "x");
      run.setDriver("=2");
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight("Up", RichTitleRuleFixtures.rule("Up", XSchema.DOUBLE,
                                                         XCondition.GREATER_THAN, 1.0));
      run.setHighlightGroup(group);
      RichTitle title = titleOf(run);

      RichTitleEvaluation.evaluate(box, chart(), title.getDynamicValues(), title);

      assertEquals("Up", run.getMatchName());
   }

   @Test
   void aTitleWithoutRulesIsNotMatched() throws Exception {
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      doCallRealMethod().when(box).matchRichTitle(any(), any());
      RichTitle title = titleOf(new TextRun("r", "=x"));

      RichTitleEvaluation.evaluate(box, chart(), title.getDynamicValues(), title);
      RichTitleEvaluation.evaluate(box, chart(), title.getDynamicValues(), null);

      verify(box, never()).getConditionAssetQuerySandbox(any());
      verify(box, never()).getAllVariables();
   }

   private static VSAssembly chart() {
      VSAssembly chart = mock(VSAssembly.class);
      when(chart.getAbsoluteName()).thenReturn("Chart1");
      return chart;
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
