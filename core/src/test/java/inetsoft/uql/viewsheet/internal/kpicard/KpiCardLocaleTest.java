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

import inetsoft.report.internal.table.TableFormat;
import inetsoft.test.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XConstants;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.ThreadContext;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.List;
import java.util.Locale;

import static inetsoft.uql.viewsheet.internal.kpicard.KpiCardFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * A viewer whose language is not the server's sees the same numbers on a text and on the card
 * made of it.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class KpiCardLocaleTest {
   private Locale server;

   @BeforeEach
   void aGermanViewerOnAnEnglishServer() {
      server = Locale.getDefault();
      Locale.setDefault(Locale.US);
      ThreadContext.setLocale(Locale.GERMANY);
   }

   @AfterEach
   void restore() {
      ThreadContext.setLocale(null);
      Locale.setDefault(server);
   }

   @ParameterizedTest
   @CsvSource(delimiter = '|', value = {
      "DecimalFormat | $#,##0.0 | $41.200,5",
      "DecimalFormat | #,##0.0K | 41,2K",
      "PercentFormat | | 4.120.050\u00a0%",
      "MessageFormat | {0,number} net | 41,200.5 net",
      " | | 41200.5" })
   void theCardShowsTheNumberOfTheText(String type, String pattern, String expected) {
      TextVSAssemblyInfo text = new TextVSAssemblyInfo();
      TextVSAssemblyInfo info = info(new KpiCard(), VizMark.MODERN_LIGHT);

      for(TextVSAssemblyInfo each : List.of(text, info)) {
         format(each, type, pattern);
      }

      text.setValue(41200.5);
      run(info, data().value(41200.5).build());
      assertEquals(expected, text.getText());
      assertEquals(expected, info.getText());
      assertEquals(Locale.GERMANY, info.getRichTitleLocale());
      assertNull(text.getRichTitleLocale(), "a normal text is no host");

      // worked out on each call
      ThreadContext.setLocale(Locale.US);
      assertEquals(text.getText(), info.getText());
      assertEquals(Locale.US, info.getRichTitleLocale());
   }

   @ParameterizedTest
   @CsvSource({ "de-DE", "en-US" })
   void aFormatOfTheDataKeepsItsOwnLocale(String tag) {
      TextVSAssemblyInfo text = new TextVSAssemblyInfo();
      TextVSAssemblyInfo info = info(new KpiCard(), VizMark.MODERN_LIGHT);

      for(TextVSAssemblyInfo each : List.of(text, info)) {
         each.setDefaultFormat(TableFormat.getFormat(
            XConstants.DECIMAL_FORMAT, "#,##0.0", Locale.forLanguageTag(tag)));
      }

      text.setValue(41200.5);
      run(info, data().value(41200.5).build());
      assertEquals(text.getText(), info.getText());

      // the object's own format is the viewer's
      for(TextVSAssemblyInfo each : List.of(text, info)) {
         format(each, XConstants.DECIMAL_FORMAT, "#,##0.0");
      }

      assertEquals("41.200,5", text.getText());
      assertEquals("41.200,5", info.getText());
   }

   @Test
   void everyNumberOfTheCardIsInTheViewersLocale() {
      KpiCard card = pictured(Layout.TREND_BELOW);
      card.setChangeDisplay(ChangeDisplay.BOTH);
      card.setTargetDisplay(TargetDisplay.DIFFERENCE);
      TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);
      format(info, XConstants.DECIMAL_FORMAT, "#,##0.0");
      KpiCardData data = data().value(41200.5).change(2400.5).targetChange(-8800.5).build();
      run(info, data);
      String rows = "New MRR\n41.200,5 h\nup +2.400,5 h (6,2%) vs previous month\n" +
         "-8.800,5 h 82% of 50,000";
      assertEquals(rows, info.getText());
      String spoken = info.getSpokenTitle();

      for(String part : List.of("41.200,5", "2.400,5", "6,2%", "8.800,5",
                                "from 30.100,0 to 41.200,0"))
      {
         assertTrue(spoken.contains(part), part + " in " + spoken);
      }

      List<String> drawn = info.resolveRichTitle(600).getCells().stream()
         .flatMap(cell -> cell.getLines().stream()).flatMap(line -> line.getRuns().stream())
         .map(ResolvedRun::getText).toList();
      assertTrue(drawn.toString().contains("+2.400,5 h"), drawn.toString());

      // a viewer with parameters too
      VariableTable vars = new VariableTable();
      vars.put("region", "West");
      info.setTextParameters(vars);
      assertEquals(rows, info.getText());
      assertEquals(spoken, info.getSpokenTitle());
   }

   @Test
   void aDifferenceOfPercentagesIsInPointsInTheViewersLocale() {
      KpiCard card = compared(Layout.TREND_BELOW);
      card.setUnit(null);
      card.setChangeDisplay(ChangeDisplay.DIFFERENCE);
      TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);
      format(info, XConstants.DECIMAL_FORMAT, "0.0%");
      run(info, data().value(0.123).change(0.031).build());
      assertTrue(info.getText().contains("up +3,1 pts"), info.getText());

      // a language with a percent sign of its own
      ThreadContext.setLocale(Locale.forLanguageTag("fa-IR"));
      assertTrue(info.getText().contains(" pts"), info.getText());
      assertFalse(info.getText().split("\n")[2].contains("\u066a"), info.getText());
      assertTrue(info.getText().split("\n")[1].contains("\u066a"), "premise");
   }

   private static void format(TextVSAssemblyInfo info, String type, String pattern) {
      info.getFormat().getUserDefinedFormat().setFormatValue(type);
      info.getFormat().getUserDefinedFormat().setFormatExtentValue(pattern);
   }
}
