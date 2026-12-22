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
package inetsoft.report.script.viewsheet;

import ch.qos.logback.classic.*;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import inetsoft.report.StyleFont;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.composition.graph.ChartSeriesTable;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Font;
import java.awt.Insets;
import java.security.Principal;
import java.util.*;

import static inetsoft.report.script.viewsheet.TitleRunScriptFixture.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Chart scripts that read and write the runs, the cells and the spoken sentence of a rich title,
 * from the script engine to the title that is drawn.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class ChartTitleRunScriptTest {
   @BeforeEach
   void setUp() {
      principal = ThreadContext.getContextPrincipal();
      getterKey = Catalog.class.getName() + ".catalogGetter";
      previousGetter = ConfigurationContext.getContext().get(getterKey);
      Catalog.CatalogGetter before = Catalog.getCatalogGetter();
      Catalog.setCatalogGetter((user, type) -> Catalog.REPORT.equals(type) ?
         Catalog.getResCatalog(BUNDLE, Locale.ENGLISH) : before.getCatalog(user, type));
      logger = (Logger) LoggerFactory.getLogger(RichTitleHost.class);
      appender.start();
      logger.addAppender(appender);
      chart.use(all());
   }

   @AfterEach
   void tearDown() {
      logger.detachAppender(appender);
      WorksheetService.ASSET_EXCEPTIONS.remove();

      if(previousGetter == null) {
         ConfigurationContext.getContext().remove(getterKey);
      }
      else {
         ConfigurationContext.getContext().put(getterKey, previousGetter);
      }

      ThreadContext.setContextPrincipal(principal);
   }

   @Test
   void everyWayToNameTheChartReachesTheRun() throws Exception {
      chart.view();
      assertEquals("$4,820,000", chart.text("r1"), "premise");

      for(String owner : new String[] { "", "this.", "Chart1." }) {
         chart.run(owner + "titleRun('amount').value = 7;");
         assertEquals("$7", chart.text("r1"), owner);
         chart.run("");
         assertEquals("$4,820,000", chart.text("r1"), "premise: back to the design");
      }
   }

   @ParameterizedTest
   @CsvSource(delimiter = '|', quoteCharacter = '~', value = {
      "titleRun('amount').value            | 12          | 12",
      "titleRun('title').value             | 'Sales'     | Sales",
      "titleRun('title').value             | '=1+2'      | =1+2",
      "titleRun('title').value             | false       | false",
      "titleRun('title').value             | [3, 4]      | 3",
      "titleRun('badge1').driver           | -0.2        | -0.2",
      "titleRun('badge1').driver           | '0.5'       | 0.5",
      "titleRun('symbol1').driver          | -1          | -1",
      "titleRun('amount').driver           | 3           | 3",
      "titleRun('amount').visible          | false       | false",
      "titleRun('amount').visible          | 0           | false",
      "titleRun('amount').visible          | 'false'     | false",
      "titleRun('legend1').visible         | false       | false",
      "titleRun('amount').color            | '#1A7F37'   | #1a7f37",
      "titleRun('amount').color            | 'Good'      | good",
      "titleRun('amount').color            | 'tone:bad'  | bad",
      "titleRun('amount').color            | 'series:USA East' | series:USA East",
      "titleRun('symbol1').color           | 'muted'     | muted",
      "titleRun('badge1').color            | 'warning'   | warning",
      "titleRun('legend1').color           | 'neutral'   | neutral",
      "titleRun('amount').format           | ['DecimalFormat', '0.00'] | DecimalFormat,0.00",
      "titleRun('amount').format           | '0.0'       | DecimalFormat,0.0",
      "titleRun('badge1').format           | 'PercentFormat' | PercentFormat,",
      "titleRun('amount').nullText         | '-'         | -",
      "titleRun('amount').nullText         | 5           | 5",
      "titleRun('symbol1').shape           | 'DOWN'      | down",
      "titleRun('info1').shape             | 'dot'       | dot",
      "titleRun('info1').tooltip           | 'More'      | More",
      "titleRun('info1').tooltip           | 7           | 7",
      "titleRun('badge1').polarity         | 'HigherWorse' | higherWorse",
      "titleRun('badge1').showStateWord    | true        | true",
      "titleRun('progress1').value         | 31          | 31",
      "titleRun('progress1').value         | '31'        | 31",
      "titleRun('progress1').value         | [31, 4]     | 31",
      "titleRun('progress1').target        | 50          | 50",
      "titleRun('progress1').target        | 0           | 0",
      "titleRun('progress1').driver        | 3           | 3",
      "titleRun('progress1').visible       | false       | false",
      "titleRun('progress1').color         | 'good'      | good",
      "titleRun('progress1').track         | '#1A7F37'   | #1a7f37",
      "titleRun('progress1').track         | 'Warning'   | warning",
      "titleRun('progress1').nullText      | 'none'      | none",
      "titleCell(0, 0).visible             | false       | false",
      "titleCell(0, 0).background          | 'good'      | good",
      "titleCell(1, 2).background          | '#ffffff'   | #ffffff",
      "titleCell(1, 2).foreground          | 'bad'       | bad",
      "titleCell(1, 2).maxLines            | 2           | 2",
      "titleAltText                        | 'Up'        | Up",
      "titleAltText                        | 5           | 5",
   })
   void aWriteIsReadBackAndNullOrNoScriptGoesBack(String member, String value, String expected)
      throws Exception
   {
      chart.view();
      Object design = read(member);
      String xml = xml(chart.chart());
      Object content = chart.content();
      assertNotEquals(expected, design, "premise: the design differs");

      chart.run(member + " = " + value + ";");
      assertEquals(expected, read(member));
      assertTrue(warnings().isEmpty(), warnings().toString());
      assertSameXml(xml, xml(chart.chart()));

      chart.run("");
      assertEquals(design, read(member), "nothing is left without the script");
      assertEquals(content, chart.content());

      String prop = member.substring(member.lastIndexOf('.') + 1);
      boolean missing = List.of("value", "driver", "target", "tooltip").contains(prop);

      for(String none : new String[] { "null", "undefined" }) {
         chart.run(member + " = " + value + "; " + member + " = " + none + ";");
         assertEquals(missing ? "null" : design, read(member), none);
      }

      assertTrue(warnings().isEmpty(), warnings().toString());
   }

   // a number as a script shows it, an array joined, a font as its text
   private String read(String member) throws Exception {
      return String.valueOf(chart.eval("var v = " + member +
         "; v == null ? 'null' : Array.isArray(v) || v.length > 0 && typeof v != 'string' ? " +
         "Array.from(v).map(function(x) { return x == null ? '' : '' + x; }).join(',') : '' + v"));
   }

   @ParameterizedTest
   @CsvSource(delimiter = '|', quoteCharacter = '~', value = {
      "titleRun('amount').value | {}", "titleRun('amount').value | function() {}",
      "titleRun('badge1').driver | {a: 1}", "titleRun('amount').visible | 'no'",
      "titleRun('amount').visible | 2", "titleRun('amount').color | '#12'",
      "titleRun('amount').color | 'greenish'", "titleRun('amount').color | 5",
      "titleRun('amount').color | 'series:'", "titleRun('badge1').color | 'series:USA East'",
      "titleRun('legend1').color | 'series:USA East'", "titleRun('amount').font | 14",
      "titleRun('amount').font | 'Roboto'", "titleRun('amount').format | 'hello'",
      "titleRun('amount').format | ['DateFormat', 'jjj']", "titleRun('amount').nullText | true",
      "titleRun('symbol1').shape | 'star'", "titleRun('info1').tooltip | {}",
      "titleRun('badge1').polarity | 'up'", "titleRun('badge1').showStateWord | 'yes'",
      "titleRun('progress1').value | {}", "titleRun('progress1').target | function() {}",
      "titleRun('progress1').track | 'red'", "titleRun('progress1').track | 'series:USA East'",
      "titleRun('progress1').color | 'series:USA East'", "titleRun('progress1').nullText | true",
      "titleRun('progress1').font | 'Roboto-BOLD-14'", "titleRun('progress1').format | '0.0'",
      "titleRun('progress1').width | 200", "titleRun('progress1').barHeight | 4",
      "titleRun('amount').target | 5", "titleRun('legend1').track | 'good'",
      "titleCell(0, 0).visible | 'no'", "titleCell(0, 0).background | 'red'",
      "titleCell(0, 0).background | 'series:USA East'", "titleCell(1, 2).foreground | 3",
      "titleCell(1, 2).maxLines | 3", "titleCell(1, 2).maxLines | 1.5", "titleAltText | {}",
      "titleRun('amount').colour | 'bad'", "titleRun('symbol1').format | '0.00'",
      "titleRun('legend1').value | 5", "titleRun('amount').name | 'x'",
      "titleRun('amount').id | 'x'", "titleCell(0, 0).runs | []",
   })
   void aBadWriteIsIgnoredWithOneWarningAndTheScriptGoesOn(String member, String value)
      throws Exception
   {
      chart.view();
      String before = read(member);
      Object content = chart.content();
      chart.run("for(var i = 0; i < 3; i++) { " + member + " = " + value + "; }");
      assertEquals(before, read(member));
      assertEquals(content, chart.content(), "nothing changes, no box appears");
      assertEquals(1, warnings().size(), warnings().toString());
      assertTrue(warnings().get(0).startsWith(CHART + " "), warnings().get(0));

      chart.run("titleRun('title').value = 'first'; " + member + " = " + value + "; " +
                   "titleRun('label').value = 'last';");
      assertEquals("first", chart.text("title"));
      assertEquals("last", chart.text("r4"));
      assertNull(Tool.getUserMessage(), "the viewer sees no message");
   }

   @Test
   void aValueIsDrawnFormatted() throws Exception {
      chart.run("titleRun('amount').value = 12; titleRun('title').value = 5;" +
                   "titleRun('label').value = new Date(2024, 0, 2); " +
                   "titleRun('label').format = 'yyyy-MM-dd';");
      assertEquals("$12", chart.text("r1"));
      assertEquals("5", chart.text("title"));
      assertEquals("2024-01-02", chart.text("r4"));

      chart.run("titleRun('amount').format = '0.00'; titleRun('amount').value *= 2;");
      assertEquals("9640000.00", chart.text("r1"));
   }

   @Test
   void aValueIsANumberInTheScript() throws Exception {
      chart.view();
      assertEquals(4820001.0, chart.eval("titleRun('amount').value + 1"));
      assertEquals(true, chart.eval("titleRun('badge1').driver > 0.1"));
      assertEquals(true, chart.eval("titleRun('amount').driver === null"), "it has no driver");
      assertEquals(true, chart.eval("titleRun('amount').visible === true"));
   }

   @Test
   void aMissingValueShowsTheNoDataText() throws Exception {
      for(String none : new String[] { "null", "undefined", "NaN", "1 / 0", "[]" }) {
         chart.run("titleRun('amount').value = " + none + ";");
         assertEquals("n/a", chart.text("r1"), none);
      }

      chart.run("titleRun('amount').value = null; titleRun('amount').nullText = '-';");
      assertEquals("-", chart.text("r1"));
   }

   @Test
   void aScriptsTextIsNeverEvaluated() throws Exception {
      for(String text : new String[] { "=1+2", "$(region)", "<b>x</b>",
                                       "=Chart1.titleAltText=\\'hacked\\'" })
      {
         chart.run("titleRun('title').value = '" + text + "'; titleRun('info1').tooltip = '" +
                      text + "'; titleRun('badge1').driver = '" + text + "';");
         chart.box().updateAssembly(CHART);
         String plain = text.replace("\\'", "'");
         assertEquals(plain, chart.text("title"));
         assertEquals(plain, chart.content().get("r5").getTooltip());
         assertEquals(plain, chart.eval("titleRun('badge1').driver"));
      }

      assertNotEquals("hacked", chart.info().getSpokenTitle());
   }

   @Test
   void aScriptsTextIsNotTranslated() throws Exception {
      chart.vs().getViewsheetInfo().setLocalID(CHART + "^_^Title", "rtTitle");
      chart.view();
      assertEquals("Umsatz", chart.text("title"), "premise: the design text is translated");

      chart.run("titleRun('title').value = 'Revenue';");
      assertEquals("Revenue", chart.text("title"));
   }

   @Test
   void aDriverTurnsTheArrowAndTheRules() throws Exception {
      chart.view();
      assertEquals(SymbolShape.UP, chart.content().get("r2").getShape(), "premise");
      assertEquals(Tone.GOOD.ink(false), chart.content().get("r3").getColor(), "premise");

      chart.run("titleRun('symbol1').driver = -1; titleRun('badge1').driver = -0.2;" +
                   "titleRun('badge1').showStateWord = true;");
      assertEquals(SymbolShape.DOWN, chart.content().get("r2").getShape());
      RunContent badge = chart.content().get("r3");
      assertEquals(SymbolShape.DOWN, badge.getShape());
      assertEquals(Tone.BAD.ink(false), badge.getColor());
      assertEquals(Tone.BAD.fill(false), badge.getFill());
      assertTrue(badge.getText().contains(Catalog.getCatalog().getString("Worse")),
                 badge.getText());

      chart.run("titleRun('badge1').driver = null;");
      assertEquals(SymbolShape.FLAT, chart.content().get("r3").getShape());
      assertNull(chart.info().getRichTitle().getRun("r3").getMatchName(), "no rule matches");
   }

   @Test
   void aHiddenRunIsNotDrawnAndHideWhenMissingStays() throws Exception {
      chart.run("titleRun('amount').visible = false; titleRun('legend1').visible = false;");
      assertFalse(chart.content().containsKey("r1"));
      assertFalse(chart.content().containsKey("r6"));
      assertFalse(chart.info().getTitle().contains("4,820,000"), chart.info().getTitle());

      chart.run("titleRun('delta').visible = true;");
      assertFalse(chart.content().containsKey("r7"), "it still has no driver value");
      chart.run("titleRun('delta').driver = 3; titleRun('delta').visible = true;");
      assertEquals("vs Q2", chart.text("r7"));
      chart.run("titleRun('delta').driver = 3; titleRun('delta').visible = false;");
      assertFalse(chart.content().containsKey("r7"));
   }

   @Test
   void hidingEveryRunLeavesTheEmptyTitle() throws Exception {
      chart.view();
      int height = chart.info().getTitleHeight();
      chart.run("['title', 'amount', 'symbol1', 'badge1', 'label', 'info1', 'legend1', " +
                   "'progress1']" +
                   ".forEach(function(n) { titleRun(n).visible = false; });");
      assertTrue(chart.content().isEmpty());
      assertTrue(chart.info().resolveRichTitle(1000, false).getCells().isEmpty());
      assertTrue(chart.info().getTitleHeight() < height, "the lane shrinks");
      assertNull(chart.info().getTitle());
      assertNull(chart.eval("titleAltText"));
   }

   @ParameterizedTest
   @ValueSource(strings = { "good", "bad", "warning", "muted", "neutral" })
   void aToneHasALightAndADarkColour(String name) throws Exception {
      Tone tone = Tone.of(name);
      chart.run("titleRun('amount').color = '" + name + "'; titleCell(1, 2).background = '" +
                   name + "'; titleRun('badge1').driver = 0; titleRun('badge1').color = '" + name +
                   "';");

      for(boolean dark : new boolean[] { false, true }) {
         Map<String, RunContent> content = chart.content(dark);
         assertEquals(tone.ink(dark), content.get("r1").getColor());
         assertEquals(tone.ink(dark), content.get("r3").getColor(), "a badge's ink");
         assertEquals(tone.fill(dark), content.get("r3").getFill(), "and its fill");
         assertEquals(tone.fill(dark), cell(1, 2, dark).getBackgroundColor());
      }
   }

   @Test
   void aHexOnABadgeKeepsItsFill() throws Exception {
      chart.run("titleRun('badge1').driver = 0;");
      Color fill = chart.content().get("r3").getFill();
      chart.run("titleRun('badge1').driver = 0; titleRun('badge1').color = '#1a7f37';");
      assertEquals(new Color(0x1a7f37), chart.content().get("r3").getColor());
      assertEquals(fill, chart.content().get("r3").getFill());
   }

   @Test
   void anUnsetColourAndFontReadNull() throws Exception {
      assertEquals(true, chart.eval("titleRun('title').color === null"));
      assertEquals(true, chart.eval("titleRun('title').font === null"));
      assertEquals(true, chart.eval("titleRun('title').format === null"));
      assertEquals(true, chart.eval("titleCell(0, 0).background === null"));
      assertEquals(true, chart.eval("titleRun('title').typo === undefined"));
   }

   @Test
   void aFontIsAnObjectOrItsText() throws Exception {
      chart.info().getRichTitle().getRun("r1").setFont(new StyleFont("Roboto", Font.BOLD, 9));
      assertTrue(chart.eval("titleRun('amount').font") instanceof Font);
      assertEquals(9.0, chart.eval("titleRun('amount').font.getSize() * 1.0"));

      chart.run("titleRun('title').font = 'Roboto-BOLD-22';" +
                   "titleRun('label').font = titleRun('title').font;" +
                   "titleRun('legend1').font = new java.awt.Font('Dialog', 2, 7);");
      assertEquals("Roboto-BOLD-22", StyleFont.toString(chart.content().get("title").getFont()));
      assertEquals("Roboto-BOLD-22", StyleFont.toString(chart.content().get("r4").getFont()));
      assertEquals(7, chart.content().get("r6").getFont().getSize());
      assertTrue(chart.content().get("r6").getFont().isItalic());

      chart.run("titleRun('amount').font = 'Roboto-BOLD-22'; titleRun('amount').font = null;");
      assertEquals(9, chart.content().get("r1").getFont().getSize(), "the design font");
      assertTrue(warnings().isEmpty(), warnings().toString());
   }

   @Test
   void aShapeMovesARunToAndFromInfo() throws Exception {
      chart.info().getRichTitle().setInfoFootnote(true);
      chart.view();
      assertNotNull(chart.info().getFootnote(800, 600, false), "premise: a footnote");

      chart.run("titleRun('info1').tooltip = 'Scripted note';");
      assertEquals("Scripted note", chart.content().get("r5").getTooltip());
      assertEquals(List.of("Scripted note"), RichTitleFootnote.notes(
         chart.info().getRuntimeRichTitle(), null, null).stream().map(n -> n.text()).toList());

      chart.run("titleRun('info1').shape = 'dot';");
      assertEquals(SymbolShape.DOT, chart.content().get("r5").getShape());
      assertNull(chart.info().getFootnote(800, 600, false));

      chart.run("titleRun('symbol1').shape = 'info'; titleRun('symbol1').tooltip = 'Hi';");
      assertEquals("Hi", chart.content().get("r2").getTooltip());

      chart.run("titleRun('info1').tooltip = null;");
      assertFalse(chart.content().containsKey("r5"), "an info symbol without a text hides");
   }

   @Test
   void aPolaritySwapsTheSeededRulesAndKeepsEditedOnes() throws Exception {
      chart.run("titleRun('badge1').polarity = 'higherWorse';");
      assertEquals(Tone.BAD.ink(false), chart.content().get("r3").getColor());
      assertTrue(chart.info().getSpokenTitle().contains(Catalog.getCatalog().getString("Worse")),
                 chart.info().getSpokenTitle());

      chart.run("titleRun('badge1').polarity = 'none'; titleRun('badge1').showStateWord = true;");
      assertEquals(Tone.NEUTRAL.ink(false), chart.content().get("r3").getColor());
      assertEquals("12.4%", chart.text("r3"), "no word of the rule that matched before");

      ((BadgeRun) chart.info().getRichTitle().getRun("r3")).setHighlightGroup(hot(0));
      chart.run("titleRun('badge1').polarity = 'higherWorse';");
      assertEquals(Color.RED, chart.content().get("r3").getColor(), "the author's rule");
   }

   @Test
   void aRuleThatOnlyAPolarityGaveIsNotReadAfterTheScript() throws Exception {
      BadgeRun badge = (BadgeRun) chart.info().getRichTitle().getRun("r3");
      badge.setHighlightGroup(null);
      chart.view();
      String spoken = chart.info().getSpokenTitle();

      chart.run("titleRun('badge1').polarity = 'higherWorse';");
      assertNotEquals(spoken, chart.info().getSpokenTitle(), "premise: the rule's word is said");

      chart.run("");
      assertEquals(spoken, chart.info().getSpokenTitle());
   }

   @Test
   void aBackgroundWithoutABoxDrawsOneWithTheDefaultPadding() throws Exception {
      chart.view();
      ResolvedCell before = cell(0, 0, false);
      chart.run("titleCell(0, 0).background = '#1a7f37';");
      assertEquals(new Color(0x1a7f37), cell(0, 0, false).getBackgroundColor());
      assertEquals(new Insets(3, 8, 3, 8),
                   chart.info().getRuntimeRichTitle().getCell(0, 0).getBox().getPadding());
      assertTrue(cell(0, 0, false).getHeight() >= before.getHeight() + 6, "the row grows");
      assertNull(chart.info().getRichTitle().getCell(0, 0).getBox(), "not in the design");

      chart.run("titleCell(1, 2).background = 'good';");
      assertEquals(4, cell(1, 2, false).getRadius(), "a design box keeps its shape");
   }

   @Test
   void aForegroundColoursTheRunsWithoutAColour() throws Exception {
      chart.view();
      ResolvedCell before = cell(0, 0, false);
      chart.run("titleCell(0, 0).foreground = '#1a7f37';");
      assertEquals(new Color(0x1a7f37), chart.content().get("title").getColor());
      assertEquals(new Color(0x112233), chart.content().get("r1").getColor(), "its own colour");
      assertNull(cell(0, 0, false).getBackgroundColor());
      assertEquals(before.getHeight(), cell(0, 0, false).getHeight());
   }

   @Test
   void aHiddenCellBeatsAVisibleRun() throws Exception {
      chart.run("titleCell(1, 2).visible = false; titleRun('label').visible = true;");
      assertFalse(chart.content().containsKey("r4"));
      assertNull(cell(1, 2, false), "its box is gone too");
   }

   @Test
   void aCellCountsFromZero() throws Exception {
      chart.run("titleCell(1, 2).background = '#1a7f37';");
      assertEquals(new Color(0x1a7f37), cell(1, 2, false).getBackgroundColor());
   }

   @ParameterizedTest
   @ValueSource(strings = {
      "titleRun('typo')", "titleRun()", "titleRun(null)", "titleRun(undefined)", "titleRun('')",
      "titleRun({})", "titleRun(5)", "titleRun('Amount')", "titleCell(3, 0)", "titleCell(0, 3)",
      "titleCell(-1, 0)", "titleCell(0, -1)", "titleCell(99, 99)", "titleCell()", "titleCell(0)",
      "titleCell(null, null)", "titleCell('a', 'b')", "titleCell(NaN, 0)", "titleCell(0.5, 0)",
      "titleCell(0, '')", "titleCell(0, 1)", "titleCell(1, 1)"
   })
   void aMissIsNullWithOneWarning(String call) throws Exception {
      chart.view();
      RichTitle design = chart.info().getRichTitle().clone();
      Object content = chart.content();
      chart.run("for(var i = 0; i < 5; i++) { if(" + call + " !== null) throw 'not null'; }");
      assertEquals(1, warnings().size(), warnings().toString());
      assertTrue(warnings().get(0).startsWith(CHART + " "), warnings().get(0));
      assertEquals(design, chart.info().getRichTitle(), "no run or cell is made");
      assertEquals(content, chart.content());
   }

   @Test
   void aNumericTextIsAPosition() throws Exception {
      assertEquals(true, chart.eval("titleCell('0', '0') != null && titleCell(1.0, 0) != null"));
   }

   @Test
   void usingAMissingRunFailsTheScriptOnlyThere() throws Exception {
      chart.script("titleRun('title').value = 'kept'; titleRun('typo').value = 5; " +
                      "titleRun('amount').value = 7;");
      chart.box().executeView(CHART, true);
      assertNotNull(WorksheetService.ASSET_EXCEPTIONS.get(), "an ordinary script error");
      WorksheetService.ASSET_EXCEPTIONS.remove();
      assertEquals("kept", chart.text("title"));
      assertEquals("$4,820,000", chart.text("r1"));
      VGraphPair pair = chart.box().getVGraphPair(CHART, true, null);
      assertNotNull(pair.getEGraph(), "the chart still draws");
      Tool.getUserMessage();

      chart.run("try { titleRun('typo').value = 5; } catch(e) { titleRun('amount').value = 7; }");
      assertEquals("$7", chart.text("r1"));
   }

   @Test
   void theSpokenSentenceIsReadAndSet() throws Exception {
      chart.view();
      String automatic = chart.info().getSpokenTitle();
      assertTrue(automatic.contains("Revenue"), "premise: " + automatic);
      assertEquals(automatic, chart.eval("titleAltText"));
      Object content = chart.content();

      chart.run("titleAltText = 'Up 12 percent';");
      assertEquals("Up 12 percent", chart.info().getSpokenTitle());
      assertEquals(content, chart.content(), "what is seen stays");

      for(String text : new String[] { "''", "'  '", "null" }) {
         chart.run("titleAltText = " + text + ";");
         assertEquals(automatic, chart.info().getSpokenTitle(), text);
      }

      chart.run("titleRun('amount').value = 7;");
      assertTrue(String.valueOf(chart.eval("titleAltText")).contains("$7"));

      chart.info().getRichTitle().setAltTextValue("Written");
      chart.run("titleAltText = 'x'; titleAltText = null;");
      assertEquals("Written", chart.eval("titleAltText"), "the author's sentence");
      chart.run("titleAltText = '';");
      assertEquals(automatic, chart.eval("titleAltText"), "a blank one is none");
   }

   @Test
   void aPlainTitleHasNoRunsAndKeepsItsOutput() throws Exception {
      for(boolean modern : new boolean[] { true, false }) {
         ChartVSAssemblyInfo info = chart.info();
         info.setRichTitle(null);
         info.setTitleValue("Plain");
         info.setTitle(null);

         if(!modern) {
            info.setVizMark(null);
         }

         chart.box().getScope().resetChartScriptable(chart.chart());
         chart.run("");
         String xml = xml(chart.chart());
         appender.list.clear();
         chart.run("if(titleRun('title') !== null || titleCell(0, 0) !== null || " +
                      "titleAltText !== 'Plain') throw 'found'; titleAltText = 'x';");
         assertEquals("Plain", info.getTitle());
         assertNull(info.getSpokenTitle());
         assertSameXml(xml, xml(chart.chart()));
         assertEquals(3, warnings().size(), warnings().toString());
      }
   }

   @Test
   void anUnmarkedChartWithARichTitleShowsTheWriteInItsText() throws Exception {
      chart.info().setVizMark(null);
      assertFalse(chart.info().isRichTitleActive(), "premise");
      chart.run("titleRun('amount').value = 7; titleAltText = 'x';");
      assertTrue(chart.info().getTitle().contains("$7"), chart.info().getTitle());
      assertEquals(chart.info().getTitle(), chart.eval("titleAltText"));
      assertEquals(1, warnings().size(), "the spoken sentence: " + warnings());
   }

   @Test
   void theLastOfTitleAndItsRunWins() throws Exception {
      chart.run("title = 'A'; titleRun('title').value = 'B'; if(title !== 'B') throw title;");
      assertEquals("B", chart.text("title"));
      assertEquals("B", chart.info().getScriptTitle());

      chart.run("titleRun('title').value = 'B'; title = 'A'; " +
                   "if(titleRun('title').value !== 'A') throw 'read';");
      assertEquals("A", chart.text("title"));

      for(int i = 0; i < 2; i++) {
         chart.box().getVGraphPair(CHART, true, null);
         assertEquals("A", chart.text("title"));
         chart.view();
         assertEquals("A", chart.text("title"));
      }
   }

   @Test
   void titleGoesByTheIdAndTitleRunByTheName() throws Exception {
      RichTitle title = chart.info().getRichTitle();
      title.getRun("title").setName("heading");
      title.getRun("r4").setName("title");
      chart.run("title = 'x'; titleRun('title').value = 'y';");
      assertEquals("x", chart.text("title"));
      assertEquals("y", chart.text("r4"));
   }

   @Test
   void aNameOfAnyCharactersIsFound() throws Exception {
      for(String name : new String[] { "\u0394 profit", "\u58f2\u4e0a", "a \"b\"", "it's",
                                       "two words", "<x>&y", "]]>" })
      {
         chart.info().getRichTitle().getRun("r4").setName(name);
         chart.run("titleRun('" + name.replace("'", "\\'") + "').value = 'hit';");
         assertEquals("hit", chart.text("r4"), name);
         chart.run("");
      }
   }

   @Test
   void aSeriesColourIsThePlots() throws Exception {
      chart.run("titleRun('amount').color = 'series:" + EAST + "';");
      assertEquals(SeriesKey.value(FIELD, EAST),
                   chart.info().getRuntimeRichTitle().getRun("r1").getForeground().getSeries());
      VGraphPair pair = chart.box().getVGraphPair(CHART, true, null);
      Color expected = ChartSeriesTable.of(pair.getEGraph(), chart.info().getVSChartInfo())
         .colorOf(SeriesKey.value(FIELD, EAST));
      assertNotNull(expected, "premise: the plot gives the series a colour");
      assertEquals(expected, chart.content().get("r1").getColor());

      String measure = chart.info().getVSChartInfo().getYField(0).getFullName();
      chart.run("titleRun('amount').color = 'series:" + measure + "';");
      assertEquals(SeriesKey.measure(measure),
                   chart.info().getRuntimeRichTitle().getRun("r1").getForeground().getSeries());
      assertEquals("series:" + measure, chart.eval("titleRun('amount').color"));

      chart.run("titleRun('amount').color = 'series:NotThere';");
      assertEquals(chart.content().get("title").getColor(), chart.content().get("r1").getColor(),
                   "a value that isn't in the data takes the inherited colour");
      assertTrue(warnings().isEmpty(), warnings().toString());
   }

   @Test
   void nothingElseIsReachableOrStructural() throws Exception {
      chart.view();
      RichTitle design = chart.info().getRichTitle().clone();
      assertEquals("value,driver,visible,color,font,format,nullText",
                   chart.eval("Object.keys(titleRun('title')).join(',')"));

      for(String name : new String[] { "getClass", "getRun", "host", "id", "name", "class",
                                       "getMember", "title" })
      {
         assertEquals("undefined", chart.eval("typeof titleRun('title')." + name), name);
         assertEquals("undefined", chart.eval("typeof titleCell(0, 0)." + name), name);
      }

      chart.run("var r = titleRun('title'); r.name = 'y'; r.id = 'z'; delete r.value; " +
                   "titleCell(0, 0).runs = []; titleRun('new', 'text');");
      assertEquals(design, chart.info().getRichTitle());
      assertEquals("Revenue", chart.text("title"));
   }

   @Test
   void readingEverythingChangesNothing() throws Exception {
      chart.view();
      Object content = chart.content();
      RichTitle stored = chart.info().getRichTitle();
      chart.run("Array.from(['title', 'amount', 'symbol1', 'badge1', 'info1', 'legend1', " +
                   "'progress1'])" +
                   ".forEach(function(n) { var r = titleRun(n); Object.keys(r).forEach(" +
                   "function(k) { var v = r[k]; }); }); titleCell(0, 0).background; titleAltText;");
      assertEquals(content, chart.content());
      assertSame(stored, chart.info().getRuntimeRichTitle(), "no copy is made");
      assertTrue(warnings().isEmpty(), warnings().toString());
   }

   @Test
   void theOrderOfWritesToOneRunDoesNotMatter() throws Exception {
      String[] writes = { "r.value = 5;", "r.color = 'bad';", "r.font = 'Roboto-BOLD-20';",
                          "r.format = '0.0';" };
      Object expected = null;

      for(int first = 0; first < writes.length; first++) {
         List<String> order = new ArrayList<>(List.of(writes));
         Collections.rotate(order, first);
         chart.run("var r = titleRun('amount'); " + String.join(" ", order));
         assertEquals("5.0", chart.text("r1"));
         Object content = chart.content();
         expected = expected == null ? content : expected;
         assertEquals(expected, content, order.toString());
      }
   }

   private ResolvedCell cell(int row, int col, boolean dark) {
      return chart.info().resolveRichTitle(1000, dark).getCells().stream()
         .filter(c -> c.getRow() == row && c.getCol() == col).findFirst().orElse(null);
   }

   private List<String> warnings() {
      return appender.list.stream().filter(e -> e.getLevel() == Level.WARN)
         .map(ILoggingEvent::getFormattedMessage).toList();
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(composer);
   private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
   private Logger logger;
   private Principal principal;
   private String getterKey;
   private Object previousGetter;

   private static final String BUNDLE =
      "inetsoft/uql/viewsheet/internal/richtitle/RichTitleTestBundle";
}
