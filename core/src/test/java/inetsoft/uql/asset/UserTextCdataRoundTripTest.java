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
package inetsoft.uql.asset;

import inetsoft.report.Hyperlink;
import inetsoft.report.TableCellBinding;
import inetsoft.report.TableDataPath;
import inetsoft.report.composition.graph.ConfidenceIntervalWrapper;
import inetsoft.report.composition.graph.GraphTarget;
import inetsoft.report.composition.graph.PercentageWrapper;
import inetsoft.report.composition.graph.QuantileWrapper;
import inetsoft.report.filter.SumFormula;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.storage.BlobStorageManager;
import inetsoft.test.*;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.XConstants;
import inetsoft.uql.asset.internal.AssetFolder;
import inetsoft.uql.erm.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XEmbeddedTable;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Element;

import java.io.ByteArrayInputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #77850: user text holding {@code ]]>} (a Visible/Enabled/title expression such as
 * {@code =a[b[0]]>1}, a label, a column alias or description, a logical model description,
 * or the name/alias of a dashboard) was written raw into CDATA, so the saved viewsheet,
 * worksheet or logical model could not be read back. For an asset entry, every sheet that
 * embeds or depends on the asset could not be read back. Each case saves the whole asset
 * through the production storage ({@link BlobIndexedStorage#putXMLSerializable}), loads it
 * with {@link BlobIndexedStorage#getXMLSerializable} (which runs the owner's parseXML) and
 * checks the text comes back exactly.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("slow")
class UserTextCdataRoundTripTest {
   private static final String JS = "=a[b[0]]>1";
   private static final String TEXT = "x ]]> y ]]>]]> z";
   private static final String NAME = "Q1]]>Q2";

   @Autowired
   private BlobStorageManager blobStorageManager;

   private BlobIndexedStorage storage;
   private final List<String> keys = new ArrayList<>();

   @BeforeEach
   void setUp() {
      storage = new BlobIndexedStorage(blobStorageManager);
   }

   @AfterEach
   void tearDown() {
      keys.forEach(storage::remove);
      keys.clear();
   }

   @Test
   void viewsheetVisibleAndEnabledExpressions() throws Exception {
      Viewsheet vs = new Viewsheet();
      TextVSAssembly text = new TextVSAssembly(vs, "Text1");
      text.getVSAssemblyInfo().setVisibleValue(JS);
      vs.addAssembly(text);
      TextVSAssembly text2 = new TextVSAssembly(vs, "Text2");
      text2.getVSAssemblyInfo().setEnabledValue(JS + " && " + JS);
      vs.addAssembly(text2);

      Viewsheet back = (Viewsheet) roundTrip(viewsheetEntry("vs77850v"), vs);

      assertEquals(JS, back.getAssembly("Text1").getVSAssemblyInfo().getVisibleValue());
      assertEquals(JS + " && " + JS,
                   back.getAssembly("Text2").getVSAssemblyInfo().getEnabledValue());
   }

   @Test
   void viewsheetTitle() throws Exception {
      Viewsheet vs = new Viewsheet();
      CheckBoxVSAssembly check = new CheckBoxVSAssembly(vs, "CheckBox1");
      ((CheckBoxVSAssemblyInfo) check.getVSAssemblyInfo()).setTitleValue(TEXT);
      vs.addAssembly(check);

      Viewsheet back = (Viewsheet) roundTrip(viewsheetEntry("vs77850t"), vs);

      assertEquals(TEXT, ((CheckBoxVSAssemblyInfo) back.getAssembly("CheckBox1")
         .getVSAssemblyInfo()).getTitleValue());
   }

   @Test
   void viewsheetEmbeddedListLabelsAndValues() throws Exception {
      Viewsheet vs = new Viewsheet();
      CheckBoxVSAssembly check = new CheckBoxVSAssembly(vs, "CheckBox1");
      ListData data = new ListData();
      data.setDataType(XSchema.STRING);
      data.setLabels(new String[] { TEXT, "plain" });
      data.setValues(new Object[] { "v]]>1", "v2" });
      ((CheckBoxVSAssemblyInfo) check.getVSAssemblyInfo()).setListData(data);
      vs.addAssembly(check);

      Viewsheet back = (Viewsheet) roundTrip(viewsheetEntry("vs77850l"), vs);

      ListData dback = ((CheckBoxVSAssemblyInfo) back.getAssembly("CheckBox1")
         .getVSAssemblyInfo()).getListData();
      assertArrayEquals(new String[] { TEXT, "plain" }, dback.getLabels());
      assertArrayEquals(new Object[] { "v]]>1", "v2" }, dback.getValues());
   }

   @Test
   void viewsheetTabLabels() throws Exception {
      Viewsheet vs = new Viewsheet();
      TabVSAssembly tab = new TabVSAssembly(vs, "Tab1");
      ((TabVSAssemblyInfo) tab.getVSAssemblyInfo()).setLabelsValue(new String[] { TEXT, "B" });
      vs.addAssembly(tab);

      Viewsheet back = (Viewsheet) roundTrip(viewsheetEntry("vs77850tab"), vs);

      assertArrayEquals(new String[] { TEXT, "B" },
                        ((TabVSAssemblyInfo) back.getAssembly("Tab1").getVSAssemblyInfo())
                           .getLabelsValue());
   }

   @Test
   void viewsheetSubmitLabel() throws Exception {
      Viewsheet vs = new Viewsheet();
      SubmitVSAssembly submit = new SubmitVSAssembly(vs, "Submit1");
      ((SubmitVSAssemblyInfo) submit.getVSAssemblyInfo()).setLabelName(TEXT);
      vs.addAssembly(submit);

      Viewsheet back = (Viewsheet) roundTrip(viewsheetEntry("vs77850s"), vs);

      assertEquals(TEXT, ((SubmitVSAssemblyInfo) back.getAssembly("Submit1")
         .getVSAssemblyInfo()).getLabelName());
   }

   @Test
   void viewsheetChartAxisTitle() throws Exception {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      ((ChartVSAssemblyInfo) chart.getVSAssemblyInfo()).getChartDescriptor()
         .getTitlesDescriptor().getXTitleDescriptor().setTitleValue(JS);
      vs.addAssembly(chart);

      Viewsheet back = (Viewsheet) roundTrip(viewsheetEntry("vs77850ax"), vs);

      assertEquals(JS, ((ChartVSAssemblyInfo) back.getAssembly("Chart1").getVSAssemblyInfo())
         .getChartDescriptor().getTitlesDescriptor().getXTitleDescriptor().getTitleValue());
   }

   @Test
   void viewsheetChartBindingValues() throws Exception {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      ChartVSAssemblyInfo chinfo = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      VSChartDimensionRef dim = new VSChartDimensionRef();
      dim.setGroupColumnValue("d" + TEXT);
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setColumnValue("m" + TEXT);
      agg.setSecondaryColumnValue("s" + TEXT);
      chinfo.getVSChartInfo().addXField(dim);
      chinfo.getVSChartInfo().addYField(agg);
      vs.addAssembly(chart);

      Viewsheet back = (Viewsheet) roundTrip(viewsheetEntry("vs77850b"), vs);

      ChartVSAssemblyInfo chback =
         (ChartVSAssemblyInfo) back.getAssembly("Chart1").getVSAssemblyInfo();
      assertEquals("d" + TEXT,
                   ((VSDimensionRef) chback.getVSChartInfo().getXField(0)).getGroupColumnValue());
      VSAggregateRef aback = (VSAggregateRef) chback.getVSChartInfo().getYField(0);
      assertEquals("m" + TEXT, aback.getColumnValue());
      assertEquals("s" + TEXT, aback.getSecondaryColumnValue());
   }

   /**
    * The rvalue attribute of &lt;visible&gt; is set by a script ({@code Text1.visible = ...}
    * calls VSAssemblyInfo.setVisible(String)) and was written unescaped.
    */
   @Test
   void viewsheetVisibleRuntimeValueAttributeIsEscaped() throws Exception {
      Viewsheet vs = new Viewsheet();
      TextVSAssembly text = new TextVSAssembly(vs, "Text1");
      text.getVSAssemblyInfo().setVisible("x<&\"y");
      vs.addAssembly(text);
      TextVSAssembly text2 = new TextVSAssembly(vs, "Text2");
      text2.getVSAssemblyInfo().setVisible("false");
      vs.addAssembly(text2);

      Viewsheet back = (Viewsheet) roundTrip(viewsheetEntry("vs77850r"), vs);

      assertNotNull(back.getAssembly("Text1"));
      // an ordinary runtime value is still restored
      assertFalse(back.getAssembly("Text2").getVSAssemblyInfo().isVisible());
   }

   /**
    * Bug #85074: the N of an aggregate (Nth Largest), the N / ranking column / sort-by of a
    * dimension and the other dynamic values of a binding were written without escaping.
    */
   @Test
   void viewsheetChartBindingNExpressions() throws Exception {
      final String n = "var a = [1, 5]; var b = [1]; a[b[0]]>1 ? 1 : 2";
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      ChartVSAssemblyInfo chinfo = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      VSChartDimensionRef dim = new VSChartDimensionRef();
      dim.setGroupColumnValue("d");
      dim.setRankingOptionValue("=" + n);
      dim.setRankingNValue("=" + n);
      dim.setRankingColValue("rc" + TEXT);
      dim.setSortByColValue("sb" + TEXT);
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setColumnValue("m");
      agg.setNValue("=" + n);
      agg.setPercentageOptionValue("=" + n);
      chinfo.getVSChartInfo().addXField(dim);
      chinfo.getVSChartInfo().addYField(agg);
      vs.addAssembly(chart);

      Viewsheet back = (Viewsheet) roundTrip(viewsheetEntry("vs85074c"), vs);

      ChartVSAssemblyInfo chback =
         (ChartVSAssemblyInfo) back.getAssembly("Chart1").getVSAssemblyInfo();
      VSDimensionRef dback = (VSDimensionRef) chback.getVSChartInfo().getXField(0);
      assertEquals("=" + n, dback.getRankingOptionValue());
      assertEquals("=" + n, dback.getRankingNValue());
      assertEquals("rc" + TEXT, dback.getRankingColValue());
      assertEquals("sb" + TEXT, dback.getSortByColValue());
      VSAggregateRef aback = (VSAggregateRef) chback.getVSChartInfo().getYField(0);
      assertEquals("=" + n, aback.getNValue());
      assertEquals("=" + n, aback.getPercentageOptionValue());
   }

   @Test
   void viewsheetTextScalarBindingNExpression() throws Exception {
      final String n = "=a[b[0]]>1 ? 1 : 2";
      Viewsheet vs = new Viewsheet();
      TextVSAssembly text = new TextVSAssembly(vs, "Text1");
      ScalarBindingInfo binding = new ScalarBindingInfo();
      binding.setTableName("Query1");
      binding.setColumnValue("c" + TEXT);
      binding.setColumn2Value("c2" + TEXT);
      binding.setAggregateValue("Nth Largest");
      binding.setNValue(n);
      ((TextVSAssemblyInfo) text.getVSAssemblyInfo()).setScalarBindingInfo(binding);
      vs.addAssembly(text);

      Viewsheet back = (Viewsheet) roundTrip(viewsheetEntry("vs85074t"), vs);

      ScalarBindingInfo bback = ((TextVSAssemblyInfo) back.getAssembly("Text1")
         .getVSAssemblyInfo()).getScalarBindingInfo();
      assertEquals(n, bback.getNValue());
      assertEquals("c" + TEXT, bback.getColumnValue());
      assertEquals("c2" + TEXT, bback.getColumn2Value());
   }

   @Test
   void viewsheetSliderRangeExpressions() throws Exception {
      final String js = "=a[b[0]]>1 ? 1 : 2";
      Viewsheet vs = new Viewsheet();
      SliderVSAssembly slider = new SliderVSAssembly(vs, "Slider1");
      SliderVSAssemblyInfo sinfo = (SliderVSAssemblyInfo) slider.getVSAssemblyInfo();
      sinfo.setMaxValue(js + "+1");
      sinfo.setMinValue(js + "+2");
      sinfo.setIncrementValue(js + "+3");
      vs.addAssembly(slider);
      GaugeVSAssembly gauge = new GaugeVSAssembly(vs, "Gauge1");
      GaugeVSAssemblyInfo ginfo = (GaugeVSAssemblyInfo) gauge.getVSAssemblyInfo();
      ginfo.setMaxValue(js + "+1");
      ginfo.setMinValue(js + "+2");
      ginfo.setMajorIncValue(js + "+3");
      ginfo.setMinorIncValue(js + "+4");
      ginfo.setTargetValue(js + "+5");
      vs.addAssembly(gauge);

      Viewsheet back = (Viewsheet) roundTrip(viewsheetEntry("vs85074s"), vs);

      SliderVSAssemblyInfo sback = (SliderVSAssemblyInfo) back.getAssembly("Slider1")
         .getVSAssemblyInfo();
      assertEquals(js + "+1", sback.getMaxValue());
      assertEquals(js + "+2", sback.getMinValue());
      assertEquals(js + "+3", sback.getIncrementValue());
      GaugeVSAssemblyInfo gback = (GaugeVSAssemblyInfo) back.getAssembly("Gauge1")
         .getVSAssemblyInfo();
      assertEquals(js + "+1", gback.getMaxValue());
      assertEquals(js + "+2", gback.getMinValue());
      assertEquals(js + "+3", gback.getMajorIncValue());
      assertEquals(js + "+4", gback.getMinorIncValue());
      assertEquals(js + "+5", gback.getTargetValue());
   }

   @Test
   void viewsheetInputBindingColumnAndRow() throws Exception {
      Viewsheet vs = new Viewsheet();
      TextInputVSAssembly input = new TextInputVSAssembly(vs, "TextInput1");
      TextInputVSAssemblyInfo info = (TextInputVSAssemblyInfo) input.getVSAssemblyInfo();
      info.setTableName("T]]>1");
      info.setColumnValue("c" + TEXT);
      info.setRowValue("r" + TEXT);
      vs.addAssembly(input);

      Viewsheet back = (Viewsheet) roundTrip(viewsheetEntry("vs85074i"), vs);

      TextInputVSAssemblyInfo iback = (TextInputVSAssemblyInfo) back.getAssembly("TextInput1")
         .getVSAssemblyInfo();
      assertEquals("T]]>1", iback.getTableName());
      assertEquals("c" + TEXT, iback.getColumnValue());
      assertEquals("r" + TEXT, iback.getRowValue());
   }

   @Test
   void worksheetColumnAliasCaptionDescriptionAndView() throws Exception {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly table = new EmbeddedTableAssembly(ws, "T1");
      table.setEmbeddedData(new XEmbeddedTable(new String[] { XSchema.INTEGER },
                                               new Object[][] { { "id" }, { 1 } }));
      ws.addAssembly(table);
      ColumnSelection columns = table.getColumnSelection(false);
      ColumnRef column = (ColumnRef) columns.getAttribute("id");
      column.setAlias("a" + TEXT);
      column.setCaption("c" + TEXT);
      column.setDescription("d" + TEXT);
      column.setView("v" + TEXT);
      table.setColumnSelection(columns, false);

      Worksheet back = (Worksheet) roundTrip(worksheetEntry("ws77850"), ws);
      ColumnRef cback = (ColumnRef) ((TableAssembly) back.getAssembly("T1"))
         .getColumnSelection(false).getAttribute("a" + TEXT);

      assertNotNull(cback, "column by alias");
      assertEquals("a" + TEXT, cback.getAlias());
      assertEquals("c" + TEXT, cback.getCaption());
      assertEquals("d" + TEXT, cback.getDescription());
      assertEquals("v" + TEXT, cback.getView());
   }

   @Test
   void logicalModelEntityModelAndAttributeDescriptions() throws Exception {
      XLogicalModel lm = new XLogicalModel("LM");
      lm.setDescription("m" + TEXT);
      XEntity entity = new XEntity("E");
      entity.setDescription("e" + TEXT);
      XAttribute attr = new XAttribute("A", "T", "C");
      attr.setDescription("a" + TEXT);
      entity.addAttribute(attr);
      lm.addEntity(entity);

      AssetEntry entry = new AssetEntry(AssetRepository.QUERY_SCOPE,
                                        AssetEntry.Type.LOGIC_MODEL, "DS/LM", null, orgID());
      XLogicalModel back = (XLogicalModel) roundTrip(entry, lm);

      assertEquals("m" + TEXT, back.getDescription());
      assertEquals("e" + TEXT, back.getEntity("E").getDescription());
      assertEquals("a" + TEXT, back.getEntity("E").getAttribute("A").getDescription());
   }

   /**
    * A dashboard named or aliased with ]]> doesn't break the folder that holds it (folders are
    * not stored as XML), but every sheet that embeds, mirrors or depends on it writes its
    * AssetEntry, so those sheets could not be read back.
    */
   @Test
   void dependentViewsheetOfAssetNamedWithCdataEnd() throws Exception {
      AssetEntry dashboard = viewsheetEntry(NAME);
      dashboard.setAlias("alias " + NAME);
      AssetEntry base = worksheetEntry("base");
      base.setProperty("_description_", "d" + TEXT);

      Viewsheet vs = new Viewsheet();
      vs.setBaseEntry(base);
      vs.addOuterDependency(dashboard);

      Viewsheet back = (Viewsheet) roundTrip(viewsheetEntry("dependent77850"), vs);

      AssetEntry[] deps = back.getOuterDependencies();
      assertEquals(1, deps.length);
      assertEquals(NAME, deps[0].getName());
      assertEquals(dashboard.toIdentifier(), deps[0].toIdentifier());
      assertEquals("alias " + NAME, deps[0].getAlias());
      assertEquals("d" + TEXT, back.getBaseEntry().getProperty("_description_"));
   }

   @Test
   void assetFolderHoldingAssetNamedWithCdataEnd() throws Exception {
      AssetEntry dashboard = viewsheetEntry(NAME);
      dashboard.setAlias("alias " + NAME);
      AssetFolder folder = new AssetFolder();
      folder.addEntry(dashboard);
      folder.addEntry(viewsheetEntry("sibling"));

      // the legacy XML storage path (XMLIndexedStorage) writes the folder as XML
      AssetFolder back = new AssetFolder();
      back.parseXML(Tool.parseXML(new java.io.ByteArrayInputStream(
         AbstractIndexedStorage.encodeXMLSerializable(folder, "1^1^__NULL__^/^" + orgID())),
                                  "UTF-8", false, false).getDocumentElement());

      assertTrue(back.containsEntry(dashboard));
      assertEquals("alias " + NAME, back.getEntry(dashboard).getAlias());
      assertTrue(back.containsEntry(viewsheetEntry("sibling")));
   }

   // Bug #85688: more writers concatenated user expressions, names and data values into CDATA

   @Test
   void viewsheetFormatColorExpressions() throws Exception {
      Viewsheet vs = new Viewsheet();
      TextVSAssembly text = new TextVSAssembly(vs, "Text1");
      text.getVSAssemblyInfo().getFormat().getUserDefinedFormat().setForegroundValue(JS);
      text.getVSAssemblyInfo().getFormat().getUserDefinedFormat().setBackgroundValue(JS);
      vs.addAssembly(text);

      Viewsheet back = (Viewsheet) roundTrip(viewsheetEntry("vs85688f"), vs);

      VSFormat format = back.getAssembly("Text1").getVSAssemblyInfo().getFormat()
         .getUserDefinedFormat();
      assertEquals(JS, format.getForegroundValue());
      assertEquals(JS, format.getBackgroundValue());
   }

   @Test
   void viewsheetCalendarAndComboBoxDateRange() throws Exception {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssembly calendar = new CalendarVSAssembly(vs, "Calendar1");
      CalendarVSAssemblyInfo cinfo = (CalendarVSAssemblyInfo) calendar.getVSAssemblyInfo();
      cinfo.setMinValue(JS + "+1");
      cinfo.setMaxValue(JS + "+2");
      vs.addAssembly(calendar);
      ComboBoxVSAssembly combo = new ComboBoxVSAssembly(vs, "ComboBox1");
      ComboBoxVSAssemblyInfo binfo = (ComboBoxVSAssemblyInfo) combo.getVSAssemblyInfo();
      binfo.setMinDateValue(JS + "+3");
      binfo.setMaxDateValue(JS + "+4");
      vs.addAssembly(combo);

      Viewsheet back = (Viewsheet) roundTrip(viewsheetEntry("vs85688c"), vs);

      // the user defined range has no getter for the design value, so check what is rewritten
      String xml = xml(back.getAssembly("Calendar1").getVSAssemblyInfo()::writeXML);
      Element range = (Element) parse(xml).getElementsByTagName("userDefinedRange").item(0);
      assertEquals(JS + "+1", Tool.getChildValueByTagName(range, "min"));
      assertEquals(JS + "+2", Tool.getChildValueByTagName(range, "max"));
      ComboBoxVSAssemblyInfo bback =
         (ComboBoxVSAssemblyInfo) back.getAssembly("ComboBox1").getVSAssemblyInfo();
      assertEquals(JS + "+3", bback.getMinDateValue());
      assertEquals(JS + "+4", bback.getMaxDateValue());
   }

   @Test
   void viewsheetGaugeImageSelectionAndSliderValues() throws Exception {
      Viewsheet vs = new Viewsheet();
      GaugeVSAssembly gauge = new GaugeVSAssembly(vs, "Gauge1");
      ((GaugeVSAssemblyInfo) gauge.getVSAssemblyInfo()).setValueFillColorValue(JS);
      vs.addAssembly(gauge);
      ImageVSAssembly image = new ImageVSAssembly(vs, "Image1");
      ((ImageVSAssemblyInfo) image.getVSAssemblyInfo()).setImageValue(JS);
      vs.addAssembly(image);
      SelectionListVSAssembly list = new SelectionListVSAssembly(vs, "List1");
      SelectionListVSAssemblyInfo linfo = (SelectionListVSAssemblyInfo) list.getVSAssemblyInfo();
      linfo.setMeasureValue(JS);
      linfo.setFormulaValue(JS);
      linfo.setSearchString("x]]>y");
      vs.addAssembly(list);
      SelectionTreeVSAssembly tree = new SelectionTreeVSAssembly(vs, "Tree1");
      SelectionTreeVSAssemblyInfo tinfo = (SelectionTreeVSAssemblyInfo) tree.getVSAssemblyInfo();
      tinfo.setParentIDValue(JS + "+1");
      tinfo.setIDValue(JS + "+2");
      tinfo.setLabelValue(JS + "+3");
      vs.addAssembly(tree);
      SliderVSAssembly slider = new SliderVSAssembly(vs, "Slider1");
      SliderVSAssemblyInfo sinfo = (SliderVSAssemblyInfo) slider.getVSAssemblyInfo();
      sinfo.getFormat().getUserDefinedFormat().setFormatValue(XConstants.DECIMAL_FORMAT);
      sinfo.getFormat().getUserDefinedFormat().setFormatExtentValue("0']]>'");
      vs.addAssembly(slider);

      Viewsheet back = (Viewsheet) roundTrip(viewsheetEntry("vs85688g"), vs);

      assertEquals(JS, ((GaugeVSAssemblyInfo) back.getAssembly("Gauge1").getVSAssemblyInfo())
         .getValueFillColorValue());
      assertEquals(JS, ((ImageVSAssemblyInfo) back.getAssembly("Image1").getVSAssemblyInfo())
         .getImageValue());
      SelectionListVSAssemblyInfo lback =
         (SelectionListVSAssemblyInfo) back.getAssembly("List1").getVSAssemblyInfo();
      assertEquals(JS, lback.getMeasureValue());
      assertEquals(JS, lback.getFormulaValue());
      SelectionTreeVSAssemblyInfo tback =
         (SelectionTreeVSAssemblyInfo) back.getAssembly("Tree1").getVSAssemblyInfo();
      assertEquals(JS + "+1", tback.getParentIDValue());
      assertEquals(JS + "+2", tback.getIDValue());
      assertEquals(JS + "+3", tback.getLabelValue());
   }

   @Test
   void viewsheetHyperlinkParameterValues() throws Exception {
      Viewsheet vs = new Viewsheet();
      TextVSAssembly text = new TextVSAssembly(vs, "Text1");
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) text.getVSAssemblyInfo();
      Hyperlink link = new Hyperlink();
      link.setLink("http://localhost/x");
      link.setLinkType(Hyperlink.WEB_LINK);
      link.setParameterField("constant", "a]]>b");
      link.setParameterType("constant", XSchema.STRING);
      link.setParameterField("bound", "col");
      info.setHyperlinkValue(link);
      info.setHyperlink(link);
      ScalarBindingInfo binding = new ScalarBindingInfo();
      binding.setColumnValue("col");
      binding.setColumn(new ColumnRef(new AttributeRef("col")));
      info.setScalarBindingInfo(binding);
      info.setValue("x]]>y");
      vs.addAssembly(text);

      roundTrip(viewsheetEntry("vs85688h"), vs);

      Hyperlink.Ref ref = info.getHyperlinkRef();
      assertEquals("x]]>y", ref.getParameter("bound"));
      Hyperlink.Ref rback = new Hyperlink.Ref();
      rback.parseXML(parse(xml(ref::writeXML)));
      assertEquals("a]]>b", rback.getParameter("constant"));
      assertEquals("x]]>y", rback.getParameter("bound"));

      ref.setParameter("bound", "c\u0001d");
      Hyperlink.Ref cback = new Hyperlink.Ref();
      cback.parseXML(parse(xml(ref::writeXML)));
      assertEquals("c\u0001d", cback.getParameter("bound"));
   }

   @Test
   void viewsheetChartTargetValuesAndAestheticName() throws Exception {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      GraphTarget target = new GraphTarget();
      target.setStrategy(new PercentageWrapper(
         new String[] { "=\"5\"", "=1<2 ? 5 : 6", "=true && 5" }, new SumFormula()));
      target.setLabelFormats(new String[] { JS });
      info.getChartDescriptor().addTarget(target);
      GraphTarget quantile = new GraphTarget();
      quantile.setStrategy(new QuantileWrapper("=a<b ? \"4\" : 5"));
      info.getChartDescriptor().addTarget(quantile);
      GraphTarget confidence = new GraphTarget();
      confidence.setStrategy(new ConfidenceIntervalWrapper("=a<b && \"90\""));
      info.getChartDescriptor().addTarget(confidence);
      VSChartDimensionRef dim = new VSChartDimensionRef(new AttributeRef("c]]>"));
      dim.setGroupColumnValue("c]]>");
      VSAestheticRef color = new VSAestheticRef();
      color.setDataRef(dim);
      info.getVSChartInfo().setColorField(color);
      vs.addAssembly(chart);

      Viewsheet back = (Viewsheet) roundTrip(viewsheetEntry("vs85688tg"), vs);

      GraphTarget tback = ((ChartVSAssemblyInfo) back.getAssembly("Chart1").getVSAssemblyInfo())
         .getChartDescriptor().getTarget(0);
      assertEquals(Arrays.asList("=\"5\"", "=1<2 ? 5 : 6", "=true && 5"),
                   tback.getStrategy().getDynamicValues().stream()
                      .map(DynamicValue::getDValue).filter(v -> v.startsWith("="))
                      .collect(java.util.stream.Collectors.toList()));
      assertEquals(JS, tback.getLabelFormats()[0].getDValue());
      ChartDescriptor desc = ((ChartVSAssemblyInfo) back.getAssembly("Chart1")
         .getVSAssemblyInfo()).getChartDescriptor();
      assertEquals("=a<b ? \"4\" : 5",
                   ((QuantileWrapper) desc.getTarget(1).getStrategy()).getNumberOfQuantiles());
      assertEquals("=a<b && \"90\"", ((ConfidenceIntervalWrapper) desc.getTarget(2)
         .getStrategy()).getConfidenceLevel());
   }

   @Test
   void viewsheetEmbeddedTableCellValue() throws Exception {
      Viewsheet vs = new Viewsheet();
      EmbeddedTableVSAssembly table = new EmbeddedTableVSAssembly(vs, "Table1");
      ColumnSelection columns = new ColumnSelection();
      columns.addAttribute(new ColumnRef(new AttributeRef("col")));
      columns.addAttribute(new ColumnRef(new AttributeRef("col]]>1")));
      table.setColumnSelection(columns);
      Map<CellRef, Object> data = new HashMap<>();
      data.put(new CellRef("col", 1), "a]]>b");
      data.put(new CellRef("col", 2), "c\u0001d");
      data.put(new CellRef("col]]>1", 1), "v");
      table.setStateDataMap(data);
      vs.addAssembly(table);

      Viewsheet back = (Viewsheet) roundTrip(viewsheetEntry("vs85688e"), vs);

      EmbeddedTableVSAssembly tback = (EmbeddedTableVSAssembly) back.getAssembly("Table1");
      assertEquals(data, tback.getStateDataMap());

      EmbeddedTableVSAssembly restored = new EmbeddedTableVSAssembly(vs, "Table1");
      restored.setColumnSelection(columns);
      restored.parseState(parse(xml(out -> table.writeState(out, true))));
      assertEquals(data, restored.getStateDataMap());
   }

   @Test
   void viewsheetCrosstabHiddenColumnAndViewsheetIds() throws Exception {
      Viewsheet vs = new Viewsheet();
      CrosstabVSAssembly crosstab = new CrosstabVSAssembly(vs, "Crosstab1");
      CrosstabVSAssemblyInfo info = (CrosstabVSAssemblyInfo) crosstab.getVSAssemblyInfo();
      info.addHiddenColumn(0, new inetsoft.report.lens.DefaultTableLens(
         new Object[][] { { "col]]>1" }, { 1 } }));
      VSCrosstabInfo cinfo = new VSCrosstabInfo();
      cinfo.setColTotalVisibleValue(JS);
      cinfo.setRowTotalVisibleValue(JS);
      cinfo.setPercentageByValue(JS);
      crosstab.setVSCrosstabInfo(cinfo);
      vs.addAssembly(crosstab);
      vs.getViewsheetInfo().setFilterID("c]]>1", "id]]>1");
      vs.getViewsheetInfo().setLocalID("t]]>1", "text]]>1");

      Viewsheet back = (Viewsheet) roundTrip(viewsheetEntry("vs85688x"), vs);

      CrosstabVSAssemblyInfo iback =
         (CrosstabVSAssemblyInfo) back.getAssembly("Crosstab1").getVSAssemblyInfo();
      assertEquals(xml(info::writeHiddenColumns), xml(iback::writeHiddenColumns));
      VSCrosstabInfo cback =
         ((CrosstabVSAssembly) back.getAssembly("Crosstab1")).getVSCrosstabInfo();
      assertEquals(JS, cback.getColTotalVisibleValue());
      assertEquals(JS, cback.getRowTotalVisibleValue());
      assertEquals(JS, cback.getPercentageByValue());
      assertEquals("id]]>1", back.getViewsheetInfo().getFilterID("c]]>1"));
      assertEquals("text]]>1", back.getViewsheetInfo().getLocalID("t]]>1"));
   }

   @Test
   void viewsheetCurrentSelectionValues() throws Exception {
      Viewsheet vs = new Viewsheet();
      CurrentSelectionVSAssembly current = new CurrentSelectionVSAssembly(vs, "Current1");
      CurrentSelectionVSAssemblyInfo info =
         (CurrentSelectionVSAssemblyInfo) current.getVSAssemblyInfo();
      info.setOutSelectionValue("n]]>1", "t]]>1", "v]]>1");
      info.setOutSelectionValue("n2", "t\u00012", "v\u00012");
      vs.addAssembly(current);

      Viewsheet back = (Viewsheet) roundTrip(viewsheetEntry("vs85688cs"), vs);

      CurrentSelectionVSAssemblyInfo iback = (CurrentSelectionVSAssemblyInfo) back
         .getAssembly("Current1").getVSAssemblyInfo();
      assertArrayEquals(new String[] { "n]]>1", "n2" }, iback.getOutSelectionNames());
      assertArrayEquals(new String[] { "t]]>1", "t\u00012" }, iback.getOutSelectionTitles());
      assertArrayEquals(new String[] { "v]]>1", "v\u00012" }, iback.getOutSelectionValues());
   }

   @Test
   void dateComparisonDynamicValues() throws Exception {
      StandardPeriods standard = new StandardPeriods();
      standard.setPreCountValue(JS + "+1");
      standard.setDateLevelValue(JS + "+2");
      standard.setEndDateValue(JS + "+3");
      StandardPeriods sback = new StandardPeriods();
      sback.parseXML(parse("<p>" + xml(standard::writeXML) + "</p>"));
      assertEquals(JS + "+1", sback.getPreCountValue());
      assertEquals(JS + "+2", sback.getDateLevelValue());
      assertEquals(JS + "+3", sback.getEndDateValue());

      DatePeriod period = new DatePeriod();
      period.setStartValue(JS + "+1");
      period.setEndValue(JS + "+2");
      DatePeriod pback = new DatePeriod();
      pback.parseXML(parse("<p>" + xml(period::writeXML) + "</p>"));
      assertEquals(JS + "+1", pback.getStartValue());
      assertEquals(JS + "+2", pback.getEndValue());

      DateComparisonInterval interval = new DateComparisonInterval();
      interval.setLevelValue(JS + "+1");
      interval.setGranularityValue(JS + "+2");
      interval.setContextLevelValue(JS + "+3");
      interval.setIntervalEndDateValue(JS + "+4");
      DateComparisonInterval iback = new DateComparisonInterval();
      iback.parseXML(parse("<p>" + xml(interval::writeXML) + "</p>"));
      assertEquals(JS + "+1", iback.getLevelValue());
      assertEquals(JS + "+2", iback.getGranularityValue());
      assertEquals(JS + "+3", iback.getContextLevelValue());
      assertEquals(JS + "+4", iback.getIntervalEndDateValue());
   }

   @Test
   void tableDataPathCellBindingAndGeoMapping() throws Exception {
      TableDataPath path = new TableDataPath(-1, TableDataPath.DETAIL, XSchema.STRING,
                                             new String[] { "col]]>1", "c\u0001d" });
      TableDataPath pback = new TableDataPath();
      pback.parseXML(parse(xml(path::writeXML)));
      assertArrayEquals(path.getPath(), pback.getPath());

      TableCellBinding cell = new TableCellBinding();
      cell.setCellName("n" + NAME);
      cell.setMergeRowGroup("mr" + NAME);
      cell.setMergeColGroup("mc" + NAME);
      cell.setRowGroup("r" + NAME);
      cell.setColGroup("c" + NAME);
      TableCellBinding cback = new TableCellBinding();
      cback.parseXML(parse(xml(cell::writeXML)));
      assertEquals("n" + NAME, cback.getCellName());
      assertEquals("mr" + NAME, cback.getMergeRowGroup());
      assertEquals("mc" + NAME, cback.getMergeColGroup());
      assertEquals("r" + NAME, cback.getRowGroup());
      assertEquals("c" + NAME, cback.getColGroup());

      FeatureMapping mapping = new FeatureMapping();
      mapping.setMappings(new HashMap<>(Map.of("v]]>1", "g]]>1", "c\u0001d", "e\u0001f")));
      mapping.setDupMapping(new HashMap<>(Map.of("d]]>\u00011", List.of("w]]>1", "x\u0001y"))));
      FeatureMapping mback = new FeatureMapping();
      mback.parseXML(parse(xml(mapping::writeXML)));
      assertEquals(mapping.getMappings(), mback.getMappings());
      assertEquals(mapping.getDupMapping(), mback.getDupMapping());
   }

   @Test
   void cellRefColumnAndHiddenColumnWithControlCharacters() throws Exception {
      for(String col : new String[] { "col]]>1", "c\u0001d" }) {
         CellRef ref = new CellRef(col, 1);
         CellRef back = new CellRef();
         back.parseXML(parse(xml(ref::writeXML)));
         assertEquals(ref, back);
      }

      CrosstabVSAssemblyInfo info = new CrosstabVSAssemblyInfo();
      info.addHiddenColumn(0, new inetsoft.report.lens.DefaultTableLens(
         new Object[][] { { "c\u0001d" }, { 1 } }));
      String written = xml(info::writeHiddenColumns);
      CrosstabVSAssemblyInfo back = new CrosstabVSAssemblyInfo();
      back.parseHiddenColumns(parse("<p>" + written + "</p>"));
      assertEquals(written, xml(back::writeHiddenColumns));
   }

   @Test
   void variableNamesAndCellBindingSource() throws Exception {
      Viewsheet vs = new Viewsheet();
      vs.getViewsheetInfo().addDisabledVariable("d]]>1");
      vs.getViewsheetInfo().setOrderedVariables(new ArrayList<>(List.of("o]]>1")));

      Viewsheet back = (Viewsheet) roundTrip(viewsheetEntry("vs85688n"), vs);

      assertArrayEquals(new String[] { "d]]>1" }, back.getViewsheetInfo().getDisabledVariables());
      assertArrayEquals(new String[] { "o]]>1" }, back.getViewsheetInfo().getOrderedVariables());

      TableCellBinding cell = new TableCellBinding();
      cell.setSource("s" + NAME);
      cell.setSourcePrefix("p" + NAME);
      TableCellBinding cback = new TableCellBinding();
      cback.parseXML(parse(xml(cell::writeXML)));
      assertEquals("s" + NAME, cback.getSource());
      assertEquals("p" + NAME, cback.getSourcePrefix());
   }

   @Test
   void ordinaryTextIsWrittenUnchanged() {
      AssetEntry entry = viewsheetEntry("Sales [Q1] > 0");
      entry.setAlias("a[b] > c");
      String xml = xml(entry::writeXML);
      assertTrue(xml.contains("<path><![CDATA[Sales [Q1] > 0]]></path>"), xml);
      assertTrue(xml.contains("<alias><![CDATA[a[b] > c]]></alias>"), xml);

      TextVSAssemblyInfo info = new TextVSAssemblyInfo();
      info.setVisibleValue("=a[b[0]] > 1");
      info.setVisible("false");
      xml = xml(info::writeXML);
      assertTrue(xml.contains("rvalue=\"false\"><![CDATA[=a[b[0]] > 1]]></visible>"), xml);
      assertFalse(xml.contains("]]]]><![CDATA[>"), xml);
   }

   private XMLSerializable roundTrip(AssetEntry entry, XMLSerializable obj) throws Exception {
      String key = entry.toIdentifier();
      keys.add(key);
      storage.putXMLSerializable(key, obj);
      XMLSerializable back = storage.getXMLSerializable(key, null, orgID());
      assertNotNull(back);
      return back;
   }

   private static AssetEntry viewsheetEntry(String path) {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, path, null,
                            orgID());
   }

   private static AssetEntry worksheetEntry(String path) {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET, path, null,
                            orgID());
   }

   private static String orgID() {
      return OrganizationManager.getInstance().getCurrentOrgID();
   }

   private static Element parse(String xml) throws Exception {
      return Tool.parseXML(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)),
                           "UTF-8", false, false).getDocumentElement();
   }

   private static String xml(java.util.function.Consumer<PrintWriter> writer) {
      StringWriter buf = new StringWriter();
      PrintWriter out = new PrintWriter(buf);
      writer.accept(out);
      out.flush();
      return buf.toString();
   }
}
