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
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Document;

import java.io.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleRunNameTest {
   @Test
   void unnamedRunsGetNamesByKindInReadingOrder() throws Exception {
      RichTitle title = RichTitleFixtures.pattern("gallery-s3.xml", "A");
      assertEquals(List.of("text1", "text2", "text3", "badge1", "text4", "text5"), names(title));

      title = RichTitleFixtures.pattern("gallery-s3.xml", "B");
      assertEquals(List.of("text1", "text2", "text3", "symbol1", "text4", "symbol2", "text5",
                           "symbol3", "text6", "text7"), names(title));

      title = title(new TextRun("a", "x"), new KeyRun("b"), new KeyRun("c"));
      assertEquals(List.of("text1", "legend1", "legend2"), names(title));

      title = title(new ProgressRun("a", "1", "2"), new TextRun("b", "x"),
                    new ProgressRun("c", "1", "2"));
      assertEquals(List.of("progress1", "text1", "progress2"), names(title));
   }

   @Test
   void readingOrderIsByPositionNotByStoredOrder() {
      RichTitle title = title();
      TitleCell late = cell(1, 0, new TextRun("r1", "second"));
      TitleCell early = cell(0, 0, new TextRun("r2", "first"));
      title.getCells().add(late);
      title.getCells().add(early);

      assertEquals("r2", title.getRunByName("text1").getId());
      assertEquals("r1", title.getRunByName("text2").getId());
   }

   @Test
   void everyLoadGivesTheSameNamesAndAnUnchangedXml() throws Exception {
      for(String file : new String[] { "gallery-s1.xml", "gallery-s3.xml" }) {
         for(String name : new String[] { "A", "B", "C", "D" }) {
            RichTitle first = RichTitleFixtures.pattern(file, name);
            RichTitle second = RichTitleFixtures.pattern(file, name);
            assertFalse(first.getRuns().isEmpty(), "premise: runs to name");
            assertEquals(names(first), names(second), file + " " + name);
            assertEquals(names(first), names(parse(xml(first))), "after a save");
            assertFalse(xml(first).contains(" name=\""), "defaults are not stored");
            assertEquals(first, second);
         }
      }
   }

   @Test
   void theTitleRunIsNamedTitle() {
      RichTitle title = title(new TextRun("r1", "x"), new TextRun("title", "Revenue"),
                              new TextRun("r2", "y"));
      assertEquals(List.of("text1", "title", "text2"), names(title));
   }

   @Test
   void anotherRunNamedTitleKeepsTheName() {
      TextRun other = named(new TextRun("r1", "x"), "title");
      RichTitle title = title(new TextRun("title", "Revenue"), other);
      assertEquals(List.of("text1", "title"), names(title));
      assertSame(other, title.getRunByName("title"));
   }

   @Test
   void aStoredNameIsNeverTakenByADefault() {
      RichTitle title = title(new TextRun("r1", "x"), named(new TextRun("r2", "y"), "text1"),
                              named(new BadgeRun("r3", "z"), "text2"), new TextRun("r4", "w"));
      assertEquals(List.of("text3", "text1", "text2", "text4"), names(title));
   }

   @Test
   void theFirstHolderOfADuplicateNameKeepsIt() {
      RichTitle title = title(named(new TextRun("r1", "x"), "delta"),
                              named(new BadgeRun("r2", "y"), "delta"));
      assertEquals(List.of("delta", "badge1"), names(title));
      assertEquals("r1", title.getRunByName("delta").getId());
   }

   @Test
   void lookupIsExact() {
      RichTitle title = title(named(new TextRun("r1", "x"), "delta"));
      assertNotNull(title.getRunByName("delta"));
      assertNull(title.getRunByName("Delta"));
      assertNull(title.getRunByName(" delta"));
      assertNull(title.getRunByName("r1"), "an id is no name");
      assertNull(title.getRunByName(null));
   }

   @Test
   void aNameIsTrimmedAndABlankOneIsNone() {
      TextRun run = named(new TextRun("r1", "x"), "  two words ");
      assertEquals("two words", run.getName());
      run.setName("  ");
      assertNull(run.getName());
      run.setName("a");
      run.setName(null);
      assertNull(run.getName());
   }

   @Test
   void namesOfEveryKindRoundTrip() throws Exception {
      String[] names = { "\u0394 profit", "\u58f2\u4e0a", "a \"b\"", "it's", "<x>&y", "]]>", "\u8fdb\u5ea6" };
      SymbolRun symbol = new SymbolRun("r3", SymbolShape.INFO);
      symbol.setTooltipValue("About");
      TitleRun[] runs = { new TextRun("r1", "x"), new BadgeRun("r2", "y"), symbol,
                          new KeyRun("r4"), new SymbolRun("r5", SymbolShape.DOT),
                          new TextRun("r6", "z"), new ProgressRun("r7", "1", "2") };

      for(int i = 0; i < runs.length; i++) {
         runs[i].setName(names[i]);
      }

      RichTitle title = title(runs);
      String xml = xml(title);
      RichTitle back = parse(xml);
      assertEquals(List.of(names), names(back));
      assertEquals(title, back);
      assertEquals(xml, xml(back));

      for(int i = 0; i < runs.length; i++) {
         assertEquals(runs[i].getId(), back.getRunByName(names[i]).getId());
      }
   }

   @Test
   void theNameIsWrittenRightAfterTheId() {
      String xml = xml(title(named(new TextRun("r1", "x"), "amount")));
      assertTrue(xml.contains("<text id=\"r1\" name=\"amount\">"), xml);
      ProgressRun bar = named(new ProgressRun("r1", "1", "2"), "quota");
      bar.setBarWidth(120);
      xml = xml(title(bar));
      assertTrue(xml.contains("<progress id=\"r1\" name=\"quota\" barWidth=\"120\">"), xml);
   }

   @Test
   void aRenameChangesOnlyTheName() {
      TextRun run = named(new TextRun("r1", "Revenue"), "text1");
      RichTitle title = title(run, new TextRun("r2", "vs Q2"));
      RichTitle renamed = title.clone();
      assertEquals("text1", renamed.getRun("r1").getName(), "a clone keeps the name");
      assertEquals(title, renamed);
      assertEquals(title.hashCode(), renamed.hashCode());

      renamed.getRun("r1").setName("quarter");
      assertNotEquals(title, renamed);
      assertEquals("text1", run.getName(), "the clone is separate");
      assertEquals(xml(title).replace("name=\"text1\"", "name=\"quarter\""), xml(renamed));
      assertEquals(RichTitleLocalization.rows(title), RichTitleLocalization.rows(renamed));
      assertEquals(RichTitleText.flatten(title, null), RichTitleText.flatten(renamed, null));
      assertEquals(RichTitleResolver.content(title, null, false),
                   RichTitleResolver.content(renamed, null, false));
      assertEquals(title.nextRunId(), renamed.nextRunId());
   }

   // what a save needs to leave the defaults out: the names an unnamed copy computes
   @Test
   void storedDefaultsCanBeTold() {
      RichTitle title = title(named(new TextRun("r1", "x"), "text1"),
                              named(new BadgeRun("r2", "y"), "badge1"));
      RichTitle bare = title.clone();
      bare.getRuns().forEach(run -> run.setName(null));
      assertEquals(names(title), names(bare));
      assertNotEquals(xml(title), xml(bare));
   }

   private static <T extends TitleRun> T named(T run, String name) {
      run.setName(name);
      return run;
   }

   private static List<String> names(RichTitle title) {
      Map<TitleRun, String> names = title.runNames();
      assertEquals(title.getRuns().size(), names.size(), "every run has a name");
      List<String> list = title.getRuns().stream().map(names::get).toList();
      assertEquals(list.size(), new HashSet<>(list).size(), "unique");
      return list;
   }

   private static TitleCell cell(int row, int col, TitleRun... runs) {
      TitleCell cell = new TitleCell(row, col);
      cell.getRuns().addAll(List.of(runs));
      return cell;
   }

   private static RichTitle title(TitleRun... runs) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));

      if(runs.length > 0) {
         title.getCells().add(cell(0, 0, runs));
      }

      return title;
   }

   private static String xml(RichTitle title) {
      StringWriter out = new StringWriter();

      try(PrintWriter writer = new PrintWriter(out)) {
         title.writeXML(writer);
      }

      return out.toString();
   }

   private static RichTitle parse(String xml) throws Exception {
      Document doc = Tool.parseXML(new StringReader(xml));
      RichTitle title = new RichTitle();
      title.parseXML(doc.getDocumentElement());
      return title;
   }
}
