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
package inetsoft.report.composition.graph;

import inetsoft.test.*;
import inetsoft.uql.viewsheet.graph.VSChartAggregateRef;
import inetsoft.uql.viewsheet.internal.DateComparisonExpressions;
import inetsoft.uql.viewsheet.internal.richtitle.TextRun;
import inetsoft.uql.viewsheet.internal.richtitle.TitleRun;
import inetsoft.util.Tool;
import inetsoft.util.XMLTool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Document;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The name of a measure bound to an input or an expression is the one a saved title holds.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class SeriesNamesTest {
   static Stream<String> texts() {
      return Stream.of(
         "=a", "=a\n", "=a\r", "=a\r\n", "=a\n\n\n", "=a\r\n\r\n", "=a  \n", "=a\n  ",
         "=a \n \n ", "=a\t", "=a\t\r\n\t", "=a ", "= a", "=\na", "=\r\n\r\n  a\r\n", "\n=a",
         "\r\n=a", "\n\n=a\n", "=a\n\n b\r\r\n\tc", "=a\u0001b", "=a\u0001",
         "=a\n\u0000", "=a\u000b\n", "=a\uFFFEb\uFFFF",
         "=a\u0085", "=a\u2028", "=a\u00a0\n", "=a\u007f", "=\ud83d\ude00\n", "='\u4e2d'\n",
         "=a[b[0]]>1\n", "=a]]>\n", "=a && b < '&amp;'\n", "=a /* x */ // y\r\n",
         "='\\n' + \"\\\\\"\n", "=" + "abc\r\n".repeat(20000),
         "$(Pick)", "$(Pick)\n", "$(Pick) \r\n", "a $(Pick)\n");
   }

   @ParameterizedTest
   @MethodSource("texts")
   void aSavedColumnKeepsTheName(String text) throws Exception {
      check(ref("Sum", text, null, null));
   }

   @ParameterizedTest
   @MethodSource("texts")
   void aSavedAggregateKeepsTheName(String text) throws Exception {
      check(ref(text, "Sales", "Cost", "2"));
      check(ref(text, "Sales ", null, "1"));
   }

   @ParameterizedTest
   @MethodSource("texts")
   void aSavedSecondColumnKeepsTheName(String text) throws Exception {
      check(ref("First", "Sales", text, null));
   }

   @ParameterizedTest
   @MethodSource("texts")
   void aSavedNKeepsTheName(String text) throws Exception {
      // N is written as it is, and such a text can't be read back at all
      if(!text.contains("]]>") && !Tool.hasXMLIllegalChars(text)) {
         check(ref("NthLargest", "Sales", null, text));
         check(ref("$(Agg)", "Sales", null, text));
      }
   }

   @Test
   void theNamesOfDifferentBindingsDiffer() {
      assertEquals("Sum(=a b)", name(ref("Sum", "=a b", null, null)));
      assertEquals("Sum(=a  b)", name(ref("Sum", "=a  b", null, null)));
      assertEquals("Sum(=a\nb)", name(ref("Sum", "=a\r\nb\r\n", null, null)));
      assertEquals("$(Agg)(Sales )", name(ref("$(Agg)", "Sales ", null, "1")));
      assertEquals("$(Agg)(Sales, Cost, 3)", name(ref("$(Agg)\n", "Sales", "Cost", "3\n")));
      assertNull(name(ref("Sum", "Sales", null, null)));
      assertNull(name(ref("Sum", "Sales\n", "$(Pick)", "$(Pick)")));
   }

   // half of a character pair becomes a question mark, in the binding and in the title
   @Test
   void aBrokenCharacterChangesAlikeInTheTitle() throws Exception {
      VSChartAggregateRef ref = ref("Sum", "=a\ud800b", null, null);
      TextRun run = new TextRun("r1", DateComparisonExpressions.changeValue(name(ref)));
      TextRun restored =
         (TextRun) TitleRun.parse(parse(xml(run::writeXML), false).getDocumentElement());

      assertEquals(DateComparisonExpressions.changeValue(name(saved(ref, false))),
                   restored.getValue().getDValue());
   }

   private static void check(VSChartAggregateRef ref) throws Exception {
      String name = name(ref);
      TextRun run = new TextRun("r1", DateComparisonExpressions.changeValue(name));
      VSChartAggregateRef saved = saved(ref, false);
      assertNotNull(name);
      assertEquals(name, name(saved));
      assertEquals(name, name(saved(saved, false)));
      assertEquals(name, name(saved(ref, true)), "written again by a rename or an import");
      assertEquals(name, name((VSChartAggregateRef) ref.clone()));

      for(boolean again : new boolean[] { false, true }) {
         TextRun restored = (TextRun) TitleRun.parse(parse(xml(run::writeXML), again)
                                                            .getDocumentElement());
         assertEquals(run.getValue().getDValue(), restored.getValue().getDValue());
      }
   }

   private static String name(VSChartAggregateRef ref) {
      return SeriesNames.dynamicName(ref);
   }

   private static VSChartAggregateRef saved(VSChartAggregateRef ref, boolean again)
      throws Exception
   {
      VSChartAggregateRef restored = new VSChartAggregateRef();
      restored.parseXML(parse(xml(ref::writeXML), again).getDocumentElement());
      return restored;
   }

   private static byte[] xml(Consumer<PrintWriter> source) {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      PrintWriter writer = new PrintWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8));
      source.accept(writer);
      writer.flush();
      return out.toByteArray();
   }

   private static Document parse(byte[] xml, boolean again) throws Exception {
      Document doc = Tool.parseXML(new ByteArrayInputStream(xml), "UTF-8", false, false);

      if(!again) {
         return doc;
      }

      ByteArrayOutputStream out = new ByteArrayOutputStream();
      XMLTool.write(doc, out);
      return parse(out.toByteArray(), false);
   }

   private static VSChartAggregateRef ref(String formula, String column, String second, String n) {
      VSChartAggregateRef ref = new VSChartAggregateRef();
      ref.setFormulaValue(formula);
      ref.setColumnValue(column);
      ref.setSecondaryColumnValue(second);
      ref.setNValue(n);
      return ref;
   }
}
