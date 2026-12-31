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
package inetsoft.report.script.viewsheet;

import ch.qos.logback.classic.*;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.script.graal.ScriptScope;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The script objects of a rich title on a host that is no chart.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RichTitleScriptObjectsTest {
   @BeforeEach
   void setUp() {
      logger = (Logger) LoggerFactory.getLogger(RichTitleHost.class);
      level = logger.getLevel();
      logger.setLevel(Level.DEBUG);
      appender.start();
      logger.addAppender(appender);
   }

   @AfterEach
   void tearDown() {
      logger.detachAppender(appender);
      logger.setLevel(level);
   }

   @Test
   void everyKindHasItsOwnMembersOnly() {
      assertMembers(host.titleRun("title"),
                    "value", "driver", "visible", "color", "font", "format", "nullText");
      assertMembers(host.titleRun("badge1"), "value", "driver", "visible", "color", "font",
                    "format", "nullText", "polarity", "showStateWord");
      assertMembers(host.titleRun("symbol1"),
                    "driver", "visible", "color", "font", "shape", "tooltip");
      assertMembers(host.titleRun("legend1"), "visible", "color", "font");
      assertMembers(host.titleRun("progress1"),
                    "value", "target", "driver", "visible", "color", "track", "nullText");
      assertMembers(host.titleRun("icon1"), "driver", "visible", "color");
      assertMembers(host.titleRun("trend1"), "driver", "visible", "color");
      assertMembers(host.titleCell(0, 0), "visible", "background", "foreground", "maxLines");
   }

   private static void assertMembers(ScriptScope object, String... names) {
      assertEquals(List.of(names), Arrays.asList(object.getMemberKeys()));

      for(TitleProperty prop : TitleProperty.values()) {
         assertEquals(List.of(names).contains(prop.getName()), object.hasMember(prop.getName()),
                      prop.getName());
      }

      for(String name : new String[] { "name", "id", "runs", "getClass", "getRun", "host",
                                       "matchName", "width", "height", "barWidth", "barHeight",
                                       "Value" })
      {
         assertFalse(object.hasMember(name), name);
         assertNull(object.getMember(name));
         assertFalse(object.removeMember(name));
      }
   }

   @Test
   void aWriteOfNoMemberChangesNothing() {
      RichTitle before = title.clone();
      host.titleRun("title").putMember("name", "x");
      host.titleRun("title").putMember("shape", "up");
      host.titleRun("legend1").putMember("value", 5);
      host.titleRun("symbol1").putMember("format", "0.00");
      host.titleCell(0, 0).putMember("runs", null);

      assertEquals(before, title);
      assertFalse(title.hasOverrides());
      assertEquals(5, warnings().size(), warnings().toString());
      assertTrue(warnings().get(0).contains("Card1") && warnings().get(0).contains("name"));
   }

   @Test
   void aWriteIsReadBackThroughAnyObjectOfTheRun() {
      ScriptScope first = host.titleRun("title");
      ScriptScope second = host.titleRun("title");
      first.putMember("value", 5);
      assertEquals(5, second.getMember("value"));
      assertEquals(5, title.runtimeTitle().getRun("title").getDriverValue());
      assertTrue(warnings().isEmpty(), warnings().toString());
   }

   @Test
   void aSymbolFollowsASeriesAndABadgeDoesNot() {
      host.titleRun("symbol1").putMember("color", "series:East");
      assertEquals("series:East", host.titleRun("symbol1").getMember("color"));

      for(ScriptScope object : List.of(host.titleRun("badge1"), host.titleRun("legend1"),
                                       host.titleRun("progress1"), host.titleRun("icon1"),
                                       host.titleRun("trend1")))
      {
         object.putMember("color", "series:East");
         assertNull(object.getMember("color"));
      }

      ScriptScope cell = host.titleCell(0, 0);
      cell.putMember("background", "series:East");
      assertNull(cell.getMember("background"));
      host.titleRun("progress1").putMember("track", "series:East");
      assertNull(host.titleRun("progress1").getMember("track"));
      assertEquals(7, warnings().size(), warnings().toString());
   }

   @Test
   void anIconAndATrendTakeAColourAndHide() {
      for(String name : List.of("icon1", "trend1")) {
         ScriptScope run = host.titleRun(name);
         assertEquals(true, run.getMember("visible"));
         assertNull(run.getMember("driver"));
         run.putMember("color", "#ff0000");
         run.putMember("driver", 5);
         assertEquals("#ff0000", run.getMember("color"));
         assertEquals(5, run.getMember("driver"));
         run.putMember("visible", false);
         assertEquals(false, run.getMember("visible"));
         assertTrue(title.runtimeTitle().getRunByName(name).isHidden());
      }

      assertTrue(warnings().isEmpty(), warnings().toString());
   }

   @Test
   void aBarReadsItsNumbersAndItsDriverOnlyWhenItHasOne() {
      ScriptScope bar = host.titleRun("progress1");
      assertEquals("62", bar.getMember("value"));
      assertEquals("100", bar.getMember("target"));
      assertNull(bar.getMember("driver"), "its rules follow the ratio");
      assertNull(bar.getMember("color"));
      assertNull(bar.getMember("track"));
      assertEquals(true, bar.getMember("visible"));

      title.getRun("r4").setDriver("5");
      assertEquals("5", bar.getMember("driver"));
      bar.putMember("target", null);
      assertNull(bar.getMember("target"));
      assertTrue(warnings().isEmpty(), warnings().toString());
   }

   @Test
   void anObjectWhoseRunIsGoneReadsNullAndWritesNothing() {
      ScriptScope run = host.titleRun("title");
      ScriptScope cell = host.titleCell(0, 0);
      title = new RichTitle();
      assertTrue(run.hasMember("value"), "it still has its properties");
      assertNull(run.getMember("value"));
      assertNull(cell.getMember("maxLines"));
      run.putMember("value", "x");
      cell.putMember("maxLines", 2);
      assertFalse(title.hasOverrides());
      assertEquals(2, warnings().size(), "one for the run, one for the cell: " + warnings());

      title = null;
      assertNull(run.getMember("value"));
      assertNull(cell.getMember("maxLines"));
   }

   @Test
   void anObjectFollowsAReplacedTitle() {
      ScriptScope run = host.titleRun("title");
      title = TitleRunScriptFixture.title(new TextRun("title", "Other"));
      assertEquals("Other", run.getMember("value"));

      title = TitleRunScriptFixture.title(new SymbolRun("title", SymbolShape.DOT));
      assertFalse(run.hasMember("value"), "the run is a symbol now");
      assertEquals("dot", run.getMember("shape"));
      run.putMember("value", 3);
      assertFalse(title.hasOverrides());
   }

   @Test
   void eachMissIsOneWarning() {
      for(int i = 0; i < 5; i++) {
         assertNull(host.titleRun("typo"));
         assertNull(host.titleCell(7, 8));
         host.titleRun("title").putMember("color", "red");
      }

      assertEquals(3, warnings().size(), warnings().toString());
      assertTrue(warnings().get(0).contains("Card1") && warnings().get(0).contains("\"typo\""));
      assertTrue(warnings().get(1).contains("(7, 8)"));
      assertTrue(warnings().get(2).contains("titleRun(\"title\").color") &&
                 warnings().get(2).contains("\"red\""), warnings().get(2));
      assertEquals(12, appender.list.stream().filter(e -> e.getLevel() == Level.DEBUG).count());
   }

   @Test
   void differentMistakesInALoopDoNotFloodTheLog() {
      for(int i = 0; i < 1000; i++) {
         host.titleRun("typo" + i);
      }

      assertEquals(100, warnings().size());
   }

   @Test
   void namesAndPositionsThatAreNone() {
      for(Object name : new Object[] { null, "", " title", "Title", true, new Object(), 5.0 }) {
         assertNull(host.titleRun(name), String.valueOf(name));
      }

      title.getRun("title").setName("5");
      assertNotNull(host.titleRun(5.0), "a number is read as its text");

      for(Object[] pos : new Object[][] {
         { null, null }, { 0.0, null }, { -1.0, 0.0 }, { 0.5, 0.0 }, { "a", "b" }, { true, 0.0 },
         { 0.0, 9.0 } })
      {
         assertNull(host.titleCell(pos[0], pos[1]), Arrays.toString(pos));
      }

      assertNotNull(host.titleCell("0", "0"));
      assertNotNull(host.titleCell(0.0, 0.0));
   }

   @Test
   void theObjectsKnowNoChart() throws Exception {
      for(Class<?> type : new Class<?>[] { RichTitleHost.class, RichTitleScriptable.class,
                                           RichTitleRunScriptable.class,
                                           RichTitleCellScriptable.class, RichTitleValues.class })
      {
         try(InputStream in = type.getResourceAsStream(type.getSimpleName() + ".class")) {
            // every type a class uses is named in its file
            String names = new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
            assertTrue(names.contains("inetsoft/uql/viewsheet/internal/richtitle/"), "premise");

            for(String other : new String[] { "inetsoft/graph/", "inetsoft/report/composition/",
                                              "inetsoft/uql/viewsheet/graph/", "AssemblyInfo",
                                              "VSAScriptable", "inetsoft/uql/viewsheet/Viewsheet" })
            {
               assertFalse(names.contains(other), type.getSimpleName() + " uses " + other);
            }
         }
      }
   }

   private List<String> warnings() {
      return appender.list.stream().filter(e -> e.getLevel() == Level.WARN)
         .map(ILoggingEvent::getFormattedMessage).toList();
   }

   private RichTitle title = TitleRunScriptFixture.title(
      new TextRun("title", "Revenue"), new SymbolRun("r1", SymbolShape.AUTO),
      new BadgeRun("r2", "12%"), new KeyRun("r3"), new ProgressRun("r4", "62", "100"),
      new IconRun("r5", "mail"), new TrendRun("r6", TrendRun.Type.LINE));
   private final RichTitleHost host = new RichTitleHost() {
      @Override
      protected RichTitle getRichTitle() {
         return title;
      }

      @Override
      protected String getName() {
         return "Card1";
      }

      @Override
      protected RunColor seriesColor(String name) {
         return RunColor.series(SeriesKey.value("Region", name));
      }

      @Override
      protected String seriesName(SeriesKey series) {
         return series.getValue();
      }
   };
   private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
   private Logger logger;
   private Level level;
}
