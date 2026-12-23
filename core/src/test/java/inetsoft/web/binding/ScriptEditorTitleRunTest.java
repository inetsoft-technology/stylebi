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
package inetsoft.web.binding;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.LibManagerProvider;
import inetsoft.report.composition.execution.RichTitleTable;
import inetsoft.report.script.viewsheet.*;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitle;
import inetsoft.uql.viewsheet.internal.richtitle.TitleRun;
import inetsoft.util.script.graal.ScriptScope;
import inetsoft.web.binding.handler.VSTreeHandler;
import inetsoft.web.portal.controller.database.QueryManagerService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * What the script editor offers for a chart's rich title, in the definitions the service sends.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class ScriptEditorTitleRunTest {
   @BeforeEach
   void setUp() throws Exception {
      chart.use(TitleRunScriptFixture.all());
      chart.addText("Text1", "");
      ViewsheetService sheets = mock(ViewsheetService.class);
      when(sheets.getViewsheet(any(), any())).thenReturn(chart.rvs());
      VSScriptableService service = new VSScriptableService(
         sheets, mock(VSTreeHandler.class), libManagerProvider, mock(QueryManagerService.class));
      root = service.getScriptDefinition("vs1", CHART, null, false, null);
   }

   @ParameterizedTest
   @EnumSource(RichTitleTable.class)
   void aTableOffersTheTitleMembers(RichTitleTable kind) throws Exception {
      kind.add(chart.chart(), "Orders1", null);
      ViewsheetService sheets = mock(ViewsheetService.class);
      when(sheets.getViewsheet(any(), any())).thenReturn(chart.rvs());
      root = new VSScriptableService(
         sheets, mock(VSTreeHandler.class), libManagerProvider, mock(QueryManagerService.class))
         .getScriptDefinition("vs1", "Orders1", null, false, null);

      for(JsonNode owner : List.of(root, root.path("Orders1"),
                                   root.path("viewsheet").path("Orders1")))
      {
         assertEquals("fn(name: string) -> +RichTitleRun", type(owner.path("titleRun")));
         assertEquals("fn(row: number, col: number) -> +RichTitleCell",
                      type(owner.path("titleCell")));
         assertEquals("string", type(owner.path("titleAltText")));

         for(String name : MEMBERS) {
            assertTrue(owner.path(name).path("!url").asText().endsWith("CommonTitle"), name);
         }

         assertFalse(owner.has("dateComparison"));
      }

      assertFalse(members(RUN).isEmpty());
      assertFalse(members(CELL).isEmpty());
   }

   @Test
   void aChartOffersTheTitleMembers() {
      for(JsonNode owner : List.of(root, root.path(CHART), root.path("viewsheet").path(CHART))) {
         assertEquals("fn(name: string) -> +RichTitleRun", type(owner.path("titleRun")));
         assertEquals("fn(row: number, col: number) -> +RichTitleCell",
                      type(owner.path("titleCell")));
         assertEquals("string", type(owner.path("titleAltText")));

         for(String name : MEMBERS) {
            assertTrue(owner.path(name).path("!url").asText().endsWith("CommonTitle"), name);
         }
      }
   }

   @Test
   void aChartOffersItsDateComparison() {
      for(JsonNode owner : List.of(root, root.path(CHART), root.path("viewsheet").path(CHART))) {
         assertEquals("+ChartDateComparison", type(owner.path("dateComparison")));
         assertTrue(owner.path("dateComparison").path("!url").asText().endsWith("DateComparison"));
      }

      ScriptScope object = (ScriptScope) chart.box().getScope().getVSAScriptable(CHART)
         .getMember("dateComparison");
      assertEquals(keys(object), members(COMPARISON));
      JsonNode functions = define(COMPARISON).path("prototype");
      assertEquals("fn() -> string", type(functions.path("label")));
      assertEquals("fn(measure?: string) -> number", type(functions.path("change")));
      assertEquals("fn(measure?: string) -> number", type(functions.path("percentChange")));
      assertFalse(root.path("Text1").has("dateComparison"));
   }

   @Test
   void theReturnedTypesAreDefinedAndAreNoGlobals() {
      for(String name : new String[] { RUN, CELL, COMPARISON }) {
         assertEquals("fn()", type(define(name)), "a type the editor makes an instance of");
         assertFalse(members(name).isEmpty());
         assertFalse(root.has(name), name + " is not a global");
      }

      assertTrue(root.path("!define").has("Coordinate"), "the generated types are kept");
   }

   @Test
   void theRunTypeHasTheMembersOfEveryKindAndNoOther() {
      Set<String> offered = members(RUN);
      Set<String> all = new TreeSet<>();
      Set<Class<?>> kinds = new HashSet<>();

      for(TitleRun run : chart.info().getRichTitle().getRuns()) {
         kinds.add(run.getClass());
         Set<String> keys = keys(host.titleRun(nameOf(run)));
         assertTrue(offered.containsAll(keys), run.getClass().getSimpleName() + " has " + keys);
         all.addAll(keys);
      }

      assertEquals(5, kinds.size(), "premise: every kind is in the title: " + kinds);
      assertEquals(all, offered);
   }

   @Test
   void theCellTypeHasTheMembersOfACell() {
      assertEquals(keys(host.titleCell(0, 0)), members(CELL));
   }

   @Test
   void theOfferedTypeIsTheTypeThatIsRead() {
      Map<ScriptScope, String> objects = new LinkedHashMap<>();

      for(TitleRun run : chart.info().getRichTitle().getRuns()) {
         objects.put(host.titleRun(nameOf(run)), RUN);
      }

      ScriptScope box = host.titleCell(1, 2);
      box.putMember("foreground", "#112233");
      objects.put(box, CELL);
      Set<String> compared = new TreeSet<>();

      objects.forEach((object, type) -> {
         for(String name : keys(object)) {
            // a colour nothing sets reads null
            if("track".equals(name)) {
               object.putMember(name, "good");
            }

            Object value = object.getMember(name);
            String expected = value instanceof Boolean ? "bool" :
               value instanceof Number ? "number" : value instanceof String[] ? "[string]" :
               "string";
            String offered = type(define(type).path("prototype").path(name));

            // a value can be of any type, a font is a Java object
            if(Set.of("value", "driver", "target", "font").contains(name)) {
               assertEquals("?", offered, name);
               compared.add(name);
            }
            else if(value != null) {
               assertEquals(expected, offered, name);
               compared.add(name);
            }
         }
      });

      Set<String> offered = new TreeSet<>(members(RUN));
      offered.addAll(members(CELL));
      assertEquals(offered, compared, "premise: each member had a value to compare");
   }

   @Test
   void anotherAssemblyDoesNotOfferThem() {
      assertTrue(root.path("Text1").has("visible"), "premise: the text is described");

      for(String name : MEMBERS) {
         assertFalse(root.path("Text1").has(name), name);
      }
   }

   private String nameOf(TitleRun run) {
      return chart.info().getRichTitle().runNames().entrySet().stream()
         .filter(e -> e.getKey() == run).findFirst().orElseThrow().getValue();
   }

   private JsonNode define(String name) {
      return root.path("!define").path(name);
   }

   private Set<String> members(String type) {
      Set<String> names = new TreeSet<>();
      define(type).path("prototype").fieldNames().forEachRemaining(names::add);
      return names;
   }

   private static String type(JsonNode node) {
      return node.path("!type").asText(null);
   }

   private static Set<String> keys(ScriptScope object) {
      Set<String> names = new TreeSet<>();
      Arrays.stream(object.getMemberKeys()).forEach(key -> names.add((String) key));
      return names;
   }

   private static final String CHART = TitleRunScriptFixture.CHART;
   private static final String RUN = "RichTitleRun";
   private static final String CELL = "RichTitleCell";
   private static final String COMPARISON = "ChartDateComparison";
   private static final List<String> MEMBERS = List.of("titleRun", "titleCell", "titleAltText");

   @RegisterExtension
   final RuntimeViewsheetExtension composer = TitleRunScriptFixture.open(false);

   @Autowired
   private LibManagerProvider libManagerProvider;

   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(composer);
   private final RichTitleHost host = new RichTitleHost() {
      @Override
      protected RichTitle getRichTitle() {
         return chart.info().getRichTitle();
      }

      @Override
      protected String getName() {
         return CHART;
      }
   };
   private ObjectNode root;
}
