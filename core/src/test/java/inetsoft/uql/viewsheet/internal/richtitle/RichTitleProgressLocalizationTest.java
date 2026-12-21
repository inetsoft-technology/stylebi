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
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.ViewsheetInfo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The text IDs of a progress run: only its missing text is translatable.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleProgressLocalizationTest {
   @Test
   void theMissingTextTranslatesAsATextRunsDoes() {
      ProgressRun bar = new ProgressRun("p", "72", "0");
      bar.setNullText("No quota set");
      TextRun text = new TextRun("t", "=x");
      text.setNullText("No quota set");
      RunTranslator tr = Map.of("NullText.p", "Kein Ziel", "NullText.t", "Kein Ziel")::get;

      assertEquals("Kein Ziel", RichTitleLocalization.nullText(bar, tr));
      assertEquals(RichTitleLocalization.nullText(text, tr), RichTitleLocalization.nullText(bar, tr));
      assertEquals("No quota set", RichTitleLocalization.nullText(bar, RunTranslator.NONE));
      assertEquals(RichTitleLocalization.nullText(text, RunTranslator.NONE),
                   RichTitleLocalization.nullText(bar, RunTranslator.NONE));
      assertEquals("\u2014", RichTitleLocalization.nullText(new ProgressRun("q", "1", "0"),
                                                            RunTranslator.NONE));
      assertEquals("No quota set", RichTitleLocalization.nullText(
         bar, Map.of("NullText.other", "x")::get), "another run's ID does not apply");
   }

   @Test
   void aCustomMissingTextIsARow() {
      ProgressRun bar = new ProgressRun("p", "=Text1.value", "$(goal)");
      bar.setNullText("No  quota\nset");
      TextRun text = new TextRun("t", "=x");
      text.setNullText("n/a");
      RichTitle title = grid(1, 1);
      add(title, 0, 0, new TextRun("a", "Quota"), bar, text);

      assertEquals(List.of(
         new RichTitleLocalization.Row("Run.a", "Title: Quota", "Quota"),
         new RichTitleLocalization.Row("NullText.p", "Title no-data text: No quota set",
                                       "No quota set"),
         new RichTitleLocalization.Row("NullText.t", "Title no-data text: n/a", "n/a")),
                   RichTitleLocalization.rows(title));
      assertEquals(Set.of("Run.a", "NullText.p", "NullText.t"),
                   RichTitleLocalization.children(title));
   }

   @Test
   void aBarDrawsNoTextSoItsLiteralsAreNoRows() {
      ProgressRun literal = new ProgressRun("p", "72", "100");
      ProgressRun blank = new ProgressRun("q", "72", "100");
      blank.setNullText("   ");
      ProgressRun emptied = new ProgressRun("r", "72", "100");
      emptied.setNullText("");
      ProgressRun dash = new ProgressRun("s", "72", "100");
      dash.setNullText(TextRun.DEFAULT_NULL_TEXT);
      RichTitle title = grid(1, 1);
      add(title, 0, 0, literal, blank, emptied, dash);

      assertTrue(RichTitleLocalization.rows(title).isEmpty(), RichTitleLocalization.rows(title)
         .toString());
   }

   @Test
   void theRowsKeepTheReadingOrder() {
      ProgressRun first = new ProgressRun("p", "72", "100");
      first.setNullText("none yet");
      ProgressRun second = new ProgressRun("q", "36", "100");
      second.setNullText("no target");
      RichTitle title = grid(2, 2);
      add(title, 1, 0, second);
      add(title, 0, 1, new TextRun("b", "Target"));
      add(title, 0, 0, first);

      List<String> children = new ArrayList<>();

      for(RichTitleLocalization.Row row : RichTitleLocalization.rows(title)) {
         children.add(row.child());
      }

      assertEquals(List.of("NullText.p", "Run.b", "NullText.q"), children);
   }

   @Test
   void aBarBeforeAnInfoAddsNothingToItsLabel() {
      SymbolRun info = new SymbolRun("i", SymbolShape.INFO);
      info.setTooltipValue("This quarter");
      RichTitle title = grid(1, 1);
      add(title, 0, 0, new TextRun("a", "Quota"), new ProgressRun("p", "72", "100"), info);

      List<RichTitleLocalization.Row> rows = RichTitleLocalization.rows(title);
      assertEquals("Title info: Quota", rows.get(rows.size() - 1).label());
   }

   @Test
   void pruneKeepsALiveMissingTextAndDropsAReturnedDefault() {
      ProgressRun bar = new ProgressRun("p", "72", "100");
      bar.setNullText("No quota set");
      RichTitle title = grid(1, 1);
      add(title, 0, 0, bar);
      Viewsheet vs = new Viewsheet();
      ViewsheetInfo info = vs.getViewsheetInfo();
      info.setLocalID("Chart1^_^NullText.p", "id");

      RichTitleLocalization.prune(vs, "Chart1", title);
      assertEquals(Set.of("Chart1^_^NullText.p"),
                   new HashSet<>(Arrays.asList(info.getLocalComponents())));

      bar.setNullText(null);
      RichTitleLocalization.prune(vs, "Chart1", title);
      assertEquals(0, info.getLocalComponents().length);
   }

   private static void add(RichTitle title, int row, int col, TitleRun... runs) {
      TitleCell cell = new TitleCell(row, col);
      cell.getRuns().addAll(Arrays.asList(runs));
      title.getCells().add(cell);
   }

   private static RichTitle grid(int columns, int rows) {
      RichTitle title = new RichTitle();

      for(int c = 0; c < columns; c++) {
         title.getColumns().add(new TitleColumn(TitleColumn.Width.AUTO, TitleColumn.Align.START));
      }

      for(int r = 0; r < rows; r++) {
         title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      }

      return title;
   }
}
