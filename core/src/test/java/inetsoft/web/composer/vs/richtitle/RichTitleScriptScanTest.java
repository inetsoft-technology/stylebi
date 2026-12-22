/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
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

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.time.Duration;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleScriptScanTest {
   private static boolean sets(String script) {
      return RichTitleScriptScan.setsTitle(script, "Chart1");
   }

   @Test
   void titleAssignmentsAreFound() {
      assertTrue(sets("title = \"x\""));
      assertTrue(sets("title=\"x\""));
      assertTrue(sets("this.title = 'x'"));
      assertTrue(sets("Chart1.title = \"x\""));
      assertTrue(sets("if(a) { title = title + \" (YTD)\"; }"));
      assertTrue(sets("title += \"x\""));
   }

   @Test
   void everythingElseIsNot() {
      assertFalse(sets("title == \"x\""));
      assertFalse(sets("title === \"x\""));
      assertFalse(sets("var title = 1"));
      assertFalse(sets("let title = 1"));
      assertFalse(sets("const title = 1"));
      assertFalse(sets("xAxis.title = \"x\""));
      assertFalse(sets("Chart2.title = \"x\""));
      assertFalse(sets("// title = \"x\""));
      assertFalse(sets("/* title = \"x\" */"));
      assertFalse(sets("\"title = x\""));
      assertFalse(sets("subtitle = \"x\""));
      assertFalse(sets("title.text = 1"));
      assertFalse(sets(null));
      assertFalse(sets("  "));
   }

   @Test
   void aScriptAfterACommentStillCounts() {
      assertTrue(sets("// note\ntitle = 'x'"));
      assertTrue(sets("/* a */ title = 'x'"));
   }

   @Test
   void aDisabledScriptSetsNothing() {
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setScript("title = 'x'");
      info.setScriptEnabled(false);
      assertFalse(RichTitleScriptScan.setsTitle(info));
      info.setScriptEnabled(true);
      assertTrue(RichTitleScriptScan.setsTitle(info));
      info.setScript(" ");
      assertFalse(RichTitleScriptScan.setsTitle(info));
   }

   private static List<String> names(String script) {
      return RichTitleScriptScan.runNames(script, "Chart1");
   }

   @Test
   void theNamesGivenToTitleRunAreFound() {
      assertEquals(List.of("gone"), names("titleRun(\"gone\").value = 1"));
      assertEquals(List.of("gone"), names("titleRun( 'gone' )"));
      assertEquals(List.of("gone"), names("titleRun\n(\n`gone`\n)"));
      assertEquals(List.of("gone"), names("this.titleRun(\"gone\")"));
      assertEquals(List.of("gone"), names("Chart1.titleRun(\"gone\")"));
      assertEquals(List.of("gone"), names("Chart1 . titleRun /* a */ (\"gone\" // b\n)"));
      assertEquals(List.of("a", "b"), names("x = titleRun('a').value + titleRun('b').value"));
   }

   @Test
   void eachNameIsListedOnceInScriptOrder() {
      assertEquals(List.of("b", "a", "B"),
                   names("titleRun('b'); titleRun('a'); titleRun(\"b\"); titleRun('B')"));
   }

   @Test
   void everythingElseGivesNoName() {
      for(String script : new String[] {
         "// titleRun(\"gone\")", "/* titleRun(\"gone\") */", "/* titleRun(\"gone\")",
         "var s = \"titleRun('gone')\"", "var s = 'titleRun(\\'gone\\')'",
         "var s = `titleRun('gone')`", "Chart2.titleRun(\"gone\")", "a.Chart1.titleRun('gone')",
         "a.this.titleRun('gone')", "chart1.titleRun('gone')", "myTitleRun(\"gone\")",
         "titleRunX(\"gone\")", "TitleRun('gone')", "titleRun(n)", "titleRun(\"go\" + \"ne\")",
         "titleRun('go' + n)", "titleRun(n + 'gone')", "titleRun()", "titleRun(5)",
         "titleRun(`go${n}`)", "titleRun(['gone'])", "titleRun('gone', 1)", "titleRun = 'gone'",
         "titleRun['gone']", "titleCell('gone')", "function titleRun(gone) {}", "", "  " })
      {
         assertEquals(List.of(), names(script), script);
      }

      assertEquals(List.of(), names(null));
      assertEquals(List.of(), RichTitleScriptScan.runNames("Chart1.titleRun('a')", null));
   }

   @Test
   void aNameIsReadWithItsEscapes() {
      assertEquals(List.of("it's"), names("titleRun(\"it\\'s\")"));
      assertEquals(List.of("a\"b"), names("titleRun(\"a\\\"b\")"));
      assertEquals(List.of("a\\"), names("titleRun('a\\\\')"));
      assertEquals(List.of("\u0394\u58f2\ud83d\ude00"),
                   names("titleRun('\\u0394\\u{58f2}\\u{1F600}')"));
      assertEquals(List.of("AB"), names("titleRun('\\x41B')"));
      assertEquals(List.of("a\tb\nc\0"), names("titleRun('a\\tb\\nc\\0')"));
      assertEquals(List.of("ab"), names("titleRun('a\\\nb')"));
      assertEquals(List.of("ab"), names("titleRun('a\\\r\nb')"));
      assertEquals(List.of("a${b}"), names("titleRun(`a\\${b}`)"));
      assertEquals(List.of("a${b}"), names("titleRun('a${b}')"));
      assertEquals(List.of(" gone "), names("titleRun(' gone ')"), "as the script gives it");
      assertEquals(List.of(""), names("titleRun('')"));
   }

   @Test
   void aScriptThatDoesNotParseIsStillRead() {
      assertEquals(List.of("gone"), names("if( { titleRun(\"gone\").value = ; }}} ) 'open"));

      for(String script : new String[] {
         "titleRun(\"gone", "titleRun('gone\\", "titleRun('", "titleRun('\\u", "titleRun('\\u{",
         "titleRun('\\x4", "titleRun('gone'", "titleRun", "titleRun(", "Chart1.", ".", "/", "/*",
         "`${", "titleRun(`", "\\" })
      {
         assertEquals(List.of(), names(script), script);
         assertFalse(sets(script));
      }

      // malformed escapes keep their text
      assertEquals(List.of("uzz"), names("titleRun('\\uzz')"));
      assertEquals(List.of("u{110000}"), names("titleRun('\\u{110000}')"));
      assertEquals(List.of("xg1"), names("titleRun('\\xg1')"));
   }

   @Test
   void regularExpressionsAndTemplatesNeverStopTheScan() {
      assertEquals(List.of("a", "b"), names(
         "titleRun('a'); v = s.replace(/[a-z]+\\/x/g, `${s} and ${t}`) / 2; titleRun('b')"));
      String filler = "a\\n".repeat(200000);
      assertEquals(List.of("b"), names(
         "x = `" + filler + "${y}`; z = '" + filler + "'; titleRun(\"b\")"));
      Random random = new Random(84497);
      String[] parts = { "/", "\\", "'", "\"", "`", "${", "}", "*", "\n", "titleRun(", ")", "gone",
                         "\\u", "\\x", "{", "1.5", ".", "this", "=", "title", " " };

      assertTimeoutPreemptively(Duration.ofSeconds(30), () -> {
         for(int i = 0; i < 20000; i++) {
            StringBuilder script = new StringBuilder();

            for(int k = random.nextInt(14); k >= 0; k--) {
               script.append(parts[random.nextInt(parts.length)]);
            }

            assertDoesNotThrow(() -> {
               names(script.toString());
               sets(script.toString());
            }, script::toString);
         }
      });
   }

   @Test
   void aStringIsNeverMistakenForCode() {
      assertFalse(sets("'title' = 1"));
      assertFalse(sets("title '='"));
      assertTrue(sets("x = 'var'; title = 1"));
      assertFalse(sets("'this'.title = 1"));
      assertFalse(sets("`Chart1`.title = 1"));
      assertEquals(List.of(), names("'titleRun'('gone')"));
      assertEquals(List.of(), names("'this'.titleRun('gone')"));
   }

   @Test
   void onlyAnEnabledScriptHasNames() {
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setName("Chart1");
      info.setScript("Chart1.titleRun('gone').value = 1");
      info.setScriptEnabled(false);
      assertEquals(List.of(), RichTitleScriptScan.runNames(info));
      info.setScriptEnabled(true);
      assertEquals(List.of("gone"), RichTitleScriptScan.runNames(info));
      info.setScript(" ");
      assertEquals(List.of(), RichTitleScriptScan.runNames(info));
      info.setScript(null);
      assertEquals(List.of(), RichTitleScriptScan.runNames(info));
      assertEquals(List.of(), RichTitleScriptScan.runNames(null));
   }
}
