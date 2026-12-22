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
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.io.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static inetsoft.uql.viewsheet.internal.richtitle.TitleProperty.*;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleOverridesTest {
   @Test
   void anOutsideWriteLastsUntilTheReset() {
      RichTitle title = title();
      assertFalse(title.hasOverrides());
      assertTrue(title.overrideRun("r1", VALUE, "x"));
      assertTrue(title.hasOverrides());
      assertEquals("x", value(title));

      runScript(title, () -> { });
      assertEquals("x", value(title), "the chart's own script leaves other writers alone");

      title.resetRuntimeValues();
      assertFalse(title.hasOverrides());
      assertEquals("Revenue", value(title));
   }

   @Test
   void aRuntimeCopyKeepsThePlusSign() {
      RichTitle title = title();
      ((TextRun) title.getRun("r1")).setSigned(true);
      title.overrideRun("r1", VALUE, 5);
      TextRun shown = (TextRun) title.runtimeTitle().getRun("r1");
      assertTrue(shown.isSigned());
      assertEquals("+5", RichTitleText.runText(shown, null));
      assertTrue(((TextRun) title.scriptTitle().getRun("r1")).isSigned());
   }

   @Test
   void eachOwnRunReplacesTheLastOneAsAWhole() {
      RichTitle title = title();
      runScript(title, () -> {
         title.overrideRun("r1", VALUE, "x");
         title.overrideRun("r1", COLOR, RED);
      });
      assertEquals("x", value(title));
      assertEquals(RED, title.runtimeTitle().getRun("r1").getForeground());

      runScript(title, () -> title.overrideRun("r1", VALUE, "y"));
      assertEquals("y", value(title));
      assertNull(title.runtimeTitle().getRun("r1").getForeground(),
                 "a write the script no longer makes is gone");

      runScript(title, () -> { });
      assertFalse(title.hasOverrides());
   }

   @Test
   void aReadAndAppendGivesOneSuffixHoweverOftenItRuns() {
      RichTitle title = title();

      for(int i = 0; i < 3; i++) {
         runScript(title, () -> title.overrideRun("r1", VALUE, value(title) + " YTD"));
         assertEquals("Revenue YTD", value(title));
      }
   }

   @Test
   void aScriptReadsBackWhatItWrote() {
      RichTitle title = title();
      runScript(title, () -> {
         title.overrideRun("r1", VALUE, "x");
         assertEquals("x", value(title));
         title.overrideRun("r1", VALUE, value(title) + "y");
      });
      assertEquals("xy", value(title));
   }

   @Test
   void theOwnScriptBeatsEveryOtherWriter() {
      RichTitle title = title();
      runScript(title, () -> title.overrideRun("r1", VALUE, "own"));
      title.overrideRun("r1", VALUE, "outside");
      assertEquals("own", value(title), "also when the other wrote last");

      title.clearScript();
      assertEquals("outside", value(title));
   }

   @Test
   void inheritGoesBackToTheDesignPastEveryLayer() {
      RichTitle title = title();
      title.overrideRun("r1", VALUE, "outside");
      runScript(title, () -> title.overrideRun("r1", VALUE, RichTitle.INHERIT));
      assertEquals("Revenue", value(title));
      assertFalse(title.hasOverrides(), "nothing differs from the design");
      assertFalse(title.isRunOverridden("r1", VALUE));
   }

   @Test
   void clearScriptDropsOnlyTheOwnLayer() {
      RichTitle title = title();
      title.overrideRun("r1", COLOR, RED);
      runScript(title, () -> title.overrideRun("r1", VALUE, "own"));
      title.clearScript();
      assertEquals("Revenue", value(title));
      assertEquals(RED, title.runtimeTitle().getRun("r1").getForeground());
   }

   @Test
   void aNestedBeginContinuesTheOuterScript() {
      RichTitle title = title();
      title.beginScript();
      title.overrideRun("r1", VALUE, "a");
      title.beginScript();
      assertEquals("a", value(title), "the nested run keeps the outer writes");
      title.overrideRun("r1", COLOR, RED);
      title.endScript();
      title.overrideRun("r1", DRIVER, 5);
      title.endScript();

      assertEquals("a", value(title));
      assertEquals(RED, title.runtimeTitle().getRun("r1").getForeground());
      runScript(title, () -> { });
      assertFalse(title.hasOverrides(), "all of it was in the own layer");
   }

   @Test
   void anEndWithoutABeginDoesNothing() {
      RichTitle title = title();
      title.endScript();
      runScript(title, () -> title.overrideRun("r1", VALUE, "x"));
      title.endScript();
      assertEquals("x", value(title));
   }

   @Test
   void anotherThreadNeverSeesAHalfRunScript() throws Exception {
      RichTitle title = title();
      runScript(title, () -> title.overrideRun("r1", VALUE, "old"));
      title.beginScript();
      assertEquals("old", onAnotherThread(title), "the last run stays up while this one runs");
      title.overrideRun("r1", VALUE, "new");
      assertEquals("old", onAnotherThread(title));
      assertEquals("new", value(title));
      title.endScript();
      assertEquals("new", onAnotherThread(title));
   }

   @Test
   void scriptsOnTwoThreadsKeepTheirWritesApart() throws Exception {
      RichTitle title = title();
      title.beginScript();
      title.overrideRun("r1", VALUE, "here");
      CompletableFuture.runAsync(() -> runScript(title, () -> {
         assertEquals("Revenue", value(title));
         title.overrideRun("r1", COLOR, RED);
      })).get(30, TimeUnit.SECONDS);
      assertNull(title.runtimeTitle().getRun("r1").getForeground());
      title.endScript();
      assertEquals("here", value(title));
      assertNull(title.runtimeTitle().getRun("r1").getForeground(), "the last to end wins whole");
   }

   @Test
   void aResetDropsWhatTheRunningScriptWroteOnlyOnItsOwnThread() throws Exception {
      RichTitle title = title();
      title.beginScript();
      title.overrideRun("r1", VALUE, "x");
      CompletableFuture.runAsync(title::resetRuntimeValues).get(30, TimeUnit.SECONDS);
      assertEquals("x", value(title), "never half of another thread's script");
      title.resetRuntimeValues();
      assertEquals("Revenue", value(title));
      title.overrideRun("r1", COLOR, RED);
      title.endScript();
      assertEquals("Revenue", value(title));
      assertEquals(RED, title.runtimeTitle().getRun("r1").getForeground());
   }

   @Test
   void aCloneKeepsTheValuesAndIsIndependent() {
      RichTitle title = title();
      runScript(title, () -> title.overrideRun("r1", VALUE, "own"));
      title.overrideRun("r1", COLOR, RED);
      RichTitle copy = title.clone();
      assertEquals("own", value(copy));
      assertEquals(RED, copy.runtimeTitle().getRun("r1").getForeground());

      copy.overrideRun("r1", COLOR, RunColor.tone(Tone.GOOD));
      copy.clearScript();
      assertEquals("own", value(title));
      assertEquals(RED, title.runtimeTitle().getRun("r1").getForeground());

      title.resetRuntimeValues();
      assertTrue(copy.hasOverrides());
   }

   @Test
   void aCloneTakenDuringAScriptHasThePublishedValues() {
      RichTitle title = title();
      runScript(title, () -> title.overrideRun("r1", VALUE, "old"));
      title.beginScript();
      title.overrideRun("r1", VALUE, "new");
      RichTitle copy = title.clone();
      title.endScript();
      assertEquals("old", value(copy));
   }

   @Test
   void overridesAreNotPartOfTheStoredTitle() throws Exception {
      RichTitle title = title();
      title.setAltTextValue("sentence");
      RichTitle design = title.clone();
      String xml = xml(title);
      overrideEverything(title);
      assertEquals("x", value(title), "premise: something is overridden");
      title.runtimeTitle();

      assertEquals(xml, xml(title));
      assertEquals(design, title);
      assertEquals(design.hashCode(), title.hashCode());
      assertEquals("Revenue", ((TextRun) title.getRun("r1")).getValue().getDValue());
      assertNull(title.getRun("r1").getForeground());
      assertNull(title.getCell(0, 0).getBox());
   }

   @Test
   void serializingDropsTheOverrides() throws Exception {
      RichTitle title = title();
      overrideEverything(title);
      ByteArrayOutputStream out = new ByteArrayOutputStream();

      try(ObjectOutputStream stream = new ObjectOutputStream(out)) {
         stream.writeObject(title);
      }

      try(ObjectInputStream stream =
             new ObjectInputStream(new ByteArrayInputStream(out.toByteArray())))
      {
         RichTitle back = (RichTitle) stream.readObject();
         assertEquals(title, back);
         assertFalse(back.hasOverrides());
         assertFalse(back.takeWritten());
         assertSame(back, back.runtimeTitle());
         back.clearScript();
         back.endScript();
         back.overrideRun("r1", VALUE, "x");
         assertEquals("x", value(back));
      }
   }

   @Test
   void theWrittenMarkIsTakenOnce() {
      RichTitle title = title();
      assertFalse(title.takeWritten());
      title.overrideRun("r1", VALUE, "x");
      assertTrue(title.takeWritten());
      assertFalse(title.takeWritten());

      runScript(title, () -> { });
      assertFalse(title.takeWritten(), "a script that writes nothing changes nothing");

      title.beginScript();
      title.overrideRun("r1", VALUE, "y");
      assertFalse(title.takeWritten(), "not before the script ends");
      title.endScript();
      assertTrue(title.takeWritten());

      runScript(title, () -> { });
      assertTrue(title.takeWritten(), "the last run's writes are gone");
      runScript(title, () -> { });
      assertFalse(title.takeWritten());
   }

   @Test
   void onlyTheValuePropertiesReadNullAsMissing() {
      for(TitleProperty prop : TitleProperty.values()) {
         RichTitle title = title();
         assertTrue(title.overrideRun("r1", prop, null), prop.getName());
         boolean missing = prop == VALUE || prop == DRIVER || prop == TARGET || prop == TOOLTIP;
         assertEquals(missing, prop.isNullMissing(), prop.getName());
         assertEquals(missing, title.isRunOverridden("r1", prop), prop.getName());
      }
   }

   @Test
   void aValueOfTheWrongTypeIsRefused() {
      RichTitle title = title();
      title.overrideRun("r1", COLOR, RED);
      assertFalse(title.overrideRun("r1", COLOR, "#ff0000"));
      assertFalse(title.overrideRun("r1", VISIBLE, "no"));
      assertFalse(title.overrideCell(0, 0, MAX_LINES, 1.5));
      assertFalse(title.isRunOverridden("r1", VISIBLE));
      assertEquals(RED, title.runtimeTitle().getRun("r1").getForeground(), "the last one stays");
   }

   @Test
   void scriptNamesAreFoundExactly() {
      assertEquals(SHOW_STATE_WORD, TitleProperty.of("showStateWord"));
      assertNull(TitleProperty.of("showstateword"));
      assertNull(TitleProperty.of(null));

      for(TitleProperty prop : TitleProperty.values()) {
         assertEquals(prop, TitleProperty.of(prop.getName()));
      }
   }

   private static void overrideEverything(RichTitle title) {
      title.overrideRun("r1", VALUE, "x");
      title.overrideRun("r1", COLOR, RED);
      title.overrideCell(0, 0, BACKGROUND, RED);
      title.overrideCell(0, 0, MAX_LINES, 2);
      title.overrideAltText("spoken");
   }

   private static void runScript(RichTitle title, Runnable script) {
      title.beginScript();

      try {
         script.run();
      }
      finally {
         title.endScript();
      }
   }

   private static Object onAnotherThread(RichTitle title) throws Exception {
      return CompletableFuture.supplyAsync(() -> value(title)).get(30, TimeUnit.SECONDS);
   }

   private static Object value(RichTitle title) {
      return ((TextRun) title.runtimeTitle().getRun("r1")).getValue().getRuntimeValue(true);
   }

   private static RichTitle title() {
      RichTitle title = RichTitleFixtures.oneToneRun(Tone.NEUTRAL);
      title.getRun("r1").setForeground(null);
      return title;
   }

   private static String xml(RichTitle title) {
      StringWriter out = new StringWriter();

      try(PrintWriter writer = new PrintWriter(out)) {
         title.writeXML(writer);
      }

      return out.toString();
   }

   private static final RunColor RED = RunColor.fixed(Color.RED);
}
