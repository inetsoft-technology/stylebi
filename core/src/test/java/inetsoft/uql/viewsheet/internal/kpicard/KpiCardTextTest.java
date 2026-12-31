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
package inetsoft.uql.viewsheet.internal.kpicard;

import inetsoft.report.StyleFont;
import inetsoft.test.*;
import inetsoft.report.internal.table.TableFormat;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XConstants;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.text.DecimalFormat;
import java.text.Format;
import java.text.NumberFormat;
import java.util.Locale;

import static inetsoft.uql.viewsheet.internal.kpicard.KpiCardFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * What a card says as text: its flattened lines, a difference with its unit, a script's text and
 * the text an export writes.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class KpiCardTextTest {
   @Test
   void oneLinePerRow() {
      KpiCard card = new KpiCard();
      card.setLabel("New MRR");
      TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);
      format(info, "$#,##0");
      run(info, data().build());
      assertEquals("New MRR\n$41,200", info.getText());
      assertEquals("New MRR, $41,200", info.getSpokenTitle());
      info.setVizMark(null);
      assertEquals("New MRR\n$41,200", info.getText(), "without a mark too");
      assertNull(info.resolveCardTitle(false, false));

      run(info, KpiCardData.EMPTY);
      assertEquals("New MRR\n\u2014", info.getText());
      card = compared(Layout.TREND_BESIDE);
      info = info(card, VizMark.MODERN_LIGHT);
      run(info, KpiCardData.EMPTY);
      assertEquals("New MRR\n\u2014", info.getText(), "missing pieces leave no line");
   }

   /** "Read a row" has an earlier value and no text for it, unless the author wrote one. */
   @Test
   void aMissingComparisonTextLeavesNoDash() {
      for(ChangeDisplay display : ChangeDisplay.values()) {
         KpiCard card = new KpiCard();
         card.setMode(KpiCard.Mode.ROW);
         card.setPreviousColumn("Prev");
         card.setChangeDisplay(display);
         TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);
         run(info, data().compareLabel(null).build());
         String all = info.getText() + info.getSpokenTitle() +
            drawn(info);
         assertFalse(all.contains("\u2014"), all);
         assertTrue(info.getText().contains(display == ChangeDisplay.DIFFERENCE ? "2400" : "6.2"),
                    info.getText());

         card.setCompareLabel("vs plan");
         info.setRichTitle(KpiCardLayouts.build(card));
         run(info, data().compareLabel(null).build());
         assertTrue(info.getText().endsWith("vs plan"), info.getText());

         // a text of the author's that fails is missing
         TextRun label = (TextRun) info.getRichTitle().getRun("compareLabel");
         label.setValue("=nosuch.thing");
         assertTrue(info.getText().endsWith("\u2014"), info.getText());

         // a script's text
         label.setValue("=card.compareLabel");
         info.getRichTitle().overrideRun("compareLabel", TitleProperty.VALUE, "by script");
         assertTrue(info.getText().endsWith("by script"), info.getText());
      }
   }

   private static String drawn(TextVSAssemblyInfo info) {
      return info.resolveCardTitle(false, true).getCells().stream()
         .flatMap(cell -> cell.getLines().stream()).flatMap(line -> line.getRuns().stream())
         .map(run -> String.valueOf(run.getText())).toList().toString();
   }

   @ParameterizedTest
   @CsvSource(delimiter = '|', value = {
      "$#,##0 | 122944 | +$122,944",
      "$#,##0 | -20 | -$20",
      "0.0% | 0.003 | +0.3 pts",
      "0.0% | -0.003 | -0.3 pts",
      "0.0% | 0 | 0.0 pts",
      "0.0 | 0.19999999999999998 | +0.2" })
   void aDifferenceHasTheValuesFormatAndASign(String pattern, double change, String expected) {
      for(boolean ofData : new boolean[] { false, true }) {
         KpiCard card = compared(Layout.TREND_BELOW);
         card.setUnit(null);
         card.setChangeDisplay(ChangeDisplay.DIFFERENCE);
         card.setTargetDisplay(TargetDisplay.DIFFERENCE);
         TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);

         if(ofData) {
            info.setDefaultFormat(new DecimalFormat(pattern));
         }
         else {
            format(info, pattern);
         }

         run(info, data().value(0.123).change(change).targetChange(change).build());
         assertEquals(expected, shown(info, "change"), "from the data: " + ofData);
         assertEquals(expected, shown(info, "target"));

         card.setUnit("h");
         info.setRichTitle(KpiCardLayouts.build(card));
         run(info, data().value(0.123).change(change).targetChange(change).build());
         assertEquals(expected + " h", shown(info, "change"));
         assertEquals(expected + " h", shown(info, "target"));
         assertEquals(change, ((TextRun) info.getRichTitle().getRun("change")).getValue()
            .getRuntimeValue(true), "only the shown copy changes");
      }
   }

   @Test
   void theValueTakesTheFormatOfTheData() {
      TextVSAssemblyInfo info = info(new KpiCard(), VizMark.MODERN_LIGHT);
      run(info, data().value(0.123).build());
      assertEquals("0.123", info.getText());
      assertSame(info.getFormat(), info.getRichTitleFormat());
      info.setDefaultFormat(NumberFormat.getPercentInstance(Locale.US));
      assertEquals("12%", info.getText());
      assertNull(info.getFormat().getFormat(), "the stored format stays");
      format(info, "0.0%");
      assertEquals("12.3%", info.getText());
      assertEquals("12.3%", info.getValueFormat().format(0.123));
   }

   @Test
   void percentAndBoth() {
      KpiCard card = compared(Layout.TREND_BELOW);
      card.setTargetValue(null);
      TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);
      run(info, data().build());
      assertEquals("New MRR\n41200 h\nup 6.2% vs previous month", info.getText());

      card.setChangeDisplay(ChangeDisplay.BOTH);
      info.setRichTitle(KpiCardLayouts.build(card));
      run(info, data().change(-2400).percentChange(-0.0619).build());
      assertEquals("New MRR\n41200 h\ndown -2400 h (-6.2%) vs previous month", info.getText());
      run(info, data().percentChange(null).build());
      assertEquals("New MRR\n41200 h\nup +2400 h vs previous month", info.getText(),
                   "a difference from nothing has no percentage");

      card.setChangeDisplay(ChangeDisplay.PERCENT);
      info.setRichTitle(KpiCardLayouts.build(card));
      run(info, data().percentChange(null).build());
      assertEquals("New MRR\n41200 h", info.getText());
   }

   @ParameterizedTest
   @CsvSource(delimiter = '|', value = {
      "MessageFormat | Total: {0} | Total: 41,200",
      "DecimalFormat | $#,##0 | $41,200",
      "DecimalFormat | 0.0% | 4120000.0%" })
   void theFormatOfTheObjectIsTheValues(String type, String pattern, String value) {
      KpiCard card = compared(Layout.TREND_BELOW);
      card.setLabel("2026");
      card.setUnit("7");
      card.setCompareLabel("2025");
      TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);
      TextRun mine = new TextRun("r1", "8");
      info.getRichTitle().getCells().get(0).getRuns().add(mine);
      String xml = write(info.getRichTitle());

      for(boolean ofData : new boolean[] { false, true }) {
         Format format = TableFormat.getFormat(type, pattern);
         info.getFormat().getUserDefinedFormat().setFormatValue(ofData ? null : type);
         info.getFormat().getUserDefinedFormat().setFormatExtentValue(ofData ? null : pattern);
         info.setDefaultFormat(ofData ? format : null);
         run(info, data().targetLabel("2027").build());

         assertEquals("2026", shown(info, "label"));
         assertEquals("7", shown(info, "unit"));
         assertEquals("2025", shown(info, "compareLabel"));
         assertEquals("2027", shown(info, "targetLabel"));
         assertEquals(value, shown(info, "value"));
         assertEquals(RichTitleText.runText(mine, info.getRichTitleFormat()), shown(info, "r1"),
                      "an author's own run");
         assertNotEquals("8", shown(info, "r1"));
      }

      assertEquals(xml, write(info.getRichTitle()), "nothing is stored");
      ((TextRun) info.getRichTitle().getRun("label")).setFormat(
         new XFormatInfo(TableFormat.MESSAGE_FORMAT, "<{0}>"));
      assertEquals("<2026>", shown(info, "label"), "a format of its own counts");
   }

   @ParameterizedTest
   @CsvSource(delimiter = '|', value = {
      "MessageFormat | Total: {0} | 2400 | +2400",
      "MessageFormat | Total: {0} | -2400 | -2400",
      "DateFormat | yyyy-MM-dd | 2400 | +2400" })
   void aDifferenceKeepsItsSignUnderAMessage(String type, String pattern, double change,
                                             String expected)
   {
      KpiCard card = compared(Layout.TREND_BELOW);
      card.setChangeDisplay(ChangeDisplay.DIFFERENCE);
      card.setTargetDisplay(TargetDisplay.DIFFERENCE);

      for(String unit : new String[] { null, "h" }) {
         card.setUnit(unit);
         TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);
         info.getFormat().getUserDefinedFormat().setFormatValue(type);
         info.getFormat().getUserDefinedFormat().setFormatExtentValue(pattern);
         run(info, data().change(change).targetChange(change).build());
         String text = unit == null ? expected : expected + " h";
         assertEquals(text, shown(info, "change"));
         assertEquals(text, shown(info, "target"));
      }
   }

   @ParameterizedTest
   @CsvSource({ "yyyy-MM-dd, 41200", "yyyy-MM-dd, 1.5", "MMM, 5" })
   void aDatesFormatOnANumberShowsWhatATextShows(String pattern, double value) {
      TextVSAssemblyInfo info = info(new KpiCard(), VizMark.MODERN_LIGHT);
      TextVSAssemblyInfo text = new TextVSAssemblyInfo();

      for(TextVSAssemblyInfo each : new TextVSAssemblyInfo[] { info, text }) {
         each.getFormat().getUserDefinedFormat().setFormatValue(XConstants.DATE_FORMAT);
         each.getFormat().getUserDefinedFormat().setFormatExtentValue(pattern);
      }

      text.setValue(value);
      run(info, data().value(value).build());
      assertEquals(text.getText(), info.getText());
      assertFalse(info.getText().startsWith("19"), info.getText());

      java.util.Date day = java.sql.Date.valueOf("2026-05-04");
      text.setValue(day);
      run(info, data().value(day).build());
      assertEquals(text.getText(), info.getText(), "a date still has it");
   }

   @Test
   void noNumberIsAMissingValue() {
      KpiCard card = new KpiCard();
      card.setUnit("h");
      TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);
      ScalarBindingInfo binding = new ScalarBindingInfo();
      binding.setTableName("Query1");
      binding.setColumnValue("Amount");
      info.setScalarBindingInfo(binding);

      for(double value : new double[] { Double.NaN, Double.POSITIVE_INFINITY }) {
         info.setValue(value);
         info.setCardData(null);
         assertNull(info.getCardValue("value"));
         info.setCardData(data().value(value).build());
         assertNull(info.getCardValue("value"));
      }

      info.setCardData(data().value(0.0).build());
      assertEquals(0.0, info.getCardValue("value"));
   }

   @Test
   void pointsHaveOneSpace() {
      KpiCard card = compared(Layout.TREND_BELOW);
      card.setUnit(null);
      card.setChangeDisplay(ChangeDisplay.DIFFERENCE);
      TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);

      for(String space : new String[] { "", " ", "\u00a0", "\u202f" }) {
         format(info, "0" + space + "%");
         run(info, data().value(0.5).change(0.03).build());
         assertEquals("+3 pts", shown(info, "change"));
      }
   }

   @Test
   void theTargetIsSaidOnce() {
      KpiCard card = compared(Layout.TREND_BELOW);
      card.setComparison(Comparison.NONE);
      TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);
      String xml = write(info);
      run(info, data().build());
      assertEquals("New MRR, 41200 h, 82% of 50,000", info.getSpokenTitle());
      assertEquals(info.getSpokenTitle(), info.getScriptSpokenTitle());
      assertEquals(xml, write(info));

      // the bar speaks when nothing beside it does
      ((TextRun) info.getRichTitle().getRun("targetLabel")).setValue("");
      assertEquals("New MRR, 41200 h, 82% of target", info.getSpokenTitle());
      KpiCardLayouts.removePiece(info.getRichTitle(), "targetLabel");
      assertEquals("New MRR, 41200 h, 82% of target", info.getSpokenTitle());
   }

   @Test
   void aParameterInsideATextShowsItsValue() throws Exception {
      KpiCard card = compared(Layout.TREND_BELOW);
      card.setLabel("Sales for {parameter.region}");
      card.setUnit("{parameter.unit}");
      card.setChangeDisplay(ChangeDisplay.DIFFERENCE);
      TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);
      info.getRichTitle().setAltTextValue("All of {parameter.region}");
      run(info, data().build());
      String xml = write(info);
      assertTrue(info.getText().startsWith("Sales for {parameter.region}\n"), "as it is edited");

      VariableTable vars = new VariableTable();
      vars.put("region", "West");
      vars.put("unit", "km");
      info.setTextParameters(vars);
      assertTrue(info.getText().startsWith("Sales for West\n41200 km\nup +2400 km"),
                 info.getText());
      assertEquals("All of West", info.getSpokenTitle());
      assertEquals(xml, write(info));

      vars.put("region", "East");
      assertTrue(info.getText().startsWith("Sales for East\n"), "the present value");
      assertTrue(info.clone(false).getText().startsWith("Sales for East\n"));
   }

   @Test
   void aLineBreakInAnyTextIsASpace() {
      KpiCard card = compared(Layout.TREND_BELOW);
      card.setLabel("New\nMRR");
      card.setUnit("km\r\nh");
      card.setChangeDisplay(ChangeDisplay.DIFFERENCE);
      card.setCompareLabel("vs\u2028plan\n");
      TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);
      info.getRichTitle().getCells().get(0).getRuns().add(new TextRun("r1", "my\n\nown"));
      String xml = write(info);
      run(info, data().value("North\nSouth").targetLabel("of\nit").build());

      assertEquals("New MRR", shown(info, "label"));
      assertEquals("my own", shown(info, "r1"));
      assertEquals("North South", shown(info, "value"));
      assertEquals("km h", shown(info, "unit"));
      assertEquals("+2400 km h", shown(info, "change"));
      assertEquals("vs plan", shown(info, "compareLabel"));
      assertEquals("of it", shown(info, "targetLabel"));
      assertDrawnOnOneLine(info);
      assertEquals(xml, write(info), "nothing is stored");

      // a break in the format
      info.getFormat().getUserDefinedFormat().setFormatValue(TableFormat.MESSAGE_FORMAT);
      info.getFormat().getUserDefinedFormat().setFormatExtentValue("Total:\n{0}");
      run(info, data().build());
      assertEquals("Total: 41,200", shown(info, "value"));
      info.setText("a\nb");
      assertEquals("Total: a b", shown(info, "value"));
      assertDrawnOnOneLine(info);
   }

   @Test
   void aTranslationIsOnOneLineToo() {
      assertEquals("a b", KpiCardPieces.withParameters(child -> "a\nb", null).translate("x"));
      assertNull(KpiCardPieces.withParameters(RunTranslator.NONE, null).translate("x"));
   }

   private static void assertDrawnOnOneLine(TextVSAssemblyInfo info) {
      assertTrue(info.resolveCardTitle(false, false).getCells().stream()
         .flatMap(cell -> cell.getLines().stream()).flatMap(line -> line.getRuns().stream())
         .map(ResolvedRun::getText).filter(java.util.Objects::nonNull)
         .noneMatch(text -> text.matches("(?s).*\\R.*")));
   }

   @Test
   void anAuthorsPercentFormatStaysAPercentage() {
      KpiCard card = compared(Layout.TREND_BELOW);
      card.setUnit(null);
      card.setChangeDisplay(ChangeDisplay.DIFFERENCE);
      TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);
      ((TextRun) info.getRichTitle().getRun("change")).setFormat(
         new inetsoft.uql.XFormatInfo(XConstants.DECIMAL_FORMAT, "0%"));
      run(info, data().change(0.5).build());
      assertEquals("+50%", shown(info, "change"));
   }

   @Test
   void aScriptsTextReplacesTheValue() {
      KpiCard card = new KpiCard();
      card.setLabel("Sales");
      TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);
      format(info, "$#,##0");
      run(info, data().build());
      info.setValue(7);
      String xml = write(info);
      info.setText("x");
      assertEquals("Sales\nx", info.getText());
      assertEquals(7, info.getValue(), "the bound value stays");
      assertEquals(xml, write(info));
      info.setText("");
      assertEquals("Sales", info.getText());
      info.setText(null);
      assertEquals("Sales\n$41,200", info.getText());
      info.setText("x");
      info.resetRuntimeValues();
      assertEquals("Sales\n\u2014", info.getText());

      KpiCardLayouts.removePiece(info.getRichTitle(), "value");
      info.setText("x");
      assertEquals("Sales", info.getText());
   }

   @Test
   void theObjectsFamilyReachesThePieces() {
      TextVSAssemblyInfo info = info(compared(Layout.TREND_BELOW), VizMark.MODERN_LIGHT);
      info.initDefaultFormat();
      assertTrue(StyleFont.isDefaultFont(info.getRuntimeRichTitle().getRun("value").getFont()));
      info.getRichTitle().getRun("label").setFont(new Font("Courier", Font.ITALIC, 9));
      info.getFormat().getUserDefinedFormat().setFontValue(new Font("Arial", Font.PLAIN, 40));
      RichTitle shown = info.getRuntimeRichTitle();
      Font value = shown.getRun("value").getFont();
      assertEquals("Arial 24", value.getName() + " " + value.getSize());
      assertNotEquals(0, value.getStyle() & Font.BOLD);
      assertEquals("Courier", shown.getRun("label").getFont().getName());
      assertTrue(StyleFont.isDefaultFont(info.getRichTitle().getRun("value").getFont()),
                 "the stored one stays");
   }

   @Test
   void theFlatTextIsAPlainText() {
      Viewsheet vs = new Viewsheet();
      TextVSAssembly text = new TextVSAssembly(vs, "Text1");
      assertSame(text, text.toFlatText());
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) text.getVSAssemblyInfo();
      KpiCard card = new KpiCard();
      card.setLabel("Sales");
      info.setKpiCard(card);
      info.setRichTitle(KpiCardLayouts.build(card));
      info.setAutoSizeValue(true);
      info.setShadowValue(true);
      info.setUrlValue(true);
      ScalarBindingInfo binding = new ScalarBindingInfo();
      binding.setTableName("Query1");
      binding.setColumnValue("Amount");
      info.setScalarBindingInfo(binding);
      info.setValue(41200);
      info.getFormat().getUserDefinedFormat().setPresenterValue(
         new inetsoft.report.internal.table.PresenterRef("inetsoft.report.painter.BarPresenter"));
      run(info, data().build());
      assertNull(VSUtil.createPainter(text));
      String xml = write(info);

      TextVSAssembly flat = text.toFlatText();
      TextVSAssemblyInfo copy = (TextVSAssemblyInfo) flat.getVSAssemblyInfo();
      assertEquals("Sales\n41200", flat.getText());
      assertEquals("Sales\n41200", copy.getDisplayText());
      assertEquals(41200, flat.getValue());
      assertEquals(binding, copy.getScalarBindingInfo());
      assertFalse(copy.isCard() || copy.isAutoSize() || copy.isShadow() || copy.isUrl());
      assertNull(VSUtil.createPainter(flat));
      assertSame(vs, flat.getViewsheet());
      assertEquals(xml, write(info), "the card stays");

      // the highlights stay for alerts, and are not drawn
      info.setHighlightGroup(new inetsoft.report.filter.HighlightGroup());
      flat = text.toFlatText();
      assertNotNull(((TextVSAssemblyInfo) flat.getVSAssemblyInfo()).getHighlightGroup());
      info.setScalarBindingInfo(null);
      info.setValue(null);
      info.setTextValue("old");
      assertEquals("old", text.toFlatText().getValue(), "what a highlight tests");
      assertEquals("Sales\n41200", text.toFlatText().getText());

      card.setLabel(null);
      info.setRichTitle(new RichTitle());
      assertEquals("", text.toFlatText().getText(), "nothing to say is not the design text");
   }

   private static void format(TextVSAssemblyInfo info, String pattern) {
      info.getFormat().getUserDefinedFormat().setFormatValue(XConstants.DECIMAL_FORMAT);
      info.getFormat().getUserDefinedFormat().setFormatExtentValue(pattern);
   }

   private static String shown(TextVSAssemblyInfo info, String id) {
      return RichTitleText.runText((TextRun) info.getRuntimeRichTitle().getRun(id),
                                   info.getRichTitleFormat());
   }
}
