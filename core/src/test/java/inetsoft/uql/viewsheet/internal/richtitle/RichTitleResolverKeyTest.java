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

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleResolverKeyTest {
   private static final class Swatch implements KeySwatch {
      @Override
      public int width(int height) {
         return height;
      }

      @Override
      public void paint(Graphics2D g, int x, int y, int height) {
      }

      @Override
      public String svg(int height) {
         return null;
      }
   }

   private static final class Keys implements KeyEntries {
      Keys(int total, String... labels) {
         this.total = total;
         this.entries = java.util.Arrays.stream(labels)
            .map(l -> new KeyEntry(l, new Swatch())).toList();
      }

      @Override
      public List<KeyEntry> entries() {
         return entries;
      }

      @Override
      public int total() {
         return total;
      }

      @Override
      public int entryGap() {
         return 12;
      }

      @Override
      public boolean equals(Object obj) {
         if(!(obj instanceof Keys)) {
            return false;
         }

         Keys k = (Keys) obj;
         return total == k.total && labels().equals(k.labels());
      }

      @Override
      public int hashCode() {
         return java.util.Objects.hash(total, labels());
      }

      private List<String> labels() {
         return entries.stream().map(KeyEntry::label).toList();
      }

      private final int total;
      private final List<KeyEntry> entries;
   }

   private static RichTitle title(KeyRun run) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(run);
      title.getCells().add(cell);
      return title;
   }

   private static RunContent key(KeyRun run, boolean dark, KeyEntries keys, VSCompositeFormat f) {
      return RichTitleResolver.content(title(run), f, dark, SeriesColors.NONE, keys, false,
                                       RunTranslator.NONE).get("k");
   }

   private static RunContent key(KeyRun run, boolean dark) {
      return key(run, dark, KeyEntries.NONE, new VSCompositeFormat());
   }

   @Test
   void keyContentCarriesTheEntries() {
      Keys keys = new Keys(2, "East", "West");
      RunContent c = key(new KeyRun("k"), false, keys, new VSCompositeFormat());
      assertEquals(RunKind.KEY, c.getKind());
      assertSame(keys, c.getKeys());
      assertEquals("+{0} more", c.getMore());
   }

   @Test
   void keyLabelTakesTheMutedInk() {
      assertEquals(Tone.MUTED.ink(false), key(new KeyRun("k"), false).getColor());

      KeyRun fixed = new KeyRun("k");
      fixed.setForeground(RunColor.fixed(Color.RED));
      assertEquals(Color.RED, key(fixed, false).getColor());

      KeyRun series = new KeyRun("k");
      series.setForeground(RunColor.series(SeriesKey.value("Region", "West")));
      assertEquals(Tone.MUTED.ink(false), key(series, false).getColor());
   }

   @Test
   void keyLabelTakesTheDarkMutedInk() {
      assertEquals(Tone.MUTED.ink(true), key(new KeyRun("k"), true).getColor());
   }

   @Test
   void keyFontFollowsTheRunFont() {
      KeyRun run = new KeyRun("k");
      run.setFont(new Font("Roboto", Font.PLAIN, 10));
      assertEquals(new Font("Roboto", Font.PLAIN, 10), key(run, false).getFont());

      VSCompositeFormat f = new VSCompositeFormat();
      Font titleFont = new Font("Roboto", Font.BOLD, 14);
      f.getUserDefinedFormat().setFont(titleFont);
      assertEquals(titleFont, key(new KeyRun("k"), false, KeyEntries.NONE, f).getFont());
   }

   @Test
   void keyWithoutEntriesStillHasContent() {
      RunContent c = key(new KeyRun("k"), false);
      assertNotNull(c);
      assertEquals(RunKind.KEY, c.getKind());
      assertTrue(c.getKeys().entries().isEmpty());
   }

   @Test
   void contentEqualityFollowsTheEntries() {
      Font font = new Font("Roboto", Font.PLAIN, 10);
      RunContent a = RunContent.key(font, Color.GRAY, new Keys(2, "East", "West"), "m");
      assertEquals(a, RunContent.key(font, Color.GRAY, new Keys(2, "East", "West"), "m"));
      assertEquals(a.hashCode(),
                   RunContent.key(font, Color.GRAY, new Keys(2, "East", "West"), "m").hashCode());
      assertNotEquals(a, RunContent.key(font, Color.GRAY, new Keys(2, "East", "North"), "m"));
      assertNotEquals(a, RunContent.key(font, Color.GRAY, new Keys(3, "East", "West"), "m"));
   }

   @Test
   void titleWithoutKeyIgnoresKeys() throws Exception {
      VSCompositeFormat f = new VSCompositeFormat();

      for(String name : new String[] { "A", "B", "C", "D" }) {
         RichTitle title = RichTitleFixtures.pattern(name);
         Map<String, RunContent> without = RichTitleResolver.content(title, f, false);
         Map<String, RunContent> with = RichTitleResolver.content(
            title, f, false, SeriesColors.NONE, new Keys(1, "East"), false, RunTranslator.NONE);
         assertEquals(without, with, name);
      }
   }
}
