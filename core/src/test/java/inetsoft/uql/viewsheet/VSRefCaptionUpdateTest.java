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
package inetsoft.uql.viewsheet;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.XConstants;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.graph.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #84081: a caption set on a design dimension/measure ref (for example the per-field title
 * of a chart binding) must survive the runtime {@code update()}, which used to replace it with
 * the caption of the bound worksheet column even when that column has none. A column that does
 * carry its own caption is still adopted, so a caption rename on the column keeps flowing to
 * the ref.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VSRefCaptionUpdateTest {
   private static final String REGION = "Customer:Region";
   private static final String TOTAL = "Product:Total";

   // ---- the ref classes themselves

   @Test
   void measureKeepsCaptionWhenColumnHasNone() {
      VSAggregateRef ref = measure(new VSAggregateRef(), "Revenue");
      List<DataRef> rt = ref.update(null, columns(null, null));

      assertEquals("Revenue", ref.getCaption(), "design ref caption");
      assertEquals("Revenue", ((VSAggregateRef) rt.get(0)).getCaption(), "runtime ref caption");
   }

   @Test
   void dimensionKeepsCaptionWhenColumnHasNone() {
      VSDimensionRef ref = dimension(new VSDimensionRef(), "Region Name");
      List<DataRef> rt = ref.update(null, columns(null, null));

      assertEquals("Region Name", ref.getCaption(), "design ref caption");
      assertEquals("Region Name", ((VSDimensionRef) rt.get(0)).getCaption(),
                   "runtime ref caption");
   }

   @Test
   void captionSurvivesRepeatedUpdates() {
      VSAggregateRef agg = measure(new VSAggregateRef(), "Revenue");
      VSDimensionRef dim = dimension(new VSDimensionRef(), "Region Name");

      for(int n = 1; n <= 3; n++) {
         agg.update(null, columns(null, null));
         dim.update(null, columns(null, null));
         assertEquals("Revenue", agg.getCaption(), "update #" + n);
         assertEquals("Region Name", dim.getCaption(), "update #" + n);
      }
   }

   @Test
   void columnCaptionIsStillAdoptedWhenRefHasNone() {
      VSAggregateRef agg = measure(new VSAggregateRef(), null);
      VSDimensionRef dim = dimension(new VSDimensionRef(), null);
      ColumnSelection cols = columns("Region Label", "Total Label");

      assertEquals("Total Label", ((VSAggregateRef) agg.update(null, cols).get(0)).getCaption());
      assertEquals("Region Label", ((VSDimensionRef) dim.update(null, cols).get(0)).getCaption());
   }

   @Test
   void columnCaptionRenameStillFollowsIntoRef() {
      // a ref that already adopted the old column caption follows a rename of the column caption
      VSAggregateRef agg = measure(new VSAggregateRef(), "Old Total");
      VSDimensionRef dim = dimension(new VSDimensionRef(), "Old Region");
      ColumnSelection cols = columns("New Region", "New Total");

      assertEquals("New Total", ((VSAggregateRef) agg.update(null, cols).get(0)).getCaption());
      assertEquals("New Region", ((VSDimensionRef) dim.update(null, cols).get(0)).getCaption());
   }

   @Test
   void refWithoutCaptionOnCaptionlessColumnStaysWithout() {
      VSAggregateRef agg = measure(new VSAggregateRef(), null);
      VSDimensionRef dim = dimension(new VSDimensionRef(), null);

      assertNull(((VSAggregateRef) agg.update(null, columns(null, null)).get(0)).getCaption());
      assertNull(((VSDimensionRef) dim.update(null, columns(null, null)).get(0)).getCaption());
   }

   // ---- a named group dimension, createGroupRef() on the runtime ref

   @Test
   void namedGroupDimensionKeepsCaptionWhenColumnHasNone() {
      for(String columnCaption : new String[] { null, "" }) {
         ColumnSelection cols = columns(columnCaption, null);
         VSDimensionRef ref = runtimeNamedGroup("Region Name", cols);

         for(int n = 1; n <= 3; n++) {
            ref.createGroupRef(cols);
            assertEquals("Region Name", ref.getCaption(),
                         "column caption '" + columnCaption + "', call #" + n);
         }
      }
   }

   @Test
   void customDateRangeGroupKeepsCaptionWhenColumnHasNone() {
      for(String columnCaption : new String[] { null, "" }) {
         ColumnSelection cols = new ColumnSelection();
         cols.addAttribute(column("Date", XSchema.DATE, columnCaption));
         VSDimensionRef ref = runtimeDateRangeGroup("Order Date", cols);

         for(int n = 1; n <= 3; n++) {
            ref.createGroupRef(cols);
            assertEquals("Order Date", ref.getCaption(),
                         "column caption '" + columnCaption + "', call #" + n);
         }
      }
   }

   @Test
   void namedGroupDimensionStillTakesGroupNameOfColumnCaption() {
      ColumnSelection cols = columns("Region Label", null);
      VSDimensionRef ref = runtimeNamedGroup("Region Name", cols);
      ref.createGroupRef(cols);

      assertEquals("DataGroup(Region Label)", ref.getCaption());

      cols = new ColumnSelection();
      cols.addAttribute(column("Date", XSchema.DATE, "Date Label"));
      ref = runtimeDateRangeGroup("Order Date", cols);
      ref.createGroupRef(cols);

      assertEquals("DataGroup(Date Label)", ref.getCaption());
   }

   // ---- every chart shelf goes through the same update()

   @Test
   void chartShelvesKeepCaptions() {
      DefaultVSChartInfo info = new DefaultVSChartInfo();
      VSChartDimensionRef x = dimension(new VSChartDimensionRef(), "X title");
      VSChartAggregateRef y = measure(new VSChartAggregateRef(), "Y title");
      VSChartDimensionRef group = dimension(new VSChartDimensionRef(), "Group title");
      info.addXField(x);
      info.addYField(y);
      info.addGroupField(group);

      VSAestheticRef color = new VSAestheticRef();
      VSChartDimensionRef colorDim = dimension(new VSChartDimensionRef(), "Color title");
      color.setDataRef(colorDim);
      info.setColorField(color);

      info.update(null, columns(null, null), false, null, null, null);

      assertEquals("X title", x.getCaption(), "design X");
      assertEquals("Y title", y.getCaption(), "design Y");
      assertEquals("Group title", group.getCaption(), "design group");
      assertEquals("Color title", colorDim.getCaption(), "design color");
      assertEquals("X title", ((VSChartDimensionRef) info.getRTXFields()[0]).getCaption(),
                   "runtime X");
      assertEquals("Y title", ((VSChartAggregateRef) info.getRTYFields()[0]).getCaption(),
                   "runtime Y");
      assertEquals("Group title",
                   ((VSChartDimensionRef) info.getRTGroupFields()[0]).getCaption(),
                   "runtime group");
   }

   @Test
   void chartShelvesStillAdoptColumnCaption() {
      DefaultVSChartInfo info = new DefaultVSChartInfo();
      VSChartDimensionRef x = dimension(new VSChartDimensionRef(), null);
      VSChartAggregateRef y = measure(new VSChartAggregateRef(), null);
      info.addXField(x);
      info.addYField(y);

      info.update(null, columns("Region Label", "Total Label"), false, null, null, null);

      assertEquals("Region Label", x.getCaption());
      assertEquals("Total Label", y.getCaption());
   }

   // ---- helpers

   private static <T extends VSAggregateRef> T measure(T ref, String caption) {
      ref.setColumnValue(TOTAL);
      ref.setFormula(AggregateFormula.SUM);
      ref.setRefType(DataRef.MEASURE);
      ref.setCaption(caption);
      return ref;
   }

   private static <T extends VSDimensionRef> T dimension(T ref, String caption) {
      ref.setGroupColumnValue(REGION);
      ref.setDataType(XSchema.STRING);
      ref.setRefType(DataRef.DIMENSION);
      ref.setCaption(caption);
      return ref;
   }

   private static VSDimensionRef runtimeNamedGroup(String caption, ColumnSelection cols) {
      SNamedGroupInfo groups = new SNamedGroupInfo();
      groups.setGroupValue("East", List.of("a"));
      VSDimensionRef ref = dimension(new VSDimensionRef(), caption);
      ref.setNamedGroupInfo(groups);
      ref.setGroupType("0");

      return (VSDimensionRef) ref.update(null, cols).get(0);
   }

   /** The dimension that a Date Comparison with custom periods builds. */
   private static VSDimensionRef runtimeDateRangeGroup(String caption, ColumnSelection cols) {
      DCNamedGroupInfo groups = new DCNamedGroupInfo();
      groups.setGroupValue("Range 1", List.of(java.sql.Date.valueOf(LocalDate.of(2024, 1, 1)),
                                              java.sql.Date.valueOf(LocalDate.of(2024, 12, 31))));
      VSDimensionRef ref = new VSDimensionRef();
      ref.setGroupColumnValue("Date");
      ref.setDataType(XSchema.DATE);
      ref.setRefType(DataRef.DIMENSION);
      ref.setDateLevelValue(XConstants.MONTH_DATE_GROUP + "");
      ref.setCaption(caption);
      ref.setNamedGroupInfo(groups);
      ref.setGroupType("0");

      return (VSDimensionRef) ref.update(null, cols).get(0);
   }

   /** Worksheet-like columns; a null caption means the column carries none. */
   private static ColumnSelection columns(String regionCaption, String totalCaption) {
      ColumnSelection columns = new ColumnSelection();
      columns.addAttribute(column(REGION, XSchema.STRING, regionCaption));
      columns.addAttribute(column(TOTAL, XSchema.DOUBLE, totalCaption));
      return columns;
   }

   private static ColumnRef column(String name, String type, String caption) {
      AttributeRef attr = new AttributeRef(null, name);

      if(caption != null) {
         attr.setCaption(caption);
      }

      ColumnRef col = new ColumnRef(attr);
      col.setDataType(type);
      return col;
   }
}
