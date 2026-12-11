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
package inetsoft.uql.asset;

import inetsoft.uql.ConditionList;
import inetsoft.uql.XCondition;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.test.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Bug #83009: an empty-string member of a named group must match both NULL and '' so a
 * pushed-down query agrees with the in-memory one.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  PluginsTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class SNamedGroupInfoEmptyMemberTest {
   private static SNamedGroupInfo info(String type, Object... members) {
      SNamedGroupInfo info = new SNamedGroupInfo();
      AttributeRef ref = new AttributeRef(null, "VS");
      ref.setDataType(type);
      info.setDataRef(ref);
      info.setGroupValue("G", Arrays.asList(members));
      return info;
   }

   @Test
   void stringEmptyMemberMatchesNullAndEmptyString() {
      ConditionList list = info(XSchema.STRING, "abc", "").getGroupCondition("G");

      // abc OR NULL OR ''
      assertEquals(5, list.getSize());
      assertEquals(XCondition.EQUAL_TO, list.getCondition(0).getOperation());
      assertEquals(XCondition.NULL, list.getCondition(2).getOperation());
      assertEquals(XCondition.EQUAL_TO, list.getCondition(4).getOperation());
      assertEquals("", list.getCondition(4).getValue(0));
   }

   @Test
   void duplicateEmptyMembersAreAddedOnce() {
      ConditionList list = info(XSchema.STRING, "", "").getGroupCondition("G");
      assertEquals(3, list.getSize());
   }

   @Test
   void nonEmptyMembersAreUnchanged() {
      ConditionList list = info(XSchema.STRING, "abc", "abd").getGroupCondition("G");
      assertEquals(3, list.getSize());
   }
}
