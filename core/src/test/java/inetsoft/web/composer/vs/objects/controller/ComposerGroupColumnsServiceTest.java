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
package inetsoft.web.composer.vs.objects.controller;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.internal.binding.AssetNamedGroupInfo;
import inetsoft.report.internal.binding.ExpertNamedGroupInfo;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.Condition;
import inetsoft.uql.ConditionItem;
import inetsoft.uql.ConditionList;
import inetsoft.uql.JunctionOperator;
import inetsoft.uql.XCondition;
import inetsoft.uql.XConstants;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.asset.SNamedGroupInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XNamedGroupInfo;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.VSChartDimensionRef;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import inetsoft.util.MessageException;
import inetsoft.web.binding.drm.AttributeRefModel;
import inetsoft.web.binding.drm.ColumnRefModel;
import inetsoft.web.binding.model.graph.ChartDimensionRefModel;
import inetsoft.web.binding.service.DataRefModelFactoryService;
import inetsoft.web.binding.service.VSBindingService;
import inetsoft.web.binding.service.graph.ChartDimensionInfoFactory;
import inetsoft.web.composer.vs.objects.event.GroupFieldsEvent;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * {@code group()} ("right-click a column -> Group columns") hand-picks specific literal cell
 * values into ad-hoc groups. A genuine Expert/Asset-typed named group has no equivalent of that,
 * so it is refused loudly (it used to crash with an unexplained {@link ClassCastException}). A
 * chart's own value group is different: any chart write promotes it to an Expert group of plain
 * membership conditions, and that shape must still be groupable, renamable and ungroupable.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class ComposerGroupColumnsServiceTest {
   private static final String COLUMN = "REGION";

   private static ColumnRefModel columnModel(String dataType) {
      ColumnRefModel column = new ColumnRefModel();
      column.setDataType(dataType);
      column.setAttribute(COLUMN);
      column.setName(COLUMN);
      AttributeRefModel attr = new AttributeRefModel();
      attr.setAttribute(COLUMN);
      attr.setName(COLUMN);
      column.setDataRefModel(attr);
      return column;
   }

   /** A ref-model service that names every column ref and attribute ref {@link #COLUMN}. */
   private static DataRefModelFactoryService refModelService() {
      DataRefModelFactoryService service = mock(DataRefModelFactoryService.class);
      when(service.createDataRefModel(any())).thenAnswer(inv -> {
         DataRef ref = inv.getArgument(0);

         if(ref instanceof ColumnRef) {
            return columnModel(ref.getDataType());
         }

         AttributeRefModel attr = new AttributeRefModel();
         attr.setAttribute(ref.getAttribute());
         attr.setName(ref.getName());
         return attr;
      });
      return service;
   }

   private static Condition condition(int operation, Object... values) {
      Condition cond = new Condition(XSchema.STRING);
      cond.setOperation(operation);

      for(Object value : values) {
         cond.addValue(value);
      }

      return cond;
   }

   private static ConditionList or(Condition... conds) {
      return or(new AttributeRef(COLUMN), conds);
   }

   private static ConditionList or(DataRef field, Condition... conds) {
      ConditionList list = new ConditionList();

      for(int i = 0; i < conds.length; i++) {
         if(i > 0) {
            list.append(new JunctionOperator(JunctionOperator.OR, 0));
         }

         list.append(new ConditionItem(field, conds[i], 0));
      }

      return list;
   }

   /** The shape a Composer value group takes once a chart write has promoted it. */
   private static ExpertNamedGroupInfo plainExpertGroups() {
      ExpertNamedGroupInfo info = new ExpertNamedGroupInfo();
      info.setGroupCondition("West", or(condition(XCondition.EQUAL_TO, "CA"),
                                        condition(XCondition.NULL)));
      info.setGroupCondition("South", or(condition(XCondition.ONE_OF, "TX", "NM")));
      return info;
   }

   private static ChartVSAssembly chartWithGroupedXField(Viewsheet vs, XNamedGroupInfo info,
                                                         String dataType)
   {
      VSChartDimensionRef ref = new VSChartDimensionRef();
      ColumnRef column = new ColumnRef(new AttributeRef(COLUMN));
      column.setDataType(dataType);
      ref.setDataRef(column);
      ref.setGroupColumnValue(COLUMN);
      ref.setDataType(dataType);
      ref.setNamedGroupInfo(info);

      VSChartInfo chartInfo = new VSChartInfo();
      chartInfo.addXField(ref);

      ChartVSAssembly assembly = new ChartVSAssembly(vs, "Chart1");
      assembly.setVSChartInfo(chartInfo);
      vs.addAssembly(assembly);
      return assembly;
   }

   private static GroupFieldsEvent event(String group, String prevGroup, String... labels) {
      GroupFieldsEvent event = new GroupFieldsEvent();
      event.setName("Chart1");
      event.setColumnName(COLUMN);
      event.setGroupName(group);
      event.setPrevGroupName(prevGroup);
      event.setLabels(labels);
      return event;
   }

   private final VSObjectPropertyService propertyService = mock(VSObjectPropertyService.class);

   private ComposerGroupColumnsService service(Viewsheet vs) throws Exception {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);

      ViewsheetService viewsheetService = mock(ViewsheetService.class);
      when(viewsheetService.getViewsheet(anyString(), any())).thenReturn(rvs);

      return new ComposerGroupColumnsService(
         viewsheetService, mock(VSBindingService.class), propertyService, refModelService());
   }

   /** Runs group() and returns the chart info it produced. */
   private VSChartInfo run(ComposerGroupColumnsService service, GroupFieldsEvent event)
      throws Exception
   {
      service.group("runtime1", event, "/", null, mock(CommandDispatcher.class));
      ArgumentCaptor<VSAssemblyInfo> info = ArgumentCaptor.forClass(VSAssemblyInfo.class);
      verify(propertyService).editObjectProperty(any(), info.capture(), any(), any(), any(),
                                                 any(), any(), anyBoolean());
      return ((ChartVSAssemblyInfo) info.getValue()).getVSChartInfo();
   }

   private static SNamedGroupInfo literalGroups(VSChartInfo chartInfo) {
      VSChartDimensionRef ref = (VSChartDimensionRef) chartInfo.getXFields()[0];
      assertInstanceOf(SNamedGroupInfo.class, ref.getNamedGroupInfo());
      return (SNamedGroupInfo) ref.getNamedGroupInfo();
   }

   @Test
   void ungroupsAPlainMembershipExpertGroup() throws Exception {
      Viewsheet vs = new Viewsheet();
      chartWithGroupedXField(vs, plainExpertGroups(), XSchema.STRING);

      SNamedGroupInfo info = literalGroups(run(service(vs), event(null, null, "West")));

      assertEquals(List.of("South"), List.of(info.getGroups()));
      assertEquals(List.of("TX", "NM"), info.getGroupValue("South"));
   }

   @Test
   void groupsMoreItemsIntoAPlainMembershipExpertGroup() throws Exception {
      Viewsheet vs = new Viewsheet();
      chartWithGroupedXField(vs, plainExpertGroups(), XSchema.STRING);

      SNamedGroupInfo info = literalGroups(run(service(vs), event("North", null, "AZ", "OR")));

      assertEquals(List.of("CA", ""), info.getGroupValue("West"));
      assertEquals(List.of("TX", "NM"), info.getGroupValue("South"));
      assertEquals(Set.of("AZ", "OR"), Set.copyOf(info.getGroupValue("North")));
   }

   @Test
   void renamesAGroupOfAPlainMembershipExpertGroup() throws Exception {
      Viewsheet vs = new Viewsheet();
      chartWithGroupedXField(vs, plainExpertGroups(), XSchema.STRING);

      SNamedGroupInfo info =
         literalGroups(run(service(vs), event("Western", "West", "West")));

      assertNull(info.getGroupValue("West"));
      // The NULL member survives as the "" member.
      assertEquals(List.of("CA", ""), info.getGroupValue("Western"));
      assertEquals(List.of("TX", "NM"), info.getGroupValue("South"));
   }

   @Test
   void roundTripsALiteralGroupThroughTheChartEditPane() throws Exception {
      assertRoundTrip(XSchema.STRING, List.of("CA", ""), List.of("TX", "NM"));
   }

   /**
    * group() stores the clicked labels as strings whatever the column type, but
    * VSDimensionRef.getDataType() follows the underlying column, so a numeric or date dimension
    * is promoted by a chart write just like a string one and must be groupable afterwards.
    */
   @Test
   void roundTripsALiteralGroupOnANumericColumn() throws Exception {
      assertRoundTrip(XSchema.INTEGER, List.of("1", ""), List.of("2", "3"));
   }

   @Test
   void roundTripsALiteralGroupOnADateColumn() throws Exception {
      assertRoundTrip(XSchema.DATE, List.of("2020-01-01", ""), List.of("2020-02-01", "2020-03-01"));
   }

   private void assertRoundTrip(String dataType, List<String> west, List<String> south)
      throws Exception
   {
      SNamedGroupInfo literal = new SNamedGroupInfo();
      ColumnRef column = new ColumnRef(new AttributeRef(COLUMN));
      column.setDataType(dataType);
      literal.setDataRef(column);
      literal.setGroupValue("West", new ArrayList<>(west));
      literal.setGroupValue("South", new ArrayList<>(south));

      Viewsheet vs = new Viewsheet();
      ChartVSAssembly assembly = chartWithGroupedXField(vs, literal, dataType);
      VSChartInfo chartInfo = assembly.getVSChartInfo();
      VSChartDimensionRef live = (VSChartDimensionRef) chartInfo.getXFields()[0];

      // Open the edit pane (ref -> model), then post the model back (model -> ref), the way
      // any chart binding write does.
      ChartDimensionInfoFactory.VSChartDimensionInfoFactory factory =
         new ChartDimensionInfoFactory.VSChartDimensionInfoFactory(refModelService());
      ChartDimensionRefModel model = factory.createChartRefModel(live, chartInfo, null);
      model.setOrder(XConstants.SORT_ASC);
      VSChartDimensionRef pasted = new VSChartDimensionRef();
      pasted.setGroupColumnValue(COLUMN);
      factory.pasteChartRef(chartInfo, model, pasted);
      assertInstanceOf(ExpertNamedGroupInfo.class, pasted.getNamedGroupInfo());

      chartInfo.removeXField(0);
      chartInfo.addXField(pasted);

      GroupFieldsEvent ungroup = event(null, null, "West");
      ungroup.setColumnName(pasted.getFullName());
      SNamedGroupInfo info = literalGroups(run(service(vs), ungroup));

      assertEquals(List.of("South"), List.of(info.getGroups()));
      assertEquals(south, info.getGroupValue("South"));
   }

   @Test
   void refusesGroupingAColumnBoundToAnExpertNamedGroup() throws Exception {
      ExpertNamedGroupInfo info = new ExpertNamedGroupInfo();
      info.setGroupCondition("West", or(condition(XCondition.STARTING_WITH, "W")));
      assertRefused(info, XSchema.STRING);
   }

   @Test
   void refusesAnExpertGroupWithAnEmptyConditionList() throws Exception {
      ExpertNamedGroupInfo info = new ExpertNamedGroupInfo();
      info.setGroupCondition("West", new ConditionList());
      assertRefused(info, XSchema.STRING);
   }

   @Test
   void refusesAnExpertGroupOnAnotherColumn() throws Exception {
      ExpertNamedGroupInfo info = new ExpertNamedGroupInfo();
      info.setGroupCondition("West", or(new AttributeRef("OTHER"),
                                        condition(XCondition.EQUAL_TO, "CA")));
      assertRefused(info, XSchema.STRING);
   }

   @Test
   void refusesAnAssetNamedGroup() throws Exception {
      assertRefused(new AssetNamedGroupInfo(), XSchema.STRING);
   }

   private void assertRefused(XNamedGroupInfo info, String dataType) throws Exception {
      Viewsheet vs = new Viewsheet();
      chartWithGroupedXField(vs, info, dataType);

      Exception thrown = assertThrows(MessageException.class,
         () -> service(vs).group("runtime1", event("NewGroup", null, "West"), "/", null,
                                 mock(CommandDispatcher.class)));
      assertNotNull(thrown.getMessage());
      // The message must resolve to real prose from the catalog, not fall back to the raw
      // resource key (which happens silently when a key has no entry in srinter.properties).
      assertNotEquals("composer.vs.group.namedGroupNotSupported", thrown.getMessage());
   }
}
