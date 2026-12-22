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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The one-line text of a rich title with a progress run: the bar adds no word, and the words
 * either side of it are set off by one space, as by a dot.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleProgressTextTest {
   @Test
   void theBarAddsNoWordAndSetsItsNeighboursOffByOneSpace() {
      RichTitle quota = quota(bar("72", "100"));

      assertEquals("Quota attainment 72% Target $3.2M", flat(quota));
      assertEquals("Quota attainment 72% Target $3.2M", RichTitleText.plainValue(
         quota, new VSCompositeFormat()));
   }

   @Test
   void noWordComesFromTheBarInAnyState() {
      ProgressRun missing = bar("72", "0");
      missing.setNullText("No quota set");
      ProgressRun over = bar("118", "100");
      ProgressRun empty = bar("", "");

      for(ProgressRun run : new ProgressRun[] { missing, over, empty, bar("72", "100") }) {
         String text = flat(quota(run));
         assertEquals("Quota attainment 72% Target $3.2M", text);
         assertFalse(text.contains("of target"), text);
         assertFalse(text.contains("No quota set"), text);
         assertFalse(text.contains("\u2014"), text);
         assertFalse(text.contains("118"), text);
      }
   }

   @Test
   void neighboursAreJoinedByExactlyOneSpace() {
      TextRun flagged = new TextRun("c", "Target");
      flagged.setSpaceBefore(true);
      TitleRun[][] lines = {
         { new TextRun("a", "72%"), bar("72", "100"), new TextRun("c", "Target") },
         { new TextRun("a", "72% "), bar("72", "100"), new TextRun("c", "Target") },
         { new TextRun("a", "72%"), bar("72", "100"), new TextRun("c", " Target") },
         { new TextRun("a", "72%"), bar("72", "100"), flagged },
         { new TextRun("a", "72%"), bar("72", "100"), bar("36", "100"),
           new TextRun("c", "Target") },
      };

      for(TitleRun[] line : lines) {
         assertEquals("72% Target", flat(title(line)), Arrays.toString(line));
      }
   }

   @Test
   void theBarSeparatesWordsAsADotDoes() {
      String[][] neighbours = { { "72%", "Target" }, { "72% ", "Target" }, { "72%", " Target" },
                                { "72% ", " Target" }, { "", "Target" }, { "72%", "" } };

      for(String[] pair : neighbours) {
         String withBar = flat(title(new TextRun("a", pair[0]), bar("72", "100"),
                                     new TextRun("c", pair[1])));
         String withDot = flat(title(new TextRun("a", pair[0]),
                                     new SymbolRun("d", SymbolShape.DOT),
                                     new TextRun("c", pair[1])));
         assertEquals(withDot, withBar, "'" + pair[0] + "' / '" + pair[1] + "'");
      }
   }

   @Test
   void theAuthorsOwnSpacesAreKeptAsWritten() {
      String withBar = flat(title(new TextRun("a", "72% "), bar("72", "100"),
                                  new TextRun("c", " Target")));
      String without = flat(title(new TextRun("a", "72% "), new TextRun("c", " Target")));

      assertEquals(without, withBar, "the bar adds no space and takes none away");
   }

   @Test
   void aBarAtALinesEndOrStartAddsNoSpace() {
      assertEquals("72%", flat(title(new TextRun("a", "72%"), bar("72", "100"))));
      assertEquals("Target", flat(title(bar("72", "100"), new TextRun("c", "Target"))));
   }

   @Test
   void aTitleWithOnlyABarIsAnEmptyTitle() {
      RichTitle onlyBar = title(bar("72", "100"));
      RichTitle empty = new RichTitle();

      assertNull(flat(onlyBar));
      assertEquals(flat(empty), flat(onlyBar));
      assertEquals(RichTitleText.plainValue(empty, new VSCompositeFormat()),
                   RichTitleText.plainValue(onlyBar, new VSCompositeFormat()));
   }

   @Test
   void aCellWithOnlyABarAddsNoSeparator() {
      RichTitle title = title(new TextRun("a", "Quota"));
      title.getColumns().add(new TitleColumn(TitleColumn.Width.AUTO, TitleColumn.Align.START));
      TitleCell cell = new TitleCell(0, 1);
      cell.getRuns().add(bar("72", "100"));
      title.getCells().add(cell);

      assertEquals("Quota", flat(title));
   }

   @Test
   void aHiddenBarIsAsIfDeleted() {
      ProgressRun hidden = bar("72", "0");
      hidden.setHideWhenEmpty(true);

      assertEquals(flat(title(new TextRun("a", "72%"), new TextRun("c", "Target"))),
                   flat(title(new TextRun("a", "72%"), hidden, new TextRun("c", "Target"))));
   }

   @Test
   void anInfoLabelHasNoWordFromTheBar() {
      SymbolRun info = new SymbolRun("i", SymbolShape.INFO);
      info.setTooltipValue("This quarter");
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().addAll(List.of(new TextRun("a", "Quota"), bar("72", "100"), info));

      assertEquals("Quota", RichTitleText.infoLabel(cell, info, new VSCompositeFormat()));
   }

   @Test
   void theTextWithoutTheBarIsUnchanged() {
      RichTitle quota = quota(bar("72", "100"));
      RichTitle without = quota.clone();
      without.getCells().get(0).getRuns().removeIf(run -> run instanceof ProgressRun);

      assertEquals("Quota attainment 72%Target $3.2M", flat(without),
                   "premise: without the bar the runs are glued as written");
   }

   // line 1 "Quota attainment"; line 2 "72%", the bar, "Target $3.2M"
   private static RichTitle quota(ProgressRun bar) {
      TextRun percent = new TextRun("b", "72%");
      percent.setBreakBefore(true);
      return title(new TextRun("a", "Quota attainment"), percent, bar,
                   new TextRun("c", "Target $3.2M"));
   }

   private static String flat(RichTitle title) {
      return RichTitleText.flatten(title, new VSCompositeFormat());
   }

   private static ProgressRun bar(String value, String target) {
      return new ProgressRun("p" + (++ids), value, target);
   }

   private static RichTitle title(TitleRun... runs) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().addAll(new ArrayList<>(Arrays.asList(runs)));
      title.getCells().add(cell);
      return title;
   }

   private static int ids;
}
