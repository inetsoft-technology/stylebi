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
package inetsoft.report.composition.execution;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.io.viewsheet.KpiCardExportFixture;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.asset.ExpressionValue;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.uql.util.TableLoadException;
import inetsoft.uql.util.XUtil;
import inetsoft.util.CancelledException;
import inetsoft.util.ChangeCancelledException;
import inetsoft.util.script.ScriptException;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.binding.handler.VSColumnHandler;
import inetsoft.web.binding.service.DataRefModelFactoryService;
import inetsoft.web.composer.vs.objects.controller.*;
import inetsoft.web.portal.controller.database.QueryManagerService;
import inetsoft.web.viewsheet.command.AddVSObjectCommand;
import inetsoft.web.viewsheet.command.RefreshVSObjectCommand;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import inetsoft.web.viewsheet.model.VSTextModel;
import inetsoft.web.viewsheet.service.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.text.DecimalFormat;
import java.util.List;

import static inetsoft.report.composition.execution.RichTitleRequestTrace.script;
import static inetsoft.report.composition.execution.RichTitleRequestTrace.step;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * How often the requests of a dashboard run the values of a KPI card. One letter each: d the
 * target, l the label, v the value, t the threshold of a rule, s the card's script, U an update
 * of the card and F a fetch of its data.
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
class KpiCardEvaluationTest {
   @BeforeEach
   void setUp() {
      trace = new RichTitleRequestTrace(viewsheet());
      TextInputVSAssembly goal = new TextInputVSAssembly(viewsheet(), "goal");
      goal.setDataType(XSchema.DOUBLE);
      goal.setSelectedObject(3.0);
      ((InputVSAssemblyInfo) goal.getVSAssemblyInfo()).setRefreshValue("false");
      ((InputVSAssemblyInfo) goal.getVSAssemblyInfo()).setRefresh(false);
      viewsheet().addAssembly(goal);
   }

   @AfterEach
   void clearScriptErrors() {
      WorksheetService.ASSET_EXCEPTIONS.remove();
   }

   /**
    * A reset drops the data it fetched on its way, before the selections count. A text fetches it
    * again for its model, a card already for its view.
    */
   @Test
   void eachValueRunsOnceAView() throws Exception {
      twin("Twin");
      assertEquals("""
         view: none
         view again: none
         export values: none
         reset: F
         model: F
         """, counts("Twin"));
      viewsheet().removeAssembly("Twin");
      card("Card");
      assertEquals("""
         view: Fdlvt
         view again: none
         export values: lvt
         reset: FdFdlvt
         model: none
         """, counts("Card"), "the same reads as a text's");
   }

   @Test
   void aScriptRunsNoValueAgain() throws Exception {
      TextVSAssembly card = card("Card");
      card.setScript(script("s") + "goal.value;");
      card.getVSAssemblyInfo().setScriptEnabled(true);
      assertEquals("Fdlvts", trace.of("Card", () -> box().executeView("Card", true)));
      assertEquals("lvts", trace.of("Card", () -> box().executeView("Card", true)));
   }

   @Test
   void theValuesReachTheRulesAndTheText() throws Exception {
      TextVSAssembly card = card("Card");
      box().executeOutput(card.getAssemblyEntry());
      box().executeView("Card", true);
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) card.getVSAssemblyInfo();
      Object value = card.getValue();
      assertInstanceOf(Number.class, value, "premise: the bound value");
      assertEquals(value, info.getCardValue("value"));
      assertEquals("New MRR\n" + lines(value), info.getText());
      assertEquals("Hot", info.getRichTitle().getRun("value").getMatchName());
      assertEquals(50d, info.getCardValue("target"));
   }

   @Test
   void anInputRunsTheValuesOnce() throws Exception {
      TextVSAssembly card = card("Card");
      ((TextRun) info(card).getRichTitle().getRun("label"))
         .setValue(step("l", "'Goal ' + goal.value"));
      box().reset(new ChangedAssemblyList());
      assertTrue(info(card).getText().startsWith("Goal 3\n"), info(card).getText());

      assertEquals("Fdlvt", trace.of("Card", () -> submit("4")));

      assertTrue(info(card).getText().startsWith("Goal 4\n"), info(card).getText());
   }

   // the value piece reads the card's value, so it runs after the new one is there
   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void anInputInTheConditionReachesTheValue(boolean refresh) throws Exception {
      TextInputVSAssembly goal = (TextInputVSAssembly) viewsheet().getAssembly("goal");
      ((InputVSAssemblyInfo) goal.getVSAssemblyInfo()).setRefreshValue(refresh + "");
      ((InputVSAssemblyInfo) goal.getVSAssemblyInfo()).setRefresh(refresh);
      TextVSAssembly card = card("Card");
      TextVSAssembly text = twin("Twin");

      for(TextVSAssembly each : List.of(card, text)) {
         each.setPreConditionList(over("goal"));
      }

      box().reset(new ChangedAssemblyList());
      assertEquals("New MRR\n" + lines(text.getValue()), info(card).getText());
      Object before = text.getValue();

      submit("100000");
      assertEquals("New MRR\n" + lines(text.getValue()), info(card).getText());
      submit("4");
      assertEquals("New MRR\n" + lines(text.getValue()), info(card).getText());
      assertInstanceOf(Number.class, text.getValue());
      submit("100000");

      assertNotEquals(before, text.getValue(), "premise: the condition reads the input");
      assertInstanceOf(Number.class, before);
      assertEquals("New MRR\n" + lines(text.getValue()), info(card).getText());
   }

   @Test
   void aSelectionReachesTheValue() throws Exception {
      TextVSAssembly card = card("Card");
      TextVSAssembly text = twin("Twin");
      ChartVSAssembly chart = (ChartVSAssembly) viewsheet().getAssembly("Chart1");
      SelectionListVSAssembly list = new SelectionListVSAssembly(viewsheet(), "Regions");
      list.setTableName(chart.getTableName());
      list.setDataRef(new ColumnRef(new AttributeRef(null, "Region")));
      viewsheet().addAssembly(list);
      box().reset(new ChangedAssemblyList());
      Object before = text.getValue();
      assertEquals("New MRR\n" + lines(before), info(card).getText());

      list.setStateSelectionList(new SelectionList());
      SelectionValue value = new SelectionValue("USA East", "USA East");
      value.setSelected(true);
      list.getStateSelectionList().addSelectionValue(value);
      ChangedAssemblyList changed = new ChangedAssemblyList();
      box().processChange("Regions", VSAssembly.OUTPUT_DATA_CHANGED, changed);
      coreLifecycleService.execute(
         viewer.getRuntimeViewsheet(), "Regions", "", changed, mock(CommandDispatcher.class), true);

      assertNotEquals(before, text.getValue(), "premise: the selection filters");
      assertEquals("New MRR\n" + lines(text.getValue()), info(card).getText());
   }

   private ConditionList over(String input) {
      UserVariable variable = new UserVariable(input);
      variable.setTypeNode(XSchema.createPrimitiveType(XSchema.DOUBLE));
      Condition condition = new Condition(XSchema.DOUBLE);
      condition.setOperation(XCondition.GREATER_THAN);
      condition.addValue(variable);
      ConditionList list = new ConditionList();
      ChartVSAssembly chart = (ChartVSAssembly) viewsheet().getAssembly("Chart1");
      list.append(new ConditionItem(new AttributeRef(
         null, chart.getVSChartInfo().getYField(0).getName()), condition, 0));
      return list;
   }

   @Test
   void anInputTheCardDoesNotReadRunsWhatItRunsForAText() throws Exception {
      TextInputVSAssembly other = new TextInputVSAssembly(viewsheet(), "goal2");
      other.setDataType(XSchema.DOUBLE);
      ((InputVSAssemblyInfo) other.getVSAssemblyInfo()).setRefreshValue("false");
      ((InputVSAssemblyInfo) other.getVSAssemblyInfo()).setRefresh(false);
      viewsheet().addAssembly(other);
      card("Card");
      twin("Twin");
      box().reset(new ChangedAssemblyList());
      assertEquals("none", trace.of("Card", () -> submit("goal2", "4")));
      assertEquals("none", trace.of("Twin", () -> submit("goal2", "5")));
   }

   @Test
   void anExportRunsAsOftenAsForAText() throws Exception {
      twin("Twin");
      box().reset(new ChangedAssemblyList());
      String text = trace.of("Twin", this::export);
      TextVSAssembly card = card("Card");
      box().reset(new ChangedAssemblyList());

      String letters = trace.of("Card", this::export);

      for(String letter : List.of("d", "l", "v", "t")) {
         assertTrue(letters.chars().filter(c -> c == letter.charAt(0)).count() <= 1, letters);
      }

      assertEquals(text.replace("none", ""), letters.replaceAll("[dlvt]|none", ""),
                   "the same reads as a text's");
      assertEquals("New MRR\n" + lines(card.getValue()), info(card).getText());
   }

   // an input's value or a parameter's, as a normal text shows them
   @ParameterizedTest
   @ValueSource(strings = { "Sales for $(region)", "Sales for {parameter.region}" })
   void aParameterInsideTheLabelIsShownInTheViewer(String label) throws Exception {
      TextInputVSAssembly region = new TextInputVSAssembly(viewsheet(), "region");
      region.setDataType(XSchema.STRING);
      region.setSelectedObject("West");
      viewsheet().addAssembly(region);
      box().getVariableTable().put("region", "West");
      TextVSAssembly text = twin("Twin");
      info(text).setScalarBindingInfo(null);
      text.setTextValue(label);
      TextVSAssembly card = card("Card");
      info(card).getKpiCard().setLabel(label);
      ((TextRun) info(card).getRichTitle().getRun("label")).setValue(label);
      ParameterService service = new ParameterService(null);

      for(TextVSAssembly each : List.of(text, card)) {
         box().executeOutput(each.getAssemblyEntry());
         // left from the binding it was added with
         text.setValue(null);
         box().executeView(each.getName(), true);
         service.refreshTextParameters(viewer.getRuntimeViewsheet(), each);
      }

      assertEquals("Sales for West", info(text).getDisplayText(), "premise");
      assertTrue(info(card).getDisplayText().startsWith("Sales for West\n"),
                 info(card).getDisplayText());
      assertTrue(info(card).getSpokenTitle().startsWith("Sales for West, "));
      assertEquals("Sales for West", info(card).resolveCardTitle(false, false).getCells().get(0)
         .getLines().get(0).getRuns().get(0).getText());
   }

   @ParameterizedTest
   @CsvSource({ "=nosuch.thing, ", "=1 +, ", "$(missing), ", ", =nosuch.day", ", =1 +" })
   void aFailingTargetOrDateCostsOnlyWhatReadsIt(String target, String date) throws Exception {
      TextVSAssembly card = card("Card");
      TextVSAssemblyInfo info = info(card);
      info.getKpiCard().setTargetValue(target);
      info.getKpiCard().setDateValue(date);
      card.setScript("background = 'yellow';");
      info.setScriptEnabled(true);

      box().executeOutput(card.getAssemblyEntry());
      box().executeView("Card", true);

      assertInstanceOf(Number.class, card.getValue(), "premise");
      assertEquals("New MRR\n" + shown(card.getValue()), info.getText());
      assertEquals(java.awt.Color.YELLOW, info.getFormat().getBackground(), "the script ran");
      assertNull(info.getCardValue("target"));
   }

   @ParameterizedTest
   @ValueSource(strings = { "card", "field" })
   void anInputIsStillReadUnderTheNameOfAnObjectOfTheCard(String name) throws Exception {
      TextVSAssembly card = card("Card");
      TextVSAssemblyInfo info = info(card);
      info.getKpiCard().setTargetValue("=goal.value * 10");
      ((TextRun) info.getRichTitle().getRun("label")).setValue("='Goal ' + goal.value");
      info.setVisibleValue("=goal.value > 5 ? 'hide' : 'show'");
      card.setScript("if(goal.value == 3) { background = 'yellow'; }");
      info.setScriptEnabled(true);

      assertTrue(viewsheet().renameAssembly("goal", name));
      box().executeOutput(card.getAssemblyEntry());
      box().executeView("Card", true);

      assertEquals("Goal 3\n" + lines(card.getValue(), 30), info.getText());
      assertEquals(30d, info.getCardValue("target"));
      assertEquals("Hot", info.getRichTitle().getRun("value").getMatchName(), "the threshold");
      assertEquals(java.awt.Color.YELLOW, info.getFormat().getBackground(), "the script");
      assertTrue(info.isVisible());
      ((TextInputVSAssembly) viewsheet().getAssembly(name)).setSelectedObject(9.0);
      box().executeView("Card", true);
      assertFalse(info.isVisible());
   }

   /** What they gave stays until the next read, whose failure clears it. */
   @Test
   void aTargetThatFailsNowKeepsNoOldNumber() throws Exception {
      TextInputVSAssembly goal = (TextInputVSAssembly) viewsheet().getAssembly("goal");
      TextVSAssembly card = card("Card");
      card.setScript("background = 'yellow';");
      info(card).setScriptEnabled(true);
      KpiCard settings = info(card).getKpiCard();
      settings.setComparison(KpiCard.Comparison.PREVIOUS_PERIOD);
      settings.setThisPeriod(KpiCard.ThisPeriod.DATE);
      settings.setTargetValue("=goal.value > 5 ? nosuch.thing : 50");
      settings.setDateValue("=goal.value > 5 ? nosuch.day : '2026-01-01'");
      box().executeOutput(card.getAssemblyEntry());

      for(int i = 0; i < 2; i++) {
         box().executeView("Card", true);
         assertEquals(50d, info(card).getCardValue("target"));
         assertEquals(50, ((Number) settings.getTarget().getRValue()).intValue(), "view " + i);
         assertEquals("2026-01-01", settings.getDate().getRValue(), "view " + i);
      }

      submit("9");

      assertNull(info(card).getCardValue("target"));
      assertNull(settings.getTarget().getRValue());
      assertNull(settings.getDate().getRValue());
      assertEquals("New MRR\n" + shown(card.getValue()), info(card).getText());

      submit("3");
      assertEquals(50d, info(card).getCardValue("target"));
      assertEquals("2026-01-01", settings.getDate().getRValue());
   }

   @Test
   void aStopAndLostDataGoUpAsForAText() throws Exception {
      TextVSAssembly card = card("Card");
      TextVSAssembly text = twin("Twin");
      text.setTextValue("='x'");
      List<Exception> failures = List.of(
         new ScriptException("stopped", new InterruptedException()),
         new TableLoadException("fetch failed", new RuntimeException()));

      for(Exception failure : failures) {
         ViewsheetSandbox spy = Mockito.spy(box());
         doThrow(failure).when(spy).executeDynamicValue(
            same(((TextRun) info(card).getRichTitle().getRun("label")).getValue()), eq("Card"),
            isNull());
         doThrow(failure).when(spy).executeDynamicValue(
            argThat(value -> value != null && "='x'".equals(value.getDValue())), eq("Twin"),
            isNull());
         assertSame(failure, assertThrows(
            Exception.class, () -> spy.executeViewDynamicValues("Card", card)));
         assertSame(failure, assertThrows(
            Exception.class, () -> spy.executeViewDynamicValues("Twin", text)));
      }
   }

   /** A card that newer work reads isn't sent, and the rest of the request goes on. */
   @Test
   void aCancelledCardIsNotSent() throws Exception {
      TextVSAssembly card = card("Card");
      TextVSAssembly text = twin("Twin");
      ViewsheetSandbox box = box();
      ViewsheetSandbox spy = Mockito.spy(box);
      ReflectionTestUtils.setField(viewer.getRuntimeViewsheet(), "box", spy);

      try {
         info(card).setCardData(null);
         doThrow(new ChangeCancelledException(new CancelledException("a")))
            .when(spy).getData(eq("Card"), anyBoolean(), eq(DataMap.CARD), any());
         assertEquals(List.of("Twin"), sent(card, text));
         assertNull(info(card).getCardData());

         // the numbers it has are no missing ones
         info(card).setCardData(KpiCardData.builder().value(7).build());
         assertEquals(List.of("Card", "Twin"), sent(card, text));

         // as the refresh of a changed object does it, which reads the data itself
         info(card).setCardData(null);
         doThrow(new ChangeCancelledException(new CancelledException("a")))
            .when(spy).getData(eq("Card"), anyBoolean(), eq(DataMap.CARD), any());
         ChangedAssemblyList changed = new ChangedAssemblyList();
         changed.getDataList().add(card.getAssemblyEntry());
         changed.getDataList().add(text.getAssemblyEntry());
         CommandDispatcher dispatcher = mock(CommandDispatcher.class);
         coreLifecycleService.execute(
            viewer.getRuntimeViewsheet(), "goal", "", changed, dispatcher, true);
         assertEquals(List.of("Twin"), names(dispatcher));
      }
      finally {
         ReflectionTestUtils.setField(viewer.getRuntimeViewsheet(), "box", box);
      }
   }

   /** Any other cancel leaves no old number in the browser, as with a text. */
   @Test
   void aCardOfAUsersCancelIsSentWithoutNumbers() throws Exception {
      TextVSAssembly card = card("Card");
      ((TextRun) info(card).getRichTitle().getRun("label")).setValue("New MRR");
      ViewsheetSandbox box = box();
      box.executeView("Card", true);
      assertEquals("New MRR\n" + lines(card.getValue()), info(card).getText());
      box.resetDataMap("Card");
      ViewsheetSandbox spy = Mockito.spy(box);
      doThrow(new CancelledException("b"))
         .when(spy).getData(eq("Card"), anyBoolean(), eq(DataMap.CARD), any());
      ReflectionTestUtils.setField(viewer.getRuntimeViewsheet(), "box", spy);

      try {
         CommandDispatcher dispatcher = mock(CommandDispatcher.class);
         coreLifecycleService.addDeleteVSObject(viewer.getRuntimeViewsheet(), card, dispatcher);
         ArgumentCaptor<AddVSObjectCommand> command =
            ArgumentCaptor.forClass(AddVSObjectCommand.class);
         verify(dispatcher).sendCommand(command.capture());
         assertEquals("New MRR\n\u2014", ((VSTextModel) command.getValue().getModel()).getText());
         // the cancelled query isn't run again
         verify(spy, times(1)).getData(eq("Card"), anyBoolean(), eq(DataMap.CARD), any());
      }
      finally {
         ReflectionTestUtils.setField(viewer.getRuntimeViewsheet(), "box", box);
      }

      box.executeView("Card", false);
      assertEquals("New MRR\n" + lines(box.getData("Card")), info(card).getText());
   }

   /** A user's cancel that lasts until the request ends costs the objects beside the card nothing. */
   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void aUsersCancelOfACardEndsNoRequest(boolean viewsToo) throws Exception {
      TextVSAssembly card = card("Card");
      ((TextRun) info(card).getRichTitle().getRun("label")).setValue("New MRR");
      TextVSAssembly[] texts = { card, twin("Twin"), twin("Zwin") };
      ViewsheetSandbox box = box();
      box.executeView("Card", true);
      assertEquals("New MRR\n" + lines(card.getValue()), info(card).getText());
      box.resetDataMap("Card");
      ChangedAssemblyList changed = new ChangedAssemblyList();

      for(TextVSAssembly text : texts) {
         changed.getDataList().add(text.getAssemblyEntry());

         if(viewsToo) {
            box.resetDataMap(text.getName());
            ((java.util.Set<?>) ReflectionTestUtils.getField(box, "vset")).remove(text.getName());
            changed.getViewList().add(text.getAssemblyEntry());
         }
      }

      ViewsheetSandbox spy = Mockito.spy(box);
      doThrow(new CancelledException("b"))
         .when(spy).getData(eq("Card"), anyBoolean(), eq(DataMap.CARD), any());
      ReflectionTestUtils.setField(viewer.getRuntimeViewsheet(), "box", spy);
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);

      try {
         coreLifecycleService.execute(
            viewer.getRuntimeViewsheet(), "goal", "", changed, dispatcher, true);
      }
      finally {
         ReflectionTestUtils.setField(viewer.getRuntimeViewsheet(), "box", box);
      }

      assertEquals(List.of("Card", "Twin", "Zwin"), names(dispatcher));
      List<String> shown = Mockito.mockingDetails(dispatcher).getInvocations().stream()
         .flatMap(call -> java.util.Arrays.stream(call.getArguments()))
         .map(command -> command instanceof AddVSObjectCommand add ? add.getModel() :
            command instanceof RefreshVSObjectCommand refresh ? refresh.getInfo() : null)
         .filter(model -> model instanceof VSTextModel text &&
            "Card".equals(text.getAbsoluteName()))
         .map(model -> ((VSTextModel) model).getText()).distinct().toList();
      assertEquals(List.of("New MRR\n\u2014"), shown);

      box.executeView("Card", false);
      assertEquals("New MRR\n" + lines(box.getData("Card")), info(card).getText());
   }

   private List<String> sent(TextVSAssembly... texts) throws Exception {
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);

      for(TextVSAssembly text : texts) {
         coreLifecycleService.addDeleteVSObject(viewer.getRuntimeViewsheet(), text, dispatcher);
      }

      return names(dispatcher);
   }

   private static List<String> names(CommandDispatcher dispatcher) {
      return Mockito.mockingDetails(dispatcher).getInvocations().stream()
         .flatMap(call -> java.util.Arrays.stream(call.getArguments()))
         .filter(AddVSObjectCommand.class::isInstance)
         .map(command -> ((AddVSObjectCommand) command).getName()).distinct().toList();
   }

   /** Data read only for the model reaches the pieces that the model shows. */
   @Test
   void theModelShowsTheNewestData() throws Exception {
      TextVSAssembly card = card("Card");
      box().reset(new ChangedAssemblyList());
      assertEquals("New MRR\n" + lines(card.getValue()), info(card).getText());
      info(card).getKpiCard().setTargetValue("80");
      box().resetDataMap("Card");
      CommandDispatcher dispatcher = mock(CommandDispatcher.class);
      coreLifecycleService.addDeleteVSObject(viewer.getRuntimeViewsheet(), card, dispatcher);
      ArgumentCaptor<AddVSObjectCommand> command = ArgumentCaptor.forClass(AddVSObjectCommand.class);
      verify(dispatcher).sendCommand(command.capture());
      assertEquals("New MRR\n" + lines(card.getValue(), 80),
                   ((VSTextModel) command.getValue().getModel()).getText());
   }

   @Test
   void aFailingPieceCostsOnlyItself() throws Exception {
      TextVSAssembly card = card("Card");
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) card.getVSAssemblyInfo();
      ((TextRun) info.getRichTitle().getRun("label")).setValue("=nosuch.thing");
      WorksheetService.ASSET_EXCEPTIONS.remove();
      WorksheetService.ASSET_EXCEPTIONS.set(new java.util.ArrayList<>());
      assertEquals("Fdvt", trace.of("Card", () -> box().executeView("Card", true)));
      assertEquals(1, WorksheetService.ASSET_EXCEPTIONS.get().size());
      assertEquals("\u2014\n" + lines(card.getValue()), info.getText());

      twin("Twin");
      box().reset(new ChangedAssemblyList());
      assertNotNull(((TextVSAssembly) viewsheet().getAssembly("Twin")).getValue());
   }

   @Test
   @Timeout(60)
   void cardsThatReadEachOtherEnd() throws Exception {
      TextVSAssembly first = card("Card");
      TextVSAssembly second = card("Card2");
      ((TextRun) info(first).getRichTitle().getRun("label")).setValue(step("l", "Card2.value"));
      ((TextRun) info(second).getRichTitle().getRun("label")).setValue(step("m", "Card.value"));
      String ran = trace.of("Card", () -> box().reset(new ChangedAssemblyList()));
      assertEquals(1, ran.chars().filter(c -> c == 'l').count(), ran);
      assertEquals(1, ran.chars().filter(c -> c == 'm').count(), ran);
   }

   private String counts(String name) throws Exception {
      StringBuilder counts = new StringBuilder();
      count(counts, "view", name, () -> box().executeView(name, true));
      count(counts, "view again", name, () -> box().executeView(name, false));
      count(counts, "export values", name, () -> box().executeViewDynamicValues(
         name, viewsheet().getAssembly(name)));
      count(counts, "reset", name, () -> box().reset(new ChangedAssemblyList()));
      // what the request does last for the object
      count(counts, "model", name, () -> box().getData(name));
      return counts.toString();
   }

   private void count(StringBuilder counts, String request, String name,
                      RichTitleRequestTrace.Request run)
      throws Exception
   {
      counts.append(request).append(": ").append(trace.of(name, run)).append('\n');
   }

   private TextVSAssembly card(String name) {
      TextVSAssembly text = twin(name);
      TextVSAssemblyInfo info = info(text);
      KpiCard card = new KpiCard();
      card.setLabel(step("l", "'New MRR'"));
      card.setTargetValue(step("d", "50"));
      RichTitle title = KpiCardLayouts.build(card);
      TextRun value = (TextRun) title.getRun("value");
      value.setValue(step("v", "card.value"));
      ExpressionValue threshold = new ExpressionValue();
      threshold.setType(ExpressionValue.JAVASCRIPT);
      threshold.setExpression(step("t", "goal.value").substring(1));
      RunHighlight hot =
         RichTitleRuleFixtures.rule("Hot", XSchema.DOUBLE, XCondition.GREATER_THAN, threshold);
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight("Hot", hot);
      value.setHighlightGroup(group);
      info.setKpiCard(card);
      info.setRichTitle(title);
      return text;
   }

   // the value and its target
   private static String lines(Object value) {
      return lines(value, 50);
   }

   private static String lines(Object value, int target) {
      return shown(value) + (value instanceof Number number ? "\n" + new DecimalFormat("#,##0%")
         .format(number.doubleValue() / target) + " of target " + target : "");
   }

   private static String shown(Object value) {
      return value == null || "".equals(value) ? "\u2014" : XUtil.format(null, value);
   }

   private void export() throws Exception {
      KpiCardExportFixture.export(box());
   }

   private void submit(String value) throws Exception {
      submit("goal", value);
   }

   private void submit(String input, String value) throws Exception {
      new VSInputService(
         objectService, coreLifecycleService, viewsheetService,
         mock(VSObjectPropertyService.class), mock(VSDialogService.class),
         mock(VSTrapService.class), mock(DataRefModelFactoryService.class),
         mock(VSAssemblyInfoHandler.class), mock(VSColumnHandler.class),
         mock(QueryManagerService.class))
         .singleApplySelection(viewer.getRuntimeId(), input, value, null,
                               mock(CommandDispatcher.class), "http://localhost:8080/sree/");
   }

   private TextVSAssembly twin(String name) {
      Viewsheet vs = viewsheet();
      ChartVSAssembly chart = (ChartVSAssembly) vs.getAssembly("Chart1");
      TextVSAssembly text = new TextVSAssembly(vs, name);
      TextVSAssemblyInfo info = info(text);
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.initDefaultFormat();
      ScalarBindingInfo binding = new ScalarBindingInfo();
      binding.setType(SourceInfo.ASSET);
      binding.setTableName(chart.getTableName());
      binding.setColumnValue(chart.getVSChartInfo().getYField(0).getName());
      binding.setAggregateValue("Sum");
      info.setScalarBindingInfo(binding);
      vs.addAssembly(text);
      return text;
   }

   private static TextVSAssemblyInfo info(TextVSAssembly text) {
      return (TextVSAssemblyInfo) text.getVSAssemblyInfo();
   }

   private Viewsheet viewsheet() {
      return viewer.getRuntimeViewsheet().getViewsheet();
   }

   private ViewsheetSandbox box() {
      return viewer.getRuntimeViewsheet().getViewsheetSandbox().orElseThrow();
   }

   @RegisterExtension
   RuntimeViewsheetExtension viewer = new RuntimeViewsheetExtension(open());

   private static OpenViewsheetEvent open() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId("1^128^__NULL__^TEST_GraphRender");
      event.setViewer(true);
      return event;
   }

   private RichTitleRequestTrace trace;

   @Autowired
   private ViewsheetService viewsheetService;
   @Autowired
   private CoreLifecycleService coreLifecycleService;
   @Autowired
   private VSObjectService objectService;
}
