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
package inetsoft.web.composer.vs.kpicard;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.VSModelContext;
import inetsoft.report.composition.execution.AssetDataCache;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import inetsoft.uql.asset.ConfirmException;
import inetsoft.uql.asset.TableAssembly;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.erm.ExpressionRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.TableLoadException;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCardData;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCardLayouts;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.*;
import inetsoft.util.script.ScriptException;
import inetsoft.util.swap.SwapFileReadException;
import inetsoft.web.WebConfig;
import inetsoft.web.binding.handler.VSColumnHandler;
import inetsoft.web.composer.model.vs.*;
import inetsoft.web.composer.vs.dialog.DataOutputService;
import inetsoft.web.composer.vs.dialog.TextDialogServices;
import inetsoft.web.composer.vs.richtitle.*;
import inetsoft.web.viewsheet.command.MessageCommand;
import inetsoft.web.viewsheet.command.ViewsheetCommand;
import inetsoft.web.viewsheet.model.VSTextModel;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.VSOutputService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.ResponseEntity;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.util.List;
import java.util.*;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * The text dialog of a KPI card on an open sheet: what OK stores, and what the previews show
 * before it.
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
class KpiCardDialogTest {
   @BeforeEach
   void setUp() {
      services = new TextDialogServices(context);
      previews = new KpiCardDialogService(engine, services.dialogs, services.permissions,
                                          new RichTitleDialogService(engine));
   }

   @ParameterizedTest
   @EnumSource(Mode.class)
   void okWithoutAChangeStoresNothingNew(Mode mode) throws Exception {
      KpiCard card = card(mode);
      add(card, VizMark.MODERN_LIGHT);
      restyle(info().getRichTitle());
      ScalarBindingInfo binding = info().getScalarBindingInfo();
      binding.setAggregateValue("WeightedAverage");
      binding.setColumn2Value(binding.getColumnValue());
      binding.setNValue("3");
      binding.setScale(1000);
      // the first OK settles what the dialog has always written, such as the column type
      ok(open());
      String before = xml();

      ok(open());

      assertEquals(before, xml());
      assertEquals(card, info().getKpiCard());
      assertEquals("WeightedAverage", info().getScalarBindingInfo().getAggregateValue());
      assertNotNull(info().getScalarBindingInfo().getColumn2Value());
      assertEquals("3", info().getScalarBindingInfo().getNValue());
      assertEquals(1000, info().getScalarBindingInfo().getScale());
   }

   @Test
   void okIsOneUndoStepForSettingsDataTitleAndSize() throws Exception {
      add(card(Mode.CALCULATE), VizMark.MODERN_LIGHT);
      ok(open());
      sheet.rvs().addCheckpoint(sheet.vs().prepareCheckpoint());
      String before = xml();
      Dimension size = info().getPixelSize();

      KpiCard card = card(Mode.CALCULATE);
      card.setLayout(Layout.TREND_BELOW);
      card.setComparison(Comparison.LAST_YEAR);
      TextPropertyDialogModel model = open();
      model.setCardPaneModel(change(model.getCardPaneModel(), card));
      model.getDataOutputPaneModel().setAggregate("Max");
      ok(model);
      sheet.rvs().addCheckpoint(sheet.vs().prepareCheckpoint());

      assertEquals(card, info().getKpiCard());
      assertEquals(KpiCardLayouts.build(card), info().getRichTitle());
      assertEquals("Max", info().getScalarBindingInfo().getAggregateValue());
      assertNotEquals(size.height, info().getPixelSize().height, "the height follows");
      assertTrue(sheet.rvs().undo(null));
      assertEquals(before, xml());
   }

   @Test
   void aNewNameTakesTheTextIdsOfThePiecesThatStay() throws Exception {
      add(card(Mode.CALCULATE), VizMark.MODERN_LIGHT);
      ViewsheetInfo vinfo = sheet.vs().getViewsheetInfo();
      vinfo.setLocalID(NAME + "^_^Run.label", "id1");
      vinfo.setLocalID(NAME + "^_^Run.unit", "id2");
      KpiCard card = card(Mode.CALCULATE);
      card.setUnit(null);
      TextPropertyDialogModel model = open();
      model.setCardPaneModel(change(model.getCardPaneModel(), card));
      model.getTextGeneralPaneModel().getOutputGeneralPaneModel().getGeneralPropPaneModel()
         .getBasicGeneralPaneModel().setName("Card2");
      ok(model);

      TextVSAssembly renamed = (TextVSAssembly) sheet.vs().getAssembly("Card2");
      assertEquals(card, ((TextVSAssemblyInfo) renamed.getVSAssemblyInfo()).getKpiCard());
      assertEquals("id1", vinfo.getLocalID("Card2^_^Run.label"));
      assertNull(vinfo.getLocalID("Card2^_^Run.unit"));
   }

   @Test
   void aRefusedOrAForeignEditChangesNothing() throws Exception {
      add(card(Mode.CALCULATE), VizMark.MODERN_LIGHT);
      sheet.vs().getViewsheetInfo().setLocalID(NAME + "^_^Run.unit", "id2");
      KpiCard card = card(Mode.CALCULATE);
      card.setUnit(null);
      TextPropertyDialogModel model = open();
      model.setCardPaneModel(change(model.getCardPaneModel(), card));
      sheet.rvs().bumpWriteRevision();
      String before = xml();

      List<ViewsheetCommand> sent = send(model);

      assertEquals(before, xml());
      assertEquals("id2", sheet.vs().getViewsheetInfo().getLocalID(NAME + "^_^Run.unit"));
      assertTrue(sent.stream().anyMatch(c -> c instanceof MessageCommand message &&
         message.getType() == MessageCommand.Type.ERROR));

      // an older client or the agent sends no card
      model = open();
      model.setCardPaneModel(null);
      ok(model);
      assertEquals(card(Mode.CALCULATE), info().getKpiCard());

      // the other editor turned the card back
      model = open();
      info().setKpiCard(null);
      info().setRichTitle(null);
      model.setRevision(null);
      ok(model);
      assertFalse(info().isCard());
      assertNull(previews.preview(id(), NAME, request(model.getCardPaneModel()), null));
   }

   @Test
   void aCubeOfTheTrendIsCheckedAsTheBoundOne() throws Exception {
      add(card(Mode.ROW), VizMark.MODERN_LIGHT);
      KpiCard card = card(Mode.ROW);
      card.setTrendTable("___inetsoft_cube_x/y");
      TextPropertyDialogModel model = open();
      model.setCardPaneModel(change(model.getCardPaneModel(), card));
      doThrow(new SecurityException("no")).when(services.permissions)
         .checkNewCubeTableReadPermission("___inetsoft_cube_x/y", null, null);
      String before = xml();

      assertThrows(SecurityException.class, () -> ok(model));
      assertThrows(SecurityException.class,
                   () -> services.text.checkTrap(id(), model, NAME, null));
      assertThrows(SecurityException.class,
                   () -> previews.preview(id(), NAME, request(model.getCardPaneModel()), null));
      assertThrows(SecurityException.class, () -> previews.preview(
         id(), NAME, KpiCardPreviewRequest.builder().from(request(model)).data(null).build(),
         null));
      assertEquals(before, xml());
   }

   @Test
   void theTrapCheckSeesTheColumnsOfTheSettings() {
      KpiCard card = new KpiCard();
      card.setDateField(TitleRunScriptFixture.FIELD);
      add(card, VizMark.MODERN_LIGHT);
      assertFalse(trapColumns().contains(TitleRunScriptFixture.FIELD), "nothing reads the date");

      card.setComparison(Comparison.PREVIOUS_PERIOD);
      assertTrue(trapColumns().contains(TitleRunScriptFixture.FIELD));
      card.setMode(Mode.ROW);
      assertFalse(trapColumns().contains(TitleRunScriptFixture.FIELD));
      card.setTargetColumn(TitleRunScriptFixture.FIELD);
      assertTrue(trapColumns().contains(TitleRunScriptFixture.FIELD));
      info().setKpiCard(null);
      assertFalse(trapColumns().contains(TitleRunScriptFixture.FIELD), "a normal text");
   }

   private List<String> trapColumns() {
      HashSet<DataRef> all = new HashSet<>();
      new VSModelContext(sheet.rvs(), context.getBean(DataSourceRegistry.class)).getAttributes(
         info(), (TableAssembly) sheet.vs().getBaseWorksheet().getAssembly(
            sheet.chart().getTableName()), all, new HashSet<>());
      return all.stream().map(DataRef::getAttribute).toList();
   }

   // the preview shows what the object looks like after OK with the same dialog
   @ParameterizedTest
   @CsvSource({ "CALCULATE, MODERN_LIGHT", "CALCULATE, MODERN_DARK", "ROW, MODERN_LIGHT",
                "ROW, MODERN_DARK" })
   void thePreviewIsTheCardAfterOk(Mode mode, VizMark mark) throws Exception {
      for(Layout layout : Layout.values()) {
         sheet.vs().removeAssembly(NAME);
         add(card(mode), mark);
         info().getFormat().getUserDefinedFormat().setFormatValue("DecimalFormat");
         info().getFormat().getUserDefinedFormat().setFormatExtentValue("$#,##0.00");
         KpiCard card = card(mode);
         card.setLayout(layout);
         card.setLabel("2026");
         card.setStripes(List.of(Side.LEFT));
         card.setTinted(true);
         // the numbers of another aggregate, not those of the open card
         card.setUnit("='of ' + value");
         card.setTargetValue("=card.previous * 1.1");
         TextPropertyDialogModel model = open();
         model.setCardPaneModel(change(model.getCardPaneModel(), card));
         model.getDataOutputPaneModel().setAggregate("Max");
         model.getTextGeneralPaneModel().getPaddingPaneModel().setLeft(20);
         model.getTextGeneralPaneModel().getSizePositionPaneModel().setWidth(300);
         KpiCardPreviewModel preview = previews.preview(id(), NAME, request(model), null);
         RichTitlePreviewModel advanced = previews.previewAdvanced(
            id(), NAME, KpiCardPreviewRequest.builder().from(request(model))
               .draft(RichTitleDrafts.fromRichTitle(KpiCardLayouts.build(card))).build(), null);

         ok(model);

         TextVSAssembly text = (TextVSAssembly) sheet.vs().getAssembly(NAME);
         sheet.box().executeView(NAME, true);
         VSTextModel shown = new VSTextModel(text, sheet.rvs());
         assertNull(preview.getError());
         assertEquals(info().getPixelSize(),
                      new Dimension(preview.getWidth(), preview.getHeight()));
         assertEquals(json(shown.getCardLook()), json(preview.getLook()));
         assertEquals(json(shown.getRichTitle()), json(preview.getTitle()));
         assertEquals(json(shown.getObjectFormat()), json(preview.getFormat()));
         assertEquals(shown.getRichTitleSpoken(), preview.getSpoken());
         assertNull(preview.getUnmarkedText());
         assertTrue(preview.getSpoken().startsWith("2026"), preview.getSpoken());
         assertNotNull(info().getCardData().change(), "premise: there is an earlier value");

         assertEquals(json(shown.getRichTitle()), json(advanced.getTitle()));
         // both of the room inside the padding
         Insets inside = info().getRichTitleInsets();
         assertEquals(300 - inside.left - inside.right, advanced.getLaneWidth());
         assertEquals(preview.getHeight() - inside.top - inside.bottom, advanced.getLaneHeight());
         assertEquals(preview.getSpoken(), advanced.getSpoken());
         assertEquals("2026", advanced.getRuns().stream()
            .filter(run -> "label".equals(run.getId())).findFirst().orElseThrow().getText());
         assertTrue(advanced.getFlatText().contains("2026"));
         assertFalse(advanced.getFlatText().contains("$2,026"), advanced.getFlatText());
         assertFalse(advanced.isTooTall());
         assertEquals(mark == VizMark.MODERN_DARK, advanced.isDark());
         Color fill = info().getCardBox().fill();
         Color under = VSObjectChromeDefaults.cardComposite(VizContext.of(info()));
         assertEquals(RunColor.fixed(VSObjectChromeDefaults.flattenOver(fill, under))
                         .toAttribute(), advanced.getBackground(), "the tinted fill");
      }
   }

   @Test
   void aPreviewLeavesTheDashboardAlone() throws Exception {
      add(card(Mode.CALCULATE), VizMark.MODERN_LIGHT);
      KpiCardData data = KpiCardData.builder().value(7).build();
      sheet.cardData(NAME, data);
      sheet.box().executeView(NAME, true);
      TextVSAssemblyInfo stored = info();
      String before = xml();
      String text = stored.getText();
      Object chart = sheet.box().getData(TitleRunScriptFixture.CHART);
      int revision = sheet.rvs().getWriteRevision();
      int undo = sheet.rvs().size();

      for(Consumer<KpiCard> change : List.<Consumer<KpiCard>>of(
         c -> c.setLabel("=card.value"), c -> c.setTargetValue("=noSuchThing.value"),
         c -> c.setLayout(Layout.CENTRED), c -> c.setMode(Mode.ROW)))
      {
         KpiCard card = card(Mode.CALCULATE);
         change.accept(card);
         assertNotNull(previews.preview(
            id(), NAME, request(change(open().getCardPaneModel(), card)), null));
      }

      assertSame(stored, info());
      assertSame(data, info().getCardData());
      assertEquals(7, sheet.box().getData(NAME));
      assertSame(data, info().getCardData());
      assertEquals(before, xml());
      assertEquals(text, info().getText());
      assertSame(chart, sheet.box().getData(TitleRunScriptFixture.CHART));
      assertEquals(revision, sheet.rvs().getWriteRevision());
      assertEquals(undo, sheet.rvs().size());
   }

   @Test
   void theExpressionsReadTheDraftAndNotTheOpenCard() throws Exception {
      add(card(Mode.CALCULATE), VizMark.MODERN_LIGHT);
      sheet.cardData(NAME, KpiCardData.builder().value(7).build());
      KpiCard card = card(Mode.CALCULATE);
      card.setComparison(Comparison.NONE);
      card.setLabel("='Now ' + card.value");
      card.setUnit("$(p)");
      TextInputVSAssembly input = new TextInputVSAssembly(sheet.vs(), "p");
      input.setSelectedObject("per day");
      sheet.vs().addAssembly(input);
      sheet.box().executeOutput(input.getAssemblyEntry());

      KpiCardPreviewModel model = previews.preview(
         id(), NAME, request(change(open().getCardPaneModel(), card)), null);

      assertNull(model.getError());
      TextVSAssembly twin = new TextVSAssembly(sheet.vs(), "Twin");
      twin.setScalarBindingInfo((ScalarBindingInfo) info().getScalarBindingInfo().clone());
      sheet.vs().addAssembly(twin);
      Object value = sheet.box().getScope().execute("'' + Twin.value", NAME);
      assertTrue(texts(model.getTitle()).contains("Now " + value), texts(model.getTitle()).toString());
      assertTrue(texts(model.getTitle()).contains("per day"), texts(model.getTitle()).toString());
   }

   @Test
   void aFailingExpressionCostsItsPieceAndIsNamed() throws Exception {
      add(card(Mode.CALCULATE), VizMark.MODERN_LIGHT);
      KpiCard card = card(Mode.CALCULATE);
      card.setLabel("=noSuchThing.value");
      KpiCardPreviewRequest request = request(change(open().getCardPaneModel(), card));

      KpiCardPreviewModel model = previews.preview(id(), NAME, request, null);

      assertTrue(model.getError().startsWith("Label: "), model.getError());
      assertTrue(model.getError().contains("noSuchThing"), model.getError());
      assertFalse(model.getError().contains("\n"));
      assertTrue(texts(model.getTitle()).contains("h"), "the others are drawn");

      card.setTargetValue("=nothing.there");
      model = previews.preview(
         id(), NAME, request(change(open().getCardPaneModel(), card)), null);
      assertTrue(model.getError().startsWith("Target: "), "the first one: " + model.getError());

      // Advanced shows it at the run
      RichTitle title = KpiCardLayouts.build(card);
      RichTitlePreviewModel advanced = previews.previewAdvanced(
         id(), NAME, KpiCardPreviewRequest.builder().from(request)
            .draft(RichTitleDrafts.fromRichTitle(title)).build(), null);
      assertEquals(List.of("label"), advanced.getRuns().stream()
         .filter(run -> run.getFindings() != null).map(RichTitleRunPreview::getId).toList(),
                   "and says nothing of the font the pieces have from the object");
      ((TextRun) title.getRun("unit")).setFont(new Font("No Such Font", Font.PLAIN, 12));
      advanced = previews.previewAdvanced(id(), NAME, KpiCardPreviewRequest.builder()
         .from(request).draft(RichTitleDrafts.fromRichTitle(title)).build(), null);
      assertEquals(List.of("label", "unit"), advanced.getRuns().stream()
         .filter(run -> run.getFindings() != null).map(RichTitleRunPreview::getId).toList());
   }

   @Test
   void anUnmarkedCardShowsItsText() throws Exception {
      add(card(Mode.CALCULATE), null);
      KpiCardPreviewRequest request = request(open());
      KpiCardPreviewModel model = previews.preview(id(), NAME, request, null);

      assertTrue(model.getUnmarkedText().startsWith("New MRR\n"), model.getUnmarkedText());
      assertEquals(Set.of("width", "height", "format", "backdrop", "unmarkedText"), names(model));
      assertNull(previews.previewAdvanced(id(), NAME, request, null));
   }

   @Test
   void onlyACardHasAPreview() throws Exception {
      add(card(Mode.CALCULATE), VizMark.MODERN_LIGHT);
      KpiCardPreviewRequest request =
         KpiCardPreviewRequest.builder().from(request(open())).width(420).build();
      assertEquals(Set.of("width", "height", "format", "look", "title", "spoken", "backdrop"),
                   names(previews.preview(id(), NAME, request, null)));
      assertEquals("\"WIDTH\"", json(previews.preview(id(), NAME, request(open()), null)
                                        .getTrendRoom()).toString(), "as the browser reads it");
      sheet.vs().getFormatInfo().getFormat(VSAssemblyInfo.OBJECTPATH).getUserDefinedFormat()
         .setBackgroundValue("#102030");
      assertEquals("rgba(16,32,48,1.0)", previews.preview(id(), NAME, request, null).getBackdrop());
      assertNull(previews.preview(id(), "Nothing", request, null));
      assertNull(previews.preview(id(), TitleRunScriptFixture.CHART, request, null));
      assertNull(previews.previewAdvanced(id(), TitleRunScriptFixture.CHART, request, null));
   }

   @Test
   void anAuthorsHeightStaysAndCanBeTooSmall() throws Exception {
      add(card(Mode.CALCULATE), VizMark.MODERN_LIGHT);
      TextPropertyDialogModel model = open();
      model.getTextGeneralPaneModel().getSizePositionPaneModel().setHeight(40);
      model.getTextGeneralPaneModel().getSizePositionPaneModel().setSizeFollowsDensity(false);
      KpiCardPreviewRequest request = KpiCardPreviewRequest.builder().from(request(model))
         .draft(RichTitleDrafts.fromRichTitle(info().getRichTitle())).build();

      assertEquals(40, previews.preview(id(), NAME, request, null).getHeight());
      RichTitlePreviewModel advanced = previews.previewAdvanced(id(), NAME, request, null);
      assertTrue(advanced.isTooTall());
      assertEquals(40, advanced.getSetHeight());
      Insets inside = info().getRichTitleInsets();
      assertEquals(Math.max(0, 40 - inside.top - inside.bottom), advanced.getLaneHeight());

      ok(model);
      assertEquals(40, info().getPixelSize().height);
      model = open();
      model.getTextGeneralPaneModel().getSizePositionPaneModel().setSizeFollowsDensity(true);
      int height = previews.preview(id(), NAME, request(model), null).getHeight();
      assertTrue(height >= 100, "it follows the content again: " + height);
      ok(model);
      assertEquals(info().getPixelSize().height, height);
   }

   @Test
   void aLineBreakFromTheFormIsNeverDrawn() throws Exception {
      add(card(Mode.CALCULATE), VizMark.MODERN_LIGHT);
      KpiCardPaneModel pane = open().getCardPaneModel();
      pane = KpiCardPaneModel.builder().from(pane)
         .card(KpiCardModel.builder().from(pane.card()).label("New\nMRR").unit("='a\\nb'").build())
         .build();
      TextPropertyDialogModel model = open();
      model.setCardPaneModel(pane);

      List<String> texts = texts(previews.preview(id(), NAME, request(pane), null).getTitle());
      assertTrue(texts.contains("New MRR"), texts.toString());
      assertTrue(texts.contains("a b"), texts.toString());
      ok(model);
      assertEquals("New MRR", info().getKpiCard().getLabel());
      assertEquals("='a\\nb'", info().getKpiCard().getUnit());
   }

   @Test
   void theEndpointsAnswerTheBrowser() throws Exception {
      KpiCardDialogServiceProxy proxy = mock(KpiCardDialogServiceProxy.class);
      KpiCardDialogController controller = new KpiCardDialogController(proxy);
      add(card(Mode.CALCULATE), VizMark.MODERN_LIGHT);
      KpiCardPreviewRequest request = mapper.readValue(
         mapper.writeValueAsString(request(open())), KpiCardPreviewRequest.class);
      KpiCardPreviewModel model = previews.preview(id(), NAME, request, null);
      when(proxy.preview(id(), NAME, request, null)).thenReturn(model)
         .thenReturn(null)
         .thenThrow(new RuntimeException(new CancelledException("newer")))
         .thenThrow(new IllegalStateException("broken"));
      String path = Tool.byteEncode(id());

      assertSame(model, controller.preview(request, NAME, path, null).getBody());
      ResponseEntity<?> none = controller.preview(request, NAME, path, null);
      assertEquals(200, none.getStatusCode().value());
      assertNull(none.getBody());
      assertEquals(204, controller.preview(request, NAME, path, null).getStatusCode().value());
      assertThrows(IllegalStateException.class,
                   () -> controller.preview(request, NAME, path, null));
      when(proxy.previewAdvanced(id(), NAME, request, null)).thenThrow(new CancelledException());
      assertEquals(204,
                   controller.previewAdvanced(request, NAME, path, null).getStatusCode().value());

      KpiCardPaneModel pane = open().getCardPaneModel();
      KpiCardTitleRequest title = mapper.readValue(
         mapper.writeValueAsString(Map.of("pane", pane)), KpiCardTitleRequest.class);
      assertEquals(json(pane), json(controller.getTitle(title)));
      assertNull(controller.getTitle(new KpiCardTitleRequest(null, null)));
   }

   /**
    * The browser's specs read the same two files: they answer the form with {@code server.json}
    * and compare what it sends with {@code browser.json}. {@code -Dkpi.card.record=<folder>}
    * writes the former, and the spec writes the latter when it is gone. A new field of a model that
    * others use too needs no new files, one of the form does.
    */
   @Test
   void theServerReadsWhatTheBrowserSends() throws Exception {
      KpiCard card = fullCard();
      add(card, VizMark.MODERN_LIGHT);
      restyle(info().getRichTitle());
      info().setPixelSize(new Dimension(420, 240));
      // the first OK settles the column's type
      ok(open());
      JsonNode sent = contract("browser.json");
      ObjectNode answers = web.createObjectNode();
      String table = sheet.chart().getTableName();
      answers.set("model", web.valueToTree(
         services.text.getTextPropertyDialogModel(id(), NAME, null)));
      DataOutputService columns = new DataOutputService(
         engine, new VSOutputService(new VSColumnHandler(engine), engine), services.permissions);
      answers.set("columns", web.valueToTree(columns.getOutputTableColumns(id(), table, null)));
      KpiCardPreviewRequest form = read(sent, "preview", KpiCardPreviewRequest.class);
      KpiCardPreviewModel preview = previews.preview(id(), NAME, form, null);
      assertNull(preview.getError());
      answers.set("preview", web.valueToTree(preview));
      answers.set("failed", preview(form, edited -> edited.label("=noSuchThing.value")));
      answers.set("moreRows", preview(form, edited -> edited.mode(Mode.ROW)));
      AssetDataCache.getCache().clearCache();
      SreeEnv.setProperty("query.runtime.maxrow", "2");

      try {
         answers.set("limited", web.valueToTree(previews.preview(id(), NAME, form, null)));
      }
      finally {
         SreeEnv.remove("query.runtime.maxrow");
         AssetDataCache.getCache().clearCache();
      }

      KpiCardDialogController controller =
         new KpiCardDialogController(mock(KpiCardDialogServiceProxy.class));
      answers.set("title", web.valueToTree(
         controller.getTitle(read(sent, "title", KpiCardTitleRequest.class))));
      answers.set("advancedPreview", web.valueToTree(previews.previewAdvanced(
         id(), NAME, read(sent, "advancedPreview", KpiCardPreviewRequest.class), null)));
      answers.set("advanced", web.valueToTree(
         controller.getTitle(read(sent, "advanced", KpiCardTitleRequest.class))));

      info().setVizMark(null);
      answers.set("unmarked", web.valueToTree(previews.preview(id(), NAME, form, null)));
      info().setVizMark(VizMark.MODERN_LIGHT);

      String record = System.getProperty("kpi.card.record");

      if(record != null) {
         // the properties of a class have no order of their own
         web.writerWithDefaultPrettyPrinter().with(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
            .writeValue(new java.io.File(record, "server.json"),
                        web.treeToValue(answers, Object.class));
         return;
      }

      JsonNode expected = contract("server.json");
      Set<String> recorded = shape(expected);
      Set<String> now = shape(answers);
      assertEquals(Set.of(), without(recorded, now), "recorded, and missing now");
      assertEquals(List.of(), without(now, recorded).stream()
         .filter(field -> OWN_FIELD.matcher(field).lookingAt()).toList(), "new in the form");

      // these hold no measured text
      for(String part : List.of("/title", "/advanced", "/model/cardPaneModel")) {
         JsonNode pane = expected.at(part);
         JsonNode answer = answers.at(part);
         assertEquals(ownPart(pane), ownPart(answer), part);
         Set<String> lost = new TreeSet<>();
         compare(pane.path("title"), answer.path("title"), part + "/title", false, lost);
         assertEquals(Set.of(), lost);
      }

      TextPropertyDialogModel saved = read(sent, "saved", TextPropertyDialogModel.class);
      saved.setRevision(null);
      ok(saved);
      assertEquals("Net MRR", info().getKpiCard().getLabel(), "typed in Advanced");
      assertEquals(Trend.LINE, info().getKpiCard().getTrend(), "chosen in the form");
      assertNotNull(info().getRichTitle().getRun("r1"), "the author's own run");
      assertNotNull(info().getRichTitle().getRun("unit"), "deleted there and put back");
      assertNull(info().getRichTitle().getRun("targetLabel"), "deleted there");
      assertEquals(saved.getCardPaneModel().card(), KpiCardModel.of(info().getKpiCard()));
   }

   private JsonNode preview(KpiCardPreviewRequest form, Consumer<KpiCardModel.Builder> change)
      throws Exception
   {
      KpiCardModel.Builder card = KpiCardModel.builder().from(form.pane().card());
      change.accept(card);
      return web.valueToTree(previews.preview(id(), NAME, KpiCardPreviewRequest.builder()
         .from(form).pane(KpiCardPaneModel.builder().from(form.pane()).card(card.build()).build())
         .build(), null));
   }

   // everything that was sent is there again when the model is written
   private static <T> T read(JsonNode sent, String part, Class<T> type) throws Exception {
      T model = web.treeToValue(sent.path(part), type);
      Set<String> lost = new TreeSet<>();
      compare(sent.path(part), web.valueToTree(model), "", true, lost);
      assertEquals(Set.of(), lost, part);
      return model;
   }

   /**
    * @param lenient true to accept that a model leaves out what says nothing.
    */
   private static void compare(JsonNode sent, JsonNode read, String path, boolean lenient,
                               Set<String> lost)
   {
      if(sent.isObject() && (lenient || read.isObject())) {
         sent.properties().forEach(field -> compare(
            field.getValue(), read.path(field.getKey()), path + "/" + field.getKey(), lenient,
            lost));
      }
      else if(sent.isArray() && sent.size() == read.size() && (lenient || read.isArray())) {
         for(int i = 0; i < sent.size(); i++) {
            compare(sent.get(i), read.get(i), path + "/" + i, lenient, lost);
         }
      }
      else if(lenient ? !sent.asText().equals(read.asText()) &&
         !(read.isMissingNode() && (sent.isNull() || "false".equals(sent.asText()))) :
         !sent.equals(read))
      {
         lost.add(path + ": " + sent + " -> " + read);
      }
   }

   private static Set<String> shape(JsonNode model) {
      Set<String> shape = new TreeSet<>();
      shape(model, "", shape);
      return shape;
   }

   private static void shape(JsonNode model, String path, Set<String> shape) {
      if(!model.isContainerNode()) {
         shape.add(path + ": " + model.getNodeType());
      }

      model.properties().forEach(
         field -> shape(field.getValue(), path + "/" + field.getKey(), shape));

      if(model.isArray()) {
         model.forEach(item -> shape(item, path + "[]", shape));
      }
   }

   // the server names a font it lacks, which depends on the machine
   private static Set<String> without(Set<String> fields, Set<String> others) {
      Set<String> rest = new TreeSet<>(fields);
      rest.removeAll(others);
      rest.remove("/advancedPreview/missingTitleFont: STRING");
      return rest;
   }

   // the title is a model of charts and tables too
   private static JsonNode ownPart(JsonNode pane) {
      return ((ObjectNode) pane.deepCopy()).without(List.of("locale", "title"));
   }

   private static JsonNode contract(String file) throws Exception {
      try(java.io.InputStream in = KpiCardDialogTest.class.getResourceAsStream(file)) {
         return web.readTree(in);
      }
   }

   // no setting at its default, as far as a card can have them together
   private KpiCard fullCard() {
      KpiCard card = card(Mode.CALCULATE);
      card.setLayout(Layout.TREND_BELOW);
      card.setTargetColumn("Prev");
      card.setCount(5);
      card.setThisPeriod(ThisPeriod.DATE);
      card.setDateValue("2024-06-20");
      card.setLikeWithLike(false);
      card.setChangeDisplay(ChangeDisplay.BOTH);
      card.setPolarity(Polarity.HIGHER_WORSE);
      card.setCompareLabel("vs before");
      card.setTargetPolarity(Polarity.HIGHER_BETTER);
      card.setTrendUnit(Period.DAY);
      card.setTrendPoints(20);
      card.setTrendEndDot(false);
      card.setTrendTable(sheet.chart().getTableName());
      card.setTrendDateField("Date");
      card.setTrendMeasure("Prev");
      card.setTrendAggregate("Max");
      card.setAccent(new Color(0x336699));
      card.setStripes(List.of(Side.TOP, Side.LEFT));
      card.setStripeWidth(6);
      card.setTinted(true);
      card.setIcon("coin");
      card.setIconCircle(true);
      return card;
   }

   // what says nothing about the draft is no message of a piece
   @ParameterizedTest
   @MethodSource
   void aStoppedPieceIsNoFailure(RuntimeException stop) throws Exception {
      add(card(Mode.CALCULATE), VizMark.MODERN_LIGHT);
      KpiCard card = card(Mode.CALCULATE);
      card.setUnit("$(p)");
      KpiCardPreviewRequest request = request(change(open().getCardPaneModel(), card));
      var box = spy(sheet.box());
      var rvs = spy(sheet.rvs());
      doReturn(Optional.of(box)).when(rvs).getViewsheetSandbox();
      ViewsheetService stopping = mock(ViewsheetService.class);
      when(stopping.getViewsheet(any(), any())).thenReturn(rvs);
      doThrow(stop).when(box)
         .executeDynamicValues(any(TextVSAssembly.class), argThat((List<DynamicValue> values) ->
            values.size() == 1 && "$(p)".equals(values.get(0).getDValue())));

      RuntimeException thrown = assertThrows(RuntimeException.class, () -> new KpiCardDialogService(
         stopping, services.dialogs, services.permissions,
         new RichTitleDialogService(stopping)).preview(id(), NAME, request, null));
      assertTrue(thrown == stop || thrown == stop.getCause(), thrown.toString());
   }

   private static List<RuntimeException> aStoppedPieceIsNoFailure() {
      ScriptException stopped = new ScriptException("too slow");
      stopped.setStopped(true);
      return List.of(new CancelledException("newer"), stopped,
                     new RuntimeException(new CancelledException("newer")),
                     new ConfirmException("sure?"), new LockRestoreException("lost"),
                     new TableLoadException("lost rows", null),
                     new SwapFileReadException(new java.io.File("lost"), null));
   }

   // nothing of what isn't saved stays, and what is saved counts at once
   @Test
   void anotherComparisonIsReadOnlyAfterOk() throws Exception {
      add(card(Mode.CALCULATE), VizMark.MODERN_LIGHT);
      sheet.box().getData(NAME);
      KpiCardData data = info().getCardData();
      assertEquals("vs previous month", data.compareLabel());
      String before = xml();
      KpiCard card = card(Mode.CALCULATE);
      card.setComparison(Comparison.LAST_YEAR);
      card.setTargetValue("60000");
      TextPropertyDialogModel model = open();
      model.setCardPaneModel(change(model.getCardPaneModel(), card));
      model.getDataOutputPaneModel().setAggregate("Max");

      // looked at and checked, then Cancel
      previews.preview(id(), NAME, request(model), null);
      services.text.checkTrap(id(), model, NAME, null);
      assertUnchanged(data, before);

      // refused, as somebody else changed the dashboard
      sheet.rvs().bumpWriteRevision();
      send(model);
      assertUnchanged(data, before);

      model.setRevision(sheet.rvs().getWriteRevision());
      ok(model);
      Object value = sheet.box().getData(NAME);
      assertNull(info().getCardData().change(), "no rows of the year before");
      assertEquals(60000.0, info().getCardData().target());
      assertNotEquals(data.value(), value);

      // a color changes no number
      data = info().getCardData();
      model = open();
      card.setTinted(true);
      model.setCardPaneModel(change(model.getCardPaneModel(), card));
      ok(model);
      assertEquals(data, info().getCardData());
   }

   private void assertUnchanged(KpiCardData data, String xml) throws Exception {
      assertEquals(xml, xml());
      assertSame(data, info().getCardData());
      assertEquals(data.value(), sheet.box().getData(NAME));
      assertSame(data, info().getCardData());
   }

   private TextPropertyDialogModel open() throws Exception {
      return mapper.readValue(mapper.writeValueAsString(
         services.text.getTextPropertyDialogModel(id(), NAME, null)),
                              TextPropertyDialogModel.class);
   }

   private void ok(TextPropertyDialogModel model) throws Exception {
      assertEquals(List.of(), send(model).stream()
         .filter(MessageCommand.class::isInstance).map(MessageCommand.class::cast)
         .filter(message -> message.getType() == MessageCommand.Type.ERROR)
         .map(MessageCommand::getMessage).toList());
   }

   private List<ViewsheetCommand> send(TextPropertyDialogModel model) throws Exception {
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);
      services.text.setTextPropertyDialogModel(
         id(), NAME, mapper.readValue(mapper.writeValueAsString(model),
                                      TextPropertyDialogModel.class), "", null, dispatcher);
      ArgumentCaptor<ViewsheetCommand> commands = ArgumentCaptor.forClass(ViewsheetCommand.class);
      verify(dispatcher, atLeast(0)).sendCommand(commands.capture());
      return commands.getAllValues();
   }

   private static KpiCardPaneModel change(KpiCardPaneModel pane, KpiCard card) {
      return KpiCardPaneModel.builder().from(pane).card(KpiCardModel.of(card)).build();
   }

   private KpiCardPreviewRequest request(KpiCardPaneModel pane) throws Exception {
      TextPropertyDialogModel model = open();
      model.setCardPaneModel(pane);
      return request(model);
   }

   // as the browser takes it from the dialog
   private static KpiCardPreviewRequest request(TextPropertyDialogModel model) {
      TextGeneralPaneModel general = model.getTextGeneralPaneModel();
      SizePositionPaneModel size = general.getSizePositionPaneModel();
      RichTitleDraft.Padding padding = new RichTitleDraft.Padding();
      padding.setTop(general.getPaddingPaneModel().getTop());
      padding.setLeft(general.getPaddingPaneModel().getLeft());
      padding.setBottom(general.getPaddingPaneModel().getBottom());
      padding.setRight(general.getPaddingPaneModel().getRight());
      DataOutputPaneModel all = model.getDataOutputPaneModel();
      DataOutputPaneModel data = new DataOutputPaneModel();
      data.setTable(all.getTable());
      data.setColumn(all.getColumn());
      data.setAggregate(all.getAggregate());
      data.setWith(all.getWith());
      data.setNum(all.getNum());
      data.setMagnitude(all.getMagnitude());
      data.setColumnType(all.getColumnType());
      return KpiCardPreviewRequest.builder().pane(model.getCardPaneModel())
         .data(data).width(size.getWidth()).height(size.getHeight())
         .followContent(size.getSizeFollowsDensity()).padding(padding).build();
   }

   private void add(KpiCard card, VizMark mark) {
      TextVSAssembly text = new TextVSAssembly(sheet.vs(), NAME);
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) text.getVSAssemblyInfo();
      info.setVizMark(mark);
      info.initDefaultFormat();
      info.setPixelOffset(new Point(10, 20));
      info.setPixelSize(new Dimension(220, 100));
      ScalarBindingInfo binding = new ScalarBindingInfo();
      binding.setTableName(sheet.chart().getTableName());
      binding.setColumnValue(sheet.chart().getVSChartInfo().getYField(0).getName());
      binding.setAggregateValue("Sum");
      info.setScalarBindingInfo(binding);
      info.setKpiCard(card);
      info.setRichTitle(KpiCardLayouts.build(card));
      info.seedCardChrome();
      calc("Date", XSchema.DATE,
           "new Date(2024, field['Region'] == '" + TitleRunScriptFixture.EAST + "' ? 5 : 4, 10)");
      calc("Prev", XSchema.DOUBLE, "field['Total'] / 2");
      sheet.vs().addAssembly(text);
      binding.update(sheet.vs());
   }

   // the worksheet has neither a date nor a second number
   private void calc(String name, String type, String expression) {
      ExpressionRef column = new ExpressionRef(null, name);
      column.setExpression(expression);
      column.setDataType(type);
      CalculateRef calc = new CalculateRef(true);
      calc.setDataRef(column);
      calc.setName(name);
      calc.setDataType(type);
      calc.setSQL(false);
      sheet.vs().addCalcField(sheet.chart().getTableName(), calc);
   }

   private static KpiCard card(Mode mode) {
      KpiCard card = new KpiCard();
      card.setMode(mode);
      card.setLabel("New MRR");
      card.setUnit("h");
      card.setDateField("Date");
      card.setComparison(Comparison.PREVIOUS_PERIOD);
      card.setTargetValue("50000");
      card.setPreviousColumn("Prev");
      card.setTrend(Trend.AREA);
      return card;
   }

   private static void restyle(RichTitle title) {
      title.getRun("change").setForeground(RunColor.fixed(Color.MAGENTA));
      TitleCell cell = new TitleCell(title.getRows().size(), 0);
      TextRun own = new TextRun("r1", "Source: CRM & <b>");
      own.setName("source");
      cell.getRuns().add(own);
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      title.getCells().add(cell);
   }

   private static List<String> texts(ResolvedRichTitle title) {
      return title.getCells().stream().flatMap(cell -> cell.getLines().stream())
         .flatMap(line -> line.getRuns().stream()).map(ResolvedRun::getText).toList();
   }

   private static Set<String> names(Object model) {
      Set<String> names = new HashSet<>();
      mapper.valueToTree(model).fieldNames().forEachRemaining(names::add);
      return names;
   }

   private static Object json(Object value) {
      return mapper.valueToTree(value);
   }

   private String xml() {
      return TitleRunScriptFixture.xml(sheet.vs().getAssembly(NAME));
   }

   private TextVSAssemblyInfo info() {
      return (TextVSAssemblyInfo) sheet.vs().getAssembly(NAME).getVSAssemblyInfo();
   }

   private String id() {
      return composer.getRuntimeId();
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = TitleRunScriptFixture.open(false);

   private final TitleRunScriptFixture sheet = new TitleRunScriptFixture(composer);
   private TextDialogServices services;
   private KpiCardDialogService previews;

   @Autowired
   private ApplicationContext context;
   @Autowired
   private ViewsheetService engine;

   private static final String NAME = "Card1";
   private static final ObjectMapper mapper = new ObjectMapper();
   private static final ObjectMapper web = new WebConfig().objectMapper();
   // in the recorded answers, what only the form and its preview use
   private static final Pattern OWN_FIELD = Pattern.compile(
      "/(title|advanced|model/cardPaneModel)/(?!title/)|" +
         "/(preview|failed|moreRows|limited|unmarked)/(?!format/|title/)");
}
