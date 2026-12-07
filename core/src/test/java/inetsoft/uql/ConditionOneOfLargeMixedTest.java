/*
 * This file is part of StyleBI.
 * Copyright (C) 2026 InetSoft Technology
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
package inetsoft.uql;

import inetsoft.test.*;
import inetsoft.uql.schema.XSchema;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83027 (feedback): a one-of condition of 2^53 (a Double, exactly representable) and
 * 2^53+1 (an exact BigDecimal) must match the rows of both values.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ConditionOneOfLargeMixedTest {
   @Test
   void oneOfMatchesBothNeighbours() {
      Condition cond = oneOf("9007199254740992", "9007199254740993");

      assertTrue(cond.evaluate(new BigDecimal("9007199254740992")));
      assertTrue(cond.evaluate(new BigDecimal("9007199254740993")));
      assertFalse(cond.evaluate(new BigDecimal("9007199254740994")));
      assertTrue(cond.evaluate(9007199254740992L));
      assertTrue(cond.evaluate(9007199254740993L));
   }

   @Test
   void oneOfMatchesBothNeighboursHighFirst() {
      Condition cond = oneOf("9007199254740993", "9007199254740992");

      assertTrue(cond.evaluate(new BigDecimal("9007199254740992")));
      assertTrue(cond.evaluate(new BigDecimal("9007199254740993")));
      assertFalse(cond.evaluate(new BigDecimal("9007199254740994")));
   }

   private static Condition oneOf(String... values) {
      Condition cond = new Condition(XSchema.DOUBLE);
      cond.setOperation(XCondition.ONE_OF);

      for(String value : values) {
         cond.addValue(value);
      }

      return cond;
   }
}
