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
package inetsoft.web.wiz.controller;

import inetsoft.uql.erm.XAttribute;
import inetsoft.uql.erm.XEntity;
import inetsoft.uql.erm.XLogicalModel;
import inetsoft.web.portal.controller.database.LogicalModelController;
import inetsoft.web.portal.model.database.LogicalModelDefinition;
import inetsoft.web.portal.model.database.StringWrapper;
import inetsoft.web.wiz.controller.WizLogicalModelWire.Definition;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the bridge validator to the two Portal checks it re-implements because they are private
 * or live on a controller: {@code LogicalModelService.validateAttribute} (table and column) and
 * {@code LogicalModelController.checkExpressionSQL} (expression). Both run on one shared table
 * of cases; if the Portal's rule changes, a row here disagrees.
 */
class WizLogicalModelValidatorParityTest extends WizLogicalModelTestBase {
   /** table, column, whether the service reports the attribute as broken. */
   private static final Object[][] COLUMNS = {
      { "T1", "AMOUNT", false }, { "T1", "ID", false }, { "T1", "NAME", false },
      { "T1", "NOPE", true }, { "T1", "amount", true }, { "T9", "ID", true },
      { "T2", "CODE", true } };

   /**
    * expression, whether the Portal check refuses it, whether the bridge refuses it. The Portal
    * check reads the NEXT token of the lexer, but the parser has already buffered its lookahead,
    * so it only ever sees an exception thrown mid-parse and accepts a trailing operator, an
    * unclosed function call, an alias-like trailing word and a stray ")" (P4 D-2). The bridge
    * asks the parser what it has not consumed, so it refuses exactly those. Everything else
    * agrees. The Portal column pins the Portal's behavior: if it is fixed, this row changes.
    */
   private static final Object[][] EXPRESSIONS = {
      { "T1.AMOUNT * 2", false, false }, { "1", false, false },
      { "case when T1.ID = 1 then 2 else 3 end", false, false },
      { "upper(T1.NAME)", false, false }, { "(T1.ID + 1) * 3", false, false },
      { "T1.AMOUNT T1.ID", true, true }, { "(T1.AMOUNT", true, true },
      { "((1 +", true, true },
      { "1 +", false, true }, { "foo(", false, true }, { "T1.AMOUNT +", false, true },
      { "T1.AMOUNT garbage", false, true }, { "T1.AMOUNT )", false, true },
      { "T1.AMOUNT *", false, true }, { "1 2", false, true },
      // R1-7: boolean / flag expressions are valid and the bridge accepts them all. The Portal
      // check accepts the simple ones but throws mid-parse on a compound predicate (AND, OR, NOT,
      // IN, BETWEEN) because it only tries value_exp; the bridge also tries search_condition
      // (the lead's decision: these are valid flag attributes, so the bridge is MORE lenient
      // than the Portal on the rows marked true here)
      { "T1.ID = 1", false, false }, { "T1.ID > 1 AND T1.ID < 5", true, false },
      { "T1.NAME LIKE 'a%'", false, false }, { "T1.ID IN (1,2,3)", true, false },
      { "T1.ID BETWEEN 1 AND 3", true, false }, { "T1.AMOUNT IS NULL", false, false },
      { "T1.AMOUNT > 100", false, false }, { "N'text'", false, false },
      { "T1.NAME || N'é'", false, false },
      { "NOT (T1.ID = 1)", true, false }, { "T1.ID = 1 OR T1.NAME = 'x'", true, false },
      // more valid forms
      { "cast(T1.ID as integer)", false, false }, { "coalesce(T1.NAME, 'n')", false, false },
      { "T1.NAME || 'x'", false, false }, { "\"T1\".\"ID\"", false, false },
      { "[T1].[ID]", false, false }, { "DATE '2020-01-01'", false, false },
      { "T1.名称", false, false }, { "sum(T1.AMOUNT) / count(T1.ID)", false, false },
      { "count(*)", false, false }, { "-T1.AMOUNT", false, false },
      // still refused by both or by the bridge only
      { "T1.ID = ", false, true }, { "T1.ID = 1 AND", false, true },
      { "T1.ID IN (1,2", true, true }, { "T1.ID = 1 garbage", false, true },
      { "T1.ID BETWEEN 1", false, true }, { "foo(1,", true, true } };

   @Test
   void columnVerdictAgreesWithTheServicesOwnErrorMessage() throws Exception {
      for(Object[] row : COLUMNS) {
         String model = "parity_" + row[0] + "_" + row[1];
         XLogicalModel stored = new XLogicalModel(model);
         stored.setPartition("pv");
         XEntity entity = new XEntity("E");
         entity.addAttribute(new XAttribute("A", (String) row[0], (String) row[1], "string"));
         stored.addEntity(entity);
         dataModel.addLogicalModel(stored);

         LogicalModelDefinition read = modelService.getModel(ds, "pv", model, null, bob);
         boolean serviceSaysBroken = read.getEntities().get(0).getAttributes().get(0)
            .getErrorMessage() != null;
         WizLogicalModelValidator.Result result = new WizLogicalModelValidator().validate(
            new WizLogicalModelEnv(ds, dataModel, dataSourceService),
            def(model, entity("E", col("A", (String) row[0], (String) row[1]))),
            WizLogicalModelValidator.Mode.CREATE, null);

         assertEquals(row[2], serviceSaysBroken,
                      "premise: the service's verdict for " + row[0] + "." + row[1]);
         assertEquals(serviceSaysBroken, !result.valid(),
                      "the validator agrees with the service for " + row[0] + "." + row[1] +
                         ": " + result.errors());
      }
   }

   @Test
   void expressionVerdictIsPinnedToThePortalCheckAndTheBridgeIsStricterOnlyWhereListed() {
      LogicalModelController portal = new LogicalModelController(null, null, null, null, null,
                                                                 null);
      List<String> wrong = new ArrayList<>();

      for(Object[] row : EXPRESSIONS) {
         String expression = (String) row[0];
         StringWrapper wrapper = new StringWrapper();
         wrapper.setBody(expression);
         boolean portalBad = portal.checkExpressionSQL(wrapper) != null;
         boolean bridgeBad = WizLogicalModelValidator.expressionProblem(expression) != null;

         if(portalBad != (Boolean) row[1] || bridgeBad != (Boolean) row[2]) {
            wrong.add(expression + " (portal bad=" + portalBad + ", bridge bad=" + bridgeBad +
                         ")");
         }
      }

      assertTrue(wrong.isEmpty(), "unexpected verdicts: " + wrong);
   }

   @Test
   void theTableIsNotAllGoodOrAllBad() {
      long bad = java.util.Arrays.stream(COLUMNS).filter(r -> (Boolean) r[2]).count();
      assertTrue(bad > 0 && bad < COLUMNS.length);
      long badExpressions = java.util.Arrays.stream(EXPRESSIONS).filter(r -> (Boolean) r[2])
         .count();
      assertTrue(badExpressions > 0 && badExpressions < EXPRESSIONS.length,
                 "the expression table has both parseable and unparseable rows");
   }

   /** attribute name, whether the service refuses it as a new name on a model that stores nothing */
   private static final Object[][] NAMES = {
      { "a_b", false }, { "a.b", true }, { ".", true }, { "a.", true }, { ".b", true },
      { "A b", false } };

   @Test
   void periodNameVerdictAgreesWithTheServiceOnCreate() throws Exception {
      for(Object[] row : NAMES) {
         String name = (String) row[0];
         Definition wire = def("period_" + Math.abs(name.hashCode()),
                               entity("E", col(name, "T1", "NAME")));
         boolean serviceRefuses = false;

         try {
            modelService.createModel(ds, null, "pv",
                                     new WizLogicalModelMapper().toDto(wire, null, "pv"),
                                     null, bob);
         }
         catch(inetsoft.util.MessageException ex) {
            serviceRefuses = String.valueOf(ex.getMessage()).contains("period");
         }

         WizLogicalModelValidator.Result result = new WizLogicalModelValidator().validate(
            new WizLogicalModelEnv(ds, dataModel, dataSourceService), wire,
            WizLogicalModelValidator.Mode.CREATE, null);

         assertEquals(row[1], serviceRefuses, "premise: the service's verdict for " + name);
         assertEquals(serviceRefuses, !result.valid(),
                      "the validator agrees with the service for " + name + ": " +
                         result.errors());
      }
   }
}
