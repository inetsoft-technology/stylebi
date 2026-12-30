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
import inetsoft.uql.XConstants;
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
