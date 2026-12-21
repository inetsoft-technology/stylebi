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
package inetsoft.uql.viewsheet.internal.richtitle;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XCondition;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.DynamicValue;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static inetsoft.uql.viewsheet.internal.richtitle.RichTitleRuleFixtures.rule;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleBoxMatchTest {
   @Test
   void aBoxFollowingAValueRunMatchesItsValue() {
      TextRun value = new TextRun("r2", "=count");
      value.getValue().setRValue(412);
      RichTitle title = title(box("r2", null, critical()), new TextRun("r1", "Open tickets"), value);

      assertEquals("Critical", matchName(title, new VariableTable()));
   }

   @Test
   void aBoxFollowsABadgeDriverAndASymbolDriver() {
      BadgeRun badge = new BadgeRun("r1", "Uptime");
      badge.setDriver("99.3");
      RichTitle title = title(box("r1", null,
                                  group(rule("Warning", XSchema.DOUBLE, XCondition.LESS_THAN,
                                             99.5))), badge);
      assertEquals("Warning", matchName(title, new VariableTable()));

      SymbolRun dot = new SymbolRun("r1", SymbolShape.DOT);
      dot.setDriver("-1");
      title = title(box("r1", null, group(rule("Neg", XSchema.DOUBLE, XCondition.LESS_THAN, 0.0))),
                    dot);
      assertEquals("Neg", matchName(title, new VariableTable()));
   }

   @Test
   void followability() {
      SymbolRun info = new SymbolRun("r3", SymbolShape.INFO);
      info.setDriver("1");
      TextRun literalDriven = new TextRun("r4", "Count");
      literalDriven.setDriver("5");
      BadgeRun badge = new BadgeRun("r5", "$(v)");
      SymbolRun dotDriven = new SymbolRun("r6", SymbolShape.DOT);
      dotDriven.setDriver("1");

      assertFalse(CellBox.isFollowable(new TextRun("r1", "Open tickets")));
      assertFalse(CellBox.isFollowable(new KeyRun("r2")));
      assertFalse(CellBox.isFollowable(info));
      assertFalse(CellBox.isFollowable(new SymbolRun("r7", SymbolShape.DOT)));
      assertFalse(CellBox.isFollowable(null));
      assertTrue(CellBox.isFollowable(new TextRun("r8", "=x")));
      assertTrue(CellBox.isFollowable(literalDriven));
      assertTrue(CellBox.isFollowable(badge));
      assertTrue(CellBox.isFollowable(dotDriven));
   }

   @Test
   void anOwnDriverWinsOverTheFollowedRun() {
      TextRun value = new TextRun("r2", "=count");
      value.getValue().setRValue(412);
      CellBox box = box("r2", null, critical());
      box.setDriver("100");
      RichTitle title = title(box, value);

      assertNull(matchName(title, new VariableTable()));
   }

   @Test
   void aMissingOrUnfollowableRunGivesNoDriver() {
      TextRun value = new TextRun("r2", "=count");
      value.getValue().setRValue(412);
      TextRun caption = new TextRun("r1", "Open tickets");
      CellBox box = box("r9", null, critical());
      RichTitle title = title(box, caption, value);
      TitleCell cell = title.getCells().get(0);

      assertNull(box.getDriverValue(cell));
      assertNull(matchName(title, new VariableTable()));

      box.setFollow("r1");
      assertNull(box.getDriverValue(cell));
      assertNull(matchName(title, new VariableTable()));
   }

   @Test
   void emptyAndUnsetNeverMatch() {
      CellBox box = box(null, "$(x)", critical());
      RichTitle title = title(box);
      assertNull(matchName(title, new VariableTable()));

      UserVariable limit = new UserVariable("limit");
      limit.setTypeNode(XSchema.createPrimitiveType(XSchema.DOUBLE));
      CellBox unset = box(null, "1", group(rule("Hot", XSchema.DOUBLE, XCondition.GREATER_THAN,
                                                limit)));
      assertNull(matchName(title(unset), new VariableTable()));
   }

   @Test
   void aFormattedTextDriverReadsAsToday() {
      TextRun value = new TextRun("r2", "=pct");
      value.getValue().setRValue("12.4%");
      RichTitle title = title(box("r2", null,
                                  group(rule("Up", XSchema.DOUBLE, XCondition.GREATER_THAN,
                                             0.0))), value);

      assertNull(matchName(title, new VariableTable()));
   }

   @Test
   void theFirstMatchingRuleWins() {
      RunHighlightGroup group = group(
         rule("Critical", XSchema.DOUBLE, XCondition.LESS_THAN, 99.0),
         rule("Warning", XSchema.DOUBLE, XCondition.LESS_THAN, 99.5));
      CellBox box = box(null, "98.2", group);
      RichTitle title = title(box);
      assertEquals("Critical", matchName(title, new VariableTable()));

      box.setDriver("99.3");
      assertEquals("Warning", matchName(title, new VariableTable()));

      box.setDriver("99.8");
      assertNull(matchName(title, new VariableTable()));
   }

   @Test
   void boxesJoinTheTitleAggregates() {
      UserVariable limit = new UserVariable("limit");
      limit.setTypeNode(XSchema.createPrimitiveType(XSchema.DOUBLE));
      CellBox box = box(null, "=y", group(rule("Hot", XSchema.DOUBLE, XCondition.GREATER_THAN,
                                               limit)));
      RichTitle title = title(box);

      assertTrue(title.hasRules());
      assertTrue(title.getDynamicValues().contains(box.getDriver()));
      assertEquals(1, title.getAllVariables().length);
      assertEquals("limit", title.getAllVariables()[0].getName());

      RichTitleMatch.match(title, new VariableTable(), null);
      box.setMatchName("Hot");
      title.resetRuntimeValues();
      assertNull(box.getMatchName());

      box.setHighlightGroup(null);
      assertFalse(title.hasRules());
      assertTrue(title.getDynamicValues().contains(box.getDriver()));
      assertEquals(0, title.getAllVariables().length);
      DynamicValue own = box.getDriver();
      box.setDriver(null);
      assertFalse(title.getDynamicValues().contains(own));
   }

   @Test
   void aBoxFollowingANegativeZeroRunHasNoBelowZeroMatch() {
      TextRun value = new TextRun("r2", "=delta");
      value.getValue().setRValue(-0.0);
      RichTitle title = title(box("r2", null,
                                  group(rule("Neg", XSchema.DOUBLE, XCondition.LESS_THAN, 0.0))),
                              value);

      assertNull(matchName(title, new VariableTable()));
   }

   private static String matchName(RichTitle title, VariableTable vars) {
      RichTitleMatch.match(title, vars, null);
      return title.getCells().get(0).getBox().getMatchName();
   }

   private static RunHighlightGroup critical() {
      return group(rule("Critical", XSchema.DOUBLE, XCondition.GREATER_THAN, 300.0));
   }

   private static CellBox box(String follow, String driver, RunHighlightGroup group) {
      CellBox box = new CellBox();
      box.setId("r90");
      box.setFollow(follow);
      box.setDriver(driver);
      box.setHighlightGroup(group);
      return box;
   }

   private static RichTitle title(CellBox box, TitleRun... runs) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);

      for(TitleRun run : runs) {
         cell.getRuns().add(run);
      }

      cell.setBox(box);
      title.getCells().add(cell);
      return title;
   }

   private static RunHighlightGroup group(RunHighlight... rules) {
      RunHighlightGroup group = new RunHighlightGroup();

      for(RunHighlight rule : rules) {
         group.addHighlight(rule.getName(), rule);
      }

      return group;
   }
}
