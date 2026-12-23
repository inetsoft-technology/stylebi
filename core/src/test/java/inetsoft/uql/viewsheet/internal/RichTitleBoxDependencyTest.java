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
package inetsoft.uql.viewsheet.internal;

import inetsoft.report.composition.execution.RichTitleTable;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.test.*;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * An input that only the rule of a boxed title cell reads is a dependency of the title.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class RichTitleBoxDependencyTest {
   @Test
   void theThresholdOfAChartsBoxRuleIsADependency() {
      chart.use(boxed());

      Set<AssemblyRef> refs = new HashSet<>();
      chart.chart().getRichTitleDependeds(refs);

      assertGoal(refs);
   }

   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void theThresholdOfATablesBoxRuleIsADependency(RichTitleTable kind) {
      TableDataVSAssembly table = kind.add(chart.chart(), "Orders", boxed());

      Set<AssemblyRef> refs = new HashSet<>();
      table.getViewDependeds(refs, false);

      assertGoal(refs);
   }

   private void assertGoal(Set<AssemblyRef> refs) {
      assertTrue(refs.stream().anyMatch(ref -> ref.getEntry().equals(goal.getAssemblyEntry())),
                 refs.toString());
   }

   // a title whose box alone has a rule, over the input
   private RichTitle boxed() {
      goal = new TextInputVSAssembly(chart.vs(), "goal");
      chart.vs().addAssembly(goal);
      ExpressionValue limit = new ExpressionValue();
      limit.setType(ExpressionValue.JAVASCRIPT);
      limit.setExpression("goal.value");
      RunHighlightGroup rules = new RunHighlightGroup();
      rules.addHighlight("Hot", RichTitleRuleFixtures.rule(
         "Hot", XSchema.DOUBLE, XCondition.GREATER_THAN, limit));
      CellBox box = new CellBox();
      box.setHighlightGroup(rules);
      RichTitle title = TitleRunScriptFixture.title(new TextRun("a", "Sales"));
      title.getCells().get(0).setBox(box);
      return title;
   }

   @RegisterExtension
   RuntimeViewsheetExtension viewer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(viewer);
   private TextInputVSAssembly goal;
}
