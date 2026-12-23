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
package inetsoft.web.composer.vs.dialog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.*;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.test.*;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.binding.service.VSBindingService;
import inetsoft.web.composer.model.vs.*;
import inetsoft.web.composer.vs.VSObjectTreeService;
import inetsoft.web.composer.vs.objects.controller.*;
import inetsoft.web.composer.vs.objects.event.*;
import inetsoft.web.composer.vs.richtitle.*;
import inetsoft.web.viewsheet.command.RefreshVSObjectCommand;
import inetsoft.web.viewsheet.command.ViewsheetCommand;
import inetsoft.web.viewsheet.handler.crosstab.CrosstabDrillHandler;
import inetsoft.web.viewsheet.model.VSObjectModelFactoryService;
import inetsoft.web.viewsheet.model.table.BaseTableModel;
import inetsoft.web.viewsheet.service.*;
import inetsoft.web.vswizard.handler.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Dimension;
import java.awt.Point;
import java.util.*;

import static inetsoft.report.composition.execution.RichTitleTestHost.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * A table's rich title in the composer: the property dialogs, the rich title dialog, text IDs,
 * the conversion to a freehand table and the wizard.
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
class TableRichTitleComposerTest {
   @BeforeEach
   void setUp() {
      when(dialogService.getAssemblyPosition(any(), any())).thenReturn(new Point(0, 0));
      when(dialogService.getAssemblySize(any(), any())).thenReturn(new Dimension(400, 300));
   }

   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void aModernTablesDialogOffersTheTitle(RichTitleTable kind) throws Exception {
      add(kind, null);
      info().setTitleValue("Orders");

      TitlePropPaneModel plain = titlePane(open(kind));

      assertEquals(Boolean.TRUE, plain.getRichTitleMarked());
      assertNull(plain.getRichTitle());
      assertEquals("Orders", plain.getTitle());

      RichTitle title = title(new TextRun("title", "Sales"), new TextRun("r2", " now"));
      info().setRichTitle(title);
      TitlePropPaneModel rich = titlePane(open(kind));

      assertEquals(title, RichTitleDrafts.toRichTitle(rich.getRichTitle()));
      assertEquals("Sales now", rich.getFlatTitle());
   }

   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void aClassicTablesDialogIsAsBefore(RichTitleTable kind) throws Exception {
      add(kind, null);
      info().setVizMark(null);
      info().setTitleValue("Orders");

      JsonNode json = new ObjectMapper().valueToTree(titlePane(open(kind)));

      assertEquals(Set.of("visible", "title"), fields(json));
      assertEquals("Orders", json.path("title").asText());
   }

   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void theDialogStoresTheDraftOrThePlainTitle(RichTitleTable kind) throws Exception {
      add(kind, null);
      info().setTitleValue("Orders");
      Object model = open(kind);
      RichTitle title = title(new TextRun("title", "Sales"));
      titlePane(model).setRichTitle(RichTitleDrafts.fromRichTitle(title));

      TableDataVSAssemblyInfo applied = apply(kind, model);

      assertEquals(title, applied.getRichTitle());
      assertEquals("Orders", applied.getTitleValue());
      assertNull(info().getRichTitle(), "the live table waits for the edit");

      info().setRichTitle(title);
      model = open(kind);
      titlePane(model).setRichTitle(null);
      titlePane(model).setTitle("Plain now");
      applied = apply(kind, model);

      assertNull(applied.getRichTitle());
      assertEquals("Plain now", applied.getTitleValue());

      // a classic table shows the flat text; only a changed one replaces the rich title
      info().setVizMark(null);
      model = open(kind);
      assertEquals("Sales", titlePane(model).getTitle());
      assertEquals("Sales", titlePane(model).getFlatTitle());
      assertEquals(Boolean.FALSE, titlePane(model).getRichTitleMarked(),
                   "the browser asks before it is replaced");
      assertEquals(title, apply(kind, model).getRichTitle());
      titlePane(model).setTitle("Typed");
      applied = apply(kind, model);
      assertNull(applied.getRichTitle());
      assertEquals("Typed", applied.getTitleValue());
   }

   private static Set<String> fields(JsonNode json) {
      Set<String> names = new HashSet<>();
      json.fieldNames().forEachRemaining(names::add);
      return names;
   }

   private Object open(RichTitleTable kind) throws Exception {
      return switch(kind) {
         case CROSSTAB -> crosstabService().getCrosstabPropertyDialogModel(id(), NAME, null);
         case FREEHAND -> freehandService().getCalcTablePropertyDialogModel(id(), NAME, 0, null);
         default -> tableService().getTableViewPropertyDialogModel(id(), NAME, null);
      };
   }

   private static TitlePropPaneModel titlePane(Object model) {
      TableViewGeneralPaneModel pane =
         model instanceof CrosstabPropertyDialogModel m ? m.getTableViewGeneralPaneModel() :
         model instanceof CalcTablePropertyDialogModel m ? m.getTableViewGeneralPaneModel() :
         ((TableViewPropertyDialogModel) model).getTableViewGeneralPaneModel();
      return pane.getTitlePropPaneModel();
   }

   // the info the dialog hands to the edit
   private TableDataVSAssemblyInfo apply(RichTitleTable kind, Object model) throws Exception {
      clearInvocations(propertyService);
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);

      switch(kind) {
      case CROSSTAB -> {
         CrosstabPropertyDialogModel crosstab = (CrosstabPropertyDialogModel) model;
         crosstab.getHierarchyPropertyPaneModel().setColumnList(new OutputColumnRefModel[0]);
         crosstabService().setCrosstabPropertyModel(id(), NAME, crosstab, "", null, dispatcher);
      }
      case FREEHAND -> freehandService().setCalcTablePropertyModel(
         id(), NAME, (CalcTablePropertyDialogModel) model, "", null, dispatcher);
      default -> tableService().setTablePropertyModel(
         id(), NAME, (TableViewPropertyDialogModel) model, "", null, dispatcher);
      }

      ArgumentCaptor<VSAssemblyInfo> applied = ArgumentCaptor.forClass(VSAssemblyInfo.class);
      verify(propertyService).editObjectProperty(any(RuntimeViewsheet.class), applied.capture(),
         any(), any(), any(), any(), any(CommandDispatcher.class), anyBoolean(), any());
      return (TableDataVSAssemblyInfo) applied.getValue();
   }

   private TableViewPropertyDialogService tableService() {
      return new TableViewPropertyDialogService(propertyService, dialogService, viewsheetService);
   }

   private CrosstabPropertyDialogService crosstabService() {
      return new CrosstabPropertyDialogService(
         propertyService, dialogService, viewsheetService, mock(VSAssemblyInfoHandler.class),
         mock(VSTrapService.class));
   }

   private CalcTablePropertyDialogService freehandService() {
      return new CalcTablePropertyDialogService(propertyService, dialogService, viewsheetService);
   }

   @Test
   void theUnsavedPaddingMovesThePreviewsLane() throws Exception {
      add(RichTitleTable.CROSSTAB, title(new TextRun("title", "Sales")));
      RichTitleDialogService service = new RichTitleDialogService(viewsheetService);
      RichTitlePreviewRequest request = new RichTitlePreviewRequest();
      request.setDraft(RichTitleDrafts.fromRichTitle(info().getRichTitle()));
      int inset = info().getPadding().left + info().getPadding().right;
      int lane = service.preview(id(), NAME, request, null).getLaneWidth();
      assertEquals(info().getRichTitleLaneWidth(400), lane);

      RichTitleDraft.Padding padding = new RichTitleDraft.Padding();
      padding.setLeft(30);
      padding.setRight(20);
      request.setPadding(padding);

      assertEquals(lane + inset - 50, service.preview(id(), NAME, request, null).getLaneWidth());
      assertEquals(lane, info().getRichTitleLaneWidth(400), "the table itself is untouched");
   }

   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void theTitleIsAppliedConvertedAndUndone(RichTitleTable kind) throws Exception {
      add(kind, null);
      info().setTitleValue("Orders");
      box().getData(NAME);
      Object data = box().getData(NAME);
      RuntimeViewsheet rvs = chart.rvs();
      rvs.addCheckpoint(rvs.getViewsheet().prepareCheckpoint());

      BaseTableModel<?> rich = change(title(new TextRun("title", "='Rows ' + (40 + 2)")), false);

      assertEquals("Rows 42", rich.getTitle());
      assertNotNull(rich.getRichTitle());
      assertSame(data, box().getData(NAME, false, DataMap.NORMAL), "nothing is queried");
      rvs.addCheckpoint(rvs.getViewsheet().prepareCheckpoint());

      BaseTableModel<?> plain = change(null, true);

      assertNull(plain.getRichTitle());
      assertEquals("Rows 42", plain.getTitle());
      rvs.addCheckpoint(rvs.getViewsheet().prepareCheckpoint());

      assertTrue(rvs.undo(null));
      assertEquals("='Rows ' + (40 + 2)",
                   ((TextRun) info().getRichTitle().getRuns().get(0)).getValue().getDValue());
      assertTrue(rvs.undo(null));
      assertNull(info().getRichTitle());
      assertEquals("Orders", info().getTitleValue());
      assertTrue(rvs.redo(null));
      assertNotNull(info().getRichTitle());
   }

   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void aTypedTitleLeavesAStoredRichTitleAlone(RichTitleTable kind) throws Exception {
      RichTitle title = title(new TextRun("title", "Sales"), new TextRun("r2", " now"));
      add(kind, title);
      assertTypedTextGoesBack(info(), title);
   }

   @Test
   void aTypedTitleLeavesAChartsRichTitleAlone() throws Exception {
      RichTitle title = title(new TextRun("title", "Sales"), new TextRun("r2", " now"));
      chart.use(title);
      assertTypedTextGoesBack(chart.info(), title);
   }

   private <T extends VSAssemblyInfo & TitledVSAssemblyInfo & RichTitleAssemblyInfo>
      void assertTypedTextGoesBack(T info, RichTitle title) throws Exception
   {
      info.setTitleValue("Orders");
      info.setUserTitleHeight(true);
      info.setTitleHeightValue(44);
      info.setTitleVisibleValue(false);
      VSCompositeFormat format = info.getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH);
      format.getUserDefinedFormat().setFormatValue("MessageFormat");

      // hidden on a modern component, then on a classic one
      for(VizMark mark : new VizMark[] { VizMark.MODERN_LIGHT, null }) {
         info.setVizMark(mark);
         List<ViewsheetCommand> sent = type(info.getAbsoluteName(), "Typed");

         assertEquals(title, info.getRichTitle());
         assertEquals("Orders", info.getTitleValue());
         assertEquals("MessageFormat", format.getUserDefinedFormat().getFormatValue());
         assertTrue(info.isUserTitleHeight());
         assertEquals(44, info.getTitleHeightValue());
         assertFalse(info.getTitleVisibleValue());
         JsonNode model = new ObjectMapper().valueToTree(sent.stream()
            .filter(RefreshVSObjectCommand.class::isInstance)
            .map(c -> ((RefreshVSObjectCommand) c).getInfo())
            .reduce((a, b) -> b).orElseThrow(() -> new AssertionError("nothing goes back")));
         assertEquals(info.getTitle(), model.path("title").asText(), "the old text goes back");
      }
   }

   @Test
   void aTypedPlainTitleIsStoredAsBefore() throws Exception {
      add(RichTitleTable.TABLE, null);
      VSCompositeFormat format = info().getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH);
      format.getUserDefinedFormat().setFormatValue("MessageFormat");

      List<ViewsheetCommand> sent = type(NAME, "Typed");

      assertEquals("Typed", info().getTitleValue());
      assertNull(format.getUserDefinedFormat().getFormatValue());
      assertTrue(sent.isEmpty(), "the browser has the text already");
   }

   // what is sent for a text typed into the title
   private List<ViewsheetCommand> type(String name, String text) throws Exception {
      ChangeVSObjectTextEvent event = new ChangeVSObjectTextEvent();
      event.setName(name);
      event.setText(text);
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);
      composerService().changeTitle(id(), event, null, dispatcher);
      ArgumentCaptor<ViewsheetCommand> commands = ArgumentCaptor.forClass(ViewsheetCommand.class);
      verify(dispatcher, atLeast(0)).sendCommand(commands.capture());
      return commands.getAllValues();
   }

   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void theDialogKeepsAHiddenTitleHidden(RichTitleTable kind) throws Exception {
      add(kind, title(new TextRun("title", "Sales")));
      info().setTitleVisibleValue(false);
      RichTitleDialogService service = new RichTitleDialogService(viewsheetService);
      RichTitle draft = title(new TextRun("title", "Edited"));
      RichTitlePreviewRequest request = new RichTitlePreviewRequest();
      request.setDraft(RichTitleDrafts.fromRichTitle(draft));

      assertTrue(service.getModel(id(), NAME, null).isRich());
      assertNotNull(service.preview(id(), NAME, request, null).getTitle());
      assertNotNull(titlePane(open(kind)).getRichTitle());
      BaseTableModel<?> model = change(draft, false);

      assertEquals(draft, info().getRichTitle());
      assertFalse(info().getTitleVisibleValue());
      assertFalse(model.isTitleVisible());
      assertNull(model.getRichTitle());
      assertEquals("Edited", model.getTitle());
      assertEquals(Boolean.TRUE, model.getRichTitleHidden());
   }

   private ComposerObjectService composerService() {
      return new ComposerObjectService(
         objectTreeService, coreLifecycleService, viewsheetService,
         mock(VSAssemblyInfoHandler.class), objectModelService, mock(VSObjectService.class),
         mock(VSCompositionService.class));
   }

   private BaseTableModel<?> change(RichTitle title, boolean toPlain) throws Exception {
      ChangeRichTitleEvent event = new ChangeRichTitleEvent();
      event.setName(NAME);
      event.setDraft(title == null ? null : RichTitleDrafts.fromRichTitle(title));
      event.setToPlain(toPlain);
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);
      composerService().changeRichTitle(id(), event, null, dispatcher);
      ArgumentCaptor<ViewsheetCommand> commands = ArgumentCaptor.forClass(ViewsheetCommand.class);
      verify(dispatcher, atLeastOnce()).sendCommand(commands.capture());
      return commands.getAllValues().stream()
         .filter(RefreshVSObjectCommand.class::isInstance)
         .map(c -> ((RefreshVSObjectCommand) c).getInfo())
         .filter(BaseTableModel.class::isInstance).map(m -> (BaseTableModel<?>) m)
         .reduce((a, b) -> b).orElseThrow();
   }

   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void theTextIdRowsFollowTheTablesOwn(RichTitleTable kind) {
      VSAssemblyInfoHandler handler = mock(VSAssemblyInfoHandler.class, CALLS_REAL_METHODS);
      add(kind, null);
      List<String> own = List.of(handler.getLocalizationComponents(assembly()));
      assertTrue(own.contains("Title"), own.toString());

      info().setRichTitle(title(new TextRun("title", "Sales"), new TextRun("r2", " now")));
      List<String> all = List.of(handler.getLocalizationComponents(assembly()));

      Set<String> rich = handler.getLocalizationRows(assembly()).keySet();
      assertFalse(rich.isEmpty());
      List<String> expected = new ArrayList<>(own);
      expected.addAll(rich);
      assertEquals(expected, all);
   }

   @ParameterizedTest
   @EnumSource(value = RichTitleTable.class, names = { "TABLE", "CROSSTAB" })
   void aFreehandConversionKeepsTheTitle(RichTitleTable kind) throws Exception {
      RichTitle title = title(new TextRun("title", "=" + NAME + ".table.length"));
      add(kind, title);
      box().getData(NAME);
      ConvertToFreehandTableEvent event = new ConvertToFreehandTableEvent();
      event.setName(NAME);

      new ComposerVSTableService(
         mock(CoreLifecycleService.class), objectTreeService, objectModelService,
         mock(VSBindingService.class), assetRepository, viewsheetService,
         mock(CrosstabDrillHandler.class), mock(VSAssemblyInfoHandler.class))
         .convertToFreehandTable(id(), event, null, "", mock(CommandDispatcher.class));

      assertInstanceOf(CalcTableVSAssembly.class, assembly());
      assertEquals(title, info().getRichTitle());
      chart.view(NAME);
      assertTrue(Double.parseDouble(info().getTitle()) > 1, info().getTitle());
   }

   @ParameterizedTest
   @EnumSource(value = RichTitleTable.class, names = { "TABLE", "CROSSTAB" })
   void theWizardKeepsTheTitle(RichTitleTable kind) {
      RichTitle title = title(new TextRun("title", "Sales"));
      add(kind, title);
      info().setTitleVisibleValue(false);
      info().setUserTitleHeight(true);
      info().setTitleHeightValue(66);
      TableDataVSAssembly source = assembly();
      kind.add(chart.chart(), "Temp1", null);
      TableDataVSAssembly target = (TableDataVSAssembly) chart.vs().getAssembly("Temp1");

      sync(source, target);

      TableDataVSAssemblyInfo info = target.getTableDataVSAssemblyInfo();
      assertEquals(title, info.getRichTitle());
      assertFalse(info.getTitleVisibleValue());
      assertTrue(info.isUserTitleHeight());
      assertEquals(66, info.getTitleHeightValue());
   }

   @Test
   void aPlainCrosstabTitleIsSyncedAsBefore() {
      add(RichTitleTable.CROSSTAB, null);
      info().setTitleValue("Orders");
      info().setTitleVisibleValue(false);
      TableDataVSAssembly source = assembly();
      RichTitleTable.CROSSTAB.add(chart.chart(), "Temp1", null);
      TableDataVSAssembly target = (TableDataVSAssembly) chart.vs().getAssembly("Temp1");
      String before = target.getTitleValue();

      sync(source, target);

      assertEquals(before, target.getTitleValue());
      assertTrue(target.getTableDataVSAssemblyInfo().getTitleVisibleValue());
      assertNull(target.getTableDataVSAssemblyInfo().getRichTitle());
   }

   private static void sync(TableDataVSAssembly source, TableDataVSAssembly target) {
      new SyncInfoHandler(mock(SyncChartHandler.class), new SyncTableHandler(),
                          new SyncCrosstabHandler()).syncConfigs(null, source, target);
   }

   private void add(RichTitleTable kind, RichTitle title) {
      kind.add(chart.chart(), NAME, title);
   }

   private TableDataVSAssembly assembly() {
      return (TableDataVSAssembly) chart.vs().getAssembly(NAME);
   }

   private TableDataVSAssemblyInfo info() {
      return assembly().getTableDataVSAssemblyInfo();
   }

   private ViewsheetSandbox box() {
      return chart.box();
   }

   private String id() {
      return composer.getRuntimeId();
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = TitleRunScriptFixture.open(false);

   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(composer);
   private final VSObjectPropertyService propertyService = mock(VSObjectPropertyService.class);
   private final VSDialogService dialogService = mock(VSDialogService.class);

   @Autowired
   private ViewsheetService viewsheetService;
   @Autowired
   private CoreLifecycleService coreLifecycleService;
   @Autowired
   private VSObjectModelFactoryService objectModelService;
   @Autowired
   private VSObjectTreeService objectTreeService;
   @Autowired
   private AssetRepository assetRepository;

   private static final String NAME = "Orders1";
}
