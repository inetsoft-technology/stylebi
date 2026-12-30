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
package inetsoft.web.vswizard.handler;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.RichTitleTable;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.test.*;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.TableAssembly;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitle;
import inetsoft.uql.viewsheet.internal.richtitle.TextRun;
import inetsoft.web.binding.handler.VSChartDataHandler;
import inetsoft.web.binding.service.VSBindingService;
import inetsoft.web.graph.handler.ChartRegionHandler;
import inetsoft.web.composer.vs.objects.event.ChangeVSObjectTextEvent;
import inetsoft.web.viewsheet.model.VSObjectModelFactoryService;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import inetsoft.web.vswizard.controller.VSCloseObjectWizardService;
import inetsoft.web.vswizard.controller.VSWizardPreviewService;
import inetsoft.web.vswizard.event.CloseObjectWizardEvent;
import inetsoft.web.vswizard.model.VSWizardOriginalModel;
import inetsoft.web.vswizard.model.recommender.*;
import inetsoft.web.vswizard.recommender.WizardRecommenderUtil;
import inetsoft.web.vswizard.service.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Point;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * A crosstab or a table edited in the wizard keeps its own look, and with it its rich title.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class WizardTableRichTitleTest {
   @BeforeEach
   void setUp() {
      temporaryInfoService = new VSWizardTemporaryInfoService(viewsheetService);
      SyncChartHandler chartHandler = new SyncChartHandler(new ChartRegionHandler());
      SyncInfoHandler syncHandler = new SyncInfoHandler(
         chartHandler, new SyncTableHandler(), new SyncCrosstabHandler());
      VSBindingService binding = mock(VSBindingService.class);
      handler = new VSWizardBindingHandler(
         null, null, binding, new ChartRegionHandler(), syncHandler,
         viewsheetService, mock(VSChartDataHandler.class), mock(CoreLifecycleService.class), null,
         null, null, temporaryInfoService, null, null);
      WizardViewsheetService wizardService = mock(WizardViewsheetService.class);
      VSWizardObjectHandler objectHandler = new VSWizardObjectHandler(
         syncHandler, viewsheetService, mock(CoreLifecycleService.class), handler, wizardService,
         temporaryInfoService);
      closeService = new VSCloseObjectWizardService(
         chartHandler, viewsheetService, objectHandler, mock(WizardVSObjectService.class),
         handler, wizardService, objectModelService, temporaryInfoService);
   }

   @ParameterizedTest
   @MethodSource("looks")
   void anEditedTableKeepsItsLookAndItsTitle(RichTitleTable kind, VizMark mark, VizMark sheet)
      throws Exception
   {
      RichTitle title = add(kind, mark);
      TableDataVSAssembly original = (TableDataVSAssembly) table().clone();

      // the same change where the sheet has the table's mark
      sheet(mark);
      open(NAME);
      change(kind);
      close();
      String expected = xml(info());
      vs().removeAssembly(NAME);
      vs().addAssembly(original);

      sheet(sheet);
      open(NAME);
      assertLook(mark, title, preview(), "the original previewed");
      change(kind);
      assertLook(mark, title, preview(), "the preview");
      close();
      assertLook(mark, title, info(), "after Done");
      assertEquals(expected, xml(info()));
   }

   static Stream<Arguments> looks() {
      VizMark[][] marks = {
         { VizMark.MODERN_LIGHT, null }, { null, VizMark.MODERN_LIGHT },
         { VizMark.MODERN_LIGHT, VizMark.MODERN_LIGHT }, { null, null },
         { VizMark.MODERN_LIGHT, VizMark.MODERN_DARK }
      };
      return Stream.of(RichTitleTable.CROSSTAB, RichTitleTable.TABLE)
         .flatMap(kind -> Stream.of(marks).map(pair -> Arguments.of(kind, pair[0], pair[1])));
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void aNewCrosstabTakesTheSheetsLook(boolean modern) throws Exception {
      VizMark mark = modern ? VizMark.MODERN_LIGHT : null;
      add(RichTitleTable.CROSSTAB, modern ? null : VizMark.MODERN_LIGHT);
      sheet(mark);
      temporaryInfoService.initTemporary(composer.getRuntimeId(), null, new Point(0, 0));
      tempInfo().getTempChart().setSourceInfo(table().getSourceInfo());
      change(RichTitleTable.CROSSTAB);

      assertEquals(mark, preview().getVizMark());
   }

   @ParameterizedTest
   @CsvSource({ "TABLE,true", "TABLE,false", ",true", ",false" })
   void aCrosstabMadeFromAnotherKindTakesTheSheetsLook(RichTitleTable from, boolean modern)
      throws Exception
   {
      VizMark mark = modern ? VizMark.MODERN_LIGHT : null;
      VizMark other = modern ? null : VizMark.MODERN_LIGHT;

      if(from == null) {
         chart().getVSAssemblyInfo().setVizMark(other);
      }
      else {
         add(from, other);
      }

      sheet(mark);
      open(from == null ? TitleRunScriptFixture.CHART : NAME);
      change(RichTitleTable.CROSSTAB);

      assertEquals(mark, preview().getVizMark());
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void aTableInBetweenKeepsTheCrosstabsLook(boolean modern) throws Exception {
      VizMark mark = modern ? VizMark.MODERN_LIGHT : null;
      VizMark sheet = modern ? null : VizMark.MODERN_LIGHT;
      RichTitle title = add(RichTitleTable.CROSSTAB, mark);
      sheet(sheet);
      open(NAME);
      change(RichTitleTable.TABLE);
      assertInstanceOf(TableVSAssemblyInfo.class, preview(), "premise");
      assertEquals(sheet, preview().getVizMark(), "a new table");

      change(RichTitleTable.CROSSTAB);
      assertLook(mark, title, preview(), "the crosstab is back");
   }

   // a classic look shows the text of a stored rich title, so a typed one would be hidden
   @ParameterizedTest
   @EnumSource(value = RichTitleTable.class, names = { "TABLE", "CROSSTAB" })
   void aTypedTitleDoesNotReplaceTheTextUnderARichTitle(RichTitleTable kind) throws Exception {
      add(kind, null);
      String stored = info().getTitleValue();
      open(NAME);
      type("Typed text");
      close();

      assertEquals(stored, info().getTitleValue());
      assertEquals("Sales now", info().getTitle());
   }

   @Test
   void aTypedTitleDoesNotReplaceTheTextUnderAChartsRichTitle() throws Exception {
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart().getVSAssemblyInfo();
      info.setVizMark(null);
      info.setRichTitle(TitleRunScriptFixture.title(new TextRun("title", "Sales")));
      open(TitleRunScriptFixture.CHART);
      ChartVSAssembly preview =
         (ChartVSAssembly) WizardRecommenderUtil.getTempAssembly(vs());
      String stored = preview.getTitleValue();
      String description = tempInfo().getDescription();
      type("Typed text");

      assertEquals(description, tempInfo().getDescription());
      assertEquals(stored, preview.getTitleValue());
      assertEquals("Sales", preview.getTitle());
   }

   @ParameterizedTest
   @EnumSource(value = RichTitleTable.class, names = { "TABLE", "CROSSTAB" })
   void aTypedTitleReplacesAPlainTitle(RichTitleTable kind) throws Exception {
      add(kind, null);
      info().setRichTitle(null);
      open(NAME);
      previewService(mock(CoreLifecycleService.class)).changeDescription(
         composer.getRuntimeId(), typed("Typed text"), dispatcher, null);
      close();

      assertEquals("Typed text", info().getTitleValue());
      assertEquals("Typed text", info().getTitle());
   }

   // types over a title that stays, which the browser gets back
   private void type(String text) throws Exception {
      CoreLifecycleService lifecycle = mock(CoreLifecycleService.class);
      previewService(lifecycle).changeDescription(
         composer.getRuntimeId(), typed(text), dispatcher, null);
      verify(lifecycle).refreshVSAssembly(
         any(RuntimeViewsheet.class), same(WizardRecommenderUtil.getTempAssembly(vs())),
         same(dispatcher));
   }

   private VSWizardPreviewService previewService(CoreLifecycleService lifecycle) {
      return new VSWizardPreviewService(
         viewsheetService, handler, lifecycle, temporaryInfoService);
   }

   private static ChangeVSObjectTextEvent typed(String text) {
      ChangeVSObjectTextEvent event = new ChangeVSObjectTextEvent();
      event.setText(text);
      return event;
   }

   private static void assertLook(VizMark mark, RichTitle title, TableDataVSAssemblyInfo info,
                                  String when)
   {
      assertEquals(mark, info.getVizMark(), when);
      assertEquals(title, info.getRichTitle(), when);
      assertEquals(mark != null, info.isRichTitleActive(), when);
   }

   // a table with a rich title, as it is created under its mark
   private RichTitle add(RichTitleTable kind, VizMark mark) {
      RichTitle title = TitleRunScriptFixture.title(new TextRun("title", "Sales"),
                                                    new TextRun("r2", " now"));
      kind.add(chart(), NAME, title);
      info().setVizMark(mark);
      info().initDefaultFormat();
      return title.clone();
   }

   private void sheet(VizMark mark) {
      vs().getVSAssemblyInfo().setVizMark(mark);
   }

   // ---- the wizard ---------------------------------------------------------------------------

   // the wizard opens on the assembly and previews it as it is
   private void open(String name) throws Exception {
      temporaryInfoService.initTemporary(composer.getRuntimeId(), null, new Point(0, 0));
      VSTemporaryInfo tempInfo = tempInfo();
      DataVSAssembly edited = (DataVSAssembly) vs().getAssembly(name);
      tempInfo.getTempChart().setSourceInfo(edited.getSourceInfo());
      handler.syncChartAssembly(edited, tempInfo.getTempChart());
      VSWizardOriginalModel original = new VSWizardOriginalModel();
      original.setOriginalName(name);
      original.setOriginalType(VSRecommendType.ORIGINAL_TYPE);
      original.setTempBinding(tempInfo.getTempChart().clone());
      tempInfo.setOriginalModel(original);
      waitForAName();
      handler.addOriginalAsPrimary(composer.getRuntimeId(), null, null, true, dispatcher);
   }

   // a changed binding of the kind, recommended and previewed
   private void change(RichTitleTable kind) throws Exception {
      VSObjectRecommendation recommendation;
      ColumnSelection columns = ((TableVSAssembly) RichTitleTable.TABLE.create(
         vs(), "Any", tempInfo().getTempChart().getSourceInfo(), columns())).getColumnSelection();

      if(kind == RichTitleTable.CROSSTAB) {
         VSCrosstabInfo cinfo = ((CrosstabVSAssembly) kind.create(
            vs(), "Any", tempInfo().getTempChart().getSourceInfo(), columns)).getVSCrosstabInfo();
         ((VSAggregateRef) cinfo.getDesignAggregates()[0]).setFormulaValue("Max");
         VSCrosstabRecommendation crosstab = new VSCrosstabRecommendation();
         crosstab.setCrosstabInfo(cinfo);
         recommendation = crosstab;
      }
      else {
         columns.removeAttribute(0);
         VSTableRecommendation table = new VSTableRecommendation();
         table.setColumns(columns);
         recommendation = table;
      }

      // the wizard drops the description when it recommends
      tempInfo().setDescription(null);
      waitForAName();
      handler.updatePrimaryAssembly(recommendation, rvs(), false, null, dispatcher, false);
   }

   // the temporary names are timestamps
   private void waitForAName() {
      VSAssembly shown = WizardRecommenderUtil.getTempAssembly(vs());

      while(shown != null &&
         shown.getName().equals(WizardRecommenderUtil.nextPrimaryAssemblyName()))
      {
         Thread.onSpinWait();
      }
   }

   private ColumnSelection columns() {
      return (ColumnSelection) ((TableAssembly) vs().getBaseWorksheet()
         .getAssembly(chart().getTableName())).getColumnSelection(true).clone();
   }

   private void close() throws Exception {
      closeService.closeHandle(composer.getRuntimeId(), true, new CloseObjectWizardEvent(), null,
                               null, dispatcher);
   }

   private static String xml(TableDataVSAssemblyInfo info) {
      StringWriter buffer = new StringWriter();
      PrintWriter writer = new PrintWriter(buffer);
      info.writeXML(writer);
      writer.flush();
      return buffer.toString();
   }

   private TableDataVSAssemblyInfo preview() {
      return ((TableDataVSAssembly) WizardRecommenderUtil.getTempAssembly(vs()))
         .getTableDataVSAssemblyInfo();
   }

   private TableDataVSAssembly table() {
      return (TableDataVSAssembly) vs().getAssembly(NAME);
   }

   private TableDataVSAssemblyInfo info() {
      return table().getTableDataVSAssemblyInfo();
   }

   private ChartVSAssembly chart() {
      return (ChartVSAssembly) vs().getAssembly(TitleRunScriptFixture.CHART);
   }

   private VSTemporaryInfo tempInfo() {
      return temporaryInfoService.getVSTemporaryInfo(rvs());
   }

   private Viewsheet vs() {
      return rvs().getViewsheet();
   }

   private RuntimeViewsheet rvs() {
      return composer.getRuntimeViewsheet();
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = TitleRunScriptFixture.open(false);
   @Autowired
   private ViewsheetService viewsheetService;
   @Autowired
   private VSObjectModelFactoryService objectModelService;
   private final CommandDispatcher dispatcher = mock(CommandDispatcher.class);
   private VSWizardTemporaryInfoService temporaryInfoService;
   private VSWizardBindingHandler handler;
   private VSCloseObjectWizardService closeService;

   private static final String NAME = "Orders";
}
