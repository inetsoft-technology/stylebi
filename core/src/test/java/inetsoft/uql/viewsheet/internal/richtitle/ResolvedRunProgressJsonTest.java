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
package inetsoft.uql.viewsheet.internal.richtitle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.web.WebConfig;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Font;
import java.io.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class ResolvedRunProgressJsonTest {
   private static final Font F12 = new Font("Dialog", Font.PLAIN, 12);
   private static final Color FILL = new Color(0x0490FF);
   private static final Color TRACK = new Color(0xE4E3E0);
   private final ObjectMapper server = new WebConfig().objectMapper();

   @Test
   void aProgressRunWritesItsBar() {
      ResolvedRun run = ResolvedRun.progress(F12, FILL, 27, 4, 273, 8, TRACK, 197);
      JsonNode json = server.valueToTree(run);

      assertEquals(Set.of("text", "x", "top", "width", "height", "ascent", "cssFont", "color",
                          "kind", "trackColor", "fillWidth"), fields(json));
      assertEquals("", json.get("text").asText());
      assertEquals(27, json.get("x").asInt());
      assertEquals(4, json.get("top").asInt());
      assertEquals(273, json.get("width").asInt());
      assertEquals(8, json.get("height").asInt());
      assertEquals(0, json.get("ascent").asInt());
      assertEquals("#0490ff", json.get("color").asText());
      assertEquals("progress", json.get("kind").asText());
      assertEquals("#e4e3e0", json.get("trackColor").asText());
      assertTrue(json.get("fillWidth").isInt());
      assertEquals(197, json.get("fillWidth").asInt());

      assertEquals("progress", run.getKind());
      assertEquals(TRACK, run.getAwtTrack());
      assertEquals(FILL, run.getAwtColor());
      assertEquals(F12, run.getAwtFont());
      assertEquals(Integer.valueOf(197), run.getFillWidth());
   }

   @Test
   void theFillWidthStaysWithinTheBar() {
      assertEquals(96, ResolvedRun.progress(F12, FILL, 0, 0, 96, 8, TRACK, 120).getFillWidth());
      assertEquals(0, ResolvedRun.progress(F12, FILL, 0, 0, 96, 8, TRACK, -5).getFillWidth());
      assertEquals(0, ResolvedRun.progress(F12, FILL, 0, 0, 96, 8, TRACK, 0).getFillWidth());
      assertEquals(96, ResolvedRun.progress(F12, FILL, 0, 0, 96, 8, TRACK, 96).getFillWidth());
   }

   @Test
   void otherRunsWriteNoBarFields() {
      KeySwatch swatch = new KeySwatch() {
         @Override
         public int width(int height) {
            return height;
         }

         @Override
         public void paint(java.awt.Graphics2D g, int x, int y, int height) {
         }

         @Override
         public String svg(int height) {
            return "<svg/>";
         }
      };
      ResolvedRun[] runs = {
         new ResolvedRun("A", F12, Color.BLACK, 0, 0, 5, 14, 10),
         ResolvedRun.symbol(SymbolShape.UP, F12, Color.BLACK, 13, 2, 8),
         ResolvedRun.info(SymbolShape.INFO, F12, Color.BLACK, 5, 2, 8, "About it", "Revenue"),
         ResolvedRun.badge("OK", F12, Color.BLACK, 18, 0, 22, 20, 10,
                           new ResolvedBadge(new Color(0xe0f5f3), 10, 6, 3, 14, null)),
         ResolvedRun.key(F12, Color.BLACK, 4, 0, 60, 14, 10,
                         List.of(new ResolvedKeyEntry("Net", 13, 0, 3, 9, 9, swatch)), null, 0) };

      for(ResolvedRun run : runs) {
         JsonNode json = server.valueToTree(run);
         assertFalse(json.has("trackColor"), json.toString());
         assertFalse(json.has("fillWidth"), json.toString());
         assertNull(run.getAwtTrack());
         assertNull(run.getFillWidth());
         assertNotEquals("progress", run.getKind());
      }
   }

   @Test
   void aProgressRunSurvivesJavaSerialization() throws Exception {
      ResolvedRun run = ResolvedRun.progress(F12, FILL, 27, 4, 273, 8, TRACK, 197);
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();

      try(ObjectOutputStream out = new ObjectOutputStream(bytes)) {
         out.writeObject(run);
      }

      ResolvedRun copy;

      try(ObjectInputStream in = new ObjectInputStream(
         new ByteArrayInputStream(bytes.toByteArray())))
      {
         copy = (ResolvedRun) in.readObject();
      }

      assertEquals(server.valueToTree(run), server.valueToTree(copy));
   }

   @Test
   void noValueTargetPairPutsANonFiniteNumberInTheJson() throws Exception {
      Object[] values = {
         null, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, "abc", "", -20,
         0, 36, 72, 100, 104, 120, 1e308, 4.9e-324 };
      Object[] targets = {
         null, Double.NaN, Double.POSITIVE_INFINITY, "abc", "", -5, -0.0, 0, 1e-300, 100, 1e308 };
      ObjectMapper strict = new ObjectMapper();
      int pairs = 0;

      for(Object value : values) {
         for(Object target : targets) {
            String name = value + " / " + target;
            ProgressRun bar = new ProgressRun("r1", "$(v)", "$(t)");
            bar.getValue().setRValue(value);
            bar.getTarget().setRValue(target);
            Double ratio = bar.ratio();
            double fraction = bar.fraction();
            Object driver = bar.getDriverValue();

            assertTrue(ratio == null || Double.isFinite(ratio) && Double.isFinite(ratio * 100),
                       name);
            assertTrue(fraction >= 0 && fraction <= 1, name);
            assertEquals(ratio, driver, name);
            assertFalse(bar.isHidden(), name);
            bar.setHideWhenEmpty(true);
            assertEquals(ratio == null, bar.isHidden(), name);

            if(ratio == null) {
               assertEquals(0, fraction, name);
            }

            ProgressBar shape = new ProgressBar(0, 40, 8, TRACK, fraction);
            int width = 96;
            int fillWidth = (int) Math.round(width * shape.fraction());
            ResolvedRun run = ResolvedRun.progress(F12, FILL, 0, 4, width, shape.height(),
                                                   shape.track(), fillWidth);
            String text = server.writeValueAsString(List.of(run, Map.of("driver", ratio == null ?
               "missing" : ratio)));

            assertFalse(text.contains("NaN"), name + ": " + text);
            assertFalse(text.contains("Infinity"), name + ": " + text);
            JsonNode json = strict.readTree(text).get(0);
            int fill = json.get("fillWidth").asInt();
            assertTrue(fill >= 0 && fill <= width, name);

            if(ratio == null) {
               assertEquals(0, fill, name);
            }

            pairs++;
         }
      }

      assertEquals(165, pairs);
   }

   @Test
   void knownPairsGiveTheirFill() {
      // value, target, fill of a 96 px bar
      Object[][] rows = {
         { 72, 100, 69 }, { 0, 100, 0 }, { 50, 100, 48 }, { 100, 100, 96 }, { 120, 100, 96 },
         { -20, 100, 0 }, { 72, 0, 0 }, { 72, -5, 0 }, { "abc", 100, 0 },
         { 2304000, 3200000, 69 } };

      for(Object[] row : rows) {
         ProgressRun bar = new ProgressRun("r1", "$(v)", "$(t)");
         bar.getValue().setRValue(row[0]);
         bar.getTarget().setRValue(row[1]);
         ProgressBar shape = new ProgressBar(0, 40, 8, TRACK, bar.fraction());
         int fill = (int) Math.round(96 * shape.fraction());
         assertEquals(row[2], ResolvedRun.progress(F12, FILL, 0, 0, 96, 8, TRACK, fill)
            .getFillWidth(), row[0] + " / " + row[1]);
      }
   }

   @Test
   void runKindsKeepTheirOrder() {
      assertEquals(List.of(RunKind.TEXT, RunKind.SYMBOL, RunKind.BADGE, RunKind.KEY,
                           RunKind.PROGRESS, RunKind.ICON, RunKind.TREND),
                   List.of(RunKind.values()));
   }

   @Test
   void theTargetFieldIsAppended() {
      RichTitleFinding.Field[] fields = RichTitleFinding.Field.values();
      assertEquals(List.of("FONT", "VALUE", "NULL_TEXT", "STATE_WORD", "TOOLTIP", "DRIVER",
                           "LEADING_DRIVER", "RULE", "TARGET"),
                   Arrays.stream(fields).map(Enum::name).toList());
      JsonNode json = server.valueToTree(
         RichTitleFinding.script(RichTitleFinding.Field.TARGET, "Target is not defined"));
      assertEquals("SCRIPT", json.get("kind").asText());
      assertEquals("TARGET", json.get("field").asText());
      assertEquals("Target is not defined", json.get("message").asText());
   }

   private static Set<String> fields(JsonNode node) {
      Set<String> names = new HashSet<>();
      node.fieldNames().forEachRemaining(names::add);
      return names;
   }
}
