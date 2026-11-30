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
package inetsoft.web.composer.ws.dialog;

import inetsoft.test.*;
import inetsoft.uql.ConditionItem;
import inetsoft.uql.ConditionList;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.AssetCondition;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.util.MessageException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82270: starting with, contains and like on a number or date column are refused when
 * the condition dialog is saved, because a pushed-down condition rewrites the value to the
 * column type.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class AssemblyConditionDialogServiceTextOperationTest {
   private static ConditionList list(String type, int op, boolean negated) {
      AssetCondition cond = new AssetCondition();
      List<Object> vals = new ArrayList<>();
      vals.add("2");
      cond.setValues(vals);
      cond.setOperation(op);
      cond.setType(type);
      cond.setNegated(negated);
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(new AttributeRef("col"), cond, 0));
      return list;
   }

   @ParameterizedTest
   @CsvSource({
      "integer, 6, false", "double, 7, false", "long, 13, true", "float, 6, true",
      "date, 6, false", "timeInstant, 7, false", "time, 13, true"
   })
   void refusesTextOperationOnNumberAndDate(String type, int op, boolean negated) {
      MessageException ex = assertThrows(MessageException.class,
         () -> AssemblyConditionDialogService.checkTextOperations(list(type, op, negated)));
      assertTrue(ex.getMessage().contains("col"), ex.getMessage());
   }

   @ParameterizedTest
   @CsvSource({
      "string, 6", "string, 7", "string, 13", "integer, 1", "integer, 2", "date, 1",
      "double, 3"
   })
   void keepsOtherCombinations(String type, int op) {
      assertDoesNotThrow(
         () -> AssemblyConditionDialogService.checkTextOperations(list(type, op, false)));
   }

   @Test
   void ignoresNullAndEmptyLists() {
      assertDoesNotThrow(
         () -> AssemblyConditionDialogService.checkTextOperations(null, new ConditionList()));
      assertEquals(XCondition.STARTING_WITH, 6);
      assertEquals(XCondition.CONTAINS, 7);
      assertEquals(XCondition.LIKE, 13);
      assertEquals("integer", XSchema.INTEGER);
   }
}
