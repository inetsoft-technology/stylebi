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

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.ConditionList;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.AssetCondition;
import inetsoft.uql.asset.ExpressionValue;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.TitleInfo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;

import static org.junit.jupiter.api.Assertions.*;

/**
 * An assembly rename rewrites a progress run's value, target, Driver and rule thresholds
 * exactly as it rewrites a text run's.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleProgressRenameTest {
   private static final String[] FORMS = {
      "=Text1.value", "=Text1.value * 2 + Text1.value", "$(Text1)", "='Text1: ' + Text1.value" };

   @Test
   void valueTargetAndDriverRenameAsATextRunsValueDoes() {
      for(String form : FORMS) {
         ProgressRun bar = new ProgressRun("p", form, form);
         bar.setDriver(form);
         TextRun text = new TextRun("t", form);
         RichTitle title = title(text, bar);

         title.renameDepended("Text1", "Revenue", new Viewsheet());

         String renamed = text.getValue().getDValue();
         assertNotEquals(form, renamed, "premise: the text run's value is renamed");
         assertEquals(renamed, bar.getValue().getDValue(), form);
         assertEquals(renamed, bar.getTarget().getDValue(), form);
         assertEquals(renamed, bar.getDriver().getDValue(), form);
      }
   }

   @Test
   void aRuleThresholdRenames() {
      ProgressRun bar = new ProgressRun("p", "72", "100");
      RunHighlight rule = RichTitleRuleFixtures.rule("Hot", XSchema.DOUBLE,
                                                     XCondition.GREATER_THAN, 0.0);
      ExpressionValue threshold = new ExpressionValue();
      threshold.setType(ExpressionValue.JAVASCRIPT);
      threshold.setExpression("Text1.value / 100");
      condition(rule).setValue(0, threshold);
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight("Hot", rule);
      bar.setHighlightGroup(group);

      title(bar).renameDepended("Text1", "Revenue", new Viewsheet());

      assertEquals("Revenue.value / 100",
                   ((ExpressionValue) condition(rule).getValue(0)).getExpression());
   }

   @Test
   void literalsAndOtherFieldsAreLeftAlone() {
      ProgressRun bar = new ProgressRun("p", "72", "Text1");
      bar.setBarWidth(120);
      bar.setBarHeight(12);
      bar.setForeground(RunColor.fixed(new Color(0xAA3300)));
      bar.setTrack(RunColor.tone(Tone.NEUTRAL));
      bar.setNullText("Text1 is missing");
      bar.setHideWhenEmpty(true);
      ProgressRun before = bar.clone();

      title(bar).renameDepended("Text1", "Revenue", new Viewsheet());

      assertEquals("72", bar.getValue().getDValue());
      assertEquals("Text1", bar.getTarget().getDValue());
      assertNull(bar.getDriver(), "no Driver is made");
      assertEquals(before, bar);
   }

   @Test
   void aTitleInfoReachesItsBars() {
      TitleInfo info = new TitleInfo();
      info.setTitleValue("Quota");
      ProgressRun bar = new ProgressRun("p", "=Text1.value", "=Text1.value * 2");
      info.setRichTitle(title(bar));

      info.renameDepended("Text1", "Revenue", new Viewsheet());

      ProgressRun stored = (ProgressRun) info.getRichTitle().getRuns().get(0);
      assertEquals("=Revenue.value", stored.getValue().getDValue());
      assertEquals("=Revenue.value * 2", stored.getTarget().getDValue());
   }

   private static AssetCondition condition(RunHighlight rule) {
      ConditionList list = rule.getConditionGroup().getConditionList();
      return (AssetCondition) list.getXCondition(0);
   }

   private static RichTitle title(TitleRun... runs) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().addAll(java.util.Arrays.asList(runs));
      title.getCells().add(cell);
      return title;
   }
}
