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
import inetsoft.report.StyleFont;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.Font;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@Tag("core")
class ResolvedRunJsonTest {
   private static final Font F10 = new Font("Dialog", Font.PLAIN, 10);
   private static final Color PILL = new Color(0xe0f5f3);
   private final ObjectMapper mapper = new ObjectMapper();

   private static Set<String> fields(JsonNode node) {
      Set<String> names = new HashSet<>();
      node.fieldNames().forEachRemaining(names::add);
      return names;
   }

   @Test
   void aTextRunsJsonGainsNoFields() {
      JsonNode json = mapper.valueToTree(new ResolvedRun("A", F10, Color.BLACK, 0, 0, 5, 14, 10));
      assertEquals(Set.of("text", "x", "top", "width", "height", "ascent", "cssFont", "color"),
                   fields(json));
   }

   @Test
   void symbolAndBadgeCarryTheirParts() {
      JsonNode symbol = mapper.valueToTree(
         ResolvedRun.symbol(SymbolShape.UP, F10, Color.BLACK, 13, 2, 8));
      assertEquals("symbol", symbol.get("kind").asText());
      assertEquals(SymbolShape.UP.svgPath(), symbol.get("path").asText());
      assertEquals(8, symbol.get("width").asInt());
      assertEquals(8, symbol.get("height").asInt());
      assertEquals(0, symbol.get("ascent").asInt());
      assertFalse(symbol.has("badge"));

      JsonNode plain = mapper.valueToTree(
         ResolvedRun.badge("OK", F10, Color.BLACK, 18, 0, 22, 20, 10,
                           new ResolvedBadge(PILL, 10, 6, 3, 14, null)));
      assertEquals("badge", plain.get("kind").asText());
      assertEquals("OK", plain.get("text").asText());
      assertFalse(plain.has("path"));
      JsonNode parts = plain.get("badge");
      assertEquals("#e0f5f3", parts.get("background").asText());
      assertEquals(10, parts.get("radius").asInt());
      assertEquals(6, parts.get("textX").asInt());
      assertEquals(3, parts.get("textTop").asInt());
      assertEquals(14, parts.get("textHeight").asInt());
      assertFalse(parts.has("symbol"));

      ResolvedRun lead = ResolvedRun.symbol(SymbolShape.DOWN, F10, Color.BLACK, 6, 5, 8);
      JsonNode led = mapper.valueToTree(
         ResolvedRun.badge("OK", F10, Color.BLACK, 0, 0, 33, 20, 10,
                           new ResolvedBadge(PILL, 10, 17, 3, 14, lead)));
      JsonNode leading = led.get("badge").get("symbol");
      assertEquals("symbol", leading.get("kind").asText());
      assertEquals(SymbolShape.DOWN.svgPath(), leading.get("path").asText());
      assertEquals(6, leading.get("x").asInt());
      assertEquals(5, leading.get("top").asInt());
      assertEquals(8, leading.get("width").asInt());
   }

   @Test
   void anInfoRunWritesTooltipAndLabel() {
      JsonNode json = mapper.valueToTree(
         ResolvedRun.info(SymbolShape.INFO, F10, Color.BLACK, 5, 2, 8, "About it", "Revenue"));
      assertEquals("symbol", json.get("kind").asText());
      assertEquals(SymbolShape.INFO.svgPath(), json.get("path").asText());
      assertEquals("About it", json.get("tooltip").asText());
      assertEquals("Revenue", json.get("label").asText());
      JsonNode bare = mapper.valueToTree(
         ResolvedRun.info(SymbolShape.INFO, F10, Color.BLACK, 5, 2, 8, "About it", null));
      assertFalse(bare.has("label"));
   }

   @Test
   void decoration() {
      Font under = new StyleFont("SansSerif", Font.PLAIN | StyleFont.UNDERLINE, 12);
      Font strike = new StyleFont("SansSerif", Font.PLAIN | StyleFont.STRIKETHROUGH, 12);
      Font both = new StyleFont("SansSerif",
                                Font.PLAIN | StyleFont.UNDERLINE | StyleFont.STRIKETHROUGH, 12);
      assertEquals("underline", decorationOf(under));
      assertEquals("line-through", decorationOf(strike));
      assertEquals("underline line-through", decorationOf(both));
      JsonNode plain = mapper.valueToTree(new ResolvedRun("A", F10, Color.BLACK, 0, 0, 5, 14, 10));
      assertFalse(plain.has("decoration"));
      JsonNode styled = mapper.valueToTree(
         new ResolvedRun("A", new StyleFont("SansSerif", Font.BOLD, 12), Color.BLACK, 0, 0, 5, 14,
                         10));
      assertFalse(styled.has("decoration"));
   }

   private String decorationOf(Font font) {
      JsonNode json = mapper.valueToTree(new ResolvedRun("A", font, Color.BLACK, 0, 0, 5, 14, 10));
      return json.get("decoration").asText();
   }

   @Test
   void otherRunsWriteNeither() {
      JsonNode text = mapper.valueToTree(new ResolvedRun("A", F10, Color.BLACK, 0, 0, 5, 14, 10));
      JsonNode symbol = mapper.valueToTree(
         ResolvedRun.symbol(SymbolShape.UP, F10, Color.BLACK, 13, 2, 8));
      JsonNode badge = mapper.valueToTree(
         ResolvedRun.badge("OK", F10, Color.BLACK, 18, 0, 22, 20, 10,
                           new ResolvedBadge(PILL, 10, 6, 3, 14, null)));

      for(JsonNode json : new JsonNode[] { text, symbol, badge }) {
         assertFalse(json.has("tooltip"));
         assertFalse(json.has("label"));
      }
   }

   @Test
   void keyRunSerializesItsEntries() {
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
            return "<svg height=\"" + height + "\"/>";
         }
      };
      ResolvedKeyEntry entry = new ResolvedKeyEntry("Net", 13, 0, 3, 18, 9, swatch);
      JsonNode json = mapper.valueToTree(
         ResolvedRun.key(F10, Color.BLACK, 4, 0, 60, 14, 10, java.util.List.of(entry),
                         "+2 more", 40));
      assertEquals("key", json.get("kind").asText());
      JsonNode e = json.get("entries").get(0);
      assertEquals("Net", e.get("label").asText());
      assertEquals("<svg height=\"9\"/>", e.get("swatch").asText(), "made at the swatch height");
      assertEquals(13, e.get("textX").asInt());
      assertFalse(e.has("keySwatch"));
      assertEquals("+2 more", json.get("more").asText());
      assertEquals(40, json.get("moreX").asInt());
   }

   private static KeySwatch plainSwatch() {
      return new KeySwatch() {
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
   }

   @Test
   void oneLineKeyJsonHasNoTops() {
      KeySwatch swatch = plainSwatch();
      JsonNode run = mapper.valueToTree(ResolvedRun.key(F10, Color.BLACK, 0, 0, 60, 14, 10,
         java.util.List.of(new ResolvedKeyEntry("Net", 13, 0, 3, 9, 9, swatch)), "+1 more", 30));
      assertFalse(run.has("moreTop"));
      assertFalse(run.get("entries").get(0).has("top"));
   }

   @Test
   void twoLineKeyJsonCarriesLineTwoTops() {
      KeySwatch swatch = plainSwatch();
      ResolvedKeyEntry two = new ResolvedKeyEntry("B", 13, 0, 19, 9, 9, 16, swatch);
      JsonNode run = mapper.valueToTree(ResolvedRun.key(F10, Color.BLACK, 0, 0, 60, 32, 10,
         java.util.List.of(two), "+1 more", 55, 16, 2));
      assertEquals(16, run.get("moreTop").asInt());
      assertEquals(16, run.get("entries").get(0).get("top").asInt());
   }

   @Test
   void otherRunsSerializeAsBefore() {
      JsonNode text = mapper.valueToTree(new ResolvedRun("A", F10, Color.BLACK, 0, 0, 5, 14, 10));
      JsonNode symbol = mapper.valueToTree(
         ResolvedRun.symbol(SymbolShape.UP, F10, Color.BLACK, 13, 2, 8));
      JsonNode badge = mapper.valueToTree(
         ResolvedRun.badge("OK", F10, Color.BLACK, 18, 0, 22, 20, 10,
                           new ResolvedBadge(PILL, 10, 6, 3, 14, null)));

      for(JsonNode json : new JsonNode[] { text, symbol, badge }) {
         assertFalse(json.has("entries"));
         assertFalse(json.has("more"));
         assertFalse(json.has("moreX"));
      }
   }

   @Test
   void keySwatchSurvivesJavaSerialization() throws Exception {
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
      ResolvedRun run = ResolvedRun.key(F10, Color.BLACK, 0, 0, 60, 14, 10,
         java.util.List.of(new ResolvedKeyEntry("Net", 13, 0, 3, 9, 9, swatch)), null, 0);
      java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();

      try(java.io.ObjectOutputStream out = new java.io.ObjectOutputStream(bytes)) {
         out.writeObject(run);
      }

      ResolvedRun copy;

      try(java.io.ObjectInputStream in = new java.io.ObjectInputStream(
         new java.io.ByteArrayInputStream(bytes.toByteArray())))
      {
         copy = (ResolvedRun) in.readObject();
      }

      assertEquals("<svg/>", copy.getEntries().get(0).getSwatch());
      assertEquals("<svg/>",
                   mapper.valueToTree(copy).get("entries").get(0).get("swatch").asText());
   }
}
