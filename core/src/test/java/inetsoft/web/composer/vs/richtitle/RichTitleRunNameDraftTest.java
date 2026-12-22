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
package inetsoft.web.composer.vs.richtitle;

import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.*;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The names of a title's runs on their way through the dialog's draft.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RichTitleRunNameDraftTest {
   @Test
   void theDraftNamesEveryRun() throws Exception {
      RichTitle title = RichTitleFixtures.pattern("gallery-s3.xml", "B");
      assertTrue(title.getRuns().stream().allMatch(run -> run.getName() == null), "premise");
      title.getCells().get(0).getRuns().add(new KeyRun("r90"));
      title.getCells().get(0).getRuns().add(new BadgeRun("r91", "x"));
      title.getCells().get(0).getRuns().add(new ProgressRun("r92", "1", "2"));
      RichTitleDraft draft = RichTitleDrafts.fromRichTitle(title);
      Map<TitleRun, String> names = title.runNames();

      for(int i = 0; i < title.getCells().size(); i++) {
         List<TitleRun> runs = title.getCells().get(i).getRuns();
         assertEquals(runs.stream().map(names::get).toList(),
                      draft.getCells().get(i).getRuns().stream()
                         .map(RichTitleDraft.Run::getName).toList());
      }
   }

   @Test
   void theRunOfAPlainTitleIsNamedTitle() throws Exception {
      RichTitleDraft draft = RichTitleDrafts.fromPlain("Sales");
      assertEquals("title", draft.getCells().get(0).getRuns().get(0).getName());
      RichTitle title = send(draft);
      assertNull(title.getRuns().get(0).getName(), "the default isn't stored");
      assertNotNull(title.getRunByName("title"));
   }

   @Test
   void anUneditedTitleSavesTheSameXml() throws Exception {
      for(String file : new String[] { "gallery-s1.xml", "gallery-s3.xml" }) {
         for(String name : new String[] { "A", "B", "C", "D" }) {
            RichTitle title = RichTitleFixtures.pattern(file, name);
            assertEquals(xml(title), xml(send(RichTitleDrafts.fromRichTitle(title))), file + name);
         }
      }
   }

   @Test
   void oneRenameStoresEveryName() throws Exception {
      RichTitle back = send(draft("delta", "text2", "text3"));
      assertEquals(Arrays.asList("delta", "text2", "text3"), stored(back));
   }

   @Test
   void theOtherRunsKeepTheirNamesWhenOneIsRemovedOrMoved() throws Exception {
      RichTitleDraft draft = draft("text1", "text2", "text3");
      List<RichTitleDraft.Run> runs = draft.getCells().get(0).getRuns();
      runs.remove(0);
      assertEquals(Arrays.asList("text2", "text3"), stored(send(draft)));

      draft = draft("text1", "text2", "text3");
      Collections.swap(draft.getCells().get(0).getRuns(), 0, 2);
      assertEquals(Arrays.asList("text3", "text2", "text1"), stored(send(draft)));
   }

   @Test
   void namesPutBackToTheDefaultsAreNotStored() throws Exception {
      RichTitle title = send(draft("delta", "text2"));
      assertEquals(Arrays.asList("delta", "text2"), stored(title), "premise");
      RichTitleDraft draft = RichTitleDrafts.fromRichTitle(title);
      draft.getCells().get(0).getRuns().get(0).setName("text1");
      assertEquals(Arrays.asList(null, null), stored(send(draft)));
   }

   @Test
   void aBlankOrDuplicateNameIsNeverStored() throws Exception {
      RichTitle back = send(draft("delta", " ", "delta", " delta ", "", "Delta", null));
      assertEquals(Arrays.asList("delta", null, null, null, null, "Delta", null), stored(back));
      assertEquals(7, Set.copyOf(back.runNames().values()).size(), "all differ again");
   }

   @Test
   void theFirstHolderInReadingOrderKeepsADuplicateName() throws Exception {
      RichTitleDraft draft = draft("delta");
      RichTitleDraft.Cell above = draft("delta").getCells().get(0);
      above.getRuns().get(0).setId("r9");
      draft.getRows().add(new RichTitleDraft.Row());
      draft.getCells().get(0).setRow(1);
      draft.getCells().add(above);

      assertEquals("r9", send(draft).getRunByName("delta").getId());
   }

   @Test
   void aNameIsTrimmedAndKeepsEveryCharacter() throws Exception {
      RichTitleDraft draft = draft("  \u0394 profit ", "\u58f2\u4e0a", "a \"b\"", "it's", "<x>&y",
                                   "]]>");
      List<String> names =
         Arrays.asList("\u0394 profit", "\u58f2\u4e0a", "a \"b\"", "it's", "<x>&y", "]]>");
      assertEquals(names, stored(send(draft)));
   }

   @Test
   void everyKindCarriesItsName() throws Exception {
      RichTitleDraft draft = draft("a", "b", "c", "d", "e");
      List<RichTitleDraft.Run> runs = draft.getCells().get(0).getRuns();
      runs.get(1).setType("badge");
      runs.get(2).setType("symbol");
      runs.get(2).setShape("INFO");
      runs.get(3).setType("key");
      runs.get(4).setType("progress");
      RichTitle back = send(draft);
      assertEquals(Arrays.asList("a", "b", "c", "d", "e"), stored(back));
      assertInstanceOf(KeyRun.class, back.getRunByName("d"));
      assertInstanceOf(ProgressRun.class, back.getRunByName("e"));
      assertEquals(back, send(RichTitleDrafts.fromRichTitle(back)));
   }

   @Test
   void aRenamedBarKeepsItsFields() throws Exception {
      ProgressRun bar = new ProgressRun("r9", "=a", "=b");
      bar.setBarWidth(120);
      bar.setTrack(RunColor.tone(Tone.GOOD));
      bar.setName("quota");
      RichTitle title = RichTitleDrafts.toRichTitle(draft("total"));
      title.getCells().get(0).getRuns().add(bar);
      assertEquals(title, send(RichTitleDrafts.fromRichTitle(title)));

      bar.setName(null);
      title.getRun("r1").setName(null);
      RichTitleDraft draft = RichTitleDrafts.fromRichTitle(title);
      assertEquals("progress1", draft.getCells().get(0).getRuns().get(1).getName());
      assertEquals(xml(title), xml(send(draft)), "the default isn't stored");
   }

   @Test
   void aDraftWithoutNamesConverts() throws Exception {
      assertEquals(Arrays.asList(null, null), stored(send(draft(null, null))));
   }

   private static RichTitleDraft draft(String... names) {
      RichTitleDraft draft = RichTitleDrafts.fromPlain("x");
      List<RichTitleDraft.Run> runs = draft.getCells().get(0).getRuns();
      runs.clear();

      for(int i = 0; i < names.length; i++) {
         RichTitleDraft.Run run = new RichTitleDraft.Run();
         run.setId("r" + (i + 1));
         run.setValue("v" + i);
         run.setName(names[i]);
         runs.add(run);
      }

      return draft;
   }

   // the draft as the server reads it from the browser
   private static RichTitle send(RichTitleDraft draft) throws Exception {
      return RichTitleDrafts.toRichTitle(
         MAPPER.readValue(MAPPER.writeValueAsString(draft), RichTitleDraft.class));
   }

   private static List<String> stored(RichTitle title) {
      return title.getRuns().stream().map(TitleRun::getName).collect(
         Collectors.toList());
   }

   private static String xml(RichTitle title) {
      StringWriter buffer = new StringWriter();
      PrintWriter writer = new PrintWriter(buffer);
      title.writeXML(writer);
      writer.flush();
      return buffer.toString();
   }

   private static final ObjectMapper MAPPER = new ObjectMapper();
}
