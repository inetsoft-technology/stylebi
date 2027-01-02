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
package inetsoft.uql.util;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.jdbc.SQLHelper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Bug #85599, a table name that is an embedded variable, such as $(@src) holding
 * SA.ORDER_DETAILS, was wrapped in quotes, so the database read the value as one identifier.
 * The text of an embedded variable is inserted into the sql as is, the same as for an alias.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class XUtilQuoteEmbeddedVariableTest {
   @Test
   void quoteNameLeavesEmbeddedVariable() {
      assertEquals("$(@src)", XUtil.quoteName("$(@src)", new SQLHelper()));
   }

   @Test
   void quoteNameSegmentLeavesEmbeddedVariable() {
      assertEquals("$(@src)", XUtil.quoteNameSegment("$(@src)", new SQLHelper()));
   }

   @Test
   void quoteNameStillQuotesOtherSpecialNames() {
      SQLHelper helper = new SQLHelper();
      assertEquals("\"a b\"", XUtil.quoteName("a b", helper));
      assertEquals("\"a b\"", XUtil.quoteNameSegment("a b", helper));
   }
}
