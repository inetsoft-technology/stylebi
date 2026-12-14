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
package inetsoft.web.binding.model;

import inetsoft.test.*;
import inetsoft.uql.Condition;
import inetsoft.uql.ConditionItem;
import inetsoft.uql.ConditionList;
import inetsoft.uql.JunctionOperator;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.SNamedGroupInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.web.binding.drm.AttributeRefModel;
import inetsoft.web.binding.drm.ColumnRefModel;
import inetsoft.web.binding.service.DataRefModelFactoryService;
import inetsoft.web.composer.model.condition.ConditionExpression;
import inetsoft.web.composer.model.condition.ConditionUtil;
import inetsoft.uql.util.XNamedGroupInfo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * An empty member of a named group is written as {@code IS NULL OR = ''}; reading the group
 * back as a plain membership list must yield that member once, while a group holding only one
 * of the two conditions still reads as one empty member.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  PluginsTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class NamedGroupInfoModelEmptyMemberTest {
   private static final String COLUMN = "State";

   private static final DataRefModelFactoryService REFS = new DataRefModelFactoryService(List.of(
      new AttributeRefModel.AttributeRefModelFactory(),
      new ColumnRefModel.ColumnRefModelFactory()));

   private static AttributeRef stringRef() {
      AttributeRef ref = new AttributeRef(null, COLUMN);
      ref.setDataType(XSchema.STRING);
      return ref;
   }

   @Test
   void anEmptyMemberWrittenByTheGroupInfoReadsBackOnce() {
      SNamedGroupInfo info = new SNamedGroupInfo();
      info.setDataRef(stringRef());
      info.setGroupValue("West", Arrays.asList("CA", "OR"));
      info.setGroupValue("Blank", Arrays.asList("", "WA"));
      info.setGroupValue("Last", Arrays.asList("NV", ""));

      // the written conditions carry both halves of the empty member
      ConditionList blank = info.getGroupCondition("Blank");
      assertEquals(5, blank.getSize());
      assertEquals(XCondition.NULL, blank.getCondition(0).getOperation());
      assertEquals(XCondition.EQUAL_TO, blank.getCondition(2).getOperation());
      assertEquals("", blank.getCondition(2).getValue(0));

      NamedGroupInfoModel model = new NamedGroupInfoModel();
      model.fixNamedGroupInfoModel(info, REFS);
      Map<String, List<Object>> membership = model.plainMembership(COLUMN);

      assertNotNull(membership);
      assertEquals(List.of("CA", "OR"), membership.get("West"));
      assertEquals(List.of("", "WA"), membership.get("Blank"));
      assertEquals(List.of("NV", ""), membership.get("Last"));
   }

   @Test
   void anEmptyStringConditionWithoutIsNullStillReadsAsOneEmptyMember() {
      ConditionList conds = new ConditionList();
      conds.append(item(XCondition.EQUAL_TO, "WA"));
      conds.append(new JunctionOperator(JunctionOperator.OR, 0));
      conds.append(item(XCondition.EQUAL_TO, ""));

      assertEquals(List.of("WA", ""), read(conds));
   }

   @Test
   void anIsNullConditionAloneReadsAsOneEmptyMember() {
      ConditionList conds = new ConditionList();
      conds.append(item(XCondition.NULL, null));
      conds.append(new JunctionOperator(JunctionOperator.OR, 0));
      conds.append(item(XCondition.EQUAL_TO, "WA"));

      assertEquals(List.of("", "WA"), read(conds));
   }

   private static ConditionItem item(int op, Object value) {
      Condition cond = new Condition(XSchema.STRING);
      cond.setOperation(op);

      if(value != null) {
         cond.addValue(value);
      }

      return new ConditionItem(stringRef(), cond, 0);
   }

   private static List<Object> read(ConditionList conds) {
      ConditionExpression expression = new ConditionExpression();
      expression.setName("G");
      expression.setList(ConditionUtil.fromConditionListToModel(conds, REFS));

      NamedGroupInfoModel model = new NamedGroupInfoModel();
      model.setType(XNamedGroupInfo.EXPERT_NAMEDGROUP_INFO);
      model.addCondition(expression);

      Map<String, List<Object>> membership = model.plainMembership(COLUMN);
      assertNotNull(membership);
      return membership.get("G");
   }
}
