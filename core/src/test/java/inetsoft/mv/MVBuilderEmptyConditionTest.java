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
package inetsoft.mv;

import inetsoft.mv.MVDef.MVContainer;
import inetsoft.mv.data.MVBuilder;
import inetsoft.mv.data.SubMV;
import inetsoft.report.TableDataDescriptor;
import inetsoft.report.TableDataPath;
import inetsoft.report.filter.ConditionFilter;
import inetsoft.report.filter.ConditionGroup;
import inetsoft.report.lens.DefaultTableDataDescriptor;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.*;
import inetsoft.uql.XMetaInfo;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83217: building the MV of a table whose condition leaves no rows threw an
 * IndexOutOfBoundsException, because the builder read the data path of the first data row (row
 * 1) of the condition filter to find the format of a measure, and the filter has no such row.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class MVBuilderEmptyConditionTest {
   @Test
   void buildsEmptyMVWhenConditionLeavesNoRows() {
      DefaultTableLens base = new DefaultTableLens(new Object[][] {
         { "I" }, { 2 }, { 12 }, { 20 }, { 102 }, { 0 } })
      {
         @Override
         public TableDataDescriptor getDescriptor() {
            return new DefaultTableDataDescriptor(this) {
               @Override
               public XMetaInfo getXMetaInfo(TableDataPath path) {
                  XMetaInfo info = new XMetaInfo();
                  info.setProperty("autoCreatedFormat", "true");
                  return info;
               }
            };
         }
      };
      ConditionFilter filter = new ConditionFilter(base, new ConditionGroup()) {
         @Override
         protected boolean checkCondition(int r) {
            return false;
         }
      };

      ColumnRef ref = new ColumnRef(new AttributeRef(null, "I"));
      ref.setDataType(XSchema.INTEGER);
      List<MVColumn> columns = new ArrayList<>();
      columns.add(new MVColumn(ref, false));
      MVDef def = new MVDef();
      def.container = new MVContainer(columns, null);

      MVBuilder builder = new MVBuilder(filter, def, false);
      Iterator<SubMV> it = builder.getSubMVs();

      while(it.hasNext()) {
         it.next().dispose();
      }

      assertNotNull(builder.getMV());
      assertEquals(0, builder.getMV().getBlockSize());
   }
}
