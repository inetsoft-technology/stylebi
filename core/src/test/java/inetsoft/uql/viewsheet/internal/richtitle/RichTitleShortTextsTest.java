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

import java.awt.Color;
import java.awt.Font;
import java.io.*;
import java.util.*;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A label that gives way in steps, beside labels that are cut anywhere. A character is 5 pixels.
 */
@Tag("core")
class RichTitleShortTextsTest {
   private static final Font F10 = new Font("Dialog", Font.PLAIN, 10);

   private final RichTitle title = new RichTitle();
   private final Map<String, RunContent> content = new HashMap<>();

   private TitleCell cell(int maxLines) {
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.setMaxLines(maxLines);
      title.getCells().add(cell);
      return cell;
   }

   private void run(TitleCell cell, String text, ShortTexts texts) {
      String id = "r" + content.size();
      cell.getRuns().add(new TextRun(id, text));
      content.put(id, RunContent.label(text, F10, Color.BLACK, texts));
   }

   private List<String> lines(int width) {
      return RichTitleLayout.layout(title, content, width, new FakeTextMeasurer()).getCells()
         .stream().flatMap(cell -> cell.getLines().stream())
         .map(line -> line.getRuns().stream().map(ResolvedRun::getText)
            .collect(Collectors.joining("|")))
         .collect(Collectors.toList());
   }

   @Test
   void aStepThatIsNotNarrowerIsSkipped() {
      run(cell(1), "at 50,000 now", new ShortTexts(
         "at 50,000 now", List.of("at 50 thousand", "now"), false, List.of()));
      assertEquals(List.of("at 50,000 now"), lines(65));
      assertEquals(List.of("now"), lines(64));
      assertEquals(List.of("now"), lines(15));
      assertEquals(List.of(""), lines(14));
   }

   @Test
   void aLabelBesideOneWithStepsIsCutAsBefore() {
      TitleCell cell = cell(1);
      run(cell, "Sales 2,500 ", null);
      run(cell, "of 9,000", new ShortTexts("of 9,000", List.of("of 9K"), false, List.of()));
      assertEquals(List.of("Sales 2,500 |of 9K"), lines(99));
      assertEquals(List.of("Sales 2,500 "), lines(84));
      assertEquals(List.of("Sales 2\u2026"), lines(40));
   }

   @Test
   void aWordWiderThanTheLineStaysInOnePiece() {
      ShortTexts texts = new ShortTexts("goal50,000of82%", List.of("goalof82%"), false, List.of());
      run(cell(2), texts.text(), texts);
      assertEquals(List.of("goalof82%"), lines(50));

      content.put("r0", new RunContent(texts.text(), F10, Color.BLACK));
      assertEquals(List.of("goal50,000", "of82%"), lines(50));
   }

   /** A space inside a number is no break, also where both lines would fit. */
   @Test
   void aNumberWithSpacesStaysInOnePiece() {
      ShortTexts texts = new ShortTexts("of 9 000 USD", List.of("of 9K"), false, List.of(2));
      run(cell(2), texts.text(), texts);
      assertEquals(List.of("of", "9 000 USD"), lines(45));
      assertEquals(List.of("of 9K"), lines(40));

      content.put("r0", new RunContent(texts.text(), F10, Color.BLACK));
      assertEquals(List.of("of 9", "000 USD"), lines(40), "premise");
   }

   @Test
   void aBreakBetweenLabelsKeepsTheSteps() {
      TitleCell cell = cell(2);
      run(cell, "Revenue ", null);
      run(cell, "vs 9,000", new ShortTexts("vs 9,000", List.of("vs 9K", "vs"), true, List.of(2)));
      assertEquals(List.of("Revenue", "vs 9K"), lines(35));
      assertEquals(List.of("Reven", "ue |vs"), lines(25));
   }

   /** Else the words before the break would read on with the value. */
   @Test
   void aBreakThatWouldLoseTheNumberIsNotTaken() {
      TitleCell cell = cell(2);
      run(cell, "of 9,000.00", new ShortTexts(
         "of 9,000.00", List.of("of 9K"), false, List.of(2)));
      TextRun value = new TextRun("value", "7");
      value.setValueRun(true);
      cell.getRuns().add(value);
      content.put("value", RunContent.value("7", null, F10, Color.BLACK, 10));
      assertEquals(List.of("of", "9,000.00|7"), lines(45));
      assertEquals(List.of("of 9K|7"), lines(44));
   }

   @Test
   void aPieceWithoutItsLastSpaceIsNotCut() {
      TitleCell cell = cell(2);
      run(cell, "of 9,000 ", new ShortTexts("of 9,000 ", List.of("of 9K"), false, List.of(2)));
      run(cell, "today", null);
      ((TextRun) cell.getRuns().get(1)).setSpaceBefore(true);
      assertEquals(List.of("of 9,000", "today"), lines(40));
      assertEquals(List.of("of 9K"), lines(35));
   }

   @Test
   void aRuntimeTitleWithStepsIsSerializable() throws Exception {
      ShortTexts texts = new ShortTexts("of 9,000", List.of("of 9K"), true, List.of(2));
      run(cell(1), "of 9,000", null);
      ((TextRun) title.getRun("r0")).setShortTexts(texts);
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();

      try(ObjectOutputStream out = new ObjectOutputStream(bytes)) {
         out.writeObject(title);
      }

      try(ObjectInputStream in = new ObjectInputStream(
         new ByteArrayInputStream(bytes.toByteArray())))
      {
         assertEquals(texts, ((TextRun) ((RichTitle) in.readObject()).getRun("r0"))
            .getShortTexts());
      }
   }

   /** The layout is kept per content. */
   @Test
   void theStepsAreContent() {
      ShortTexts texts = new ShortTexts("of 9,000", List.of("of 9K"), false, List.of());
      RunContent content = RunContent.label("of 9,000", F10, Color.BLACK, texts);
      assertNotEquals(content, new RunContent("of 9,000", F10, Color.BLACK));
      assertEquals(content, RunContent.label("of 9,000", F10, Color.BLACK, new ShortTexts(
         "of 9,000", List.of("of 9K"), false, List.of())));
   }
}
