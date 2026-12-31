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
package inetsoft.report.script.viewsheet;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.WorksheetService;
import inetsoft.test.*;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.TableAssembly;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Dimension;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static inetsoft.report.script.viewsheet.TitleRunScriptFixture.xml;
import static org.junit.jupiter.api.Assertions.*;

/**
 * What a script reads and writes on a text that is a KPI card, and that a normal text has none of
 * it.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class KpiCardScriptTest {
   @BeforeEach
   void setUp() {
      WorksheetService.ASSET_EXCEPTIONS.remove();

      for(Class<?> type : LOGGERS) {
         ((Logger) LoggerFactory.getLogger(type)).addAppender(appender);
      }

      appender.start();
   }

   @AfterEach
   void tearDown() {
      WorksheetService.ASSET_EXCEPTIONS.remove();

      for(Class<?> type : LOGGERS) {
         ((Logger) LoggerFactory.getLogger(type)).detachAppender(appender);
      }
   }

   // the list is recorded without cards in the product
   @ParameterizedTest
   @NullSource
   @EnumSource(value = VizMark.class, names = { "MODERN_LIGHT", "MODERN_DARK" })
   void aNormalTextHasTheMembersItAlwaysHad(VizMark mark) throws Exception {
      TextVSAssembly text = text(mark);
      text.getVSAssemblyInfo().setVizMark(mark);
      List<String> expected;

      try(InputStream in = getClass().getResourceAsStream("normal-text-members.txt")) {
         expected = new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
      }

      TextVSAScriptable script = scriptable();
      List<String> members = new ArrayList<>();

      for(Object key : new TreeSet<>(Arrays.asList(script.getMemberKeys()))) {
         members.add(key + "|" + script.getSuffix(key));
      }

      assertEquals(expected, members);
      assertEquals("undefined,undefined,undefined,undefined,undefined", types());
   }

   @Test
   void turningTheTextAddsAndTakesTheMembersInTheSameSession() throws Exception {
      TextVSAssembly text = text(VizMark.MODERN_LIGHT);
      TextVSAScriptable script = scriptable();
      Set<Object> before = Set.of(script.getMemberKeys());
      assertEquals("undefined,undefined,undefined,undefined,undefined", types());

      turn(text, card());
      assertSame(script, scriptable(), "premise: the scriptable outlives the change");
      assertEquals("object,object,function,function,string", types());
      Set<Object> added = new HashSet<>(Arrays.asList(script.getMemberKeys()));
      assertTrue(added.containsAll(before));
      added.removeAll(before);
      assertEquals(Set.of("card", "field", "titleRun", "titleCell", "titleAltText"), added);
      assertEquals("()", script.getSuffix("titleRun"));
      assertEquals("()", script.getSuffix("titleCell"));
      assertEquals("", script.getSuffix("card"));

      info().setKpiCard(null);
      info().setRichTitle(null);
      assertEquals("undefined,undefined,undefined,undefined,undefined", types());
      assertEquals(before, Set.of(script.getMemberKeys()));
   }

   @Test
   void aScriptOfANormalTextMayUseTheNames() throws Exception {
      TextVSAssembly text = text(VizMark.MODERN_LIGHT);

      run("card = 5; titleAltText = 'z'; text = card + titleAltText;");

      assertEquals("5z", text.getText());
      assertNull(info().getRichTitle());
   }

   @Test
   void theCardObjectReadsEveryValue() throws Exception {
      turn(text(VizMark.MODERN_LIGHT), card());
      chart.cardData(TEXT, data());

      assertEquals("41200,38800,2400,0.062,50000,-8800,0.824,Sep 2024,vs Aug,of target",
                   eval(VALUES + ".map(function(n) { return card[n]; }).join(',')"));
      assertEquals(41201.0, eval("card.value + 1"), "a number stays one");
      assertEquals(41200.0, eval("Text1.card.value"));
      assertEquals(41200.0, eval("this.card.value"));

      chart.cardData(TEXT, KpiCardData.EMPTY);
      assertEquals(true, eval(VALUES + ".every(function(n) { return card[n] === null; })"));
      assertEquals(KpiCardNames.VALUES,
                   Arrays.asList(((KpiCardScriptable) scriptable().getMember("card"))
                                    .getMemberKeys()));
      assertEquals("undefined", eval("typeof card.noSuchValue"));
   }

   @Test
   void withoutAComparisonTheCardReadsItsBoundValueAndTarget() throws Exception {
      TextVSAssembly text = text(VizMark.MODERN_LIGHT);
      bind(text);
      KpiCard card = card();
      card.setTargetValue("250");
      turn(text, card);

      chart.box().reset(
         null, chart.vs().getAssemblies(), new ChangedAssemblyList(), true, true, null);
      Object value = text.getValue();
      assertInstanceOf(Number.class, value, "premise: the query ran");
      assertTrue(((Number) value).doubleValue() > 0);
      assertEquals(((Number) value).doubleValue(), eval("card.value"));
      assertEquals(((Number) value).doubleValue(), eval("value"));
      assertEquals(250.0, eval("card.target"));
      assertEquals(true, eval("card.previous === null && card.change === null"));
   }

   @Test
   void nothingReplacesAValueOrAnObject() throws Exception {
      turn(text(VizMark.MODERN_LIGHT), card());
      chart.cardData(TEXT, data());
      String xml = xml(text());

      run("card.value = 1; field['Total'] = 2; card = 3; field = 4; titleRun = 5; titleCell = 6;");

      assertEquals(41200.0, eval("card.value"));
      assertEquals(7.0, eval("field['Total']"));
      assertEquals("object,object,function,function,string", types());
      assertEquals(withoutScript(xml), withoutScript(xml(text())));
      assertEquals(List.of(), warnings());
   }

   @Test
   void aFieldReadsTheRowAndAnUnknownOneIsNullWithOneWarning() throws Exception {
      turn(text(VizMark.MODERN_LIGHT), card());
      assertEquals(true, eval("field['Total'] === null"), "before the first run");
      chart.cardData(TEXT, KpiCardData.EMPTY);
      assertEquals(true, eval("field['Total'] === null"), "after a failed query");
      assertEquals(List.of(), warnings(), "no row, so no column is unknown");

      chart.cardData(TEXT, data());
      assertEquals(8.0, eval("field['Total'] + 1"));
      assertEquals("East", eval("field[\"it's\"]"));
      assertEquals(true, eval("field['Empty'] === null"));
      assertEquals(List.of(), warnings());

      for(int i = 0; i < 3; i++) {
         assertEquals(true, eval("field['Nowhere'] === null"));
      }

      assertEquals(List.of("Text1 has no column named Nowhere"), warnings());
   }

   @Test
   void theTitleFunctionsWorkAsOnAChart() throws Exception {
      turn(text(VizMark.MODERN_LIGHT), card());
      chart.cardData(TEXT, data());
      run("");
      String xml = xml(text());

      run("titleRun('label').value = 'Sales'; titleRun('label').color = '#112233';" +
             "titleRun('value').value = 7; titleCell(0, 0).background = 'good';" +
             "titleAltText = 'spoken';");

      RichTitle title = info().getRuntimeRichTitle();
      assertEquals("Sales", value("label"));
      assertEquals(RunColor.fixed(new Color(0x112233)), title.getRun("label").getForeground());
      assertEquals(7.0, ((Number) value("value")).doubleValue());
      assertNotNull(title.getCell(0, 0).getBox());
      assertEquals("spoken", info().getSpokenTitle());
      assertEquals("spoken", eval("titleAltText"));

      run("titleAltText = 'spoken'; titleAltText = null;");
      assertNotEquals("spoken", info().getSpokenTitle());
      assertNull(info().getRuntimeRichTitle().getCell(0, 0).getBox(), "a run starts afresh");

      run("");
      assertEquals(withoutScript(xml), withoutScript(xml(text())));
   }

   @Test
   void anUnknownPieceIsNullAsOnAChart() throws Exception {
      turn(text(VizMark.MODERN_LIGHT), card());
      assertEquals(true, eval("titleRun('nowhere') === null && titleCell(9, 9) === null"));
      assertEquals(2, warnings().size(), warnings().toString());
   }

   @Test
   void theTextIsTheFlattenedCard() throws Exception {
      turnBound("$41,200.00");
      assertEquals("New MRR\n$41,200.00", eval("text"));
      assertEquals("New MRR\n$41,200.00", eval("Text1.text"));

      info().setVizMark(null);
      assertEquals("New MRR\n$41,200.00", eval("text"), "without the mark");
   }

   @ParameterizedTest
   @CsvSource(delimiter = '|', quoteCharacter = '~', value = {
      "text = 'x'                                       | x",
      "this.text = 'x'                                  | x",
      "text = 5                                         | 5",
      "text = '<b>'                                     | <b>",
      "text = '1234'                                    | 1234",
      "text = '0.5%'                                    | 0.5%",
      "text = 'x'; text = null                          | $41,200.00",
      "text = '1'; text = null; titleRun('value').value = 5 | $5.00",
      "text = 'a'; titleRun('value').value = 'b'        | b",
      "titleRun('value').value = 'b'; text = 'a'        | a",
      "if(card.value > 1) text = 'high'                 | high",
      "if(card.value < 1) text = 'low'                  | $41,200.00",
      "text = 'x'; if(text == 'New MRR\\nx') text = 'read' | read",
   })
   void aWriteReplacesTheTextOfTheValue(String script, String expected) throws Exception {
      turnBound("$41,200.00");
      String xml = xml(text());

      run(script);

      assertEquals("New MRR\n" + expected, text().getText());
      assertEquals("New MRR\n" + expected, eval("text"));
      assertEquals(withoutScript(xml), withoutScript(xml(text())), "nothing is stored");
      assertEquals(24, info().getRuntimeRichTitle().getRun("value").getFont().getSize());

      run("");
      assertEquals("New MRR\n$41,200.00", text().getText(), "a run without the write");
   }

   @Test
   void theTextReadsADifferenceAsItIsShown() throws Exception {
      turnBound("$41,200.00");
      KpiCard card = card();
      card.setComparison(KpiCard.Comparison.PREVIOUS_PERIOD);
      card.setChangeDisplay(KpiCard.ChangeDisplay.DIFFERENCE);
      turn(text(), card);
      run("");
      assertTrue(text().getText().contains("+$2,400.00"), text().getText());
      assertEquals(text().getText(), eval("text"));
   }

   @ParameterizedTest
   @ValueSource(strings = { "field", "card" })
   void anObjectOfTheCardWrittenAsATextIsWarnedOf(String name) throws Exception {
      turnBound("$41,200.00");
      run("var " + name + " = 5; text = " + name + ";");
      assertEquals(1, warnings().size(), warnings().toString());
      assertTrue(warnings().get(0).contains("object " + name + " "), warnings().toString());

      run("text = 'x'");
      assertEquals(1, warnings().size(), "a text is fine");
   }

   @ParameterizedTest
   @CsvSource(delimiter = '|', value = {
      "text = 'a\\nb'       | a b",
      "text = text + '!'   | New MRR $41,200.00!" })
   void aWrittenTextIsOnOneLine(String script, String expected) throws Exception {
      turnBound("$41,200.00");
      run(script);
      assertEquals("New MRR\n" + expected, text().getText());
      assertEquals(expected, inetsoft.uql.viewsheet.internal.richtitle.RichTitleText.runText(
         (TextRun) info().getRuntimeRichTitle().getRun("value"), null));
   }

   // the property is registered once, with the text or with the card
   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void theTextFollowsTheModeWhileItsScriptObjectLives(boolean cardFirst) throws Exception {
      text(VizMark.MODERN_LIGHT);
      TextVSAScriptable script = scriptable();

      if(!cardFirst) {
         text().setTextValue("plain");
         run("text = text + '!'");
         assertEquals("plain!", text().getText());
         assertEquals("plain!", eval("text"));
      }

      for(int i = 0; i < 2; i++) {
         turn(text(), card());
         info().setCardData(data());
         run("text = 'x'");
         assertEquals("New MRR\nx", text().getText());
         assertEquals("New MRR\nx", eval("text"));

         info().setKpiCard(null);
         info().setRichTitle(null);
         run("text = 'back'");
         assertEquals("back", text().getText());
         assertEquals("back", eval("text"));
      }

      assertSame(script, scriptable(), "premise: the script object lives on");
   }

   @Test
   void anEmptyTextLeavesTheLabel() throws Exception {
      turnBound("$41,200.00");
      run("text = ''");
      assertEquals("New MRR", text().getText());
   }

   @Test
   void anotherObjectAndOnLoadWriteTheValueToo() throws Exception {
      turnBound("$41,200.00");
      eval("Text1.text = 'other'");
      assertEquals("New MRR\nother", text().getText());
      chart.box().executeView(TEXT, true);

      chart.vs().getViewsheetInfo().setOnLoad("Text1.text = 'loaded';");
      chart.vs().getViewsheetInfo().setScriptEnabled(true);
      chart.box().reset(
         null, chart.vs().getAssemblies(), new ChangedAssemblyList(), true, true, null);
      assertEquals("New MRR\nloaded", text().getText());
   }

   @Test
   void aWriteToADeletedValueChangesNothing() throws Exception {
      turnBound("$41,200.00");
      KpiCardLayouts.removePiece(info().getRichTitle(), KpiCardNames.VALUE_RUN);

      run("text = 'x'");

      assertEquals("New MRR", text().getText());
      assertTrue(warnings().size() <= 1, warnings().toString());
   }

   @Test
   void aCardWithoutTheMarkShowsTheWrittenValue() throws Exception {
      turnBound("$41,200.00");
      info().setVizMark(null);
      run("text = 'x'");
      assertEquals("New MRR\nx", text().getText());
   }

   @Test
   void theFormatIsWrittenAsOnAText() throws Exception {
      turn(text(VizMark.MODERN_LIGHT), card());
      run("background = 'yellow'; foreground = 'red'; visible = false;");
      VSCompositeFormat format = info().getFormat();
      assertEquals(Color.YELLOW, format.getBackground());
      assertEquals(Color.RED, format.getForeground());
      assertFalse(info().isVisible());
   }

   // a bound card that shows 41200 with the author's format
   private void turnBound(String expected) throws Exception {
      TextVSAssembly text = text(VizMark.MODERN_LIGHT);
      VSFormat format = info().getFormat().getUserDefinedFormat();
      format.setFormatValue("DecimalFormat");
      format.setFormatExtentValue("$#,##0.00");
      turn(text, card());
      chart.cardData(TEXT, data());
      run("");
      assertEquals("New MRR\n" + expected, text.getText(), "premise");
   }

   private static KpiCard card() {
      KpiCard card = new KpiCard();
      card.setLabel("New MRR");
      return card;
   }

   private static KpiCardData data() {
      Map<String, Object> fields = new LinkedHashMap<>();
      fields.put("Total", 7);
      fields.put("it's", "East");
      fields.put("Empty", null);
      return KpiCardData.builder().value(41200d).previous(38800d).change(2400d)
         .percentChange(0.062).target(50000d).targetChange(-8800d).targetPercent(0.824)
         .period("Sep 2024").compareLabel("vs Aug").targetLabel("of target").fields(fields)
         .build();
   }

   private TextVSAssembly text(VizMark mark) {
      TextVSAssembly text = new TextVSAssembly(chart.vs(), TEXT);
      text.getVSAssemblyInfo().setVizMark(mark);
      text.initDefaultFormat();
      text.setPixelSize(new Dimension(220, 100));
      chart.vs().addAssembly(text);
      return text;
   }

   private void bind(TextVSAssembly text) {
      String table = chart.chart().getTableName();
      ColumnSelection columns = ((TableAssembly) chart.vs().getBaseWorksheet().getAssembly(table))
         .getColumnSelection(true);
      ScalarBindingInfo binding = new ScalarBindingInfo();
      binding.setTableName(table);
      binding.setColumnValue(columns.getAttribute(0).getName());
      binding.setAggregateValue("Count");
      text.setScalarBindingInfo(binding);
   }

   private static void turn(TextVSAssembly text, KpiCard card) {
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) text.getVSAssemblyInfo();
      info.setKpiCard(card);
      info.setRichTitle(KpiCardLayouts.build(card));
   }

   private void run(String script) throws Exception {
      info().setScript(script);
      info().setScriptEnabled(true);
      chart.view(TEXT);
   }

   private Object eval(String expression) throws Exception {
      return chart.box().getScope().execute(expression, TEXT);
   }

   private Object types() throws Exception {
      return eval("[typeof Text1.card, typeof Text1.field, typeof Text1.titleRun, " +
                     "typeof Text1.titleCell, typeof Text1.titleAltText].join(',')");
   }

   private TextVSAScriptable scriptable() {
      return (TextVSAScriptable) chart.box().getScope().getVSAScriptable(TEXT);
   }

   private TextVSAssembly text() {
      return (TextVSAssembly) chart.vs().getAssembly(TEXT);
   }

   private TextVSAssemblyInfo info() {
      return (TextVSAssemblyInfo) text().getVSAssemblyInfo();
   }

   private Object value(String id) {
      return ((TextRun) info().getRuntimeRichTitle().getRun(id)).getValue().getRuntimeValue(true);
   }

   private List<String> warnings() {
      return appender.list.stream().filter(event -> event.getLevel() == Level.WARN)
         .map(ILoggingEvent::getFormattedMessage).toList();
   }

   private static String withoutScript(String xml) {
      return xml.replaceAll("(?s)<script>.*?</script>", "")
         .replaceAll("scriptEnabled=\"\\w+\"", "");
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(composer);
   private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
   private static final Class<?>[] LOGGERS = {
      TableDataVSAScriptable.class,
      RichTitleHost.class, KpiCardScriptable.class, KpiCardFieldScriptable.class,
      VSAScriptable.class };
   private static final String TEXT = "Text1";
   private static final String VALUES =
      "['value', 'previous', 'change', 'percentChange', 'target', 'targetChange', " +
      "'targetPercent', 'period', 'compareLabel', 'targetLabel']";
}
