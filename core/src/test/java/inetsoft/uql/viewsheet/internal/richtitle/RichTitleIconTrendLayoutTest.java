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

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.awt.Font;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

import static inetsoft.uql.viewsheet.internal.richtitle.IconTrendTitle.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Where an icon and a trend stand on their line, and how an icon fits.
 */
@Tag("core")
class RichTitleIconTrendLayoutTest {
   private static final String ELLIPSIS = RichTitleLayout.ELLIPSIS;

   @Test
   void anIconIsCentredHalfwayUpTheCapitals() {
      // the capitals are 8.4 and 16.8 px tall
      for(boolean circle : new boolean[] { false, true }) {
         for(int size : new int[] { 12, 24 }) {
            Font font = new Font("Dialog", Font.PLAIN, size);
            IconTrendTitle title = new IconTrendTitle("F").cell(0, 0).icon(circle, font);
            ResolvedRichTitle resolved =
               (size == 12 ? title.text("Revenue") : title.largeText("Revenue")).layout(400);
            ResolvedLine line = resolved.getCells().get(0).getLines().get(0);
            ResolvedRun icon = line.getRuns().get(0);
            ResolvedRun text = line.getRuns().get(1);
            int box = circle ? 26 : 16;
            String at = "circle " + circle + ", " + size + " px";

            assertEquals(box, icon.getWidth(), at);
            assertEquals(box, icon.getHeight(), at);
            assertEquals(circle ? 2 : 1, icon.getShapes().size(), at);
            assertEquals(line.getAscent() - 0.35 * size, icon.getTop() + box / 2.0, 0.5, at);
            assertEquals(line.getAscent(), text.getTop() + text.getAscent(), at);
            assertEquals(box + size / 2, text.getX(), at + ": set off by half the font size");
            assertTrue(icon.getTop() >= 0 && icon.getTop() + box <= line.getHeight(), at);
         }
      }
   }

   @Test
   void aTrendStandsOnTheBaseline() {
      for(boolean large : new boolean[] { false, true }) {
         IconTrendTitle title = new IconTrendTitle("F").cell(0, 0);
         ResolvedLine line = (large ? title.largeText("Revenue") : title.text("Revenue"))
            .trend(80).text("Q3").layout(400).getCells().get(0).getLines().get(0);
         ResolvedRun trend = line.getRuns().get(1);

         assertEquals(32, line.getAscent());
         assertEquals(36, line.getHeight());
         assertEquals(0, trend.getTop());
         assertEquals(32, trend.getHeight());
         assertEquals((large ? 84 : 42) + 9, trend.getX(), "set off as a bar");
         assertEquals(trend.getX() + 80 + 9, line.getRuns().get(2).getX());
         assertEquals(32, line.getRuns().get(0).getTop() + line.getRuns().get(0).getAscent());
      }

      // a low one beside a large text
      ResolvedRun low = runs(new IconTrendTitle("F").cell(0, 0).largeText("Revenue").trend(80, 12)
                                .layout(400), "trend").get(0);
      assertEquals(24 - 12, low.getTop());
   }

   @Test
   void theShapesAreMadeForTheFinalWidth() {
      IconTrendTitle title = new IconTrendTitle("F").cell(0, 0).text("Revenue").trend(FILL);

      for(int width : new int[] { 91, 200, 400 }) {
         ResolvedRun trend = runs(title.layout(width), "trend").get(0);
         assertEquals(width - 51, trend.getWidth());
         double right = trend.getShapes().stream()
            .mapToDouble(shape -> shape.shape().getBounds2D().getMaxX()).max().orElseThrow();
         assertEquals(trend.getWidth(), right, 1, "the end dot is at the end");
      }
   }

   @Test
   void aFillTrendSharesTheRoomWithAFillBar() {
      ResolvedRichTitle title =
         new IconTrendTitle("F").cell(0, 0).text("MRR").bar(FILL).trend(FILL).layout(300);
      // 18 for the text and twice 9
      assertEquals(132, runs(title, "progress").get(0).getWidth());
      assertEquals(List.of(132), trends(title));

      title = new IconTrendTitle("F").cell(0, 0).text("MRR").trend(FILL).trend(FILL).layout(301);
      assertEquals(List.of(132, 133), trends(title), "the last takes the remainder");
      title = new IconTrendTitle("F").cell(0, 0).text("MRR").bar(FILL).trend(80).layout(300);
      assertEquals(List.of(80), trends(title));
      assertEquals(184, runs(title, "progress").get(0).getWidth());

      title = new IconTrendTitle("F").cell(0, 0).text("MRR").trend(FILL).layout(300, 40, 0, false);
      assertEquals(List.of(300 - 40 - 27), trends(title), "up to the lead");
   }

   @Test
   void theCellPlacesAnIconAndATrend() {
      IconTrendTitle title = new IconTrendTitle("F").cell(0, 0).largeText("Revenue").trend(80, 60)
         .cell(1, 0).icon(false).align(TitleColumn.Align.END, null)
         .cell(2, 0).trend(80).align(TitleColumn.Align.CENTER, null);
      ResolvedRichTitle resolved = title.layout(400);
      assertEquals(400 - 16, at(resolved, 1, 0).getLines().get(0).getX());
      assertEquals(160, at(resolved, 2, 0).getLines().get(0).getX());

      // beside a row of 100 px
      title = new IconTrendTitle("FA").cell(0, 0).trend(80, 96).text("a")
         .cell(0, 1).icon(false).align(null, TitleCell.VAlign.CENTER);
      assertEquals(100, title.layout(400).getContentHeight());
      assertEquals(42, at(title.layout(400), 0, 1).getLines().get(0).getTop());
   }

   @Test
   void aLineNeverEndsWithAnIcon() {
      IconTrendTitle title = new IconTrendTitle("F").cell(0, 0).text("Monthly").icon(false)
         .text("revenue of new customers").wrap();
      boolean broken = false;

      for(int width = 60; width < 230; width++) {
         List<ResolvedLine> lines = title.layout(width).getCells().get(0).getLines();

         if(lines.size() == 2) {
            List<ResolvedRun> one = lines.get(0).getRuns();
            assertNotEquals("icon", one.get(one.size() - 1).getKind(), "at " + width);
            broken |= "icon".equals(lines.get(1).getRuns().get(0).getKind());
         }
      }

      assertTrue(broken, "a line may break before one");
   }

   @Test
   void aLineBreaksBeforeOrAfterATrend() {
      List<ResolvedLine> lines = new IconTrendTitle("F").cell(0, 0).text("Revenue").trend(80)
         .wrap().layout(100).getCells().get(0).getLines();
      assertEquals(2, lines.size());
      assertEquals("trend", lines.get(1).getRuns().get(0).getKind());
      assertEquals(0, lines.get(1).getRuns().get(0).getX());

      lines = new IconTrendTitle("F").cell(0, 0).trend(80).text("Revenue").wrap()
         .layout(100).getCells().get(0).getLines();
      assertEquals(2, lines.size());
      assertEquals("trend", lines.get(0).getRuns().get(0).getKind());
      assertEquals("Revenue", lines.get(1).getRuns().get(0).getText());
   }

   @Test
   void anIconGoesWithTheLabelAfterIt() {
      IconTrendTitle title = new IconTrendTitle("F").cell(0, 0).text("MRR").icon(true).text("new");
      // 18, 6, 26, 6 and 18
      assertEquals(1, runs(title.layout(74), "icon").size());
      assertEquals("MRRn" + ELLIPSIS, text(title.layout(73), 0, 0));
      // 18, 6, 26, 6 and 12
      assertEquals(1, runs(title.layout(68), "icon").size());
      assertEquals("MRR", text(title.layout(67), 0, 0));
      assertEquals(0, runs(title.layout(67), "icon").size());

      for(int width = 1; width <= 74; width++) {
         ResolvedRichTitle resolved = title.layout(width);
         List<ResolvedRun> icons = runs(resolved, "icon");
         List<ResolvedRun> all = resolved.getCells().isEmpty() ? List.of() :
            resolved.getCells().get(0).getLines().get(0).getRuns();

         for(ResolvedRun icon : icons) {
            assertEquals(26, icon.getWidth(), "never a sliver");
            assertNotSame(icon, all.get(all.size() - 1), "never without its label, at " + width);
         }
      }
   }

   @Test
   void anIconAloneIsNothingLeftOfAValue() {
      IconTrendTitle title = new IconTrendTitle("A").cell(0, 0).icon(false).value();

      // 16 for the icon, 6 between and 36 for the least value
      assertEquals(1, runs(title.layout(58), "icon").size());

      for(int width = 1; width < 58; width++) {
         ResolvedRichTitle resolved = title.layout(width);
         String text = text(resolved, 0, 0);
         assertTrue(runs(resolved, "icon").isEmpty() || !text.isEmpty(),
                    "an icon alone at " + width);
      }

      assertEquals(ELLIPSIS, text(title.layout(20), 0, 0));
   }

   @Test
   void aRunAfterAnIconIsAsItIsAlone() {
      Map<String, UnaryOperator<IconTrendTitle>> kinds = Map.of(
         "value", IconTrendTitle::value, "small value", IconTrendTitle::smallValue,
         "badge", IconTrendTitle::badge, "bar", title -> title.bar(80),
         "Fill bar", title -> title.bar(FILL));

      kinds.forEach((kind, add) -> {
         // a Fill cell of a host that keeps its values whole, and an Auto cell
         // where a Fill bar takes a width of its own only in the Fill cell
         for(String column : kind.equals("Fill bar") ? List.of("F") : List.of("A", "F")) {
            for(boolean circle : new boolean[] { false, true }) {
               IconTrendTitle alone = add.apply(new IconTrendTitle(column).cell(0, 0));
               IconTrendTitle led =
                  add.apply(new IconTrendTitle(column).cell(0, 0).icon(circle));
               boolean without = false;

               for(int width = 1; width <= 200; width++) {
                  String at = kind + " in " + column + " at " + width;
                  List<ResolvedRun> own = all(alone.layout(width, 0, 0, true));
                  List<ResolvedRun> shown = all(led.layout(width, 0, 0, true));

                  if(shown.isEmpty() || !"icon".equals(shown.get(0).getKind())) {
                     assertEquals(forms(own, kind), forms(shown, kind), at);
                     without |= !shown.isEmpty();
                  }
                  else {
                     assertEquals(2, shown.size(), "an icon alone, " + at);
                  }
               }

               assertTrue(without, "premise: the icon goes first");
            }
         }
      });
   }

   private static List<ResolvedRun> all(ResolvedRichTitle title) {
      return title.getCells().stream().flatMap(cell -> cell.getLines().stream())
         .flatMap(line -> line.getRuns().stream()).toList();
   }

   // a value may stay as small or compact as it was beside the icon
   private static List<String> forms(List<ResolvedRun> runs, String kind) {
      return runs.stream().map(run -> !kind.endsWith("value") ?
         run.getText() + run.getWidth() :
         COMPACT.equals(run.getText()) ? VALUE : run.getText()).toList();
   }

   @Test
   void theLineKeepsATrendsHeightWhenTheIconBesideItGoes() {
      IconTrendTitle title = new IconTrendTitle("A").cell(0, 0).icon(false).badge()
         .trend(80, 60).cell(1, 0).text("a");
      ResolvedRichTitle whole = title.layout(400);
      assertEquals(List.of(80), trends(whole), "premise");
      int badge = runs(whole, "badge").get(0).getWidth();
      ResolvedRichTitle narrow = title.layout(badge);
      assertEquals(List.of(), trends(narrow));
      assertEquals(0, runs(narrow, "icon").size());
      assertEquals("On track", text(narrow, 0, 0));
      assertEquals(whole.getContentHeight(), narrow.getContentHeight());
      assertEquals(at(whole, 1, 0).getY(), at(narrow, 1, 0).getY());
      assertEquals(at(whole, 0, 0).getLines().get(0).getAscent(),
                   at(narrow, 0, 0).getLines().get(0).getAscent());
   }
}
