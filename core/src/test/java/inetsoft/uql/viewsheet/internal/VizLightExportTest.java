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
package inetsoft.uql.viewsheet.internal;

import inetsoft.graph.aesthetic.*;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.report.TableDataPath;
import inetsoft.report.composition.graph.ChartFormatDefaults;
import inetsoft.report.composition.graph.GraphGenerator;
import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import inetsoft.uql.CompositeValue;
import inetsoft.uql.VariableTable;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.*;
import inetsoft.uql.viewsheet.vslayout.*;
import inetsoft.util.DataSpace;
import inetsoft.util.css.CSSDictionary;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Feature #85033: an export copy of a dashboard turns only its MODERN_DARK content light, at any
 * depth, and never writes to the sheet it was cloned from.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class,
                                  SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VizLightExportTest {
   @AfterEach
   void reset() {
      DataSpace space = DataSpace.getDataSpace();

      if(space.exists("portal", "format.css")) {
         space.delete("portal", "format.css");
         CSSDictionary.resetDictionaryCache();
      }

      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
   }

   // A1: every assembly type, so one added later is covered too

   static Stream<Class<?>> infoTypes() {
      ClassPathScanningCandidateComponentProvider scanner =
         new ClassPathScanningCandidateComponentProvider(false)
         {
            @Override
            protected boolean isCandidateComponent(AnnotatedBeanDefinition definition) {
               return definition.getMetadata().isIndependent() &&
                  !definition.getMetadata().isAbstract() &&
                  !String.valueOf(definition.getResourceDescription()).contains("test-classes");
            }
         };
      scanner.addIncludeFilter(new AssignableTypeFilter(VSAssemblyInfo.class));
      return scanner.findCandidateComponents("inetsoft.uql.viewsheet.internal").stream()
         .map(BeanDefinition::getBeanClassName).sorted().map(name -> {
            try {
               return Class.forName(name);
            }
            catch(ClassNotFoundException ex) {
               throw new IllegalStateException(ex);
            }
         });
   }

   @ParameterizedTest
   @MethodSource("infoTypes")
   void aLightenedInfoLooksLikeOneCreatedLight(Class<?> type) throws Exception {
      VSAssemblyInfo light = create(type, VizMark.MODERN_LIGHT);
      VSAssemblyInfo info = create(type, VizMark.MODERN_DARK);
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.reseedColors(VizContext.of(info));

      assertNoDarkColor(LookDump.of(info));
      assertEquals(List.of(), look(LookDump.diff(LookDump.of(light), LookDump.of(info))));
   }

   // a view run copies the object's colours into the formats of the parts
   @ParameterizedTest
   @MethodSource("infoTypes")
   void aLightenedInfoLooksLikeOneCreatedLightAfterItWasDrawn(Class<?> type) throws Exception {
      VSAssemblyInfo light = create(type, VizMark.MODERN_LIGHT);
      VSAssemblyInfo info = create(type, VizMark.MODERN_DARK);
      draw(light);
      draw(info);
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.reseedColors(VizContext.of(info));
      // a print layout reads the copies as they are
      assertNoDarkColor(LookDump.of(info));

      // the canvas export draws it once more
      draw(light);
      draw(info);
      assertEquals(List.of(), look(LookDump.diff(LookDump.of(light), LookDump.of(info))));
   }

   private static void draw(VSAssemblyInfo info) {
      FormatInfo formats = info.getFormatInfo();

      if(formats != null) {
         List<TableDataPath> paths = new ArrayList<>(List.of(formats.getPaths()));
         paths.add(new TableDataPath(-1, TableDataPath.DETAIL));
         paths.add(new TableDataPath(-1, TableDataPath.HEADER));
         paths.forEach(path -> formats.getFormat(path, false));
      }
   }

   @Test
   void aLightenedChartWithFieldsLooksLikeOneCreatedLight() {
      for(int type : new int[] { GraphTypes.CHART_BAR, GraphTypes.CHART_PIE, GraphTypes.CHART_MAP,
                                 GraphTypes.CHART_CANDLE, GraphTypes.CHART_WATERFALL,
                                 GraphTypes.CHART_GANTT, GraphTypes.CHART_TREE,
                                 GraphTypes.CHART_RADAR })
      {
         Viewsheet light = sheet(VizMark.MODERN_LIGHT);
         chart(light, "Chart", type);
         Viewsheet dark = sheet(VizMark.MODERN_DARK);
         chart(dark, "Chart", type);
         Viewsheet copy = lighten(dark);
         light = light.clone();

         // what an export writes on top
         light.updateCSSFormat("pdf", null);
         copy.updateCSSFormat("pdf", null);
         ChartFormatDefaults.fix(info(light, "Chart"));
         ChartFormatDefaults.fix(info(copy, "Chart"));
         assertNoDarkColor(LookDump.of(copy));
         assertEquals(List.of(), look(LookDump.diff(LookDump.of(light), LookDump.of(copy))),
                      "chart type " + type);
      }
   }

   // R-B, F1: the item formats a view run leaves in the values

   @Test
   void selectionValuesTakeTheLightInkOnCopies() {
      Viewsheet vs = sheet(VizMark.MODERN_DARK);
      SelectionListVSAssembly list = add(new SelectionListVSAssembly(vs, "List"));
      VSCompositeFormat shared = detail(list).clone();
      SelectionList values = new SelectionList();
      values.addSelectionValue(value("a", shared));
      values.addSelectionValue(value("b", shared));
      list.setSelectionList(values);

      Viewsheet copy = lighten(vs);
      SelectionList copied = ((SelectionListVSAssembly) copy.getAssembly("List")).getSelectionList();
      VSCompositeFormat ink = copied.getSelectionValue(0).getFormat();

      assertEquals(VSObjectChromeDefaults.legacyCellForegroundValue(),
                   ink.getDefaultFormat().getForegroundValue());
      assertSame(ink, copied.getSelectionValue(1).getFormat(), "items still share a format");
      assertNotSame(shared, ink);
      assertEquals(VSObjectChromeDefaults.darkForegroundValue(),
                   shared.getDefaultFormat().getForegroundValue(), "the live value stays dark");
   }

   @Test
   void selectionTreeValuesTakeTheLightInkAtEveryLevel() {
      Viewsheet vs = sheet(VizMark.MODERN_DARK);
      SelectionTreeVSAssembly tree = add(new SelectionTreeVSAssembly(vs, "Tree"));
      FormatInfo formats = tree.getVSAssemblyInfo().getFormatInfo();
      SelectionList leaves = new SelectionList();
      leaves.addSelectionValue(value("leaf", detail(tree).clone()));
      CompositeSelectionValue group = new CompositeSelectionValue("group", "group");
      group.setFormat(formats.getFormat(
         new TableDataPath(0, TableDataPath.GROUP_HEADER), false).clone());
      group.setSelectionList(leaves);
      SelectionList groups = new SelectionList();
      groups.addSelectionValue(group);
      CompositeSelectionValue root = new CompositeSelectionValue();
      root.setSelectionList(groups);
      tree.setCompositeSelectionValue(root);

      SelectionValue[] copied = ((SelectionTreeVSAssembly) lighten(vs).getAssembly("Tree"))
         .getCompositeSelectionValue().getSelectionList().getAllSelectionValues();

      assertEquals(2, copied.length);

      for(SelectionValue value : copied) {
         assertEquals(VSObjectChromeDefaults.legacyCellForegroundValue(),
                      value.getFormat().getDefaultFormat().getForegroundValue(), value.getLabel());
      }
   }

   // the same month under two years; SelectionValue.equals makes the second one a duplicate
   @Test
   void equalSelectionValuesAllTakeTheLightInk() {
      Viewsheet vs = sheet(VizMark.MODERN_DARK);
      SelectionTreeVSAssembly tree = add(new SelectionTreeVSAssembly(vs, "Tree"));
      SelectionList years = new SelectionList();

      for(String year : new String[] { "2025", "2026" }) {
         SelectionList months = new SelectionList();
         months.addSelectionValue(value("January", detail(tree).clone()));
         CompositeSelectionValue group = new CompositeSelectionValue(year, year);
         group.setFormat(detail(tree).clone());
         group.setSelectionList(months);
         years.addSelectionValue(group);
      }

      CompositeSelectionValue root = new CompositeSelectionValue();
      root.setSelectionList(years);
      tree.setCompositeSelectionValue(root);
      SelectionListVSAssembly list = add(new SelectionListVSAssembly(vs, "List"));
      SelectionList flat = new SelectionList();
      flat.addSelectionValue(value("same", detail(list).clone()));
      flat.addSelectionValue(value("same", detail(list).clone()));
      list.setSelectionList(flat);
      assertEquals(1, flat.getAllSelectionValues().length, "premise");

      Viewsheet light = lighten(vs);
      List<SelectionValue> values = new ArrayList<>(List.of(
         ((SelectionListVSAssembly) light.getAssembly("List")).getSelectionList()
            .getSelectionValues()));

      for(SelectionValue year : ((SelectionTreeVSAssembly) light.getAssembly("Tree"))
         .getCompositeSelectionValue().getSelectionList().getSelectionValues())
      {
         values.add(year);
         values.addAll(List.of(
            ((CompositeSelectionValue) year).getSelectionList().getSelectionValues()));
      }

      assertEquals(6, values.size());

      for(SelectionValue value : values) {
         assertEquals(VSObjectChromeDefaults.legacyCellForegroundValue(),
                      value.getFormat().getDefaultFormat().getForegroundValue(), value.getLabel());
      }
   }

   @Test
   void inputItemsTakeTheLightInkOnCopies() {
      Viewsheet vs = sheet(VizMark.MODERN_DARK);

      for(ListInputVSAssembly input : List.of(add(new CheckBoxVSAssembly(vs, "Check")),
                                              add(new RadioButtonVSAssembly(vs, "Radio"))))
      {
         VSCompositeFormat item = detail(input).clone();
         ListInputVSAssemblyInfo info = (ListInputVSAssemblyInfo) input.getVSAssemblyInfo();
         info.setFormats(new VSCompositeFormat[] { item, null, item });
         Color dark = item.getForeground();

         ListInputVSAssemblyInfo copied = info(lighten(vs), input.getName());

         assertEquals(Color.BLACK, copied.getFormats()[0].getForeground());
         assertNull(copied.getFormats()[1]);
         assertSame(copied.getFormats()[0], copied.getFormats()[2]);
         assertSame(item, info.getFormats()[0], "the live array keeps its formats");
         assertEquals(dark, item.getForeground());
      }
   }

   // R-C, A7-4: the tier decides, not the colour
   @Test
   void anAuthorInkEqualToTheDarkOneIsKeptInItems() {
      String darkInk = VSObjectChromeDefaults.darkForegroundValue();
      Viewsheet vs = sheet(VizMark.MODERN_DARK);
      SelectionListVSAssembly list = add(new SelectionListVSAssembly(vs, "List"));
      VSCompositeFormat author = detail(list).clone();
      author.getUserDefinedFormat().setForegroundValue(darkInk);
      // a script's result, which is only in the runtime value
      VSCompositeFormat script = detail(list).clone();
      script.getUserDefinedFormat().setForegroundValue("=color");
      script.getUserDefinedFormat().setForeground(Color.PINK);
      SelectionList values = new SelectionList();
      values.addSelectionValue(value("author", author));
      values.addSelectionValue(value("script", script));
      list.setSelectionList(values);

      SelectionList copied =
         ((SelectionListVSAssembly) lighten(vs).getAssembly("List")).getSelectionList();

      assertEquals(new Color(Integer.decode(darkInk)),
                   copied.getSelectionValue(0).getFormat().getForeground());
      assertEquals(Color.PINK, copied.getSelectionValue(1).getFormat().getForeground());
   }

   // A3, N1

   @Test
   void lightAndUnmarkedContentOfAMixedSheetIsNotTouched() {
      for(VizMark sheetMark : new VizMark[] { null, VizMark.MODERN_LIGHT, VizMark.MODERN_DARK }) {
         Viewsheet vs = mixedSheet(sheetMark);
         Viewsheet copy = vs.clone();
         Map<String, String> before = LookDump.of(copy);

         // three dark components, and the sheet when it is dark
         assertEquals(sheetMark == VizMark.MODERN_DARK ? 4 : 3,
                      VizModernizeUtil.applyLightForExport(copy));

         List<String> changed = LookDump.diff(before, LookDump.of(copy));
         assertTrue(changed.stream().anyMatch(line -> line.startsWith("/DarkTable")));
         assertEquals(List.of(), changed.stream().filter(
            line -> !line.startsWith("/Dark") &&
               !(sheetMark == VizMark.MODERN_DARK && line.startsWith("/sheet"))).toList());
         assertFalse(VizModernizeUtil.hasDarkContent(copy));
      }
   }

   @Test
   void aSheetWithoutDarkContentIsUnchanged() {
      for(VizMark mark : new VizMark[] { null, VizMark.MODERN_LIGHT }) {
         Viewsheet vs = sheet(mark);
         add(new TableVSAssembly(vs, "Table"));
         chart(vs, "Chart", GraphTypes.CHART_BAR);
         Map<String, String> before = LookDump.of(vs);

         assertEquals(0, VizModernizeUtil.applyLightForExport(vs));
         assertEquals(List.of(), LookDump.diff(before, LookDump.of(vs)));
      }
   }

   @Test
   void sizesAndPlacesStayWhenTheDensityChangedSinceTheSave() {
      SreeEnv.setProperty("viewsheet.density", "compact");
      Viewsheet vs = sheet(VizMark.MODERN_DARK);
      add(new TableVSAssembly(vs, "Table"));
      add(new SelectionListVSAssembly(vs, "List"));
      add(new TimeSliderVSAssembly(vs, "Range"));
      add(new CurrentSelectionVSAssembly(vs, "Container"));
      add(new CheckBoxVSAssembly(vs, "Check"));
      add(new ComboBoxVSAssembly(vs, "Combo"));
      add(new SpinnerVSAssembly(vs, "Spinner"));
      chart(vs, "Chart", GraphTypes.CHART_BAR);
      bottomTabs(vs, VizMark.MODERN_DARK);
      SreeEnv.setProperty("viewsheet.density", "comfortable");

      Viewsheet copy = vs.clone();
      Map<String, String> before = LookDump.of(copy);
      VizModernizeUtil.applyLightForExport(copy);

      assertEquals(List.of(), LookDump.diff(before, LookDump.of(copy)).stream()
         .filter(line -> line.matches(".*\\.(pixelSize|pixelOffset|padding|cellPadding|cellHeight|" +
                                      "titleHeight|layoutSize|layoutPosition)\\b.*")).toList());
   }

   // A6

   @Test
   void eachEmbeddedSheetIsJudgedByItsOwnMarks() {
      Viewsheet host = sheet(null);
      add(new TextVSAssembly(host, "HostText"));
      Viewsheet dark = embed(host, "Dark", VizMark.MODERN_DARK);
      Viewsheet legacy = embed(dark, "LegacyInDark", null);
      embed(legacy, "DarkGrandchild", VizMark.MODERN_DARK);
      embed(host, "Light", VizMark.MODERN_LIGHT);

      Viewsheet copy = host.clone();
      Map<String, String> before = LookDump.of(copy);
      VizModernizeUtil.applyLightForExport(copy);

      assertFalse(VizModernizeUtil.hasDarkContent(copy));
      List<String> changed = LookDump.diff(before, LookDump.of(copy));
      assertTrue(changed.stream().anyMatch(line -> line.startsWith("/Dark/Table")));
      assertTrue(changed.stream().anyMatch(
         line -> line.startsWith("/Dark/LegacyInDark/DarkGrandchild/Table")));
      assertEquals(List.of(), changed.stream().filter(
         line -> line.startsWith("/sheet") || line.startsWith("/HostText") ||
            line.startsWith("/Light") || line.startsWith("/Dark/LegacyInDark/sheet") ||
            line.startsWith("/Dark/LegacyInDark/Table")).toList());
   }

   // A7

   @Test
   void authorAndCssColoursAreKept() throws Exception {
      CSSDictionary.resetDictionaryCache();
      DataSpace.getDataSpace().withOutputStream("portal", "format.css", out -> out.write(
         "Table { background-color: #004d40; }\n".getBytes(StandardCharsets.UTF_8)));
      CSSDictionary.resetDictionaryCache();
      Viewsheet vs = sheet(VizMark.MODERN_DARK);
      vs.getVSAssemblyInfo().getFormat().getUserDefinedFormat().setBackgroundValue("0x102030");
      TextVSAssembly text = add(new TextVSAssembly(vs, "Text"));
      text.getVSAssemblyInfo().getFormat().getUserDefinedFormat().setForegroundValue("0xffeb3b");
      add(new TableVSAssembly(vs, "Table"));
      ChartVSAssembly chart = chart(vs, "Chart", GraphTypes.CHART_BAR);
      VSChartInfo cinfo = chart.getVSChartInfo();
      cinfo.setColorFrame(new BluesColorFrame());
      VSChartAggregateRef bar = (VSChartAggregateRef) cinfo.getYField(0);
      ((StaticColorFrameWrapper) bar.getColorFrameWrapper()).setUserColor(Color.MAGENTA);
      chart.getChartDescriptor().getPlotDescriptor()
         .setXGridColor(Color.ORANGE, CompositeValue.Type.USER);
      vs.setDimensionColors("state", Map.of("NJ", Color.CYAN));
      vs.setSharedPalette("state", List.of(Color.GREEN));

      Viewsheet copy = lighten(vs);

      assertEquals(new Color(0x102030), copy.getVSAssemblyInfo().getFormat().getBackground());
      assertEquals(new Color(0xffeb3b),
                   info(copy, "Text").getFormat().getForeground());
      assertEquals(new Color(0x004d40), info(copy, "Table").getFormat().getBackground());
      ChartVSAssemblyInfo copied = info(copy, "Chart");
      assertInstanceOf(BluesColorFrame.class, copied.getVSChartInfo().getColorFrame(),
                       "a ramp without the author flag is not replaced");
      assertEquals(Color.MAGENTA, ((StaticColorFrameWrapper) ((VSChartAggregateRef)
         copied.getVSChartInfo().getYField(0)).getColorFrameWrapper()).getUserColor());
      assertEquals(Color.ORANGE,
                   copied.getChartDescriptor().getPlotDescriptor().getXGridColor());
      assertEquals(Map.of("NJ", Color.CYAN), copy.getDimensionColors("state"));
      assertEquals(List.of(Color.GREEN), copy.getSharedPalette("state"));
   }

   // Feature #85036: the dark stops are chosen at draw, so the copy draws the light ones
   @Test
   void aRampDrawsItsLightStopsOnCopies() {
      for(LinearColorFrameWrapper ramp : List.of(new TealColorFrameWrapper(),
                                                 new AmberColorFrameWrapper()))
      {
         ramp.setAuthorRamp(ramp instanceof AmberColorFrameWrapper);
         Viewsheet vs = sheet(VizMark.MODERN_DARK);
         VSChartInfo cinfo = chart(vs, "Chart", GraphTypes.CHART_BAR).getVSChartInfo();
         VSAestheticRef color = new VSAestheticRef();
         color.setDataRef(measure("sales"));
         color.setRTDataRef(measure("sales"));
         color.setVisualFrameWrapper(ramp);
         cinfo.setColorField(color);

         Viewsheet copy = lighten(vs);

         HouseSequentialColorFrame drawn = drawnRamp(info(copy, "Chart"));
         assertFalse(drawn.isDark());
         assertEquals(((LinearColorFrame) ramp.getVisualFrame()).getColor(1.0),
                      drawn.getColor(1.0));
         assertTrue(drawnRamp(info(vs, "Chart")).isDark(), "the original still draws dark");
      }
   }

   private static HouseSequentialColorFrame drawnRamp(ChartVSAssemblyInfo info) {
      DefaultDataSet data = new DefaultDataSet(new Object[][] {
         { "state", "Sum(sales)" }, { "NJ", 1.0 }, { "NY", 9.0 } });
      ColorFrame frame = GraphGenerator.getGenerator(
         info, null, data, new VariableTable(), null, XSourceInfo.NONE, null)
         .createEGraph().getElement(0).getColorFrame();
      return assertInstanceOf(HouseSequentialColorFrame.class, frame);
   }

   // F2: what the clone of a chart shares with the live one

   @Test
   void theLiveChartKeepsItsRuntimeFieldsAndAxes() {
      for(int type : new int[] { GraphTypes.CHART_BAR, GraphTypes.CHART_CANDLE,
                                 GraphTypes.CHART_GANTT, GraphTypes.CHART_TREE })
      {
         Viewsheet vs = sheet(VizMark.MODERN_DARK);
         ChartVSAssembly chart = chart(vs, "Chart", type);
         runtimeFields(chart);
         ChartFormatDefaults.fix(info(vs, "Chart"));
         Map<String, String> before = LookDump.of(vs);

         Viewsheet copy = lighten(vs);
         ChartFormatDefaults.fix(info(copy, "Chart"));

         assertEquals(List.of(), LookDump.diff(before, LookDump.of(vs)), "chart type " + type);
         // kept on the copy, not dropped, as a script may have changed them
         AxisDescriptor axis =
            ((ChartVSAssemblyInfo) info(copy, "Chart")).getVSChartInfo().getRTAxisDescriptor();
         assertFalse(axis.isLineVisible());
         assertEquals(VSChartChromeDefaults.labelColor(VizContext.of(VizMark.MODERN_LIGHT)),
                      axis.getAxisLabelTextFormat().getDefaultFormat().getColor());
      }
   }

   @Test
   void aScriptMadeRuntimeDescriptorIsLight() {
      Viewsheet vs = sheet(VizMark.MODERN_DARK);
      ChartVSAssemblyInfo info =
         (ChartVSAssemblyInfo) chart(vs, "Chart", GraphTypes.CHART_BAR).getVSAssemblyInfo();
      ChartDescriptor runtime = (ChartDescriptor) info.getChartDescriptor().clone();
      runtime.getPlotDescriptor().setYGridColor(Color.PINK, CompositeValue.Type.USER);
      info.setRTChartDescriptor(runtime);

      PlotDescriptor plot =
         ((ChartVSAssemblyInfo) info(lighten(vs), "Chart")).getRTChartDescriptor()
            .getPlotDescriptor();

      assertEquals(VSChartChromeDefaults.gridlineColor(VizContext.of(VizMark.MODERN_LIGHT)),
                   plot.getXGridColor());
      assertEquals(Color.PINK, plot.getYGridColor());
   }

   // print layout header and footer texts are not assemblies of the sheet
   @Test
   void printLayoutTextsAreLight() {
      Viewsheet vs = sheet(null);
      TextVSAssembly header = new TextVSAssembly(vs, "Header");
      header.getVSAssemblyInfo().setVizMark(VizMark.MODERN_DARK);
      header.initDefaultFormat();
      PrintLayout layout = new PrintLayout();
      layout.setPrintInfo(new PrintInfo());
      layout.setHeaderLayouts(new ArrayList<>(List.of(new VSEditableAssemblyLayout(
         header.getVSAssemblyInfo(), "Header", new Point(), new Dimension(100, 20)))));
      vs.getLayoutInfo().setPrintLayout(layout);
      Color dark = header.getVSAssemblyInfo().getFormat().getForeground();

      assertTrue(VizModernizeUtil.hasDarkContent(vs));
      Viewsheet copy = lighten(vs);

      VSAssemblyInfo copied = ((VSEditableAssemblyLayout)
         copy.getLayoutInfo().getPrintLayout().getHeaderLayouts().get(0)).getInfo();
      assertEquals(VizMark.MODERN_LIGHT, copied.getVizMark());
      assertNotEquals(dark, copied.getFormat().getForeground());
      assertEquals(dark, header.getVSAssemblyInfo().getFormat().getForeground());
   }

   // A15

   @Test
   void darkContentIsFoundAnywhere() {
      assertFalse(VizModernizeUtil.hasDarkContent(null));

      for(VizMark mark : new VizMark[] { null, VizMark.MODERN_LIGHT }) {
         Viewsheet vs = sheet(mark);
         add(new TextVSAssembly(vs, "Text"));
         embed(vs, "Child", mark);
         assertFalse(VizModernizeUtil.hasDarkContent(vs));

         Viewsheet hidden = vs.clone();
         ((VSAssembly) hidden.getAssembly("Text")).getVSAssemblyInfo()
            .setVizMark(VizMark.MODERN_DARK);
         ((VSAssembly) hidden.getAssembly("Text")).getVSAssemblyInfo().setVisibleValue("hide");
         assertTrue(VizModernizeUtil.hasDarkContent(hidden), "a bookmark can show it");

         embed((Viewsheet) vs.getAssembly("Child"), "Grandchild", VizMark.MODERN_DARK);
         assertTrue(VizModernizeUtil.hasDarkContent(vs));
      }

      assertTrue(VizModernizeUtil.hasDarkContent(sheet(VizMark.MODERN_DARK)), "only the page");
   }

   private static void assertNoDarkColor(Map<String, String> look) {
      look.values().retainAll(Set.of("ff49454f", "#1c1b1f", "ff1c1b1f", "0xe6e0e9", "ffe6e0e9",
                                     "ffcac4d0", "0xcac4d0", "ff4a484f", "ff4fa5ff"));
      assertEquals(Map.of(), look);
   }

   /**
    * Without the order of a set, the flag of the object's default ink, which nothing reads, and
    * runtime values that only one of the two resolved so far.
    */
   private static List<String> look(List<String> diff) {
      String objectInkFlag = ".fmtInfo.fmtmap{" + TableDataPath.OBJECT + ",-1,[]}.deffmt.fgValDefined";
      return diff.stream()
         .filter(line -> !line.contains(".actionNames[") && !line.startsWith(objectInkFlag) &&
                         !line.matches(".*\\.(rvalue|robj|fg|bg): null / .*")).toList();
   }

   private static VSAssemblyInfo create(Class<?> type, VizMark mark) throws Exception {
      VSAssemblyInfo info = (VSAssemblyInfo) type.getDeclaredConstructor().newInstance();
      info.setVizMark(mark);
      info.initDefaultFormat();
      return info;
   }

   private static Viewsheet lighten(Viewsheet vs) {
      Map<String, String> before = LookDump.of(vs);
      Viewsheet copy = vs.clone();
      assertTrue(VizModernizeUtil.applyLightForExport(copy) > 0);
      assertEquals(List.of(), LookDump.diff(before, LookDump.of(vs)), "the original is unchanged");
      return copy;
   }

   private static Viewsheet sheet(VizMark mark) {
      SreeEnv.setProperty("viewsheet.modernVisualization", String.valueOf(mark != null));
      SreeEnv.setProperty("viewsheet.darkMode", String.valueOf(mark == VizMark.MODERN_DARK));
      Viewsheet vs = new Viewsheet();
      vs.getVSAssemblyInfo().initDefaultFormat();
      assertEquals(mark, vs.getVSAssemblyInfo().getVizMark());
      return vs;
   }

   private static <T extends VSAssembly> T add(T assembly) {
      assembly.initDefaultFormat();
      assembly.getViewsheet().addAssembly(assembly);
      return assembly;
   }

   private static <T extends VSAssembly> T add(T assembly, VizMark mark) {
      assembly.getVSAssemblyInfo().setVizMark(mark);
      return add(assembly);
   }

   private static Viewsheet embed(Viewsheet host, String name, VizMark mark) {
      Viewsheet child = sheet(mark);
      child.getVSAssemblyInfo().setName(name);
      add(new TableVSAssembly(child, "Table"));
      host.addAssembly(child);
      return child;
   }

   private static Viewsheet mixedSheet(VizMark sheetMark) {
      Viewsheet vs = sheet(sheetMark);

      for(VizMark mark : new VizMark[] { null, VizMark.MODERN_LIGHT, VizMark.MODERN_DARK }) {
         String prefix = mark == null ? "Legacy" : mark == VizMark.MODERN_LIGHT ? "Light" : "Dark";
         add(new TableVSAssembly(vs, prefix + "Table"), mark);
         add(new SelectionListVSAssembly(vs, prefix + "List"), mark);
         chart(vs, prefix + "Chart", GraphTypes.CHART_BAR, mark);
      }

      bottomTabs(vs, null);
      return vs;
   }

   /** A bottom-tabs strip with a child that no longer stands on it. */
   private static void bottomTabs(Viewsheet vs, VizMark mark) {
      TextVSAssembly child = add(new TextVSAssembly(vs, "TabChild"), mark);
      child.getVSAssemblyInfo().setPixelOffset(new Point(10, 40));
      TabVSAssembly tab = add(new TabVSAssembly(vs, "Tab"), mark);
      tab.getVSAssemblyInfo().setPixelOffset(new Point(10, 300));
      ((TabVSAssemblyInfo) tab.getVSAssemblyInfo()).setBottomTabsValue(true);
      tab.setAssemblies(new String[] { "TabChild" });
   }

   private static ChartVSAssembly chart(Viewsheet vs, String name, int type) {
      return chart(vs, name, type, vs.getVSAssemblyInfo().getVizMark());
   }

   private static ChartVSAssembly chart(Viewsheet vs, String name, int type, VizMark mark) {
      ChartVSAssembly chart = new ChartVSAssembly(vs, name);
      chart.getVSAssemblyInfo().setVizMark(mark);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      VSChartInfo cinfo = switch(type) {
         case GraphTypes.CHART_CANDLE -> new CandleVSChartInfo();
         case GraphTypes.CHART_GANTT -> new GanttVSChartInfo();
         case GraphTypes.CHART_TREE -> new RelationVSChartInfo();
         case GraphTypes.CHART_RADAR -> new RadarVSChartInfo();
         case GraphTypes.CHART_MAP -> new VSMapInfo();
         default -> new DefaultVSChartInfo();
      };
      cinfo.setChartType(type);
      cinfo.addXField(dimension("state"));
      cinfo.addYField(measure("sales"));
      VSAestheticRef colour = new VSAestheticRef();
      colour.setDataRef(dimension("product"));
      colour.setVisualFrame(new inetsoft.graph.aesthetic.CategoricalColorFrame());
      cinfo.setColorField(colour);

      if(cinfo instanceof GanttVSChartInfo gantt) {
         gantt.setStartField(measure("start"));
         gantt.setMilestoneField(measure("milestone"));
      }

      info.setVSChartInfo(cinfo);
      info.initDefaultFormat();
      vs.addAssembly(chart);
      return chart;
   }

   /** The runtime fields a view run leaves, each with an axis of its own. */
   private static void runtimeFields(ChartVSAssembly chart) {
      VSChartInfo cinfo = chart.getVSChartInfo();
      AxisDescriptor axis = (AxisDescriptor) cinfo.getAxisDescriptor().clone();
      axis.setColumnLabelTextFormat("sales", new CompositeTextFormat());
      cinfo.setRTAxisDescriptor(axis);
      cinfo.setRTAxisDescriptor2((AxisDescriptor) cinfo.getAxisDescriptor2().clone());
      cinfo.setRTXFields(new ChartRef[] { withAxis(dimension("state")) });
      cinfo.setRTYFields(new ChartRef[] { withAxis(measure("sales")) });

      if(cinfo instanceof CandleVSChartInfo candle) {
         candle.setRTOpenField(withAxis(measure("open")));
         candle.setRTCloseField(withAxis(measure("close")));
         candle.setRTHighField(withAxis(measure("high")));
         candle.setRTLowField(withAxis(measure("low")));
      }
      else if(cinfo instanceof GanttVSChartInfo gantt) {
         gantt.setRTStartField(withAxis(measure("start")));
         gantt.setRTEndField(withAxis(measure("end")));
         gantt.setRTMilestoneField(withAxis(measure("milestone")));
      }
      else if(cinfo instanceof RelationVSChartInfo relation) {
         relation.setRTSourceField(withAxis(dimension("from")));
         relation.setRTTargetField(withAxis(measure("to")));
      }

      chart.getVSAssemblyInfo().seedChromeDefaults(VizContext.of(chart.getVSAssemblyInfo()));
      axis.setLineVisible(false);
   }

   private static <T extends VSChartRef> T withAxis(T ref) {
      ref.setRTAxisDescriptor(new AxisDescriptor());
      return ref;
   }

   private static VSChartDimensionRef dimension(String name) {
      VSChartDimensionRef ref =
         new VSChartDimensionRef(new ColumnRef(new AttributeRef(null, name)));
      ref.setGroupColumnValue(name);
      return ref;
   }

   private static VSChartAggregateRef measure(String name) {
      VSChartAggregateRef ref = new VSChartAggregateRef();
      ref.setDataRef(new ColumnRef(new AttributeRef(null, name)));
      ref.setColumnValue(name);
      ref.setFormulaValue("Sum");
      return ref;
   }

   private static SelectionValue value(String label, VSCompositeFormat format) {
      SelectionValue value = new SelectionValue(label, label);
      value.setFormat(format);
      return value;
   }

   private static VSCompositeFormat detail(VSAssembly assembly) {
      VSCompositeFormat format = assembly.getVSAssemblyInfo().getFormatInfo()
         .getFormat(new TableDataPath(-1, TableDataPath.DETAIL));
      assertEquals(VSObjectChromeDefaults.darkForegroundValue(),
                   format.getDefaultFormat().getForegroundValue(), "premise: a dark cell");
      return format;
   }

   @SuppressWarnings("unchecked")
   private static <T extends VSAssemblyInfo> T info(Viewsheet vs, String name) {
      return (T) ((VSAssembly) vs.getAssembly(name)).getVSAssemblyInfo();
   }
}
