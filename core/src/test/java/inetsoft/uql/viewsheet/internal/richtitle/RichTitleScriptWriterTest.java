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
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static inetsoft.uql.viewsheet.internal.richtitle.TitleProperty.VALUE;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The layers scripts write to, one per script.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleScriptWriterTest {
   @AfterEach
   void nothingStaysOpen() {
      assertNull(TitleScript.current());
   }

   @Test
   void aRunReplacesWhatTheSameScriptWrote() {
      run(LOAD, () -> append("L"));
      run(LOAD, () -> append("L"));
      assertEquals("SalesL", shown());
      assertTrue(title.takeWritten());
      run(LOAD, () -> { });
      assertEquals("Sales", shown());
      assertTrue(title.takeWritten());
      run(LOAD, () -> { });
      assertFalse(title.takeWritten(), "nothing before, nothing now");
   }

   @Test
   void theKindThenTheNameGivesTheOrder() {
      run(B, () -> write("b"));
      run(A, () -> write("a"));
      run(LOAD, () -> write("load"));
      run(INIT, () -> write("init"));
      write("unknown");
      assertEquals("b", shown());
      run(A, () -> assertEquals("a", readAfter("a"), "nor while the weaker one runs"));
      assertEquals("b", shown(), "whoever wrote last");
      run(B, () -> { });
      assertEquals("a", shown());
      run(B, () -> write("b"));
      assertEquals("b", shown());
      run(B, () -> { });
      run(A, () -> { });
      assertEquals("load", shown());
      run(LOAD, () -> { });
      assertEquals("init", shown());
      run(INIT, () -> { });
      assertEquals("unknown", shown());
   }

   private Object readAfter(String text) {
      write(text);
      assertEquals("b", shown());
      return read();
   }

   @Test
   void aRenamedAssemblyTakesThePlaceOfItsNewName() {
      run(A, () -> write("a"));
      run(B, () -> write("b"));
      title.renameWriter("A", "C");
      assertEquals("a", shown());
      title.renameWriter("C", "A");
      assertEquals("b", shown());
   }

   // a pooled thread must not keep a run that ended
   @Test
   void theRunIsOffTheThreadBeforeTheTitlesAreListed() {
      TitleScript script = TitleScript.begin(A, null);
      write("first");
      assertThrows(IllegalStateException.class, () -> script.end(() -> {
         assertNull(TitleScript.current());
         throw new IllegalStateException("no titles");
      }));
      assertNull(TitleScript.current());
      run(A, () -> write("next"));
      assertEquals("next", shown());
   }

   @Test
   void theSheetsOwnAndAnEmbeddedSheetsScriptAreTwoWriters() {
      run(LOAD, () -> append("o"));
      run(new TitleWriter(TitleWriter.Kind.ON_LOAD, "Sheet1"), () -> append("i"));
      run(LOAD, () -> append("o"));
      assertEquals("Salesoi", shown());
   }

   @Test
   void aWriterReadsNoStrongerValueOfWhatItWrites() {
      run(A, () -> append("A"));
      own(() -> append("C"));
      assertEquals("SalesAC", shown());

      run(A, () -> {
         assertEquals("Sales", read());
         append("A");
         assertEquals("SalesA", read());
         assertEquals("SalesAC", shown(), "a stronger script's value is still drawn");
      });
      own(() -> append("C"));
      assertEquals("SalesAC", shown());
      run(B, () -> assertEquals("SalesAC", read(), "a script that only reads"));
      run(LOAD, () -> assertEquals("Sales", read(), "as when the viewsheet opens"));
      assertEquals("SalesAC", shown());
   }

   @Test
   void aScriptInsideAnotherKeepsItsOwnWrites() {
      run(LOAD, () -> {
         write("load");
         run(A, () -> {
            assertEquals("load", read());
            title.overrideRun("r2", VALUE, "a");
            // the outer script again
            run(LOAD, () -> title.overrideRun("r2", VALUE, "again"));
            assertEquals("a", value(title.scriptTitle(), "r2"));
         });
         title.overrideRun("r3", VALUE, "load");
      });
      assertEquals("load", shown());
      assertEquals("a", value(title.runtimeTitle(), "r2"));
      run(A, () -> { });
      assertEquals("again", value(title.runtimeTitle(), "r2"));
      assertEquals("load", value(title.runtimeTitle(), "r3"));
      run(LOAD, () -> { });
      assertFalse(title.hasOverrides());
   }

   @Test
   void aHostInsideAnotherScriptIsApartToo() {
      run(LOAD, () -> {
         write("load");
         own(() -> title.overrideRun("r2", VALUE, "own"));
         title.overrideRun("r3", VALUE, "load");
      });
      title.clearScript();
      assertEquals("2", value(title.runtimeTitle(), "r2"));
      assertEquals("load", shown());
      assertEquals("load", value(title.runtimeTitle(), "r3"));
   }

   @Test
   void anotherThreadSeesOnlyWhatEnded() throws Exception {
      run(LOAD, () -> write("old"));
      TitleScript script = TitleScript.begin(LOAD, null);
      write("new");
      assertEquals("old", CompletableFuture.supplyAsync(this::shown).get(30, TimeUnit.SECONDS));
      CompletableFuture.runAsync(title::resetRuntimeValues).get(30, TimeUnit.SECONDS);
      assertEquals("new", shown(), "another thread's reset leaves a running script alone");
      script.end(() -> List.of(title));
      assertEquals("new", CompletableFuture.supplyAsync(this::shown).get(30, TimeUnit.SECONDS));
   }

   @Test
   void aResetInsideTheScriptDropsItsWrites() {
      run(LOAD, () -> {
         write("x");
         run(A, () -> {
            title.overrideRun("r2", VALUE, "y");
            title.resetRuntimeValues();
         });
         assertFalse(title.hasOverrides());
         title.overrideRun("r3", VALUE, "z");
      });
      assertEquals("Sales", shown());
      assertEquals("2", value(title.runtimeTitle(), "r2"));
      assertEquals("z", value(title.runtimeTitle(), "r3"));
   }

   @Test
   void aCopyIsIndependentAndShowsWhatWasPublished() {
      run(LOAD, () -> write("old"));
      TitleScript script = TitleScript.begin(LOAD, null);
      write("new");
      RichTitle copy = title.clone();
      assertEquals("old", value(copy.runtimeTitle(), "r1"));
      script.end(() -> List.of(title));
      assertEquals("old", value(copy.runtimeTitle(), "r1"));
      assertEquals("new", shown());
      script = TitleScript.begin(LOAD, null);
      script.end(() -> List.of(copy));
      assertFalse(copy.hasOverrides(), "the same script is found in the copy");
      assertEquals("new", shown());
   }

   @Test
   void aTitleReplacedWhileItsScriptRunsIsPutRightByTheNextRun() {
      RichTitle old = title;
      TitleScript script = TitleScript.begin(A, old);
      title = title();
      append("A");
      script.end(() -> List.of(title));
      assertEquals("SalesA", shown());
      assertFalse(old.hasOverrides());

      script = TitleScript.begin(A, title);
      append("A");
      script.end(() -> List.of(title));
      assertEquals("SalesA", shown());
      title.clearScript();
      assertEquals("Sales", shown());
   }

   @Test
   void aRenamedWriterIsStillFound() {
      TitleWriter inner = new TitleWriter(TitleWriter.Kind.ASSEMBLY, "Sheet1.Text1");
      TitleWriter similar = new TitleWriter(TitleWriter.Kind.ASSEMBLY, "Sheet10.Text1");
      run(inner, () -> write("inner"));
      run(similar, () -> write("similar"));
      title.renameWriter("Sheet1", "New");
      run(similar, () -> { });
      assertEquals("inner", shown());
      run(inner, () -> { });
      assertEquals("inner", shown(), "premise: the old name is nobody's");
      run(new TitleWriter(TitleWriter.Kind.ASSEMBLY, "New.Text1"), () -> { });
      assertEquals("Sales", shown());
   }

   private void append(String text) {
      write(read() + text);
   }

   private void write(String text) {
      assertTrue(title.overrideRun("r1", VALUE, text));
   }

   private Object read() {
      return value(title.scriptTitle(), "r1");
   }

   private Object shown() {
      return value(title.runtimeTitle(), "r1");
   }

   private static Object value(RichTitle title, String id) {
      return ((TextRun) title.getRun(id)).getValue().getRuntimeValue(true);
   }

   private void run(TitleWriter writer, Runnable body) {
      TitleScript script = TitleScript.begin(writer, null);

      try {
         body.run();
      }
      finally {
         script.end(() -> List.of(title));
      }
   }

   private void own(Runnable body) {
      title.beginScript();

      try {
         body.run();
      }
      finally {
         title.endScript();
      }
   }

   private static RichTitle title() {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().addAll(
         List.of(new TextRun("r1", "Sales"), new TextRun("r2", "2"), new TextRun("r3", "3")));
      title.getCells().add(cell);
      return title;
   }

   private RichTitle title = title();
   private static final TitleWriter INIT = new TitleWriter(TitleWriter.Kind.ON_INIT, null);
   private static final TitleWriter LOAD = new TitleWriter(TitleWriter.Kind.ON_LOAD, null);
   private static final TitleWriter A = new TitleWriter(TitleWriter.Kind.ASSEMBLY, "A");
   private static final TitleWriter B = new TitleWriter(TitleWriter.Kind.ASSEMBLY, "B");
}
