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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.Hyperlink;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.filter.*;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.AbstractSheet;
import inetsoft.uql.asset.TableAssembly;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.binding.handler.VSColumnHandler;
import inetsoft.web.composer.vs.VSObjectTreeService;
import inetsoft.web.composer.vs.controller.VSLayoutService;
import inetsoft.web.composer.vs.objects.event.*;
import inetsoft.web.composer.vs.richtitle.RichTitleDrafts;
import inetsoft.web.portal.controller.database.QueryManagerService;
import inetsoft.web.viewsheet.Undoable;
import inetsoft.web.viewsheet.command.*;
import inetsoft.web.viewsheet.model.RuntimeViewsheetRef;
import inetsoft.web.viewsheet.model.VSObjectModelFactoryService;
import inetsoft.web.viewsheet.service.*;
import inetsoft.web.vswizard.service.VSWizardTemporaryInfoService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Turning a text into a KPI card and back, and creating a card, on an open composer sheet.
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
class KpiCardServiceTest {
   @BeforeEach
   void setUp() {
      VSAssemblyInfoHandler handler = mock(VSAssemblyInfoHandler.class);
      propertyService = new VSObjectPropertyService(
         coreLifecycleService, mock(VSColumnHandler.class), objectTreeService, handler,
         mock(VSWizardTemporaryInfoService.class), new VSCompositionService(),
         mock(SharedFilterService.class), dataSourceRegistry, mock(QueryManagerService.class));
      textService = new VSTextService(propertyService, viewsheetService, objectModelService,
                                      layoutService, coreLifecycleService);
      objectService = new ComposerObjectService(
         objectTreeService, coreLifecycleService, viewsheetService, handler, objectModelService,
         mock(VSObjectService.class), mock(VSCompositionService.class));
   }

   @ParameterizedTest(name = "{0}, bound {1}, mark {2}: {3}")
   @CsvSource({
      "text, true, MODERN_LIGHT, true",
      "New MRR, false, MODERN_LIGHT, true",
      "New MRR, false, MODERN_DARK, true",
      "='New ' + 1, false, MODERN_LIGHT, false",
      "$(p), false, MODERN_LIGHT, false",
      "'', false, MODERN_LIGHT, false",
      "'  ', false, MODERN_LIGHT, false",
      ", false, MODERN_LIGHT, false",
      "New MRR, false, , false",
      "text, true, , false",
      "='New ' + 1, true, MODERN_LIGHT, false",
      "'', true, MODERN_LIGHT, true"
   })
   void onlyAModernTextWithAValueOrATextOfItsOwnTurns(String text, boolean bound, VizMark mark,
                                                      boolean turns) throws Exception
   {
      add(text, bound, mark);
      String before = xml();

      List<ViewsheetCommand> sent = turn(true);

      assertEquals(turns, info().isCard());

      if(!turns) {
         assertEquals(before, xml(), "a refused text is not changed");
         assertNotNull(model(sent), "the browser gets the stored text back");
      }

      // the menu can't tell this one from a text; it never offers the others
      assertEquals("$(p)".equals(text) ?
         List.of(PARAMETER_REFUSAL) : List.of(), turns ? refusals(sent) : errors(sent));
   }

   @Test
   void onlyAnUnboundModernParameterTextIsExplained() throws Exception {
      add("$(p)", false, null);
      assertEquals(List.of(), errors(turn(true)), "a classic text");

      info().setVizMark(VizMark.MODERN_LIGHT);
      assertEquals(List.of(), errors(turn(false)), "turning back a text that is no card");

      vs().removeAssembly(NAME);
      add("$(p)", true, VizMark.MODERN_LIGHT);
      assertEquals(List.of(), refusals(turn(true)));
      assertTrue(info().isCard(), "a bound text shows its value, not the parameter");
   }

   @Test
   void turningRaisesNoError() throws Exception {
      add("text", true, VizMark.MODERN_LIGHT);

      assertEquals(List.of(), errors(turn(true)));
      assertEquals(List.of(), errors(turn(false)));
   }

   private static List<String> refusals(List<ViewsheetCommand> sent) {
      return errors(sent).stream().filter(PARAMETER_REFUSAL::equals).toList();
   }

   private static List<String> errors(List<ViewsheetCommand> sent) {
      return sent.stream()
         .filter(MessageCommand.class::isInstance).map(MessageCommand.class::cast)
         .filter(message -> message.getType() == MessageCommand.Type.ERROR)
         .map(MessageCommand::getMessage).toList();
   }

   @Test
   void anotherObjectNeverTurns() throws Exception {
      GaugeVSAssembly gauge = new GaugeVSAssembly(vs(), NAME);
      vs().addAssembly(gauge);
      String before = TitleRunScriptFixture.xml(gauge);

      turn(true);
      turn(false);

      assertEquals(before, TitleRunScriptFixture.xml(gauge));
   }

   @Test
   void aCardIsNotTurnedTwiceAndATextIsNotTurnedBack() throws Exception {
      add("New MRR", false, VizMark.MODERN_LIGHT);
      turn(false);
      assertFalse(info().isCard());
      assertEquals("New MRR", info().getTextValue());

      turn(true);
      info().getKpiCard().setTinted(true);
      String card = xml();
      turn(true);

      assertEquals(card, xml(), "its settings are not made again");
   }

   @Test
   void aTextOfAnEmbeddedDashboardNeverTurns() throws Exception {
      Viewsheet outer = new Viewsheet();
      outer.getVSAssemblyInfo().setName("vs1");
      Viewsheet inner = new Viewsheet();
      inner.getVSAssemblyInfo().setName("Inner");
      outer.addAssembly(inner);
      TextVSAssembly text = new TextVSAssembly(inner, NAME);
      text.setTextValue("New MRR");
      text.getVSAssemblyInfo().setVizMark(VizMark.MODERN_LIGHT);
      inner.addAssembly(text);
      assertSame(text, outer.getAssembly("Inner." + NAME), "premise: the outer sheet finds it");
      assertTrue(KpiCardService.canBeCard((TextVSAssemblyInfo) text.getVSAssemblyInfo()));
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(outer);
      ViewsheetService engine = mock(ViewsheetService.class);
      when(engine.getViewsheet(any(), any())).thenReturn(rvs);
      VSObjectPropertyService properties = mock(VSObjectPropertyService.class);
      ChangeCardModeEvent event = new ChangeCardModeEvent();
      event.setName("Inner." + NAME);
      event.setCard(true);

      new VSTextService(properties, engine, objectModelService, layoutService,
                        mock(CoreLifecycleService.class))
         .changeCardMode("vs1", event, "", null, mock(CommandDispatcher.class));

      verifyNoInteractions(properties);
   }

   @Test
   void theLabelIsTheStaticTextOrTheBoundColumn() throws Exception {
      add("New MRR", false, VizMark.MODERN_LIGHT);
      turn(true);
      assertEquals("New MRR", info().getKpiCard().getLabel());
      assertEquals("New MRR", labelRun());

      vs().removeAssembly(NAME);
      add("text", true, VizMark.MODERN_LIGHT);
      turn(true);
      assertEquals(column(), info().getKpiCard().getLabel());

      vs().removeAssembly(NAME);
      add("text", false, VizMark.MODERN_LIGHT);
      turn(true);
      assertEquals("Label", info().getKpiCard().getLabel(), "the toolbox text is no label");
   }

   @ParameterizedTest
   @CsvSource({
      "'New MRR\nsecond line', New MRR second line",
      "'New\r\n\r\nMRR', New MRR",
      "<b>New</b> MRR, New MRR",
      "New<br>MRR, New MRR",
      "<p>New</p><p>MRR</p>, New MRR",
      "R&amp;D &lt;b&gt;, R&D <b>",
      "R&D, R&D",
      "a < b, a < b",
      "Sales for {parameter.region}, Sales for {parameter.region}"
   })
   void theLabelIsTheTextAsItIsShown(String text, String label) throws Exception {
      add(text, false, VizMark.MODERN_LIGHT);
      turn(true);
      assertEquals(label, info().getKpiCard().getLabel());
      assertEquals(label, labelRun());

      turn(false);
      assertEquals(text, info().getTextValue(), "an untouched label brings the text back");
   }

   // the label would run what the text only shows
   @ParameterizedTest
   @CsvSource({
      "<b>=x</b>, false", "&#61;x, false", "'=\nx', false", "'\n=x', false",
      "<b>$(p)</b>, true", "'$(p)\n', true"
   })
   void aTextThatShowsAnExpressionOrAParameterStaysAText(String text, boolean parameter)
      throws Exception
   {
      add(text, false, VizMark.MODERN_LIGHT);
      String before = xml();
      List<ViewsheetCommand> sent = turn(true);
      assertFalse(info().isCard());
      assertEquals(before, xml());
      // the menu offers what isn't stored as an expression
      assertEquals(parameter ? List.of(PARAMETER_REFUSAL) : VSUtil.isScriptValue(text) ?
         List.of() : List.of(SCRIPT_REFUSAL), errors(sent));

      vs().removeAssembly(NAME);
      add(text, false, null);
      assertEquals(List.of(), errors(turn(true)), "a classic text");

      vs().removeAssembly(NAME);
      add(text, true, VizMark.MODERN_LIGHT);
      sent = turn(true);
      assertFalse(errors(sent).contains(SCRIPT_REFUSAL));
      assertEquals(!VSUtil.isScriptValue(text), info().isCard(),
                   "a bound one gets the column as its label");
   }

   @Test
   void markupWithoutWordsIsNoLabel() throws Exception {
      add("<br>", false, VizMark.MODERN_LIGHT);
      turn(true);
      assertFalse(info().isCard());
   }

   @Test
   void theCardKeepsWhatTheTextHad() throws Exception {
      full();
      TextVSAssemblyInfo before = info().clone(false);

      turn(true);

      TextVSAssemblyInfo card = info();
      assertEquals(before.getScalarBindingInfo(), card.getScalarBindingInfo());
      assertEquals(before.getPreConditionList(), card.getPreConditionList());
      assertEquals(before.getHyperlinkValue(), card.getHyperlinkValue());
      assertArrayEquals(new String[] { "Hot" }, card.getHighlightGroup().getNames());
      assertEquals(before.getScript(), card.getScript());
      assertEquals(before.getTextValue(), card.getTextValue());
      assertEquals(before.getFormat().getUserDefinedFormat(),
                   card.getFormat().getUserDefinedFormat());
      assertEquals(new Insets(12, 12, 12, 12), card.getPadding());
      assertFalse(card.isUserSize());
      assertEquals(100, card.getPixelSize().width);
      assertTrue(card.getPixelSize().height >= 100, "no card starts lower than a new one");
   }

   @Test
   void aTextComesBackAsItWas() throws Exception {
      full();
      box().updateAssembly(NAME);
      box().executeView(NAME, true);
      String before = withoutSize(xml());

      turn(true);
      assertNotEquals(before, withoutSize(xml()), "premise: it was a card");
      Dimension size = info().getPixelSize();
      turn(false);

      assertEquals(before, withoutSize(xml()));
      assertEquals(size, info().getPixelSize(), "the box keeps the card's size");
   }

   @Test
   void highlightsAreOffOnTheCardAndOnAgainAfterIt() throws Exception {
      full();
      box().updateAssembly(NAME);
      box().executeView(NAME, true);
      assertEquals(Color.RED, info().getHighlightForeground(), "premise: the highlight matches");

      turn(true);
      assertNull(info().getHighlightForeground());
      assertNotNull(info().getHighlightGroup());

      turn(false);
      assertEquals(Color.RED, info().getHighlightForeground());
   }

   @Test
   void theLabelOfAnUnboundCardBecomesItsText() throws Exception {
      add("New MRR", false, VizMark.MODERN_LIGHT);
      turn(true);
      setLabel("MRR");
      turn(false);

      assertEquals("MRR", info().getTextValue());
      assertNull(info().getKpiCard());
      assertNull(info().getRichTitle());

      turn(true);
      turn(false);
      assertEquals("MRR", info().getTextValue());
   }

   @ParameterizedTest
   @ValueSource(strings = { "=card.period", "=field['Region']" })
   void aLabelThatReadsTheCardIsNoText(String label) throws Exception {
      add("New MRR", false, VizMark.MODERN_LIGHT);
      turn(true);
      setLabel(label);
      turn(false);

      assertEquals("New MRR", info().getTextValue());
   }

   @Test
   void aBoundOrLabellessCardKeepsTheOldText() throws Exception {
      add("old", true, VizMark.MODERN_LIGHT);
      turn(true);
      setLabel("Other");
      turn(false);
      assertEquals("old", info().getTextValue());

      vs().removeAssembly(NAME);
      add("New MRR", false, VizMark.MODERN_LIGHT);
      turn(true);
      setLabel(null);
      turn(false);
      assertEquals("New MRR", info().getTextValue());

      vs().removeAssembly(NAME);
      add("text", false, VizMark.MODERN_LIGHT);
      turn(true);
      turn(false);
      assertEquals("text", info().getTextValue(), "an untouched label is not taken over");
   }

   @Test
   void anUnmarkedCardCanStillBeTurnedBack() throws Exception {
      add("New MRR", false, VizMark.MODERN_LIGHT);
      turn(true);
      info().setVizMark(null);
      turn(false);

      assertFalse(info().isCard());
   }

   @Test
   void turningBackDropsTheTextIdsOfThePieces() throws Exception {
      add("New MRR", false, VizMark.MODERN_LIGHT);
      turn(true);
      ViewsheetInfo vinfo = vs().getViewsheetInfo();
      vinfo.setLocalID(NAME + "^_^Run.label", "id1");
      vinfo.setLocalID(NAME + "2^_^Run.label", "id2");
      vinfo.setLocalID(NAME, "whole");

      turn(false);

      assertNull(vinfo.getLocalID(NAME + "^_^Run.label"));
      assertEquals("id2", vinfo.getLocalID(NAME + "2^_^Run.label"));
      assertEquals("whole", vinfo.getLocalID(NAME));
   }

   @Test
   void aPropertyEditFitsTheCard() throws Exception {
      add("New MRR", false, VizMark.MODERN_LIGHT);
      turn(true);
      TextVSAssemblyInfo info = info().clone(false);
      KpiCard before = info.getKpiCard().clone();
      info.getKpiCard().setLabel("a label of so many words that it needs a lot of lines ".repeat(6));
      KpiCardLayouts.update(info.getRichTitle(), before, info.getKpiCard());

      ((TextRun) info.getRichTitle().getRun(KpiCardNames.LABEL_RUN))
         .setFont(new Font("Arial", Font.PLAIN, 90));
      edit(info);
      int height = info().getPixelSize().height;
      assertTrue(height > 100, "the card grew: " + height);
      assertEquals(info().getCardContentHeight(100), height);

      info = info().clone(false);
      info.setUserSize(true);
      info.setPixelSize(new Dimension(100, 60));
      edit(info);
      info = info().clone(false);
      ((TextRun) info.getRichTitle().getRun(KpiCardNames.LABEL_RUN))
         .setFont(new Font("Arial", Font.PLAIN, 12));
      edit(info);
      assertEquals(new Dimension(100, 60), info().getPixelSize(), "an author's height stays");
   }

   private void edit(TextVSAssemblyInfo info) throws Exception {
      propertyService.editObjectProperty(sheet.rvs(), info, NAME, NAME, "", null,
                                         mock(CommandDispatcher.class));
   }

   @Test
   void eachTurnIsOneUndoStep() throws Exception {
      add("New MRR", false, VizMark.MODERN_LIGHT);
      RuntimeViewsheet rvs = sheet.rvs();
      rvs.addCheckpoint(vs().prepareCheckpoint());
      String text = xml();
      turn(true);
      rvs.addCheckpoint(vs().prepareCheckpoint());
      String card = xml();
      turn(false);
      rvs.addCheckpoint(vs().prepareCheckpoint());

      assertTrue(rvs.undo(null));
      assertEquals(card, xml());
      assertTrue(rvs.undo(null));
      assertEquals(text, xml());
      assertTrue(rvs.redo(null));
      assertEquals(card, xml());
   }

   // the aspect adds one step per call of a marked method, so the endpoint is one and only calls
   @Test
   void theEndpointIsUndoableAndCallsTheServiceOnce() throws Exception {
      Method method = VSTextController.class.getMethod(
         "changeCardMode", ChangeCardModeEvent.class, String.class, java.security.Principal.class,
         CommandDispatcher.class);
      assertNotNull(method.getAnnotation(Undoable.class));
      assertArrayEquals(new String[] { "/composer/viewsheet/vsText/changeCardMode" },
                        method.getAnnotation(MessageMapping.class).value());
      RuntimeViewsheetRef ref = mock(RuntimeViewsheetRef.class);
      when(ref.getRuntimeId()).thenReturn("vs1");
      VSTextServiceProxy proxy = mock(VSTextServiceProxy.class);
      ChangeCardModeEvent event =
         new ObjectMapper().readValue("{\"name\":\"T\",\"card\":true}", ChangeCardModeEvent.class);

      new VSTextController(ref, proxy).changeCardMode(event, "uri", null, null);

      verify(proxy).changeCardMode("vs1", event, "uri", null, null);
      verifyNoMoreInteractions(proxy);
      assertTrue(event.isCard());
   }

   @ParameterizedTest
   @EnumSource(VizMark.class)
   @NullSource
   void aTypedTextLeavesACardAlone(VizMark mark) throws Exception {
      add("text", true, VizMark.MODERN_LIGHT);
      turn(true);
      info().setVizMark(mark);
      String card = xml();
      ChangeVSObjectTextEvent event = new ChangeVSObjectTextEvent();
      event.setName(NAME);
      event.setText("typed");
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);

      textService.changeText(id(), event, "", null, dispatcher);

      assertEquals(card, xml());
      assertNotNull(model(sent(dispatcher)), "the browser gets the card back");
   }

   @Test
   void aTypedTextIsStoredInANormalText() throws Exception {
      add("text", true, VizMark.MODERN_LIGHT);
      ChangeVSObjectTextEvent event = new ChangeVSObjectTextEvent();
      event.setName(NAME);
      event.setText("typed");

      textService.changeText(id(), event, "", null, mock(CommandDispatcher.class));

      assertEquals("typed", info().getTextValue());
      assertNull(info().getScalarBindingInfo());
   }

   @ParameterizedTest
   @EnumSource(VizMark.class)
   void theToolboxCreatesACard(VizMark mark) throws Exception {
      vs().getVSAssemblyInfo().setVizMark(mark);

      String name = create(true);

      TextVSAssembly text = (TextVSAssembly) vs().getAssembly(name);
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) text.getVSAssemblyInfo();
      assertTrue(info.isCard());
      assertEquals(new Dimension(280, 100), info.getPixelSize());
      assertEquals(new Point(100, 80), info.getPixelOffset());
      assertEquals(new Insets(12, 12, 12, 12), info.getPadding());
      assertFalse(info.isUserSize());
      KpiCard plain = new KpiCard();
      plain.setLabel("Label");
      assertEquals(plain, info.getKpiCard(), "a new card is plain");
      assertTrue(info.isRichTitleActive());
   }

   @Test
   void aClassicDashboardGetsNoCard() throws Exception {
      vs().getVSAssemblyInfo().setVizMark(null);
      int count = vs().getAssemblies().length;

      assertNull(create(true));
      assertEquals(count, vs().getAssemblies().length);

      String text = create(false);
      assertFalse(((TextVSAssemblyInfo) vs().getAssembly(text).getVSAssemblyInfo()).isCard());
   }

   @ParameterizedTest
   @EnumSource(VizMark.class)
   @NullSource
   void theBrowserHearsWhetherNewObjectsAreModern(VizMark mark) {
      vs().getVSAssemblyInfo().setVizMark(mark);

      for(String gate : new String[] { "true", "false" }) {
         SreeEnv.setProperty("viewsheet.modernVisualization", gate);
         CommandDispatcher dispatcher = mock(CommandDispatcher.class);
         coreLifecycleService.setViewsheetInfo(sheet.rvs(), "", dispatcher);
         SetViewsheetInfoCommand command = sent(dispatcher).stream()
            .filter(SetViewsheetInfoCommand.class::isInstance)
            .map(SetViewsheetInfoCommand.class::cast).findFirst().orElseThrow();

         assertEquals(mark != null, command.getInfo().get("newObjectsModern"));
      }
   }

   @AfterEach
   void clearGate() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
   }

   @Test
   void onlyATextIsCreatedAsACard() {
      vs().getVSAssemblyInfo().setVizMark(VizMark.MODERN_LIGHT);
      assertNull(KpiCardService.createCard(sheet.rvs(), AbstractSheet.GAUGE_ASSET));
      assertNull(KpiCardService.createCard(sheet.rvs(), 0));
   }

   @Test
   void advancedStoresTheDraftAndReadsTheLabelBack() throws Exception {
      add("New MRR", false, VizMark.MODERN_LIGHT);
      turn(true);
      RichTitle title = info().getRichTitle().clone();
      ((TextRun) title.getRun(KpiCardNames.LABEL_RUN)).setValue("Edited");

      changeRichTitle(title, false);

      assertEquals(title, info().getRichTitle());
      assertEquals("Edited", info().getKpiCard().getLabel());
      String card = xml();

      changeRichTitle(title, true);
      changeRichTitle(null, true);
      changeRichTitle(null, false);
      assertEquals(card, xml(), "a card has no plain title to go to");

      info().setVizMark(null);
      card = xml();
      ((TextRun) title.getRun(KpiCardNames.LABEL_RUN)).setValue("Again");
      changeRichTitle(title, false);
      assertEquals(card, xml(), "a card that isn't drawn has no title to edit");
   }

   @Test
   void aNormalTextHasNoTitleToEdit() throws Exception {
      add("New MRR", false, VizMark.MODERN_LIGHT);
      String before = xml();

      changeRichTitle(TitleRunScriptFixture.title(new TextRun("title", "x")), false);

      assertEquals(before, xml());
   }

   private void changeRichTitle(RichTitle title, boolean toPlain) throws Exception {
      ChangeRichTitleEvent event = new ChangeRichTitleEvent();
      event.setName(NAME);
      event.setDraft(title == null ? null : RichTitleDrafts.fromRichTitle(title));
      event.setToPlain(toPlain);
      objectService.changeRichTitle(id(), event, null, mock(CommandDispatcher.class));
   }

   private String create(boolean card) throws Exception {
      AddNewVSObjectEvent event = new AddNewVSObjectEvent();
      event.setType(AbstractSheet.TEXT_ASSET);
      event.setxOffset(100);
      event.setyOffset(80);
      event.setKpiCard(card);
      return objectService.addNewObject(id(), event, null, mock(CommandDispatcher.class), "");
   }

   private void setLabel(String label) {
      KpiCard before = info().getKpiCard().clone();
      info().getKpiCard().setLabel(label);
      KpiCardLayouts.update(info().getRichTitle(), before, info().getKpiCard());
   }

   private String labelRun() {
      return ((TextRun) info().getRichTitle().getRun(KpiCardNames.LABEL_RUN))
         .getValue().getDValue();
   }

   private List<ViewsheetCommand> turn(boolean card) throws Exception {
      ChangeCardModeEvent event = new ChangeCardModeEvent();
      event.setName(NAME);
      event.setCard(card);
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);
      textService.changeCardMode(id(), event, "", null, dispatcher);
      return sent(dispatcher);
   }

   private static List<ViewsheetCommand> sent(CommandDispatcher dispatcher) {
      ArgumentCaptor<ViewsheetCommand> commands = ArgumentCaptor.forClass(ViewsheetCommand.class);
      verify(dispatcher, atLeast(0)).sendCommand(commands.capture());
      verify(dispatcher, atLeast(0)).sendCommand(any(), commands.capture());
      return commands.getAllValues();
   }

   private static JsonNode model(List<ViewsheetCommand> sent) {
      return sent.stream()
         .filter(RefreshVSObjectCommand.class::isInstance)
         .map(c -> (JsonNode) new ObjectMapper()
            .valueToTree(((RefreshVSObjectCommand) c).getInfo()))
         .filter(m -> NAME.equals(m.path("absoluteName").asText()))
         .reduce((a, b) -> b).orElse(null);
   }

   // a text as the toolbox makes it
   private void add(String text, boolean bound, VizMark mark) {
      vs().getVSAssemblyInfo().setVizMark(mark);
      TextVSAssembly assembly = new TextVSAssembly(vs(), NAME);
      assembly.initDefaultFormat();
      assembly.setTextValue(text);
      assembly.getVSAssemblyInfo().setPixelSize(new Dimension(100, 20));

      if(bound) {
         ScalarBindingInfo binding = new ScalarBindingInfo();
         binding.setTableName(sheet.chart().getTableName());
         binding.setColumnValue(column());
         binding.setAggregateValue("Count");
         assembly.setScalarBindingInfo(binding);
      }

      vs().addAssembly(assembly);
   }

   // a bound text with everything an author can give it
   private void full() {
      add("text", true, VizMark.MODERN_LIGHT);
      TextVSAssemblyInfo info = info();
      VSFormat user = info.getFormat().getUserDefinedFormat();
      user.setFormatValue("DecimalFormat");
      user.setFormatExtentValue("$#,##0");
      user.setForegroundValue("0x112233");
      user.setBackgroundValue("0xfefefe");
      user.setBordersValue(new Insets(4097, 4097, 4097, 4097));
      Condition condition = new Condition(XSchema.STRING);
      condition.setOperation(XCondition.EQUAL_TO);
      condition.addValue("nowhere");
      condition.setNegated(true);
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(new AttributeRef(null, column()), condition, 0));
      info.setPreConditionList(list);
      Hyperlink link = new Hyperlink();
      link.setLink("http://example.com");
      link.setLinkType(Hyperlink.WEB_LINK);
      info.setHyperlinkValue(link);
      info.setPopComponentValue(TitleRunScriptFixture.CHART);
      info.setCustomTooltipStringValue("tip");
      info.setScript("var x = 1;");
      info.setScriptEnabled(true);
      TextHighlight highlight = new TextHighlight();
      highlight.setName("Hot");
      highlight.setForeground(Color.RED);
      Condition over = new Condition(XSchema.DOUBLE);
      over.setOperation(XCondition.GREATER_THAN);
      over.addValue(-1d);
      ConditionList rule = new ConditionList();
      rule.append(new ConditionItem(new AttributeRef(null, "value"), over, 0));
      highlight.setConditionGroup(rule);
      HighlightGroup group = new HighlightGroup();
      group.addHighlight("Hot", highlight);
      info.setHighlightGroup(group);
   }

   private static String withoutSize(String xml) {
      return xml.replaceAll("(pixelSize|height|width|pixelHeight|userSize)=\"[^\"]*\"", "");
   }

   private String column() {
      TableAssembly table = (TableAssembly)
         vs().getBaseWorksheet().getAssembly(sheet.chart().getTableName());
      ColumnSelection columns = table.getColumnSelection(true);
      return columns.getAttribute(columns.getAttributeCount() - 1).getName();
   }

   // the action names are a set without an order of its own
   private String xml() {
      return Pattern.compile("(?<=<actionNames><!\\[CDATA\\[)[^]]*")
         .matcher(TitleRunScriptFixture.xml(vs().getAssembly(NAME)))
         .replaceAll(names -> Matcher.quoteReplacement(
            Arrays.stream(names.group().split("\\^")).sorted().collect(Collectors.joining("^"))));
   }

   private TextVSAssemblyInfo info() {
      return (TextVSAssemblyInfo) vs().getAssembly(NAME).getVSAssemblyInfo();
   }

   private Viewsheet vs() {
      return sheet.vs();
   }

   private inetsoft.report.composition.execution.ViewsheetSandbox box() {
      return sheet.box();
   }

   private String id() {
      return composer.getRuntimeId();
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = TitleRunScriptFixture.open(false);

   private final TitleRunScriptFixture sheet = new TitleRunScriptFixture(composer);
   private VSObjectPropertyService propertyService;
   private VSTextService textService;
   private ComposerObjectService objectService;

   @Autowired
   private ViewsheetService viewsheetService;
   @Autowired
   private CoreLifecycleService coreLifecycleService;
   @Autowired
   private VSObjectModelFactoryService objectModelService;
   @Autowired
   private VSObjectTreeService objectTreeService;
   @Autowired
   private VSLayoutService layoutService;
   @Autowired
   private DataSourceRegistry dataSourceRegistry;

   private static final String NAME = "Text9";
   private static final String SCRIPT_REFUSAL =
      "A text that shows an expression can't be turned into a KPI card.";
   private static final String PARAMETER_REFUSAL =
      "A text that shows a parameter can't be turned into a KPI card.";
}
