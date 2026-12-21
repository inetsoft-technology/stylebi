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

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleRenameTest {
   @Test
   void renameReachesEveryField() {
      TextRun text = new TextRun("r1", "=Text1.value + 1");
      text.setDriver("=Text1.value");
      BadgeRun badge = new BadgeRun("r2", "$(Text1)");
      badge.setLeadingDriver("=Text1.value - 2");
      SymbolRun symbol = new SymbolRun("r3", SymbolShape.INFO);
      symbol.setTooltipValue("='About ' + Text1.value");
      TextRun ruled = new TextRun("r4", "Literal Text1");
      RunHighlight rule = RichTitleRuleFixtures.rule("Hot", XSchema.DOUBLE, XCondition.GREATER_THAN,
                                                     0.0);
      ExpressionValue threshold = new ExpressionValue();
      threshold.setType(ExpressionValue.JAVASCRIPT);
      threshold.setExpression("Text1.value");
      condition(rule).setValue(0, threshold);
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight("Hot", rule);
      ruled.setHighlightGroup(group);

      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(text);
      cell.getRuns().add(badge);
      cell.getRuns().add(symbol);
      cell.getRuns().add(ruled);
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      title.getCells().add(cell);
      title.setAltTextValue("=Text1.value");

      title.renameDepended("Text1", "Revenue", new Viewsheet());

      assertEquals("=Revenue.value + 1", text.getValue().getDValue());
      assertEquals("=Revenue.value", text.getDriver().getDValue());
      assertEquals("$(Revenue)", badge.getValue().getDValue());
      assertEquals("=Revenue.value - 2", badge.getLeadingDriver().getDValue());
      assertEquals("='About ' + Revenue.value", symbol.getTooltip().getDValue());
      assertEquals("=Revenue.value", title.getAltTextValue());
      assertEquals("Revenue.value",
                   ((ExpressionValue) condition(rule).getValue(0)).getExpression());
      assertEquals("Literal Text1", ruled.getValue().getDValue());
   }

   @Test
   void renameReachesTheBoxDriverAndRules() {
      CellBox box = new CellBox();
      box.setId("r9");
      box.setDriver("=Text1.value");
      RunHighlight rule = RichTitleRuleFixtures.rule("Hot", XSchema.DOUBLE, XCondition.GREATER_THAN,
                                                     0.0);
      ExpressionValue threshold = new ExpressionValue();
      threshold.setType(ExpressionValue.JAVASCRIPT);
      threshold.setExpression("Text1.value");
      condition(rule).setValue(0, threshold);
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight("Hot", rule);
      box.setHighlightGroup(group);
      TitleCell cell = new TitleCell(0, 0);
      cell.setBox(box);
      RichTitle title = new RichTitle();
      title.getCells().add(cell);

      title.renameDepended("Text1", "Revenue", new Viewsheet());

      assertEquals("=Revenue.value", box.getDriver().getDValue());
      assertEquals("Revenue.value",
                   ((ExpressionValue) condition(rule).getValue(0)).getExpression());
   }

   @Test
   void aRichTitleInfoRenamesItsRunsAndItsPlainTitle() {
      TitleInfo info = new TitleInfo();
      info.setTitleValue("=Text1.value");
      RichTitle title = new RichTitle();
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(new TextRun("r1", "=Text1.value"));
      title.getCells().add(cell);
      info.setRichTitle(title);

      info.renameDepended("Text1", "Revenue", new Viewsheet());

      assertEquals("=Revenue.value", info.getTitleValue());
      assertEquals("=Revenue.value",
                   ((TextRun) info.getRichTitle().getRuns().get(0)).getValue().getDValue());
   }

   @Test
   void aPlainTitleRenamesAsBefore() {
      TitleInfo info = new TitleInfo();
      info.setTitleValue("=Text1.value");

      info.renameDepended("Text1", "Revenue", new Viewsheet());

      assertEquals("=Revenue.value", info.getTitleValue());
      assertNull(info.getRichTitle());
   }

   private static AssetCondition condition(RunHighlight rule) {
      ConditionList list = rule.getConditionGroup().getConditionList();
      return (AssetCondition) list.getXCondition(0);
   }
}
