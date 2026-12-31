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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import inetsoft.report.StyleFont;
import inetsoft.test.*;
import inetsoft.uql.XCondition;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.*;
import java.util.stream.Stream;

import static inetsoft.uql.viewsheet.internal.richtitle.RichTitleRuleFixtures.rule;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Icon and trend runs in the rich title dialog's draft: a title that holds them is stored again
 * unchanged, sizes are kept in range, and other runs send none of the fields.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RichTitleIconTrendDraftTest {
   @Test
   void anUneditedDraftStoresTheSameTitle() throws Exception {
      IconRun unknown = new IconRun("r4", "no-such-icon");
      TrendRun plain = new TrendRun("r5", TrendRun.Type.LINE);
      RichTitle title = title(fullIcon(), new TextRun("r3", "Orders"), unknown, plain,
                              fullTrend(), new IconRun("r7", "mail"));

      RichTitle back = back(title);

      assertEquals(xml(title), xml(back));
      assertEquals(title, back);
      assertEquals(List.of("title", "r1", "r3", "r4", "r5", "r2", "r7"),
                   back.getRuns().stream().map(TitleRun::getId).toList());
      assertEquals("no-such-icon", ((IconRun) back.getRun("r4")).getIconName());

      title.getRuns().forEach(run -> run.setName("my " + run.getId()));

      assertEquals(xml(title), xml(back(title)), "named by the author");
   }

   @Test
   void theDraftUsesTheBrowsersNames() {
      JsonNode icon = sent(fullIcon());

      assertEquals("icon", icon.path("type").asText());
      assertEquals("shopping-cart", icon.path("icon").asText());
      assertEquals(24, icon.path("iconSize").asInt());
      assertTrue(icon.path("iconCircle").asBoolean());
      assertEquals("tone:good", icon.path("foreground").asText());
      assertEquals("", icon.path("value").asText());

      JsonNode trend = sent(fullTrend());

      assertEquals("trend", trend.path("type").asText());
      assertEquals("BARS", trend.path("trendType").asText());
      assertFalse(trend.path("endDot").asBoolean(true));
      assertEquals(120, trend.path("trendWidth").asInt());
      assertEquals(48, trend.path("trendHeight").asInt());

      trend = sent(new TrendRun("r2", null));

      assertEquals("AREA", trend.path("trendType").asText());
      assertTrue(trend.path("endDot").asBoolean());
      assertEquals(0, trend.path("trendWidth").asInt(-1));
      assertEquals(32, trend.path("trendHeight").asInt());
   }

   @Test
   void onlyTheOwnFieldsAreSent() {
      Set<String> icon = Set.of("icon", "iconSize", "iconCircle");
      Set<String> trend = Set.of("trendType", "endDot", "trendWidth", "trendHeight");

      assertEquals(icon, own(sent(new IconRun("r1", "mail"))));
      assertEquals(trend, own(sent(new TrendRun("r1", null))));

      for(TitleRun run : List.of(new TextRun("r1", "x"), new BadgeRun("r1", "x"),
                                 new SymbolRun("r1", SymbolShape.UP), new KeyRun("r1"),
                                 new ProgressRun("r1", "1", "2")))
      {
         assertEquals(Set.of(), own(sent(run)), run.getClass().getSimpleName());
      }

      for(TitleRun run : List.of(new IconRun("r1", "mail"), new TrendRun("r1", null))) {
         JsonNode node = sent(run);
         Stream.of("target", "barWidth", "barHeight", "track", "source", "signed")
            .forEach(name -> assertFalse(node.has(name), name));
      }
   }

   @Test
   void theRunsTheDialogAddsTakeTheDefaults() throws Exception {
      assertEquals(new IconRun("r1", "mail"),
                   stored("{'type':'icon','id':'r1','icon':'mail','iconSize':16," +
                             "'iconCircle':false,'value':'','driver':null,'highlights':null}"));
      assertEquals(new TrendRun("r1", TrendRun.Type.AREA),
                   stored("{'type':'trend','id':'r1','trendType':'AREA','endDot':true," +
                             "'trendWidth':0,'trendHeight':32,'value':''}"));
      // left out
      assertEquals(new IconRun("r1", ""), stored("{'type':'icon','id':'r1'}"));
      assertEquals(new TrendRun("r1", null), stored("{'type':'trend','id':'r1'}"));
      assertEquals(new TrendRun("r1", null),
                   stored("{'type':'trend','id':'r1','trendType':'PIE','endDot':null}"));
   }

   @Test
   void sizesAreKeptInRange() throws Exception {
      assertEquals(8, ((IconRun) stored("{'type':'icon','iconSize':1}")).getSize());
      assertEquals(64, ((IconRun) stored("{'type':'icon','iconSize':900}")).getSize());
      TrendRun low = (TrendRun) stored("{'type':'trend','trendWidth':1,'trendHeight':1}");
      assertEquals(24, low.getWidth());
      assertEquals(12, low.getHeight());
      TrendRun high = (TrendRun) stored("{'type':'trend','trendWidth':5000,'trendHeight':900}");
      assertEquals(1000, high.getWidth());
      assertEquals(200, high.getHeight());
      assertTrue(((TrendRun) stored("{'type':'trend','trendWidth':-5}")).isFill());
   }

   @Test
   void neitherFollowsASeries() throws Exception {
      for(String type : List.of("icon", "trend")) {
         assertNull(stored("{'type':'" + type + "','foreground':'series:f=Region;v=East'}")
                       .getForeground(), type);
         assertEquals(RunColor.tone(Tone.BAD),
                      stored("{'type':'" + type + "','foreground':'tone:bad'}").getForeground());
      }
   }

   @Test
   void aFooterKeepsNeither() throws Exception {
      RichTitleDraft draft = RichTitleDrafts.fromRichTitle(title(fullIcon(), fullTrend()));

      RichTitle footer = RichTitleDrafts.toFooter(posted(draft));

      assertEquals(1, footer.getRuns().size());
      assertInstanceOf(TextRun.class, footer.getRuns().get(0));
   }

   @Test
   void theIconListIsTheClosedList() throws Exception {
      JsonNode icons = MAPPER.valueToTree(new RichTitleDialogController(null).getIcons());

      assertEquals(40, icons.size());

      for(int i = 0; i < icons.size(); i++) {
         IconShape shape = IconShape.values()[i];
         assertEquals(2, icons.get(i).size(), "a name and a path only");
         assertEquals(shape.getName(), icons.get(i).path("name").asText());
         assertEquals(shape.svgPath(), icons.get(i).path("path").asText());
         assertFalse(shape.svgPath().isBlank());
      }
   }

   private static IconRun fullIcon() {
      IconRun icon = new IconRun("r1", "shopping-cart");
      icon.setSize(24);
      icon.setCircle(true);
      fill(icon);
      icon.setHideWhenEmpty(true);
      return icon;
   }

   private static TrendRun fullTrend() {
      TrendRun trend = new TrendRun("r2", TrendRun.Type.BARS);
      trend.setEndDot(false);
      trend.setWidth(120);
      trend.setHeight(48);
      fill(trend);
      // inert on a trend, yet the author's
      trend.setHideWhenEmpty(true);
      return trend;
   }

   private static void fill(TitleRun run) {
      run.setForeground(RunColor.tone(Tone.GOOD));
      run.setFont(StyleFont.decode("Roboto-BOLD-13"));
      run.setBreakBefore(true);
      run.setDriver("=$(pace)");
      RunHighlight rule = rule("Met", XSchema.DOUBLE, XCondition.GREATER_THAN, 1.0);
      rule.setRunForeground(RunColor.fixed(new Color(0xffb000)));
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight(rule.getName(), rule);
      run.setHighlightGroup(group);
   }

   private static RichTitle title(TitleRun... runs) {
      RichTitle title = RichTitleDrafts.toRichTitle(RichTitleDrafts.fromPlain("Sales"));
      title.getCells().get(0).getRuns().addAll(List.of(runs));
      title.setRunIdMark(title.getEffectiveRunIdMark());
      return title;
   }

   private static RichTitle back(RichTitle title) throws Exception {
      return RichTitleDrafts.toRichTitle(posted(RichTitleDrafts.fromRichTitle(title)));
   }

   private static RichTitleDraft posted(RichTitleDraft draft) throws Exception {
      return MAPPER.readValue(MAPPER.writeValueAsString(draft), RichTitleDraft.class);
   }

   private static JsonNode sent(TitleRun run) {
      return MAPPER.valueToTree(RichTitleDrafts.fromRichTitle(title(run)))
         .get("cells").get(0).get("runs").get(1);
   }

   private static TitleRun stored(String json) throws Exception {
      ObjectNode tree = MAPPER.valueToTree(RichTitleDrafts.fromPlain("Sales"));
      ObjectNode run = (ObjectNode) MAPPER.readTree(json.replace('\'', '"'));

      if(!run.has("id")) {
         run.put("id", "r1");
      }

      ((ArrayNode) tree.get("cells").get(0).get("runs")).add(run);
      return RichTitleDrafts.toRichTitle(MAPPER.treeToValue(tree, RichTitleDraft.class))
         .getRuns().get(1);
   }

   private static Set<String> own(JsonNode run) {
      Set<String> names = new HashSet<>(OWN);
      names.removeIf(name -> !run.has(name));
      return names;
   }

   private static String xml(RichTitle title) {
      StringWriter out = new StringWriter();
      PrintWriter writer = new PrintWriter(out);
      title.writeXML(writer);
      writer.flush();
      return out.toString();
   }

   private static final Set<String> OWN = Set.of(
      "icon", "iconSize", "iconCircle", "trendType", "endDot", "trendWidth", "trendHeight");
   private static final ObjectMapper MAPPER = new ObjectMapper();
}
