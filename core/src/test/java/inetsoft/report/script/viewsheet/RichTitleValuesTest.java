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

import inetsoft.report.StyleFont;
import inetsoft.test.*;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Font;
import java.math.BigDecimal;
import java.util.Date;

import static inetsoft.report.script.viewsheet.RichTitleValues.INVALID;
import static inetsoft.uql.viewsheet.internal.richtitle.TitleProperty.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The forms a script may write a rich title's properties in, and those it reads.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RichTitleValuesTest {
   @Test
   void nullIsNullForEveryProperty() {
      for(TitleProperty prop : TitleProperty.values()) {
         assertNull(model(prop, null), prop.getName());
      }
   }

   @Test
   void anObjectIsInvalidForEveryProperty() {
      for(TitleProperty prop : TitleProperty.values()) {
         assertSame(INVALID, model(prop, new Object()), prop.getName());
         assertSame(INVALID, model(prop, new Object[] { new Object() }), prop.getName());
      }
   }

   @Test
   void aValueIsKeptRaw() {
      Date date = new Date(0);

      for(TitleProperty prop : new TitleProperty[] { VALUE, DRIVER, TARGET }) {
         assertEquals(12.5, model(prop, 12.5));
         assertEquals("", model(prop, ""));
         assertEquals("=1+2", model(prop, "=1+2"));
         assertEquals(false, model(prop, false));
         assertEquals(date, model(prop, date));
         assertEquals(3, model(prop, new Object[] { 3, 4 }));
         assertEquals(3, model(prop, new int[] { 3, 4 }));
         assertNull(model(prop, new Object[0]));
         assertNull(model(prop, Double.NaN));
         assertNull(model(prop, Double.POSITIVE_INFINITY));
      }
   }

   @Test
   void aFlagIsABooleanItsNumberOrItsWord() {
      for(TitleProperty prop : new TitleProperty[] { VISIBLE, SHOW_STATE_WORD }) {
         for(Object yes : new Object[] { true, 1.0, "true", " TRUE " }) {
            assertEquals(true, model(prop, yes));
         }

         for(Object no : new Object[] { false, 0.0, -0.0, "false" }) {
            assertEquals(false, model(prop, no));
         }

         for(Object bad : new Object[] { "no", "", 2.0, "1", new Date() }) {
            assertSame(INVALID, model(prop, bad), String.valueOf(bad));
         }
      }
   }

   @Test
   void aColourIsHexToneOrColourObject() {
      for(TitleProperty prop : new TitleProperty[] { COLOR, TRACK, BACKGROUND, FOREGROUND }) {
         assertEquals(RunColor.fixed(new Color(0x1a7f37)), model(prop, "#1a7f37"));
         assertEquals(RunColor.fixed(new Color(0x1a7f37)), model(prop, " #1A7F37 "));
         assertEquals(RunColor.fixed(Color.RED), model(prop, new Color(255, 0, 0, 90)));
         assertEquals(RunColor.tone(Tone.GOOD), model(prop, "Good"));
         assertEquals(RunColor.tone(Tone.BAD), model(prop, "tone:bad"));
      }
   }

   @ParameterizedTest
   @ValueSource(strings = { "", "red", "#12", "#+12345", "#1a7f3", "1a7f37", "tone:", "tone:red",
                            "excellent", "series:", "series:none" })
   void anotherColourTextIsInvalid(String text) {
      assertSame(INVALID, model(COLOR, text));
      assertSame(INVALID, model(COLOR, 0xff0000));
   }

   @Test
   void aSeriesNeedsAPropertyThatFollowsOne() {
      RunColor east = RunColor.series(SeriesKey.value("Region", "East"));
      assertEquals(east, model(COLOR, "series:East"));
      assertEquals(east, model(COLOR, "Series:East"));
      assertSame(INVALID, RichTitleValues.toModel(COLOR, "series:East", false, HOST));
   }

   @Test
   void aColourIsReadAsItIsWritten() {
      assertNull(RichTitleValues.colorText(null, HOST));

      for(String text : new String[] { "#1a7f37", "good", "series:East",
                                       "series:f=Region;v=West" })
      {
         assertEquals(text, RichTitleValues.colorText((RunColor) model(COLOR, text), HOST));
      }
   }

   @Test
   void aFontIsAnObjectOrItsText() {
      Font font = new Font("Dialog", Font.ITALIC, 9);
      assertSame(font, model(FONT, font));
      Font bold = (Font) model(FONT, "Roboto-BOLD-14");
      assertEquals("Roboto-BOLD-14", StyleFont.toString(bold));
      assertEquals(Font.BOLD | Font.ITALIC,
                   ((Font) model(FONT, "Roboto-BOLDITALIC-14")).getStyle());
      assertEquals(Font.PLAIN, ((Font) model(FONT, "Roboto-plain-8")).getStyle());
      Font dashed = (Font) model(FONT, "Sans-Serif-BOLD-12");
      assertEquals("Sans-Serif", dashed.getName());
      assertEquals(12, dashed.getSize());
      assertTrue(dashed.isBold());
   }

   @ParameterizedTest
   @ValueSource(strings = { "", "Roboto", "Roboto-14", "Roboto-BOLD", "BOLD-14", "-BOLD-14",
                            "Roboto-HEAVY-14", "Roboto-BOLD-x", "Roboto-BOLD-0", "Roboto-BOLD--3",
                            "Roboto-BOLD-14pt" })
   void anotherFontTextIsInvalid(String text) {
      assertSame(INVALID, model(FONT, text));
      assertSame(INVALID, model(FONT, 14));
   }

   @Test
   void aFormatIsAPairANameOrAPattern() {
      assertEquals(new XFormatInfo("DecimalFormat", "#,##0"),
                   model(FORMAT, new Object[] { "DecimalFormat", "#,##0" }));
      assertEquals(new XFormatInfo("PercentFormat", null), model(FORMAT, "PercentFormat"));
      assertEquals(new XFormatInfo("PercentFormat", null),
                   model(FORMAT, new Object[] { "PercentFormat", null }));
      assertEquals(new XFormatInfo("CurrencyFormat", null),
                   model(FORMAT, new String[] { "CurrencyFormat" }));
      assertEquals(new XFormatInfo("DecimalFormat", "0.00"), model(FORMAT, "0.00"));
      assertEquals(new XFormatInfo("DecimalFormat", "$#,##0K"), model(FORMAT, "$#,##0K"));
      assertEquals(new XFormatInfo("DateFormat", "MMM yyyy"), model(FORMAT, "MMM yyyy"));
      assertEquals(new XFormatInfo("MessageFormat", "{0} units"),
                   model(FORMAT, new Object[] { "MessageFormat", "{0} units" }));
      assertArrayEquals(new String[] { "DateFormat", "yyyy" },
                        RichTitleValues.formatParts(new XFormatInfo("DateFormat", "yyyy")));
      assertNull(RichTitleValues.formatParts(null));
   }

   @Test
   void aFormatThatCannotFormatIsInvalid() {
      for(Object bad : new Object[] {
         "", "  ", "hello", "#.#.#.#", 5, new Object[0], new Object[] { "NoFormat", "#" },
         new Object[] { 1, "#" }, new Object[] { "DecimalFormat", 2 },
         new Object[] { "DateFormat", "jjj" }, new Object[] { "MessageFormat", "{0" },
         new Object[] { "MessageFormat" }, new Object[] { "DecimalFormat", "#", "x" } })
      {
         assertSame(INVALID, model(FORMAT, bad), RichTitleValues.describe(bad));
      }
   }

   @Test
   void aTextIsAStringOrANumber() {
      for(TitleProperty prop : new TitleProperty[] { NULL_TEXT, TOOLTIP, ALT_TEXT }) {
         assertEquals("", model(prop, ""));
         assertEquals("$(x)", model(prop, "$(x)"));
         assertEquals("5", model(prop, 5.0));
         assertEquals("1234567890", model(prop, 1234567890d));
         assertEquals("0.25", model(prop, 0.25));
         assertEquals("0", model(prop, 0.0));
         assertSame(INVALID, model(prop, true));
         assertSame(INVALID, model(prop, new Date()));
      }
   }

   @Test
   void aNamedChoiceIgnoresCase() {
      for(SymbolShape shape : SymbolShape.values()) {
         assertEquals(shape, model(SHAPE, shape.name()));
         assertEquals(shape, model(SHAPE, shape.getName()));
      }

      assertSame(INVALID, model(SHAPE, "star"));
      assertSame(INVALID, model(SHAPE, 1));
      assertEquals(Polarity.HIGHER_WORSE, model(POLARITY, "higherworse"));
      assertEquals(Polarity.HIGHER_BETTER, model(POLARITY, "higherBetter"));
      assertSame(RichTitle.NO_POLARITY, model(POLARITY, "None"));
      assertSame(INVALID, model(POLARITY, "lowerBetter"));
      assertSame(INVALID, model(POLARITY, true));
   }

   @Test
   void theLinesAreOneOrTwo() {
      assertEquals(1, model(MAX_LINES, 1.0));
      assertEquals(2, model(MAX_LINES, 2.0));
      assertEquals(2, model(MAX_LINES, "2"));

      for(Object bad : new Object[] { 0.0, -1.0, 3.0, 1.5, "two", "", true }) {
         assertSame(INVALID, model(MAX_LINES, bad), String.valueOf(bad));
      }
   }

   @Test
   void aPositionIsAWholeNumberOrItsText() {
      assertEquals(0, RichTitleValues.integer(0.0));
      assertEquals(3, RichTitleValues.integer("3"));
      assertEquals(1, RichTitleValues.integer("1.0"));
      assertEquals(-1, RichTitleValues.integer(-1));

      for(Object bad : new Object[] { null, "", " ", "a", "0.5", 0.5, Double.NaN, 1e12, "1e1",
                                      "99999999999", true, new Object() })
      {
         assertNull(RichTitleValues.integer(bad), String.valueOf(bad));
      }
   }

   @Test
   void aHugeValueIsIgnoredAndNeverEndsTheScript() {
      for(String family : new String[] { "x", "x".repeat(20000), "-".repeat(20000) }) {
         assertSame(INVALID, model(FONT, family + "-" + "BOLD".repeat(3000) + "-12"));
         assertSame(INVALID, model(FONT, family + "-" + "BOLD".repeat(3000) + "?"));
      }

      assertSame(INVALID, model(FONT, "x".repeat(20000) + "-BOLD-12"));

      for(String part : new String[] { "#", "0", ",", "'", "''", "{0", "{0}", "{", "}", "y",
                                       "yyyy'",
                                       "\\n", " ", "[", "(", "|", "%", "E0", ";", "d ", "H:",
                                       "{0,choice,0#", "{0,choice,0#a|1<{0" })
      {
         String text = part.repeat(20000);
         String pattern = part.startsWith("{0,choice") ? text + "}".repeat(20000) : text;
         assertDoesNotThrow(() -> model(FORMAT, pattern), part);

         for(String name : new String[] { "DecimalFormat", "MessageFormat", "DateFormat",
                                          "TimeFormat", "DurationFormat" })
         {
            assertDoesNotThrow(() -> model(FORMAT, new Object[] { name, pattern }), name + part);
         }

         for(TitleProperty prop : TitleProperty.values()) {
            assertDoesNotThrow(() -> model(prop, text), prop + part);
         }

         assertDoesNotThrow(() -> RichTitleValues.integer(text), part);
         assertTrue(RichTitleValues.describe(text).length() < 100);
      }

      BigDecimal huge = new BigDecimal("1e2000000000");
      assertDoesNotThrow(() -> model(TOOLTIP, huge));
      assertTrue(RichTitleValues.describe(huge.negate()).length() < 100);
      assertTrue(RichTitleValues.describe(new BigDecimal("1e-2000000000")).length() < 100);
      assertEquals("-" + BigDecimal.valueOf(1e300).toBigInteger(), RichTitleValues.text(-1e300));
   }

   private static Object model(TitleProperty prop, Object value) {
      return RichTitleValues.toModel(prop, value, true, HOST);
   }

   // a host whose only named series is East
   private static final RichTitleHost HOST = new RichTitleHost() {
      @Override
      protected RichTitle getRichTitle() {
         return null;
      }

      @Override
      protected String getName() {
         return "Host1";
      }

      @Override
      protected RunColor seriesColor(String name) {
         return RunColor.series("East".equals(name) ? SeriesKey.value("Region", "East") :
            SeriesKey.parse(name));
      }

      @Override
      protected String seriesName(SeriesKey series) {
         return "East".equals(series.getValue()) ? "East" : null;
      }
   };
}
