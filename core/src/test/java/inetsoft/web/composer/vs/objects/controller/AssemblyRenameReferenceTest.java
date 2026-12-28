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
package inetsoft.web.composer.vs.objects.controller;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.TableDataPath;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.internal.table.TableHighlightAttr;
import inetsoft.report.filter.HighlightGroup;
import inetsoft.report.filter.TextHighlight;
import inetsoft.sree.security.*;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.asset.ExpressionValue;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.Tool;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.binding.handler.VSColumnHandler;
import inetsoft.web.composer.ClipboardService;
import inetsoft.web.composer.vs.VSObjectTreeService;
import inetsoft.web.portal.controller.database.QueryManagerService;
import inetsoft.web.viewsheet.service.*;
import inetsoft.web.vswizard.service.VSWizardTemporaryInfoService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.security.Principal;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.*;

/**
 * Bug #85689, the references of a component to itself must follow a paste or a rename in its
 * property dialog, and containers and onClick scripts must follow a rename.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class AssemblyRenameReferenceTest {
   @Test
   void pasteRenamesOnlyTheReferencesOfTheCopyToItself() throws Exception {
      Viewsheet vs = new Viewsheet();
      TextVSAssembly text = addText(vs, "Text1");
      addText(vs, "Text10");
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) text.getVSAssemblyInfo();
      info.setScript("Text10.visible = true; var a = 'Text1 label'; Text1.visible = true;");
      info.setOnClick("Text1.visible = false;");
      info.setTextValue("=Text1.name");
      info.setPreConditionList(conditions("Text1"));
      info.setHighlightGroup(highlights("Text1"));

      paste(vs, text);

      TextVSAssemblyInfo copy = (TextVSAssemblyInfo) vs.getAssembly("Text2").getVSAssemblyInfo();
      assertEquals("Text10.visible = true; var a = 'Text1 label'; Text2.visible = true;",
                   copy.getScript());
      assertEquals("Text2.visible = false;", copy.getOnClick());
      assertEquals("=Text2.name", copy.getTextValue());
      assertConditions("Text2", copy.getPreConditionList());
      assertConditions("Text2", highlightConditions(copy.getHighlightGroup()));

      // the pasted-from component keeps its references
      assertEquals("Text10.visible = true; var a = 'Text1 label'; Text1.visible = true;",
                   info.getScript());
      assertEquals("Text1.visible = false;", info.getOnClick());
      assertEquals("=Text1.name", info.getTextValue());
      assertConditions("Text1", info.getPreConditionList());
      assertConditions("Text1", highlightConditions(info.getHighlightGroup()));
   }

   @Test
   void pasteKeepsTheTableHighlightsOfTheOriginal() throws Exception {
      Viewsheet vs = new Viewsheet();
      TableVSAssembly table = new TableVSAssembly(vs, "TableView1");
      vs.addAssembly(table);
      TableDataVSAssemblyInfo info = (TableDataVSAssemblyInfo) table.getVSAssemblyInfo();
      TableDataPath path = new TableDataPath(-1, TableDataPath.DETAIL);
      TableHighlightAttr attr = new TableHighlightAttr();
      attr.setHighlight(path, highlights("TableView1"));
      info.setHighlightAttr(attr);
      info.setPreConditionList(conditions("TableView1"));

      paste(vs, table);

      TableVSAssembly copy = (TableVSAssembly) vs.getAssembly("TableView2");
      TableDataVSAssemblyInfo cinfo = (TableDataVSAssemblyInfo) copy.getVSAssemblyInfo();
      assertConditions("TableView2", cinfo.getPreConditionList());
      assertConditions("TableView2",
                       highlightConditions(cinfo.getHighlightAttr().getHighlight(path)));
      assertConditions("TableView1", info.getPreConditionList());
      assertConditions("TableView1",
                       highlightConditions(info.getHighlightAttr().getHighlight(path)));
   }

   @ParameterizedTest
   @ValueSource(strings = { "Q?", "A(" })
   void pasteKeepsTheScriptWhenTheNameHasRegexCharacters(String name) throws Exception {
      Viewsheet vs = new Viewsheet();
      TextVSAssembly text = addText(vs, name);
      text.getVSAssemblyInfo().setScript("var z = 1;");

      paste(vs, text);

      Assembly[] assemblies = vs.getAssemblies();
      assertEquals(2, assemblies.length);

      for(Assembly assembly : assemblies) {
         assertEquals("var z = 1;", ((VSAssembly) assembly).getVSAssemblyInfo().getScript());
      }
   }

   /**
    * Renaming the copy's references changes objects in place, so none of them may be shared with
    * the pasted-from component. Every dynamic value of each type of component is made to refer
    * to the component itself, and the original must not mention the copy after the paste.
    */
   @ParameterizedTest
   @ValueSource(classes = {
      TextVSAssembly.class, ImageVSAssembly.class, SubmitVSAssembly.class,
      LineVSAssembly.class, OvalVSAssembly.class, RectangleVSAssembly.class,
      GaugeVSAssembly.class, ThermometerVSAssembly.class, CylinderVSAssembly.class,
      SlidingScaleVSAssembly.class, SliderVSAssembly.class, SpinnerVSAssembly.class,
      CheckBoxVSAssembly.class, RadioButtonVSAssembly.class, ComboBoxVSAssembly.class,
      TextInputVSAssembly.class, TableVSAssembly.class, CrosstabVSAssembly.class,
      ChartVSAssembly.class, CalcTableVSAssembly.class, SelectionListVSAssembly.class,
      SelectionTreeVSAssembly.class, TimeSliderVSAssembly.class, CalendarVSAssembly.class,
      CurrentSelectionVSAssembly.class, TabVSAssembly.class, GroupContainerVSAssembly.class
   })
   void pasteSharesNothingItRenamesWithTheOriginal(Class<? extends VSAssembly> type)
      throws Exception
   {
      Viewsheet vs = new Viewsheet();
      String name = "Self1";
      VSAssembly original = type.getConstructor(Viewsheet.class, String.class)
         .newInstance(vs, name);
      vs.addAssembly(original);
      populate(original, name);
      List<DynamicValue> values = reachable(original.getVSAssemblyInfo(), DynamicValue.class);
      values.forEach(value -> value.setDValue("=" + name + ".value"));

      assertCopyRenamesNothingOfTheOriginal(vs, original);
   }

   /**
    * The chart types that have binding fields of their own.
    */
   @ParameterizedTest
   @ValueSource(classes = {
      CandleVSChartInfo.class, GanttVSChartInfo.class, RelationVSChartInfo.class,
      VSMapInfo.class
   })
   void pasteSharesNoChartFieldWithTheOriginal(Class<? extends VSChartInfo> type)
      throws Exception
   {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly original = new ChartVSAssembly(vs, "Self1");
      vs.addAssembly(original);
      VSChartInfo cinfo = type.getConstructor().newInstance();

      if(cinfo instanceof CandleVSChartInfo candle) {
         candle.setCloseField(new VSChartAggregateRef());
         candle.setOpenField(new VSChartAggregateRef());
         candle.setHighField(new VSChartAggregateRef());
         candle.setLowField(new VSChartAggregateRef());
      }
      else if(cinfo instanceof GanttVSChartInfo gantt) {
         gantt.setStartField(new VSChartAggregateRef());
         gantt.setEndField(new VSChartAggregateRef());
         gantt.setMilestoneField(new VSChartAggregateRef());
      }
      else if(cinfo instanceof RelationVSChartInfo relation) {
         relation.setSourceField(new VSChartDimensionRef());
         relation.setTargetField(new VSChartDimensionRef());
      }
      else if(cinfo instanceof VSMapInfo map) {
         VSChartGeoRef geo = new VSChartGeoRef();
         map.addGeoField(geo);
         map.getGeoColumns().addAttribute((VSChartGeoRef) geo.clone());
      }

      ((ChartVSAssemblyInfo) original.getVSAssemblyInfo()).setVSChartInfo(cinfo);
      reachable(original.getVSAssemblyInfo(), DynamicValue.class)
         .forEach(value -> value.setDValue("=Self1.value"));

      assertCopyRenamesNothingOfTheOriginal(vs, original);
   }

   private void assertCopyRenamesNothingOfTheOriginal(Viewsheet vs, VSAssembly original)
      throws Exception
   {
      String name = original.getName();
      paste(vs, original);

      VSAssembly copy = Arrays.stream(vs.getAssemblies())
         .filter(a -> !a.getName().equals(name))
         .map(VSAssembly.class::cast)
         .findFirst()
         .orElseThrow();
      String copyName = copy.getName();
      List<String> leaked = reachable(original.getVSAssemblyInfo(), String.class).stream()
         .filter(text -> text.contains(copyName))
         .toList();
      assertEquals(List.of(), leaked);
      assertTrue(reachable(copy.getVSAssemblyInfo(), String.class)
                    .contains("=" + copyName + ".value"));
   }

   /**
    * Add the parts of a component that are empty when it is created.
    */
   private static void populate(VSAssembly assembly, String name) {
      VSAssemblyInfo info = assembly.getVSAssemblyInfo();
      info.getFormatInfo().getFormat(VSAssemblyInfo.OBJECTPATH, false);

      if(info instanceof OutputVSAssemblyInfo output) {
         output.setScalarBindingInfo(new ScalarBindingInfo());
         output.setHighlightGroup(highlights(name));
         output.setPreConditionList(conditions(name));
      }

      if(info instanceof RangeOutputVSAssemblyInfo range) {
         range.setRangeValues(new Object[] { "1", "2" });
         range.setRangeColorsValue(new Color[] { Color.RED, Color.BLUE });
      }

      if(info instanceof TableDataVSAssemblyInfo table) {
         TableHighlightAttr attr = new TableHighlightAttr();
         attr.setHighlight(new TableDataPath(-1, TableDataPath.DETAIL), highlights(name));
         table.setHighlightAttr(attr);
         table.setPreConditionList(conditions(name));
         table.setFlyoverViewsValue(new String[] { name });
      }

      if(assembly instanceof CrosstabVSAssembly crosstab) {
         VSCrosstabInfo cinfo = new VSCrosstabInfo();
         cinfo.setDesignRowHeaders(new DataRef[] { new VSDimensionRef() });
         cinfo.setDesignColHeaders(new DataRef[] { new VSDimensionRef() });
         cinfo.setDesignAggregates(new DataRef[] { new VSAggregateRef() });
         crosstab.setVSCrosstabInfo(cinfo);
      }

      if(info instanceof ChartVSAssemblyInfo chart) {
         VSChartInfo cinfo = chart.getVSChartInfo();
         VSChartDimensionRef dimension = new VSChartDimensionRef();
         VSChartAggregateRef aggregate = new VSChartAggregateRef();
         VSAestheticRef color = new VSAestheticRef();
         color.setDataRef(new VSChartAggregateRef());
         cinfo.addXField(dimension);
         cinfo.addYField(aggregate);
         cinfo.addGroupField(new VSChartDimensionRef());
         cinfo.setColorField(color);
         cinfo.setPathField(new VSChartDimensionRef());
         cinfo.setHighlightGroup(highlights(name));
         chart.setPreConditionList(conditions(name));
         chart.setFlyoverViewsValue(new String[] { name });
      }
   }

   /**
    * Get the objects of a type that are reachable from the fields of a component's info.
    */
   private static <T> List<T> reachable(Object root, Class<T> type) throws Exception {
      List<T> result = new ArrayList<>();
      Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
      Deque<Object> queue = new ArrayDeque<>();
      queue.add(root);

      while(!queue.isEmpty()) {
         Object obj = queue.remove();

         if(!visited.add(obj)) {
            continue;
         }

         if(type.isInstance(obj)) {
            result.add(type.cast(obj));
         }

         List<Object> children = new ArrayList<>();

         if(obj instanceof Object[] array) {
            children.addAll(Arrays.asList(array));
         }
         else if(obj instanceof Collection<?> collection) {
            children.addAll(collection);
         }
         else if(obj instanceof Map<?, ?> map) {
            children.addAll(map.keySet());
            children.addAll(map.values());
         }
         else if(obj.getClass().getName().startsWith("inetsoft.")) {
            for(Class<?> c = obj.getClass(); c != null; c = c.getSuperclass()) {
               for(Field field : c.getDeclaredFields()) {
                  if(!Modifier.isStatic(field.getModifiers()) && !field.getType().isPrimitive() &&
                     c.getName().startsWith("inetsoft."))
                  {
                     field.setAccessible(true);
                     children.add(field.get(obj));
                  }
               }
            }
         }

         for(Object child : children) {
            // other components are not part of this one
            if(child != null && !(child instanceof Assembly)) {
               queue.add(child);
            }
         }
      }

      return result;
   }

   @Test
   void dialogRenameUpdatesTheReferencesOfTheComponentToItself() throws Exception {
      Viewsheet vs = new Viewsheet();
      TextVSAssembly text = addText(vs, "Self1");
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) text.getVSAssemblyInfo();
      info.setScript("Self1.visible = true;");
      info.setOnClick("Self1.visible = false;");
      info.setTextValue("=Self1.name");
      info.setEnabledValue("=Self1.visible");
      info.setHighlightGroup(highlights("Self1"));

      rename(vs, "Self1", "Self2");

      TextVSAssemblyInfo renamed =
         (TextVSAssemblyInfo) vs.getAssembly("Self2").getVSAssemblyInfo();
      assertEquals("Self2.visible = true;", renamed.getScript());
      assertEquals("Self2.visible = false;", renamed.getOnClick());
      assertEquals("=Self2.name", renamed.getTextValue());
      assertEquals("=Self2.visible", renamed.getEnabledValue());
      assertConditions("Self2", highlightConditions(renamed.getHighlightGroup()));
   }

   @Test
   void dialogRenameOfAContainerUpdatesItsReferencesToItself() throws Exception {
      Viewsheet vs = new Viewsheet();
      addText(vs, "Text1");
      addText(vs, "Text2");
      TabVSAssembly tab = new TabVSAssembly(vs, "Tab1");
      tab.setAssemblies(new String[] { "Text1", "Text2" });
      tab.setSelectedValue("Text1");
      vs.addAssembly(tab);
      tab.getVSAssemblyInfo().setScript("Tab1.visible = true;");

      rename(vs, "Tab1", "Tab2");

      assertEquals("Tab2.visible = true;",
                   vs.getAssembly("Tab2").getVSAssemblyInfo().getScript());
   }

   @ParameterizedTest
   @ValueSource(classes = { TextVSAssembly.class, TableVSAssembly.class })
   void dialogRenameWithAPreConditionThatReadsItselfIsNotANewCycle(
      Class<? extends VSAssembly> type) throws Exception
   {
      Viewsheet vs = new Viewsheet();
      VSAssembly assembly = type.getConstructor(Viewsheet.class, String.class)
         .newInstance(vs, "Self1");
      vs.addAssembly(assembly);
      ((DynamicBindableVSAssembly) assembly).setPreConditionList(conditions("Self1"));

      rename(vs, "Self1", "Self2");

      assertConditions("Self2", ((DynamicBindableVSAssembly) vs.getAssembly("Self2"))
         .getPreConditionList());
   }

   @Test
   void dialogRenameKeepsAPreConditionChangeOfTheSameApply() throws Exception {
      Viewsheet vs = new Viewsheet();
      addText(vs, "Text10");
      TextVSAssembly text = addText(vs, "Self1");
      text.setPreConditionList(conditions("Text10"));

      rename(vs, "Self1", "Self2", info ->
         ((TextVSAssemblyInfo) info).setPreConditionList(conditions("Text11")));

      assertConditions("Text11", ((TextVSAssembly) vs.getAssembly("Self2")).getPreConditionList());
   }

   @Test
   void renameUpdatesContainerAndOnClickReferences() {
      Viewsheet vs = new Viewsheet();
      TextVSAssembly text1 = addText(vs, "Text1");
      addText(vs, "Text2");
      addText(vs, "Text3");
      addText(vs, "Text4");

      TabVSAssembly tab = new TabVSAssembly(vs, "Tab1");
      tab.setAssemblies(new String[] { "Text1", "Text2" });
      tab.setSelectedValue("Text1");
      vs.addAssembly(tab);
      GroupContainerVSAssembly group = new GroupContainerVSAssembly(vs, "Group1");
      group.setAssemblies(new String[] { "Text3", "Text4" });
      vs.addAssembly(group);
      CurrentSelectionVSAssembly selection = new CurrentSelectionVSAssembly(vs, "Container1");
      vs.addAssembly(selection);
      TextInputVSAssembly input = new TextInputVSAssembly(vs, "TextInput1");
      vs.addAssembly(input);

      VSAssemblyInfo tabInfo = tab.getVSAssemblyInfo();
      tabInfo.setScript("if(selectedObject == 'Text1') { Text1.visible = true; Tab1.visible = true; }");
      tabInfo.setVisibleValue("=Text1.visible");
      VSAssemblyInfo groupInfo = group.getVSAssemblyInfo();
      groupInfo.setScript("Text1.visible = true; Group1.visible = true;");
      groupInfo.setVisibleValue("=Text1.visible");
      CurrentSelectionVSAssemblyInfo selectionInfo =
         (CurrentSelectionVSAssemblyInfo) selection.getVSAssemblyInfo();
      selectionInfo.setScript("Text1.visible = true; Container1.visible = true;");
      selectionInfo.setTitleValue("=Text1.name");
      TextVSAssemblyInfo textInfo = (TextVSAssemblyInfo) text1.getVSAssemblyInfo();
      textInfo.setOnClick("Text1.visible = false;");
      ClickableInputVSAssemblyInfo inputInfo =
         (ClickableInputVSAssemblyInfo) input.getVSAssemblyInfo();
      inputInfo.setOnClick("Text1.visible = false;");

      assertTrue(vs.renameAssembly("Text1", "Renamed1"));

      assertEquals("if(selectedObject == 'Renamed1') { Renamed1.visible = true; Tab1.visible = true; }",
                   tabInfo.getScript());
      assertEquals("=Renamed1.visible", tabInfo.getVisibleValue());
      assertArrayEquals(new String[] { "Renamed1", "Text2" }, tab.getAssemblies());
      assertEquals("Renamed1", tab.getSelected());
      assertEquals("Renamed1.visible = true; Group1.visible = true;", groupInfo.getScript());
      assertEquals("=Renamed1.visible", groupInfo.getVisibleValue());
      assertEquals("Renamed1.visible = true; Container1.visible = true;",
                   selectionInfo.getScript());
      assertEquals("=Renamed1.name", selectionInfo.getTitleValue());
      assertEquals("Renamed1.visible = false;", textInfo.getOnClick());
      assertEquals("Renamed1.visible = false;", inputInfo.getOnClick());

      assertTrue(vs.renameAssembly("Tab1", "Tab9"));
      assertTrue(vs.renameAssembly("Group1", "Group9"));
      assertTrue(vs.renameAssembly("Container1", "Container9"));

      assertEquals("if(selectedObject == 'Renamed1') { Renamed1.visible = true; Tab9.visible = true; }",
                   tabInfo.getScript());
      assertEquals("Renamed1.visible = true; Group9.visible = true;", groupInfo.getScript());
      assertEquals("Renamed1.visible = true; Container9.visible = true;",
                   selectionInfo.getScript());
   }

   private static TextVSAssembly addText(Viewsheet vs, String name) {
      TextVSAssembly text = new TextVSAssembly(vs, name);
      vs.addAssembly(text);
      return text;
   }

   /**
    * Conditions that name a component in an expression and a variable, plus a variable string
    * that names something else.
    */
   private static ConditionList conditions(String name) {
      ExpressionValue expression = new ExpressionValue();
      expression.setExpression(name + ".value");
      expression.setType(ExpressionValue.JAVASCRIPT);
      ConditionList list = new ConditionList();

      for(Object value : new Object[] { expression, new UserVariable(name), "$(limit)" }) {
         Condition condition = new Condition();
         condition.setOperation(XCondition.EQUAL_TO);
         condition.addValue(value);

         if(list.getSize() > 0) {
            list.append(new JunctionOperator(JunctionOperator.AND, 0));
         }

         list.append(new ConditionItem(new AttributeRef("col"), condition, 0));
      }

      return list;
   }

   private static void assertConditions(String name, ConditionList list) {
      assertEquals(name + ".value",
                   ((ExpressionValue) value(list, 0)).getExpression());
      assertEquals(name, ((UserVariable) value(list, 2)).getName());
      assertEquals("$(limit)", value(list, 4));
   }

   private static Object value(ConditionList list, int index) {
      return ((Condition) list.getXCondition(index)).getValue(0);
   }

   private static HighlightGroup highlights(String name) {
      TextHighlight highlight = new TextHighlight();
      highlight.setName("h1");
      highlight.setConditionGroup(conditions(name));
      HighlightGroup group = new HighlightGroup();
      group.addHighlight("h1", highlight);
      return group;
   }

   private static ConditionList highlightConditions(HighlightGroup group) {
      return ((TextHighlight) group.getHighlight("h1")).getConditionGroup().getConditionList();
   }

   private void paste(Viewsheet vs, VSAssembly source) throws Exception {
      ViewsheetService viewsheetService = mock(ViewsheetService.class);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      ClipboardService clipboard = mock(ClipboardService.class);
      when(viewsheetService.getViewsheet(any(), nullable(Principal.class))).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(mock(ViewsheetSandbox.class)));
      // copying puts clones of the selected assemblies on the clipboard
      when(clipboard.paste()).thenReturn(List.of((Assembly) source.clone()));

      ClipboardControllerService service = spy(new ClipboardControllerService(
         mock(CoreLifecycleService.class), mock(VSObjectTreeService.class), viewsheetService,
         mock(VSAssemblyInfoHandler.class), mock(VSObjectPropertyService.class)));
      doReturn(clipboard).when(service).getClipboardService(any(Principal.class));

      Principal principal = new SRPrincipal(
         new IdentityID("admin", Organization.getDefaultOrganizationID()));
      service.pasteObject("vs1", 0, 0, principal, mock(CommandDispatcher.class), "");
   }

   /**
    * Rename a component the way its property dialog does, with a copy of its info that was
    * made before the rename.
    */
   private void rename(Viewsheet vs, String oname, String nname) throws Exception {
      rename(vs, oname, nname, info -> {});
   }

   private void rename(Viewsheet vs, String oname, String nname, Consumer<VSAssemblyInfo> edit)
      throws Exception
   {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.empty());
      VSObjectPropertyService service = new VSObjectPropertyService(
         mock(CoreLifecycleService.class), mock(VSColumnHandler.class),
         mock(VSObjectTreeService.class), mock(VSAssemblyInfoHandler.class),
         mock(VSWizardTemporaryInfoService.class), mock(VSCompositionService.class),
         mock(SharedFilterService.class), mock(DataSourceRegistry.class),
         mock(QueryManagerService.class));
      VSAssemblyInfo info =
         (VSAssemblyInfo) Tool.clone(vs.getAssembly(oname).getVSAssemblyInfo());
      edit.accept(info);

      service.editObjectProperty(rvs, info, oname, nname, "", null,
                                 mock(CommandDispatcher.class));
      assertNotNull(vs.getAssembly(nname));
   }
}
